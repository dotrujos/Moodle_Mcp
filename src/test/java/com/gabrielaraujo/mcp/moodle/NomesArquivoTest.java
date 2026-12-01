package com.gabrielaraujo.mcp.moodle;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Funções puras: nomes de arquivo, URL de download, cálculo de prazos. */
class NomesArquivoTest {

    @Test
    void trocaCaracteresInvalidos() {
        assertEquals("Aula 1_ intro_.pdf", NomesArquivo.sanitizar("Aula 1: intro?.pdf", 80));
        assertEquals("a_b_c_d_e_f_g_h_i", NomesArquivo.sanitizar("a<b>c\"d/e\\f|g?h*i", 80));
        assertEquals("tab_x", NomesArquivo.sanitizar("tab\tx", 80));
    }

    @Test
    void pathTraversalFicaDentro() {
        String nome = NomesArquivo.sanitizar("..\\..\\x.exe", 80);
        assertFalse(nome.contains(".."));
        assertFalse(nome.contains("\\"));
        Path base = Path.of("C:\\tmp\\curso");
        assertTrue(NomesArquivo.dentroDe(base, base.resolve("secao").resolve(nome)));
        assertFalse(NomesArquivo.dentroDe(base, base.resolve("..").resolve("fora.exe")));
    }

    @Test
    void apaParaPontosEspacosFinais() {
        assertEquals("nome", NomesArquivo.sanitizar("  nome. . ", 80));
        assertEquals("_", NomesArquivo.sanitizar("...", 80));
        assertEquals("_", NomesArquivo.sanitizar(null, 80));
    }

    @Test
    void nomesReservadosDoWindows() {
        assertEquals("_CON", NomesArquivo.sanitizar("CON", 80));
        assertEquals("_nul.txt", NomesArquivo.sanitizar("nul.txt", 80));
    }

    @Test
    void limitaPreservandoExtensao() {
        String nome = NomesArquivo.sanitizar("x".repeat(200) + ".pdf", 80);
        assertEquals(80, nome.length());
        assertTrue(nome.endsWith(".pdf"));
    }

    @Test
    void pastaSecaoNumerada() {
        assertEquals("03 - Semana 1_ Introdução", NomesArquivo.pastaSecao(3, "Semana 1: Introdução"));
    }

    @Test
    void colisaoGanhaSufixoEstavel() {
        NomesArquivo.Secao secao = new NomesArquivo.Secao();
        assertEquals("slides.pdf", secao.reservar("slides.pdf", 10));
        assertEquals("slides (11).pdf", secao.reservar("slides.pdf", 11));
        assertEquals("SLIDES (12).PDF", secao.reservar("SLIDES.PDF", 12));
        assertEquals("slides (11-2).pdf", secao.reservar("slides.pdf", 11));

        NomesArquivo.Secao outraExecucao = new NomesArquivo.Secao();
        assertEquals("slides.pdf", outraExecucao.reservar("slides.pdf", 10));
        assertEquals("slides (11).pdf", outraExecucao.reservar("slides.pdf", 11));
    }

    @Test
    void urlSemPrefixoWebservice() {
        assertEquals("https://s/webservice/pluginfile.php/1/mod_resource/content/0/a.pdf?token=T",
                MoodleClient.urlDownload("https://s/pluginfile.php/1/mod_resource/content/0/a.pdf", "T"));
    }

    @Test
    void urlJaComPrefixoNaoDuplica() {
        assertEquals("https://s/webservice/pluginfile.php/1/a.pdf?token=T",
                MoodleClient.urlDownload("https://s/webservice/pluginfile.php/1/a.pdf", "T"));
    }

    @Test
    void urlComQueryUsaE() {
        assertEquals("https://s/webservice/pluginfile.php/1/a.pdf?forcedownload=1&token=T",
                MoodleClient.urlDownload("https://s/pluginfile.php/1/a.pdf?forcedownload=1", "T"));
    }

    @Test
    void removeTokenDeTexto() {
        String t = MoodleClient.semToken("GET https://s/x.pdf?forcedownload=1&token=ABC123 falhou; wstoken=XYZ");
        assertFalse(t.contains("ABC123"));
        assertFalse(t.contains("XYZ"));
    }

    @Test
    void prazoEmMenosDeUmDia() throws Exception {
        Instant agora = Instant.ofEpochSecond(1_800_000_000L);
        var evento = new ObjectMapper().readTree("{\"timesort\":" + (agora.getEpochSecond() + 23 * 3600)
                + ",\"name\":\"Entrega\",\"course\":{\"shortname\":\"ADA\"}}");
        Resultados.Prazo p = MoodleTools.prazo(evento, agora);
        assertEquals(1, p.diasRestantes());
        assertEquals(23, p.horasRestantes());
        assertEquals("ADA", p.curso());
        assertEquals("Entrega", p.evento());
    }

    @Test
    void prazoArredondaParaCima() throws Exception {
        Instant agora = Instant.ofEpochSecond(1_800_000_000L);
        var evento = new ObjectMapper().readTree("{\"timesort\":" + (agora.getEpochSecond() + 86_400 + 60)
                + ",\"name\":\"x\"}");
        Resultados.Prazo p = MoodleTools.prazo(evento, agora);
        assertEquals(2, p.diasRestantes());
        assertEquals(25, p.horasRestantes());
        assertEquals("", p.curso());
    }
}
