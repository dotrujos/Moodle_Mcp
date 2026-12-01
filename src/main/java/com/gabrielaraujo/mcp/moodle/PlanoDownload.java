package com.gabrielaraujo.mcp.moodle;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Caminho local de cada arquivo de um curso. Percorre sempre o curso inteiro, na ordem do Moodle,
 * para que o nome final (inclusive o sufixo de colisão) seja o mesmo no download completo e no
 * seletivo.
 */
public final class PlanoDownload {

    /** Um arquivo do curso e onde ele fica no disco. {@code valido=false}: caminho escaparia da pasta. */
    public record Item(String id, String nomeOriginal, Path alvo, String fileurl, long filesize, boolean valido) {
    }

    private PlanoDownload() {
    }

    /** {@code <idModulo>:<filepath><filename>}, ex.: {@code 4512:/aula03.pdf}. Estável e único no curso. */
    public static String idArquivo(JsonNode modulo, JsonNode arquivo) {
        String caminho = arquivo.path("filepath").asText("/");
        if (caminho.isEmpty()) {
            caminho = "/";
        }
        return modulo.path("id").asLong() + ":" + caminho + arquivo.path("filename").asText();
    }

    /** @param secoes resposta de {@code core_course_get_contents} */
    public static List<Item> planejar(JsonNode secoes, Path pastaCurso) {
        List<Item> itens = new ArrayList<>();
        int indice = 0;
        for (JsonNode s : secoes) {
            indice++;
            Path pastaSecao = pastaCurso.resolve(NomesArquivo.pastaSecao(indice, s.path("name").asText()));
            NomesArquivo.Secao nomes = new NomesArquivo.Secao();
            for (JsonNode m : s.path("modules")) {
                for (JsonNode a : m.path("contents")) {
                    JsonNode url = a.get("fileurl");
                    if (url == null || url.isNull() || url.asText().isEmpty()) {
                        continue;
                    }
                    String original = a.path("filename").asText();
                    Path alvo = pastaSecao.resolve(nomes.reservar(original, m.path("id").asLong()));
                    itens.add(new Item(idArquivo(m, a), original, alvo, url.asText(), a.path("filesize").asLong(-1),
                            NomesArquivo.dentroDe(pastaCurso, alvo)));
                }
            }
        }
        return itens;
    }
}
