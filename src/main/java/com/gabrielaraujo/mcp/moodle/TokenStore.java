package com.gabrielaraujo.mcp.moodle;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.function.Function;

/**
 * Token do app móvel do Moodle.
 *
 * <p>Ordem de resolução: variável {@code MOODLE_TOKEN} e, se ausente, o arquivo
 * {@code <perfil do usuário>\.moodle-mcp\token}. O valor do token nunca é devolvido
 * em mensagens.
 */
public final class TokenStore {

    public static final String ENV_TOKEN = "MOODLE_TOKEN";

    static final String COMO_CONFIGURAR = "Sem token do Moodle configurado. Use a tool configurar_token com a URL "
            + "moodlemobile://token=..., ou rode  moodle-mcp.exe token \"moodlemobile://token=...\", "
            + "ou defina a variável de ambiente MOODLE_TOKEN.";

    private final Function<String, String> env;
    private final Path home;

    public TokenStore(Function<String, String> env, Path home) {
        this.env = env;
        this.home = home;
    }

    /** Usa as variáveis de ambiente reais e o perfil do usuário. */
    public static TokenStore padrao() {
        return new TokenStore(System::getenv, homePadrao());
    }

    /** {@code %USERPROFILE%}, ou {@code user.home} se a variável não existir. */
    public static Path homePadrao() {
        String perfil = System.getenv("USERPROFILE");
        return Path.of(perfil != null && !perfil.isBlank() ? perfil : System.getProperty("user.home"));
    }

    public Path arquivo() {
        return home.resolve(".moodle-mcp").resolve("token");
    }

    /**
     * Extrai o token de {@code moodlemobile://token=BASE64(sitesecret:::token[:::privatetoken])}.
     */
    public static String extrair(String urlMoodleMobile) {
        if (urlMoodleMobile == null || !urlMoodleMobile.contains("token=")) {
            throw new MoodleException(
                    "URL sem 'token='. Cole a URL moodlemobile:// inteira (o valor do header Location), entre aspas.");
        }
        String b64 = urlMoodleMobile.substring(urlMoodleMobile.indexOf("token=") + "token=".length()).strip();
        b64 = tirarAspas(b64).strip();
        // aceita alfabeto urlsafe e padding omitido
        b64 = b64.replace('-', '+').replace('_', '/');
        while (b64.endsWith("=")) {
            b64 = b64.substring(0, b64.length() - 1);
        }
        if (b64.length() % 4 == 1) {
            throw formatoInvalido();
        }
        b64 = b64 + "=".repeat((4 - b64.length() % 4) % 4);

        String decodificado;
        try {
            decodificado = new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw formatoInvalido();
        }
        String[] partes = decodificado.split(":::", -1);
        if (partes.length < 2 || partes[1].isBlank()) {
            throw formatoInvalido();
        }
        return partes[1].strip();
    }

    /** Extrai e grava o token; devolve o caminho do arquivo (nunca o token). */
    public Path salvar(String urlMoodleMobile) {
        String token = extrair(urlMoodleMobile);
        Path destino = arquivo();
        try {
            Files.createDirectories(destino.getParent());
            Files.writeString(destino, token, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new MoodleException("Não foi possível gravar o token em " + destino + ": " + e.getMessage());
        }
        return destino;
    }

    /** Token a usar agora: {@code MOODLE_TOKEN} tem precedência sobre o arquivo. */
    public String resolver() {
        String doEnv = env.apply(ENV_TOKEN);
        if (doEnv != null && !doEnv.isBlank()) {
            return doEnv.strip();
        }
        Path arq = arquivo();
        if (Files.isRegularFile(arq)) {
            try {
                String doArquivo = Files.readString(arq, StandardCharsets.UTF_8).strip();
                if (!doArquivo.isEmpty()) {
                    return doArquivo;
                }
            } catch (IOException e) {
                throw new MoodleException("Não foi possível ler o arquivo de token " + arq + ": " + e.getMessage());
            }
        }
        throw new MoodleException(COMO_CONFIGURAR);
    }

    private static String tirarAspas(String s) {
        String r = s;
        while (!r.isEmpty() && (r.charAt(0) == '"' || r.charAt(0) == '\'')) {
            r = r.substring(1);
        }
        while (!r.isEmpty() && (r.endsWith("\"") || r.endsWith("'"))) {
            r = r.substring(0, r.length() - 1);
        }
        return r;
    }

    private static MoodleException formatoInvalido() {
        return new MoodleException(
                "Formato inesperado após decodificar o token. Confira se copiou a URL moodlemobile:// completa.");
    }
}
