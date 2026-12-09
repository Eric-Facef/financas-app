package com.eric.financas.pluggy;

/** Falha ao falar com a Pluggy. status 0 = sem resposta (rede/tempo esgotado). Nunca carrega segredos. */
public class PluggyException extends RuntimeException {

    private final int status;

    public PluggyException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
