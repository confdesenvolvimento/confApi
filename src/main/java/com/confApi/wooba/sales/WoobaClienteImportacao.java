package com.confApi.wooba.sales;

import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class WoobaClienteImportacao {
    private final boolean habilitada;

    WoobaClienteImportacao(@Value("${wooba.customer.import.enabled:${WOOBA_CUSTOMER_IMPORT_ENABLED:false}}") boolean habilitada) {
        this.habilitada = habilitada;
    }

    boolean permite(ReservaAereo reserva) {
        return habilitada || reserva.getClienteWooba() == null;
    }

    boolean habilitada() {
        return habilitada;
    }

    static void validarCliente(ReservaAereo reserva) {
        WoobaClienteContexto cliente = reserva.getClienteWooba();
        if (cliente == null) {
            return;
        }
        if (cliente.idExterno() == null || cliente.idExterno().isBlank() || cliente.idExterno().matches("0+")) {
            throw new WoobaCampoAusenteException(reserva.getLocalizador(), "Context.Customer.Id");
        }
        if (cliente.nome() == null || cliente.nome().isBlank()) {
            throw new WoobaCampoAusenteException(reserva.getLocalizador(), "Context.Customer.Name");
        }
        if (cliente.idExterno().length() > 64 || cliente.nome().length() > 255
                || cliente.idExterno().chars().anyMatch(Character::isISOControl)
                || cliente.nome().chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Identificação do cliente da ApiSales fora do formato aceito.");
        }
    }
}
