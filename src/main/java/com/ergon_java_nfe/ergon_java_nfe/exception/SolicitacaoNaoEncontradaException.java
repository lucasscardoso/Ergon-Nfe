package com.ergon_java_nfe.ergon_java_nfe.exception;

import java.util.UUID;

public class SolicitacaoNaoEncontradaException extends RuntimeException {
    public SolicitacaoNaoEncontradaException(UUID id) {
        super("Solicitação não encontrada: " + id);
    }
}
