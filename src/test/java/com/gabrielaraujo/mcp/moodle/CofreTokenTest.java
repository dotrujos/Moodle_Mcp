package com.gabrielaraujo.mcp.moodle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CofreTokenTest {

    static final String TOKEN = "TOKEN123abcdef0123456789abcdef01";

    @TempDir
    Path tmp;

    CofreToken cofre() {
        return new CofreToken(tmp.resolve("chaves"), p -> { });
    }

    @Test
    void idaEVolta() {
        CofreToken c = cofre();
        String linha = c.cifrar(TOKEN);
        assertTrue(linha.startsWith("moodle-mcp-enc-v1:"));
        assertEquals(TOKEN, c.decifrar(linha, tmp.resolve("token.enc")));
        assertTrue(Files.isRegularFile(c.chavePrivada()));
        assertTrue(Files.isRegularFile(c.chavePublica()));
    }

    @Test
    void pemNosFormatosPadrao() throws IOException {
        CofreToken c = cofre();
        c.cifrar(TOKEN);
        assertTrue(Files.readString(c.chavePrivada()).startsWith("-----BEGIN PRIVATE KEY-----\n"));
        assertTrue(Files.readString(c.chavePublica()).startsWith("-----BEGIN PUBLIC KEY-----\n"));
    }

    @Test
    void cifragemNaoDeterministica() {
        CofreToken c = cofre();
        assertNotEquals(c.cifrar(TOKEN), c.cifrar(TOKEN));
    }

    @Test
    void linhaNaoExpoeToken() {
        String linha = cofre().cifrar(TOKEN);
        assertFalse(linha.contains(TOKEN));
        assertFalse(linha.contains(Base64.getEncoder().encodeToString(TOKEN.getBytes(StandardCharsets.UTF_8))));
        assertFalse(linha.contains(Base64.getEncoder().withoutPadding()
                .encodeToString(TOKEN.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void reutilizaParExistente() throws IOException {
        CofreToken c = cofre();
        c.cifrar(TOKEN);
        byte[] privada = Files.readAllBytes(c.chavePrivada());
        byte[] publica = Files.readAllBytes(c.chavePublica());
        String linha = c.cifrar("outro");
        assertArrayEquals(privada, Files.readAllBytes(c.chavePrivada()));
        assertArrayEquals(publica, Files.readAllBytes(c.chavePublica()));
        assertEquals("outro", new CofreToken(c.pastaChaves()).decifrar(linha, tmp));
    }

    @Test
    void chavePrivadaApagadaNaoRegenera() throws IOException {
        CofreToken c = cofre();
        String linha = c.cifrar(TOKEN);
        Files.delete(c.chavePrivada());
        MoodleException e = assertThrows(MoodleException.class, () -> c.decifrar(linha, tmp.resolve("token.enc")));
        assertTrue(e.getMessage().contains("chave privada não encontrada"), e.getMessage());
        assertTrue(e.getMessage().contains("configurar_token"), e.getMessage());
        assertFalse(Files.exists(c.chavePrivada()));
    }

    @Test
    void chaveDeOutroPar() {
        String linha = cofre().cifrar(TOKEN);
        CofreToken outro = new CofreToken(tmp.resolve("outras"), p -> { });
        outro.cifrar("x"); // gera outro par
        assertThrows(MoodleException.class, () -> outro.decifrar(linha, tmp));
    }

    @Test
    void linhaAdulterada() {
        CofreToken c = cofre();
        String[] partes = c.cifrar(TOKEN).split(":");
        byte[] cifrado = Base64.getDecoder().decode(partes[3]);
        cifrado[0] ^= 1;
        String adulterada = partes[0] + ":" + partes[1] + ":" + partes[2] + ":" + Base64.getEncoder().encodeToString(cifrado);
        MoodleException e = assertThrows(MoodleException.class, () -> c.decifrar(adulterada, tmp));
        assertTrue(e.getMessage().contains("adulterado"), e.getMessage());
    }

    @Test
    void formatoDesconhecido() {
        CofreToken c = cofre();
        c.cifrar(TOKEN);
        assertThrows(MoodleException.class, () -> c.decifrar("texto-puro", tmp));
        assertThrows(MoodleException.class, () -> c.decifrar("moodle-mcp-enc-v9:a:b:c", tmp));
        assertThrows(MoodleException.class, () -> c.decifrar(null, tmp));
    }

    @Test
    void parCorrompidoEhRegeradoSoAoCifrar() throws IOException {
        CofreToken c = cofre();
        c.cifrar(TOKEN);
        Files.writeString(c.chavePrivada(), "-----BEGIN PRIVATE KEY-----\nlixo\n-----END PRIVATE KEY-----\n");
        String linha = c.cifrar(TOKEN);
        assertEquals(TOKEN, c.decifrar(linha, tmp));
    }

    @Test
    void mensagensSemConteudoSensivel() throws IOException {
        CofreToken c = cofre();
        String linha = c.cifrar(TOKEN);
        String privada = Files.readString(c.chavePrivada());
        Files.delete(c.chavePublica());
        Files.writeString(c.chavePrivada(), "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\n");
        MoodleException e = assertThrows(MoodleException.class, () -> c.decifrar(linha, tmp));
        assertFalse(e.getMessage().contains(TOKEN));
        assertFalse(e.getMessage().contains(linha.split(":")[3]));
        assertFalse(e.getMessage().contains(privada.lines().skip(1).findFirst().orElseThrow()));
    }

    @Test
    void semArquivosTmpSobrando() throws IOException {
        CofreToken c = cofre();
        c.cifrar(TOKEN);
        try (var arquivos = Files.list(c.pastaChaves())) {
            assertEquals(List.of("chave-privada.pem", "chave-publica.pem"),
                    arquivos.map(p -> p.getFileName().toString()).sorted().toList());
        }
    }

    // --- 1.2 ACL -------------------------------------------------------------------------------

    @Test
    void aclSoDoDono() throws IOException {
        Path pasta = tmp.resolve("acl");
        assumeTrue(Files.getFileAttributeView(tmp, AclFileAttributeView.class) != null, "sem ACL neste FS");
        CofreToken c = new CofreToken(pasta);
        String linha = c.cifrar(TOKEN);
        for (Path p : List.of(pasta, c.chavePrivada(), c.chavePublica())) {
            List<AclEntry> acl = Files.getFileAttributeView(p, AclFileAttributeView.class).getAcl();
            assertEquals(1, acl.size(), p + " -> " + acl);
            assertTrue(acl.get(0).principal().getName().endsWith(System.getProperty("user.name")),
                    acl.get(0).principal().getName());
        }
        // o próprio usuário continua lendo
        assertEquals(TOKEN, c.decifrar(linha, tmp));
    }

    @Test
    void falhaNaAclNaoImpedeGravacao() {
        CofreToken c = new CofreToken(tmp.resolve("falha"), p -> {
            throw new IOException("ACL indisponível (simulado)");
        });
        String linha = c.cifrar(TOKEN);
        assertEquals(TOKEN, c.decifrar(linha, tmp));
    }
}
