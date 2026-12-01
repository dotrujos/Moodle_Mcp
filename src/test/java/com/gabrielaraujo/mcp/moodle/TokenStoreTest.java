package com.gabrielaraujo.mcp.moodle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TokenStoreTest {

    @TempDir
    Path home;

    static String url(String conteudo) {
        String b64 = Base64.getEncoder().encodeToString(conteudo.getBytes(StandardCharsets.UTF_8));
        return "moodlemobile://token=" + b64.replace("=", "");
    }

    @Test
    void extraiTokenSemPadding() {
        assertEquals("TOKEN123", TokenStore.extrair(url("abc:::TOKEN123:::priv")));
    }

    @Test
    void extraiSemPrivateToken() {
        assertEquals("TOK", TokenStore.extrair(url("abc:::TOK")));
    }

    @Test
    void aceitaAspasEspacos() {
        assertEquals("TOKEN123", TokenStore.extrair("  \"" + url("abc:::TOKEN123:::priv") + "\"  "));
    }

    @Test
    void aceitaBase64Urlsafe() {
        // bytes que geram '+' e '/' no alfabeto padrão
        String conteudo = "s>>?:::TOK?>>:::p";
        String padrao = Base64.getEncoder().encodeToString(conteudo.getBytes(StandardCharsets.UTF_8));
        assertTrue(padrao.contains("+") || padrao.contains("/"), padrao);
        String urlsafe = Base64.getUrlEncoder().withoutPadding().encodeToString(conteudo.getBytes(StandardCharsets.UTF_8));
        assertEquals("TOK?>>", TokenStore.extrair("moodlemobile://token=" + urlsafe));
    }

    @Test
    void recusaUrlSemToken() {
        MoodleException e = assertThrows(MoodleException.class, () -> TokenStore.extrair("moodlemobile://abc"));
        assertTrue(e.getMessage().contains("moodlemobile://"));
    }

    @Test
    void recusaBase64Invalido() {
        MoodleException e = assertThrows(MoodleException.class, () -> TokenStore.extrair("moodlemobile://token=@@@!!"));
        assertTrue(e.getMessage().startsWith("Formato inesperado"));
    }

    @Test
    void recusaSemSeparador() {
        assertThrows(MoodleException.class, () -> TokenStore.extrair(url("soumcampo")));
    }

    @Test
    void salvaCifradoNoPerfilSemExporToken() throws Exception {
        TokenStore store = new TokenStore(k -> null, home);
        Path arq = store.salvar(url("abc:::SEGREDO:::p"));
        assertEquals(home.resolve(".moodle-mcp").resolve("token.enc"), arq);
        String conteudo = Files.readString(arq);
        assertTrue(conteudo.startsWith("moodle-mcp-enc-v1:"));
        assertFalse(conteudo.contains("SEGREDO"));
        assertFalse(arq.toString().contains("SEGREDO"));
        assertEquals("SEGREDO", store.resolver());
    }

    @Test
    void chavesForaDaPastaDoToken() {
        TokenStore store = new TokenStore(k -> null, home);
        store.salvar(url("a:::SEGREDO"));
        assertFalse(store.pastaChaves().startsWith(store.arquivo().getParent()));
        assertTrue(Files.isRegularFile(store.pastaChaves().resolve("chave-privada.pem")));
        assertEquals(home.resolve("AppData").resolve("Local").resolve("moodle-mcp").resolve("chaves"),
                store.pastaChaves());
    }

    @Test
    void salvarApagaLegado() throws Exception {
        TokenStore store = new TokenStore(k -> null, home);
        Files.createDirectories(store.arquivoLegado().getParent());
        Files.writeString(store.arquivoLegado(), "ANTIGO");
        store.salvar(url("a:::NOVO"));
        assertFalse(Files.exists(store.arquivoLegado()));
        assertEquals("NOVO", store.resolver());
    }

    @Test
    void migraLegadoNoPrimeiroUso() throws Exception {
        TokenStore store = new TokenStore(k -> null, home);
        Files.createDirectories(store.arquivoLegado().getParent());
        Files.writeString(store.arquivoLegado(), "  LEGADO123 \n");
        assertEquals("LEGADO123", store.resolver());
        assertFalse(Files.exists(store.arquivoLegado()));
        assertTrue(Files.isRegularFile(store.arquivo()));
        assertFalse(Files.readString(store.arquivo()).contains("LEGADO123"));
        assertEquals("LEGADO123", store.resolver());
    }

    @Test
    void legadoMantidoSeMigracaoFalhar() throws Exception {
        Path chavesBloqueadas = home.resolve("bloqueio");
        Files.writeString(chavesBloqueadas, "não é pasta"); // impede criar a pasta de chaves
        TokenStore store = new TokenStore(k -> null, home, chavesBloqueadas.resolve("chaves"));
        Files.createDirectories(store.arquivoLegado().getParent());
        Files.writeString(store.arquivoLegado(), "LEGADO123");
        MoodleException e = assertThrows(MoodleException.class, store::resolver);
        assertFalse(e.getMessage().contains("LEGADO123"));
        assertEquals("LEGADO123", Files.readString(store.arquivoLegado()));
        assertFalse(Files.exists(store.arquivo()));
    }

    @Test
    void cifradoPrevaleceSobreLegadoEsquecido() throws Exception {
        TokenStore store = new TokenStore(k -> null, home);
        store.salvar(url("a:::CIFRADO"));
        Files.writeString(store.arquivoLegado(), "VELHO");
        assertEquals("CIFRADO", store.resolver());
        assertFalse(Files.exists(store.arquivoLegado()));
    }

    @Test
    void chavePerdidaPedeReconfigurar() throws Exception {
        TokenStore store = new TokenStore(k -> null, home);
        store.salvar(url("a:::SEGREDO"));
        Files.delete(store.pastaChaves().resolve("chave-privada.pem"));
        MoodleException e = assertThrows(MoodleException.class, store::resolver);
        assertTrue(e.getMessage().contains("Configure o token de novo"), e.getMessage());
        assertFalse(Files.exists(store.pastaChaves().resolve("chave-privada.pem")));
        store.salvar(url("a:::SEGREDO2"));
        assertEquals("SEGREDO2", store.resolver());
    }

    @Test
    void invalidoNaoGrava() {
        TokenStore store = new TokenStore(k -> null, home);
        assertThrows(MoodleException.class, () -> store.salvar("moodlemobile://token=@@@"));
        assertFalse(Files.exists(store.arquivo()));
    }

    @Test
    void envTemPrecedencia() {
        TokenStore store = new TokenStore(Map.of("MOODLE_TOKEN", " DO_ENV ")::get, home);
        store.salvar(url("a:::DO_ARQUIVO"));
        assertEquals("DO_ENV", store.resolver());
    }

    @Test
    void usaArquivoSemEnv() {
        TokenStore store = new TokenStore(k -> null, home);
        store.salvar(url("a:::DO_ARQUIVO"));
        assertEquals("DO_ARQUIVO", store.resolver());
    }

    @Test
    void semTokenExplicaComoConfigurar() {
        TokenStore store = new TokenStore(k -> null, home);
        MoodleException e = assertThrows(MoodleException.class, store::resolver);
        assertTrue(e.getMessage().contains("configurar_token"));
        assertTrue(e.getMessage().contains("MOODLE_TOKEN"));
    }

    @Test
    void comandoTokenSucesso() {
        TokenStore store = new TokenStore(k -> null, home);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int codigo = Main.comandoToken(new String[] {"token", url("a:::SEGREDO:::b")}, store,
                new PrintStream(out, true), new PrintStream(err, true));
        assertEquals(0, codigo);
        assertTrue(out.toString().contains("Token salvo em"));
        assertFalse(out.toString().contains("SEGREDO"));
        assertFalse(err.toString().contains("SEGREDO"));
        assertEquals("SEGREDO", store.resolver());
    }

    @Test
    void comandoTokenSemArgumento() {
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int codigo = Main.comandoToken(new String[] {"token"}, new TokenStore(k -> null, home),
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(err, true));
        assertTrue(codigo != 0);
        assertTrue(err.toString().contains("Uso:"));
    }

    @Test
    void comandoTokenInvalido() {
        int codigo = Main.comandoToken(new String[] {"token", "lixo"}, new TokenStore(k -> null, home),
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream()));
        assertTrue(codigo != 0);
    }
}
