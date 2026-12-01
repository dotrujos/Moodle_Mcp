package com.gabrielaraujo.mcp.moodle;

import com.gabrielaraujo.mcp.moodle.Resultados.Arquivo;
import com.gabrielaraujo.mcp.moodle.Resultados.ItemBaixado;
import com.gabrielaraujo.mcp.moodle.StubMoodle.ArquivoStub;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** conteudo_curso com metadados e baixar_arquivos (download seletivo). */
@QuarkusTest
@WithTestResource(StubMoodleResource.class)
class BaixarSelecionadosTest {

    static final StubMoodle STUB = StubMoodle.INSTANCE;
    static final long PUBLICADO = 1_773_300_000L;
    static final long MODIFICADO = 1_773_400_000L;

    @Inject
    MoodleTools tools;

    @Inject
    TokenStore tokenStore;

    @TempDir
    Path tmp;

    @BeforeEach
    void preparar() {
        STUB.reset();
        TesteToken.gravar(tokenStore);
        String u = STUB.url();
        STUB.funcao("core_course_get_courses_by_field", "{\"courses\":[{\"id\":5,\"shortname\":\"ADA\"}]}");
        STUB.funcao("core_course_get_contents", "["
                + "{\"section\":0,\"name\":\"Geral\",\"summary\":\"<p>Avisos</p>\",\"modules\":["
                + "  {\"id\":1,\"modname\":\"forum\",\"name\":\"Avisos\"}]},"
                + "{\"section\":1,\"name\":\"Semana 1\",\"summary\":\"<p>Aula de <b>12/03</b>: flip-flops</p> \",\"modules\":["
                + "  {\"id\":10,\"modname\":\"resource\",\"name\":\"Slides 1\",\"description\":\"<p>Slides da aula</p>\",\"contents\":["
                + "    {\"filename\":\"slides.pdf\",\"filepath\":\"/\",\"fileurl\":\"" + u + "/pluginfile.php/10/slides.pdf\","
                + "     \"filesize\":3,\"timecreated\":" + PUBLICADO + ",\"timemodified\":" + MODIFICADO
                + ",\"mimetype\":\"application/pdf\"}]},"
                + "  {\"id\":11,\"modname\":\"resource\",\"name\":\"Slides extra\",\"contents\":["
                + "    {\"filename\":\"slides.pdf\",\"filepath\":\"/\",\"fileurl\":\"" + u + "/pluginfile.php/11/slides.pdf\","
                + "     \"filesize\":4,\"timecreated\":0,\"mimetype\":\"application/pdf\"}]},"
                + "  {\"id\":12,\"modname\":\"folder\",\"name\":\"Listas\",\"contents\":["
                + "    {\"filename\":\"lista1.pdf\",\"filepath\":\"/listas/\",\"fileurl\":\"" + u + "/pluginfile.php/12/listas/lista1.pdf\","
                + "     \"filesize\":2,\"mimetype\":\"application/pdf\"}]}]},"
                + "{\"section\":2,\"name\":\"Semana 2\",\"modules\":["
                + "  {\"id\":20,\"modname\":\"resource\",\"name\":\"Aula 2\",\"contents\":["
                + "    {\"filename\":\"aula2.pdf\",\"filepath\":\"/\",\"fileurl\":\"" + u + "/pluginfile.php/20/aula2.pdf\",\"filesize\":5}]}]},"
                + "{\"section\":3,\"name\":\"Semana 3\",\"modules\":["
                + "  {\"id\":30,\"modname\":\"resource\",\"name\":\"Resumo\",\"contents\":["
                + "    {\"filename\":\"resumo.pdf\",\"filepath\":\"/\",\"fileurl\":\"" + u + "/pluginfile.php/30/resumo.pdf\",\"filesize\":1}]}]}"
                + "]");
        STUB.arquivo("/10/slides.pdf", new ArquivoStub(200, "AAA".getBytes(), false));
        STUB.arquivo("/11/slides.pdf", new ArquivoStub(200, "BBBB".getBytes(), false));
        STUB.arquivo("/12/listas/lista1.pdf", new ArquivoStub(200, "LL".getBytes(), false));
        STUB.arquivo("/30/resumo.pdf", new ArquivoStub(200, "R".getBytes(), false));
        // /20/aula2.pdf não existe → 404
    }

    Path secao(String nome) {
        return tmp.resolve("ADA").resolve(nome);
    }

    // --- 1.2 metadados ---------------------------------------------------------------------------

    @Test
    void metadadosParaEscolha() {
        var c = tools.conteudoCurso(5L);
        var semana1 = c.secoes().get(1);
        assertEquals(1, semana1.numero());
        assertEquals("Aula de 12/03: flip-flops", semana1.resumo());
        assertEquals("Avisos", c.secoes().get(0).resumo());

        var slides1 = semana1.modulos().get(0);
        assertEquals(10, slides1.id());
        assertEquals("Slides da aula", slides1.descricao());
        Arquivo a = slides1.arquivos().get(0);
        assertEquals("10:/slides.pdf", a.id());
        assertEquals("/", a.caminho());
        assertEquals("application/pdf", a.tipoMime());
        assertEquals(MoodleTools.iso(PUBLICADO), a.publicadoEm());
        assertEquals(MoodleTools.iso(MODIFICADO), a.modificadoEm());
        assertTrue(a.publicadoEm().startsWith("2026-03-1"), a.publicadoEm());

        Arquivo semData = semana1.modulos().get(1).arquivos().get(0);
        assertNull(semData.publicadoEm());
        assertNull(semData.modificadoEm());

        Arquivo naPasta = semana1.modulos().get(2).arquivos().get(0);
        assertEquals("12:/listas/lista1.pdf", naPasta.id());
        assertEquals("/listas/", naPasta.caminho());

        assertEquals("", semana1.modulos().get(1).descricao());
    }

    @Test
    void idsEstaveisEUnicos() {
        List<String> primeira = ids(tools.conteudoCurso(5L));
        List<String> segunda = ids(tools.conteudoCurso(5L));
        assertEquals(primeira, segunda);
        assertEquals(primeira.size(), new HashSet<>(primeira).size());
        assertEquals(List.of("10:/slides.pdf", "11:/slides.pdf", "12:/listas/lista1.pdf", "20:/aula2.pdf",
                "30:/resumo.pdf"), primeira);
    }

    static List<String> ids(Resultados.Conteudo c) {
        List<String> ids = new ArrayList<>();
        c.secoes().forEach(s -> s.modulos().forEach(m -> m.arquivos().forEach(a -> ids.add(a.id()))));
        return ids;
    }

    // --- 2.2 baixar_arquivos -----------------------------------------------------------------------

    @Test
    void baixaSoOEscolhido() throws Exception {
        var r = tools.baixarArquivos(5L, List.of("10:/slides.pdf"), tmp.toString());
        assertEquals(1, r.baixados());
        assertEquals(0, r.falhos());
        assertEquals(1, STUB.downloads.size());
        ItemBaixado i = r.itens().get(0);
        assertEquals(MoodleTools.BAIXADO, i.status());
        assertEquals(secao("02 - Semana 1").resolve("slides.pdf").toString(), i.caminho());
        assertEquals("AAA", Files.readString(Path.of(i.caminho())));
        assertEquals(tmp.resolve("ADA").toString(), r.pasta());
    }

    @Test
    void variosDeSecoesDiferentes() throws Exception {
        var r = tools.baixarArquivos(5L, List.of("10:/slides.pdf", "12:/listas/lista1.pdf", "30:/resumo.pdf"),
                tmp.toString());
        assertEquals(3, r.baixados());
        assertEquals("AAA", Files.readString(secao("02 - Semana 1").resolve("slides.pdf")));
        assertEquals("LL", Files.readString(secao("02 - Semana 1").resolve("lista1.pdf")));
        assertEquals("R", Files.readString(secao("04 - Semana 3").resolve("resumo.pdf")));
        assertFalse(Files.exists(secao("03 - Semana 2")));
    }

    @Test
    void idDesconhecidoNaoImpedeOsOutros() {
        var r = tools.baixarArquivos(5L, List.of("999:/x.pdf", "10:/slides.pdf"), tmp.toString());
        assertEquals(1, r.baixados());
        assertEquals(1, r.falhos());
        ItemBaixado falho = r.itens().get(0);
        assertEquals("999:/x.pdf", falho.id());
        assertEquals(MoodleTools.FALHOU, falho.status());
        assertEquals("não encontrado no curso", falho.motivo());
    }

    @Test
    void idsDuplicadosContamUmaVez() {
        var r = tools.baixarArquivos(5L, List.of("10:/slides.pdf", "10:/slides.pdf", " 10:/slides.pdf "), tmp.toString());
        assertEquals(1, r.itens().size());
        assertEquals(1, STUB.downloads.size());
    }

    @Test
    void listaVaziaEhErroDeParametro() {
        assertThrows(ToolCallException.class, () -> tools.baixarArquivos(5L, List.of(), tmp.toString()));
        assertThrows(ToolCallException.class, () -> tools.baixarArquivos(5L, null, tmp.toString()));
        assertThrows(ToolCallException.class, () -> tools.baixarArquivos(5L, List.of(" "), tmp.toString()));
        assertThrows(ToolCallException.class, () -> tools.baixarArquivos(null, List.of("10:/slides.pdf"), null));
        assertTrue(STUB.downloads.isEmpty());
        assertTrue(STUB.chamadas.isEmpty());
    }

    @Test
    void erro404DeUmArquivo() {
        var r = tools.baixarArquivos(5L, List.of("20:/aula2.pdf", "30:/resumo.pdf"), tmp.toString());
        assertEquals(1, r.baixados());
        ItemBaixado falho = r.itens().get(0);
        assertEquals(MoodleTools.FALHOU, falho.status());
        assertTrue(falho.motivo().contains("404"), falho.motivo());
        assertFalse(falho.motivo().contains("token"), falho.motivo());
    }

    // --- 2.3 paridade de nomes ------------------------------------------------------------------

    @Test
    void selecaoParcialUsaNomeDoDownloadCompleto() {
        var r = tools.baixarArquivos(5L, List.of("11:/slides.pdf"), tmp.toString());
        assertEquals(secao("02 - Semana 1").resolve("slides (11).pdf").toString(), r.itens().get(0).caminho());
        assertFalse(Files.exists(secao("02 - Semana 1").resolve("slides.pdf")));
    }

    @Test
    void seletivoDepoisDoCompletoNaoDuplica() throws Exception {
        var completo = tools.baixarArquivosCurso(5L, tmp.toString());
        assertEquals(4, completo.baixados());
        assertEquals(1, completo.falhos()); // aula2.pdf → 404
        int downloadsAntes = STUB.downloads.size();

        var r = tools.baixarArquivos(5L, List.of("11:/slides.pdf", "12:/listas/lista1.pdf"), tmp.toString());
        assertEquals(2, r.pulados());
        assertEquals(0, r.baixados());
        assertEquals(downloadsAntes, STUB.downloads.size());
        try (Stream<Path> arquivos = Files.list(secao("02 - Semana 1"))) {
            Set<String> nomes = new HashSet<>(arquivos.map(p -> p.getFileName().toString()).toList());
            assertEquals(Set.of("slides.pdf", "slides (11).pdf", "lista1.pdf"), nomes);
        }
        assertNotNull(r.itens().get(0).caminho());
    }
}
