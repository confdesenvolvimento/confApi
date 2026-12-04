package com.confApi.endPoints.reservaAereo;

import com.confApi.confApp.ConfAppResp;
import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.confApi.db.confManager.companhiaAerea.CompanhiaAerea;
import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.hub.aereo.ConsultarLocalizadorRequestHub;
import com.confApi.hub.aereo.ConsultarLocalizadorResponseHub;
import com.confApi.hub.aereo.PesquisaRequestAereoHub;
import com.confApi.hub.aereo.PesquisaResponseHub;
import com.confApi.util.TelegramErrorAlert;
import com.confApi.wooba.sales.WoobaAirlineCodeNormalizer;
import com.confApi.wooba.sales.WoobaClienteContexto;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.logging.Level;
import java.util.logging.Logger;

@Service
public class ReservaAereoApi {

    private static final Logger LOG = Logger.getLogger(ReservaAereoApi.class.getName());
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("America/Cuiaba");
    private static final int DIAS_ULTIMAS_RESERVAS = 10;

    @Autowired
    private ConfAppService confAppService;

    @Autowired(required = false)
    private TelegramErrorAlert telegramErrorAlert;

    private final RestTemplate restTemplate;

    public ReservaAereoApi(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    public ConsultarLocalizadorResponseHub reservaAereoConsultaLocalizadorHub(ConsultarLocalizadorRequestHub consultarLocalizadorRequestHub) {
        try {
            ConfAppResp token = confAppService.token();
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_HUB)
                    .path("api/aereo/consultar")
                    .toUriString();

            HttpHeaders headers = defaultHeaders(token.getToken());
            HttpEntity<ConsultarLocalizadorRequestHub> entity =
                    new HttpEntity<>(consultarLocalizadorRequestHub, headers);

            ResponseEntity<ConsultarLocalizadorResponseHub> response = restTemplate.exchange(
                    url,
                    HttpMethod.POST,
                    entity,
                    new ParameterizedTypeReference<ConsultarLocalizadorResponseHub>() {
                    }
            );

            return response.getBody();
        } catch (Exception e) {
            ConsultarLocalizadorResponseHub erro = new ConsultarLocalizadorResponseHub();
            erro.setException(e.getMessage());
            LOG.log(Level.SEVERE, "Erro ao consultar localizador no Hub.", e);
            alertarErro("Erro ao consultar localizador no Hub", e);
            return erro;
        }
    }

    public ReservaAereo reservaAereoConsultaLocalizadorDb(String localizador) {
        try {
            ConfAppResp token = confAppService.token();
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path("/reservaAereo/localizador/" + localizador)
                    .toUriString();

            HttpHeaders headers = defaultHeaders(token.getToken());
            HttpEntity<ReservaAereo> entity =
                    new HttpEntity<>(null, headers);

            ResponseEntity<ReservaAereo> response = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    entity,
                    new ParameterizedTypeReference<ReservaAereo>() {
                    }
            );

            return response.getBody();
        } catch (Exception e) {
            ReservaAereo erro = new ReservaAereo();
            LOG.log(Level.SEVERE, "Erro ao consultar reserva aerea por localizador no Manager: " + localizador, e);
            alertarErro("Erro ao consultar reserva aerea por localizador " + localizador, e);
            return erro;
        }
    }

    public List<ReservaAereo> reservaAereoConsultaLocalizadorDbLista(String localizador) {
        try {
            ConfAppResp token = confAppService.token();
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path("/reservaAereo")
                    .queryParam("localizador", localizador)
                    .toUriString();

            ResponseEntity<List<ReservaAereo>> response = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    new HttpEntity<>(defaultHeaders(token.getToken())),
                    new ParameterizedTypeReference<List<ReservaAereo>>() {
                    }
            );

            return response.getBody() == null ? Collections.emptyList() : response.getBody();
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Erro ao consultar reservas aereas por localizador no Manager: " + localizador, e);
            alertarErro("Erro ao consultar lista de reservas aereas por localizador " + localizador, e);
            return Collections.emptyList();
        }
    }

    public ReservaAereo findByLocalizadorCompanhia(String localizador, CompanhiaAerea companhiaAerea) {
        if (localizador == null || localizador.trim().isEmpty()) {
            return null;
        }

        List<ReservaAereo> reservas = reservaAereoConsultaLocalizadorDbLista(localizador.trim());
        return reservas.stream()
                .filter(reserva -> localizador.trim().equalsIgnoreCase(defaultString(reserva.getLocalizador()).trim()))
                .filter(reserva -> mesmaCompanhia(reserva.getCodgCompanhiaAerea(), companhiaAerea))
                .findFirst()
                .orElse(null);
    }

    public ReservaAereo findByLocalizadorCompanhiaParaSincronizacao(String localizador, CompanhiaAerea companhia) {
        if (localizador == null || localizador.isBlank() || companhia == null) {
            throw new IllegalArgumentException("Localizador e companhia obrigatorios para sincronizacao.");
        }
        ConfAppResp token = confAppService.token();
        String url = UriComponentsBuilder.fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                .path("/reservaAereo").queryParam("localizador", localizador.trim()).toUriString();
        ResponseEntity<List<ReservaAereo>> response = restTemplate.exchange(url, HttpMethod.GET,
                new HttpEntity<>(defaultHeaders(token.getToken())), new ParameterizedTypeReference<List<ReservaAereo>>() {});
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalStateException("Manager nao confirmou a consulta do localizador " + localizador);
        }
        List<ReservaAereo> encontradas = response.getBody().stream()
                .filter(reserva -> localizador.trim().equalsIgnoreCase(defaultString(reserva.getLocalizador()).trim()))
                .filter(reserva -> mesmaCompanhia(reserva.getCodgCompanhiaAerea(), companhia))
                .collect(java.util.stream.Collectors.toList());
        if (encontradas.size() > 1) {
            throw new IllegalStateException("Mais de uma reserva para localizador + companhia: " + localizador);
        }
        if (!encontradas.isEmpty() && (encontradas.get(0).getCodgReservaAereo() == null
                || encontradas.get(0).getCodgReservaAereo() <= 0)) {
            throw new IllegalStateException("Manager retornou reserva sem ID valido para o localizador " + localizador);
        }
        return encontradas.isEmpty() ? null : encontradas.get(0);
    }

    public Integer reconciliarDivisaoWooba(Integer codgReservaOrigem, ReservaAereo destino) {
        ConfAppResp token = confAppService.token();
        String caminho = destino.getClienteWooba() == null
                ? "/reservaAereo/wooba/divisoes" : "/reservaAereo/wooba/divisoes/com-cliente";
        String url = UriComponentsBuilder.fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                .path(caminho).toUriString();
        ResponseEntity<Integer> response = restTemplate.exchange(url, HttpMethod.POST,
                new HttpEntity<>(Map.of("codgReservaOrigem", codgReservaOrigem, "destino", payloadCriacao(destino)),
                        defaultHeaders(token.getToken())), Integer.class);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null || response.getBody() <= 0) {
            throw new IllegalStateException("Manager nao confirmou a divisao para " + destino.getLocalizador());
        }
        return response.getBody();
    }

    public List<ReservaAereo> consultarReservasUsuario(Integer codgUsuario, Integer codgAgencia, String localizador) {
        if (codgUsuario == null) {
            return Collections.emptyList();
        }

        try {
            ConfAppResp token = confAppService.token();
            Date fim = ajustarHorario(new Date(), 23, 59, 59, 999);
            Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone(DEFAULT_ZONE));
            calendar.setTime(fim);
            calendar.add(Calendar.DAY_OF_MONTH, -(DIAS_ULTIMAS_RESERVAS - 1));
            Date inicio = ajustarHorario(calendar.getTime(), 0, 0, 0, 0);
            UriComponentsBuilder builder = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path("/reservaAereo/consultarReservas/localizador")
                    .queryParam("codgUsuario", codgUsuario)
                    .queryParam("inicio", inicio)
                    .queryParam("fim", fim)
                    .queryParam("filtroMinhasReservas", Boolean.TRUE)
                    .queryParam("filtroMinhaAgencia", Boolean.TRUE);

            if (codgAgencia != null) {
                builder.queryParam("codgAgencia", codgAgencia);
            }
            if (localizador != null && !localizador.isBlank()) {
                builder.queryParam("localizador", localizador.trim());
            }

            URI url = builder.build().encode().toUri();
            ResponseEntity<List<ReservaAereo>> response = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    new HttpEntity<>(defaultHeaders(token.getToken())),
                    new ParameterizedTypeReference<List<ReservaAereo>>() {
                    }
            );

            return response.getBody() == null ? Collections.emptyList() : response.getBody();
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Erro ao consultar reservas aereas do usuario no Manager: " + codgUsuario, e);
            alertarErro("Erro ao consultar reservas aereas do usuario " + codgUsuario, e);
            return Collections.emptyList();
        }
    }

    private Date ajustarHorario(Date data, int hora, int minuto, int segundo, int milissegundo) {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone(DEFAULT_ZONE));
        cal.setTime(data);
        cal.set(Calendar.HOUR_OF_DAY, hora);
        cal.set(Calendar.MINUTE, minuto);
        cal.set(Calendar.SECOND, segundo);
        cal.set(Calendar.MILLISECOND, milissegundo);
        return cal.getTime();
    }

    public ReservaAereo criar(ReservaAereo reservaAereo) {
        try {
            ConfAppResp token = confAppService.token();
            boolean comCliente = reservaAereo != null && reservaAereo.getClienteWooba() != null;
            String caminho = comCliente ? "/reservaAereo/wooba/com-cliente" : "/reservaAereo";
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path(caminho)
                    .toUriString();

            ResponseEntity<ReservaAereo> response = restTemplate.exchange(
                    url,
                    HttpMethod.POST,
                    new HttpEntity<>(payloadCriacao(reservaAereo), defaultHeaders(token.getToken())),
                    ReservaAereo.class
            );
            ReservaAereo gravada = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || gravada == null
                    || gravada.getCodgReservaAereo() == null || gravada.getCodgReservaAereo() <= 0) {
                throw new IllegalStateException("Manager nao confirmou a criacao da reserva aerea.");
            }
            Integer idEsperado = comCliente ? reservaAereo.getCodgReservaAereo() : null;
            if (idEsperado != null && idEsperado > 0 && !idEsperado.equals(gravada.getCodgReservaAereo())) {
                throw new IllegalStateException("Manager retornou outra reserva ao confirmar o vinculo do cliente Wooba.");
            }
            return gravada;
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Erro ao gravar reserva no Manager. " + contextoReserva(reservaAereo), e);
            throw e;
        }
    }

    private Object payloadCriacao(ReservaAereo reserva) {
        if (reserva == null || reserva.getClienteWooba() == null) {
            return reserva;
        }
        return new ReservaWoobaPayload(reserva, reserva.getClienteWooba());
    }

    private record ReservaWoobaPayload(@JsonUnwrapped ReservaAereo reserva, WoobaClienteContexto clienteWooba) { }

    public void atualizar(Integer codgReservaAereo, ReservaAereo reservaAereo) {
        try {
            ConfAppResp token = confAppService.token();
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path("/reservaAereo/{id}")
                    .buildAndExpand(codgReservaAereo)
                    .toUriString();

            restTemplate.exchange(
                    url,
                    HttpMethod.PUT,
                    new HttpEntity<>(reservaAereo, defaultHeaders(token.getToken())),
                    Void.class
            );
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Erro ao atualizar reserva aerea no Manager. Id: " + codgReservaAereo, e);
            throw e;
        }
    }

    public void cancelar(Integer codgReservaAereo, Date dataCancelamento, String motivo, Integer codgUsuarioCancelamento) {
        try {
            ConfAppResp token = confAppService.token();
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path("/reservaAereo/cancelar/{id}")
                    .buildAndExpand(codgReservaAereo)
                    .toUriString();

            Map<String, Object> payload = new HashMap<>();
            payload.put("codgReservaAereo", codgReservaAereo);
            payload.put("dataCancelamento", dataCancelamento);
            payload.put("descMotivoCancelamento", motivo);
            payload.put("codgUsuarioCancelamento", codgUsuarioCancelamento);

            restTemplate.exchange(
                    url,
                    HttpMethod.PUT,
                    new HttpEntity<>(payload, defaultHeaders(token.getToken())),
                    Void.class
            );
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Erro ao cancelar reserva aerea no Manager. Id: " + codgReservaAereo, e);
            alertarErro("Erro ao cancelar reserva aerea no Manager. Id " + codgReservaAereo, e);
            throw e;
        }
    }

    public void atualizarStatus(Integer codgReservaAereo, Integer status) {
        try {
            ConfAppResp token = confAppService.token();
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path("/reservaAereo/atualizarReserva/{id}")
                    .buildAndExpand(codgReservaAereo)
                    .toUriString();

            Map<String, Object> payload = new HashMap<>();
            payload.put("codgReservaAereo", codgReservaAereo);
            payload.put("reservaStatus", status);

            restTemplate.exchange(
                    url,
                    HttpMethod.PUT,
                    new HttpEntity<>(payload, defaultHeaders(token.getToken())),
                    Void.class
            );
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Erro ao atualizar status da reserva aerea no Manager. Id: " + codgReservaAereo, e);
            throw e;
        }
    }

    public Boolean consultarPermissaoGrupo(Integer codgUsuarioSolicitante, String loginUsuarioSolicitante) {
        try {
            ConfAppResp token = confAppService.token();
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path("/reservaAereo/grupo/permissao")
                    .queryParam("codgUsuarioSolicitante", codgUsuarioSolicitante)
                    .queryParam("loginUsuarioSolicitante", loginUsuarioSolicitante)
                    .toUriString();

            ResponseEntity<Boolean> response = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    new HttpEntity<>(defaultHeaders(token.getToken())),
                    Boolean.class
            );
            return response.getBody();
        } catch (HttpStatusCodeException e) {
            throw erroManager(e, "consultar permissão de grupo");
        }
    }

    public Boolean consultarGrupo(Integer codgReservaAereo) {
        try {
            ConfAppResp token = confAppService.token();
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path("/reservaAereo/{id}/grupo")
                    .buildAndExpand(codgReservaAereo)
                    .toUriString();

            ResponseEntity<Boolean> response = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    new HttpEntity<>(defaultHeaders(token.getToken())),
                    Boolean.class
            );
            return response.getBody();
        } catch (HttpStatusCodeException e) {
            throw erroManager(e, "consultar identificação de grupo");
        }
    }

    public void atualizarGrupo(Integer codgReservaAereo, GrupoReservaAereoRequest request) {
        try {
            ConfAppResp token = confAppService.token();
            String url = UriComponentsBuilder
                    .fromHttpUrl(UrlConfig.URL_CONFIANCA_MANAGER)
                    .path("/reservaAereo/{id}/grupo")
                    .buildAndExpand(codgReservaAereo)
                    .toUriString();

            restTemplate.exchange(
                    url,
                    HttpMethod.PUT,
                    new HttpEntity<>(request, defaultHeaders(token.getToken())),
                    Void.class
            );
        } catch (HttpStatusCodeException e) {
            throw erroManager(e, "atualizar identificação de grupo");
        }
    }

    private ResponseStatusException erroManager(HttpStatusCodeException e, String operacao) {
        String detalhe = e.getResponseBodyAsString();
        String mensagem = detalhe == null || detalhe.trim().isEmpty()
                ? "Manager recusou a operação."
                : detalhe;
        LOG.log(Level.WARNING, "Erro ao {0} no Manager. Status: {1}",
                new Object[]{operacao, e.getStatusCode().value()});
        return new ResponseStatusException(e.getStatusCode(), mensagem, e);
    }

    private void alertarErro(String mensagem, Exception e) {
        if (telegramErrorAlert != null) {
            telegramErrorAlert.enviar(this, mensagem, e);
        }
    }

    private boolean mesmaCompanhia(CompanhiaAerea left, CompanhiaAerea right) {
        if (left == null || right == null) {
            return false;
        }
        if (left.getIataCia() != null && right.getIataCia() != null) {
            return WoobaAirlineCodeNormalizer.sameIata(left.getIataCia(), right.getIataCia());
        }
        if (left.getCodgCompanhiaAerea() != null && right.getCodgCompanhiaAerea() != null) {
            return left.getCodgCompanhiaAerea().equals(right.getCodgCompanhiaAerea());
        }
        return false;
    }

    private String contextoReserva(ReservaAereo reserva) {
        if (reserva == null) return "Reserva nula";
        return "Localizador=" + reserva.getLocalizador()
                + "; agencia=" + (reserva.getCodgAgencia() == null ? null : reserva.getCodgAgencia().getCodgAgencia())
                + "; usuario=" + (reserva.getCodgUsuarioCriacao() == null ? null : reserva.getCodgUsuarioCriacao().getCodgUsuario())
                + "; sistema=" + (reserva.getCodgSistema() == null ? null : reserva.getCodgSistema().getCodgSistema())
                + "; companhia=" + (reserva.getCodgCompanhiaAerea() == null ? null : reserva.getCodgCompanhiaAerea().getIataCia());
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }

    private HttpHeaders defaultHeaders(String bearerToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(bearerToken);
        return headers;
    }
}
