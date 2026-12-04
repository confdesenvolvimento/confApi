package com.confApi.wooba.sales;

import java.io.Serializable;

public record WoobaClienteContexto(String idExterno, String nome) implements Serializable {

    public WoobaClienteContexto {
        idExterno = campo(idExterno);
        nome = campo(nome);
    }

    private static String campo(String valor) {
        return valor == null || valor.isBlank() ? null : valor.strip();
    }
}
