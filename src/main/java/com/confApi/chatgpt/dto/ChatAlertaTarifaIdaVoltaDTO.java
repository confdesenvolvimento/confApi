package com.confApi.chatgpt.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;

/** A proposta é somente um rascunho para revisão no portal. Datas em ISO-8601. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatAlertaTarifaIdaVoltaDTO(
        String schema,
        String origem,
        String destino,
        String dataIdaInicio,
        String dataIdaFim,
        String dataVoltaInicio,
        String dataVoltaFim,
        int adultos,
        BigDecimal valorAlvo,
        BigDecimal valorAlvoIda,
        BigDecimal valorAlvoVolta) {
}
