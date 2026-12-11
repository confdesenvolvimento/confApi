package com.confApi.aereo;

import com.confApi.aereo.dto.*;
import com.confApi.aereo.eNums.EnumFormaPagamento;
import com.confApi.aereo.eNums.EnumStatusRecebimento;
import com.confApi.aereo.eNums.StatusReservaEnum;
import com.confApi.confApp.ConfAppResp;
import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.confApi.db.confManager.bilhete.BilheteAereo;
import com.confApi.db.confManager.passageiro.Passageiro;
import com.confApi.db.confManager.recebimento.Recebimento;
import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.db.confManager.reservaAereo.ReservaAereoEmissaoDto;
import com.confApi.db.confManager.reservaPacote.ReservaPacote;
import com.confApi.db.confManager.usuario.Usuario;
import com.confApi.endPoints.recebimento.CancelarResponse;
import com.confApi.endPoints.recebimento.RecebimentoApi;
import com.confApi.endPoints.usuario.UsuarioApi;
import com.confApi.hub.aereo.BilheteModel;
import com.confApi.hub.aereo.PassageiroModel;
import com.confApi.hub.aereo.RecebimentoModel;
import com.confApi.hub.aereo.ReservaAereoModel;
import com.confApi.notificacao.EnumTipoNotificacao;
import com.confApi.notificacao.NotificacaoConfig;
import com.confApi.notificacao.NotificacaoControle;
import com.confApi.util.JsonLogUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

@Component
public class AereoClientV2 {

    private static final Logger LOG = Logger.getLogger(AereoClientV2.class.getName());
    private final RestTemplate restTemplate;

    @Autowired
    private ConfAppService confAppService;

    @Autowired
    private AereoService aereoService;

    @Autowired
    private UsuarioApi usuarioApi;

    @Autowired
    private RecebimentoApi recebimentoApi;

    public AereoClientV2(@Qualifier("hubRestTemplate") RestTemplate hubRestTemplate) {
        this.restTemplate = hubRestTemplate;
    }

    public BuscarFormasFinanciamentoResponse recuperarFormasFinanciamentoToken(BuscarFormasFinanciamentoRequest request) {
        return post(
                "Aéreo - Recuperar Formas de Financiamento Token",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/recuperarformasdefinanciamentoToken",
                request,
                BuscarFormasFinanciamentoResponse.class,
                new BuscarFormasFinanciamentoResponse()
        );
    }

    public List<PesquisaResponse> tarifarPesquisa(TarifarPesquisaRequest request) {
        if (request != null) request.exigirPesquisaTradicional();
        return post(
                "Aéreo - Tarifar Pesquisa",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/tarifarpesquisa",
                request,
                new ParameterizedTypeReference<List<PesquisaResponse>>() {
                },
                new ArrayList<>()
        );
    }

    public RemoverAssentoResponse removerAssento(RemoverAssentoRequest request) {
        return post(
                "Aéreo - Remover Assento",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/removerassento",
                request,
                RemoverAssentoResponse.class,
                new RemoverAssentoResponse()
        );
    }

    public MarcarAssentoResponse marcarAssento(MarcarAssentoRequest request) {
        return post(
                "Aéreo - Marcar Assento",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/marcarassento",
                request,
                MarcarAssentoResponse.class,
                new MarcarAssentoResponse()
        );
    }

    public MapaAssentoResponse buscarMapaAssentos(MapaAssentoRequest request) {
        return post(
                "Aéreo - Buscar Mapa de Assentos",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/mapadeassentos",
                request,
                MapaAssentoResponse.class,
                new MapaAssentoResponse()
        );
    }

    public BuscarFormasFinanciamentoResponse recuperarFormasFinanciamento(BuscarFormasFinanciamentoRequest request) {
        return post(
                "Aéreo - Recuperar Formas de Financiamento",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/recuperarformasdefinanciamento",
                request,
                BuscarFormasFinanciamentoResponse.class,
                new BuscarFormasFinanciamentoResponse()
        );
    }

    public ConsultarEticketResponse cancelarBilhete(ReservaAereoModel reservaAereoModel) {
        List<String> confirmados = new ArrayList<>();
        ConsultarEticketResponse resposta;
        try {
            resposta = cancelarBilhetesEAtualizarManager(reservaAereoModel, confirmados);
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Cancelamento aéreo com conferência pendente: {0}", e.getClass().getSimpleName());
            resposta = respostaCancelamentoBilheteComErro("Não foi possível concluir a atualização do cancelamento. Consulte a reserva antes de tentar novamente.");
        }
        resposta.setBilhetesCanceladosFornecedor(confirmados);
        return resposta;
    }

    private ConsultarEticketResponse cancelarBilhetesEAtualizarManager(ReservaAereoModel reservaAereoModel, List<String> confirmados) {
        ConsultarEticketResponse consultarEticketResponse = new ConsultarEticketResponse();
        if (reservaAereoModel.getPassageiros() == null) {
            return respostaCancelamentoBilheteComErro("A reserva não possui bilhetes para cancelar.");
        }

        boolean possuiBilhete = false;
        for (PassageiroModel passageiro : reservaAereoModel.getPassageiros()) {
            if (passageiro == null || passageiro.getBilhetes() == null) {
                continue;
            }

            for (BilheteModel bilhete : passageiro.getBilhetes()) {
                String numeroBilhete = bilhete != null ? bilhete.getNumeroBilhete() : null;
                if (numeroBilhete == null || numeroBilhete.trim().isEmpty()) {
                    return respostaCancelamentoBilheteComErro("Um dos bilhetes não possui número para cancelamento.");
                }

                possuiBilhete = true;
                try {
                    consultarEticketResponse = postConfirmado(
                        "Aéreo - Cancelar Bilhete",
                        serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/cancelarbilhete",
                        new CancelarBilheteRequest(reservaAereoModel, bilhete),
                        ConsultarEticketResponse.class
                    );
                } catch (RuntimeException e) {
                    return respostaCancelamentoBilheteComErro("O HUB não confirmou o cancelamento do bilhete.");
                }

                if (Boolean.TRUE.equals(consultarEticketResponse.getSessaoExpirada())
                        || consultarEticketResponse.getException() != null
                        || !"Cancelado".equalsIgnoreCase(consultarEticketResponse.getStatus())) {
                    if (!fornecedorInformaBilheteJaCancelado(consultarEticketResponse, reservaAereoModel, numeroBilhete)) {
                        return respostaCancelamentoBilheteComErro(mensagemRecusaCancelamento(consultarEticketResponse));
                    }
                    // A resposta se refere ao único e-ticket enviado nesta chamada ao HUB.
                    // O estado já foi alcançado; conclui a baixa local sem repetir o cancelamento.
                    consultarEticketResponse.setException(null);
                    consultarEticketResponse.setStatus("Cancelado");
                }

                confirmados.add(chaveNumeroBilhete(numeroBilhete));
                BilheteAereo bilheteAereo = new BilheteAereo(passageiro, bilhete);
                bilheteAereo.setDataCancelamento(new Date());
                bilheteAereo.setStatus(0);

                if (!sincronizarBilheteCanceladoNoManager(reservaAereoModel, numeroBilhete, bilheteAereo)) {
                    return respostaCancelamentoBilheteComErro(
                            "O fornecedor cancelou o bilhete, mas o ConfiancaManager não confirmou a atualização."
                    );
                }
            }
        }

        if (!possuiBilhete) {
            return respostaCancelamentoBilheteComErro("A reserva não possui bilhetes para cancelar.");
        }

        List<CancelarResponse> cancelarResponseList = new ArrayList<>();
        if (reservaAereoModel.getRecebimentos() != null) {
            for (RecebimentoModel recebimentoModel : reservaAereoModel.getRecebimentos()) {
                if (recebimentoModel.getStatusRecebimento() == 1) {
                    List<CancelarResponse> cancelarResponses = recebimentoApi.cancelar(recebimentoModel.getCodgRecebimento(), new Recebimento(recebimentoModel));
                    cancelarResponseList.addAll(cancelarResponses);
                }
            }
        }
        return consultarEticketResponse;
    }

    public Boolean cancelarReserva(ReservaAereoModel reservaAereoModel) {
        CancelarReservaResponse cancelarReservaResponse;
        try {
            cancelarReservaResponse = postConfirmado(
                    "Aéreo - Cancelar Reserva",
                    serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/cancelar",
                    new CancelarReservaRequest(reservaAereoModel),
                    CancelarReservaResponse.class
            );
        } catch (RuntimeException e) {
            return false;
        }

        if (cancelarReservaResponse.getException() == null
                && "Cancelado".equalsIgnoreCase(cancelarReservaResponse.getStatus())) {
            boolean atualizado = putSemCorpoConfirmado(
                    "Aéreo - Cancelar Banco de Dados Reserva Aereo",
                    serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "reservaAereo/cancelar/") + reservaAereoModel.getCodgReservaAereoDB(),
                    new ReservaAereoCancelamentoDto(reservaAereoModel, usuarioApi.consultaUsuarioByLogin(reservaAereoModel.getUsuarioCancelamento()))
            );
            ReservaAereo confirmada = atualizado ? get("Aéreo - Confirmar Cancelamento no DB",
                    serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "reservaAereo/localizador/") + reservaAereoModel.getLocalizador(),
                    ReservaAereo.class, null) : null;
            if (!reservaConfirmadaNoManager(confirmada, reservaAereoModel, 2)) return false;

            NotificacaoConfig notificacaoConfig =
                    new NotificacaoConfig(
                            "Localizador: " + reservaAereoModel.getLocalizador() + " cancelado.",
                            "Aéreo",
                            "Reserva Aérea", EnumTipoNotificacao.reservaAereo.getValor(),
                            usuarioApi.consultaUsuarioByLogin(reservaAereoModel.getUsuarioCancelamento())
                    );

            List<NotificacaoControle> notificacaoControleList = post(
                    "Aéreo - Reservar Notificação",
                    serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "notificacao?tipo=Exclusivo"),
                    notificacaoConfig,
                    new ParameterizedTypeReference<List<NotificacaoControle>>() {
                    },
                    Collections.emptyList()
            );
            return true;
        }
        return false;
    }

    public ReservaAereoModel emitir(ReservaAereoModel reservaAerea, Boolean isLink) {
        return emitir(reservaAerea, isLink, new HttpHeaders());
    }

    public ReservaAereoModel emitir(ReservaAereoModel reservaAerea, Boolean isLink, HttpHeaders portalHeaders) {
        boolean wooba = "Wooba".equalsIgnoreCase(reservaAerea.getSistema());
        Integer codgAgenciaInterno = reservaAerea.getAgencia() == null
                ? null : reservaAerea.getAgencia().getCodgAgencia();
        if (wooba && (codgAgenciaInterno == null || codgAgenciaInterno <= 0)) {
            reservaAerea.setMsg("Código interno da agência da reserva não informado ou inválido.");
            return reservaAerea;
        }
        Usuario usuarioEmissao = usuarioApi.consultaUsuarioByLogin(reservaAerea.getUsuarioCriacao());

        EmitirResponse emitirResponse = null;
        String mensagemEmissao = null;
        try {
            if (wooba && Boolean.FALSE.equals(isLink)) {
                normalizarFormaCartaoWooba(reservaAerea);
            }
            EmitirRequest pedido = new EmitirRequest(reservaAerea);
            if (wooba) pedido.getAgencia().setCodgAgenciaInterno(codgAgenciaInterno);
            emitirResponse = postConfirmado(
                    "Aéreo - Emitir",
                    serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo/emitir"),
                    pedido,
                    EmitirResponse.class, portalHeaders
            );
        } catch (RuntimeException e) {
            mensagemEmissao = "O HUB não confirmou a emissão da reserva.";
        }

        if (emitirResponse != null && emitirResponse.getException() != null) {
            mensagemEmissao = emitirResponse.getException().getMessage();
        }
        // Um erro no retorno não prova que o fornecedor deixou de emitir.
        // Apenas consulta: nunca repete o POST de emissão.

        ConsultarLocalizadorResponse consultarLocalizadorResponse;
        try {
            ConsultarLocalizadorRequest consulta = new ConsultarLocalizadorRequest(reservaAerea);
            if (wooba) consulta.getAgencia().setCodgAgenciaInterno(codgAgenciaInterno);
            consultarLocalizadorResponse = postConfirmado(
                    "Aéreo - Confirmar Emissão",
                    serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo/consultar"),
                    consulta,
                    ConsultarLocalizadorResponse.class
            );
        } catch (RuntimeException e) {
            reservaAerea.setMsg(mensagemEmissao != null ? mensagemEmissao : "Não foi possível confirmar a emissão no fornecedor.");
            return reservaAerea;
        }

        if (consultarLocalizadorResponse.getException() != null || consultarLocalizadorResponse.getReservas() == null
                || consultarLocalizadorResponse.getReservas().size() != 1
                || consultarLocalizadorResponse.getReservas().get(0) == null
                || !equalsIgnoreCase(reservaAerea.getLocalizador(), consultarLocalizadorResponse.getReservas().get(0).getLocalizador())) {
            reservaAerea.setMsg(mensagemEmissao != null ? mensagemEmissao : "Não foi possível confirmar a mesma reserva no fornecedor.");
            return reservaAerea;
        }
        // Bilhetes e status precisam vir desta consulta, nunca do pedido do cliente.
        reservaAerea.setPassageiros(new ArrayList<>());
        reservaAerea.setStatusReserva(null);
        reservaAerea = aereoService.convertToReservaAereoModel(consultarLocalizadorResponse, reservaAerea, true);

        if (!StatusReservaEnum.Emitida.getDescricao().equalsIgnoreCase(reservaAerea.getStatusReserva())
                || reservaAerea.getPassageiros() == null
                || reservaAerea.getPassageiros().stream().filter(Objects::nonNull)
                        .noneMatch(passageiro -> passageiro.getBilhetes() != null
                                && passageiro.getBilhetes().stream().anyMatch(AereoClientV2::bilheteAtivo))) {
            reservaAerea.setMsg(mensagemEmissao != null ? mensagemEmissao : "O fornecedor não retornou bilhetes para esta emissão.");
            return reservaAerea;
        }

        String urlReserva = serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "reservaAereo/localizador/")
                + reservaAerea.getLocalizador();
        ReservaAereo reservaDB = get("Aéreo - Buscar Reserva Aereo Banco", urlReserva, ReservaAereo.class, null);
        if (!mesmaReservaNoManager(reservaDB, reservaAerea) || reservaDB.getDataCancelamento() != null
                || Integer.valueOf(StatusReservaEnum.Cancelada.getValor()).equals(reservaDB.getStatus())) {
            reservaAerea.setMsg("O Manager não confirmou a mesma reserva para gravar a emissão. Consulte a reserva antes de tentar novamente.");
            return reservaAerea;
        }

        var bilhetes = bilhetesDaEmissao(reservaDB, reservaAerea.getPassageiros());
        if (bilhetes.isEmpty()) {
            reservaAerea.setMsg("O fornecedor retornou bilhetes sem confirmação para todos os passageiros. Confira a emissão com o suporte. Não emita novamente.");
            return reservaAerea;
        }
        String falhaGravacao = "O fornecedor emitiu, mas o Manager não confirmou a gravação dos bilhetes. Consulte a reserva antes de tentar novamente.";
        if (!bilhetesCorrespondem(reservaDB, bilhetes, false)) {
            reservaAerea.setMsg(falhaGravacao);
            return reservaAerea;
        }
        for (var vinculo : bilhetes.values()) {
            var passageiro = vinculo.passageiro();
            var bilhete = vinculo.bilhete();
            if (buscarBilheteExistente(passageiro, bilhete.getNumeroBilhete()) == null
                    && !requestSemCorpoConfirmado("Aéreo - Gravar Bilhete Aéreo DB",
                            serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "bilheteAereo"),
                            new BilheteAereo(passageiro, bilhete), HttpMethod.POST)) {
                reservaAerea.setMsg(falhaGravacao);
                return reservaAerea;
            }
        }

        ReservaAereo gravada = get("Aéreo - Confirmar Bilhetes Emitidos no DB", urlReserva, ReservaAereo.class, null);
        if (!mesmaReservaNoManager(gravada, reservaAerea) || gravada.getDataCancelamento() != null
                || Integer.valueOf(StatusReservaEnum.Cancelada.getValor()).equals(gravada.getStatus())
                || !bilhetesCorrespondem(gravada, bilhetes, true)) {
            reservaAerea.setMsg(falhaGravacao);
            return reservaAerea;
        }
        boolean atualizado = putSemCorpoConfirmado(
                "Aéreo - Atualizar Banco de Dados Reserva Aereo",
                serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "reservaAereo/emitir/")
                        + reservaAerea.getCodgReservaAereoDB(),
                new ReservaAereoEmissaoDto(reservaAerea, usuarioEmissao)
        );
        if (!atualizado) {
            reservaAerea.setMsg("O fornecedor emitiu, mas o Manager não confirmou a atualização. Consulte a reserva antes de tentar novamente.");
            return reservaAerea;
        }

        ReservaAereo confirmada = get("Aéreo - Confirmar Estado Emitido no DB", urlReserva, ReservaAereo.class, null);
        if (!reservaConfirmadaNoManager(confirmada, reservaAerea, StatusReservaEnum.Emitida.getValor())
                || confirmada.getDataCancelamento() != null) {
            reservaAerea.setMsg("O Manager não confirmou o estado emitido da mesma reserva.");
            return reservaAerea;
        }
        if (!bilhetesCorrespondem(confirmada, bilhetes, true)) {
            reservaAerea.setMsg(falhaGravacao);
            return reservaAerea;
        }
        aereoService.populaReservaFromDB(confirmada, reservaAerea);

        NotificacaoConfig notificacaoConfig =
                new NotificacaoConfig(
                        "Localizador: " + reservaAerea.getLocalizador() + " emitido com sucesso..",
                        "Aéreo",
                        "Emissão Aérea - " + reservaAerea.getLocalizador(),
                        EnumTipoNotificacao.reservaAereo.getValor(),
                        reservaAerea.getUsuarioCriacao2()
                );

        List<NotificacaoControle> notificacaoControleList = post(
                "Aéreo - Emitir Notificação",
                serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "notificacao?tipo=Exclusivo"),
                notificacaoConfig,
                new ParameterizedTypeReference<List<NotificacaoControle>>() {
                },
                Collections.emptyList()
        );

        if (isLink) {
            reservaAerea.getRecebimento().setStatusRecebimento(EnumStatusRecebimento.PAGO.getValor());
            reservaAerea.getRecebimento().setCodgFormaPagamento(EnumFormaPagamento.LINK_PAGAMENTO.getValor());
            reservaAerea.getRecebimento().getFormaDePagamento().setCodgFormaPagto(EnumFormaPagamento.LINK_PAGAMENTO.getValor());
            put(
                    "Aéreo - Atualizar Banco de Dados Recebimento Reserva Aereo",
                    serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "recebimento/") +
                            +reservaAerea.getCodgReservaAereoDB(),
                    new Recebimento(reservaAerea),
                    Void.class,
                    null
            );
        } else {
            Boolean autorizacao = false;
            post(
                    "Aéreo - Atualizar Banco de Dados Recebimento Reserva Aereo",
                    serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "recebimento/") + reservaAerea.getSistema() + "?autorizacao=" + autorizacao,
                    new Recebimento(reservaAerea),
                    Void.class,
                    null
            );
        }
        reservaAerea.setMsg(null);
        return reservaAerea;
    }

    private static void normalizarFormaCartaoWooba(ReservaAereoModel reserva) {
        var formaSelecionada = reserva.getFormaPagamentoSelecionada();
        var recebimento = reserva.getRecebimento();
        if (formaSelecionada == null || recebimento == null) {
            return;
        }

        int codigoCartao = EnumFormaPagamento.CARTAO.getValor();
        Integer codigoEnviado = formaSelecionada.getCodgFormaPagto();
        if (codigoEnviado == null || codigoEnviado <= 0 || codigoEnviado == codigoCartao) {
            return;
        }

        var cartao = recebimento.getCartaoSelecionado();
        if (cartao == null || !StringUtils.hasText(cartao.getSiglaBandeira())
                || !StringUtils.hasText(cartao.getNumeroCartao())
                || !StringUtils.hasText(cartao.getCodgSegurancaCartao())
                || !StringUtils.hasText(cartao.getTitularBandeira())
                || !StringUtils.hasText(cartao.getValidadeCartao())) {
            return;
        }

        // Versões do app enviam o código de recebimento da Wooba.
        // O Hub recebe a modalidade interna de cartão e resolve a opção pela bandeira.
        formaSelecionada.setCodgFormaPagto(codigoCartao);
        recebimento.setCodgFormaPagamento(codigoCartao);
        if (recebimento.getFormaDePagamento() != null) {
            recebimento.getFormaDePagamento().setCodgFormaPagto(codigoCartao);
        }
    }

    public ReservaAereoModel carregarReservaAerea(ReservaAereo reservaAerea) {
        ConsultarLocalizadorRequest consultarLocalizadorRequest = new ConsultarLocalizadorRequest(reservaAerea);
        ConsultarLocalizadorResponse consultarLocalizadorResponse = post(
                "Aéreo - Consultar Localizador",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/consultar",
                consultarLocalizadorRequest,
                ConsultarLocalizadorResponse.class,
                new ConsultarLocalizadorResponse()
        );

        ReservaAereo reservaDB = get(
                "Aéreo - Buscar Reserva Aereo Banco",
                serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "reservaAereo/localizador/") + reservaAerea.getLocalizador(),
                ReservaAereo.class,
                null
        );

        ReservaAereoModel reservaAereoModel = new ReservaAereoModel(consultarLocalizadorResponse, reservaDB);
        ReservaAereo reservaAereoUpdate = new ReservaAereo(reservaAereoModel);

        put(
                "Aéreo - Atualizar Reserva DB",
                serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "reservaAereo/") + reservaDB.getCodgReservaAereo(),
                reservaAereoUpdate,
                Void.class,
                null
        );

        return reservaAereoModel;
    }

    public ConsultarLocalizadorResponse carregarReservaAereaModel(ReservaAereoModel reservaAerea) {
        return post(
                "Aéreo - Consultar Localizador",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/consultar",
                new ConsultarLocalizadorRequest(reservaAerea),
                ConsultarLocalizadorResponse.class,
                new ConsultarLocalizadorResponse()
        );
    }

    public ReservarResponse reserva(PreReserva preReserva) {
        ReservarResponse reservarResponse = post(
                "Aéreo - Reservar",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/reservar",
                new ReservarRequest(preReserva),
                ReservarResponse.class,
                new ReservarResponse()
        );

        if (reservarResponse == null || reservarResponse.getReservas() == null) {
            return reservarResponse;
        }

        for (Reserva reserva : reservarResponse.getReservas()) {
            aereoService.populaReservaToReservaDB(reserva, preReserva);
            ReservaAereo reservaAereo = aereoService.convertToReservaAereo(reserva, preReserva);
            if (preReserva.getCodgPacote() != null) {
                reservaAereo.setCodgReservaPacote(new ReservaPacote(preReserva.getCodgPacote()));
            }

            ReservaAereo reservaAereoResponse = post(
                    "Aéreo - Gravar Banco de Dados Reserva Aereo",
                    serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "reservaAereo"),
                    reservaAereo,
                    ReservaAereo.class,
                    new ReservaAereo()
            );

            NotificacaoConfig notificacaoConfig =
                    new NotificacaoConfig(
                            "Localizador: " + reserva.getLocalizador() + " criado.",
                            "Aéreo",
                            "Reserva Aérea", EnumTipoNotificacao.reservaAereo.getValor(),
                            new Usuario(preReserva.getUsuario())
                    );

            List<NotificacaoControle> notificacaoControleList = post(
                    "Aéreo - Reservar Notificação",
                    serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "notificacao?tipo=Exclusivo"),
                    notificacaoConfig,
                    new ParameterizedTypeReference<List<NotificacaoControle>>() {
                    },
                    Collections.emptyList()
            );
        }
        return reservarResponse;
    }

    public PreReserva tarifar(PreReserva preReserva) {
        TarifarResponse response = postConfirmado(
                "Aéreo - Tarifar",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo/tarifar"),
                new TarifarRequest(preReserva),
                TarifarResponse.class
        );

        PreReserva tarifaConfirmada = aereoService.montarPreReservaTarifada(preReserva, response);
        if (tarifaConfirmada == null || tarifaConfirmada.getValorTotalGeral() == null
                || tarifaConfirmada.getValorTotalGeral() <= 0) {
            throw new IllegalStateException("O HUB não retornou um preço válido para a tarifa.");
        }
        return tarifaConfirmada;
    }

    public PesquisaResponse pesquisarDisponibilidade(PesquisaRequestDTOV2 pesquisaRequestDTO) {
        if (pesquisaRequestDTO != null) pesquisaRequestDTO.exigirPesquisaTradicional();
        PesquisaResponse responseAjustado = new PesquisaResponse();
        List<PesquisaResponse> resposta = post(
                "Aéreo - Pesquisar Disponibilidade",
                serviceUrl(UrlConfig.URL_CONFIANCA_HUB, "api/aereo") + "/pesquisa",
                pesquisaRequestDTO,
                new ParameterizedTypeReference<List<PesquisaResponse>>() {
                },
                Collections.emptyList()
        );

        for (PesquisaResponse p : resposta) {
            if (p != null) {

                if (p.getOrigem() != null) {
                    responseAjustado.setOrigem(p.getOrigem());
                }
                if (p.getDestino() != null) {
                    responseAjustado.setDestino(p.getDestino());
                }
                if (p.getViagensMultiplosTrechos() != null && !p.getViagensMultiplosTrechos().isEmpty()) {
                    if (responseAjustado.getViagensMultiplosTrechos() == null) {
                        responseAjustado.setViagensMultiplosTrechos(new ArrayList<>());
                    }
                    responseAjustado.getViagensMultiplosTrechos().addAll(p.getViagensMultiplosTrechos());
                }
                if (p.getTrechos1() != null && !p.getTrechos1().isEmpty()) {
                    if (responseAjustado.getTrechos1() == null) {
                        responseAjustado.setTrechos1(new ArrayList<>());
                    }
                    responseAjustado.getTrechos1().addAll(p.getTrechos1());

                }
                if (p.getTrechos2() != null && !p.getTrechos2().isEmpty()) {
                    if (responseAjustado.getTrechos2() == null) {
                        responseAjustado.setTrechos2(new ArrayList<>());
                    }
                    responseAjustado.getTrechos2().addAll(p.getTrechos2());

                }
            }
        }

        return responseAjustado;
    }

    private boolean fornecedorInformaBilheteJaCancelado(ConsultarEticketResponse resposta,
                                                       ReservaAereoModel pedido, String numeroBilhete) {
        if (Boolean.TRUE.equals(resposta.getSessaoExpirada()) || resposta.getException() == null
                || !chaveNumeroBilhete(numeroBilhete).matches("[0-9]{13}")) return false;
        String motivo = resposta.getException().getMessage();
        if (motivo == null) return false;
        motivo = motivo.replaceAll("[\\p{Cntrl}\\s]+", " ").trim().toUpperCase(Locale.ROOT);
        // Reconhece somente a recusa explícita do documento já cancelado, nunca "not found"
        // nem a ausência de bilhete na consulta (alguns fornecedores o removem após a baixa).
        if (!motivo.matches("(?:DOCUMENT ALREADY CANCELLED|(?:.*\\bERRO:\\s*)?REJECTED\\s*-\\s*DOCUMENT ALREADY CANCELLED)[.!]?")) {
            return false;
        }
        if (resposta.getReserva() != null
                && !equalsIgnoreCase(pedido.getLocalizador(), resposta.getReserva().getLocalizador())) return false;
        Bilhete bilhete = resposta.getBilhete();
        return bilhete == null || (chaveNumeroBilhete(numeroBilhete).equals(chaveNumeroBilhete(bilhete.getNumero()))
                && ("Cancelado".equalsIgnoreCase(bilhete.getStatus()) || "Cancelada".equalsIgnoreCase(bilhete.getStatus())));
    }

    private static String chaveNumeroBilhete(String numero) {
        return numero == null ? "" : numero.replaceAll("[-\\s]", "");
    }

    private String mensagemRecusaCancelamento(ConsultarEticketResponse resposta) {
        String fallback = "O fornecedor não confirmou o cancelamento do bilhete.";
        String motivo = resposta.getException() == null ? null : resposta.getException().getMessage();
        if (motivo == null || motivo.isBlank()) return fallback;
        motivo = motivo.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        // O detalhe comercial deve chegar ao usuário; credenciais e dumps técnicos não.
        String normalizado = motivo.toLowerCase(Locale.ROOT);
        if (motivo.length() > 1000 || motivo.indexOf('<') >= 0 || motivo.indexOf('>') >= 0
                || normalizado.matches("(?s).*\\b(senha|password|authorization|bearer|token|secret|login|api[-_ ]?key)\\b[\"']?\\s*[:=].*")
                || normalizado.matches("(?s).*\\bbearer\\s+\\S+.*")) return fallback;
        return "O fornecedor não confirmou o cancelamento do bilhete. Motivo: " + motivo;
    }

    private ConsultarEticketResponse respostaCancelamentoBilheteComErro(String mensagem) {
        ExceptionDetail erro = new ExceptionDetail();
        erro.setMessage(mensagem);

        ConsultarEticketResponse resposta = new ConsultarEticketResponse();
        resposta.setStatus("Não Cancelado");
        resposta.setException(erro);
        return resposta;
    }


    private record BilheteVinculado(Passageiro passageiro, BilheteModel bilhete) {}

    private static boolean bilheteAtivo(BilheteModel bilhete) {
        return bilhete != null && Integer.valueOf(1).equals(bilhete.getStatus())
                && bilhete.getDataCancelamento() == null
                && chaveNumeroBilhete(bilhete.getNumeroBilhete()).matches("[0-9]{13}");
    }

    private Map<String, BilheteVinculado> bilhetesDaEmissao(ReservaAereo reserva, List<PassageiroModel> passageiros) {
        var vinculos = AereoService.vincularPassageiros(reserva, passageiros);
        if (reserva.getPassageiros() == null || vinculos.size() != reserva.getPassageiros().size()
                || vinculos.size() != passageiros.size()) return Map.of();

        var bilhetes = new LinkedHashMap<String, BilheteVinculado>();
        for (var vinculo : vinculos.entrySet()) {
            var passageiro = vinculo.getValue();
            var bilhetesPassageiro = vinculo.getKey().getBilhetes();
            if (passageiro.getCodgPassageiro() <= 0
                    || bilhetesPassageiro == null || bilhetesPassageiro.stream().noneMatch(AereoClientV2::bilheteAtivo)) {
                return Map.of();
            }
            for (var bilhete : bilhetesPassageiro) {
                if (!bilheteAtivo(bilhete)) continue;
                var anterior = bilhetes.putIfAbsent(chaveNumeroBilhete(bilhete.getNumeroBilhete()),
                        new BilheteVinculado(passageiro, bilhete));
                if (anterior != null && anterior.passageiro().getCodgPassageiro() != passageiro.getCodgPassageiro()) {
                    return Map.of();
                }
            }
        }
        return bilhetes;
    }

    private boolean mesmaReservaNoManager(ReservaAereo atual, ReservaAereoModel pedido) {
        return atual != null && atual.getCodgReservaAereo() != null
                && Long.valueOf(atual.getCodgReservaAereo()).equals(pedido.getCodgReservaAereoDB())
                && equalsIgnoreCase(atual.getLocalizador(), pedido.getLocalizador());
    }

    private boolean reservaConfirmadaNoManager(ReservaAereo atual, ReservaAereoModel pedido, int status) {
        return mesmaReservaNoManager(atual, pedido) && Integer.valueOf(status).equals(atual.getStatus());
    }

    private boolean bilhetesCorrespondem(ReservaAereo reserva, Map<String, BilheteVinculado> esperados, boolean exigirGravacao) {
        if (reserva.getPassageiros() == null) return false;
        var confirmados = new HashSet<String>();
        for (var passageiro : reserva.getPassageiros()) {
            if (passageiro == null || passageiro.getBilhetes() == null) continue;
            for (var bilhete : passageiro.getBilhetes()) {
                if (bilhete == null) continue;
                String numero = chaveNumeroBilhete(bilhete.getNumrBilhete());
                var esperado = esperados.get(numero);
                if (esperado != null && (esperado.passageiro().getCodgPassageiro() != passageiro.getCodgPassageiro()
                        || !Integer.valueOf(1).equals(bilhete.getStatus()) || bilhete.getDataCancelamento() != null
                        || !confirmados.add(numero))) return false;
            }
        }
        return !exigirGravacao || confirmados.size() == esperados.size();
    }

    /**
     * O Manager responde 200 sem corpo ao cancelar um bilhete. O helper
     * genérico de PUT não consegue distinguir esse sucesso de uma falha,
     * porque espera um body não nulo. Para esta operação, o código HTTP é a
     * confirmação da gravação.
     */
    private <REQ> boolean putSemCorpoConfirmado(String operacao, String endpoint, REQ request) {
        return requestSemCorpoConfirmado(operacao, endpoint, request, HttpMethod.PUT);
    }

    private <REQ> boolean requestSemCorpoConfirmado(String operacao, String endpoint, REQ request, HttpMethod method) {
        long inicio = System.currentTimeMillis();
        try {
            ConfAppResp token = confAppService.token();
            HttpEntity<REQ> entity = new HttpEntity<>(request, defaultHeaders(token.getToken()));

            JsonLogUtil.logRequest(operacao, request);
            ResponseEntity<Void> response = restTemplate.exchange(endpoint, method, entity, Void.class);
            logTempoExecucao(operacao, inicio);

            return response.getStatusCode().is2xxSuccessful();
        } catch (Exception e) {
            tratarErro(operacao, endpoint, inicio, e);
            return false;
        }
    }

    private boolean sincronizarBilheteCanceladoNoManager(ReservaAereoModel pedido, String numeroBilhete, BilheteAereo bilhete) {
        for (int tentativa = 0; tentativa < 2; tentativa++) {
            putSemCorpoConfirmado("Aéreo - Cancelar Bilhete DB",
                    serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "bilheteAereo/cancelar/") + numeroBilhete, bilhete);
            // Uma resposta HTTP perdida não significa que o PUT deixou de gravar.
            // A única repetição permitida é a baixa idempotente no Manager, nunca no fornecedor.
            Integer status = statusBilheteNoManager(pedido, numeroBilhete);
            if (Integer.valueOf(0).equals(status)) return true;
            if (!Integer.valueOf(1).equals(status)) return false;
        }
        return false;
    }

    private Integer statusBilheteNoManager(ReservaAereoModel pedido, String numeroBilhete) {
        String localizador = pedido.getLocalizador();
        if (localizador == null || localizador.trim().isEmpty() || pedido.getCodgReservaAereoDB() == null) {
            return null;
        }

        ReservaAereo reserva = get(
                "Aéreo - Confirmar Bilhete Cancelado no DB",
                serviceUrl(UrlConfig.URL_CONFIANCA_MANAGER, "reservaAereo/localizador/") + localizador,
                ReservaAereo.class,
                null
        );

        if (reserva == null || reserva.getPassageiros() == null
                || !Objects.equals(reserva.getCodgReservaAereo(), pedido.getCodgReservaAereoDB().intValue())
                || !equalsIgnoreCase(reserva.getLocalizador(), localizador)) {
            return null;
        }

        int encontrados = 0;
        Integer status = null;
        for (Passageiro passageiro : reserva.getPassageiros()) {
            if (passageiro == null || passageiro.getBilhetes() == null) {
                continue;
            }
            for (BilheteAereo bilhete : passageiro.getBilhetes()) {
                if (bilhete != null
                        && chaveNumeroBilhete(bilhete.getNumrBilhete()).equals(chaveNumeroBilhete(numeroBilhete))) {
                    encontrados++;
                    status = bilhete.getStatus();
                }
            }
        }
        return encontrados == 1 ? status : null;
    }

    private <REQ, RES> RES postConfirmado(
            String operacao,
            String endpoint,
            REQ request,
            Class<RES> responseClass
    ) {
        return postConfirmado(operacao, endpoint, request, responseClass, new HttpHeaders());
    }

    private <REQ, RES> RES postConfirmado(String operacao, String endpoint, REQ request,
                                         Class<RES> responseClass, HttpHeaders portalHeaders) {
        long inicio = System.currentTimeMillis();
        try {
            ConfAppResp token = confAppService.token();
            HttpHeaders headers = defaultHeaders(token.getToken());
            headers.addAll(portalHeaders);
            HttpEntity<REQ> entity = new HttpEntity<>(request, headers);

            JsonLogUtil.logRequest(operacao, request);
            ResponseEntity<RES> response = restTemplate.exchange(endpoint, HttpMethod.POST, entity, responseClass);
            JsonLogUtil.logResponse(operacao, response.getBody());
            logTempoExecucao(operacao, inicio);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return response.getBody();
            }
            throw new IllegalStateException(operacao + " retornou uma resposta vazia ou inválida.");
        } catch (Exception e) {
            tratarErro(operacao, endpoint, inicio, e);
            throw new IllegalStateException(operacao + " não foi confirmado pelo HUB.", e);
        }
    }

    private <REQ, RES> RES post(
            String operacao,
            String endpoint,
            REQ request,
            Class<RES> responseClass,
            RES retornoPadrao
    ) {
        long inicio = System.currentTimeMillis();

        try {
            ConfAppResp token = confAppService.token();

            HttpHeaders headers = defaultHeaders(token.getToken());
            HttpEntity<REQ> entity = new HttpEntity<>(request, headers);

            JsonLogUtil.logRequest(operacao, request);

            ResponseEntity<RES> response = restTemplate.exchange(
                    endpoint,
                    HttpMethod.POST,
                    entity,
                    responseClass
            );

            JsonLogUtil.logResponse(operacao, response.getBody());

            logTempoExecucao(operacao, inicio);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return response.getBody();
            }

            LOG.log(
                    Level.WARNING,
                    "{0} retornou status {1} sem corpo válido. URL: {2}",
                    new Object[]{operacao, response.getStatusCode(), endpoint}
            );

        } catch (Exception e) {
            tratarErro(operacao, endpoint, inicio, e);
        }

        return retornoPadrao;
    }

    private <REQ, RES> RES post(
            String operacao,
            String endpoint,
            REQ request,
            ParameterizedTypeReference<RES> responseType,
            RES retornoPadrao
    ) {
        long inicio = System.currentTimeMillis();

        try {
            ConfAppResp token = confAppService.token();

            HttpHeaders headers = defaultHeaders(token.getToken());
            HttpEntity<REQ> entity = new HttpEntity<>(request, headers);

            JsonLogUtil.logRequest(operacao, request);

            ResponseEntity<RES> response = restTemplate.exchange(
                    endpoint,
                    HttpMethod.POST,
                    entity,
                    responseType
            );

            JsonLogUtil.logResponse(operacao, response.getBody());

            logTempoExecucao(operacao, inicio);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return response.getBody();
            }

            LOG.log(
                    Level.WARNING,
                    "{0} retornou status {1} sem corpo válido. URL: {2}",
                    new Object[]{operacao, response.getStatusCode(), endpoint}
            );

        } catch (Exception e) {
            tratarErro(operacao, endpoint, inicio, e);
        }

        return retornoPadrao;
    }

    private <REQ, RES> RES put(
            String operacao,
            String endpoint,
            REQ request,
            Class<RES> responseClass,
            RES retornoPadrao
    ) {
        long inicio = System.currentTimeMillis();

        try {
            ConfAppResp token = confAppService.token();

            HttpHeaders headers = defaultHeaders(token.getToken());
            HttpEntity<REQ> entity = new HttpEntity<>(request, headers);

            JsonLogUtil.logRequest(operacao, request);

            ResponseEntity<RES> response = restTemplate.exchange(
                    endpoint,
                    HttpMethod.PUT,
                    entity,
                    responseClass
            );

            JsonLogUtil.logResponse(operacao, response.getBody());

            logTempoExecucao(operacao, inicio);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return response.getBody();
            }

            LOG.log(
                    Level.WARNING,
                    "{0} retornou status {1} sem corpo válido. URL: {2}",
                    new Object[]{operacao, response.getStatusCode(), endpoint}
            );

        } catch (Exception e) {
            tratarErro(operacao, endpoint, inicio, e);
        }

        return retornoPadrao;
    }

    private <RES> RES get(
            String operacao,
            String endpoint,
            Class<RES> responseClass,
            RES retornoPadrao
    ) {
        long inicio = System.currentTimeMillis();

        try {
            ConfAppResp token = confAppService.token();

            HttpHeaders headers = defaultHeaders(token.getToken());
            HttpEntity<Void> entity = new HttpEntity<>(headers);

            ResponseEntity<RES> response = restTemplate.exchange(
                    endpoint,
                    HttpMethod.GET,
                    entity,
                    responseClass
            );

            JsonLogUtil.logResponse(operacao, response.getBody());

            logTempoExecucao(operacao, inicio);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return response.getBody();
            }

            LOG.log(
                    Level.WARNING,
                    "{0} retornou status {1} sem corpo válido. URL: {2}",
                    new Object[]{
                            operacao,
                            response.getStatusCode(),
                            endpoint
                    }
            );

        } catch (Exception e) {
            tratarErro(operacao, endpoint, inicio, e);
        }

        return retornoPadrao;
    }

    private static String serviceUrl(String base, String route) {
        if (base == null || base.isBlank()) throw new IllegalStateException("Destino aéreo não configurado.");
        return base.replaceAll("/+$", "") + "/" + route.replaceAll("^/+", "");
    }

    private HttpHeaders defaultHeaders(String bearerToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(bearerToken);
        return headers;
    }

    private void tratarErro(String operacao, String url, long inicio, Exception e) {
        logTempoExecucao(operacao, inicio);

        if (e instanceof ResourceAccessException) {
            tratarErroAcesso(operacao, url, e);
            return;
        }

        if (e instanceof RestClientResponseException) {
            tratarErroHttp(operacao, url, (RestClientResponseException) e);
            return;
        }

        LOG.log(
                Level.SEVERE,
                operacao + " - Erro inesperado ao consumir HUB. URL: " + url,
                e
        );
    }

    private void tratarErroAcesso(String operacao, String url, Exception e) {
        if (isTimeout(e)) {
            LOG.log(
                    Level.SEVERE,
                    operacao + " - Timeout ao consumir HUB. URL: " + url
                            + ". Verifique se o HUB está ativo, se a URL está correta, "
                            + "se o endpoint está demorando demais ou se o readTimeout do RestTemplate está baixo.",
                    e
            );
            return;
        }

        LOG.log(
                Level.SEVERE,
                operacao + " - Erro de conexão/acesso ao consumir HUB. URL: " + url,
                e
        );
    }

    private void tratarErroHttp(String operacao, String url, RestClientResponseException e) {
        LOG.log(
                Level.SEVERE,
                operacao + " - Erro HTTP ao consumir HUB. URL: " + url
                        + ", Status: " + e.getRawStatusCode()
        );
    }

    private boolean isTimeout(Throwable e) {
        Throwable causa = e;

        while (causa != null) {
            if (causa instanceof SocketTimeoutException) {
                return true;
            }

            causa = causa.getCause();
        }

        return false;
    }

    private void logTempoExecucao(String operacao, long inicio) {
        long fim = System.currentTimeMillis();
        long tempoMs = fim - inicio;

        LOG.log(
                Level.INFO,
                "{0} - Tempo de execução no HUB: {1} ms",
                new Object[]{operacao, tempoMs}
        );
    }

    private BilheteAereo buscarBilheteExistente(Passageiro passageiroDB, String numeroBilhete) {
        if (passageiroDB == null || passageiroDB.getBilhetes() == null || numeroBilhete == null) {
            return null;
        }

        for (BilheteAereo bilheteDB : passageiroDB.getBilhetes()) {
            if (bilheteDB != null && chaveNumeroBilhete(bilheteDB.getNumrBilhete()).equals(chaveNumeroBilhete(numeroBilhete))) {
                return bilheteDB;
            }
        }

        return null;
    }

    private boolean equalsIgnoreCase(String valor1, String valor2) {
        if (valor1 == null || valor2 == null) {
            return false;
        }

        return valor1.trim().equalsIgnoreCase(valor2.trim());
    }
}
