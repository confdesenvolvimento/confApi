package com.confApi.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Locale;

final class MobileReservaAerea {
    private MobileReservaAerea() {
    }

    static JsonNode comLocalizadorDaReserva(JsonNode pedido, JsonNode resultado,
                                           MobileSessions.Session sessao, MobileUpstream upstream) {
        if (pedido == null || !(resultado instanceof ObjectNode resposta)
                || !"CONS".equalsIgnoreCase(pedido.path("tipoTarifa").asText("CONS"))) {
            return resultado;
        }

        String localizador = pedido.path("localizador").asText("").trim().toUpperCase(Locale.ROOT);
        if (!localizador.matches("[A-Z0-9][A-Z0-9._-]{2,44}")) {
            return resultado;
        }

        if (resposta.path("reservas") instanceof ArrayNode reservas) {
            for (int i = 0; i < reservas.size(); i++) {
                if (localizador.equalsIgnoreCase(reservas.get(i).path("localizador").asText("").trim())) {
                    if (i > 0) reservas.insert(0, reservas.remove(i));
                    return resposta;
                }
            }
        }

        ArrayNode reservas = resposta.putArray("reservas");
        try {
            JsonNode reserva = upstream.call("manager", "reservaAereo/localizador/" + localizador, "GET", null);
            if (reserva != null && reserva.path("codgReservaAereo").asInt() > 0
                    && localizador.equalsIgnoreCase(reserva.path("localizador").asText("").trim())
                    && pertenceAoUsuario(reserva, sessao.profile)) {
                // O app anterior lê o primeiro localizador para solicitar o PDF. A exceção
                // continua sinalizando que o HUB não confirmou emissão, cancelamento ou assentos.
                reservas.addObject().put("localizador", reserva.path("localizador").asText().trim());
                resposta.put("exception", "RESERVA_NAO_CONFIRMADA_PELO_HUB");
            }
        } catch (MobileFailure e) {
            // A consulta principal continua com a resposta do HUB se o Manager estiver indisponível.
        }
        return resposta;
    }

    private static boolean pertenceAoUsuario(JsonNode reserva, JsonNode perfil) {
        int codgAgencia = perfil.path("agencia").path("codgAgencia").asInt();
        int codgUsuario = perfil.path("id").asInt();
        return (codgAgencia > 0 && codgAgencia == reserva.path("codgAgencia").path("codgAgencia").asInt())
                || (codgUsuario > 0 && codgUsuario == reserva.path("codgUsuarioCriacao").path("codgUsuario").asInt());
    }
}
