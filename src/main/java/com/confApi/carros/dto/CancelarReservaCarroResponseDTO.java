package com.confApi.carros.dto;

import lombok.Data;

import java.util.List;

@Data
public class CancelarReservaCarroResponseDTO {
    private String message;
    private String tokenSession;
    private String tokenSessionExpiresIn;
    private List<ErrorResponse> error;
    private Object returnMessage;
    private Boolean success;
    private Boolean pagamentoCancelado;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private Boolean fornecedorConfirmou;
}
