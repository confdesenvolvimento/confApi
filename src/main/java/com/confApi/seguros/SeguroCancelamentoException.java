package com.confApi.seguros;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class SeguroCancelamentoException extends ResponseStatusException {
    private final String codigo;

    public SeguroCancelamentoException(HttpStatus status, String codigo, String mensagem) {
        super(status, mensagem);
        this.codigo = codigo;
    }

    public String getCodigo() {
        return codigo;
    }
}
