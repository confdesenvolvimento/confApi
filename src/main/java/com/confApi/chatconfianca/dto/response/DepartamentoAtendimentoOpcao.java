package com.confApi.chatconfianca.dto.response;

import com.confApi.chatconfianca.dto.enums.DisponibilidadeAtendimentoHumano;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class DepartamentoAtendimentoOpcao {
    private Long departamentoUnidadeId;
    private Long departamentoId;
    private Long departamentoPaiId;
    private String departamentoPaiNome;
    private String departamentoPaiIcone;
    private String departamentoPaiCorHex;
    private Integer codgUnidade;
    private String nomeExibicao;
    private String icone;
    private String corHex;
    private String mensagemAbertura;
    private Boolean ativo;
    private Boolean possuiAtendente;
    private Boolean atendenteLivre;
    private Boolean permiteHumano;
    private Boolean somenteConfia;
    private DisponibilidadeAtendimentoHumano disponibilidadeHumano;
    private String mensagemDisponibilidade;
    private String motivoIndisponibilidade;
}
