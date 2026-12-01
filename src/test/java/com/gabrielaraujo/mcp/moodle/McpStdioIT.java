package com.gabrielaraujo.mcp.moodle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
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
 * JSON-RPC pelo stdio, com o Moodle substituído pelo {@link StubMoodle} e perfil/AppData em pastas
 * temporárias. Roda com {@code gradlew smokeTest}.
 */
class McpStdioIT {

    static final ObjectMapper JSON = new ObjectMapper();
    static final StubMoodle STUB = StubMoodle.INSTANCE;
    static final String TOKEN_IT = "TOKEN-CIFRADO-IT-0123456789";
    static String site;

    private final List<Servidor> abertos = new ArrayList<>();

    @BeforeAll
    static void iniciarStub() {
        site = STUB.iniciar();
        STUB.reset();
        STUB.funcao("core_webservice_get_site_info",
                "{\"userid\":42,\"fullname\":\"Fulano\",\"sitename\":\"Stub\",\"release\":\"4.5\"}");
        STUB.funcao("core_course_get_contents", "[{\"name\":\"Semana 1: Introdução à Análise\",\"modules\":["
                + "{\"id\":1,\"modname\":\"resource\",\"name\":\"Aula ação\",\"contents\":["
                + "{\"filename\":\"estatística.pdf\",\"fileurl\":\"" + site + "/pluginfile.php/1/e.pdf\",\"filesize\":10}]}]}]");
    }

    @AfterEach
    void fechar() throws Exception {
        for (Servidor s : abertos) {
            s.close();
        }
    }

    // --- processo ------------------------------------------------------------------------------

    /** Perfil e AppData temporários; nunca as pastas reais do usuário. */
    record Ambiente(Path perfil, Path localAppData) {
        static Ambiente novo() throws Exception {
            Path base = Files.createTempDirectory("mcp-stdio-");
            return new Ambiente(Files.createDirectories(base.resolve("perfil")),
                    Files.createDirectories(base.resolve("local")));
        }

        Path tokenEnc() {
            return perfil.resolve(".moodle-mcp").resolve("token.enc");
        }

        Path tokenLegado() {
            return perfil.resolve(".moodle-mcp").resolve("token");
        }

        Path chaves() {
            return localAppData.resolve("moodle-mcp").resolve("chaves");
        }
    }

    static ProcessBuilder processo(Ambiente amb, String tokenEnv, String... args) {
        List<String> cmd = new ArrayList<>();
        String exe = System.getProperty("mcp.exe", "");
        if (exe.isBlank()) {
            cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
            cmd.add("-jar");
            cmd.add(Path.of("build", "quarkus-app", "quarkus-run.jar").toAbsolutePath().toString());
        } else {
            cmd.add(exe);
        }
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        Map<String, String> env = pb.environment();
        if (!exe.isBlank()) {
            // o .exe precisa rodar sem Java: tira qualquer JDK do ambiente do processo filho
            env.remove("JAVA_HOME");
            env.remove("GRAALVM_HOME");
            env.put("PATH", System.getenv("SystemRoot") + "\\System32;" + System.getenv("SystemRoot"));
        }
        env.remove("MOODLE_TOKEN");
        if (tokenEnv != null) {
            env.put("MOODLE_TOKEN", tokenEnv);
        }
        env.put("MOODLE_SITE", site);
        env.put("USERPROFILE", amb.perfil().toString());
        env.put("LOCALAPPDATA", amb.localAppData().toString());
        return pb;
    }

    final class Servidor implements AutoCloseable {
        final Process p;
        final BufferedReader saida;
        final OutputStream entrada;
        final List<String> linhas = new ArrayList<>();
        int proximoId = 1;

        Servidor(Ambiente amb, String tokenEnv) throws Exception {
            ProcessBuilder pb = processo(amb, tokenEnv);
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            p = pb.start();
            saida = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            entrada = p.getOutputStream();
            abertos.add(this);
            JsonNode init = pedir("initialize", "{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                    + "\"clientInfo\":{\"name\":\"it\",\"version\":\"1\"}}");
            assertEquals("moodle-mcp", init.path("result").path("serverInfo").path("name").asText(), init.toString());
            enviar("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        }

        void enviar(String json) throws Exception {
            entrada.write((json + "\n").getBytes(StandardCharsets.UTF_8));
            entrada.flush();
        }

        JsonNode pedir(String metodo, String params) throws Exception {
            int id = proximoId++;
            enviar("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"" + metodo + "\""
                    + (params == null ? "" : ",\"params\":" + params) + "}");
            return resposta(id);
        }

        JsonNode tool(String nome, String argumentos) throws Exception {
            return pedir("tools/call", "{\"name\":\"" + nome + "\",\"arguments\":" + argumentos + "}").path("result");
        }

        /** Lê até a resposta com o id pedido; toda linha do stdout precisa ser JSON-RPC. */
        JsonNode resposta(int id) throws Exception {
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

        @Override
        public void close() throws Exception {
            entrada.close();
            if (!p.waitFor(10, TimeUnit.SECONDS)) {
                p.destroyForcibly();
            }
        }
    }

    static JsonNode textoJson(JsonNode resultado) throws Exception {
        return JSON.readTree(resultado.path("content").get(0).path("text").asText());
    }

    static String ultimoWstoken() {
        return STUB.chamadas.get(STUB.chamadas.size() - 1).get("wstoken");
    }

    // --- cenários ------------------------------------------------------------------------------

    @Test
    void protocoloCompleto() throws Exception {
        Servidor s = new Servidor(Ambiente.novo(), "TOKEN-FALSO-IT");

        JsonNode tools = s.pedir("tools/list", null).path("result").path("tools");
        Set<String> nomes = new TreeSet<>();
        tools.forEach(t -> {
            nomes.add(t.path("name").asText());
            assertFalse(t.path("description").asText().isBlank(), t.toString());
            assertTrue(t.has("inputSchema"), t.toString());
        });
        assertEquals(new TreeSet<>(List.of("configurar_token", "perfil", "listar_cursos", "prazos", "notas",
                "conteudo_curso", "baixar_arquivos_curso")), nomes);

        // descrição do destino orienta a só passar quando o usuário pedir, e cita a pasta padrão
        for (JsonNode t : tools) {
            if (t.path("name").asText().equals("baixar_arquivos_curso")) {
                String destino = t.path("inputSchema").path("properties").path("destino").path("description").asText();
                assertTrue(destino.contains("Documents\\Moodle"), destino);
                assertTrue(destino.contains("usuário pedir"), destino);
            }
        }

        // resultado em JSON, com acentos intactos
        JsonNode r3 = s.tool("conteudo_curso", "{\"cursoId\":5}");
        assertFalse(r3.path("isError").asBoolean(), r3.toString());
        JsonNode conteudo = textoJson(r3);
        assertEquals("Semana 1: Introdução à Análise", conteudo.path("secoes").get(0).path("nome").asText());
        assertEquals("Aula ação", conteudo.path("secoes").get(0).path("modulos").get(0).path("nome").asText());
        assertEquals("estatística.pdf",
                conteudo.path("secoes").get(0).path("modulos").get(0).path("arquivos").get(0).path("nome").asText());

        // erro de tool não derruba o servidor
        JsonNode r4 = s.tool("notas", "{}");
        assertTrue(r4.path("isError").asBoolean(), r4.toString());
        assertFalse(r4.toString().contains("TOKEN-FALSO-IT"), r4.toString());

        assertEquals(7, s.pedir("tools/list", null).path("result").path("tools").size());
    }

    @Test
    void tokenCifradoPeloComando() throws Exception {
        Ambiente amb = Ambiente.novo();
        String b64 = Base64.getEncoder().withoutPadding()
                .encodeToString(("seg:::" + TOKEN_IT + ":::priv").getBytes(StandardCharsets.UTF_8));
        Process cmd = processo(amb, null, "token", "moodlemobile://token=" + b64).redirectErrorStream(true).start();
        String saidaCmd = new String(cmd.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(cmd.waitFor(60, TimeUnit.SECONDS));
        assertEquals(0, cmd.exitValue(), saidaCmd);
        assertTrue(saidaCmd.contains("token.enc"), saidaCmd);
        assertFalse(saidaCmd.contains(TOKEN_IT), saidaCmd);

        assertTrue(Files.isRegularFile(amb.tokenEnc()));
        assertFalse(Files.exists(amb.tokenLegado()));
        assertTrue(Files.isRegularFile(amb.chaves().resolve("chave-privada.pem")));
        assertTrue(Files.isRegularFile(amb.chaves().resolve("chave-publica.pem")));
        assertFalse(Files.readString(amb.tokenEnc()).contains(TOKEN_IT));

        Servidor s = new Servidor(amb, null);
        JsonNode r = s.tool("perfil", "{}");
        assertFalse(r.path("isError").asBoolean(), r.toString());
        assertEquals(42, textoJson(r).path("userid").asInt());
        assertEquals(TOKEN_IT, ultimoWstoken());
    }

    @Test
    void migraTokenLegado() throws Exception {
        Ambiente amb = Ambiente.novo();
        Files.createDirectories(amb.tokenLegado().getParent());
        Files.writeString(amb.tokenLegado(), "TOKEN-LEGADO-IT\n");

        Servidor s = new Servidor(amb, null);
        JsonNode r = s.tool("perfil", "{}");
        assertFalse(r.path("isError").asBoolean(), r.toString());
        assertEquals("TOKEN-LEGADO-IT", ultimoWstoken());
        assertFalse(Files.exists(amb.tokenLegado()));
        assertTrue(Files.isRegularFile(amb.tokenEnc()));
        assertFalse(Files.readString(amb.tokenEnc()).contains("TOKEN-LEGADO-IT"));
    }
}
