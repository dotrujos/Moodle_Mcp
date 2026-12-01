package com.gabrielaraujo.mcp.moodle;

import com.gabrielaraujo.mcp.moodle.StubMoodle.ArquivoStub;
import com.gabrielaraujo.mcp.moodle.StubMoodle.Resposta;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@WithTestResource(StubMoodleResource.class)
class MoodleClientTest {

    static final StubMoodle STUB = StubMoodle.INSTANCE;

    @Inject
    MoodleClient client;

    @Inject
    TokenStore tokenStore;

    @TempDir
    Path tmp;

    @BeforeEach
    void preparar() throws Exception {
        STUB.reset();
        TesteToken.gravar(tokenStore);
    }

    @Test
    void chamadaEnviaFormulario() {
        STUB.funcao("core_webservice_get_site_info", "{\"userid\":7,\"fullname\":\"Fulano\"}");
        var r = client.chamar("core_webservice_get_site_info", Map.of());
        assertEquals(7, r.path("userid").asInt());
        Map<String, String> p = STUB.chamadas.get(0);
        assertEquals(TesteToken.TOKEN, p.get("wstoken"));
        assertEquals("json", p.get("moodlewsrestformat"));
    }

    @Test
    void repeteApos503() {
        STUB.fila("f", new Resposta(503, "x"));
        STUB.funcao("f", "{\"ok\":true}");
        assertTrue(client.chamar("f", Map.of()).path("ok").asBoolean());
        assertEquals(2, STUB.chamadasDe("f"));
    }

    @Test
    void desisteApos5Tentativas() {
        STUB.funcao("f", p -> new Resposta(503, "x"));
        MoodleException e = assertThrows(MoodleException.class, () -> client.chamar("f", Map.of()));
        assertTrue(e.getMessage().contains("503"), e.getMessage());
        assertEquals(5, STUB.chamadasDe("f"));
    }

    @Test
    void erro404SemRetry() {
        STUB.funcao("f", p -> new Resposta(404, "x"));
        assertThrows(MoodleException.class, () -> client.chamar("f", Map.of()));
        assertEquals(1, STUB.chamadasDe("f"));
    }

    @Test
    void excecaoDoMoodleViraMensagem() {
        STUB.funcao("f", "{\"exception\":\"moodle_exception\",\"errorcode\":\"invalidtoken\",\"message\":\"Token inválido\"}");
        MoodleException e = assertThrows(MoodleException.class, () -> client.chamar("f", Map.of()));
        assertEquals("Erro do Moodle [invalidtoken]: Token inválido", e.getMessage());
    }

    @Test
    void chamadasParalelasSaoSerializadas() {
        STUB.atrasoMs = 150;
        STUB.funcao("f", "{}");
        CompletableFuture<?> a = CompletableFuture.runAsync(() -> client.chamar("f", Map.of()));
        CompletableFuture<?> b = CompletableFuture.runAsync(() -> client.chamar("f", Map.of()));
        CompletableFuture<?> c = CompletableFuture.runAsync(() -> client.chamar("f", Map.of()));
        CompletableFuture.allOf(a, b, c).join();
        assertEquals(3, STUB.chamadasDe("f"));
        assertEquals(1, STUB.maxSimultaneas.get());
    }

    @Test
    void baixaReescrevendoUrl() throws Exception {
        STUB.arquivo("/1/mod_resource/content/0/a.pdf", new ArquivoStub(200, "PDF".getBytes(), false));
        Path alvo = tmp.resolve("sub").resolve("a.pdf");
        client.baixar(STUB.url() + "/pluginfile.php/1/mod_resource/content/0/a.pdf?forcedownload=1", alvo, "a.pdf");
        assertEquals("PDF", Files.readString(alvo));
        assertTrue(STUB.downloads.get(0).startsWith("/webservice/pluginfile.php/1/"));
        assertTrue(STUB.downloads.get(0).contains("forcedownload=1&token="));
    }

    @Test
    void baixaUrlJaComPrefixo() throws Exception {
        STUB.arquivo("/2/b.pdf", new ArquivoStub(200, "B".getBytes(), false));
        Path alvo = tmp.resolve("b.pdf");
        client.baixar(STUB.url() + "/webservice/pluginfile.php/2/b.pdf", alvo, "b.pdf");
        assertEquals("B", Files.readString(alvo));
        assertFalse(STUB.downloads.get(0).contains("/webservice/webservice/"));
    }

    @Test
    void downloadCortadoNaoDeixaArquivo() throws Exception {
        STUB.arquivo("/3/c.pdf", new ArquivoStub(200, "metade".getBytes(StandardCharsets.UTF_8), true));
        Path alvo = tmp.resolve("c.pdf");
        MoodleException e = assertThrows(MoodleException.class,
                () -> client.baixar(STUB.url() + "/pluginfile.php/3/c.pdf", alvo, "c.pdf"));
        assertFalse(Files.exists(alvo));
        assertFalse(Files.exists(tmp.resolve("c.pdf.part")));
        assertFalse(e.getMessage().contains(TesteToken.TOKEN), e.getMessage());
        assertFalse(e.getMessage().contains("token="), e.getMessage());
    }

    @Test
    void erroDeDownloadSemUrlNemToken() {
        Path alvo = tmp.resolve("nao.pdf");
        MoodleException e = assertThrows(MoodleException.class,
                () -> client.baixar(STUB.url() + "/pluginfile.php/9/nao.pdf", alvo, "nao.pdf"));
        assertTrue(e.getMessage().contains("404") && e.getMessage().contains("nao.pdf"), e.getMessage());
        assertFalse(e.getMessage().contains("token"), e.getMessage());
        assertFalse(e.getMessage().contains("http"), e.getMessage());
        assertFalse(Files.exists(alvo));
    }
}
