package com.confApi.endPoints.seguro.reserva;

import com.confApi.confApp.ConfAppResp;
import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.confApi.db.confManager.seguro.reserva.DTO.CancelamentoRequestDTO;
import com.confApi.db.confManager.seguro.reserva.SeguroReserva;
import com.confApi.hub.telegram.TelegramService;
import com.confApi.hub.telegram.dto.MensagemRequest;
import com.confApi.seguros.SeguroCancelamentoException;
import com.confApi.seguros.dto.FiltroReservaSeguro;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

@Service
public class SeguroReservaAPI {

    private static final Logger LOG =
            Logger.getLogger(SeguroReservaAPI.class.getName());

    private static final String API_ACTION_NAME = "seguroReserva";

    @Autowired
    private RestTemplate restTemplate;

    @Autowired
    private ConfAppService confAppService;

    @Autowired
    public TelegramService telegramService;

    public List<SeguroReserva> findAll() {

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

        try {
            ConfAppResp token = confAppService.token();

            if (token != null && token.getToken() != null) {
                headers.setBearerAuth(token.getToken());
            } else {
                LOG.warning("Token de autenticação não obtido do ConfAppService.");
                return Collections.emptyList();
            }

            HttpEntity<Void> requestEntity = new HttpEntity<>(headers);

            ResponseEntity<List<SeguroReserva>> response =
                    restTemplate.exchange(
                            UrlConfig.URL_CONFIANCA_MANAGER + API_ACTION_NAME + "/findAll",
                            HttpMethod.GET,
                            requestEntity,
                            new ParameterizedTypeReference<List<SeguroReserva>>() {
                            }
                    );

            return response.getBody() != null
                    ? response.getBody()
                    : Collections.emptyList();

        } catch (HttpClientErrorException ex) {
            logErro("Erro no findAll seguro", ex);
            LOG.log(Level.SEVERE, "Erro HTTP ao consultar seguro reserva. Status: " + ex.getStatusCode(), ex
            );
        } catch (Exception ex) {
            logErro("Erro no findAll seguro", ex);
            LOG.log(Level.SEVERE, "Erro inesperado ao consultar seguro reserva", ex);
        }
        return Collections.emptyList();
    }

    public List<SeguroReserva> findFiltros(FiltroReservaSeguro filtroReservaSeguro) {

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

        try {
            ConfAppResp token = confAppService.token();

            if (token != null && token.getToken() != null) {
                headers.setBearerAuth(token.getToken());
            } else {
                LOG.warning("Token de autenticação não obtido do ConfAppService.");
                return Collections.emptyList();
            }

            HttpEntity<FiltroReservaSeguro> requestEntity =
                    new HttpEntity<>(filtroReservaSeguro, headers);

            ResponseEntity<List<SeguroReserva>> response =
                    restTemplate.exchange(
                            UrlConfig.URL_CONFIANCA_MANAGER + API_ACTION_NAME + "/consultarReservas",
                            HttpMethod.POST,
                            requestEntity,
                            new ParameterizedTypeReference<List<SeguroReserva>>() {
                            }
                    );

            return response.getBody() != null
                    ? response.getBody()
                    : Collections.emptyList();

        } catch (HttpClientErrorException ex) {
            LOG.log(Level.SEVERE, "Erro HTTP ao consultar seguro reserva. Status: " + ex.getStatusCode(), ex
            );
        } catch (Exception ex) {
            logErro("Erro no findFiltros seguro", ex);
            LOG.log(Level.SEVERE, "Erro inesperado ao consultar seguro reserva", ex);
        }
        return Collections.emptyList();
    }


    public Optional<SeguroReserva> findById(Integer id) {

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

        try {
            ConfAppResp token = confAppService.token();

            if (token != null && token.getToken() != null) {
                headers.setBearerAuth(token.getToken());
            }

            HttpEntity<Void> requestEntity = new HttpEntity<>(headers);

            ResponseEntity<SeguroReserva> response =
                    restTemplate.exchange(
                            UrlConfig.URL_CONFIANCA_MANAGER + API_ACTION_NAME + "/findById/" + id,
                            HttpMethod.GET,
                            requestEntity,
                            SeguroReserva.class
                    );

            return Optional.ofNullable(response.getBody());

        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();

        } catch (HttpClientErrorException ex) {
            LOG.log(Level.SEVERE,
                    "Erro HTTP ao consultar seguro reserva. Status: " + ex.getStatusCode(),
                    ex);

        } catch (Exception ex) {
            logErro("Erro no findById seguro", ex);
            LOG.log(Level.SEVERE, "Erro inesperado ao consultar seguro reserva", ex);
        }

        return Optional.empty();
    }

    public Optional<SeguroReserva> findByLocalizador(String localizador) {

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

        try {
            ConfAppResp token = confAppService.token();

            if (token != null && token.getToken() != null) {
                headers.setBearerAuth(token.getToken());
            }

            HttpEntity<Void> requestEntity = new HttpEntity<>(headers);

            ResponseEntity<SeguroReserva> response =
                    restTemplate.exchange(
                            UrlConfig.URL_CONFIANCA_MANAGER + API_ACTION_NAME + "/findByLocalizador/" + localizador,
                            HttpMethod.GET,
                            requestEntity,
                            SeguroReserva.class
                    );

            return Optional.ofNullable(response.getBody());

        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();

        } catch (HttpClientErrorException ex) {
            LOG.log(Level.SEVERE,
                    "Erro HTTP ao consultar seguro reserva. Status: " + ex.getStatusCode(),
                    ex);

        } catch (Exception ex) {
            logErro("Erro no findByLocalizador seguro", ex);
            LOG.log(Level.SEVERE, "Erro inesperado ao consultar seguro reserva", ex);
        }

        return Optional.empty();
    }


    public SeguroReserva save(SeguroReserva seguroReserva) {

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        
        try {
            ConfAppResp token = confAppService.token();

            if (token != null && token.getToken() != null) {
                headers.setBearerAuth(token.getToken());
            }

            com.confApi.operacao.RastreioReserva.propagar(headers);
            HttpEntity<SeguroReserva> requestEntity =
                    new HttpEntity<>(seguroReserva, headers);

            ResponseEntity<SeguroReserva> response =
                    restTemplate.exchange(
                            UrlConfig.URL_CONFIANCA_MANAGER + API_ACTION_NAME + "/save",
                            HttpMethod.POST,
                            requestEntity,
                            SeguroReserva.class
                    );

            return response.getBody();

        } catch (HttpClientErrorException ex) {
            LOG.log(Level.SEVERE,
                    "Erro HTTP ao salvar seguro reserva. Status: " + ex.getStatusCode(),
                    ex);

        } catch (Exception ex) {
            logErro("Erro ao salvar reserva seguro", ex);
            LOG.log(Level.SEVERE, "Erro inesperado ao salvar seguro reserva", ex);
        }

        return null;
    }


    public boolean deleteById(Integer id) {

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

        try {
            ConfAppResp token = confAppService.token();

            if (token != null && token.getToken() != null) {
                headers.setBearerAuth(token.getToken());
            }

            HttpEntity<Void> requestEntity = new HttpEntity<>(headers);

            ResponseEntity<Void> response =
                    restTemplate.exchange(
                            UrlConfig.URL_CONFIANCA_MANAGER + API_ACTION_NAME + "/deleteById/" + id,
                            HttpMethod.DELETE,
                            requestEntity,
                            Void.class
                    );

            return response.getStatusCode().is2xxSuccessful();

        } catch (HttpClientErrorException.NotFound ex) {
            return false;

        } catch (HttpClientErrorException ex) {
            LOG.log(Level.SEVERE,
                    "Erro HTTP ao consultar seguro reserva. Status: " + ex.getStatusCode(),
                    ex);

        } catch (Exception ex) {
            logErro("Erro ao deletar reserva seguro", ex);
            LOG.log(Level.SEVERE, "Erro inesperado ao consultar seguro reserva", ex);
        }

        return false;
    }

    public PreparacaoCancelamento prepararCancelamento(CancelamentoRequestDTO pedido, String tokenUsuario) {
        ResponseEntity<PreparacaoCancelamento> resposta = enviarCancelamento(pedido, tokenUsuario, null,
                "/preparar", PreparacaoCancelamento.class);
        PreparacaoCancelamento preparacao = resposta.getBody();
        if (!resposta.getStatusCode().is2xxSuccessful() || preparacao == null
                || !preparacao.jaCancelado() && (preparacao.tentativa() == null
                || !preparacao.tentativa().matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
                || preparacao.jaCancelado() && preparacao.tentativa() != null) {
            throw cancelamentoIndisponivel();
        }
        return preparacao;
    }

    public void cancelarReserva(CancelamentoRequestDTO pedido, String tokenUsuario, String tentativa) {
        if (tentativa == null || tentativa.isBlank()) {
            throw new SeguroCancelamentoException(HttpStatus.CONFLICT, "CANCELAMENTO_EM_CONFERENCIA",
                    "A baixa exige a identificação de uma tentativa de cancelamento.");
        }
        ResponseEntity<Void> resposta = enviarCancelamento(pedido, tokenUsuario, tentativa, "", Void.class);
        if (resposta.getStatusCode() != HttpStatus.NO_CONTENT) throw cancelamentoIndisponivel();
    }

    private <T> ResponseEntity<T> enviarCancelamento(CancelamentoRequestDTO pedido, String tokenUsuario,
            String tentativa, String sufixo, Class<T> tipo) {
        if (tokenUsuario == null || tokenUsuario.isBlank()) {
            throw new SeguroCancelamentoException(HttpStatus.UNAUTHORIZED, "IDENTIDADE_INVALIDA",
                    "Entre novamente para cancelar o seguro.");
        }
        if (pedido == null || pedido.getCodgReserva() == null || pedido.getCodgReserva() <= 0) {
            throw new SeguroCancelamentoException(HttpStatus.BAD_REQUEST, "DADOS_INVALIDOS",
                    "Confira os dados da reserva de seguro.");
        }
        try {
            ConfAppResp token = confAppService.token();
            if (token == null || token.getToken() == null || token.getToken().isBlank()) throw cancelamentoIndisponivel();
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(token.getToken());
            headers.set("X-Usuario-Token", tokenUsuario);
            if (tentativa != null) headers.set("X-Cancelamento-Tentativa", tentativa);
            return restTemplate.exchange(UrlConfig.URL_CONFIANCA_MANAGER + API_ACTION_NAME
                    + "/cancelar/" + pedido.getCodgReserva() + sufixo, HttpMethod.PUT,
                    new HttpEntity<>(pedido, headers), tipo);
        } catch (HttpClientErrorException ex) {
            throw traduzirRecusa(ex);
        } catch (org.springframework.web.client.RestClientException ex) {
            throw cancelamentoIndisponivel();
        }
    }

    private static SeguroCancelamentoException traduzirRecusa(HttpClientErrorException ex) {
        if (ex.getStatusCode() == HttpStatus.UNAUTHORIZED || ex.getStatusCode() == HttpStatus.FORBIDDEN) {
            return new SeguroCancelamentoException(ex.getStatusCode(), "ACESSO_NEGADO",
                    "Sua sessão não autoriza cancelar esta apólice.");
        }
        String codigo;
        try {
            codigo = new com.fasterxml.jackson.databind.ObjectMapper().readTree(ex.getResponseBodyAsString())
                    .path("codigo").asText();
        } catch (com.fasterxml.jackson.core.JsonProcessingException | RuntimeException erro) {
            return cancelamentoIndisponivel();
        }
        String mensagem = switch (codigo) {
            case "SEGURO_VINCULADO_PACOTE" -> "Desvincule esta apólice do pacote antes de cancelar.";
            case "CANCELAMENTO_EM_CONFERENCIA" -> "Há um cancelamento em conferência. Consulte a apólice original antes de repetir.";
            case "ESTORNO_EM_CONFERENCIA" -> "A apólice foi cancelada. Confira o estorno nos recebimentos originais.";
            case "SEGURO_NAO_EMITIDO" -> "A emissão desta apólice ainda não foi confirmada.";
            case "SEGURO_NAO_ENCONTRADO" -> "A reserva de seguro não foi localizada.";
            case "DADOS_INVALIDOS", "IDENTIDADE_INVALIDA" -> "Confira a identificação da reserva e do responsável pelo cancelamento.";
            default -> null;
        };
        return mensagem == null ? cancelamentoIndisponivel()
                : new SeguroCancelamentoException(ex.getStatusCode(), codigo, mensagem);
    }

    private static SeguroCancelamentoException cancelamentoIndisponivel() {
        return new SeguroCancelamentoException(HttpStatus.BAD_GATEWAY, "CANCELAMENTO_NAO_CONFIRMADO",
                "O Manager não confirmou a operação. Consulte a apólice original.");
    }

    public record PreparacaoCancelamento(String tentativa, boolean jaCancelado) { }

    public SeguroReserva atualizarReservaSeguro(SeguroReserva seguroReserva) {

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

        try {
            ConfAppResp token = confAppService.token();

            if (token != null && token.getToken() != null) {
                headers.setBearerAuth(token.getToken());
            }

            HttpEntity<SeguroReserva> requestEntity =
                    new HttpEntity<>(seguroReserva, headers);

            ResponseEntity<SeguroReserva> response = restTemplate.exchange(
                    UrlConfig.URL_CONFIANCA_MANAGER + API_ACTION_NAME + "/updateById/" + seguroReserva.getCodgReservaSeguro(),
                    HttpMethod.PUT,
                    requestEntity,
                    SeguroReserva.class
            );

            return response.getBody();

        } catch (HttpClientErrorException ex) {
            LOG.log(Level.SEVERE,
                    "Erro HTTP ao cancelar reserva. Status: " + ex.getStatusCode(),
                    ex);
            return null;

        } catch (Exception ex) {
            logErro("Erro ao atualizar reserva seguro", ex);
            LOG.log(Level.SEVERE, "Erro inesperado ao cancelar reserva", ex);
            return null;
        }
    }

    private void logErro(String mensagem, Exception e) {
        MensagemRequest msg = new MensagemRequest(mensagem + ": " + e.getMessage());
        msg.setMetodo(Thread.currentThread().getStackTrace()[2].getMethodName());
        msg.setClasse(this.getClass().getSimpleName());
        msg.setProjeto("CONFAPI");

        telegramService.enviarLogDeErros(msg);
    }
}




