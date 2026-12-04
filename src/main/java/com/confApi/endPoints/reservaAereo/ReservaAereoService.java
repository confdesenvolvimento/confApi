package com.confApi.endPoints.reservaAereo;

import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.endPoints.usuario.UsuarioResponse;
import com.confApi.hub.aereo.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class ReservaAereoService {
    private static final String LOGIN_USUARIO_TECNICO = "api.confplus";

    @Autowired
    private ReservaAereoApi reservaAereoApi;

    public ReservaAereoResponse consultarLocalizador(ReservaAereoConsultarLocalizadorRequest pedido) {
        var hub = reservaAereoApi.reservaAereoConsultaLocalizadorHub(new ConsultarLocalizadorRequestHub(pedido));
        var reservaDb = reservaAereoApi.reservaAereoConsultaLocalizadorDb(pedido.getLocalizador());
        return new ReservaAereoResponse(hub, reservaDb);
    }

    public ReservaAereoResponse consultarLocalizadorParaEmail(ReservaAereoConsultarLocalizadorRequest pedido,
                                                              UsuarioResponse usuario) {
        String localizador = Objects.toString(pedido.getLocalizador(), "").trim().toUpperCase(Locale.ROOT);
        if (!localizador.matches("[A-Z0-9][A-Z0-9._-]{2,44}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe o localizador da reserva aérea.");
        }

        ReservaAereo reservaDb = reservaAereoApi.reservaAereoConsultaLocalizadorDb(localizador);
        if (reservaDb == null || reservaDb.getCodgReservaAereo() == null || reservaDb.getCodgReservaAereo() <= 0
                || !localizador.equalsIgnoreCase(Objects.toString(reservaDb.getLocalizador(), "").trim())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Reserva aérea não encontrada no Manager.");
        }

        ConsultarLocalizadorRequestHub pedidoHub = new ConsultarLocalizadorRequestHub(pedido);
        pedidoHub.setLocalizador(localizador);
        ConsultarLocalizadorResponseHub hub = reservaAereoApi.reservaAereoConsultaLocalizadorHub(pedidoHub);
        if (hub != null && hub.getException() == null && hub.getReservas() != null) {
            List<ReservaHub> confirmadas = hub.getReservas().stream().filter(Objects::nonNull)
                    .filter(r -> localizador.equalsIgnoreCase(Objects.toString(r.getLocalizador(), "").trim()))
                    .toList();
            if (confirmadas.size() == 1) {
                var consultaConfirmada = new ConsultarLocalizadorResponseHub();
                consultaConfirmada.setReservas(confirmadas);
                return new ReservaAereoResponse(consultaConfirmada, reservaDb);
            }
        }

        Integer agencia = usuario.getAgencia() == null ? null : usuario.getAgencia().getCodgAgencia();
        boolean mesmaAgencia = agencia != null && agencia > 0 && reservaDb.getCodgAgencia() != null
                && agencia.equals(reservaDb.getCodgAgencia().getCodgAgencia());
        Integer usuarioId = usuario.getCodgUsuario();
        boolean criador = usuarioId != null && usuarioId > 0 && reservaDb.getCodgUsuarioCriacao() != null
                && usuarioId.equals(reservaDb.getCodgUsuarioCriacao().getCodgUsuario());
        if (!mesmaAgencia && !criador) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Reserva fora do acesso do usuário.");
        }
        if (reservaDb.getTrechos() == null || reservaDb.getTrechos().isEmpty()
                || reservaDb.getTrechos().stream().anyMatch(t -> t == null || t.getVoos() == null
                        || t.getVoos().isEmpty() || t.getVoos().stream().anyMatch(Objects::isNull))) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Itinerário da reserva indisponível no Manager.");
        }
        return ReservaAereoResponse.comItinerarioDoManager(reservaDb);
    }

    public Boolean consultarGrupo(Integer codgReservaAereo) {
        return reservaAereoApi.consultarGrupo(codgReservaAereo);
    }

    public Boolean consultarPermissaoGrupo(Integer codgUsuarioSolicitante, String loginUsuarioSolicitante) {
        validarChamadaTecnica();
        if (codgUsuarioSolicitante == null
                || loginUsuarioSolicitante == null
                || loginUsuarioSolicitante.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Usuário solicitante não informado.");
        }
        return reservaAereoApi.consultarPermissaoGrupo(
                codgUsuarioSolicitante, loginUsuarioSolicitante.trim());
    }

    public void atualizarGrupo(Integer codgReservaAereo, GrupoReservaAereoRequest request) {
        validarChamadaTecnica();
        if (request == null
                || request.getCodgUsuarioSolicitante() == null
                || request.getLoginUsuarioSolicitante() == null
                || request.getLoginUsuarioSolicitante().trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Usuário solicitante não informado.");
        }
        reservaAereoApi.atualizarGrupo(codgReservaAereo, request);
    }

    private void validarChamadaTecnica() {
        org.springframework.security.core.Authentication autenticacao =
                SecurityContextHolder.getContext().getAuthentication();
        if (autenticacao == null || !autenticacao.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Chamada não autenticada.");
        }
        if (autenticacao.getName() == null
                || !LOGIN_USUARIO_TECNICO.equalsIgnoreCase(autenticacao.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Aplicação não autorizada para esta operação.");
        }
    }
}
