package com.gabrielaraujo.mcp.moodle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sobe o processo real (jar JVM ou {@code moodle-mcp.exe} via {@code -Dmcp.exe=...}) e conversa
 * JSON-RPC pelo stdio, com o Moodle substituído pelo {@link StubMoodle}. Roda com {@code gradlew smokeTest}.
 */
class McpStdioIT {

    static final ObjectMapper JSON = new ObjectMapper();
    static Process processo;
    static BufferedReader saida;
    static OutputStream entrada;
    static final List<String> linhas = new ArrayList<>();
    static Path home;

    @BeforeAll
    static void iniciar() throws Exception {
        StubMoodle stub = StubMoodle.INSTANCE;
        String site = stub.iniciar();
        stub.reset();
        stub.funcao("core_course_get_contents", "[{\"name\":\"Semana 1: Introdução à Análise\",\"modules\":["
                + "{\"id\":1,\"modname\":\"resource\",\"name\":\"Aula ação\",\"contents\":["
                + "{\"filename\":\"estatística.pdf\",\"fileurl\":\"" + site + "/pluginfile.php/1/e.pdf\",\"filesize\":10}]}]}]");

        home = Files.createTempDirectory("mcp-stdio-home");
        List<String> cmd = new ArrayList<>();
        String exe = System.getProperty("mcp.exe", "");
        if (exe.isBlank()) {
            cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
            cmd.add("-jar");
            cmd.add(Path.of("build", "quarkus-app", "quarkus-run.jar").toAbsolutePath().toString());
        } else {
            cmd.add(exe);
        }
        ProcessBuilder pb = new ProcessBuilder(cmd);
        Map<String, String> env = pb.environment();
        if (!exe.isBlank()) {
            // o .exe precisa rodar sem Java: tira qualquer JDK do ambiente do processo filho
            env.remove("JAVA_HOME");
            env.remove("GRAALVM_HOME");
            env.put("PATH", System.getenv("SystemRoot") + "\\System32;" + System.getenv("SystemRoot"));
        }
        env.put("MOODLE_SITE", site);
        env.put("MOODLE_TOKEN", "TOKEN-FALSO-IT");
        env.put("USERPROFILE", home.toString());
        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        processo = pb.start();
        saida = new BufferedReader(new InputStreamReader(processo.getInputStream(), StandardCharsets.UTF_8));
        entrada = processo.getOutputStream();
    }

    @AfterAll
    static void parar() throws Exception {
        if (processo != null) {
            entrada.close();
            if (!processo.waitFor(10, TimeUnit.SECONDS)) {
                processo.destroyForcibly();
            }
        }
    }

    static void enviar(String json) throws Exception {
        entrada.write((json + "\n").getBytes(StandardCharsets.UTF_8));
        entrada.flush();
    }

    /** Lê até a resposta com o id pedido; toda linha do stdout precisa ser JSON-RPC. */
    static JsonNode resposta(int id) throws Exception {
        while (true) {
            String linha = saida.readLine();
            if (linha == null) {
                throw new AssertionError("stdout fechado; linhas lidas: " + linhas);
            }
            linhas.add(linha);
            JsonNode n = JSON.readTree(linha); // falha se não for JSON
            assertEquals("2.0", n.path("jsonrpc").asText(), linha);
            if (n.path("id").asInt(-1) == id) {
                return n;
            }
        }
    }

    @Test
    void protocoloCompleto() throws Exception {
        enviar("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\","
                + "\"capabilities\":{},\"clientInfo\":{\"name\":\"it\",\"version\":\"1\"}}}");
        JsonNode init = resposta(1);
        assertEquals("moodle-mcp", init.path("result").path("serverInfo").path("name").asText(), init.toString());
        enviar("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");

        enviar("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}");
        Set<String> nomes = new TreeSet<>();
        resposta(2).path("result").path("tools").forEach(t -> {
            nomes.add(t.path("name").asText());
            assertFalse(t.path("description").asText().isBlank(), t.toString());
            assertTrue(t.has("inputSchema"), t.toString());
        });
        assertEquals(new TreeSet<>(List.of("configurar_token", "perfil", "listar_cursos", "prazos", "notas",
                "conteudo_curso", "baixar_arquivos_curso")), nomes);

        // resultado em JSON, com acentos intactos
        enviar("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"conteudo_curso\","
                + "\"arguments\":{\"cursoId\":5}}}");
        JsonNode r3 = resposta(3).path("result");
        assertFalse(r3.path("isError").asBoolean(), r3.toString());
        JsonNode conteudo = JSON.readTree(r3.path("content").get(0).path("text").asText());
        assertEquals("Semana 1: Introdução à Análise", conteudo.path("secoes").get(0).path("nome").asText());
        assertEquals("Aula ação", conteudo.path("secoes").get(0).path("modulos").get(0).path("nome").asText());
        assertEquals("estatística.pdf",
                conteudo.path("secoes").get(0).path("modulos").get(0).path("arquivos").get(0).path("nome").asText());

        // erro de tool não derruba o servidor
        enviar("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"listar_cursos\","
                + "\"arguments\":{}}}");
        JsonNode r4 = resposta(4);
        assertTrue(r4.path("result").path("isError").asBoolean(), r4.toString());
        assertFalse(r4.toString().contains("TOKEN-FALSO-IT"), r4.toString());

        enviar("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"tools/list\"}");
        assertTrue(resposta(5).path("result").path("tools").size() == 7);
    }
}
