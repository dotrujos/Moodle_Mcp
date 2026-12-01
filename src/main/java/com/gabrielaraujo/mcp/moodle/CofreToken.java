package com.gabrielaraujo.mcp.moodle;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Cifra o token do Moodle para guardar em disco: AES-256-GCM com chave aleatória por gravação,
 * e essa chave cifrada com RSA-OAEP (SHA-256) usando um par RSA-3072 gerado aqui mesmo.
 *
 * <p>Formato: {@code moodle-mcp-enc-v1:<b64 chave AES cifrada>:<b64 IV>:<b64 texto cifrado+tag>}.
 * {@link #decifrar} nunca gera chaves: chave ausente ou errada é erro.
 */
public final class CofreToken {

    static final String PREFIXO = "moodle-mcp-enc-v1";
    static final int BITS_RSA = 3072;
    private static final int BITS_AES = 256;
    private static final int BYTES_IV = 12;
    private static final int BITS_TAG = 128;
    private static final OAEPParameterSpec OAEP = new OAEPParameterSpec(
            "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Restringe acesso a um caminho; falhas são ignoradas por quem chama (melhor esforço). */
    @FunctionalInterface
    interface Restritor {
        void restringir(Path caminho) throws IOException;
    }

    private final Path pastaChaves;
    private final Restritor restritor;

    public CofreToken(Path pastaChaves) {
        this(pastaChaves, CofreToken::restringirAoDono);
    }

    CofreToken(Path pastaChaves, Restritor restritor) {
        this.pastaChaves = pastaChaves;
        this.restritor = restritor;
    }

    public Path pastaChaves() {
        return pastaChaves;
    }

    public Path chavePrivada() {
        return pastaChaves.resolve("chave-privada.pem");
    }

    public Path chavePublica() {
        return pastaChaves.resolve("chave-publica.pem");
    }

    /** Cifra o token, gerando o par RSA se não existir (ou se o existente for inválido). */
    public String cifrar(String token) {
        KeyPair par = garantirPar();
        try {
            SecretKey aes = novaChaveAes();
            byte[] iv = new byte[BYTES_IV];
            RANDOM.nextBytes(iv);
            Cipher gcm = Cipher.getInstance("AES/GCM/NoPadding");
            gcm.init(Cipher.ENCRYPT_MODE, aes, new GCMParameterSpec(BITS_TAG, iv));
            byte[] cifrado = gcm.doFinal(token.getBytes(StandardCharsets.UTF_8));

            Cipher rsa = Cipher.getInstance("RSA/ECB/OAEPPadding");
            rsa.init(Cipher.ENCRYPT_MODE, par.getPublic(), OAEP);
            byte[] chaveCifrada = rsa.doFinal(aes.getEncoded());

            Base64.Encoder b64 = Base64.getEncoder();
            return PREFIXO + ":" + b64.encodeToString(chaveCifrada) + ":" + b64.encodeToString(iv) + ":"
                    + b64.encodeToString(cifrado);
        } catch (GeneralSecurityException e) {
            throw new MoodleException("Falha ao cifrar o token: " + e.getClass().getSimpleName());
        }
    }

    /**
     * Decifra uma linha gerada por {@link #cifrar}. Nunca gera chaves.
     *
     * @param origem arquivo de onde a linha veio (só para a mensagem de erro)
     */
    public String decifrar(String linha, Path origem) {
        String[] partes = linha == null ? new String[0] : linha.strip().split(":", -1);
        if (partes.length != 4 || !PREFIXO.equals(partes[0])) {
            throw falhaDecifrar(origem, "formato desconhecido");
        }
        if (!Files.isRegularFile(chavePrivada())) {
            throw falhaDecifrar(origem, "chave privada não encontrada");
        }
        PrivateKey privada;
        try {
            privada = lerPrivada();
        } catch (IOException | GeneralSecurityException | IllegalArgumentException e) {
            throw falhaDecifrar(origem, "chave privada ilegível");
        }
        try {
            Base64.Decoder b64 = Base64.getDecoder();
            byte[] chaveCifrada = b64.decode(partes[1]);
            byte[] iv = b64.decode(partes[2]);
            byte[] cifrado = b64.decode(partes[3]);

            Cipher rsa = Cipher.getInstance("RSA/ECB/OAEPPadding");
            rsa.init(Cipher.DECRYPT_MODE, privada, OAEP);
            byte[] bytesAes = rsa.doFinal(chaveCifrada);

            Cipher gcm = Cipher.getInstance("AES/GCM/NoPadding");
            gcm.init(Cipher.DECRYPT_MODE, new SecretKeySpec(bytesAes, "AES"), new GCMParameterSpec(BITS_TAG, iv));
            byte[] claro = gcm.doFinal(cifrado);
            Arrays.fill(bytesAes, (byte) 0);
            return new String(claro, StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw falhaDecifrar(origem, "conteúdo adulterado ou chave diferente");
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw falhaDecifrar(origem, "chave não corresponde ao token");
        }
    }

    /** Reusa o par existente se ele for válido; senão gera e grava um novo. */
    KeyPair garantirPar() {
        if (Files.isRegularFile(chavePrivada()) && Files.isRegularFile(chavePublica())) {
            try {
                KeyPair par = new KeyPair(lerPublica(), lerPrivada());
                if (parFunciona(par)) {
                    return par;
                }
            } catch (IOException | GeneralSecurityException | IllegalArgumentException e) {
                // par corrompido: gera outro (só acontece ao gravar um token novo)
            }
        }
        return gerarPar();
    }

    private KeyPair gerarPar() {
        try {
            KeyPairGenerator gerador = KeyPairGenerator.getInstance("RSA");
            gerador.initialize(BITS_RSA, RANDOM);
            KeyPair par = gerador.generateKeyPair();
            Files.createDirectories(pastaChaves);
            gravarAtomico(chavePrivada(), pem("PRIVATE KEY", par.getPrivate().getEncoded()));
            gravarAtomico(chavePublica(), pem("PUBLIC KEY", par.getPublic().getEncoded()));
            restringirMelhorEsforco();
            return par;
        } catch (IOException e) {
            throw new MoodleException("Não foi possível gravar as chaves em " + pastaChaves + ": "
                    + e.getClass().getSimpleName());
        } catch (GeneralSecurityException e) {
            throw new MoodleException("Não foi possível gerar as chaves RSA: " + e.getClass().getSimpleName());
        }
    }

    private void restringirMelhorEsforco() {
        for (Path p : List.of(pastaChaves, chavePrivada(), chavePublica())) {
            try {
                restritor.restringir(p);
            } catch (IOException | RuntimeException e) {
                // endurecimento opcional: segue sem ACL
            }
        }
    }

    private static boolean parFunciona(KeyPair par) {
        try {
            byte[] teste = new byte[16];
            RANDOM.nextBytes(teste);
            Cipher rsa = Cipher.getInstance("RSA/ECB/OAEPPadding");
            rsa.init(Cipher.ENCRYPT_MODE, par.getPublic(), OAEP);
            byte[] cifrado = rsa.doFinal(teste);
            rsa.init(Cipher.DECRYPT_MODE, par.getPrivate(), OAEP);
            return Arrays.equals(teste, rsa.doFinal(cifrado));
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private PrivateKey lerPrivada() throws IOException, GeneralSecurityException {
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(lerPem(chavePrivada())));
    }

    private PublicKey lerPublica() throws IOException, GeneralSecurityException {
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(lerPem(chavePublica())));
    }

    private static SecretKey novaChaveAes() throws GeneralSecurityException {
        KeyGenerator gerador = KeyGenerator.getInstance("AES");
        gerador.init(BITS_AES, RANDOM);
        return gerador.generateKey();
    }

    static byte[] pem(String tipo, byte[] der) {
        String corpo = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
        return ("-----BEGIN " + tipo + "-----\n" + corpo + "\n-----END " + tipo + "-----\n")
                .getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] lerPem(Path arquivo) throws IOException {
        StringBuilder b64 = new StringBuilder();
        for (String linha : Files.readAllLines(arquivo, StandardCharsets.US_ASCII)) {
            if (!linha.startsWith("-----")) {
                b64.append(linha.strip());
            }
        }
        return Base64.getDecoder().decode(b64.toString());
    }

    /** Escreve em {@code <destino>.tmp} e move por cima, para nunca deixar arquivo pela metade. */
    static void gravarAtomico(Path destino, byte[] conteudo) throws IOException {
        Path tmp = destino.resolveSibling(destino.getFileName() + ".tmp");
        Files.write(tmp, conteudo);
        Files.move(tmp, destino, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /** ACL com uma única entrada: controle total para o usuário atual, sem herança do pai. */
    static void restringirAoDono(Path caminho) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(caminho, AclFileAttributeView.class);
        if (view == null) {
            return; // sistema de arquivos sem ACL
        }
        UserPrincipal usuario;
        try {
            usuario = caminho.getFileSystem().getUserPrincipalLookupService()
                    .lookupPrincipalByName(System.getProperty("user.name"));
        } catch (IOException | UnsupportedOperationException e) {
            usuario = view.getOwner();
        }
        Set<AclEntryFlag> flags = Files.isDirectory(caminho)
                ? EnumSet.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                : EnumSet.noneOf(AclEntryFlag.class);
        AclEntry entrada = AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW)
                .setPrincipal(usuario)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(flags)
                .build();
        view.setAcl(List.of(entrada));
    }

    private MoodleException falhaDecifrar(Path origem, String motivo) {
        return new MoodleException("Não foi possível decifrar o token do Moodle (" + motivo + "; token em "
                + origem + ", chaves em " + pastaChaves + "). Configure o token de novo com a tool "
                + "configurar_token ou com  moodle-mcp.exe token \"moodlemobile://token=...\".");
    }
}
