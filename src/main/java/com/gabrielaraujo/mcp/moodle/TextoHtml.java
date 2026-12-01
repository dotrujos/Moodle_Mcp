package com.gabrielaraujo.mcp.moodle;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Converte os trechos HTML do Moodle (resumos, descrições) em texto simples e curto. */
public final class TextoHtml {

    public static final int MAX_DESCRICAO = 300;

    private static final Pattern SCRIPT_STYLE = Pattern.compile("(?is)<(script|style)\\b[^>]*>.*?</\\1\\s*>");
    private static final Pattern QUEBRAS = Pattern.compile("(?i)<br\\s*/?>|</(p|div|li|h[1-6]|tr)\\s*>");
    private static final Pattern TAGS = Pattern.compile("<[^>]*>");
    private static final Pattern ENTIDADE = Pattern.compile("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});");
    private static final Pattern ESPACOS = Pattern.compile("[\\s\\u00A0]+");
    private static final Map<String, String> NOMEADAS = Map.of(
            "nbsp", " ", "amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'");

    private TextoHtml() {
    }

    /** Sem tags, entidades decodificadas, espaços colapsados, no máximo {@code max} caracteres. */
    public static String textoSimples(String html, int max) {
        if (html == null || html.isBlank()) {
            return "";
        }
        String s = SCRIPT_STYLE.matcher(html).replaceAll(" ");
        s = QUEBRAS.matcher(s).replaceAll(" ");
        s = TAGS.matcher(s).replaceAll("");
        s = decodificarEntidades(s);
        s = ESPACOS.matcher(s).replaceAll(" ").strip();
        if (s.length() > max) {
            s = s.substring(0, max - 1).strip() + "…";
        }
        return s;
    }

    /** Uma passada só, para {@code &amp;lt;} virar {@code &lt;} e não {@code <}. */
    static String decodificarEntidades(String s) {
        Matcher m = ENTIDADE.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String nome = m.group(1);
            String troca;
            try {
                if (nome.startsWith("#x") || nome.startsWith("#X")) {
                    troca = Character.toString(Integer.parseInt(nome.substring(2), 16));
                } else if (nome.startsWith("#")) {
                    troca = Character.toString(Integer.parseInt(nome.substring(1)));
                } else {
                    troca = NOMEADAS.getOrDefault(nome.toLowerCase(), m.group());
                }
            } catch (IllegalArgumentException e) {
                troca = m.group(); // código fora do Unicode: mantém como veio
            }
            m.appendReplacement(out, Matcher.quoteReplacement(troca));
        }
        m.appendTail(out);
        return out.toString();
    }
}
