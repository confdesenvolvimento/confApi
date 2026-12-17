package com.confApi.chatconfianca.v2;

import lombok.Data;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

/** No agency/user IDs or arbitrary action names can be supplied by the model. */
@Data
public class ChatV2Plan {
    private String intencao;
    // Server-owned IDs: excluded from the semantic schema and never accepted from user parameters.
    private Map<String,Integer> hotelOpcoes = new LinkedHashMap<>();
    private Integer hotelSelecionado;
    private int hotelInteracoes;
    private String hotelConfiguracaoRevisao;
    private Map<String,Integer> reservaHotelOpcoes = new LinkedHashMap<>();
    private Integer reservaHotelSelecionada;
    private int reservaHotelInteracoes;
    private String reservaHotelConfiguracaoRevisao;
    private com.confApi.chatconfianca.hotel.ChatIaHotelListaEstado listaHotelEstado;
    private boolean continuar;
    private String pergunta;
    private String assuntoHandoff;
    // Server-owned task state, never accepted from the semantic schema.
    private String pedidoOperacional;
    private boolean alertaTarifaSolicitado;
    private Long alertaTarifaMensagemOrigemId;
    private java.math.BigDecimal valorAlvoAlertaTarifa;
    private java.math.BigDecimal valorAlvoIdaAlertaTarifa;
    private java.math.BigDecimal valorAlvoVoltaAlertaTarifa;
    private int esclarecimentosSemProgresso;
    private boolean filtroBagagemPendente;
    private List<Map<String,String>> opcoesAereas = new ArrayList<>();
    private Map<String,String> parametros = new LinkedHashMap<>();
    private String fonte = "V2_REGRAS";
    private String resultado = "AGUARDANDO_EXECUCAO";
    private String erro;
    private boolean legado;
    private long atualizadoEm;
    private Integer agencia;
    private Integer usuario;
    public ChatV2Capability capability() { return ChatV2Capability.from(intencao); }
    public static ChatV2Plan of(ChatV2Capability c) {
        ChatV2Plan p=new ChatV2Plan(); p.setIntencao(c.code); return p;
    }
}
