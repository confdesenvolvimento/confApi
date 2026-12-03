package com.confApi.hub.hotel.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.*;


import java.util.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class HotelAcomodacao {
    private String codgPlanoTarifa;
    private String codgRoom;
    private String siglaTipoQuarto;
    private String nomeQuarto;
    private String nomeQuartoExtenso;
    private Boolean isSelecionado = false;
    private String nomeTipoQuarto;
    private String descricaoTipoCama;
    private String regime;
    private String descricaoOferta;
    private String descricaoTipoDeTarifa;
    private String descricaoTipoAcomodacao;
    private TarifaHotel tarifaHotel;
    private Integer vagasDisponiveis = 0;
    private Boolean isPrePagamento = false;
    // null distingue flag omitida de uma confirmacao explicitamente reembolsavel.
    private Boolean isNaoReembolsavel;
    private String formaPagamento;
    private Integer maximoHospedes = 0;
    private Integer minimoHospedes = 0;
    private Integer maximoCriancas = 0;
    private Integer minimoCriancas = 0;
    private List<Hospedes> hospedes;
    private List<HotelTaxasPoliticas> taxasPoliticas = new ArrayList<>();
    private List<HotelPoliticaCancelamento> politicaCancelamento = new ArrayList<>();

    private String sistema;
    private String status;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private JsonNode hotelDO;

    @Override
    public String toString() {
        return "HotelAcomodacao{" +
                "codgPlanoTarifa='" + codgPlanoTarifa + '\'' +
                ", codgRoom='" + codgRoom + '\'' +
                ", siglaTipoQuarto='" + siglaTipoQuarto + '\'' +
                ", nomeQuarto='" + nomeQuarto + '\'' +
                ", nomeQuartoExtenso='" + nomeQuartoExtenso + '\'' +
                ", isSelecionado=" + isSelecionado +
                ", nomeTipoQuarto='" + nomeTipoQuarto + '\'' +
                ", descricaoTipoCama='" + descricaoTipoCama + '\'' +
                ", regime='" + regime + '\'' +
                ", descricaoOferta='" + descricaoOferta + '\'' +
                ", descricaoTipoDeTarifa='" + descricaoTipoDeTarifa + '\'' +
//                ", descricaoTipoAcomodacao='" + descricaoTipoAcomodacao + '\'' +
                ", tarifaHotel=" + tarifaHotel +
                ", vagasDisponiveis=" + vagasDisponiveis +
                ", isPrePagamento=" + isPrePagamento +
                ", isNaoReembolsavel=" + isNaoReembolsavel +
                ", formaPagamento='" + formaPagamento + '\'' +
                ", maximoHospedes=" + maximoHospedes +
                ", minimoHospedes=" + minimoHospedes +
                ", maximoCriancas=" + maximoCriancas +
                ", minimoCriancas=" + minimoCriancas +
                ", hospedes=" + hospedes +
                ", taxasPoliticas=" + taxasPoliticas +
                ", politicaCancelamento=" + politicaCancelamento +
                ", sistema='" + sistema + '\'' +
                ", status='" + status + '\'' +
                '}';
    }
}
