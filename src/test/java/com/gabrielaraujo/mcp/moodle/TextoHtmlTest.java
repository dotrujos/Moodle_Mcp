package com.gabrielaraujo.mcp.moodle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextoHtmlTest {

    static String t(String html) {
        return TextoHtml.textoSimples(html, TextoHtml.MAX_DESCRICAO);
    }

    @Test
    void exemploDoSpec() {
        assertEquals("Aula de 12/03: flip-flops", t("<p>Aula de <b>12/03</b>: flip-flops</p> "));
    }

    @Test
    void removeScriptEStyle() {
        assertEquals("antes depois", t("antes<script type=\"x\">alert('x')</script><style>p{}</style>depois"));
    }

    @Test
    void quebrasViramEspaco() {
        assertEquals("linha 1 linha 2 item", t("linha 1<br/>linha 2<BR><ul><li>item</li></ul>"));
        assertEquals("a b", t("<p>a</p><p>b</p>"));
    }

    @Test
    void entidades() {
        assertEquals("A & B < C > D \"e\" 'f' g", t("A &amp; B &lt; C &gt; D &quot;e&quot; &#39;f&#39;&nbsp;g"));
        assertEquals("ação é", t("a&#231;&#xE3;o &eacute;".replace("&eacute;", "&#233;")));
        assertEquals("&lt; literal", t("&amp;lt; literal"));
        assertEquals("&desconhecida; fica", t("&desconhecida; fica"));
    }

    @Test
    void colapsaEspacos() {
        assertEquals("a b c", t("  a \n\t b  c  "));
    }

    @Test
    void cortaEm300ComReticencias() {
        String r = t("x".repeat(500));
        assertEquals(300, r.length());
        assertTrue(r.endsWith("…"));
        assertEquals("y".repeat(300), t("y".repeat(300)));
    }

    @Test
    void nuloOuVazio() {
        assertEquals("", t(null));
        assertEquals("", t("   "));
        assertEquals("", t("<p></p>"));
    }
}
