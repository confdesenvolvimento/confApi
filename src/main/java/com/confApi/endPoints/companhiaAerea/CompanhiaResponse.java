package com.confApi.endPoints.companhiaAerea;

import com.confApi.db.confManager.companhiaAerea.CompanhiaAerea;
import com.confApi.hub.aereo.CompanhiaHub;
import lombok.Data;

@Data
public class CompanhiaResponse {
    private Integer id = 0;
    private String codigoIata = "";
    private String descricao = "";

    public CompanhiaResponse(CompanhiaHub companhiaHub) {
        this.id = companhiaHub.getId();
        this.codigoIata = companhiaHub.getCodigoIata();
        this.descricao = companhiaHub.getDescricao();
    }

    public CompanhiaResponse(CompanhiaAerea companhia) {
        if (companhia == null) return;
        this.id = companhia.getCodgCompanhiaAerea();
        this.codigoIata = companhia.getIataCia();
        this.descricao = companhia.getNomeCia();
    }
}
