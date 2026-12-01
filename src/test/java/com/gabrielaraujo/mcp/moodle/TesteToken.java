package com.gabrielaraujo.mcp.moodle;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;

/** Token falso gravado na home de teste ({@code %test.moodle.home}). */
final class TesteToken {

    static final String TOKEN = "TOKEN-DE-TESTE-123";

    private TesteToken() {
    }

    static void gravar(TokenStore store) {
        String b64 = Base64.getEncoder().encodeToString(("seg:::" + TOKEN + ":::priv").getBytes(StandardCharsets.UTF_8));
        store.salvar("moodlemobile://token=" + b64);
    }

    static void apagar(TokenStore store) throws Exception {
        Files.deleteIfExists(store.arquivo());
        Files.deleteIfExists(store.arquivoLegado());
    }
}
