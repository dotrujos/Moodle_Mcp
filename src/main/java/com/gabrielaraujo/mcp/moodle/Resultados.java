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

    @RegisterForReflection
    public record Arquivo(String nome, long tamanhoBytes) {
    }

    @RegisterForReflection
    public record Modulo(String tipo, String nome, List<Arquivo> arquivos) {
    }

    @RegisterForReflection
    public record Secao(String nome, List<Modulo> modulos) {
    }

    @RegisterForReflection
    public record Conteudo(long cursoId, List<Secao> secoes) {
    }

    @RegisterForReflection
    public record RelatorioDownload(String pasta, int baixados, int pulados, int falhos, List<String> falhas) {
    }
}
