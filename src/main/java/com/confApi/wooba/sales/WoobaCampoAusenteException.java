package com.confApi.wooba.sales;

public class WoobaCampoAusenteException extends IllegalArgumentException {
    private final String localizador;
    private final String campo;

    public WoobaCampoAusenteException(String localizador, String campo) {
        super("Campo ausente na importação Wooba: " + campo);
        this.localizador = localizador;
        this.campo = campo;
    }

    public String getLocalizador() {
        return localizador;
    }

    public String getCampo() {
        return campo;
    }
}
