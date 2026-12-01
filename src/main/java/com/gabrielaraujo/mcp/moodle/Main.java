package com.gabrielaraujo.mcp.moodle;

import io.quarkus.runtime.Quarkus;
import io.quarkus.runtime.annotations.QuarkusMain;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/**
 * Sem argumentos: servidor MCP via stdio.
 * {@code moodle-mcp.exe token "<url>"}: grava o token e sai, sem iniciar o Quarkus
 * (assim o stdout do modo MCP nunca recebe texto que não seja JSON-RPC).
 */
@QuarkusMain
public class Main {

    public static void main(String... args) {
        // No Windows, com stdout redirecionado (caso do MCP), o Java usaria cp1252 e quebraria
        // os acentos do JSON-RPC. Força UTF-8 antes de o transporte stdio capturar System.out.
        System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8));

        if (args.length > 0 && "token".equals(args[0])) {
            System.exit(comandoToken(args, TokenStore.padrao(), System.out, System.err));
        }
        Quarkus.run(args);
    }

    static int comandoToken(String[] args, TokenStore store, PrintStream out, PrintStream err) {
        if (args.length < 2 || args[1].isBlank()) {
            err.println("Uso: moodle-mcp.exe token \"moodlemobile://token=...\"");
            return 2;
        }
        try {
            out.println("Token salvo em " + store.salvar(args[1]));
            return 0;
        } catch (MoodleException e) {
            err.println(e.getMessage());
            return 1;
        }
    }
}
