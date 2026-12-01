package com.gabrielaraujo.mcp.moodle;

import com.gabrielaraujo.mcp.moodle.StubMoodle.ArquivoStub;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.StringJoiner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@WithTestResource(StubMoodleResource.class)
class MoodleToolsTest {

    static final StubMoodle STUB = StubMoodle.INSTANCE;
    static final String SITE_INFO = "{\"userid\":42,\"fullname\":\"Fulano de Tal\",\"sitename\":\"Moodle Mack\",\"release\":\"4.5\"}";

    @Inject
    MoodleTools tools;

    @Inject
    TokenStore tokenStore;

    @TempDir
    Path tmp;

    @BeforeEach
    void preparar() {
        STUB.reset();
        STUB.funcao("core_webservice_get_site_info", SITE_INFO);
        TesteToken.gravar(tokenStore);
    }

    @Test
    void configurarTokenNaoDevolveToken() throws Exception {
        TesteToken.apagar(tokenStore);
        String b64 = Base64.getEncoder().encodeToString("s:::NOVO-SEGREDO:::p".getBytes(StandardCharsets.UTF_8));
        var r = tools.configurarToken("moodlemobile://token=" + b64);
        assertFalse(r.toString().contains("NOVO-SEGREDO"));
        assertTrue(r.arquivo().endsWith("token.enc"), r.arquivo());
        String conteudo = Files.readString(Path.of(r.arquivo()));
        assertTrue(conteudo.startsWith("moodle-mcp-enc-v1:"));
        assertFalse(conteudo.contains("NOVO-SEGREDO"));
        assertEquals("NOVO-SEGREDO", tokenStore.resolver());
    }

    @Test
    void configurarTokenInvalidoEhErroDeTool() {
        assertThrows(ToolCallException.class, () -> tools.configurarToken("qualquer coisa"));
    }

    @Test
    void perfil() {
        var p = tools.perfil();
        assertEquals("Fulano de Tal", p.nome());
        assertEquals(42, p.userid());
        assertEquals("Moodle Mack", p.site());
        assertEquals("4.5", p.versaoMoodle());
    }

    @Test
    void semTokenEhErroDeToolEServidorContinua() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getenv("MOODLE_TOKEN") == null);
        TesteToken.apagar(tokenStore);
        ToolCallException e = assertThrows(ToolCallException.class, () -> tools.listarCursos());
        assertTrue(e.getMessage().contains("configurar_token"));
        TesteToken.gravar(tokenStore);
        assertEquals(42, tools.perfil().userid());
    }

    @Test
    void listarCursos() {
        STUB.funcao("core_enrol_get_users_courses", p -> {
            assertEquals("42", p.get("userid"));
            return StubMoodle.Resposta.json("[{\"id\":35416,\"fullname\":\"Análise de Dados Aplicada\",\"shortname\":\"ADA\"}]");
        });
        var r = tools.listarCursos();
        assertEquals(1, r.total());
        assertEquals(new Resultados.Curso(35416, "Análise de Dados Aplicada", "ADA"), r.cursos().get(0));
    }

    @Test
    void prazosPaginados() {
        long base = Instant.now().getEpochSecond() + 3600;
        STUB.funcao("core_calendar_get_action_events_by_timesort", p -> {
            assertEquals("50", p.get("limitnum"));
            int inicio = p.containsKey("aftereventid") ? Integer.parseInt(p.get("aftereventid")) : 0;
            int fim = Math.min(inicio + 50, 70);
            StringJoiner ev = new StringJoiner(",");
            for (int i = inicio + 1; i <= fim; i++) {
                ev.add("{\"id\":" + i + ",\"name\":\"E" + i + "\",\"timesort\":" + (base + i) + ",\"course\":{\"shortname\":\"C\"}}");
            }
            return StubMoodle.Resposta.json("{\"events\":[" + ev + "]}");
        });
        var r = tools.prazos(null);
        assertEquals(30, r.dias());
        assertEquals(70, r.total());
        assertEquals("E70", r.prazos().get(69).evento());
        assertEquals(2, STUB.chamadasDe("core_calendar_get_action_events_by_timesort"));
    }

    @Test
    void prazosJanela() {
        STUB.funcao("core_calendar_get_action_events_by_timesort", p -> {
            long de = Long.parseLong(p.get("timesortfrom"));
            assertEquals(de + 7 * 86_400L, Long.parseLong(p.get("timesortto")));
            return StubMoodle.Resposta.json("{\"events\":[]}");
        });
        var r = tools.prazos(7);
        assertEquals(0, r.total());
        assertTrue(r.prazos().isEmpty());
    }

    @Test
    void prazosForaDaFaixa() {
        assertThrows(ToolCallException.class, () -> tools.prazos(0));
        assertThrows(ToolCallException.class, () -> tools.prazos(366));
    }

    @Test
    void notas() {
        STUB.funcao("gradereport_user_get_grade_items", p -> {
            assertEquals("35416", p.get("courseid"));
            assertEquals("42", p.get("userid"));
            return StubMoodle.Resposta.json("{\"usergrades\":[{\"gradeitems\":["
                    + "{\"itemname\":\"Prova 1\",\"gradeformatted\":\"8,50\"},"
                    + "{\"itemname\":\"Trabalho\",\"gradeformatted\":\"\"},"
                    + "{\"itemname\":null,\"gradeformatted\":\"7,00\"}]}]}");
        });
        var r = tools.notas(35416L);
        assertEquals(new Resultados.Nota("Prova 1", "8,50"), r.notas().get(0));
        assertEquals(new Resultados.Nota("Trabalho", "--"), r.notas().get(1));
        assertEquals(new Resultados.Nota("Total do curso", "7,00"), r.notas().get(2));
    }

    @Test
    void cursoIdObrigatorio() {
        assertThrows(ToolCallException.class, () -> tools.notas(null));
        assertThrows(ToolCallException.class, () -> tools.conteudoCurso(0L));
        assertThrows(ToolCallException.class, () -> tools.baixarArquivosCurso(null, null));
    }

    @Test
    void conteudoOmiteSemUrl() {
        STUB.funcao("core_course_get_contents", "[{\"name\":\"Semana 1\",\"modules\":["
                + "{\"id\":1,\"modname\":\"resource\",\"name\":\"Slides\",\"contents\":["
                + "{\"filename\":\"a.pdf\",\"fileurl\":\"http://x/pluginfile.php/1/a.pdf\",\"filesize\":10},"
                + "{\"filename\":\"sem-url\",\"filesize\":1}]},"
                + "{\"id\":2,\"modname\":\"forum\",\"name\":\"Avisos\"}]}]");
        var r = tools.conteudoCurso(5L);
        var secao = r.secoes().get(0);
        assertEquals("Semana 1", secao.nome());
        assertEquals(1, secao.modulos().get(0).arquivos().size());
        assertEquals("a.pdf", secao.modulos().get(0).arquivos().get(0).nome());
        assertEquals(10, secao.modulos().get(0).arquivos().get(0).tamanhoBytes());
        assertTrue(secao.modulos().get(1).arquivos().isEmpty());
    }

    @Test
    void baixarCursoCompleto() throws Exception {
        String u = STUB.url();
        STUB.funcao("core_course_get_courses_by_field", "{\"courses\":[{\"id\":5,\"shortname\":\"ADA 2026/2\"}]}");
        STUB.funcao("core_course_get_contents", "[{\"name\":\"Semana 1: Introdução\",\"modules\":["
                + "{\"id\":10,\"modname\":\"resource\",\"name\":\"A\",\"contents\":["
                + "{\"filename\":\"slides.pdf\",\"fileurl\":\"" + u + "/pluginfile.php/10/slides.pdf\",\"filesize\":3}]},"
                + "{\"id\":11,\"modname\":\"resource\",\"name\":\"B\",\"contents\":["
                + "{\"filename\":\"slides.pdf\",\"fileurl\":\"" + u + "/pluginfile.php/11/slides.pdf\",\"filesize\":4},"
                + "{\"filename\":\"..\\\\..\\\\fora.exe\",\"fileurl\":\"" + u + "/pluginfile.php/11/fora.exe\",\"filesize\":2},"
                + "{\"filename\":\"falta.pdf\",\"fileurl\":\"" + u + "/pluginfile.php/11/falta.pdf\",\"filesize\":9}]}]}]");
        STUB.arquivo("/10/slides.pdf", new ArquivoStub(200, "AAA".getBytes(), false));
        STUB.arquivo("/11/slides.pdf", new ArquivoStub(200, "BBBB".getBytes(), false));
        STUB.arquivo("/11/fora.exe", new ArquivoStub(200, "XX".getBytes(), false));

        var r = tools.baixarArquivosCurso(5L, tmp.toString());
        Path secao = tmp.resolve("ADA 2026_2").resolve("01 - Semana 1_ Introdução");
        assertEquals(tmp.resolve("ADA 2026_2").toString(), r.pasta());
        assertEquals(3, r.baixados());
        assertEquals(0, r.pulados());
        assertEquals(1, r.falhos());
        assertTrue(r.falhas().get(0).contains("falta.pdf"), r.falhas().toString());
        assertEquals("AAA", Files.readString(secao.resolve("slides.pdf")));
        assertEquals("BBBB", Files.readString(secao.resolve("slides (11).pdf")));
        assertTrue(Files.exists(secao.resolve("__fora.exe")));
        assertFalse(Files.exists(tmp.resolve("fora.exe")));

        var r2 = tools.baixarArquivosCurso(5L, tmp.toString());
        assertEquals(0, r2.baixados());
        assertEquals(3, r2.pulados());
        assertEquals(1, r2.falhos());
    }
}
