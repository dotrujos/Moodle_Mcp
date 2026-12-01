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
 * <p>Ordem de resolução: variável {@code MOODLE_TOKEN}; senão {@code <perfil>\.moodle-mcp\token.enc},
 * cifrado por {@link CofreToken} com chaves em {@code %LOCALAPPDATA%\moodle-mcp\chaves}; senão o
 * arquivo antigo {@code token} em texto puro, migrado na hora. O valor do token nunca é devolvido
 * em mensagens.
 */
public final class TokenStore {

    public static final String ENV_TOKEN = "MOODLE_TOKEN";

    static final String COMO_CONFIGURAR = "Sem token do Moodle configurado. Use a tool configurar_token com a URL "
            + "moodlemobile://token=..., ou rode  moodle-mcp.exe token \"moodlemobile://token=...\", "
            + "ou defina a variável de ambiente MOODLE_TOKEN.";

    private final Function<String, String> env;
    private final Path home;
    private final CofreToken cofre;

    /** Chaves em {@code <home>\AppData\Local\moodle-mcp\chaves} (nunca a pasta real do usuário em testes). */
    public TokenStore(Function<String, String> env, Path home) {
        this(env, home, pastaChaves(home.resolve("AppData").resolve("Local")));
    }

    public TokenStore(Function<String, String> env, Path home, Path pastaChaves) {
        this(env, home, new CofreToken(pastaChaves));
    }

    TokenStore(Function<String, String> env, Path home, CofreToken cofre) {
        this.env = env;
        this.home = home;
        this.cofre = cofre;
    }

    /** Variáveis de ambiente reais, {@code %USERPROFILE%} e chaves em {@code %LOCALAPPDATA%}. */
    public static TokenStore padrao() {
        Path home = homePadrao();
        String local = System.getenv("LOCALAPPDATA");
        Path base = local != null && !local.isBlank() ? Path.of(local) : home.resolve("AppData").resolve("Local");
        return new TokenStore(System::getenv, home, pastaChaves(base));
    }

    static Path pastaChaves(Path localAppData) {
        return localAppData.resolve("moodle-mcp").resolve("chaves");
    }

    /** {@code %USERPROFILE%}, ou {@code user.home} se a variável não existir. */
    public static Path homePadrao() {
        String perfil = System.getenv("USERPROFILE");
        return Path.of(perfil != null && !perfil.isBlank() ? perfil : System.getProperty("user.home"));
    }

    /** Token cifrado. */
    public Path arquivo() {
        return home.resolve(".moodle-mcp").resolve("token.enc");
    }

    /** Arquivo antigo, em texto puro; migrado e apagado no primeiro uso. */
    public Path arquivoLegado() {
        return home.resolve(".moodle-mcp").resolve("token");
    }

    public Path pastaChaves() {
        return cofre.pastaChaves();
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

    /** Extrai, cifra e grava o token; devolve o caminho do arquivo (nunca o token). */
    public Path salvar(String urlMoodleMobile) {
        String token = extrair(urlMoodleMobile);
        Path destino = gravarCifrado(token);
        apagarLegado();
        return destino;
    }

    /**
     * Token a usar agora: {@code MOODLE_TOKEN}, senão {@code token.enc} decifrado, senão o arquivo
     * legado em texto puro, que é migrado para {@code token.enc} e apagado.
     */
    public String resolver() {
        String doEnv = env.apply(ENV_TOKEN);
        if (doEnv != null && !doEnv.isBlank()) {
            return doEnv.strip();
        }
        Path cifrado = arquivo();
        if (Files.isRegularFile(cifrado)) {
            String token = cofre.decifrar(ler(cifrado), cifrado);
            apagarLegado(); // token.enc válido prevalece sobre um legado esquecido
            return token;
        }
        Path legado = arquivoLegado();
        if (Files.isRegularFile(legado)) {
            String token = ler(legado);
            if (!token.isEmpty()) {
                gravarCifrado(token); // falhou? lança, e o legado fica intacto
                apagarLegado();
                return token;
            }
        }
        throw new MoodleException(COMO_CONFIGURAR);
    }

    private Path gravarCifrado(String token) {
        Path destino = arquivo();
        String linha = cofre.cifrar(token);
        try {
            Files.createDirectories(destino.getParent());
            CofreToken.gravarAtomico(destino, (linha + "\n").getBytes(StandardCharsets.US_ASCII));
        } catch (IOException e) {
            throw new MoodleException("Não foi possível gravar o token em " + destino + ": "
                    + e.getClass().getSimpleName());
        }
        return destino;
    }

    private void apagarLegado() {
        try {
            Files.deleteIfExists(arquivoLegado());
        } catch (IOException e) {
            throw new MoodleException("Token cifrado gravado, mas não foi possível apagar o arquivo antigo em texto "
                    + "puro " + arquivoLegado() + ". Apague-o manualmente.");
        }
    }

    private static String ler(Path arquivo) {
        try {
            return Files.readString(arquivo, StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            throw new MoodleException("Não foi possível ler " + arquivo + ": " + e.getClass().getSimpleName());
        }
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
