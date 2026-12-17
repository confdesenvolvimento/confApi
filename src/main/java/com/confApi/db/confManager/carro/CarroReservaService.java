package com.confApi.db.confManager.carro;

import com.confApi.carros.dto.*;
import com.confApi.confApp.ConfAppResp;
import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.confApi.db.confManager.carro.dto.CancelamentoCarroRequestDTO;
import com.confApi.db.confManager.carro.dto.SalvarReservaCarroRequestDTO;
import com.confApi.db.confManager.carro.dto.SalvarReservaCarroResponseDTO;
import com.confApi.db.confManager.recebimento.Recebimento;
import com.confApi.db.confManager.sistema.Sistema;
import com.confApi.hub.carro.HubCarroClient;
import com.confApi.hub.telegram.TelegramService;
import com.confApi.hub.telegram.dto.MensagemRequest;
import com.confApi.model.RecebimentoModel;
import com.confApi.recebimento.PagamentoRedeEmConferencia;
import com.confApi.recebimento.RecebimentoService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import com.confApi.operacao.DivergenciaOperacao;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
public class CarroReservaService {

    private static final Logger LOG = LoggerFactory.getLogger(CarroReservaService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestTemplate restTemplate;

    @Autowired
    private ConfAppService confAppService;

    @Autowired
    private RecebimentoService recebimentoService;

    @Autowired
    private HubCarroClient hubCarroClient;

    @Autowired
    public TelegramService telegramService;

    public CarroReservaService(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    public List<CarroReserva> findAllReservas() {
        try {
            ConfAppResp token = confAppService.token();

            HttpHeaders headers = defaultHeaders(token.getToken());

            HttpEntity<Void> entity = new HttpEntity<>(headers);

            ResponseEntity<List<CarroReserva>> response =
                    restTemplate.exchange(
                            UrlConfig.URL_CONFIANCA_MANAGER + "carroReserva/findAll",
                            HttpMethod.GET,
                            entity,
                            new ParameterizedTypeReference<List<CarroReserva>>() {
                            }
                    );

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return response.getBody();
            }

            return Collections.emptyList();

        } catch (Exception e) {
            logErro("Erro no findAllReservas carro", e);
            return Collections.emptyList();
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public CarroReservaOperacaoResponseDTO reservar(CarroCompraModel req) {
        Recebimento recebimento = null;
        String localizadorConfirmado = null;

        try {
            if (req == null || req.getReservaCarro() == null) {
                return CarroReservaOperacaoResponseDTO.erro(
                        "ERRO: Dados da reserva de carro não informados."
                );
            }

            if (req.getRecebimento() == null) {
                return CarroReservaOperacaoResponseDTO.erro(
                        "ERRO: Dados de recebimento não informados."
                );
            }

            System.out.println("Criando recebimento::");

            /*
             * 1. Cria recebimento.
             */
            recebimento = recebimentoService.criarRecebimento(req);

            if (recebimento != null && Integer.valueOf(3).equals(recebimento.getStatus())) {
                throw PagamentoRedeEmConferencia.doRecebimento(recebimento);
            }
            if (recebimento == null
                    || recebimento.getCodgRecebimento() == null
                    || !Integer.valueOf(1).equals(recebimento.getStatus())) {

                return CarroReservaOperacaoResponseDTO.erro(
                        "ERRO: O pagamento não foi confirmado."
                );
            }

            /*
             * Mantém o ID do recebimento sem perder os valores calculados no front.
             * O recebimento do front já contém o total da reserva com extras.
             */
            RecebimentoModel recebimentoRequest = req.getRecebimento();

            if (recebimentoRequest == null) {
                recebimentoRequest = new RecebimentoModel();
            }

            recebimentoRequest.setCodgRecebimento(recebimento.getCodgRecebimento());

            if (recebimentoRequest.getValorPagamento() == null
                    || recebimentoRequest.getValorPagamento() <= 0) {

                recebimentoRequest.setValorPagamento(recebimento.getValrRecebimento());
            }

            if (recebimentoRequest.getValorEntrada() == null
                    || recebimentoRequest.getValorEntrada() <= 0) {

                recebimentoRequest.setValorEntrada(recebimento.getValrEntrada());
            }

            req.setRecebimento(recebimentoRequest);

            System.out.println("Reserva no fornecedor::");

            /*
             * 2. Reserva/emite no fornecedor.
             * HubCarroClient continua retornando o DTO do fornecedor internamente.
             */
            List<EmitirCarroResponseDTO> emissoes =
                    hubCarroClient.reservar(req.getReservaCarro());

            EmitirCarroResponseDTO emissao = obterPrimeiraEmissaoValida(emissoes);
            if (emissao == null) {
                if (!recusaFornecedorConfirmada(emissoes)) {
                    throw PagamentoRedeEmConferencia.doRecebimento(recebimento);
                }
                recebimentoService.cancelarRecebimento(recebimento);

                return CarroReservaOperacaoResponseDTO.erro(
                        mensagemErroEmissao(emissoes)
                );
            }

            localizadorConfirmado = emissao.getLocalizador();

            /*
             * 3. Consulta a reserva emitida no fornecedor para recuperar dados completos.
             */
            ReservarCarroResponseDTO reservaConsultada =
                    consultarReservaEmitida(emissao, req);

            if (reservaConsultada == null || reservaConsultada.getReservaCarro() == null) {
                return pendenteManager(localizadorConfirmado);
            }

            System.out.println("Salva no Manager::");

            /*
             * 4. Salva no Manager.
             */
            SalvarReservaCarroResponseDTO reservaSalva =
                    salvarReservaCompletaNoManager(reservaConsultada, req);

            if (reservaSalva == null || reservaSalva.getCodgReservaCarro() == null) {
                return pendenteManager(localizadorConfirmado);
            }

            /*
             * 5. Busca no Manager a reserva salva, que vira o contrato do front.
             */
            CarroReservaDetalheDTO detalhe =
                    buscarReservaDetalheNoManager(reservaSalva.getCodgReservaCarro());

            if (detalhe == null || detalhe.getCarroReserva() == null) {
                return pendenteManager(localizadorConfirmado);
            }

            return CarroReservaOperacaoResponseDTO.sucesso(detalhe);

        } catch (PagamentoRedeEmConferencia pendente) {
            throw pendente;
        } catch (Exception e) {
            logErro("Erro no reservar carro", e);
            if (localizadorConfirmado != null) return pendenteManager(localizadorConfirmado);
            if (recebimento != null && recebimento.getCodgRecebimento() != null) {
                throw PagamentoRedeEmConferencia.doRecebimento(recebimento);
            }

            return CarroReservaOperacaoResponseDTO.erro(
                    "ERRO: Não foi possível concluir a reserva de carro."
            );
        }
    }

    private CarroReservaDetalheDTO buscarReservaDetalheNoManager(Integer codgReservaCarro) {
        if (codgReservaCarro == null) {
            return null;
        }

        ConfAppResp token = confAppService.token();

        HttpHeaders headers = defaultHeaders(token.getToken());

        HttpEntity<Void> entity = new HttpEntity<>(headers);

        ResponseEntity<CarroReservaDetalheDTO> response =
                restTemplate.exchange(
                        UrlConfig.URL_CONFIANCA_MANAGER
                                + "carroReserva/detalhe/"
                                + codgReservaCarro,
                        HttpMethod.GET,
                        entity,
                        CarroReservaDetalheDTO.class
                );

        return response.getBody();
    }

    private EmitirCarroResponseDTO obterPrimeiraEmissaoValida(List<EmitirCarroResponseDTO> emissoes) {
        if (emissoes == null || emissoes.isEmpty()) {
            return null;
        }

        for (EmitirCarroResponseDTO emissao : emissoes) {
            if (emissao == null) {
                continue;
            }

            if (Boolean.FALSE.equals(emissao.getSuccess())) {
                continue;
            }

            if (emissao.getError() != null && !emissao.getError().isEmpty()) {
                continue;
            }

            if (!isBlank(emissao.getLocalizador())) {
                return emissao;
            }
        }

        return null;
    }

    public List<CancelarReservaCarroResponseDTO> cancelarReserva(CancelarCarroModel req, String tokenUsuario) {
        boolean fornecedorConfirmou = false;
        try {
            if (req == null || req.getCancelarReservaCarroRequestDTO() == null
                    || isBlank(req.getCancelarReservaCarroRequestDTO().getLocalizador())) {
                return erroCancelamento("ERRO: Dados de cancelamento não informados.");
            }
            if (isBlank(tokenUsuario)) {
                return erroCancelamento("Entre novamente para cancelar a reserva de carro.");
            }
            var pedidoHub = req.getCancelarReservaCarroRequestDTO();
            String sistema = pedidoHub.getSistema() != null ? pedidoHub.getSistema().getNome() : null;
            if (!"MB".equals(sistema) && !"Mobility".equals(sistema)) {
                return erroCancelamento("Confira o sistema da reserva de carro antes de cancelar.");
            }
            HttpHeaders headers = defaultHeaders(confAppService.token().getToken());
            headers.set("X-Usuario-Token", tokenUsuario);
            PreparacaoCancelamento preparo;
            try {
                preparo = prepararCancelamentoNoManager(req, headers);
            } catch (HttpClientErrorException ex) {
                return erroCancelamento(mensagemRecusaCancelamentoManager(ex));
            }
            if (preparo == null || preparo.codgReservaCarro() == null || preparo.codgReservaCarro() <= 0
                    || (req.getCodgReservaCarro() != null && !req.getCodgReservaCarro().equals(preparo.codgReservaCarro()))) {
                return erroCancelamento("Não foi possível confirmar a reserva antes de cancelar.");
            }
            if (Boolean.TRUE.equals(preparo.jaCancelado())) {
                var cancelado = new CancelarReservaCarroResponseDTO();
                cancelado.setSuccess(true);
                cancelado.setPagamentoCancelado(true);
                return List.of(cancelado);
            }
            if (!Boolean.FALSE.equals(preparo.jaCancelado()) || isBlank(preparo.tentativaId())) {
                return erroCancelamento("Não foi possível confirmar a reserva antes de cancelar.");
            }

            List<CancelarReservaCarroResponseDTO> resultadoHub =
                    hubCarroClient.cancelarReserva(pedidoHub);

            if (resultadoHub == null || resultadoHub.isEmpty()) {
                return erroCancelamento("O fornecedor não confirmou o cancelamento da reserva. Consulte a reserva antes de repetir.");
            }

            boolean confirmado = true;
            java.util.Set<String> mensagens = new java.util.LinkedHashSet<>();
            for (CancelarReservaCarroResponseDTO resultado : resultadoHub) {
                if (resultado == null || !Boolean.TRUE.equals(resultado.getSuccess())
                        || (resultado.getError() != null && !resultado.getError().isEmpty())) {
                    confirmado = false;
                    if (resultado != null) {
                        String mensagem = CarroErroMensagem.obter(resultado.getError(),
                                resultado.getReturnMessage(), resultado.getMessage(), "");
                        if (!mensagem.isEmpty()) mensagens.add(mensagem);
                    }
                }
            }
            if (!confirmado) {
                if (recusaPorIpNaoInformado(resultadoHub)) {
                    liberarCancelamentoRecusado(preparo, headers);
                    return erroCancelamento(String.join(" | ", mensagens));
                }
                String detalhe = mensagens.isEmpty() ? "O fornecedor não confirmou o cancelamento da reserva." : String.join(" | ", mensagens);
                return erroCancelamento(detalhe + " Consulte a reserva antes de repetir.");
            }

            fornecedorConfirmou = true;
            boolean pagamentoCancelado = cancelarReservaNoManager(req, preparo, headers);
            resultadoHub.forEach(resultado -> resultado.setPagamentoCancelado(pagamentoCancelado));

            return resultadoHub;

        } catch (Exception e) {
            logErro("Erro no cancelar reserva carro", e);
            if (fornecedorConfirmou) {
                var pendente = erroCancelamento("O fornecedor confirmou o cancelamento, mas não foi possível atualizar "
                        + "a reserva no sistema. Consulte a reserva para sincronizar o status.");
                pendente.get(0).setFornecedorConfirmou(true);
                return pendente;
            }
            return erroCancelamento("O cancelamento do carro não foi confirmado. Consulte a reserva antes de repetir.");
        }
    }

    private record PedidoPreparacaoCancelamento(Integer codgReservaCarro, String localizadorLocadora) { }

    private record PreparacaoCancelamento(Integer codgReservaCarro, String tentativaId, Boolean jaCancelado) { }

    private PreparacaoCancelamento prepararCancelamentoNoManager(CancelarCarroModel req, HttpHeaders headers) {
        var pedido = new PedidoPreparacaoCancelamento(req.getCodgReservaCarro(), req.getCancelarReservaCarroRequestDTO().getLocalizador());
        return restTemplate.exchange(UrlConfig.URL_CONFIANCA_MANAGER + "carroReserva/cancelamento/preparar",
                HttpMethod.POST, new HttpEntity<>(pedido, headers), PreparacaoCancelamento.class).getBody();
    }

    private static String mensagemRecusaCancelamentoManager(HttpClientErrorException ex) {
        if (ex.getStatusCode() == HttpStatus.UNAUTHORIZED) return "Entre novamente para cancelar a reserva de carro.";
        if (ex.getStatusCode() == HttpStatus.FORBIDDEN) return "Sua sessão não tem acesso a esta reserva de carro.";
        if (ex.getStatusCode() == HttpStatus.NOT_FOUND) return "A reserva de carro não foi encontrada.";
        if (ex.getStatusCode() == HttpStatus.CONFLICT) {
            try {
                JsonNode corpo = JSON.readTree(ex.getResponseBodyAsString());
                if (corpo != null) {
                    return switch (corpo.path("codigo").asText()) {
                        case "CARRO_VINCULADO_PACOTE" -> "Desvincule a locação do pacote antes de cancelar ou estornar.";
                        case "CANCELAMENTO_EM_CONFERENCIA" -> "O cancelamento da locação está em conferência. Consulte a reserva antes de repetir.";
                        case "ESTORNO_EM_CONFERENCIA" -> "A locação foi cancelada. Consulte os recebimentos para acompanhar o estorno.";
                        default -> "Confira os dados e a situação da reserva de carro antes de cancelar.";
                    };
                }
            } catch (JsonProcessingException exResposta) {
                return "Confira os dados e a situação da reserva de carro antes de cancelar.";
            }
        }
        return "Não foi possível validar o cancelamento da reserva de carro.";
    }

    private static boolean recusaPorIpNaoInformado(List<CancelarReservaCarroResponseDTO> resultados) {
        if (resultados.size() != 1) return false;
        var resposta = resultados.get(0);
        if (resposta == null || !Boolean.FALSE.equals(resposta.getSuccess())
                || resposta.getError() == null || resposta.getError().size() != 1) return false;
        var erro = resposta.getError().get(0);
        return erro != null && "It is mandatory to send the IP.".equals(erro.getErrorDescription());
    }

    private void liberarCancelamentoRecusado(PreparacaoCancelamento preparo, HttpHeaders headers) {
        var pedido = Map.of("codgReservaCarro", preparo.codgReservaCarro(), "tentativaId", preparo.tentativaId());
        restTemplate.exchange(UrlConfig.URL_CONFIANCA_MANAGER + "carroReserva/cancelamento/recusar",
                HttpMethod.POST, new HttpEntity<>(pedido, headers), Void.class);
    }

    private boolean cancelarReservaNoManager(CancelarCarroModel req, PreparacaoCancelamento preparo, HttpHeaders headers) {
        CancelamentoCarroRequestDTO dto = new CancelamentoCarroRequestDTO();

        dto.setCodgReserva(preparo.codgReservaCarro());
        dto.setTentativaId(preparo.tentativaId());
        dto.setLocalizador(req.getCancelarReservaCarroRequestDTO().getLocalizador());
        dto.setDescricaoMotivoCancelamento(req.getDescricaoMotivoCancelamento());

        HttpEntity<CancelamentoCarroRequestDTO> entity =
                new HttpEntity<>(dto, headers);

        var resposta = restTemplate.exchange(
                UrlConfig.URL_CONFIANCA_MANAGER + "carroReserva/cancelar",
                HttpMethod.PUT,
                entity,
                Void.class
        );
        return resposta.getStatusCode() == HttpStatus.NO_CONTENT;
    }

    private List<CancelarReservaCarroResponseDTO> erroCancelamento(String mensagem) {
        CancelarReservaCarroResponseDTO response =
                new CancelarReservaCarroResponseDTO();

        response.setSuccess(false);
        response.setMessage(mensagem);
        response.setReturnMessage(mensagem);

        return Collections.singletonList(response);
    }

    private ReservarCarroResponseDTO consultarReservaEmitida(EmitirCarroResponseDTO emissao, CarroCompraModel req) {
        if (emissao == null || isBlank(emissao.getLocalizador())) {
            return null;
        }

        String token = !isBlank(emissao.getTokenSession())
                ? emissao.getTokenSession()
                : req.getReservaCarro().getToken();

        ConsultarReservaCarroRequestDTO consultarRequest =
                new ConsultarReservaCarroRequestDTO();

        consultarRequest.setLocalizador(emissao.getLocalizador());
        consultarRequest.setToken(token);
        consultarRequest.setSistema(req.getReservaCarro().getSistema());

        List<ReservarCarroResponseDTO> consultas =
                hubCarroClient.consultarReserva(consultarRequest);

        if (consultas == null || consultas.isEmpty()) {
            return null;
        }

        for (ReservarCarroResponseDTO consulta : consultas) {
            if (consulta != null && consulta.getReservaCarro() != null) {
                return consulta;
            }
        }

        return null;
    }

    public CarroReservaOperacaoResponseDTO consultarReserva(ConsultarReservaCarroRequestDTO req) {
        try {
            if (req == null || isBlank(req.getLocalizador())) {
                return CarroReservaOperacaoResponseDTO.erro(
                        "ERRO: Localizador da reserva de carro não informado."
                );
            }

            /*
             * 1. Busca reserva salva no Manager.
             */
            CarroReservaDetalheDTO detalheBanco =
                    buscarReservaDetalhePorLocalizadorNoManager(req.getLocalizador());

            if (detalheBanco == null || detalheBanco.getCarroReserva() == null) {
                return CarroReservaOperacaoResponseDTO.erro(
                        "ERRO: Reserva de carro não encontrada no banco."
                );
            }

            /*
             * 2. Consulta fornecedor.
             * Atenção: se não tiver token, não dá para garantir consulta no fornecedor.
             */
            ReservarCarroResponseDTO reservaFornecedor =
                    consultarReservaFornecedor(req);

            if (reservaFornecedor == null || reservaFornecedor.getReservaCarro() == null) {
                return CarroReservaOperacaoResponseDTO.sucesso(
                        detalheBanco,
                        null,
                        false,
                        false
                );
            }

            /*
             * 3. Monta dados vivos do fornecedor.
             */
            CarroFornecedorDadosDTO fornecedorDTO =
                    montarDadosFornecedor(reservaFornecedor);

            /*
             * 4. Compara status fornecedor x banco.
             */
            var reservaBanco = detalheBanco.getCarroReserva();
            boolean canceladaNoFornecedor = Integer.valueOf(2).equals(fornecedorDTO.getStatusReservaFornecedor());
            if (canceladaNoFornecedor && !identificaMesmaReserva(reservaFornecedor.getReservaCarro(), reservaBanco)) {
                return CarroReservaOperacaoResponseDTO.sucesso(detalheBanco, null, false, false);
            }
            boolean statusDiferente = statusDiferenteBancoFornecedor(detalheBanco, fornecedorDTO);
            boolean pagamentoPendente = canceladaNoFornecedor
                    && (!Integer.valueOf(2).equals(reservaBanco.getStatusPagamentoCliente())
                        || reservaBanco.getRecebimentos() != null && reservaBanco.getRecebimentos().stream()
                                .anyMatch(r -> r != null && Integer.valueOf(1).equals(r.getStatus())));
            if (statusDiferente || pagamentoPendente) {
                try {
                    atualizarStatusReservaNoManager(detalheBanco.getCodgReservaCarro(), fornecedorDTO);
                    var atualizado = buscarReservaDetalheNoManager(detalheBanco.getCodgReservaCarro());
                    if (atualizado != null && atualizado.getCarroReserva() != null) {
                        detalheBanco = atualizado;
                    } else if (canceladaNoFornecedor) {
                        return CarroReservaOperacaoResponseDTO.sucesso(detalheBanco, fornecedorDTO, false, false);
                    }
                } catch (RestClientException ex) {
                    if (!canceladaNoFornecedor) throw ex;
                    logErro("Cancelamento confirmado no fornecedor, sincronização do carro pendente", ex);
                    return CarroReservaOperacaoResponseDTO.sucesso(detalheBanco, fornecedorDTO, false, false);
                }
            }

            /*
             * 6. Retorna banco + dados vivos do fornecedor.
             */
            return CarroReservaOperacaoResponseDTO.sucesso(
                    detalheBanco,
                    fornecedorDTO,
                    true,
                    statusDiferente
            );

        } catch (Exception e) {
            logErro("Erro no consultar reserva carro", e);
            return CarroReservaOperacaoResponseDTO.erro(
                    "ERRO: Não foi possível consultar a reserva de carro."
            );
        }
    }

    private ReservarCarroResponseDTO consultarReservaFornecedor(ConsultarReservaCarroRequestDTO req) {
        if (req == null || isBlank(req.getLocalizador())) {
            return null;
        }

        /*
         * Se o token for obrigatório no HUB, este ponto precisa estar preenchido.
         * Para reservas abertas pela tela geral, considere salvar tokenSession no banco.
         */
//        if (isBlank(req.getToken())) {
//            return null;
//        }

        List<ReservarCarroResponseDTO> responseFornecedor =
                hubCarroClient.consultarReserva(req);

        System.out.println("responseFornecedor:: " + responseFornecedor);

        if (responseFornecedor == null || responseFornecedor.isEmpty()) {
            return null;
        }

        for (ReservarCarroResponseDTO response : responseFornecedor) {
            if (response == null) {
                continue;
            }

            if (Boolean.FALSE.equals(response.getSuccess())) {
                continue;
            }

            if (response.getError() != null && !response.getError().isEmpty()) {
                continue;
            }

            if (response.getReservaCarro() != null) {
                return response;
            }
        }

        return null;
    }

    private CarroFornecedorDadosDTO montarDadosFornecedor(ReservarCarroResponseDTO fornecedor) {
        CarroFornecedorDadosDTO dto = new CarroFornecedorDadosDTO();

        if (fornecedor == null) {
            return dto;
        }

        CarroBookingHub reservaFornecedor = fornecedor.getReservaCarro();

        if (reservaFornecedor != null) {
            dto.setBookingStatus(reservaFornecedor.getBookingStatus());
            dto.setPagamentoStatus(reservaFornecedor.getPagamentoStatus());

            dto.setStatusReservaFornecedor(
                    mapStatusReservaFornecedor(reservaFornecedor.getBookingStatus())
            );

            dto.setStatusPagamentoFornecedor(
                    mapStatusReservaFornecedor(reservaFornecedor.getPagamentoStatus())
            );

            dto.setTermosECondicoes(reservaFornecedor.getTermosECondicoes());
            dto.setUrlVoucherPT(reservaFornecedor.getUrlVoucherPT());
            dto.setUrlVoucherUS(reservaFornecedor.getUrlVoucherUS());

            dto.setRestricao(reservaFornecedor.getRestricao());
            dto.setRestricaoUS(reservaFornecedor.getRestricaoUS());

            CarroBookingLojaHub lojaRetirada =
                    buscarLojaFornecedor(reservaFornecedor, true);

            CarroBookingLojaHub lojaDevolucao =
                    buscarLojaFornecedor(reservaFornecedor, false);

            dto.setTelefoneLojaRetirada(
                    lojaRetirada != null ? lojaRetirada.getTelefone() : null
            );

            dto.setTelefoneLojaDevolucao(
                    lojaDevolucao != null ? lojaDevolucao.getTelefone() : null
            );


        }

        dto.setRegrasCancelamento(fornecedor.getRegrasCancelamento());
        dto.setUrlTravelFlow(fornecedor.getUrlTravelFlow());
        dto.setPolicies(montarPolicies(fornecedor.getPolicies()));

        return dto;
    }

    private CarroBookingLojaHub buscarLojaFornecedor(CarroBookingHub reservaFornecedor, boolean lojaRetirada) {

        if (reservaFornecedor == null
                || reservaFornecedor.getLojas() == null
                || reservaFornecedor.getLojas().isEmpty()) {
            return null;
        }

        for (CarroBookingLojaHub loja : reservaFornecedor.getLojas()) {
            if (loja == null) {
                continue;
            }

            if (Boolean.valueOf(lojaRetirada).equals(loja.getLojaRetirada())) {
                return loja;
            }
        }

        return null;
    }

    private List<PolicyHub> montarPolicies(List<PolicyHub> policies) {
        List<PolicyHub> result = new ArrayList<>();

        if (policies == null || policies.isEmpty()) {
            return result;
        }

        for (PolicyHub policy : policies) {
            if (policy == null) {
                continue;
            }

            PolicyHub dto = new PolicyHub();
            dto.setTitle(policy.getTitle());
            dto.setDescription(policy.getDescription());

            result.add(dto);
        }

        return result;
    }

    private Integer mapStatusReservaFornecedor(String status) {
        if (status == null || status.trim().isEmpty()) {
            return null;
        }

        String statusTratado = status.trim();

        if ("Confirmed".equalsIgnoreCase(statusTratado)
                || "Confirmado".equalsIgnoreCase(statusTratado)) {
            return 1; // Emitido
        }

        if ("Cancelled".equalsIgnoreCase(statusTratado)
                || "Canceled".equalsIgnoreCase(statusTratado)
                || "Cancelado".equalsIgnoreCase(statusTratado)) {
            return 2; // Cancelado
        }

        /*
         * Pending não entra no padrão definido.
         * Se no futuro quiser controlar pendente, defina um código específico.
         */
        return null;
    }

    private boolean identificaMesmaReserva(CarroBookingHub fornecedor, CarroReserva reserva) {
        String booking = fornecedor.getBookingID();
        return !isBlank(booking) && (booking.equals(reserva.getLocalizadorSistema())
                || booking.equals(reserva.getLocalizadorLocadora()))
                || !isBlank(fornecedor.getVoucher()) && fornecedor.getVoucher().equals(reserva.getVoucher());
    }

    private boolean statusDiferenteBancoFornecedor(CarroReservaDetalheDTO detalheBanco, CarroFornecedorDadosDTO fornecedor) {
        if (detalheBanco == null
                || detalheBanco.getCarroReserva() == null
                || fornecedor == null) {
            return false;
        }

        boolean statusReservaDiferente = false;
        boolean statusPagamentoFornecedorDiferente = false;

        if (fornecedor.getStatusReservaFornecedor() != null) {
            statusReservaDiferente =
                    !fornecedor.getStatusReservaFornecedor()
                            .equals(detalheBanco.getCarroReserva().getStatusReserva());
        }

        if (fornecedor.getStatusPagamentoFornecedor() != null) {
            statusPagamentoFornecedorDiferente =
                    !fornecedor.getStatusPagamentoFornecedor()
                            .equals(detalheBanco.getCarroReserva().getStatusPagamentoFornecedor());
        }

        return statusReservaDiferente || statusPagamentoFornecedorDiferente;
    }

    private void atualizarStatusReservaNoManager(Integer codgReservaCarro, CarroFornecedorDadosDTO fornecedor) {
        if (codgReservaCarro == null || fornecedor == null) {
            return;
        }

        AtualizarStatusReservaCarroRequestDTO dto =
                new AtualizarStatusReservaCarroRequestDTO();

        dto.setCodgReservaCarro(codgReservaCarro);

        dto.setStatusReserva(fornecedor.getStatusReservaFornecedor());
        dto.setStatusPagamentoFornecedor(fornecedor.getStatusPagamentoFornecedor());


        dto.setBookingStatusFornecedor(fornecedor.getBookingStatus());
        dto.setPagamentoStatusFornecedor(fornecedor.getPagamentoStatus());

        ConfAppResp token = confAppService.token();

        HttpHeaders headers = defaultHeaders(token.getToken());

        HttpEntity<AtualizarStatusReservaCarroRequestDTO> entity =
                new HttpEntity<>(dto, headers);

        restTemplate.exchange(
                UrlConfig.URL_CONFIANCA_MANAGER + "carroReserva/atualizarStatusFornecedor",
                HttpMethod.PUT,
                entity,
                Void.class
        );
    }

    private CarroReservaDetalheDTO buscarReservaDetalhePorLocalizadorNoManager(String localizador) {
        if (isBlank(localizador)) {
            return null;
        }

        ConfAppResp token = confAppService.token();

        HttpHeaders headers = defaultHeaders(token.getToken());

        HttpEntity<Void> entity = new HttpEntity<>(headers);

        ResponseEntity<CarroReservaDetalheDTO> response =
                restTemplate.exchange(
                        UrlConfig.URL_CONFIANCA_MANAGER
                                + "carroReserva/detalheByLocalizador/"
                                + localizador.trim(),
                        HttpMethod.GET,
                        entity,
                        CarroReservaDetalheDTO.class
                );

        return response.getBody();
    }
    public SalvarReservaCarroResponseDTO salvarReservaCompletaNoManager(ReservarCarroResponseDTO reservaHub, CarroCompraModel carroCompraModel) {

        System.out.println("getValorTaxaExtraBrl:::: " + carroCompraModel.getValorTaxaExtraBrl());

        if (reservaHub == null || reservaHub.getReservaCarro() == null) {
            throw new IllegalArgumentException("Reserva do HUB inválida.");
        }
        if (carroCompraModel == null || carroCompraModel.getReservaCarro() == null) {
            throw new IllegalArgumentException("Request de reserva inválido.");
        }

        ReservarCarroRequestDTO reservarCarroRequestDTO =
                carroCompraModel.getReservaCarro();

        CarroBookingHub reservaCarroHub = reservaHub.getReservaCarro();

        CarroReserva carroReserva = new CarroReserva(reservaHub);
        carroReserva.setUsuario(carroCompraModel.getUsuario());
        carroReserva.setAgencia(carroCompraModel.getAgencia());
        carroReserva.setSistema(
                montarSistemaReferencia(reservarCarroRequestDTO.getSistema())
        );

        if (carroReserva.getStatusReserva() == null) {
            carroReserva.setStatusReserva(1);
        }

        carroReserva.setStatusPagamentoCliente(1);
        carroReserva.setFonte(normalizarFonte(carroCompraModel.getFonte()));

        adicionarRecebimentoNaReserva(carroReserva, carroCompraModel);

        Carro carro = new Carro(reservaHub, null);

        if (carro.getQtdPortas() == null
                && carroCompraModel.getQtdPortas() != null) {

            carro.setQtdPortas(carroCompraModel.getQtdPortas());
        }

        CarroValor carroValor = new CarroValor(reservaCarroHub, null);

        Double valorTotalCobradoBrl = null;

        if (carroCompraModel.getRecebimento() != null) {
            valorTotalCobradoBrl = carroCompraModel.getRecebimento().getValorPagamento();

            if (valorTotalCobradoBrl == null || valorTotalCobradoBrl <= 0) {
                valorTotalCobradoBrl = carroCompraModel.getRecebimento().getValorEntrada();
            }
        }

        if (valorTotalCobradoBrl != null && valorTotalCobradoBrl > 0) {
            carroReserva.setValorTotalReservaNet(valorTotalCobradoBrl);
            carroValor.setValorTotalReservaNetBrl(valorTotalCobradoBrl);
        }

        if (carroCompraModel.getValorTaxaExtraBrl() != null
                && carroCompraModel.getValorTaxaExtraBrl() > 0) {

            carroValor.setValorTaxaExtraBrl(carroCompraModel.getValorTaxaExtraBrl());
        }

        List<CarroCondutor> condutores = new ArrayList<>();

        if (reservaCarroHub.getCondutor() != null) {
            for (CarroBookingCondutorHub condutorHub : reservaCarroHub.getCondutor()) {
                condutores.add(new CarroCondutor(condutorHub, null));
            }
        }

        List<CarroItem> itens = new ArrayList<>();

        if (reservaCarroHub.getItems() != null) {
            for (CarroBookingItemHub itemHub : reservaCarroHub.getItems()) {
                itens.add(new CarroItem(itemHub, null));
            }
        }

        SalvarReservaCarroRequestDTO payload = new SalvarReservaCarroRequestDTO();
        payload.setCarroReserva(carroReserva);
        payload.setCarro(carro);
        payload.setCarroValor(carroValor);
        payload.setCondutores(condutores);
        payload.setItens(itens);
        var divergencias = payload.getDivergenciasOperacao();
        DivergenciaOperacao.comparar(divergencias, "RESERVA", "DATA_RETIRADA",
                dataCivil(carroCompraModel.getDataRetiradaSolicitada()), dataCivil(reservaCarroHub.getDataRetirada()));
        DivergenciaOperacao.comparar(divergencias, "RESERVA", "DATA_RETORNO",
                dataCivil(carroCompraModel.getDataRetornoSolicitada()), dataCivil(reservaCarroHub.getDataRetorno()));
        String moedaEsperada = moeda(carroCompraModel.getMoedaFornecedorSolicitada());
        String moedaReal = moeda(reservaCarroHub.getMoeda());
        DivergenciaOperacao.comparar(divergencias, "RESERVA", "MOEDA", moedaEsperada, moedaReal);
        if (moedaEsperada != null && moedaEsperada.equals(moedaReal)) {
            DivergenciaOperacao.comparar(divergencias, "RESERVA", "VALOR_TARIFA",
                    DivergenciaOperacao.valor(carroCompraModel.getTarifaFornecedorSolicitada()),
                    DivergenciaOperacao.valor(reservaCarroHub.getValorTarifa()));
        }


        ConfAppResp token = confAppService.token();

        HttpHeaders headers = defaultHeaders(token.getToken());

        com.confApi.operacao.RastreioReserva.propagar(headers);

        HttpEntity<SalvarReservaCarroRequestDTO> entity =
                new HttpEntity<>(payload, headers);

        ResponseEntity<SalvarReservaCarroResponseDTO> response =
                restTemplate.exchange(
                        UrlConfig.URL_CONFIANCA_MANAGER + "carroReserva/salvarCompleta",
                        HttpMethod.POST,
                        entity,
                        SalvarReservaCarroResponseDTO.class
                );

        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalStateException(
                    "Erro ao salvar reserva completa no Manager. Status: "
                            + response.getStatusCode()
            );
        }

        return response.getBody();
    }

    private String normalizarFonte(String fonte) {
        if (fonte == null || fonte.trim().isEmpty()) {
            return null;
        }

        return fonte.trim();
    }

    private void adicionarRecebimentoNaReserva(CarroReserva carroReserva, CarroCompraModel carroCompraModel) {
        if (carroReserva == null
                || carroCompraModel == null
                || carroCompraModel.getRecebimento() == null
                || carroCompraModel.getRecebimento().getCodgRecebimento() == null) {
            return;
        }

        Recebimento recebimento = new Recebimento();
        recebimento.setCodgRecebimento(carroCompraModel.getRecebimento().getCodgRecebimento());

        if (carroReserva.getRecebimentos() == null) {
            carroReserva.setRecebimentos(new ArrayList<>());
        }

        carroReserva.getRecebimentos().add(recebimento);
    }

    private String mensagemErroEmissao(List<EmitirCarroResponseDTO> emissoes) {
        java.util.Set<String> mensagens = new java.util.LinkedHashSet<>();
        if (emissoes != null) {
            for (EmitirCarroResponseDTO emissao : emissoes) {
                if (emissao == null || (!Boolean.FALSE.equals(emissao.getSuccess())
                        && (emissao.getError() == null || emissao.getError().isEmpty())
                        && !isBlank(emissao.getLocalizador()))) continue;
                String mensagem = CarroErroMensagem.obter(
                        emissao.getError(), emissao.getReturnMessage(), emissao.getMensagem(), "");
                if (!mensagem.isEmpty()) mensagens.add(mensagem);
            }
        }
        return mensagens.isEmpty()
                ? "Não foi possível concluir a reserva de carro no fornecedor."
                : String.join(" | ", mensagens);
    }

    private static boolean recusaFornecedorConfirmada(List<EmitirCarroResponseDTO> respostas) {
        return respostas != null && !respostas.isEmpty()
                && respostas.stream().allMatch(resposta -> {
                    if (resposta == null || !Boolean.FALSE.equals(resposta.getSuccess())) return false;
                    if (resposta.getError() != null && !resposta.getError().isEmpty()) return true;
                    String mensagem = CarroErroMensagem.obter(null, resposta.getReturnMessage(), resposta.getMensagem(), "");
                    return !mensagem.isBlank() && !"Não foi possível concluir a reserva de carro no fornecedor.".equals(mensagem);
                });
    }

    private boolean temErroEmissao(List<EmitirCarroResponseDTO> emissoes) {
        for (EmitirCarroResponseDTO emissao : emissoes) {
            if (emissao == null) {
                return true;
            }

            if (Boolean.FALSE.equals(emissao.getSuccess())) {
                return true;
            }

            if (emissao.getError() != null && !emissao.getError().isEmpty()) {
                return true;
            }

            if (isBlank(emissao.getLocalizador())) {
                return true;
            }
        }

        return false;
    }

    private Sistema montarSistemaReferencia(SistemaCarroHub sistemaHub) {
        if (sistemaHub == null) {
            return null;
        }

        Integer codgSistema = sistemaHub.getSistema() != null
                ? sistemaHub.getSistema()
                : sistemaHub.getCodigo();

        if (codgSistema == null) {
            return null;
        }

        Sistema sistema = new Sistema();
        sistema.setCodgSistema(codgSistema);

        return sistema;
    }

    private HttpHeaders defaultHeaders(String bearerToken) {
        HttpHeaders headers = new HttpHeaders();

        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

        if (!isBlank(bearerToken)) {
            headers.setBearerAuth(bearerToken);
        }

        return headers;
    }

    private static CarroReservaOperacaoResponseDTO pendenteManager(String localizador) {
        String confirmado = localizador != null && localizador.matches("[A-Za-z0-9_-]{1,85}") ? localizador : null;
        String referencia = confirmado == null ? "" : " " + confirmado;
        var pendente = CarroReservaOperacaoResponseDTO.erro(
                "O fornecedor confirmou a reserva" + referencia + ". Confira a gravação no Manager antes de solicitar outra.");
        pendente.setLocalizadorConfirmado(confirmado);
        return pendente;
    }

    private static String moeda(String codigo) {
        return codigo != null && codigo.matches("[A-Za-z]{3}") ? codigo.toUpperCase(java.util.Locale.ROOT) : null;
    }

    private static java.time.LocalDate dataCivil(String data) {
        if (data == null || data.isBlank()) return null;
        String texto = data.strip().split("[T ]", 2)[0];
        for (var formato : List.of(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE,
                java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu"),
                java.time.format.DateTimeFormatter.ofPattern("dd-MM-uuuu"))) {
            try {
                return java.time.LocalDate.parse(texto, formato.withResolverStyle(java.time.format.ResolverStyle.STRICT));
            } catch (java.time.format.DateTimeParseException ignorar) { }
        }
        return null;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private void logErro(String mensagem, Exception e) {
        MensagemRequest msg = new MensagemRequest(mensagem + ": " + e.getMessage());
        msg.setMetodo(Thread.currentThread().getStackTrace()[2].getMethodName());
        msg.setClasse(this.getClass().getSimpleName());
        msg.setProjeto("CONFAPI");

        try {
            telegramService.enviarLogDeErros(msg);
        } catch (RuntimeException falhaDoAlerta) {
            LOG.warn("{} tipo={} tipoFalhaNotificacao={}", mensagem, e.getClass().getSimpleName(),
                    falhaDoAlerta.getClass().getSimpleName());
        }
    }
}
