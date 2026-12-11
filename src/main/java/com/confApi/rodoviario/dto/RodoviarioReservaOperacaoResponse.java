package com.confApi.rodoviario.dto;

import com.confApi.db.confManager.rodoviario.dto.ReservaRodoviarioDetalheDTO;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class RodoviarioReservaOperacaoResponse {
    private boolean success;
    private String mensagem;
    private String codigo;
    private ReservaRodoviarioDetalheDTO reserva;
    private JsonNode fornecedor;
    private String codigoReservaTemporaria;
    private boolean mergeExecutado;
    private boolean statusAtualizado;
    private boolean requerConferencia;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private Boolean pagamentoCancelado;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private BigDecimal valorAtualizado;
}
