package com.gabrielaraujo.mcp.moodle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Acesso somente leitura à API REST de Web Services do Moodle.
 *
 * <p>Uma requisição por vez (o servidor da Mackenzie derruba rajadas) e retry com backoff
 * exponencial para leituras. O token nunca entra em mensagens de erro.
 */
@ApplicationScoped
public class MoodleClient {

    static final int MAX_RETRIES = 4;
    static final Set<Integer> STATUS_RETRY = Set.of(429, 500, 502, 503, 504);
    private static final Pattern TOKEN_NA_URL = Pattern.compile("(?i)(w?s?token=)[^&\\s]*");

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final ReentrantLock umPorVez = new ReentrantLock(true);

    @ConfigProperty(name = "moodle.site")
    String site;

    @ConfigProperty(name = "moodle.retry-base-ms", defaultValue = "2000")
    long retryBaseMs;

    @Inject
    ObjectMapper mapper;

    @Inject
    TokenStore tokenStore;

    /** Chama uma função de leitura da API e devolve o JSON da resposta. */
    public JsonNode chamar(String funcao, Map<String, ?> params) {
        String token = tokenStore.resolver();
        StringJoiner form = new StringJoiner("&");
        form.add("wstoken=" + enc(token));
        form.add("wsfunction=" + enc(funcao));
        form.add("moodlewsrestformat=json");
        params.forEach((k, v) -> form.add(enc(k) + "=" + enc(String.valueOf(v))));
        String corpo = form.toString();

        URI endpoint = URI.create(siteSemBarra() + "/webservice/rest/server.php");
        Supplier<HttpRequest> req = () -> HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(corpo, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> resp = enviar(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8),
                true, "chamar " + funcao);
        if (resp.statusCode() / 100 != 2) {
            throw new MoodleException("HTTP " + resp.statusCode() + " ao chamar " + funcao + ".");
        }
        JsonNode dados;
        try {
            dados = mapper.readTree(resp.body());
        } catch (IOException e) {
            throw new MoodleException("Resposta inválida do Moodle ao chamar " + funcao + " (não é JSON).");
        }
        if (dados != null && dados.isObject() && dados.hasNonNull("exception")) {
            throw new MoodleException("Erro do Moodle [" + dados.path("errorcode").asText("?") + "]: "
                    + dados.path("message").asText(""));
        }
        return dados;
    }

    /**
     * Baixa {@code fileurl} para {@code alvo} em streaming, via {@code <alvo>.part} + move atômico.
     *
     * @param nomeExibicao nome usado em mensagens de erro (nunca a URL)
     */
    public long baixar(String fileurl, Path alvo, String nomeExibicao) {
        String token = tokenStore.resolver();
        URI uri = URI.create(urlDownload(fileurl, token));
        Path parcial = alvo.resolveSibling(alvo.getFileName() + ".part");
        Supplier<HttpRequest> req = () -> HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(300))
                .GET()
                .build();
        HttpResponse.BodyHandler<Path> handler = HttpResponse.BodyHandlers.ofFile(parcial,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
        try {
            Files.createDirectories(alvo.getParent());
            HttpResponse<Path> resp = enviar(req, handler, true, "baixar " + nomeExibicao);
            if (resp.statusCode() / 100 != 2) {
                throw new MoodleException("HTTP " + resp.statusCode() + " ao baixar " + nomeExibicao + ".");
            }
            Files.move(parcial, alvo, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return Files.size(alvo);
        } catch (IOException e) {
            throw new MoodleException("Falha ao gravar " + nomeExibicao + ": " + semToken(e.getMessage()));
        } finally {
            try {
                Files.deleteIfExists(parcial);
            } catch (IOException ignorado) {
                // melhor esforço
            }
        }
    }

    /**
     * {@code pluginfile.php} exige sessão de navegador; a versão {@code /webservice/} aceita token.
     * Parte das URLs já vem com o prefixo, então não duplica.
     */
    static String urlDownload(String fileurl, String token) {
        String url = fileurl.contains("/webservice/pluginfile.php/")
                ? fileurl
                : fileurl.replace("/pluginfile.php/", "/webservice/pluginfile.php/");
        return url + (url.contains("?") ? "&" : "?") + "token=" + enc(token);
    }

    /** Remove qualquer {@code token=...}/{@code wstoken=...} de um texto. */
    static String semToken(String texto) {
        return texto == null ? "" : TOKEN_NA_URL.matcher(texto).replaceAll("$1***");
    }

    private <T> HttpResponse<T> enviar(Supplier<HttpRequest> req, HttpResponse.BodyHandler<T> handler,
            boolean idempotente, String descricao) {
        umPorVez.lock();
        try {
            for (int tentativa = 0; ; tentativa++) {
                boolean podeRepetir = idempotente && tentativa < MAX_RETRIES;
                HttpResponse<T> resp;
                try {
                    resp = http.send(req.get(), handler);
                } catch (IOException e) {
                    if (!podeRepetir) {
                        throw new MoodleException("Falha de rede ao " + descricao + " após " + (tentativa + 1)
                                + " tentativa(s): " + e.getClass().getSimpleName()
                                + (e.getMessage() != null ? " - " + semToken(e.getMessage()) : ""));
                    }
                    esperar(atraso(tentativa, null));
                    continue;
                }
                if (!STATUS_RETRY.contains(resp.statusCode()) || !podeRepetir) {
                    return resp;
                }
                esperar(atraso(tentativa, resp.headers().firstValue("Retry-After").orElse(null)));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MoodleException("Operação interrompida ao " + descricao + ".");
        } finally {
            umPorVez.unlock();
        }
    }

    /** 2, 4, 8, 16 s (com base padrão); respeita Retry-After de até 60 s. */
    Duration atraso(int tentativa, String retryAfter) {
        if (retryAfter != null) {
            try {
                long s = Long.parseLong(retryAfter.strip());
                if (s >= 0 && s <= 60) {
                    return Duration.ofSeconds(s);
                }
            } catch (NumberFormatException ignorado) {
                // formato de data: usa o backoff normal
            }
        }
        return Duration.ofMillis(retryBaseMs * (1L << tentativa));
    }

    private static void esperar(Duration d) throws InterruptedException {
        if (!d.isZero()) {
            Thread.sleep(d);
        }
    }

    private String siteSemBarra() {
        return site.endsWith("/") ? site.substring(0, site.length() - 1) : site;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
