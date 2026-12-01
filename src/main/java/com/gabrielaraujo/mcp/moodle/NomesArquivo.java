package com.gabrielaraujo.mcp.moodle;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Nomes de pasta/arquivo vindos do Moodle, seguros para o Windows. */
public final class NomesArquivo {

    public static final int MAX_ARQUIVO = 80;
    public static final int MAX_CURSO = 60;
    private static final int MAX_EXTENSAO = 10;
    private static final Pattern INVALIDOS = Pattern.compile("[<>:\"/\\\\|?*\\p{Cntrl}]");
    private static final Pattern RESERVADOS = Pattern.compile("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?");

    private NomesArquivo() {
    }

    /**
     * Troca {@code <>:"/\|?*} e caracteres de controle por {@code _}, remove {@code ..},
     * apara espaços/pontos finais e limita o comprimento preservando a extensão.
     */
    public static String sanitizar(String nome, int max) {
        String s = nome == null ? "" : nome;
        s = INVALIDOS.matcher(s).replaceAll("_");
        while (s.contains("..")) {
            s = s.replace("..", "");
        }
        s = s.strip().replaceAll("[. ]+$", "");
        if (RESERVADOS.matcher(s).matches()) {
            s = "_" + s;
        }
        if (s.length() > max) {
            int ponto = s.lastIndexOf('.');
            String ext = ponto > 0 && s.length() - ponto <= MAX_EXTENSAO ? s.substring(ponto) : "";
            s = s.substring(0, max - ext.length()).strip() + ext;
        }
        return s.isEmpty() ? "_" : s;
    }

    /** Pasta da seção: {@code NN - <nome>}, para manter a ordem do curso. */
    public static String pastaSecao(int indice, String nomeSecao) {
        return String.format(Locale.ROOT, "%02d - %s", indice, sanitizar(nomeSecao, MAX_ARQUIVO));
    }

    /** {@code nome.ext} → {@code nome (sufixo).ext}. */
    static String comSufixo(String nome, String sufixo) {
        int ponto = nome.lastIndexOf('.');
        String ext = ponto > 0 && nome.length() - ponto <= MAX_EXTENSAO ? nome.substring(ponto) : "";
        String base = nome.substring(0, nome.length() - ext.length());
        return base + " (" + sufixo + ")" + ext;
    }

    /** O caminho final precisa ficar dentro da pasta base. */
    public static boolean dentroDe(Path base, Path alvo) {
        return alvo.toAbsolutePath().normalize().startsWith(base.toAbsolutePath().normalize());
    }

    /**
     * Nomes já usados numa seção (sem diferenciar maiúsculas, como o NTFS). Um nome repetido
     * por outro módulo ganha o id do módulo como sufixo.
     */
    public static final class Secao {
        private final Set<String> usados = new HashSet<>();

        public String reservar(String nomeOriginal, long idModulo) {
            String nome = sanitizar(nomeOriginal, MAX_ARQUIVO);
            if (!usados.add(nome.toLowerCase(Locale.ROOT))) {
                nome = comSufixo(nome, String.valueOf(idModulo));
                int extra = 2;
                while (!usados.add(nome.toLowerCase(Locale.ROOT))) {
                    nome = comSufixo(sanitizar(nomeOriginal, MAX_ARQUIVO), idModulo + "-" + extra++);
                }
            }
            return nome;
        }
    }
}
