package com.gabrielaraujo.mcp.moodle;

/** Erro de domínio com mensagem já pronta para o usuário (sem token, sem URL). */
public class MoodleException extends RuntimeException {

    public MoodleException(String mensagem) {
        super(mensagem);
    }
}
