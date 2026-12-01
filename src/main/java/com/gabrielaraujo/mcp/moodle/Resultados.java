package com.gabrielaraujo.mcp.moodle;

import io.quarkus.runtime.annotations.RegisterForReflection;

import java.util.List;

/** Resultados das tools MCP (serializados em JSON). */
public final class Resultados {

    private Resultados() {
    }

    @RegisterForReflection
    public record TokenConfigurado(String arquivo, String mensagem) {
    }

    @RegisterForReflection
    public record Perfil(String nome, long userid, String site, String versaoMoodle) {
    }

    @RegisterForReflection
    public record Curso(long id, String nome, String nomeCurto) {
    }

    @RegisterForReflection
    public record Cursos(int total, List<Curso> cursos) {
    }

    @RegisterForReflection
    public record Prazo(String quando, long diasRestantes, long horasRestantes, String curso, String evento) {
    }

    @RegisterForReflection
    public record Prazos(int dias, int total, List<Prazo> prazos) {
    }

    @RegisterForReflection
    public record Nota(String item, String nota) {
    }

    @RegisterForReflection
    public record Notas(long cursoId, List<Nota> notas) {
    }

    /**
     * @param id use em {@code baixar_arquivos}
     * @param caminho pasta dentro do módulo (ex.: {@code /} ou {@code /listas/})
     * @param publicadoEm ISO-8601 no fuso local; {@code null} se o Moodle não informar
     */
    @RegisterForReflection
    public record Arquivo(String id, String nome, String caminho, long tamanhoBytes, String tipoMime,
            String publicadoEm, String modificadoEm) {
    }

    @RegisterForReflection
    public record Modulo(long id, String tipo, String nome, String descricao, List<Arquivo> arquivos) {
    }

    @RegisterForReflection
    public record Secao(int numero, String nome, String resumo, List<Modulo> modulos) {
    }

    @RegisterForReflection
    public record Conteudo(long cursoId, List<Secao> secoes) {
    }

    @RegisterForReflection
    public record RelatorioDownload(String pasta, int baixados, int pulados, int falhos, List<String> falhas) {
    }

    /** @param status {@code baixado}, {@code pulado} (já existia com o mesmo tamanho) ou {@code falhou} */
    @RegisterForReflection
    public record ItemBaixado(String id, String nome, String caminho, String status, String motivo) {
    }

    @RegisterForReflection
    public record ResultadoSelecao(String pasta, int baixados, int pulados, int falhos, List<ItemBaixado> itens) {
    }
}
