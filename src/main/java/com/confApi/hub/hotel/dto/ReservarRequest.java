package com.confApi.hub.hotel.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.Date;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ReservarRequest {
    private Date dataCriacao;
    private InfoGlobal infoGlobal;
    private String identificador;
    private String status;
    private Date dtCheckIn;
    private Date dtCheckOut;
    private String codgHotel;
    private String codgCidade;
    private List<HotelAcomodacao> acomodacoes;

    private String searchToken;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @ToString.Exclude
    private JsonNode hotelDO;
}
