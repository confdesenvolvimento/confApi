package com.confApi.hoteis;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.confApi.db.confManager.hotel.model.ReservaHotelModel;
import com.confApi.db.confManager.reservaHotel.dto.ReservaHotel;
import com.confApi.db.confManager.usuario.Usuario;
import com.confApi.endPoints.usuario.UsuarioApi;
import com.confApi.hoteis.dto.ReservaHotelCancelamentoDto;
import com.confApi.hoteis.model.reserva.CancelarReservaRequestHotelFront;
import com.confApi.hoteis.model.reserva.HotelCarregaModelFront;
import com.confApi.hoteis.model.reserva.ReservarRequestFront;
import com.confApi.hub.hotel.dto.HotelReserva;
import com.confApi.hub.hotel.dto.ReservarRequest;
import com.confApi.hub.hotel.mapper.HotelReservaMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@Component
public class HotelServiceV2 {
    static final int CODIGO_SISTEMA_OMNIBEES = 3;
    static final String PAGAMENTO_HOTELDO_INDISPONIVEL =
            "A forma de pagamento não está habilitada para a cotação HotelDO.";
    private static final ObjectMapper ERROS_HUB = new ObjectMapper();
    private final RestTemplate restTemplate;
    @Autowired private ConfAppService confAppService;
    @Autowired private UsuarioApi usuarioApi;
    @Autowired private HotelClient hotelClient;

    public HotelServiceV2(RestTemplate restTemplate) { this.restTemplate = restTemplate; }

    public HotelReserva efetuarReserva(ReservarRequestFront req) {
        ReservarRequest request = HotelReservaMapper.toHubV2(req);
        HttpEntity<ReservarRequest> entity = new HttpEntity<>(request, headers());
        try {
            return restTemplate.exchange(url(UrlConfig.URL_CONFIANCA_HUB, "api/hotel/efetuarReserva"),
                    HttpMethod.POST, entity, HotelReserva.class).getBody();
        } catch (HttpStatusCodeException ex) {
            ReservaOmnibeesFalha falha = ReservaOmnibeesFalha.interpretar(request, ex);
            if (falha != null) throw falha;
            if (request.getHotelDO() != null && pagamentoHotelDOIndisponivel(ex)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, PAGAMENTO_HOTELDO_INDISPONIVEL);
            }
            throw ex;
        }
    }

    private static boolean pagamentoHotelDOIndisponivel(HttpStatusCodeException erro) {
        if (erro.getRawStatusCode() != HttpStatus.CONFLICT.value()) return false;
        try {
            JsonNode json = ERROS_HUB.readTree(erro.getResponseBodyAsString());
            return json != null && PAGAMENTO_HOTELDO_INDISPONIVEL.equals(json.path("message").asText());
        } catch (JsonProcessingException ex) {
            return false;
        }
    }

    public ReservaHotel criarReservaDB(ReservaHotel pedido) {
        boolean omnibees = pedido.getCodgSistema() != null
                && Integer.valueOf(CODIGO_SISTEMA_OMNIBEES).equals(pedido.getCodgSistema().getCodgSistema());
        try {
            return enviarEConsultarReservaDB(pedido, omnibees);
        } catch (ResourceAccessException | HttpServerErrorException | IllegalStateException erro) {
            if (!omnibees) throw erro;
            // O Manager usa o localizador Omnibees como chave da criação.
            return enviarEConsultarReservaDB(pedido, true);
        }
    }

    private ReservaHotel enviarEConsultarReservaDB(ReservaHotel pedido, boolean omnibees) {
        String rota = omnibees ? "reservaHotel/confirmada-omnibees" : "reservaHotel";
        ReservaHotel criada = restTemplate.exchange(url(UrlConfig.URL_CONFIANCA_MANAGER, rota),
                HttpMethod.POST, new HttpEntity<>(pedido, headers()), ReservaHotel.class).getBody();
        if (criada == null || criada.getCodgReservaHotel() == null || criada.getCodgReservaHotel() <= 0
                || pedido.getLocalizador() == null || !pedido.getLocalizador().equalsIgnoreCase(criada.getLocalizador())) {
            throw new IllegalStateException("O fornecedor retornou a reserva, mas a gravação no Manager não foi confirmada. Não refaça a reserva.");
        }
        ReservaHotelModel referencia = new ReservaHotelModel();
        referencia.setCodgReservaHotelDB(criada.getCodgReservaHotel().longValue());
        referencia.setLocalizador(criada.getLocalizador());
        ReservaHotel confirmada = consultarReservaDB(referencia);
        boolean hotelDO = pedido.getCodgSistema() != null && "HotelDO".equalsIgnoreCase(pedido.getCodgSistema().getNomeSistema());
        Integer statusEsperado = omnibees || hotelDO ? pedido.getStatus() : criada.getStatus();
        if (!java.util.Objects.equals(statusEsperado, confirmada.getStatus())
                || pedido.getCodgReservaPacote() != null && (confirmada.getCodgReservaPacote() == null
                || !java.util.Objects.equals(pedido.getCodgReservaPacote().getCodgPacote(), confirmada.getCodgReservaPacote().getCodgPacote()))) {
            throw new IllegalStateException("A gravação da reserva precisa de conferência no Manager. Não refaça a reserva.");
        }
        if (omnibees && confirmada.getObservacaoOmnibees() == null) {
            confirmada.setObservacaoOmnibees(pedido.getObservacaoOmnibees());
        }
        return confirmada;
    }

    public HotelReserva carregarReserva(HotelCarregaModelFront req) {
        return hotelClient.carregarReserva(req);
    }

    HotelReserva consultarReservaHotelDO(String identificador) {
        return restTemplate.exchange(url(UrlConfig.URL_CONFIANCA_HUB, "api/hotel/carregarReserva"),
                HttpMethod.POST, new HttpEntity<>(Map.of("identificador", identificador, "sistema", "HotelDO"), headers()),
                HotelReserva.class).getBody();
    }

    public Boolean cancelarReserva(CancelarReservaRequestHotelFront req) {
        String resposta = hotelClient.cancelarReserva(req);
        return "Cancelado com sucesso!".equalsIgnoreCase(resposta == null ? null : resposta.trim());
    }

    public ReservaHotel consultarReservaDB(ReservaHotelModel req) {
        if (req == null || req.getCodgReservaHotelDB() == null || req.getCodgReservaHotelDB() <= 0
                || req.getCodgReservaHotelDB() > Integer.MAX_VALUE || req.getLocalizador() == null || req.getLocalizador().isBlank()) {
            throw new IllegalArgumentException("Identificação da reserva de hotel inválida.");
        }
        ReservaHotel registro = restTemplate.exchange(url(UrlConfig.URL_CONFIANCA_MANAGER,
                "reservaHotel/" + req.getCodgReservaHotelDB()), HttpMethod.GET,
                new HttpEntity<Void>(headers()), ReservaHotel.class).getBody();
        if (registro == null || !req.getCodgReservaHotelDB().equals(registro.getCodgReservaHotel() == null
                ? null : registro.getCodgReservaHotel().longValue())
                || !req.getLocalizador().equalsIgnoreCase(registro.getLocalizador())) {
            throw new IllegalStateException("O Manager não confirmou a identificação da reserva de hotel.");
        }
        return registro;
    }

    public void cancelarReservaDB(ReservaHotelModel req) {
        Usuario usuario = usuarioApi.consultaUsuarioByLogin(req.getUsuarioCancelamento());
        if (usuario == null || usuario.getCodgUsuario() == null || usuario.getCodgUsuario() <= 0)
            throw new IllegalArgumentException("Usuário de cancelamento não identificado.");
        ReservaHotelCancelamentoDto pedido = new ReservaHotelCancelamentoDto(req, usuario);
        if (pedido.getDataCancelamento() == null) pedido.setDataCancelamento(new java.util.Date());
        restTemplate.exchange(url(UrlConfig.URL_CONFIANCA_MANAGER, "reservaHotel/cancelar/" + req.getCodgReservaHotelDB()),
                HttpMethod.PUT, new HttpEntity<>(pedido, headers()), Void.class);
        if (!Integer.valueOf(2).equals(consultarReservaDB(req).getStatus())) {
            throw new IllegalStateException("O fornecedor cancelou a reserva, mas o Manager não confirmou a baixa.");
        }
    }

    private HttpHeaders headers() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(confAppService.token().getToken());
        com.confApi.operacao.RastreioReserva.propagar(headers);
        return headers;
    }
    private static String url(String base, String relative) { return base.replaceAll("/+$", "") + "/" + relative; }
}
