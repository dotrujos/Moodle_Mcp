package com.gabrielaraujo.mcp.moodle;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/** Moodle falso para testes: nenhuma chamada sai da máquina. */
public final class StubMoodle {

    public record Resposta(int status, String corpo) {
        public static Resposta json(String corpo) {
            return new Resposta(200, corpo);
        }
    }

    /** Arquivo servido em /webservice/pluginfile.php; {@code cortar} encerra a conexão no meio. */
    public record ArquivoStub(int status, byte[] conteudo, boolean cortar) {
    }

    public static final StubMoodle INSTANCE = new StubMoodle();

    private HttpServer server;
    private final Map<String, Function<Map<String, String>, Resposta>> funcoes = new ConcurrentHashMap<>();
    private final Map<String, Deque<Resposta>> filas = new ConcurrentHashMap<>();
    private final Map<String, ArquivoStub> arquivos = new ConcurrentHashMap<>();
    public final List<Map<String, String>> chamadas = new CopyOnWriteArrayList<>();
    public final List<String> downloads = new CopyOnWriteArrayList<>();
    private final AtomicInteger emAndamento = new AtomicInteger();
    public final AtomicInteger maxSimultaneas = new AtomicInteger();
    public volatile long atrasoMs = 0;

    private StubMoodle() {
    }

    public synchronized String iniciar() {
        if (server == null) {
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            server.createContext("/webservice/rest/server.php", this::api);
            server.createContext("/webservice/pluginfile.php/", this::arquivo);
            server.createContext("/pluginfile.php/", ex -> responder(ex, 403, "precisa de sessão"));
            server.setExecutor(Executors.newCachedThreadPool());
            server.start();
        }
        return url();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void reset() {
        funcoes.clear();
        filas.clear();
        arquivos.clear();
        chamadas.clear();
        downloads.clear();
        maxSimultaneas.set(0);
        atrasoMs = 0;
    }

    public void funcao(String nome, Function<Map<String, String>, Resposta> f) {
        funcoes.put(nome, f);
    }

    public void funcao(String nome, String json) {
        funcao(nome, p -> Resposta.json(json));
    }

    /** Respostas consumidas em ordem antes de cair em {@link #funcao}. */
    public void fila(String nome, Resposta... respostas) {
        filas.computeIfAbsent(nome, k -> new ArrayDeque<>()).addAll(List.of(respostas));
    }

    public void arquivo(String caminho, ArquivoStub a) {
        arquivos.put(caminho, a);
    }

    public long chamadasDe(String funcao) {
        return chamadas.stream().filter(c -> funcao.equals(c.get("wsfunction"))).count();
    }

    private void api(HttpExchange ex) throws IOException {
        int agora = emAndamento.incrementAndGet();
        maxSimultaneas.accumulateAndGet(agora, Math::max);
        try {
            if (atrasoMs > 0) {
                Thread.sleep(atrasoMs);
            }
            Map<String, String> params = form(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            chamadas.add(params);
            String nome = params.get("wsfunction");
            Deque<Resposta> fila = filas.get(nome);
            Resposta r = fila != null && !fila.isEmpty() ? fila.poll() : null;
            if (r == null) {
                Function<Map<String, String>, Resposta> f = funcoes.get(nome);
                r = f != null ? f.apply(params)
                        : Resposta.json("{\"exception\":\"x\",\"errorcode\":\"invalidfunction\",\"message\":\"sem stub\"}");
            }
            responder(ex, r.status(), r.corpo());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            emAndamento.decrementAndGet();
        }
    }

    private void arquivo(HttpExchange ex) throws IOException {
        String caminho = ex.getRequestURI().getPath().substring("/webservice/pluginfile.php".length());
        downloads.add(ex.getRequestURI().toString());
        String query = ex.getRequestURI().getRawQuery();
        if (query == null || !query.contains("token=")) {
            responder(ex, 403, "sem token");
            return;
        }
        ArquivoStub a = arquivos.get(caminho);
        if (a == null) {
            responder(ex, 404, "não existe");
            return;
        }
        if (a.cortar()) {
            ex.sendResponseHeaders(200, a.conteudo().length * 2L);
            OutputStream os = ex.getResponseBody();
            os.write(a.conteudo());
            os.flush();
            try {
                ex.close(); // bytes faltando: o servidor derruba a conexão
            } catch (RuntimeException esperado) {
                // "insufficient bytes written to stream"
            }
            return;
        }
        ex.sendResponseHeaders(a.status(), a.conteudo().length == 0 ? -1 : a.conteudo().length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(a.conteudo());
        }
    }

    private static void responder(HttpExchange ex, int status, String corpo) throws IOException {
        byte[] b = corpo.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    static Map<String, String> form(String corpo) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String par : corpo.split("&")) {
            if (par.isEmpty()) {
                continue;
            }
            int i = par.indexOf('=');
            String k = URLDecoder.decode(i < 0 ? par : par.substring(0, i), StandardCharsets.UTF_8);
            String v = i < 0 ? "" : URLDecoder.decode(par.substring(i + 1), StandardCharsets.UTF_8);
            m.put(k, v);
        }
        return m;
    }
}
