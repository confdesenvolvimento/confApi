package com.confApi.chatconfianca.service;

import com.confApi.chatconfianca.client.ChatConfiancaTokenProvider;
import com.confApi.config.UrlConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.web.client.RestTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import com.confApi.aereo.AereoClient;
import com.confApi.aereo.dto.ConsultarLocalizadorRequest;
import com.confApi.aereo.dto.ConsultarLocalizadorResponse;
import com.confApi.aereo.dto.FamiliaPreco;
import com.confApi.aereo.dto.PesquisaRequestDTO;
import com.confApi.aereo.dto.PesquisaResponse;
import com.confApi.aereo.dto.Preco;
import com.confApi.aereo.dto.PrecoTipo;
import com.confApi.aereo.dto.Reserva;
import com.confApi.aereo.dto.TarifarRequest;
import com.confApi.aereo.dto.TarifarResponse;
import com.confApi.aereo.dto.Trecho;
import com.confApi.aereo.dto.ValorBase;
import com.confApi.aereo.dto.ValorPassageiro;
import com.confApi.aereo.dto.ValorReserva;
import com.confApi.chatconfianca.client.ChatConfiancaManagerClient;
import com.confApi.chatconfianca.dto.enums.StatusConversa;
import com.confApi.chatconfianca.dto.enums.PrioridadeConversa;
import com.confApi.chatconfianca.dto.model.Conversa;
import com.confApi.chatconfianca.dto.model.ConversaEvento;
import com.confApi.chatconfianca.dto.model.RefAgencia;
import com.confApi.chatconfianca.dto.model.SimulacaoRemarcacao;
import com.confApi.chatconfianca.dto.remarcacao.RemarcacaoRequest;
import com.confApi.chatconfianca.dto.remarcacao.RemarcacaoSimulacaoResponse;
import com.confApi.chatconfianca.dto.remarcacao.ReservasEmitidasRemarcacaoResponse;
import com.confApi.chatconfianca.dto.response.SessaoChatResponse;
import com.confApi.db.confManager.aeroporto.AeroportoService;
import com.confApi.db.confManager.regraAereaAlteracao.RegraAereaAlteracaoManagerService;
import com.confApi.db.confManager.regraAereaAlteracao.dto.RegraAereaAlteracaoCalculoResponse;
import com.confApi.db.confManager.regraAereaAlteracao.dto.RegraAereaAlteracaoConsultaRequest;
import com.confApi.db.confManager.regraAereaAlteracao.dto.RegraAereaAlteracaoConsultaResponse;
import com.confApi.db.confManager.regraAereaAlteracao.dto.RegraAereaAlteracaoRegraResponse;
import com.confApi.endPoints.reservaAereo.ReservaAereoApi;
import com.confApi.exception.RegraDeNegocioException;
import com.confApi.hub.aereo.dto.Bilhete;
import com.confApi.hub.aereo.dto.Passageiro;
import com.confApi.hub.aereo.dto.TrechoReserva;
import com.confApi.hub.aereo.dto.Voo;
import com.confApi.hub.enumerador.TipoLimite;
import com.confApi.hub.limites.LimitesService;
import com.confApi.hub.limites.dto.Disponibilidade;
import com.confApi.hub.limites.dto.LimiteCredito;
import com.confApi.hub.limites.dto.StatusResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

@SuppressWarnings({"unchecked", "rawtypes"})
class ChatConfiancaRemarcacaoServiceTest {
    private static final Long SIMULACAO_ID = 70L;
    private static final Long CONVERSA_ID = 20L;
    private static final Integer USUARIO_ID = 101;
    private static final Integer AGENCIA_ID = 321;

    private final ChatConfiancaManagerClient manager = mock(ChatConfiancaManagerClient.class);
    private final ChatConfiancaService chatService = mock(ChatConfiancaService.class);
    private final AereoClient aereoClient = mock(AereoClient.class);
    private final AeroportoService aeroportoService = mock(AeroportoService.class);
    private final RegraAereaAlteracaoManagerService regraService =
            mock(RegraAereaAlteracaoManagerService.class);
    private final LimitesService limitesService = mock(LimitesService.class);
    private final ReservaAereoApi reservaAereoApi = mock(ReservaAereoApi.class);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    private ChatConfiancaRemarcacaoService service;
    private SimulacaoRemarcacao simulacao;
    private SessaoChatResponse sessao;
    private Conversa conversa;

    @BeforeEach
    void setUp() {
        service = new ChatConfiancaRemarcacaoService(
                manager,
                chatService,
                aereoClient,
                aeroportoService,
                regraService,
                limitesService,
                mapper,
                reservaAereoApi);

        simulacao = new SimulacaoRemarcacao();
        simulacao.setId(SIMULACAO_ID);
        simulacao.setConversaId(CONVERSA_ID);
        simulacao.setCodgUsuario(USUARIO_ID);
        simulacao.setCodgAgencia(AGENCIA_ID);
        simulacao.setLocalizador("ABC123");
        simulacao.setTrechoIndice(0);
        simulacao.setStatus("AGUARDANDO_PASSAGEIROS");
        simulacao.setExpiraEm(LocalDateTime.now().plusMinutes(20));

        conversa = new Conversa();
        conversa.setId(CONVERSA_ID);
        conversa.setSolicitanteCodgUsuario(USUARIO_ID);
        conversa.setCodgAgencia(AGENCIA_ID);
        conversa.setCodgUnidade(12);
        conversa.setStatus(StatusConversa.AGUARDANDO_SOLICITANTE);
        conversa.setMetadadosJson("{\"origem\":\"CONFIA\"}");
        when(chatService.buscarConversa(CONVERSA_ID, USUARIO_ID, false)).thenReturn(conversa);
        sessao = new SessaoChatResponse();
        RefAgencia agencia = new RefAgencia();
        agencia.setCodgAgencia(AGENCIA_ID);
        agencia.setCodgSistemaBackoffice("987");
        sessao.setAgencia(agencia);
        when(chatService.montarSessao(USUARIO_ID, null)).thenReturn(sessao);
        when(chatService.montarSessao(USUARIO_ID, AGENCIA_ID)).thenReturn(sessao);
        when(chatService.departamentoRemarcacaoDisponivel(CONVERSA_ID)).thenReturn(true);
        when(manager.get(anyString(), any(Class.class))).thenReturn(simulacao);
        when(manager.post(anyString(), any(), any(Class.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
    }

    @Test
    void deveAbrirConversaDaReservaSemIAUsandoAgenciaValidadaDaSessao() throws Exception {
        RemarcacaoRequest.AbrirConversa request = pedidoAberturaReserva();
        when(manager.get(contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "NICC3S", "LA", "Wooba")));
        when(chatService.iniciarConversaAssistida(eq(USUARIO_ID), eq(null),
                eq("Simulacao de remarcacao - NICC3S"), anyString(),
                eq(PrioridadeConversa.NORMAL), anyString(), eq(AGENCIA_ID))).thenReturn(conversa);

        assertEquals(conversa, service.abrirConversa(request));

        ArgumentCaptor<String> caminho = ArgumentCaptor.forClass(String.class);
        verify(manager).get(caminho.capture(), eq(ReservasEmitidasRemarcacaoResponse.class));
        assertTrue(caminho.getValue().contains("codgAgencia=" + AGENCIA_ID));
        assertTrue(caminho.getValue().contains("reservaId=501"));
        ArgumentCaptor<String> metadados = ArgumentCaptor.forClass(String.class);
        verify(chatService).iniciarConversaAssistida(eq(USUARIO_ID), eq(null),
                eq("Simulacao de remarcacao - NICC3S"), anyString(),
                eq(PrioridadeConversa.NORMAL), metadados.capture(), eq(AGENCIA_ID));
        assertEquals("CONFIA", mapper.readTree(metadados.getValue()).path("origem").asText());
        assertEquals("NICC3S", mapper.readTree(metadados.getValue()).path("localizador").asText());
        verify(chatService).registrarMensagemUsuarioAssistida(eq(CONVERSA_ID), eq(USUARIO_ID),
                eq("Solicitada simulacao de remarcacao da reserva NICC3S."));
        verifyNoInteractions(aereoClient, regraService, limitesService);
    }

    @Test
    void naoDeveCriarConversaQuandoReservaNaoPertenceAAgencia() {
        when(manager.get(contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class))).thenReturn(respostaSelecao());
        assertEquals(404, assertThrows(RegraDeNegocioException.class,
                () -> service.abrirConversa(pedidoAberturaReserva())).getStatus());
        verify(chatService, never()).iniciarConversaAssistida(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void naoDeveCriarConversaComLocalizadorDivergente() {
        when(manager.get(contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "OUTRO1", "LA", "Wooba")));
        assertEquals(409, assertThrows(RegraDeNegocioException.class,
                () -> service.abrirConversa(pedidoAberturaReserva())).getStatus());
        verify(chatService, never()).iniciarConversaAssistida(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void naoDeveCriarConversaSemReferenciaCompletaOuSemAgencia() {
        RemarcacaoRequest.AbrirConversa request = pedidoAberturaReserva();
        request.setReservaId(null);
        assertEquals(400, assertThrows(RegraDeNegocioException.class,
                () -> service.abrirConversa(request)).getStatus());
        sessao.setAgencia(null);
        assertEquals(403, assertThrows(RegraDeNegocioException.class,
                () -> service.abrirConversa(pedidoAberturaReserva())).getStatus());
        verify(chatService, never()).iniciarConversaAssistida(any(), any(), any(), any(), any(), any(), any());
    }

    private RemarcacaoRequest.AbrirConversa pedidoAberturaReserva() {
        RemarcacaoRequest.AbrirConversa request = new RemarcacaoRequest.AbrirConversa();
        request.setCodgUsuario(USUARIO_ID);
        request.setReservaId(501);
        request.setLocalizador(" nicc3s ");
        request.setCodgAgenciaSessao(AGENCIA_ID);
        return request;
    }

    @Test
    void deveDerivarAgenciaDaConversaEPropagarFiltrosSemFiltrarPorCriador() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao());

        service.listarReservasEmitidas(
                CONVERSA_ID,
                USUARIO_ID,
                "ABC 123",
                LocalDate.of(2026, 7, 1),
                LocalDate.of(2026, 7, 31),
                2,
                25);

        ArgumentCaptor<String> path = ArgumentCaptor.forClass(String.class);
        verify(manager).get(path.capture(), eq(ReservasEmitidasRemarcacaoResponse.class));
        assertTrue(path.getValue().contains("codgAgencia=" + AGENCIA_ID));
        assertTrue(path.getValue().contains("busca=ABC+123"));
        assertTrue(path.getValue().contains("dataEmissaoInicio=2026-07-01"));
        assertTrue(path.getValue().contains("dataEmissaoFim=2026-07-31"));
        assertTrue(path.getValue().contains("page=2"));
        assertTrue(path.getValue().contains("size=25"));
        assertFalse(path.getValue().contains("codgUsuario"));
    }

    @Test
    void deveRejeitarUsuarioDeOutraAgenciaAntesDeConsultarReservas() {
        sessao.getAgencia().setCodgAgencia(999);

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.listarReservasEmitidas(
                        CONVERSA_ID, USUARIO_ID, null, null, null, 0, 10));

        assertEquals(403, erro.getStatus());
        verify(manager, never()).get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class));
    }

    @Test
    void deveRejeitarConversaDeOutroUsuario() {
        Integer outroUsuario = 202;
        Conversa conversa = new Conversa();
        conversa.setId(CONVERSA_ID);
        conversa.setSolicitanteCodgUsuario(USUARIO_ID);
        conversa.setCodgAgencia(AGENCIA_ID);
        when(chatService.buscarConversa(CONVERSA_ID, outroUsuario, false)).thenReturn(conversa);

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.listarReservasEmitidas(
                        CONVERSA_ID, outroUsuario, null, null, null, 0, 10));

        assertEquals(403, erro.getStatus());
        verify(manager, never()).get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class));
    }

    @Test
    void naoDeveListarReservasQuandoConversaConfiaEstaEncerrada() {
        conversa.setStatus(StatusConversa.ENCERRADA);

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.listarReservasEmitidas(
                        CONVERSA_ID, USUARIO_ID, null, null, null, 0, 10));

        assertEquals(409, erro.getStatus());
        verify(manager, never()).get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class));
        verify(manager, never()).post(anyString(), any(), any(Class.class));
    }

    @Test
    void naoDeveIniciarSimulacaoQuandoConversaJaEstaComAtendimentoHumano() {
        conversa.setStatus(StatusConversa.EM_ATENDIMENTO);
        conversa.setAtendenteResponsavelCodgUsuario(700);

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.iniciar(iniciar(501, "ABC123")));

        assertEquals(409, erro.getStatus());
        verify(manager, never()).get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class));
        verify(manager, never()).post(anyString(), any(), any(Class.class));
        verify(aereoClient, never()).carregarReserva(any());
    }

    @Test
    void naoDevePermitirMutacaoDepoisQueConversaSaiuDaConfia() {
        conversa.setStatus(StatusConversa.AGUARDANDO_ATENDENTE);
        conversa.setAtendenteResponsavelCodgUsuario(700);
        RemarcacaoRequest.SelecionarPassageiros request = new RemarcacaoRequest.SelecionarPassageiros();
        request.setCodgUsuario(USUARIO_ID);
        request.setEscopo("TODOS");

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.selecionarPassageiros(SIMULACAO_ID, request));

        assertEquals(409, erro.getStatus());
        verify(manager, never()).post(anyString(), any(), any(Class.class));
        verify(aereoClient, never()).carregarReserva(any());
    }

    @Test
    void devePermitirConsultarResultadoFinalDepoisDoHandoff() {
        conversa.setStatus(StatusConversa.AGUARDANDO_ATENDENTE);
        conversa.setAtendenteResponsavelCodgUsuario(700);
        simulacao.setStatus("ENCAMINHADO");

        RemarcacaoSimulacaoResponse response = service.consultar(SIMULACAO_ID, USUARIO_ID);

        assertEquals("ENCAMINHADO", response.getStatus());
        assertEquals("Solicitacao encaminhada", response.getTitulo());
    }

    @Test
    void deveSelecionarReservaExatamentePorIdEPersistirReferencia() {
        ReservasEmitidasRemarcacaoResponse.Item item = reservaEmitida(501, "ABC123", "G3", "Wooba");
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(item));
        when(aereoClient.carregarReserva(any())).thenReturn(new ConsultarLocalizadorResponse());

        service.iniciar(iniciar(501, "abc123"));

        verify(manager).get(
                contains("codgAgencia=" + AGENCIA_ID + "&reservaId=501"),
                eq(ReservasEmitidasRemarcacaoResponse.class));
        ArgumentCaptor<SimulacaoRemarcacao> captor = ArgumentCaptor.forClass(SimulacaoRemarcacao.class);
        verify(manager, atLeastOnce()).post(
                eq("chat-confianca/persistencia/simulacoes-remarcacao"),
                captor.capture(),
                eq(SimulacaoRemarcacao.class));
        assertTrue(captor.getAllValues().stream()
                .anyMatch(itemSalvo -> Integer.valueOf(501).equals(itemSalvo.getReservaAereoId())));
    }

    @Test
    void deveAceitarReservasDasCompanhiasSuportadasIndependentementeDoSistema() {
        when(aereoClient.carregarReserva(any())).thenReturn(new ConsultarLocalizadorResponse());

        for (String companhia : List.of("G3", "LA", "JJ", "AD")) {
            when(manager.get(
                    contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                    eq(ReservasEmitidasRemarcacaoResponse.class)))
                    .thenReturn(respostaSelecao(
                            reservaEmitida(501, "ABC123", companhia, "Sistema sem integracao")));

            RemarcacaoSimulacaoResponse response = service.iniciar(iniciar(501, "ABC123"));

            assertNotNull(response, "A companhia " + companhia + " deve ser aceita.");
        }
    }

    @Test
    void deveRejeitarReservaDeCompanhiaNaoSuportadaAntesDeConsultarHub() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "AA", "Wooba")));

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.iniciar(iniciar(501, "ABC123")));

        assertEquals(409, erro.getStatus());
        assertTrue(erro.getMessage().contains("G3, LA, JJ e AD"));
        verify(aereoClient, never()).carregarReserva(any());
    }

    @Test
    void deveRejeitarReservaIdInexistenteOuDeOutraAgencia() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao());

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.iniciar(iniciar(999, "ABC123")));

        assertEquals(404, erro.getStatus());
        verify(aereoClient, never()).carregarReserva(any());
    }

    @Test
    void deveRejeitarQuandoIdNaoCorrespondeAoLocalizadorExato() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "G3", "Wooba")));

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.iniciar(iniciar(501, "XYZ999")));

        assertEquals(409, erro.getStatus());
        verify(aereoClient, never()).carregarReserva(any());
    }

    @Test
    void legadoPorLocalizadorDeveRejeitarColisaoAmbigua() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(
                        reservaEmitida(501, "ABC123", "G3", "Wooba"),
                        reservaEmitida(502, "ABC123", "LA", "Wooba")));

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.iniciar(iniciar(null, "ABC123")));

        assertEquals(409, erro.getStatus());
        verify(aereoClient, never()).carregarReserva(any());
    }

    @Test
    void naoDeveUsarPrimeiraReservaQuandoLocalizadorNaoCorresponde() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "G3", "Wooba")));
        Reserva outraReserva = new Reserva();
        outraReserva.setLocalizador("XYZ999");
        outraReserva.setStatus("CANCELADA");
        ConsultarLocalizadorResponse hub = new ConsultarLocalizadorResponse();
        hub.setReservas(List.of(outraReserva));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);

        RemarcacaoSimulacaoResponse response = service.iniciar(iniciar(501, "ABC123"));

        assertEquals("Nao foi possivel carregar a reserva informada.", response.getMensagem());
    }

    @Test
    void deveRejeitarCorrespondenciaHubDeOutraCompanhia() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "G3", "Wooba")));
        ConsultarLocalizadorResponse hub = new ConsultarLocalizadorResponse();
        hub.setReservas(List.of(reservaHub("ABC123", "Amadeus", "LA")));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.iniciar(iniciar(501, "ABC123")));

        assertEquals(409, erro.getStatus());
    }

    @Test
    void deveIgnorarSistemaAoConferirReservaCarregadaEMantenRequestWooba() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "JJ", "Sabre")));
        Reserva reservaCarregada = reservaHub("ABC123", "Amadeus", "LA");
        reservaCarregada.setDataEmissao(new java.util.Date());
        ConsultarLocalizadorResponse hub = new ConsultarLocalizadorResponse();
        hub.setReservas(List.of(reservaCarregada));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);

        RemarcacaoSimulacaoResponse response = service.iniciar(iniciar(501, "ABC123"));

        assertEquals("A reserva nao retornou passageiros.", response.getMensagem());
        ArgumentCaptor<ConsultarLocalizadorRequest> request =
                ArgumentCaptor.forClass(ConsultarLocalizadorRequest.class);
        verify(aereoClient).carregarReserva(request.capture());
        assertEquals("Wooba", request.getValue().getSistema());
        assertEquals(AGENCIA_ID, request.getValue().getAgencia().getCodgAgenciaInterno());
    }

    @Test
    void deveTratarLaDaReservaComoEquivalenteAJjRetornadaPeloHub() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "LA", "Outro sistema")));
        Reserva reservaCarregada = reservaHub("ABC123", "Sistema diferente", "JJ");
        reservaCarregada.setDataEmissao(new java.util.Date());
        ConsultarLocalizadorResponse hub = new ConsultarLocalizadorResponse();
        hub.setReservas(List.of(reservaCarregada));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);

        RemarcacaoSimulacaoResponse response = service.iniciar(iniciar(501, "ABC123"));

        assertEquals("A reserva nao retornou passageiros.", response.getMensagem());
    }

    @Test
    void deveTratarLaEJjComoMesmaCompanhiaAoValidarCodeshare() {
        prepararInicioLatam("LA", "JJ", "LA", false);

        RemarcacaoSimulacaoResponse response = service.iniciar(iniciar(501, "ABC123"));

        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertNull(response.getMotivoBloqueio());
        verify(regraService).simular(any());
    }

    @Test
    void deveManterBloqueioDeCodeshareComOperadoraDeOutraCompanhia() {
        prepararInicioLatam("LA", "LA", "AA", false);

        RemarcacaoSimulacaoResponse response = service.iniciar(iniciar(501, "ABC123"));

        assertEquals("NAO_ELEGIVEL", response.getStatus());
        assertEquals(
                "Nao encontrei trecho futuro nacional, ativo e sem codeshare que possa ser simulado automaticamente.",
                response.getMotivoBloqueio());
        verify(regraService, never()).simular(any());
    }

    @Test
    void deveManterBloqueioQuandoHubMarcaCodeshareExplicitamente() {
        prepararInicioLatam("LA", "LA", "LA", true);

        RemarcacaoSimulacaoResponse response = service.iniciar(iniciar(501, "ABC123"));

        assertEquals("NAO_ELEGIVEL", response.getStatus());
        verify(regraService, never()).simular(any());
    }

    @Test
    void devePesquisarLatamComoLaEAceitarDisponibilidadeLaParaSimulacaoJj() throws Exception {
        simulacao.setStatus("AGUARDANDO_CRITERIOS");
        simulacao.setOrigem("CGB");
        simulacao.setDestino("BSB");
        simulacao.setCompanhiaIata("JJ");
        simulacao.setPassageirosJson(
                "{\"escopo\":\"INDIVIDUAL\",\"indices\":[0],\"passageiros\":[]}");
        when(aereoClient.carregarReserva(any())).thenReturn(
                reservaLatamElegivel("JJ", "LA", "LA", false));

        Trecho opcao = opcaoPesquisa("LATAM-ID", "CGB", "BSB", "3895");
        opcao.setCompanhia(new com.confApi.hub.aereo.dto.Companhia(1, "LA", "LATAM"));
        opcao.getVoos().get(0).setCiaMandatoria(
                new com.confApi.hub.aereo.dto.Companhia(1, "LA", "LATAM"));
        PesquisaResponse disponibilidade = new PesquisaResponse();
        disponibilidade.setTrechos1(List.of(opcao));
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(List.of(disponibilidade));

        RemarcacaoRequest.Pesquisar request = new RemarcacaoRequest.Pesquisar();
        request.setCodgUsuario(USUARIO_ID);
        request.setData(LocalDate.now().plusDays(10));
        request.setPeriodo("QUALQUER");
        request.setSomenteDireto(false);

        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, request);

        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals(1, response.getOpcoes().size());
        ArgumentCaptor<PesquisaRequestDTO> pesquisa =
                ArgumentCaptor.forClass(PesquisaRequestDTO.class);
        verify(aereoClient).pesquisarDisponibilidadeEstrita(pesquisa.capture());
        assertEquals("LA", pesquisa.getValue().getCompanhias().get(0).getCodigoIata());
    }

    @Test
    void deveExibirSomenteFamiliasComTarifaIgualOuMaiorQueOriginal() throws Exception {
        Trecho opcao = opcaoPesquisa("LATAM-ID", "CGB", "BSB", "3895");
        opcao.setFamilias(List.of(
                familiaPesquisa("Menor", 250.0, 400.0),
                familiaPesquisa("Igual", 300.0, 360.0),
                familiaPesquisa("Maior", 350.0, 410.0)));
        prepararPesquisaLatamComTarifaMinima(
                opcao, "IGUAL_OU_MAIOR", 300.0);

        RemarcacaoSimulacaoResponse response = service.pesquisar(
                SIMULACAO_ID, pesquisaRemarcacao());

        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals(1, response.getOpcoes().size());
        assertEquals(List.of("Igual", "Maior"), response.getOpcoes().get(0).getFamilias()
                .stream().map(RemarcacaoSimulacaoResponse.Familia::getNome).toList());
    }

    @Test
    void deveManterTarifaMenorQuandoConfiguracaoPermite() throws Exception {
        Trecho opcao = opcaoPesquisa("LATAM-ID", "CGB", "BSB", "3895");
        opcao.setFamilias(List.of(familiaPesquisa("Menor", 250.0, 400.0)));
        prepararPesquisaLatamComTarifaMinima(
                opcao, "PODE_SER_MENOR", 300.0);

        RemarcacaoSimulacaoResponse response = service.pesquisar(
                SIMULACAO_ID, pesquisaRemarcacao());

        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals("Menor", response.getOpcoes().get(0).getFamilias().get(0).getNome());
    }

    @Test
    void deveBloquearQuandoRetarifacaoFinalFicaAbaixoDaTarifaOriginal() throws Exception {
        Trecho opcao = opcaoPesquisa("LATAM-ID", "CGB", "BSB", "3895");
        opcao.setFamilias(List.of(familiaPesquisa("Igual", 300.0, 360.0)));
        prepararPesquisaLatamComTarifaMinima(
                opcao, "IGUAL_OU_MAIOR", 300.0);
        simulacao.setStatus("AGUARDANDO_OPCAO");
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(opcao)));

        TarifarResponse tarifa = new TarifarResponse();
        Preco preco = new Preco();
        preco.setMoeda("BRL");
        PrecoTipo adulto = new PrecoTipo();
        adulto.setValorTarifa(250.0);
        adulto.setValorTaxaEmbarque(60.0);
        preco.setPrecoAdulto(adulto);
        tarifa.setPreco(preco);
        when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);
        when(regraService.simular(any())).thenReturn(
                regraPermitida(false, "IGUAL_OU_MAIOR"));

        RemarcacaoSimulacaoResponse response = service.simular(
                SIMULACAO_ID, simular(0, 0));

        assertEquals("NAO_ELEGIVEL", response.getStatus());
        assertTrue(response.getMotivoBloqueio().contains(
                "tarifa igual ou superior a tarifa original"));
    }

    @Test
    void deveManterLegadoSeguroQuandoLocalizadorTemUmaCorrespondenciaExata() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "G3", "Wooba")));
        Reserva reserva = reservaHub("ABC123", "Wooba", "G3");
        reserva.setDataEmissao(new java.util.Date());
        ConsultarLocalizadorResponse hub = new ConsultarLocalizadorResponse();
        hub.setReservas(List.of(reserva));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);

        service.iniciar(iniciar(null, "abc123"));

        verify(manager).get(
                contains("codgAgencia=" + AGENCIA_ID + "&busca=ABC123"),
                eq(ReservasEmitidasRemarcacaoResponse.class));
        ArgumentCaptor<SimulacaoRemarcacao> captor = ArgumentCaptor.forClass(SimulacaoRemarcacao.class);
        verify(manager, atLeastOnce()).post(
                eq("chat-confianca/persistencia/simulacoes-remarcacao"),
                captor.capture(),
                eq(SimulacaoRemarcacao.class));
        assertTrue(captor.getAllValues().stream()
                .anyMatch(itemSalvo -> Integer.valueOf(501).equals(itemSalvo.getReservaAereoId())));
    }

    @Test
    void deveDesambiguarHubSomenteComCompanhiaDaReservaSelecionada() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "G3", "Wooba")));

        Reserva incorreta = reservaHub("ABC123", "Amadeus", "LA");
        incorreta.setStatus("CANCELADA");
        Reserva correta = reservaHub("ABC123", "Sabre", "G3");
        correta.setDataEmissao(new java.util.Date());
        ConsultarLocalizadorResponse hub = new ConsultarLocalizadorResponse();
        hub.setReservas(List.of(incorreta, correta));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);

        RemarcacaoSimulacaoResponse response = service.iniciar(iniciar(501, "ABC123"));

        assertEquals("A reserva nao retornou passageiros.", response.getMensagem());
    }

    @Test
    void deveFalharQuandoCompanhiaAindaDeixaLocalizadorAmbiguoNoHub() {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "G3", "Wooba")));
        ConsultarLocalizadorResponse hub = new ConsultarLocalizadorResponse();
        hub.setReservas(List.of(
                reservaHub("ABC123", "Wooba", "G3"),
                reservaHub("ABC123", "Sabre", "G3")));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.iniciar(iniciar(501, "ABC123")));

        assertEquals(409, erro.getStatus());
    }

    @Test
    void deveSelecionarUmPassageiroSemIncluirOsDemais() {
        when(aereoClient.carregarReserva(any())).thenReturn(
                respostaReserva(
                        passageiro("Maria", "ADT", "001", "ATIVO"),
                        passageiro("Joao", "CHD", "002", "ATIVO")));

        RemarcacaoRequest.SelecionarPassageiros request =
                new RemarcacaoRequest.SelecionarPassageiros();
        request.setCodgUsuario(USUARIO_ID);
        request.setEscopo("INDIVIDUAL");
        request.setPassageiroIndice(1);

        RemarcacaoSimulacaoResponse response =
                service.selecionarPassageiros(SIMULACAO_ID, request);

        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertFalse(response.getPassageiros().get(0).isSelecionado());
        assertTrue(response.getPassageiros().get(1).isSelecionado());
        assertTrue(simulacao.getPassageirosJson().contains("\"indices\":[1]"));
    }

    @Test
    void naoDeveSelecionarTodosQuandoHaBilheteInativo() {
        when(aereoClient.carregarReserva(any())).thenReturn(
                respostaReserva(
                        passageiro("Maria", "ADT", "001", "ATIVO"),
                        passageiro("Joao", "CHD", "002", "CANCELADO")));

        RemarcacaoRequest.SelecionarPassageiros request =
                new RemarcacaoRequest.SelecionarPassageiros();
        request.setCodgUsuario(USUARIO_ID);
        request.setEscopo("TODOS");

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.selecionarPassageiros(SIMULACAO_ID, request));

        assertEquals(409, erro.getStatus());
    }

    @Test
    void bebeNaoDeveSerSelecionadoSemAdultoResponsavel() {
        when(aereoClient.carregarReserva(any())).thenReturn(
                respostaReserva(
                        passageiro("Maria", "ADT", "001", "ATIVO"),
                        passageiro("Bebe", "INF", "002", "ATIVO")));

        RemarcacaoRequest.SelecionarPassageiros request =
                new RemarcacaoRequest.SelecionarPassageiros();
        request.setCodgUsuario(USUARIO_ID);
        request.setEscopo("INDIVIDUAL");
        request.setPassageiroIndice(1);

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.selecionarPassageiros(SIMULACAO_ID, request));

        assertEquals(409, erro.getStatus());
    }

    @Test
    void deveOferecerIdaVoltaSomenteParaParInversoElegivelComCronologiaConhecida() {
        Reserva reserva = prepararReservaIdaVolta();
        simulacao.setStatus("AGUARDANDO_TRECHO");
        simulacao.setVersao(8);
        RemarcacaoSimulacaoResponse response = service.consultar(SIMULACAO_ID, USUARIO_ID);
        assertTrue(response.isPermiteSelecionarIdaVolta());
        assertEquals(List.of(0, 1), response.getIndicesTrechosIdaVolta());
        assertEquals(8, response.getVersao());

        reserva.getViagens().get(1).setDestino(new com.confApi.hub.aereo.dto.Aeroporto("GRU", "GRU"));
        assertFalse(service.consultar(SIMULACAO_ID, USUARIO_ID).isPermiteSelecionarIdaVolta());
        reserva.getViagens().get(1).setDestino(new com.confApi.hub.aereo.dto.Aeroporto("CGB", "CGB"));
        reserva.getViagens().get(1).getVoos().get(0).setDataPartida(null);
        assertFalse(service.consultar(SIMULACAO_ID, USUARIO_ID).isPermiteSelecionarIdaVolta());
    }

    @Test
    void deveSelecionarIdaVoltaOpcionalEOrdenarOsIndicesAntesDosPassageiros() {
        prepararReservaIdaVolta();
        when(regraService.simular(any())).thenReturn(regraPermitida(false));
        RemarcacaoRequest.SelecionarTrecho request = selecionarIdaVolta(List.of(1, 0));
        RemarcacaoSimulacaoResponse response = service.selecionarTrecho(SIMULACAO_ID, request);
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertTrue(response.isRemarcacaoConjunta());
        assertFalse(response.isRemarcacaoConjuntaObrigatoria());
        assertEquals(1, response.getOrdemTrechoAtual());
        assertEquals(2, response.getQuantidadeTrechos());
        assertEquals("[0,1]", simulacao.getTrechosIndicesJson());
        assertEquals(0, simulacao.getTrechoIndice());
        assertTrue(response.getTrechosSelecionados().isEmpty());
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void deveUsarCronologiaMesmoQuandoReservaTrazVoltaAntesDaIda() {
        Reserva reserva = prepararReservaIdaVolta();
        reserva.setViagens(List.of(reserva.getViagens().get(1), reserva.getViagens().get(0)));
        simulacao.setStatus("AGUARDANDO_TRECHO");
        assertEquals(List.of(1, 0), service.consultar(SIMULACAO_ID, USUARIO_ID).getIndicesTrechosIdaVolta());
        when(regraService.simular(any())).thenReturn(regraPermitida(false));
        RemarcacaoSimulacaoResponse response = service.selecionarTrecho(
                SIMULACAO_ID, selecionarIdaVolta(List.of(0, 1)));
        assertEquals("[1,0]", simulacao.getTrechosIndicesJson());
        assertEquals(1, simulacao.getTrechoIndice());
        assertEquals("CGB", response.getCriterios().getOrigem());
    }

    @Test
    void deveRejeitarIndicesRepetidosAusentesOuForaDaReserva() {
        prepararReservaIdaVolta();
        for (List<Integer> indices : List.of(List.<Integer>of(), List.of(0), List.of(0, 0),
                List.of(0, 2), List.of(-1, 0), java.util.Arrays.asList(0, null))) {
            assertThrows(RegraDeNegocioException.class,
                    () -> service.selecionarTrecho(SIMULACAO_ID, selecionarIdaVolta(indices)));
        }
        assertNull(simulacao.getTrechosIndicesJson());
        verify(regraService, never()).simular(any());
    }

    @Test
    void deveRejeitarIdaVoltaDeCompanhiasDiferentes() {
        Reserva reserva = prepararReservaIdaVolta();
        reserva.getViagens().get(1).setCompanhia(new com.confApi.hub.aereo.dto.Companhia(2, "AD", "AZUL"));
        assertThrows(RegraDeNegocioException.class,
                () -> service.selecionarTrecho(SIMULACAO_ID, selecionarIdaVolta(List.of(0, 1))));
        verify(regraService, never()).simular(any());
    }

    @Test
    void deveExigirRegraHomologadaCompativelNosDoisTrechos() {
        prepararReservaIdaVolta();
        RegraAereaAlteracaoConsultaResponse outraRegra = regraPermitida(false);
        outraRegra.getRegra().setId(11L);
        when(regraService.simular(any())).thenReturn(regraPermitida(false), outraRegra);
        RemarcacaoSimulacaoResponse response = service.selecionarTrecho(
                SIMULACAO_ID, selecionarIdaVolta(List.of(0, 1)));
        assertEquals("NAO_ELEGIVEL", response.getStatus());
        assertTrue(response.getMensagem().contains("regras diferentes"));
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void falhaTecnicaDaRegraAvancaPreservandoIdaVoltaEPassageiros() {
        prepararReservaIdaVolta();
        RegraAereaAlteracaoConsultaResponse erro = new RegraAereaAlteracaoConsultaResponse();
        erro.setStatus("ERRO_CONSULTA");
        when(regraService.simular(any())).thenReturn(erro);
        simulacao.setResultadosJson("dados antigos");
        simulacao.setCalculoJson("previa antiga");
        RemarcacaoSimulacaoResponse response = service.selecionarTrecho(
                SIMULACAO_ID, selecionarIdaVolta(List.of(0, 1)));
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertTrue(response.isRemarcacaoConjunta());
        assertEquals(2, response.getQuantidadeTrechos());
        assertTrue(response.getAvisoRegras().contains("Continue a solicitacao"));
        assertEquals(0, simulacao.getTrechoIndice());
        assertEquals("[0,1]", simulacao.getTrechosIndicesJson());
        assertNull(simulacao.getRegraId());
        assertNull(simulacao.getResultadosJson());
        assertNull(simulacao.getCalculoJson());
        assertNotNull(simulacao.getPassageirosJson());
        assertEquals(response.getAvisoRegras(), service.consultar(SIMULACAO_ID, USUARIO_ID).getAvisoRegras());
        verify(aereoClient, never()).tarifarEstrita(any());
        when(regraService.simular(any())).thenReturn(regraPermitida(false));
        assertEquals("AGUARDANDO_CRITERIOS", service.selecionarTrecho(
                SIMULACAO_ID, selecionarIdaVolta(List.of(0, 1))).getStatus());
        assertNull(simulacao.getMotivoBloqueio());
    }

    @Test
    void falhaNaRegraDoSegundoTrechoNaoDeveVirarRegrasComerciaisDiferentes() {
        prepararReservaIdaVolta();
        RegraAereaAlteracaoConsultaResponse erro = new RegraAereaAlteracaoConsultaResponse();
        erro.setStatus("ERRO_CONSULTA");
        when(regraService.simular(any())).thenReturn(regraPermitida(false), erro);
        RemarcacaoSimulacaoResponse response = service.selecionarTrecho(
                SIMULACAO_ID, selecionarIdaVolta(List.of(0, 1)));
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertFalse(response.getMensagem().contains("regras diferentes"));
        assertNotNull(response.getAvisoRegras());
        assertTrue(simulacao.getRegraSnapshotJson().contains("ERRO_CONSULTA"));
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void respostaNulaDaConsultaDeRegraNaoDeveSerInelegibilidadeComercial() {
        prepararReservaIdaVolta();
        when(regraService.simular(any())).thenReturn(null);
        assertEquals("AGUARDANDO_CRITERIOS", service.selecionarTrecho(
                SIMULACAO_ID, selecionarIdaVolta(List.of(0, 1))).getStatus());
    }

    @Test
    void falhaDeRegrasMantemSelecaoIndividualEPermiteEscolherPassageiros() {
        Reserva reserva = prepararReservaIdaVolta();
        reserva.setPassageiros(List.of(passageiro("Maria", "ADT", "001", "ATIVO"),
                passageiro("Joao", "ADT", "002", "ATIVO")));
        when(regraService.simular(any())).thenReturn(null);
        RemarcacaoRequest.SelecionarTrecho request = new RemarcacaoRequest.SelecionarTrecho();
        request.setCodgUsuario(USUARIO_ID);
        request.setTrechoIndice(1);
        RemarcacaoSimulacaoResponse response = service.selecionarTrecho(SIMULACAO_ID, request);
        assertEquals("AGUARDANDO_PASSAGEIROS", response.getStatus());
        assertFalse(response.isRemarcacaoConjunta());
        assertEquals("[1]", simulacao.getTrechosIndicesJson());
        assertEquals(2, response.getPassageiros().size());
        assertNull(response.getMotivoBloqueio());
        assertNotNull(response.getAvisoRegras());
    }

    @Test
    void falhaNaPrimeiraRegraNaoIgnoraRecusaComercialDoSegundoTrecho() {
        prepararReservaIdaVolta();
        RegraAereaAlteracaoConsultaResponse negada = regraPermitida(false);
        negada.setStatus("NAO_PERMITIDA");
        negada.getRegra().setPermiteAlteracao(false);
        when(regraService.simular(any())).thenReturn(null, negada);
        assertEquals("NAO_ELEGIVEL", service.selecionarTrecho(
                SIMULACAO_ID, selecionarIdaVolta(List.of(0, 1))).getStatus());
    }

    @Test
    void falhaPersistenteDeRegrasPermitePesquisarSimularEEncaminharSemInventarTotal() throws Exception {
        prepararReservaIdaVolta();
        prepararTarifacaoPermitida();
        when(regraService.simular(any())).thenReturn(null);
        assertEquals("AGUARDANDO_CRITERIOS", service.selecionarTrecho(
                SIMULACAO_ID, selecionarIdaVolta(List.of(0, 1))).getStatus());
        PesquisaResponse pesquisa = new PesquisaResponse();
        pesquisa.setTrechos1(List.of(opcaoPesquisa("IDA-ID", "CGB", "BSB", "1234")));
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(List.of(pesquisa));
        assertEquals("AGUARDANDO_OPCAO", service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao()).getStatus());
        assertEquals("AGUARDANDO_CRITERIOS", service.simular(SIMULACAO_ID, simular(0, 0)).getStatus());
        pesquisa.setTrechos1(List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678")));
        RemarcacaoRequest.Pesquisar volta = pesquisaRemarcacao();
        volta.setData(LocalDate.now().plusDays(33));
        assertEquals("AGUARDANDO_OPCAO", service.pesquisar(SIMULACAO_ID, volta).getStatus());
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertFalse(response.getPrevia().isCalculoCompleto());
        assertNull(response.getPrevia().getMulta());
        assertNull(response.getPrevia().getTotalEstimado());
        assertNull(response.getPrevia().getTotalSelecionado());
        assertNull(response.getPrevia().getPassageiros().get(0).getMulta());
        assertNull(response.getPrevia().getPassageiros().get(0).getTotalEstimado());
        assertFalse(response.isExigeFormaPagamento());
        assertTrue(response.isPermiteEncaminhar());
        assertEquals(2, response.getPrevia().getTrechosSelecionados().size());
        RemarcacaoSimulacaoResponse retomada = service.consultar(SIMULACAO_ID, USUARIO_ID);
        assertTrue(retomada.isPermiteEncaminhar());
        assertNotNull(retomada.getAvisoRegras());
        RemarcacaoRequest.Encaminhar encaminhar = new RemarcacaoRequest.Encaminhar();
        encaminhar.setCodgUsuario(USUARIO_ID);
        assertEquals("ENCAMINHADO", service.encaminhar(SIMULACAO_ID, encaminhar).getStatus());
        verify(chatService).registrarMensagemSistema(eq(CONVERSA_ID),
                contains("total pendentes de validacao"), contains("\"calculoCompleto\":false"));
        verifyNoInteractions(limitesService);
    }

    @Test
    void falhaApenasNoCalculoFinalGeraResumoPendenteSemBloquear() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        prepararTarifacaoPermitida();
        when(regraService.simular(any())).thenReturn(null);
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertFalse(response.getPrevia().isCalculoCompleto());
        assertTrue(response.isPermiteEncaminhar());
        assertNull(response.getPrevia().getTotalEstimado());
    }

    @Test
    void regrasRecuperadasAntesDoCalculoRestauramPreviaCompleta() throws Exception {
        prepararSimulacaoConjunta();
        RegraAereaAlteracaoConsultaResponse erro = new RegraAereaAlteracaoConsultaResponse();
        erro.setStatus("ERRO_CONSULTA");
        simulacao.setRegraSnapshotJson(mapper.writeValueAsString(List.of(erro, erro)));
        service.simular(SIMULACAO_ID, simular(0, 0));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        prepararTarifacaoPermitida();
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertTrue(response.getPrevia().isCalculoCompleto());
        assertNotNull(response.getPrevia().getTotalEstimado());
        assertNull(response.getAvisoRegras());
    }

    @Test
    void recusaComercialAoReconsultarRegraPendenteContinuaBloqueando() throws Exception {
        prepararSimulacaoConjunta();
        RegraAereaAlteracaoConsultaResponse erro = new RegraAereaAlteracaoConsultaResponse();
        erro.setStatus("ERRO_CONSULTA");
        simulacao.setRegraSnapshotJson(mapper.writeValueAsString(List.of(erro, erro)));
        service.simular(SIMULACAO_ID, simular(0, 0));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        prepararTarifacaoPermitida();
        RegraAereaAlteracaoConsultaResponse negada = regraPermitida(false);
        negada.setStatus("NAO_PERMITIDA");
        negada.getRegra().setPermiteAlteracao(false);
        negada.setMensagem("Tarifa nao permite alteracao.");
        when(regraService.simular(any())).thenReturn(negada);
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("NAO_ELEGIVEL", response.getStatus());
        assertEquals(negada.getMensagem(), response.getMotivoBloqueio());
        assertNull(response.getPrevia());
    }

    @Test
    void falhaNoCalculoNaoIgnoraTarifaMinimaJaConfirmada() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        Reserva reserva = prepararReservaIdaVolta();
        definirTarifaOriginal(reserva, 500.0);
        simulacao.setRegraSnapshotJson(mapper.writeValueAsString(regraPermitida(false, "IGUAL_OU_MAIOR")));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        prepararTarifacaoPermitida();
        when(regraService.simular(any())).thenReturn(null);
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("NAO_ELEGIVEL", response.getStatus());
        assertTrue(response.getMensagem().contains("tarifa igual ou superior"));
    }

    @Test
    void selecaoComConexaoMantemTodosOsVoosDoTrecho() {
        Reserva reserva = prepararReservaIdaVolta();
        reserva.getViagens().get(0).setVoos(List.of(voo("CGB", "GRU", "1111"), voo("GRU", "BSB", "2222")));
        simulacao.setStatus("AGUARDANDO_TRECHO");
        RemarcacaoSimulacaoResponse card = service.consultar(SIMULACAO_ID, USUARIO_ID);
        assertEquals(2, card.getTrechos().size());
        assertEquals(2, card.getTrechos().get(0).getVoos().size());
        assertEquals("CGB", card.getTrechos().get(0).getOrigem());
        assertEquals("BSB", card.getTrechos().get(0).getDestino());
        when(regraService.simular(any())).thenReturn(regraPermitida(false));
        RemarcacaoRequest.SelecionarTrecho request = new RemarcacaoRequest.SelecionarTrecho();
        request.setCodgUsuario(USUARIO_ID); request.setTrechoIndice(0);
        assertEquals("AGUARDANDO_CRITERIOS", service.selecionarTrecho(SIMULACAO_ID, request).getStatus());
        assertTrue(simulacao.getTrechoOriginalJson().contains("1111"));
        assertTrue(simulacao.getTrechoOriginalJson().contains("2222"));
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void devePreservarExigenciaConjuntaAoEscolherSomenteVolta() {
        prepararReservaIdaVolta();
        when(regraService.simular(any())).thenReturn(regraPermitida(true));
        RemarcacaoRequest.SelecionarTrecho request = new RemarcacaoRequest.SelecionarTrecho();
        request.setCodgUsuario(USUARIO_ID);
        request.setTrechoIndice(1);
        RemarcacaoSimulacaoResponse response = service.selecionarTrecho(SIMULACAO_ID, request);
        assertTrue(response.isRemarcacaoConjuntaObrigatoria());
        assertEquals("[0,1]", simulacao.getTrechosIndicesJson());
        assertEquals(0, simulacao.getTrechoIndice());
    }

    @Test
    void deveAtivarFluxoConjuntoPelaConfiguracaoDaRegra() {
        simulacao.setStatus("AGUARDANDO_TRECHO");
        Passageiro passageiro = passageiro("Maria", "ADT", "001", "ATIVO");
        Reserva reserva = new Reserva();
        reserva.setLocalizador("ABC123");
        reserva.setPassageiros(List.of(passageiro));
        reserva.setViagens(List.of(
                trechoReserva("CGB", "BSB", "1234"),
                trechoReserva("BSB", "CGB", "5678")));
        definirTarifaOriginal(reserva, 0);
        ConsultarLocalizadorResponse hub = new ConsultarLocalizadorResponse();
        hub.setReservas(List.of(reserva));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);
        when(aeroportoService.findIatasAeroportosNacionais())
                .thenReturn(java.util.Set.of("CGB", "BSB"));
        when(regraService.simular(any())).thenReturn(regraPermitida(true));

        RemarcacaoRequest.SelecionarTrecho request = new RemarcacaoRequest.SelecionarTrecho();
        request.setCodgUsuario(USUARIO_ID);
        request.setTrechoIndice(0);
        RemarcacaoSimulacaoResponse response =
                service.selecionarTrecho(SIMULACAO_ID, request);

        assertTrue(response.isRemarcacaoConjunta());
        assertTrue(response.isRemarcacaoConjuntaObrigatoria());
        assertEquals(2, response.getQuantidadeTrechos());
        assertEquals("[0,1]", simulacao.getTrechosIndicesJson());
        assertTrue(simulacao.getTrechosOriginaisJson().contains("5678"));
    }

    @Test
    void deveExigirSelecaoDaVoltaAntesDeTarifarRemarcacaoConjunta() throws Exception {
        prepararSimulacaoConjunta();

        RemarcacaoSimulacaoResponse response =
                service.simular(SIMULACAO_ID, simular(0, 0));

        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertTrue(response.isRemarcacaoConjunta());
        assertEquals(2, response.getQuantidadeTrechos());
        assertEquals(2, response.getOrdemTrechoAtual());
        assertEquals(Integer.valueOf(1), simulacao.getTrechoIndice());
        assertTrue(simulacao.getOfertaSelecionadaJson().contains("\"trechoIndice\":0"));
        assertEquals(1, response.getTrechosSelecionados().size());
        assertEquals(0, response.getTrechosSelecionados().get(0).getTrechoIndice());
        assertEquals(LocalDate.now().plusDays(30), response.getCriterios().getDataMinima());
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void devePreservarIdaSelecionadaAoPesquisarEConsultarVolta() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        String ofertaIda = simulacao.getOfertaSelecionadaJson();
        PesquisaResponse pesquisa = new PesquisaResponse();
        pesquisa.setTrechos1(List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678")));
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(List.of(pesquisa));
        RemarcacaoRequest.Pesquisar request = pesquisaRemarcacao();
        request.setData(LocalDate.now().plusDays(33));

        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, request);
        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals(ofertaIda, simulacao.getOfertaSelecionadaJson());
        assertEquals(1, response.getTrechosSelecionados().size());
        assertEquals("CGB", response.getTrechosSelecionados().get(0).getVoo().getOrigem());
        assertEquals(1, service.consultar(SIMULACAO_ID, USUARIO_ID).getTrechosSelecionados().size());
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void deveRejeitarDataDaVoltaAnteriorAChegadaDaIdaSemApagarSelecao() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        String ofertaIda = simulacao.getOfertaSelecionadaJson();
        RemarcacaoRequest.Pesquisar request = pesquisaRemarcacao();
        request.setData(LocalDate.now().plusDays(29));
        assertThrows(RegraDeNegocioException.class, () -> service.pesquisar(SIMULACAO_ID, request));
        assertEquals(ofertaIda, simulacao.getOfertaSelecionadaJson());
        verify(aereoClient, never()).pesquisarDisponibilidadeEstrita(any());
    }

    @Test
    void deveValidarHorarioDaVoltaNoMesmoDiaAntesDeTarifar() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        Trecho volta = opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678");
        Voo voo = volta.getVoos().get(0);
        definirHorario(voo, LocalDate.now().plusDays(30), "12:30", "14:30");
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(volta)));
        String ofertaIda = simulacao.getOfertaSelecionadaJson();
        assertThrows(RegraDeNegocioException.class, () -> service.simular(SIMULACAO_ID, simular(0, 0)));
        assertEquals(ofertaIda, simulacao.getOfertaSelecionadaJson());
        verify(aereoClient, never()).tarifarEstrita(any());

        definirHorario(voo, LocalDate.now().plusDays(30), "13:30", "15:30");
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(volta)));
        prepararTarifacaoPermitida();
        assertEquals("PREVIA_DISPONIVEL", service.simular(SIMULACAO_ID, simular(0, 0)).getStatus());
    }

    @Test
    void deveAceitarHorarioLocalDeChegadaIgualAPartidaEmAeroportosComFusosDistintos() throws Exception {
        Reserva reserva = prepararReservaIdaVolta();
        reserva.getViagens().get(0).getVoos().get(0).setHoraChegada("10:30");
        simulacao.setStatus("AGUARDANDO_TRECHO");
        assertTrue(service.consultar(SIMULACAO_ID, USUARIO_ID).isPermiteSelecionarIdaVolta());

        prepararSimulacaoConjunta();
        Trecho ida = opcaoPesquisa("IDA-ID", "CGB", "BSB", "1234");
        ida.getVoos().get(0).setHoraChegada("10:30");
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(ida)));
        assertEquals("AGUARDANDO_CRITERIOS", service.simular(SIMULACAO_ID, simular(0, 0)).getStatus());
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        prepararTarifacaoPermitida();
        assertEquals("PREVIA_DISPONIVEL", service.simular(SIMULACAO_ID, simular(0, 0)).getStatus());
    }

    @Test
    void deveNaoFiltrarTarifaMinimaIndividualNoFluxoConjunto() throws Exception {
        Trecho opcao = opcaoPesquisa("IDA-ID", "CGB", "BSB", "1234");
        opcao.setFamilias(List.of(familiaPesquisa("Light", 250.0, 300.0)));
        prepararPesquisaLatamComTarifaMinima(opcao, "IGUAL_OU_MAIOR", 500.0);
        simulacao.setTrechosIndicesJson("[0,1]");
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals(1, response.getOpcoes().size());
        assertEquals(1, response.getOpcoes().get(0).getFamilias().size());
    }

    @Test
    void deveAplicarMinimoNoTotalTarifadoDaIdaEVolta() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        Reserva reserva = prepararReservaIdaVolta();
        definirTarifaOriginal(reserva, 500.0);
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        prepararTarifacaoPermitida();
        when(regraService.simular(any())).thenReturn(regraPermitida(false, "IGUAL_OU_MAIOR"));

        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("NAO_ELEGIVEL", response.getStatus());
        assertTrue(response.getMensagem().contains("tarifa igual ou superior"));
        verify(aereoClient).tarifarEstrita(any());
    }

    @Test
    void deveCobrarUmUnicoTotalConsolidadoSemDuplicarMultaPorTrecho() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        prepararTarifacaoPermitida();
        RegraAereaAlteracaoConsultaResponse regra = regraPermitida(false);
        regra.getCalculo().setValorMulta(new BigDecimal("50.00"));
        regra.getCalculo().setDiferencaTarifaria(new BigDecimal("30.00"));
        regra.getCalculo().setTaxaServico(new BigDecimal("10.00"));
        regra.getCalculo().setTotalPrevisto(new BigDecimal("90.00"));
        when(regraService.simular(any())).thenReturn(regra);

        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertEquals(2, response.getPrevia().getTrechosSelecionados().size());
        assertEquals(new BigDecimal("50.00"), response.getPrevia().getMulta());
        assertEquals(new BigDecimal("90.00"), response.getPrevia().getTotalEstimado());
        assertEquals(response.getPrevia().getTotalEstimado(), response.getPrevia().getTotalSelecionado());
        verify(aereoClient).tarifarEstrita(any());
        verify(regraService).simular(any());
    }

    @Test
    void deveTarifarIdaEVoltaEAplicarRegraEmDoisTrechos() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));

        prepararTarifacaoPermitida();

        RemarcacaoSimulacaoResponse response =
                service.simular(SIMULACAO_ID, simular(0, 0));

        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertEquals(2, response.getPrevia().getTrechosSelecionados().size());
        assertEquals(List.of(0, 1), response.getTrechosSelecionados().stream()
                .map(RemarcacaoSimulacaoResponse.TrechoSelecionado::getTrechoIndice).toList());
        ArgumentCaptor<TarifarRequest> tarifaRequest = ArgumentCaptor.forClass(TarifarRequest.class);
        verify(aereoClient).tarifarEstrita(tarifaRequest.capture());
        assertEquals("IDA-ID", tarifaRequest.getValue().getIdentificacaoViagem());
        assertEquals("VOLTA-ID", tarifaRequest.getValue().getIdentificacaoDaViagemVolta());
        assertEquals(List.of(1, 2), tarifaRequest.getValue().getClasses().stream()
                .map(item -> item.getTrecho()).distinct().collect(java.util.stream.Collectors.toList()));

        ArgumentCaptor<RegraAereaAlteracaoConsultaRequest> regraRequest =
                ArgumentCaptor.forClass(RegraAereaAlteracaoConsultaRequest.class);
        verify(regraService).simular(regraRequest.capture());
        assertEquals(2, regraRequest.getValue().getQuantidadeTrechos());
        assertFalse(regraRequest.getValue().getFamiliaTarifariaAlterada());
    }

    @Test
    void deveInformarAoManagerQuandoAlgumTrechoMudaDeFamilia() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa(
                        "VOLTA-ID", "BSB", "CGB", "5678", "PLUS", "Plus"))));
        prepararTarifacaoPermitida();

        service.simular(SIMULACAO_ID, simular(0, 0));

        ArgumentCaptor<RegraAereaAlteracaoConsultaRequest> regraRequest =
                ArgumentCaptor.forClass(RegraAereaAlteracaoConsultaRequest.class);
        verify(regraService).simular(regraRequest.capture());
        assertTrue(regraRequest.getValue().getFamiliaTarifariaAlterada());
    }

    @Test
    void deveRegistrarCartaoComoPreferenciaSemProcessarPagamento() throws Exception {
        prepararPrevia("437.17");

        RemarcacaoSimulacaoResponse response =
                service.selecionarFormaPagamento(SIMULACAO_ID, formaPagamento(2));

        assertTrue(response.isExigeFormaPagamento());
        assertTrue(response.isPermiteEncaminhar());
        assertEquals(2, response.getFormaPagamentoSelecionada().getCodigo());
        assertEquals("CARTAO", response.getFormaPagamentoSelecionada().getChave());
        assertEquals("PREFERENCIA_REGISTRADA",
                response.getFormaPagamentoSelecionada().getStatus());
        assertEquals(2, simulacao.getFormaPagamentoCodigo());
        assertEquals("PREFERENCIA_REGISTRADA", simulacao.getPagamentoStatus());
        assertNotNull(simulacao.getPagamentoSelecionadoEm());
        verify(chatService).registrarMensagemBot(
                eq(CONVERSA_ID),
                org.mockito.ArgumentMatchers.contains("Nenhuma cobranca"),
                org.mockito.ArgumentMatchers.contains("\"formaPagamentoSelecionada\""));
    }

    @Test
    void deveDisponibilizarFaturaQuandoLimiteConfirmadoCobreTotal() throws Exception {
        prepararPrevia("437.17");
        mockLimiteFaturado("500,00");

        RemarcacaoSimulacaoResponse response =
                service.selecionarFormaPagamento(SIMULACAO_ID, formaPagamento(1));

        assertEquals(1, response.getFormaPagamentoSelecionada().getCodigo());
        assertEquals("FATURA", response.getFormaPagamentoSelecionada().getChave());
        assertEquals("DISPONIVEL", response.getFormasPagamento().get(0).getStatus());
        assertTrue(response.getFormasPagamento().get(0).isDisponivel());
        verify(manager).post(
                eq("chat-confianca/persistencia/conversa-eventos"),
                any(ConversaEvento.class),
                eq(ConversaEvento.class));
    }

    @Test
    void naoDeveAceitarFaturaQuandoLimiteConfirmadoForInsuficiente() throws Exception {
        prepararPrevia("437.17");
        mockLimiteFaturado("100,00");

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.selecionarFormaPagamento(SIMULACAO_ID, formaPagamento(1)));

        assertEquals(409, erro.getStatus());
        assertNull(simulacao.getFormaPagamentoCodigo());
    }

    @Test
    void deveManterFaturaSelecionavelQuandoConsultaNaoPuderConfirmarLimite() throws Exception {
        prepararPrevia("437.17");
        when(limitesService.checkLimiteApi(any())).thenReturn(new StatusResponse(1, "Indisponivel"));

        RemarcacaoSimulacaoResponse response =
                service.selecionarFormaPagamento(SIMULACAO_ID, formaPagamento(1));

        assertEquals("SUJEITA_VALIDACAO", response.getFormasPagamento().get(0).getStatus());
        assertEquals(1, response.getFormaPagamentoSelecionada().getCodigo());
        assertEquals("PREFERENCIA_REGISTRADA_SUJEITA_VALIDACAO",
                response.getFormaPagamentoSelecionada().getStatus());
        assertEquals("PREFERENCIA_REGISTRADA_SUJEITA_VALIDACAO",
                simulacao.getPagamentoStatus());
        assertTrue(response.isPermiteEncaminhar());
    }

    @Test
    void deveTratarFalhaTecnicaNaConsultaComoSujeitaValidacao() throws Exception {
        prepararPrevia("437.17");
        when(limitesService.checkLimiteApi(any())).thenReturn(new StatusResponse(0, "OK"));
        Disponibilidade indisponibilidadeTecnica = new Disponibilidade(List.of());
        indisponibilidadeTecnica.setConsultaConfirmada(false);
        indisponibilidadeTecnica.setMensagemConsulta("Servico indisponivel");
        when(limitesService.consultaLimiteApi(any())).thenReturn(indisponibilidadeTecnica);

        RemarcacaoSimulacaoResponse response =
                service.selecionarFormaPagamento(SIMULACAO_ID, formaPagamento(1));

        assertEquals("SUJEITA_VALIDACAO", response.getFormasPagamento().get(0).getStatus());
        assertTrue(response.getFormasPagamento().get(0).isDisponivel());
    }

    @Test
    void deveIndisponibilizarFaturaQuandoConsultaConfirmadaNaoRetornarFaturado() throws Exception {
        prepararPrevia("437.17");
        when(limitesService.checkLimiteApi(any())).thenReturn(new StatusResponse(0, "OK"));
        Disponibilidade semFaturado = new Disponibilidade(List.of());
        semFaturado.setConsultaConfirmada(true);
        when(limitesService.consultaLimiteApi(any())).thenReturn(semFaturado);

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.selecionarFormaPagamento(SIMULACAO_ID, formaPagamento(1)));

        assertEquals(409, erro.getStatus());
        assertNull(simulacao.getFormaPagamentoCodigo());
    }

    @Test
    void naoDeveEncaminharDiferencaPositivaSemPreferenciaPagamento() throws Exception {
        prepararPrevia("80.00");

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.encaminhar(SIMULACAO_ID, encaminhar()));

        assertEquals(409, erro.getStatus());
        verify(chatService, never())
                .encaminharConversaParaDepartamentoRemarcacao(any(), any(), anyString());
    }

    @Test
    void deveEncaminharTotalZeroSemSolicitarFormaPagamento() throws Exception {
        prepararPrevia("0.00");

        RemarcacaoSimulacaoResponse response =
                service.encaminhar(SIMULACAO_ID, encaminhar());

        assertEquals("ENCAMINHADO", response.getStatus());
        assertFalse(response.isExigeFormaPagamento());
        assertNull(response.getFormaPagamentoSelecionada());
        verify(chatService).encaminharConversaParaDepartamentoRemarcacao(
                eq(CONVERSA_ID), eq(USUARIO_ID), anyString());
    }

    @Test
    void deveEnviarHandoffV2ComPreviaEPreferencia() throws Exception {
        prepararPrevia("80.00");
        simulacao.setTrechoOriginalJson(
                "{\"origem\":{\"codigoIata\":\"CGB\"},"
                        + "\"destino\":{\"codigoIata\":\"BSB\"},"
                        + "\"companhia\":{\"codigoIata\":\"G3\"},"
                        + "\"voos\":[{\"numeroVoo\":\"1234\",\"dataPartida\":1893456000000,"
                        + "\"horaPartida\":\"10:30\",\"dataChegada\":1893466800000,"
                        + "\"horaChegada\":\"13:30\"}]}");
        service.selecionarFormaPagamento(SIMULACAO_ID, formaPagamento(2));

        RemarcacaoSimulacaoResponse response =
                service.encaminhar(SIMULACAO_ID, encaminhar());

        assertEquals("ENCAMINHADO", response.getStatus());
        assertNotNull(response.getPrevia());
        assertEquals(2, response.getFormaPagamentoSelecionada().getCodigo());
        assertEquals(1, response.getTrechos().size());
        assertTrue(response.getTrechos().get(0).isSelecionado());
        assertEquals("CGB", response.getTrechos().get(0).getOrigem());
        assertEquals("1234", response.getTrechos().get(0).getNumeroVoos());
        verify(chatService).registrarMensagemSistema(
                eq(CONVERSA_ID),
                org.mockito.ArgumentMatchers.contains("Pagamento preferido Cartao"),
                org.mockito.ArgumentMatchers.argThat(json ->
                        json.contains("\"handoffSchema\":\"chat.reschedule.handoff.v2\"")
                                && json.contains("\"status\":\"ENCAMINHADO\"")));
    }

    @Test
    void deveManterSimulacaoRetomavelQuandoFalharRegistroDoHandoff() throws Exception {
        prepararPrevia("0.00");
        when(chatService.registrarMensagemSistema(any(), anyString(), anyString()))
                .thenThrow(new RuntimeException("Falha ao registrar handoff"))
                .thenReturn(null);

        assertThrows(
                RuntimeException.class,
                () -> service.encaminhar(SIMULACAO_ID, encaminhar()));

        assertEquals("PREVIA_DISPONIVEL", simulacao.getStatus());

        RemarcacaoSimulacaoResponse response =
                service.encaminhar(SIMULACAO_ID, encaminhar());

        assertEquals("ENCAMINHADO", response.getStatus());
        assertEquals("ENCAMINHADO", simulacao.getStatus());
    }

    @Test
    void deveTransportarMotivoDeInelegibilidadeNoHandoff() {
        simulacao.setStatus("NAO_ELEGIVEL");
        simulacao.setMotivoBloqueio("Bilhete nao contempla o trecho selecionado.");

        RemarcacaoSimulacaoResponse response =
                service.encaminhar(SIMULACAO_ID, encaminhar());

        assertEquals("Bilhete nao contempla o trecho selecionado.",
                response.getMotivoBloqueio());
        verify(chatService).registrarMensagemSistema(
                eq(CONVERSA_ID),
                anyString(),
                org.mockito.ArgumentMatchers.contains(
                        "\"motivoBloqueio\":\"Bilhete nao contempla o trecho selecionado.\""));
    }

    @Test
    void falhaNoEventoPosHandoffNaoDeveInvalidarEncaminhamento() throws Exception {
        prepararPrevia("0.00");
        when(manager.post(
                eq("chat-confianca/persistencia/conversa-eventos"),
                any(ConversaEvento.class),
                eq(ConversaEvento.class)))
                .thenThrow(new RuntimeException("Falha no evento"));

        RemarcacaoSimulacaoResponse response =
                service.encaminhar(SIMULACAO_ID, encaminhar());

        assertEquals("ENCAMINHADO", response.getStatus());
        assertEquals("ENCAMINHADO", simulacao.getStatus());
    }

    @Test
    void naoDeveAceitarPreferenciaComPreviaExpirada() throws Exception {
        prepararPrevia("80.00");
        RemarcacaoSimulacaoResponse.Previa previa =
                mapper.readValue(simulacao.getCalculoJson(), RemarcacaoSimulacaoResponse.Previa.class);
        previa.setValidoAte(LocalDateTime.now().minusMinutes(1));
        simulacao.setCalculoJson(mapper.writeValueAsString(previa));

        RegraDeNegocioException erro = assertThrows(
                RegraDeNegocioException.class,
                () -> service.selecionarFormaPagamento(SIMULACAO_ID, formaPagamento(2)));

        assertEquals(409, erro.getStatus());
    }

    @Test
    void voltarDosPassageirosDeveLimparSelecaoEDarNovaEscolhaDosTrechos() throws Exception {
        prepararNavegacaoVoltar();
        simulacao.setStatus("AGUARDANDO_PASSAGEIROS");
        marcarCalculoEPagamentoObsoletos();

        RemarcacaoSimulacaoResponse response = service.voltar(SIMULACAO_ID, voltar());

        assertEquals("AGUARDANDO_TRECHO", response.getStatus());
        assertNull(simulacao.getTrechoIndice());
        assertNull(simulacao.getTrechosIndicesJson());
        assertNull(simulacao.getCriteriosJson());
        assertNull(simulacao.getResultadosJson());
        assertNull(simulacao.getOfertaSelecionadaJson());
        assertNull(simulacao.getPassageirosJson());
        assertCalculoEPagamentoLimpos(response);
        assertEquals(2, response.getTrechos().size());
        assertTrue(response.isPermiteSelecionarIdaVolta());
        assertFalse(response.isPermiteVoltar());
        assertEquals(SIMULACAO_ID, response.getId());
        assertEquals(CONVERSA_ID, response.getConversaId());
    }

    @Test
    void voltarDosCriteriosDaIdaDevePermitirRevisarMesmoPassageiroUnico() throws Exception {
        prepararNavegacaoVoltar();
        simulacao.setStatus("AGUARDANDO_CRITERIOS");
        marcarCalculoEPagamentoObsoletos();

        RemarcacaoSimulacaoResponse response = service.voltar(SIMULACAO_ID, voltar());

        assertEquals("AGUARDANDO_PASSAGEIROS", response.getStatus());
        assertEquals(1, response.getPassageiros().size());
        assertFalse(response.getPassageiros().get(0).isSelecionado());
        assertEquals(0, mapper.readTree(simulacao.getPassageirosJson()).path("indices").size());
        assertEquals("[0,1]", simulacao.getTrechosIndicesJson());
        assertEquals(0, simulacao.getTrechoIndice());
        assertNull(simulacao.getCriteriosJson());
        assertNull(simulacao.getResultadosJson());
        assertNull(simulacao.getOfertaSelecionadaJson());
        assertCalculoEPagamentoLimpos(response);
        assertTrue(response.isPermiteVoltar());
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void voltarDasOpcoesDaVoltaDeveRestaurarPreferenciasEPreservarIda() throws Exception {
        prepararNavegacaoVoltar();
        service.simular(SIMULACAO_ID, simular(0, 0));
        RemarcacaoRequest.Pesquisar criterios = pesquisaVoltar(33, "TARDE", true);
        simulacao.setCriteriosJson(mapper.writeValueAsString(criterios));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        simulacao.setStatus("AGUARDANDO_OPCAO");
        String passageiros = simulacao.getPassageirosJson();
        marcarCalculoEPagamentoObsoletos();

        RemarcacaoSimulacaoResponse response = service.voltar(SIMULACAO_ID, voltar());

        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertEquals(1, simulacao.getTrechoIndice());
        assertEquals(1, response.getTrechosSelecionados().size());
        assertEquals(0, response.getTrechosSelecionados().get(0).getTrechoIndice());
        assertEquals(passageiros, simulacao.getPassageirosJson());
        assertNull(simulacao.getResultadosJson());
        assertTrue(response.isPreferenciasRestauradas());
        assertEquals(criterios.getData(), response.getCriterios().getDataSugerida());
        assertEquals("TARDE", response.getCriterios().getPeriodo());
        assertTrue(response.getCriterios().isSomenteDireto());
        assertCalculoEPagamentoLimpos(response);
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void voltarDosCriteriosDaVoltaDeveRestaurarPesquisaDaIdaSemTarifar() throws Exception {
        prepararNavegacaoVoltar();
        String resultadosIda = simulacao.getResultadosJson();
        String criteriosIda = simulacao.getCriteriosJson();
        String passageiros = simulacao.getPassageirosJson();
        service.simular(SIMULACAO_ID, simular(0, 0));

        RemarcacaoSimulacaoResponse response = service.voltar(SIMULACAO_ID, voltar());

        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals(0, simulacao.getTrechoIndice());
        assertEquals("CGB", simulacao.getOrigem());
        assertEquals("BSB", simulacao.getDestino());
        assertEquals(mapper.readTree(resultadosIda), mapper.readTree(simulacao.getResultadosJson()));
        assertEquals(mapper.readTree(criteriosIda), mapper.readTree(simulacao.getCriteriosJson()));
        assertEquals(passageiros, simulacao.getPassageirosJson());
        assertTrue(response.getTrechosSelecionados().isEmpty());
        assertEquals(1, response.getOpcoes().size());
        assertTrue(response.isPreferenciasRestauradas());
        assertEquals(LocalDate.now().plusDays(30), response.getCriterios().getDataSugerida());
        assertCalculoEPagamentoLimpos(response);
        verify(aereoClient, never()).tarifarEstrita(any());

        RemarcacaoSimulacaoResponse consulta = service.consultar(SIMULACAO_ID, USUARIO_ID);
        assertTrue(consulta.isPermiteVoltar());
        assertNotNull(consulta.getLabelVoltar());
        assertTrue(consulta.isPreferenciasRestauradas());
        assertEquals(response.getCriterios().getDataSugerida(), consulta.getCriterios().getDataSugerida());
        verify(aereoClient, never()).pesquisarDisponibilidadeEstrita(any());
    }

    @Test
    void voltarDaVoltaLegadaSemSnapshotDeveReabrirCriteriosDaIda() throws Exception {
        prepararNavegacaoVoltar();
        service.simular(SIMULACAO_ID, simular(0, 0));
        com.fasterxml.jackson.databind.node.ObjectNode selecao =
                (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(simulacao.getOfertaSelecionadaJson());
        for (com.fasterxml.jackson.databind.JsonNode item : selecao.path("trechos")) {
            ((com.fasterxml.jackson.databind.node.ObjectNode) item).remove("criteriosPesquisa");
            ((com.fasterxml.jackson.databind.node.ObjectNode) item).remove("resultadosPesquisa");
        }
        simulacao.setOfertaSelecionadaJson(mapper.writeValueAsString(selecao));

        RemarcacaoSimulacaoResponse response = service.voltar(SIMULACAO_ID, voltar());

        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertEquals(0, simulacao.getTrechoIndice());
        assertNull(simulacao.getResultadosJson());
        assertTrue(response.getTrechosSelecionados().isEmpty());
        assertNotNull(response.getCriterios());
        assertFalse(response.isPreferenciasRestauradas());
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void voltarDaPreviaConjuntaDeveReabrirVoltaEInvalidarPrecoEPagamento() throws Exception {
        prepararNavegacaoVoltar();
        service.simular(SIMULACAO_ID, simular(0, 0));
        simulacao.setCriteriosJson(mapper.writeValueAsString(pesquisaVoltar(33, "TARDE", true)));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        String resultadosVolta = simulacao.getResultadosJson();
        prepararTarifacaoPermitida();
        service.simular(SIMULACAO_ID, simular(0, 0));
        simulacao.setFormaPagamentoCodigo(2);
        simulacao.setFormaPagamentoDescricao("Cartao");
        simulacao.setPagamentoStatus("PREFERENCIA_REGISTRADA");
        simulacao.setPagamentoSelecionadoEm(LocalDateTime.now());

        RemarcacaoSimulacaoResponse response = service.voltar(SIMULACAO_ID, voltar());

        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals(1, simulacao.getTrechoIndice());
        assertEquals("BSB", response.getCriterios().getOrigem());
        assertEquals(mapper.readTree(resultadosVolta), mapper.readTree(simulacao.getResultadosJson()));
        assertEquals(1, response.getTrechosSelecionados().size());
        assertEquals(0, response.getTrechosSelecionados().get(0).getTrechoIndice());
        assertCalculoEPagamentoLimpos(response);
        assertTrue(response.isPreferenciasRestauradas());
        verify(aereoClient).tarifarEstrita(any());
        assertThrows(RegraDeNegocioException.class,
                () -> service.encaminhar(SIMULACAO_ID, encaminhar()));
    }

    @Test
    void voltarParaCorrigirIdaDevePermitirConcluirERecalcularNovaPreviaConjunta() throws Exception {
        prepararNavegacaoVoltar();
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(
                opcaoPesquisa("IDA-ORIGINAL", "CGB", "BSB", "1234"),
                opcaoPesquisa("IDA-ALTERNATIVA", "CGB", "BSB", "9876"))));
        service.simular(SIMULACAO_ID, simular(0, 0));
        service.voltar(SIMULACAO_ID, voltar());

        RemarcacaoSimulacaoResponse novaIda = service.simular(SIMULACAO_ID, simular(1, 0));
        assertEquals("AGUARDANDO_CRITERIOS", novaIda.getStatus());
        assertEquals(2, novaIda.getOrdemTrechoAtual());
        assertEquals("9876", novaIda.getTrechosSelecionados().get(0).getVoo().getNumerosVoos());
        simulacao.setCriteriosJson(mapper.writeValueAsString(pesquisaVoltar(33, "TARDE", true)));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        prepararTarifacaoPermitida();

        RemarcacaoSimulacaoResponse previa = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", previa.getStatus());
        assertEquals(2, previa.getPrevia().getTrechosSelecionados().size());
        assertEquals("9876", previa.getPrevia().getTrechosSelecionados().get(0).getVoo().getNumerosVoos());
        service.voltar(SIMULACAO_ID, voltar());
        RemarcacaoSimulacaoResponse recalculada = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", recalculada.getStatus());
        assertEquals(2, recalculada.getPrevia().getTrechosSelecionados().size());
        verify(aereoClient, org.mockito.Mockito.times(2)).tarifarEstrita(any());
    }

    @Test
    void voltarDaPreviaLegadaSemResultadosDeveReabrirCriterios() throws Exception {
        prepararNavegacaoVoltar();
        simulacao.setTrechosIndicesJson("[0]");
        prepararPrevia("80.00");
        simulacao.setResultadosJson(null);
        marcarCalculoEPagamentoObsoletos();

        RemarcacaoSimulacaoResponse response = service.voltar(SIMULACAO_ID, voltar());

        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertEquals(0, simulacao.getTrechoIndice());
        assertNotNull(response.getCriterios());
        assertCalculoEPagamentoLimpos(response);
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void voltarDeveRejeitarVersaoAusenteOuAntigaSemMutarEstado() {
        simulacao.setVersao(7);
        for (Integer versao : java.util.Arrays.asList(null, 6)) {
            RemarcacaoRequest.Voltar request = voltar();
            request.setVersaoEsperada(versao);
            RegraDeNegocioException erro = assertThrows(RegraDeNegocioException.class,
                    () -> service.voltar(SIMULACAO_ID, request));
            assertEquals(409, erro.getStatus());
            assertEquals("AGUARDANDO_PASSAGEIROS", simulacao.getStatus());
            assertEquals(7, simulacao.getVersao());
        }
        verify(manager, never()).post(anyString(), any(), any(Class.class));
        verify(aereoClient, never()).carregarReserva(any());
    }

    @Test
    void voltarDeveRejeitarSegundoCliqueDaMesmaVersao() throws Exception {
        prepararNavegacaoVoltar();
        simulacao.setStatus("AGUARDANDO_CRITERIOS");
        RemarcacaoRequest.Voltar request = voltar();
        RemarcacaoSimulacaoResponse primeiro = service.voltar(SIMULACAO_ID, request);
        assertEquals("AGUARDANDO_PASSAGEIROS", primeiro.getStatus());
        assertTrue(primeiro.getVersao() > request.getVersaoEsperada());
        Integer versaoDepois = simulacao.getVersao();

        RegraDeNegocioException erro = assertThrows(RegraDeNegocioException.class,
                () -> service.voltar(SIMULACAO_ID, request));

        assertEquals(409, erro.getStatus());
        assertEquals("AGUARDANDO_PASSAGEIROS", simulacao.getStatus());
        assertEquals(versaoDepois, simulacao.getVersao());
    }

    @Test
    void voltarDevePreservarCompatibilidadeComSimulacaoLegadaSemVersao() throws Exception {
        prepararNavegacaoVoltar();
        simulacao.setVersao(null);
        simulacao.setStatus("AGUARDANDO_CRITERIOS");
        when(manager.post(anyString(), any(SimulacaoRemarcacao.class), eq(SimulacaoRemarcacao.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));

        RemarcacaoSimulacaoResponse response = service.voltar(SIMULACAO_ID, voltar());

        assertEquals("AGUARDANDO_PASSAGEIROS", response.getStatus());
        assertNull(response.getVersao());
    }

    @Test
    void voltarDeveBloquearEtapasFinaisIniciaisEOcupadas() {
        simulacao.setVersao(5);
        for (String status : List.of("ENCAMINHADO", "NAO_ELEGIVEL", "ERRO", "EXPIRADO",
                "CANCELADO", "AGUARDANDO_TRECHO", "PESQUISANDO", "CALCULANDO")) {
            simulacao.setStatus(status);
            RegraDeNegocioException erro = assertThrows(RegraDeNegocioException.class,
                    () -> service.voltar(SIMULACAO_ID, voltar()));
            assertEquals(409, erro.getStatus());
            assertEquals(status, simulacao.getStatus());
        }
        verify(manager, never()).post(anyString(), any(), any(Class.class));
    }

    @Test
    void voltarDeveRespeitarExpiracaoUsuarioEConversaHumana() {
        RemarcacaoRequest.Voltar outroUsuario = voltar();
        outroUsuario.setCodgUsuario(999);
        assertEquals(403, assertThrows(RegraDeNegocioException.class,
                () -> service.voltar(SIMULACAO_ID, outroUsuario)).getStatus());
        simulacao.setExpiraEm(LocalDateTime.now().minusMinutes(1));
        assertEquals(409, assertThrows(RegraDeNegocioException.class,
                () -> service.voltar(SIMULACAO_ID, voltar())).getStatus());
        simulacao.setExpiraEm(LocalDateTime.now().plusMinutes(20));
        conversa.setStatus(StatusConversa.AGUARDANDO_ATENDENTE);
        conversa.setAtendenteResponsavelCodgUsuario(700);
        assertEquals(409, assertThrows(RegraDeNegocioException.class,
                () -> service.voltar(SIMULACAO_ID, voltar())).getStatus());
        verify(manager, never()).post(anyString(), any(), any(Class.class));
    }

    @Test
    void consultaDeveEsconderVoltarAposEncaminhamento() {
        simulacao.setStatus("ENCAMINHADO");
        conversa.setStatus(StatusConversa.AGUARDANDO_ATENDENTE);
        conversa.setAtendenteResponsavelCodgUsuario(700);
        assertFalse(service.consultar(SIMULACAO_ID, USUARIO_ID).isPermiteVoltar());
    }

    private void prepararNavegacaoVoltar() throws Exception {
        prepararSimulacaoConjunta();
        Reserva reserva = prepararReservaIdaVolta();
        simulacao.setTrechoOriginalJson(mapper.writeValueAsString(reserva.getViagens().get(0)));
        simulacao.setTrechosOriginaisJson(mapper.writeValueAsString(reserva.getViagens()));
        simulacao.setCriteriosJson(mapper.writeValueAsString(pesquisaVoltar(30, "MANHA", false)));
        simulacao.setVersao(5);
        when(manager.post(anyString(), any(SimulacaoRemarcacao.class), eq(SimulacaoRemarcacao.class)))
                .thenAnswer(invocation -> {
                    SimulacaoRemarcacao salva = invocation.getArgument(1);
                    salva.setVersao(salva.getVersao() + 1);
                    return salva;
                });
    }

    private RemarcacaoRequest.Pesquisar pesquisaVoltar(int dias, String periodo, boolean direto) {
        RemarcacaoRequest.Pesquisar request = pesquisaRemarcacao();
        request.setData(LocalDate.now().plusDays(dias));
        request.setPeriodo(periodo);
        request.setSomenteDireto(direto);
        return request;
    }

    private RemarcacaoRequest.Voltar voltar() {
        RemarcacaoRequest.Voltar request = new RemarcacaoRequest.Voltar();
        request.setCodgUsuario(USUARIO_ID);
        request.setVersaoEsperada(simulacao.getVersao());
        return request;
    }

    private void marcarCalculoEPagamentoObsoletos() {
        simulacao.setCalculoJson("{\"totalEstimado\":90.00}");
        simulacao.setFormaPagamentoCodigo(2);
        simulacao.setFormaPagamentoDescricao("Cartao");
        simulacao.setPagamentoStatus("PREFERENCIA_REGISTRADA");
        simulacao.setPagamentoSelecionadoEm(LocalDateTime.now());
    }

    private void assertCalculoEPagamentoLimpos(RemarcacaoSimulacaoResponse response) {
        assertNull(simulacao.getCalculoJson());
        assertNull(simulacao.getFormaPagamentoCodigo());
        assertNull(simulacao.getFormaPagamentoDescricao());
        assertNull(simulacao.getPagamentoSelecionadoEm());
        assertNull(response.getPrevia());
        assertNull(response.getFormaPagamentoSelecionada());
        assertFalse(response.isPermiteEncaminhar());
    }

    private RemarcacaoRequest.Iniciar iniciar(Integer reservaId, String localizador) {
        RemarcacaoRequest.Iniciar request = new RemarcacaoRequest.Iniciar();
        request.setConversaId(CONVERSA_ID);
        request.setCodgUsuario(USUARIO_ID);
        request.setReservaId(reservaId);
        request.setLocalizador(localizador);
        request.setCodgAgenciaSessao(999);
        return request;
    }

    private RemarcacaoRequest.Simular simular(int opcao, int familia) {
        RemarcacaoRequest.Simular request = new RemarcacaoRequest.Simular();
        request.setCodgUsuario(USUARIO_ID);
        request.setOpcaoIndice(opcao);
        request.setFamiliaIndice(familia);
        return request;
    }

    @Test
    void fornecedorVazioNaoAfirmaDescarteTarifarioEPreservaCriterios() throws Exception {
        prepararPesquisaLatamComTarifaMinima(opcaoPesquisa("ID", "CGB", "BSB", "3895"), "IGUAL_OU_MAIOR", 300);
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(List.of());
        RemarcacaoRequest.Pesquisar request = pesquisaRemarcacao();
        request.setData(LocalDate.now().plusDays(16));
        request.setPeriodo("TARDE");
        request.setSomenteDireto(true);
        String passageirosAntes = simulacao.getPassageirosJson();
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, request);
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertTrue(response.getMensagem().contains("companhia nao retornou opcoes"));
        assertFalse(response.getMensagem().contains("tarifa original"));
        assertEquals(request.getData(), response.getCriterios().getDataSugerida());
        assertEquals("TARDE", response.getCriterios().getPeriodo());
        assertTrue(response.getCriterios().isSomenteDireto());
        assertEquals(0, simulacao.getTrechoIndice());
        assertEquals(passageirosAntes, simulacao.getPassageirosJson());
        assertEquals("FORNECEDOR_SEM_OPCOES", diagnosticoEvento("REMARCACAO_PESQUISA_SEM_RESULTADO").path("codigo").asText());
    }

    @Test
    void timeoutPermiteRepetirSemConfundirComAusenciaDeVoos() throws Exception {
        prepararPesquisaLatamComTarifaMinima(opcaoPesquisa("ID", "CGB", "BSB", "3895"), "IGUAL_OU_MAIOR", 300);
        when(aereoClient.pesquisarDisponibilidadeEstrita(any()))
                .thenThrow(new AereoClient.ConsultaDisponibilidadeException("TIMEOUT"));
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertTrue(response.getMensagem().contains("demorou alem do limite"));
        assertTrue(response.getMensagem().contains("nao significa que nao existam voos"));
        assertNull(simulacao.getResultadosJson());
        assertEquals("TIMEOUT", diagnosticoEvento("REMARCACAO_PESQUISA_INDISPONIVEL").path("codigo").asText());
    }

    @Test
    void resposta200ComExceptionSemOpcoesEIndisponibilidadeSemExporPayload() throws Exception {
        prepararPesquisaLatamComTarifaMinima(opcaoPesquisa("ID", "CGB", "BSB", "3895"), "IGUAL_OU_MAIOR", 300);
        PesquisaResponse falha = new PesquisaResponse();
        falha.setException(java.util.Map.of("erro", "payload-privado"));
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(List.of(falha));
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertTrue(response.getMensagem().contains("Nao foi possivel consultar"));
        assertFalse(response.getMensagem().contains("payload-privado"));
        assertFalse(diagnosticoEvento("REMARCACAO_PESQUISA_INDISPONIVEL").toString().contains("payload-privado"));
    }

    @Test
    void respostaMistaMantemOpcoesValidasEContaFalha() throws Exception {
        Trecho opcao = opcaoPesquisa("ID", "CGB", "BSB", "3895");
        prepararPesquisaLatamComTarifaMinima(opcao, "PODE_SER_MENOR", 300);
        PesquisaResponse valida = new PesquisaResponse();
        valida.setTrechos1(List.of(opcao));
        PesquisaResponse falha = new PesquisaResponse();
        falha.setException("payload-privado");
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(java.util.Arrays.asList(null, falha, valida));
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals(1, response.getOpcoes().size());
        assertEquals(1, diagnosticoEvento("REMARCACAO_OPCOES_ENCONTRADAS").path("retornosComFalha").asInt());
    }

    @Test
    void descartarFamiliasAbaixoDoMinimoNaoExigeSelecionarAmbosOsTrechos() throws Exception {
        Trecho opcao = opcaoPesquisa("ID", "CGB", "BSB", "3895");
        opcao.setFamilias(List.of(familiaPesquisa("Menor", 250, 400)));
        prepararPesquisaLatamComTarifaMinima(opcao, "IGUAL_OU_MAIOR", 300);
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertTrue(response.getMensagem().contains("pesquisa do trecho selecionado"));
        assertTrue(response.getMensagem().contains("tarifa do bilhete original"));
        assertFalse(response.getMensagem().contains("dois trechos"));
        com.fasterxml.jackson.databind.JsonNode dados = diagnosticoEvento("REMARCACAO_PESQUISA_SEM_RESULTADO");
        assertEquals("REGRAS_TARIFARIAS", dados.path("codigo").asText());
        assertEquals(1, dados.path("familiasAbaixoTarifaMinima").asInt());
    }

    @Test
    void valoresIncompletosNaoSaoDescritosComoTarifaAbaixoDoMinimo() throws Exception {
        Trecho opcao = opcaoPesquisa("ID", "CGB", "BSB", "3895");
        FamiliaPreco familia = familiaPesquisa("Sem preco", 350, 410);
        familia.setPreco(null);
        opcao.setFamilias(List.of(familia));
        prepararPesquisaLatamComTarifaMinima(opcao, "IGUAL_OU_MAIOR", 300);
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertTrue(response.getMensagem().contains("Faltam valores tarifarios"));
        assertFalse(response.getMensagem().contains("abaixo da"));
        com.fasterxml.jackson.databind.JsonNode dados = diagnosticoEvento("REMARCACAO_PESQUISA_SEM_RESULTADO");
        assertEquals("DADOS_TARIFARIOS_INSUFICIENTES", dados.path("codigo").asText());
        assertEquals(0, dados.path("familiasAbaixoTarifaMinima").asInt());
    }

    @Test
    void companhiaForaDoCriterioNaoEConfundidaComTarifaMinima() throws Exception {
        Trecho opcao = opcaoPesquisa("ID", "CGB", "BSB", "3895");
        prepararPesquisaLatamComTarifaMinima(opcao, "IGUAL_OU_MAIOR", 300);
        opcao.setCompanhia(new com.confApi.hub.aereo.dto.Companhia(2, "G3", "GOL"));
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertTrue(response.getMensagem().contains("criterios da remarcacao"));
        assertFalse(response.getMensagem().contains("tarifa original"));
        assertEquals(0, diagnosticoEvento("REMARCACAO_PESQUISA_SEM_RESULTADO").path("familiasAbaixoTarifaMinima").asInt());
    }

    @Test
    void falhaNaVoltaPreservaVooDaIdaJaSelecionado() throws Exception {
        prepararSimulacaoConjunta();
        service.simular(SIMULACAO_ID, simular(0, 0));
        String selecaoAntes = simulacao.getOfertaSelecionadaJson();
        String indicesAntes = simulacao.getTrechosIndicesJson();
        when(aereoClient.pesquisarDisponibilidadeEstrita(any()))
                .thenThrow(new AereoClient.ConsultaDisponibilidadeException("ERRO_CONSULTA"));
        RemarcacaoRequest.Pesquisar pesquisaVolta = pesquisaRemarcacao();
        pesquisaVolta.setData(LocalDate.now().plusDays(33));
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaVolta);
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertEquals(selecaoAntes, simulacao.getOfertaSelecionadaJson());
        assertEquals(indicesAntes, simulacao.getTrechosIndicesJson());
        assertEquals(1, simulacao.getTrechoIndice());
    }

    @Test
    void periodoForaDoFiltroExplicaMotivoReal() throws Exception {
        Trecho opcao = opcaoPesquisa("ID", "CGB", "BSB", "3895");
        prepararPesquisaLatamComTarifaMinima(opcao, "IGUAL_OU_MAIOR", 300);
        opcao.getVoos().get(0).setHoraPartida("09:00");
        RemarcacaoRequest.Pesquisar request = pesquisaRemarcacao();
        request.setPeriodo("TARDE");
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, request);
        assertTrue(response.getMensagem().contains("horario fora do periodo solicitado"));
        assertFalse(response.getMensagem().contains("rota diferente"));
        com.fasterxml.jackson.databind.JsonNode dados = diagnosticoEvento("REMARCACAO_PESQUISA_SEM_RESULTADO");
        assertEquals(1, dados.path("descartesCriterios").path("PERIODO").asInt());
        assertEquals("TARDE", dados.path("periodo").asText());
        assertEquals(request.getData().toString(), dados.path("data").asText());
        assertEquals(0, dados.path("trechoIndice").asInt());
    }

    @Test
    void somenteDiretoExplicaDescartePorParadas() throws Exception {
        Trecho opcao = opcaoPesquisa("ID", "CGB", "BSB", "3895");
        prepararPesquisaLatamComTarifaMinima(opcao, "IGUAL_OU_MAIOR", 300);
        opcao.setNumeroParadas(1);
        RemarcacaoRequest.Pesquisar request = pesquisaRemarcacao();
        request.setSomenteDireto(true);
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, request);
        assertTrue(response.getMensagem().contains("voos com conexoes ou paradas"));
        assertFalse(response.getMensagem().contains("tarifa do bilhete"));
        assertEquals(1, diagnosticoEvento("REMARCACAO_PESQUISA_SEM_RESULTADO").path("descartesCriterios").path("DIRETO").asInt());
    }

    @Test
    void doisAdultosEmReservaIdaVoltaPodemPesquisarSomentePrimeiroTrecho() throws Exception {
        Trecho opcao = opcaoPesquisa("ID", "CGB", "BSB", "3895");
        FamiliaPreco familia = familiaPesquisa("Menor", 250, 400);
        familia.getPreco().setTotalTarifa(500.0);
        opcao.setFamilias(List.of(familia));
        prepararPesquisaLatamComTarifaMinima(opcao, "IGUAL_OU_MAIOR", 300);
        ConsultarLocalizadorResponse hub = reservaLatamElegivel("LA", "LA", "LA", false);
        Reserva reserva = hub.getReservas().get(0);
        reserva.setPassageiros(List.of(passageiro("Maria", "ADT", "001", "ATIVO"),
                passageiro("Joao", "ADT", "002", "ATIVO")));
        definirTarifaOriginal(reserva, 300);
        ValorPassageiro segundo = new ValorPassageiro();
        segundo.setNomePassageiro("Joao");
        segundo.setTarifa(300.0);
        segundo.setTotal(300.0);
        ValorBase base = reserva.getValorReserva().getValorBase();
        base.setTarifa(600.0);
        base.setValorPassageiroList(List.of(base.getValorPassageiroList().get(0), segundo));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);
        simulacao.setTrechosIndicesJson("[0]");
        simulacao.setPassageirosJson("{\"escopo\":\"TODOS\",\"indices\":[0,1],\"passageiros\":[]}");
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertFalse(response.isRemarcacaoConjunta());
        assertEquals(0, simulacao.getTrechoIndice());
        assertEquals("[0]", simulacao.getTrechosIndicesJson());
        assertTrue(response.getMensagem().contains("pesquisa do trecho selecionado"));
        ArgumentCaptor<PesquisaRequestDTO> consulta = ArgumentCaptor.forClass(PesquisaRequestDTO.class);
        verify(aereoClient).pesquisarDisponibilidadeEstrita(consulta.capture());
        assertEquals(2, consulta.getValue().getQtdADT());
        assertEquals("ONEWAY", consulta.getValue().getTipoPesquisa().name());
    }

    @Test
    void retornoNuloOuSomenteItensNulosNaoConfirmaAusenciaDeVoos() throws Exception {
        prepararPesquisaLatamComTarifaMinima(opcaoPesquisa("ID", "CGB", "BSB", "3895"), "IGUAL_OU_MAIOR", 300);
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(null);
        assertTrue(service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao()).getMensagem().contains("Nao foi possivel consultar"));
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(java.util.Arrays.asList((PesquisaResponse) null));
        assertTrue(service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao()).getMensagem().contains("Nao foi possivel consultar"));
    }

    private com.fasterxml.jackson.databind.JsonNode diagnosticoEvento(String tipo) throws Exception {
        ArgumentCaptor<ConversaEvento> eventos = ArgumentCaptor.forClass(ConversaEvento.class);
        verify(manager, atLeastOnce()).post(contains("eventos"), eventos.capture(), eq(ConversaEvento.class));
        ConversaEvento evento = eventos.getAllValues().stream().filter(item -> tipo.equals(item.getTipoEvento()))
                .reduce((primeiro, ultimo) -> ultimo).orElseThrow();
        return mapper.readTree(evento.getDadosJson());
    }

    @Test
    void tarifacaoTimeoutNaoConfirmaOfertaERegistraSomenteDiagnosticoSeguro() throws Exception {
        prepararTarifacaoIndividual(1, 600, 350, 350);
        when(aereoClient.tarifarEstrita(any())).thenThrow(new AereoClient.TarifacaoException("TIMEOUT"));
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertTrue(response.getMensagem().contains("demorou alem do limite"));
        assertFalse(response.getMensagem().contains("disponibilidade pode ter mudado"));
        var dados = diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL");
        assertEquals("TIMEOUT", dados.path("codigo").asText());
        assertEquals(1, dados.path("tentativasSemProgresso").asInt());
        assertTrue(dados.path("correlacao").asText().matches("[a-f0-9-]{36}"));
        assertFalse(dados.toString().contains("Maria"));
        assertFalse(dados.toString().contains("ABC123"));
        verifyNoInteractions(regraService);
    }

    @Test
    void tresFalhasSemProgressoExigemNovaPesquisaPreservandoSelecao() throws Exception {
        prepararTarifacaoIndividual(1, 600, 350, 350);
        String passageiros = simulacao.getPassageirosJson();
        when(aereoClient.tarifarEstrita(any())).thenReturn(null);
        service.simular(SIMULACAO_ID, simular(0, 0));
        service.simular(SIMULACAO_ID, simular(0, 0));
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertTrue(response.getMensagem().contains("atendente"));
        assertNull(simulacao.getResultadosJson());
        assertEquals(passageiros, simulacao.getPassageirosJson());
        assertEquals(LocalDate.now().plusDays(30), response.getCriterios().getDataSugerida());
        assertEquals(1, response.getTrechosSelecionados().size());
        assertThrows(RegraDeNegocioException.class, () -> service.simular(SIMULACAO_ID, simular(0, 0)));
        verify(aereoClient, org.mockito.Mockito.times(3)).tarifarEstrita(any());
        assertEquals(3, diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("tentativasSemProgresso").asInt());
    }

    @Test
    void sessaoExpiradaRequerPesquisaSemDizerErroTecnicoOuFaltaDeVoos() throws Exception {
        prepararTarifacaoIndividual(1, 600, 350, 350);
        TarifarResponse resposta = new TarifarResponse();
        resposta.setSessaoExpirada(true);
        when(aereoClient.tarifarEstrita(any())).thenReturn(resposta);
        assertEquals("AGUARDANDO_CRITERIOS", service.simular(SIMULACAO_ID, simular(0, 0)).getStatus());
        assertEquals("OFERTA_EXPIRADA", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
    }

    @Test
    void ofertaExpiradaNaVoltaRecomecaPesquisaPelaIdaComOsCriteriosOriginais() throws Exception {
        prepararSimulacaoConjunta();
        String passageiros = simulacao.getPassageirosJson();
        var ida = pesquisaRemarcacao();
        ida.setData(LocalDate.now().plusDays(30));
        ida.setPeriodo("MANHA");
        simulacao.setCriteriosJson(mapper.writeValueAsString(ida));
        service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals(1, simulacao.getTrechoIndice());

        var volta = pesquisaRemarcacao();
        volta.setData(LocalDate.now().plusDays(33));
        volta.setPeriodo("TARDE");
        simulacao.setCriteriosJson(mapper.writeValueAsString(volta));
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("VOLTA-ID", "BSB", "CGB", "5678"))));
        var expirada = new TarifarResponse();
        expirada.setSessaoExpirada(true);
        when(aereoClient.tarifarEstrita(any())).thenReturn(expirada);

        var recuperacao = service.simular(SIMULACAO_ID, simular(0, 0));

        assertEquals("AGUARDANDO_CRITERIOS", recuperacao.getStatus());
        assertEquals(1, recuperacao.getOrdemTrechoAtual());
        assertEquals(0, simulacao.getTrechoIndice());
        assertEquals("CGB", recuperacao.getCriterios().getOrigem());
        assertEquals("BSB", recuperacao.getCriterios().getDestino());
        assertEquals(ida.getData(), recuperacao.getCriterios().getDataSugerida());
        assertEquals("MANHA", recuperacao.getCriterios().getPeriodo());
        assertEquals(passageiros, simulacao.getPassageirosJson());
        assertNull(simulacao.getResultadosJson());
        assertEquals(1, service.consultar(SIMULACAO_ID, USUARIO_ID).getOrdemTrechoAtual());
        assertThrows(RegraDeNegocioException.class, () -> service.simular(SIMULACAO_ID, simular(0, 0)));
        verify(aereoClient).tarifarEstrita(any());
    }

    @Test
    void rateioUmDeDoisTrechosNaoDividePassageiroNovamenteNemBaseDeMulta() throws Exception {
        prepararTarifacaoIndividual(2, 600, 350, 700);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "ratearValoresOriginaisPorTrecho", true);
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertEquals(new BigDecimal("600.00"), response.getPrevia().getTarifaOriginal());
        assertEquals(new BigDecimal("700.00"), response.getPrevia().getNovaTarifa());
        assertEquals(new BigDecimal("180.00"), response.getPrevia().getTotalSelecionado());
        var requests = ArgumentCaptor.forClass(RegraAereaAlteracaoConsultaRequest.class);
        verify(regraService, org.mockito.Mockito.times(2)).simular(requests.capture());
        for (var request : requests.getAllValues()) {
            assertEquals(new BigDecimal("600.00"), request.getValorTarifa());
            assertEquals(new BigDecimal("650.00"), request.getValorNovaTarifa());
            assertEquals(1, request.getQuantidadePassageiros());
            assertEquals(1, request.getQuantidadeTrechos());
        }
    }

    @Test
    void precoAgrupadoConfirmadoETotalSelecionadoSomamUmaUnicaVez() throws Exception {
        prepararTarifacaoIndividual(2, 600, 700, 700);
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertEquals(new BigDecimal("700.00"), response.getPrevia().getNovaTarifa());
        assertEquals(new BigDecimal("350.00"), response.getPrevia().getPassageiros().get(0).getNovaTarifa());
        assertEquals(response.getPrevia().getTotalEstimado(), response.getPrevia().getTotalSelecionado());
    }

    @Test
    void precoParaDoisAdultosSemTotalNaoEAssumidoComoUnitarioNemAgrupado() throws Exception {
        prepararTarifacaoIndividual(2, 600, 350, null);
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertNull(response.getPrevia());
        assertEquals("PRECOS_INCONSISTENTES", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
        verifyNoInteractions(regraService);
    }

    @Test
    void totalDivergenteOuQuantidadeDeTipoDivergenteNaoProduzPrevia() throws Exception {
        prepararTarifacaoIndividual(2, 600, 350, 999);
        assertNull(service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia());
        assertEquals("PRECOS_INCONSISTENTES", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
        verifyNoInteractions(regraService);
    }

    @Test
    void quantidadeInformadaDivergenteNaoProduzPrevia() throws Exception {
        prepararTarifacaoIndividual(2, 600, 350, 700);
        TarifarResponse tarifa = new TarifarResponse();
        Preco preco = new Preco();
        PrecoTipo adulto = new PrecoTipo();
        adulto.setValorTarifa(350.0);
        adulto.setQuantidade(1);
        preco.setPrecoAdulto(adulto);
        preco.setTotalTarifa(700.0);
        tarifa.setPreco(preco);
        when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);

        assertNull(service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia());
        assertEquals("PRECOS_INCONSISTENTES", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
        verifyNoInteractions(regraService);
    }

    @Test
    void nomeIgualComDocumentoDivergenteNaoAssociaTarifaOriginal() throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(2, 600, 350, 700);
        reserva.getPassageiros().get(0).setCpf("11111111111");
        reserva.getValorReserva().getValorBase().getValorPassageiroList().get(0).setCpf("99999999999");

        assertNull(service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia());
        assertEquals("PRECOS_ORIGINAIS_INCOMPLETOS", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
        verifyNoInteractions(regraService);
    }

    @Test
    void taxasAmbiguasDePassageiroNaoSelecionadoNaoBloqueiamPrevia() throws Exception {
        prepararTarifacaoIndividual(2, 600, 350, 350);
        simulacao.setPassageirosJson("{\"escopo\":\"INDIVIDUAL\",\"indices\":[1],\"passageiros\":[]}");
        var db = new com.confApi.db.confManager.reservaAereo.ReservaAereo();
        db.setPassageiros(List.of(passageiroDbComTaxas("Maria", null), passageiroDbComTaxas("Maria", null),
                passageiroDbComTaxas("Passageiro1", null)));
        when(reservaAereoApi.reservaAereoConsultaLocalizadorDb(anyString())).thenReturn(db);

        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertEquals(1, response.getPrevia().getPassageiros().size());
        assertEquals(1, response.getPrevia().getPassageiros().get(0).getIndice());
    }

    @Test
    void faltaOriginalIndividualNaoUsaMediaEntreAdultosECriancas() throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(2, 600, 350, 700);
        reserva.getPassageiros().get(1).setFaixaEtaria("CHD");
        reserva.getValorReserva().getValorBase().setValorPassageiroList(List.of());
        TarifarResponse tarifa = new TarifarResponse();
        Preco preco = new Preco();
        PrecoTipo adulto = new PrecoTipo(); adulto.setValorTarifa(350.0);
        PrecoTipo crianca = new PrecoTipo(); crianca.setValorTarifa(175.0);
        preco.setPrecoAdulto(adulto); preco.setPrecoCrianca(crianca); preco.setTotalTarifa(525.0);
        tarifa.setPreco(preco);
        when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);
        RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertTrue(response.getMensagem().contains("sem estimar medias"));
        assertEquals("PRECOS_ORIGINAIS_INCOMPLETOS", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
        verifyNoInteractions(regraService);
    }

    @Test
    void tresFalhasDeValoresOriginaisIncompletosTambemExigemRecuperacao() throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(2, 600, 350, 700);
        reserva.getValorReserva().getValorBase().setValorPassageiroList(List.of());
        String passageiros = simulacao.getPassageirosJson();
        for (int tentativa = 1; tentativa <= 3; tentativa++) {
            RemarcacaoSimulacaoResponse response = service.simular(SIMULACAO_ID, simular(0, 0));
            assertNull(response.getPrevia());
            assertEquals(tentativa < 3 ? "AGUARDANDO_OPCAO" : "AGUARDANDO_CRITERIOS", response.getStatus());
            var dados = diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL");
            assertEquals("PRECOS_ORIGINAIS_INCOMPLETOS", dados.path("codigo").asText());
            assertEquals(tentativa, dados.path("tentativasSemProgresso").asInt());
            assertEquals(tentativa == 3, dados.path("recuperacaoNecessaria").asBoolean());
        }
        assertEquals(passageiros, simulacao.getPassageirosJson());
        assertNull(simulacao.getResultadosJson());
        assertThrows(RegraDeNegocioException.class, () -> service.simular(SIMULACAO_ID, simular(0, 0)));
        verify(aereoClient, org.mockito.Mockito.times(3)).tarifarEstrita(any());
        verifyNoInteractions(regraService);
    }

    @Test
    void zeroDefaultTotalGeralNaoEncobreTotalValidoNaOpcao() throws Exception {
        Trecho opcao = opcaoPesquisa("ID", "CGB", "BSB", "1234");
        opcao.getFamilias().get(0).getPreco().setTotalGeral(0.0);
        opcao.getFamilias().get(0).getPreco().setTotal(450.0);
        prepararPesquisaLatamComTarifaMinima(opcao, "PODE_SER_MENOR", 300);
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertEquals(new BigDecimal("450.00"), response.getOpcoes().get(0).getFamilias().get(0).getValor());
    }

    private Reserva prepararTarifacaoIndividual(int quantidade, double original, double novoPorTipo,
                                                Integer totalTarifa) throws Exception {
        prepararSimulacaoConjunta();
        Reserva reserva = prepararReservaIdaVolta();
        definirTarifaOriginal(reserva, original);
        if (quantidade > 1) {
            var passageiros = new java.util.ArrayList<>(reserva.getPassageiros());
            var valores = new java.util.ArrayList<>(reserva.getValorReserva().getValorBase().getValorPassageiroList());
            for (int i = 1; i < quantidade; i++) {
                String nome = "Passageiro" + i;
                passageiros.add(passageiro(nome, "ADT", "00" + (i + 1), "ATIVO"));
                ValorPassageiro valor = new ValorPassageiro();
                valor.setNomePassageiro(nome); valor.setTarifa(original); valor.setTotal(original);
                valores.add(valor);
            }
            reserva.setPassageiros(passageiros);
            var base = reserva.getValorReserva().getValorBase();
            base.setValorPassageiroList(valores);
            base.setTarifa(original * quantidade); base.setTotal(original * quantidade);
        }
        simulacao.setTrechosIndicesJson("[0]");
        simulacao.setCriteriosJson("{\"codgUsuario\":101,\"data\":\"" + LocalDate.now().plusDays(30) + "\"}");
        simulacao.setPassageirosJson("{\"escopo\":\"TODOS\",\"indices\":"
                + java.util.stream.IntStream.range(0, quantidade).boxed().toList() + ",\"passageiros\":[]}");
        TarifarResponse tarifa = new TarifarResponse();
        Preco preco = new Preco();
        PrecoTipo adulto = new PrecoTipo(); adulto.setValorTarifa(novoPorTipo);
        preco.setPrecoAdulto(adulto); preco.setTotalTarifa(totalTarifa == null ? null : totalTarifa.doubleValue());
        tarifa.setPreco(preco);
        when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);
        when(regraService.simular(any())).thenAnswer(invocation -> {
            RegraAereaAlteracaoConsultaRequest request = invocation.getArgument(0);
            var regra = regraPermitida(false);
            var calculo = regra.getCalculo();
            calculo.setValorTarifaBase(request.getValorTarifa());
            calculo.setValorNovaTarifa(request.getValorNovaTarifa());
            calculo.setValorTaxasBase(request.getValorTaxas());
            calculo.setValorNovasTaxas(request.getValorNovasTaxas());
            BigDecimal diferenca = request.getValorNovaTarifa().subtract(request.getValorTarifa()).max(BigDecimal.ZERO);
            calculo.setDiferencaTarifaria(diferenca);
            calculo.setTaxaServico(request.getTaxaServico());
            calculo.setTotalPrevisto(diferenca.add(request.getTaxaServico()));
            return regra;
        });
        org.mockito.Mockito.clearInvocations(regraService);
        return reserva;
    }

    @Test
    void tresAdultosAgrupadosDistribuemResiduoDeCentavosSemAlterarTotal() throws Exception {
        prepararTarifacaoIndividual(3, 300, 1000, 1000);
        var previa = service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia();
        assertNotNull(previa);
        assertEquals(new BigDecimal("1000.00"), previa.getNovaTarifa());
        assertEquals(List.of(new BigDecimal("333.33"), new BigDecimal("333.33"), new BigDecimal("333.34")),
                previa.getPassageiros().stream().map(RemarcacaoSimulacaoResponse.PreviaPassageiro::getNovaTarifa).toList());
        assertEquals(new BigDecimal("220.00"), previa.getTotalSelecionado());
    }

    @Test
    void rateioDeDoisTrechosSelecionadosMantemTarifaIntegral() throws Exception {
        prepararTarifacaoIndividual(1, 600, 700, 700);
        simulacao.setTrechosIndicesJson("[0,1]");
        org.springframework.test.util.ReflectionTestUtils.setField(service, "ratearValoresOriginaisPorTrecho", true);
        assertEquals("AGUARDANDO_CRITERIOS", service.simular(SIMULACAO_ID, simular(0, 0)).getStatus());
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(opcaoPesquisa("VOLTA", "BSB", "CGB", "9999"))));
        var previa = service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia();
        assertNotNull(previa);
        assertEquals(new BigDecimal("600.00"), previa.getTarifaOriginal());
        assertEquals(new BigDecimal("700.00"), previa.getNovaTarifa());
        var request = ArgumentCaptor.forClass(RegraAereaAlteracaoConsultaRequest.class);
        verify(regraService).simular(request.capture());
        assertEquals(new BigDecimal("600.00"), request.getValue().getValorTarifa());
        assertEquals(new BigDecimal("700.00"), request.getValue().getValorNovaTarifa());
    }

    @Test
    void selecionarUmDeDoisPassageirosNaoRateiaPeloTotalDaReserva() throws Exception {
        prepararTarifacaoIndividual(2, 600, 350, 350);
        simulacao.setPassageirosJson("{\"escopo\":\"INDIVIDUAL\",\"indices\":[1],\"passageiros\":[]}");
        org.springframework.test.util.ReflectionTestUtils.setField(service, "ratearValoresOriginaisPorTrecho", true);
        var previa = service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia();
        assertNotNull(previa);
        assertEquals(1, previa.getPassageiros().size());
        assertEquals(1, previa.getPassageiros().get(0).getIndice());
        assertEquals(new BigDecimal("300.00"), previa.getTarifaOriginal());
        assertEquals(new BigDecimal("350.00"), previa.getNovaTarifa());
    }

    @Test
    void tarifaZeroLegitimaDeBebeNaoETratadaComoAusencia() throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(2, 300, 350, 350);
        reserva.getPassageiros().get(1).setFaixaEtaria("INF");
        var original = reserva.getValorReserva().getValorBase().getValorPassageiroList().get(1);
        original.setTarifa(0.0); original.setTotal(0.0);
        TarifarResponse tarifa = new TarifarResponse(); Preco preco = new Preco();
        PrecoTipo adulto = new PrecoTipo(); adulto.setValorTarifa(350.0);
        PrecoTipo bebe = new PrecoTipo(); bebe.setValorTarifa(0.0);
        preco.setPrecoAdulto(adulto); preco.setPrecoBebe(bebe); preco.setTotalTarifa(350.0);
        tarifa.setPreco(preco); when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);
        var previa = service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia();
        assertNotNull(previa);
        assertEquals(new BigDecimal("0.00"), previa.getPassageiros().get(1).getNovaTarifa());
        assertEquals("INF", previa.getPassageiros().get(1).getTipo());
        assertEquals(new BigDecimal("350.00"), previa.getNovaTarifa());
    }

    @Test
    void tarifaOmitidaNaoSePassaPorZeroEIndicadorInternoNaoAlteraJsonPublico() throws Exception {
        PrecoTipo omitido = mapper.readValue("{\"valorTarifaInformado\":true}", PrecoTipo.class);
        assertFalse(omitido.isValorTarifaInformado());
        assertEquals(0.0, omitido.getValorTarifa());
        PrecoTipo zero = mapper.readValue("{\"valorTarifa\":0}", PrecoTipo.class);
        assertTrue(zero.isValorTarifaInformado());
        assertEquals(omitido, zero);
        assertFalse(mapper.writeValueAsString(zero).contains("valorTarifaInformado"));
        prepararTarifacaoIndividual(1, 300, 350, 350);
        TarifarResponse tarifa = new TarifarResponse(); Preco preco = new Preco();
        preco.setPrecoAdulto(omitido); tarifa.setPreco(preco);
        when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);
        assertNull(service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia());
        assertEquals("PRECOS_INCOMPLETOS", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
    }

    @Test
    void opcaoSemTotaisNaoEApresentadaComoGratuitaOuValorSentinela() throws Exception {
        Trecho opcao = opcaoPesquisa("ID", "CGB", "BSB", "1234");
        opcao.getFamilias().get(0).setPreco(new Preco());
        prepararPesquisaLatamComTarifaMinima(opcao, "PODE_SER_MENOR", 300);
        RemarcacaoSimulacaoResponse response = service.pesquisar(SIMULACAO_ID, pesquisaRemarcacao());
        assertNull(response.getOpcoes().get(0).getFamilias().get(0).getValor());
        assertNull(response.getOpcoes().get(0).getMenorValor());
    }

    @Test
    void documentoDuplicadoExigeNomeUnicoENaoUsaTarifaDoPrimeiroPassageiro() throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(2, 600, 350, 350);
        for (var passageiro : reserva.getPassageiros()) passageiro.setCpf("00000000000");
        var valores = reserva.getValorReserva().getValorBase().getValorPassageiroList();
        for (var valor : valores) valor.setCpf("00000000000");
        valores.get(1).setTarifa(300.0); valores.get(1).setTotal(300.0);
        simulacao.setPassageirosJson("{\"escopo\":\"INDIVIDUAL\",\"indices\":[1],\"passageiros\":[]}");
        var previa = service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia();
        assertNotNull(previa);
        assertEquals(new BigDecimal("300.00"), previa.getTarifaOriginal());
        assertEquals(new BigDecimal("350.00"), previa.getNovaTarifa());
        assertEquals(1, previa.getPassageiros().get(0).getIndice());
    }

    @Test
    void doisHomonimosSemCpfNaoCompartilhamUmaUnicaTarifaOriginal() throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(2, 600, 350, 700);
        reserva.getPassageiros().get(1).setNome("Maria");
        var base = reserva.getValorReserva().getValorBase();
        base.setValorPassageiroList(List.of(base.getValorPassageiroList().get(0)));
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertNull(response.getPrevia());
        assertEquals("PRECOS_ORIGINAIS_INCOMPLETOS", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
        verifyNoInteractions(regraService);
    }

    @Test
    void taxaDoBancoComCpfDuplicadoNaoUsaPrimeiraCorrespondencia() throws Exception {
        assertTaxasDoBancoAmbiguas("00000000000");
    }

    @Test
    void taxaDoBancoComHomonimosNaoUsaPrimeiraCorrespondencia() throws Exception {
        assertTaxasDoBancoAmbiguas(null);
    }

    private void assertTaxasDoBancoAmbiguas(String cpf) throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(2, 600, 350, 700);
        reserva.getPassageiros().get(0).setCpf(cpf);
        var db = new com.confApi.db.confManager.reservaAereo.ReservaAereo();
        db.setPassageiros(List.of(passageiroDbComTaxas("Maria", cpf), passageiroDbComTaxas("Maria", cpf)));
        when(reservaAereoApi.reservaAereoConsultaLocalizadorDb(anyString())).thenReturn(db);
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertNull(response.getPrevia());
        assertEquals("TAXAS_ORIGINAIS_AMBIGUAS", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
        verifyNoInteractions(regraService);
    }

    @Test
    void taxaDoBancoComCpfDuplicadoPodeSerAssociadaPorNomesUnicos() throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(2, 600, 350, 700);
        for (var passageiro : reserva.getPassageiros()) passageiro.setCpf("00000000000");
        var db = new com.confApi.db.confManager.reservaAereo.ReservaAereo();
        db.setPassageiros(List.of(passageiroDbComTaxas("Maria", "00000000000"),
                passageiroDbComTaxas("Passageiro1", "00000000000")));
        when(reservaAereoApi.reservaAereoConsultaLocalizadorDb(anyString())).thenReturn(db);
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertEquals(2, response.getPrevia().getPassageiros().size());
    }

    private com.confApi.db.confManager.passageiro.Passageiro passageiroDbComTaxas(String nome, String cpf) {
        var passageiro = new com.confApi.db.confManager.passageiro.Passageiro();
        passageiro.setNomePassageiro(nome); passageiro.setCpf(cpf);
        var ida = new com.confApi.db.confManager.reservaValor.ReservaValor();
        ida.setValorTaxaEmbarque(0.0);
        var volta = new com.confApi.db.confManager.reservaValor.ReservaValor();
        volta.setValorTaxaEmbarque(0.0);
        passageiro.setReservaValores(List.of(ida, volta));
        return passageiro;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void retomarAposTresFalhasConjuntasNaoReidrataOfertasNemPermiteQuartaTarifacao(boolean estadoLegado)
            throws Exception {
        prepararSimulacaoConjunta();
        var criteriosIda = pesquisaRemarcacao(); criteriosIda.setData(LocalDate.now().plusDays(30));
        simulacao.setCriteriosJson(mapper.writeValueAsString(criteriosIda));
        service.simular(SIMULACAO_ID, simular(0, 0));
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(opcaoPesquisa("VOLTA", "BSB", "CGB", "5678"))));
        var criteriosVolta = pesquisaRemarcacao(); criteriosVolta.setData(LocalDate.now().plusDays(33));
        simulacao.setCriteriosJson(mapper.writeValueAsString(criteriosVolta));
        when(aereoClient.tarifarEstrita(any())).thenReturn(null);
        service.simular(SIMULACAO_ID, simular(0, 0));
        service.simular(SIMULACAO_ID, simular(0, 0));
        String passageiros = simulacao.getPassageirosJson();
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        if (estadoLegado) {
            // Simulações anteriores podiam ter a volta ativa mesmo com ambas as ofertas descartadas.
            simulacao.setTrechoIndice(1);
            simulacao.setOrigem("BSB");
            simulacao.setDestino("CGB");
            simulacao.setCriteriosJson(mapper.writeValueAsString(criteriosVolta));
            var voltar = new RemarcacaoRequest.Voltar();
            voltar.setCodgUsuario(USUARIO_ID);
            voltar.setVersaoEsperada(simulacao.getVersao());
            response = service.voltar(SIMULACAO_ID, voltar);
        }
        assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
        assertEquals(1, response.getOrdemTrechoAtual());
        assertTrue(response.getOpcoes().isEmpty());
        assertEquals(criteriosIda.getData(), response.getCriterios().getDataSugerida());
        assertEquals(passageiros, simulacao.getPassageirosJson());
        assertNull(simulacao.getResultadosJson());
        assertEquals(3, mapper.readTree(simulacao.getOfertaSelecionadaJson()).path("falhasTarifacao").asInt());
        var erro = assertThrows(RegraDeNegocioException.class, () -> service.simular(SIMULACAO_ID, simular(0, 0)));
        assertEquals(409, erro.getStatus());
        verify(aereoClient, org.mockito.Mockito.times(3)).tarifarEstrita(any());
        var pesquisa = new PesquisaResponse(); pesquisa.setTrechos1(List.of(opcaoPesquisa("NOVA-IDA", "CGB", "BSB", "1234")));
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(List.of(pesquisa));
        assertEquals("AGUARDANDO_OPCAO", service.pesquisar(SIMULACAO_ID, criteriosIda).getStatus());
        assertEquals(0, mapper.readTree(simulacao.getOfertaSelecionadaJson()).path("falhasTarifacao").asInt());
        assertEquals("AGUARDANDO_CRITERIOS", service.simular(SIMULACAO_ID, simular(0, 0)).getStatus());
        verify(aereoClient, org.mockito.Mockito.times(3)).tarifarEstrita(any());
    }

    @Test
    void bebeComTarifaZeroNaoGeraPreviaSeCalculoDoManagerForIncompleto() throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(2, 300, 350, 350);
        reserva.getPassageiros().get(1).setFaixaEtaria("INF");
        var original = reserva.getValorReserva().getValorBase().getValorPassageiroList().get(1);
        original.setTarifa(0.0); original.setTotal(0.0);
        TarifarResponse tarifa = new TarifarResponse(); Preco preco = new Preco();
        PrecoTipo adulto = new PrecoTipo(); adulto.setValorTarifa(350.0);
        PrecoTipo bebe = new PrecoTipo(); bebe.setValorTarifa(0.0);
        preco.setPrecoAdulto(adulto); preco.setPrecoBebe(bebe); preco.setTotalTarifa(350.0);
        tarifa.setPreco(preco); when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);
        org.mockito.Mockito.doAnswer(invocation -> {
            RegraAereaAlteracaoConsultaRequest request = invocation.getArgument(0);
            var regra = regraPermitida(false);
            regra.getCalculo().setCalculoCompleto(request.getValorNovaTarifa().signum() > 0);
            return regra;
        }).when(regraService).simular(any());
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertNull(response.getPrevia());
        assertNull(simulacao.getCalculoJson());
        assertTrue(response.isPermiteEncaminhar()); // Somente analise humana, sem valores confirmados.
        assertFalse(response.isExigeFormaPagamento());
        assertEquals(409, assertThrows(RegraDeNegocioException.class,
                () -> service.selecionarFormaPagamento(SIMULACAO_ID, formaPagamento(1))).getStatus());
        verify(regraService, org.mockito.Mockito.times(2)).simular(any());
    }

    @Test
    void precosAgrupadosMisturadosComUnitariosOuValoresNaoFinitosNaoSaoAdvinhados() throws Exception {
        Reserva reserva = prepararTarifacaoIndividual(4, 300, 400, 700);
        reserva.getPassageiros().get(2).setFaixaEtaria("CHD");
        reserva.getPassageiros().get(3).setFaixaEtaria("CHD");
        TarifarResponse tarifa = new TarifarResponse(); Preco preco = new Preco();
        PrecoTipo adulto = new PrecoTipo(); adulto.setValorTarifa(400.0);
        PrecoTipo crianca = new PrecoTipo(); crianca.setValorTarifa(150.0);
        preco.setPrecoAdulto(adulto); preco.setPrecoCrianca(crianca); preco.setTotalTarifa(700.0);
        tarifa.setPreco(preco); when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);
        assertNull(service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia());
        assertEquals("PRECOS_INCONSISTENTES", diagnosticoEvento("REMARCACAO_TARIFACAO_INDISPONIVEL")
                .path("codigo").asText());
        adulto.setValorTarifa(Double.NaN);
        assertNull(service.simular(SIMULACAO_ID, simular(0, 0)).getPrevia());
        verifyNoInteractions(regraService);
    }

    private RemarcacaoRequest.Pesquisar pesquisaRemarcacao() {
        RemarcacaoRequest.Pesquisar request = new RemarcacaoRequest.Pesquisar();
        request.setCodgUsuario(USUARIO_ID);
        request.setData(LocalDate.now().plusDays(10));
        request.setPeriodo("QUALQUER");
        request.setSomenteDireto(false);
        return request;
    }

    private void prepararPesquisaLatamComTarifaMinima(
            Trecho opcao,
            String novoValorMinimo,
            double tarifaOriginal) throws Exception {
        simulacao.setStatus("AGUARDANDO_CRITERIOS");
        simulacao.setOrigem("CGB");
        simulacao.setDestino("BSB");
        simulacao.setCompanhiaIata("LA");
        simulacao.setPassageirosJson(
                "{\"escopo\":\"INDIVIDUAL\",\"indices\":[0],\"passageiros\":[]}");
        simulacao.setRegraSnapshotJson(mapper.writeValueAsString(
                regraPermitida(false, novoValorMinimo)));

        ConsultarLocalizadorResponse reserva = reservaLatamElegivel(
                "LA", "LA", "LA", false);
        definirTarifaOriginal(reserva.getReservas().get(0), tarifaOriginal);
        when(aereoClient.carregarReserva(any())).thenReturn(reserva);

        opcao.setCompanhia(new com.confApi.hub.aereo.dto.Companhia(1, "LA", "LATAM"));
        opcao.getVoos().get(0).setCiaMandatoria(
                new com.confApi.hub.aereo.dto.Companhia(1, "LA", "LATAM"));
        PesquisaResponse disponibilidade = new PesquisaResponse();
        disponibilidade.setTrechos1(List.of(opcao));
        when(aereoClient.pesquisarDisponibilidadeEstrita(any())).thenReturn(List.of(disponibilidade));
    }

    private void definirTarifaOriginal(Reserva reserva, double tarifa) {
        ValorPassageiro passageiro = new ValorPassageiro();
        passageiro.setNomePassageiro("Maria");
        passageiro.setTarifa(tarifa);
        passageiro.setTotal(tarifa);

        ValorBase base = new ValorBase();
        base.setTarifa(tarifa);
        base.setTotal(tarifa);
        base.setValorPassageiroList(List.of(passageiro));

        ValorReserva valorReserva = new ValorReserva();
        valorReserva.setValor(tarifa);
        valorReserva.setValorBase(base);
        reserva.setValorReserva(valorReserva);
    }

    private void prepararSimulacaoConjunta() throws Exception {
        simulacao.setStatus("AGUARDANDO_OPCAO");
        simulacao.setTrechoIndice(0);
        simulacao.setOrigem("CGB");
        simulacao.setDestino("BSB");
        simulacao.setCompanhiaIata("G3");
        simulacao.setTrechosIndicesJson("[0,1]");
        simulacao.setPassageirosJson(
                "{\"escopo\":\"INDIVIDUAL\",\"indices\":[0],\"passageiros\":[]}");
        simulacao.setResultadosJson(mapper.writeValueAsString(
                List.of(opcaoPesquisa("IDA-ID", "CGB", "BSB", "1234"))));

        Passageiro passageiro = passageiro("Maria", "ADT", "001", "ATIVO");
        Reserva reserva = new Reserva();
        reserva.setLocalizador("ABC123");
        reserva.setPassageiros(List.of(passageiro));
        reserva.setViagens(List.of(
                trechoReserva("CGB", "BSB", "1234"),
                trechoReserva("BSB", "CGB", "5678")));
        definirTarifaOriginal(reserva, 0);
        ConsultarLocalizadorResponse hub = new ConsultarLocalizadorResponse();
        hub.setReservas(List.of(reserva));
        when(aereoClient.carregarReserva(any())).thenReturn(hub);
    }

    @Test
    void deveAvancarTrechoIndividualAposRenovarTokenDaConsultaDeRegras() throws Exception {
        validarSelecaoComRenovacaoDeToken(false);
    }

    @Test
    void deveAvancarIdaVoltaAposRenovarTokenDaConsultaDeRegras() throws Exception {
        validarSelecaoComRenovacaoDeToken(true);
    }

    private void validarSelecaoComRenovacaoDeToken(boolean conjunta) throws Exception {
        prepararReservaIdaVolta();
        simulacao.setStatus("AGUARDANDO_TRECHO");
        String previousUrl = UrlConfig.URL_CONFIANCA_MANAGER;
        var metrics = new SimpleMeterRegistry();
        try {
            UrlConfig.URL_CONFIANCA_MANAGER = "http://manager.test/";
            var rest = new RestTemplate();
            var server = MockRestServiceServer.bindTo(rest).build();
            var tokens = mock(ChatConfiancaTokenProvider.class);
            when(tokens.bearerToken()).thenReturn("antigo", "renovado");
            var httpClient = new ChatConfiancaManagerClient(rest, tokens, metrics);
            var regras = new RegraAereaAlteracaoManagerService(httpClient);
            service = new ChatConfiancaRemarcacaoService(manager, chatService, aereoClient,
                    aeroportoService, regras, limitesService, mapper, reservaAereoApi);
            String endpoint = "http://manager.test/regrasAereas/alteracao/simular";
            server.expect(requestTo(endpoint))
                    .andExpect(header("Authorization", "Bearer antigo"))
                    .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
            for (int i = 0; i < (conjunta ? 2 : 1); i++) {
                server.expect(requestTo(endpoint))
                        .andExpect(header("Authorization", "Bearer renovado"))
                        .andExpect(jsonPath("$.exigirRegraAprovada").value(true))
                        .andRespond(withSuccess(
                                mapper.writeValueAsString(regraPermitida(false)), MediaType.APPLICATION_JSON));
            }
            var request = new RemarcacaoRequest.SelecionarTrecho();
            request.setCodgUsuario(USUARIO_ID);
            if (conjunta) request.setTrechosIndices(List.of(0, 1));
            else request.setTrechoIndice(0);
            var response = service.selecionarTrecho(SIMULACAO_ID, request);
            assertEquals("AGUARDANDO_CRITERIOS", response.getStatus());
            assertEquals(conjunta, response.isRemarcacaoConjunta());
            assertEquals(conjunta ? 2 : 1, response.getQuantidadeTrechos());
            assertNull(response.getMotivoBloqueio());
            verify(tokens).invalidateIfCurrent("antigo");
            server.verify();
            verify(aereoClient, never()).tarifarEstrita(any());
        } finally {
            UrlConfig.URL_CONFIANCA_MANAGER = previousUrl;
            metrics.close();
        }
    }

    private Reserva prepararReservaIdaVolta() {
        Reserva reserva = new Reserva();
        reserva.setLocalizador("ABC123");
        reserva.setPassageiros(List.of(passageiro("Maria", "ADT", "001", "ATIVO")));
        reserva.setViagens(List.of(trechoReserva("CGB", "BSB", "1234"),
                trechoReserva("BSB", "CGB", "5678")));
        definirTarifaOriginal(reserva, 0);
        ConsultarLocalizadorResponse response = new ConsultarLocalizadorResponse();
        response.setReservas(List.of(reserva));
        when(aereoClient.carregarReserva(any())).thenReturn(response);
        when(aeroportoService.findIatasAeroportosNacionais()).thenReturn(java.util.Set.of("CGB", "BSB", "GRU"));
        return reserva;
    }

    private RemarcacaoRequest.SelecionarTrecho selecionarIdaVolta(List<Integer> indices) {
        RemarcacaoRequest.SelecionarTrecho request = new RemarcacaoRequest.SelecionarTrecho();
        request.setCodgUsuario(USUARIO_ID);
        request.setTrechosIndices(indices);
        return request;
    }

    private void definirHorario(Voo voo, LocalDate data, String partida, String chegada) {
        java.util.Date dia = java.util.Date.from(data.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant());
        voo.setDataPartida(dia);
        voo.setDataChegada(dia);
        voo.setHoraPartida(partida);
        voo.setHoraChegada(chegada);
    }

    private Trecho opcaoPesquisa(String identificacao, String origem, String destino, String numero) {
        return opcaoPesquisa(identificacao, origem, destino, numero, "LIGHT", "Light");
    }

    private Trecho opcaoPesquisa(
            String identificacao,
            String origem,
            String destino,
            String numero,
            String familiaCodigo,
            String familiaNome) {
        Trecho trecho = new Trecho();
        trecho.setSistema("Wooba");
        trecho.setIdentificacaoDaViagem(identificacao);
        trecho.setCompanhia(new com.confApi.hub.aereo.dto.Companhia(1, "G3", "GOL"));
        trecho.setOrigem(new com.confApi.hub.aereo.dto.Aeroporto(origem, origem));
        trecho.setDestino(new com.confApi.hub.aereo.dto.Aeroporto(destino, destino));
        Voo voo = voo(origem, destino, numero);
        voo.setIdentificacaoDoVoo("VOO-" + numero);
        trecho.setVoos(List.of(voo));
        FamiliaPreco familia = new FamiliaPreco();
        familia.setClasse("Y");
        familia.setBaseTarifaria("YBR");
        familia.setTipo(familiaNome);
        familia.setFamilia(new com.confApi.aereo.dto.Familia(
                familiaNome, familiaCodigo));
        Preco preco = new Preco();
        preco.setTotalGeral(360.0);
        familia.setPreco(preco);
        trecho.setFamilias(List.of(familia));
        return trecho;
    }

    private FamiliaPreco familiaPesquisa(
            String nome,
            double tarifa,
            double totalGeral) {
        FamiliaPreco familia = new FamiliaPreco();
        familia.setClasse("Y");
        familia.setBaseTarifaria("YBR");
        familia.setTipo(nome);
        familia.setFamilia(new com.confApi.aereo.dto.Familia(
                nome, nome.toUpperCase()));
        Preco preco = new Preco();
        preco.setTotalTarifa(tarifa);
        preco.setTotalGeral(totalGeral);
        PrecoTipo adulto = new PrecoTipo();
        adulto.setValorTarifa(tarifa);
        preco.setPrecoAdulto(adulto);
        familia.setPreco(preco);
        return familia;
    }

    private TrechoReserva trechoReserva(String origem, String destino, String numero) {
        TrechoReserva trecho = new TrechoReserva();
        trecho.setCompanhia(new com.confApi.hub.aereo.dto.Companhia(1, "G3", "GOL"));
        trecho.setOrigem(new com.confApi.hub.aereo.dto.Aeroporto(origem, origem));
        trecho.setDestino(new com.confApi.hub.aereo.dto.Aeroporto(destino, destino));
        trecho.setVoos(List.of(voo(origem, destino, numero)));
        return trecho;
    }

    private Voo voo(String origem, String destino, String numero) {
        Voo voo = new Voo();
        voo.setCiaMandatoria(new com.confApi.hub.aereo.dto.Companhia(1, "G3", "GOL"));
        voo.setNumeroVoo(numero);
        voo.setFamilia("Light");
        voo.setFamiliaCodigo("LIGHT");
        voo.setOrigem(new com.confApi.hub.aereo.dto.Aeroporto(origem, origem));
        voo.setDestino(new com.confApi.hub.aereo.dto.Aeroporto(destino, destino));
        int dias = "BSB".equals(origem) && "CGB".equals(destino) ? 33 : 30;
        definirHorario(voo, LocalDate.now().plusDays(dias), "10:30", "12:30");
        return voo;
    }

    private void prepararTarifacaoPermitida() {
        TarifarResponse tarifa = new TarifarResponse();
        Preco preco = new Preco();
        preco.setMoeda("BRL");
        PrecoTipo adulto = new PrecoTipo();
        adulto.setValorTarifa(300.0);
        adulto.setValorTaxaEmbarque(60.0);
        preco.setPrecoAdulto(adulto);
        tarifa.setPreco(preco);
        when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);
        when(regraService.simular(any())).thenReturn(regraPermitida(false));
    }

    private RegraAereaAlteracaoConsultaResponse regraPermitida(boolean remarcacaoConjunta) {
        return regraPermitida(remarcacaoConjunta, null);
    }

    private RegraAereaAlteracaoConsultaResponse regraPermitida(
            boolean remarcacaoConjunta,
            String novoValorMinimo) {
        RegraAereaAlteracaoRegraResponse regra = new RegraAereaAlteracaoRegraResponse();
        regra.setId(10L);
        regra.setPermiteAlteracao(true);
        regra.setExigeRemarcacaoConjunta(remarcacaoConjunta);
        regra.setNovoValorMinimo(novoValorMinimo);
        RegraAereaAlteracaoCalculoResponse calculo = new RegraAereaAlteracaoCalculoResponse();
        calculo.setCalculoCompleto(true);
        calculo.setValorTarifaBase(BigDecimal.ZERO);
        calculo.setValorNovaTarifa(new BigDecimal("300.00"));
        calculo.setValorTaxasBase(BigDecimal.ZERO);
        calculo.setValorNovasTaxas(new BigDecimal("60.00"));
        calculo.setValorMulta(BigDecimal.ZERO);
        calculo.setDiferencaTarifaria(BigDecimal.ZERO);
        calculo.setTaxaServico(BigDecimal.ZERO);
        calculo.setTotalPrevisto(BigDecimal.ZERO);
        RegraAereaAlteracaoConsultaResponse response = new RegraAereaAlteracaoConsultaResponse();
        response.setStatus("PERMITIDA");
        response.setRegra(regra);
        response.setCalculo(calculo);
        return response;
    }

    private ReservasEmitidasRemarcacaoResponse respostaSelecao(
            ReservasEmitidasRemarcacaoResponse.Item... items) {
        ReservasEmitidasRemarcacaoResponse response = new ReservasEmitidasRemarcacaoResponse();
        response.setItems(List.of(items));
        response.setPage(0);
        response.setSize(50);
        response.setTotalElements((long) items.length);
        response.setTotalPages(items.length == 0 ? 0 : 1);
        response.setHasNext(false);
        return response;
    }

    private ReservasEmitidasRemarcacaoResponse.Item reservaEmitida(
            int reservaId,
            String localizador,
            String companhia,
            String sistema) {
        ReservasEmitidasRemarcacaoResponse.Item item = new ReservasEmitidasRemarcacaoResponse.Item();
        item.setReservaId(reservaId);
        item.setLocalizador(localizador);
        item.setStatus(3);
        item.setDataEmissao(LocalDateTime.now().minusDays(1));
        item.setCompanhiaIata(companhia);
        item.setSistema(sistema);
        item.setQuantidadeBilhetesAtivos(1);
        item.setDisponivelSimulacao(true);
        return item;
    }

    private Reserva reservaHub(String localizador, String sistema, String companhia) {
        Reserva reserva = new Reserva();
        reserva.setLocalizador(localizador);
        reserva.setSistema(sistema);
        TrechoReserva trecho = new TrechoReserva();
        trecho.setCompanhia(new com.confApi.hub.aereo.dto.Companhia(1, companhia, companhia));
        trecho.setVoos(List.of());
        reserva.setViagens(List.of(trecho));
        return reserva;
    }

    private void prepararInicioLatam(
            String companhiaTrecho,
            String companhiaMandatoria,
            String companhiaOperadora,
            boolean codeshare) {
        when(manager.get(
                contains("chat-confianca/consultas/remarcacoes/reservas-emitidas"),
                eq(ReservasEmitidasRemarcacaoResponse.class)))
                .thenReturn(respostaSelecao(reservaEmitida(501, "ABC123", "LA", "Wooba")));
        when(aereoClient.carregarReserva(any())).thenReturn(reservaLatamElegivel(
                companhiaTrecho, companhiaMandatoria, companhiaOperadora, codeshare));
        when(aeroportoService.findIatasAeroportosNacionais())
                .thenReturn(java.util.Set.of("CGB", "BSB"));
        when(regraService.simular(any())).thenReturn(regraPermitida(false));
    }

    private ConsultarLocalizadorResponse reservaLatamElegivel(
            String companhiaTrecho,
            String companhiaMandatoria,
            String companhiaOperadora,
            boolean codeshare) {
        Reserva reserva = new Reserva();
        reserva.setLocalizador("ABC123");
        reserva.setSistema("Wooba");
        reserva.setDataEmissao(new java.util.Date());
        reserva.setPassageiros(List.of(passageiro("Maria", "ADT", "001", "ATIVO")));

        TrechoReserva trecho = new TrechoReserva();
        trecho.setCompanhia(new com.confApi.hub.aereo.dto.Companhia(
                1, companhiaTrecho, companhiaTrecho));
        trecho.setOrigem(new com.confApi.hub.aereo.dto.Aeroporto("CGB", "Cuiaba"));
        trecho.setDestino(new com.confApi.hub.aereo.dto.Aeroporto("BSB", "Brasilia"));

        Voo voo = voo("CGB", "BSB", "1234");
        voo.setCiaMandatoria(new com.confApi.hub.aereo.dto.Companhia(
                1, companhiaMandatoria, companhiaMandatoria));
        voo.setCiaOperadora(new com.confApi.hub.aereo.dto.Companhia(
                1, companhiaOperadora, companhiaOperadora));
        voo.setIsCodeShare(codeshare);
        trecho.setVoos(List.of(voo));
        reserva.setViagens(List.of(trecho));

        ConsultarLocalizadorResponse response = new ConsultarLocalizadorResponse();
        response.setReservas(List.of(reserva));
        return response;
    }

    private void prepararPrevia(String total) throws Exception {
        RemarcacaoSimulacaoResponse.Previa previa = new RemarcacaoSimulacaoResponse.Previa();
        previa.setCalculoCompleto(true);
        previa.setTotalEstimado(new BigDecimal(total));
        previa.setTotalSelecionado(new BigDecimal(total));
        previa.setCalculoCompleto(true);
        previa.setValidoAte(LocalDateTime.now().plusMinutes(10));
        simulacao.setCalculoJson(mapper.writeValueAsString(previa));
        simulacao.setStatus("PREVIA_DISPONIVEL");
    }

    private RemarcacaoRequest.SelecionarFormaPagamento formaPagamento(int codigo) {
        RemarcacaoRequest.SelecionarFormaPagamento request =
                new RemarcacaoRequest.SelecionarFormaPagamento();
        request.setCodgUsuario(USUARIO_ID);
        request.setCodigo(codigo);
        return request;
    }

    private RemarcacaoRequest.Encaminhar encaminhar() {
        RemarcacaoRequest.Encaminhar request = new RemarcacaoRequest.Encaminhar();
        request.setCodgUsuario(USUARIO_ID);
        return request;
    }

    private void mockLimiteFaturado(String totalDisponivel) {
        LimiteCredito limite = new LimiteCredito();
        limite.setTipoLimite(TipoLimite.FATURADO);
        limite.setTotalDisponivel(totalDisponivel);
        Disponibilidade disponibilidade = new Disponibilidade(List.of(limite));
        disponibilidade.setConsultaConfirmada(true);
        when(limitesService.checkLimiteApi(any())).thenReturn(new StatusResponse(0, "OK"));
        when(limitesService.consultaLimiteApi(any()))
                .thenReturn(disponibilidade);
    }

    private ConsultarLocalizadorResponse respostaReserva(Passageiro... passageiros) {
        Reserva reserva = new Reserva();
        reserva.setLocalizador("ABC123");
        reserva.setPassageiros(List.of(passageiros));

        TrechoReserva trecho = new TrechoReserva();
        trecho.setCompanhia(new com.confApi.hub.aereo.dto.Companhia(1, "G3", "GOL"));
        trecho.setOrigem(new com.confApi.hub.aereo.dto.Aeroporto("CGB", "Cuiaba"));
        trecho.setDestino(new com.confApi.hub.aereo.dto.Aeroporto("BSB", "Brasilia"));

        Voo voo = new Voo();
        voo.setCiaMandatoria(new com.confApi.hub.aereo.dto.Companhia(1, "G3", "GOL"));
        voo.setNumeroVoo("1234");
        voo.setOrigem(new com.confApi.hub.aereo.dto.Aeroporto("CGB", "Cuiaba"));
        voo.setDestino(new com.confApi.hub.aereo.dto.Aeroporto("BSB", "Brasilia"));
        voo.setDataPartida(new java.util.Date());
        voo.setHoraPartida("10:30");
        voo.setDataChegada(new java.util.Date());
        voo.setHoraChegada("12:00");
        trecho.setVoos(List.of(voo));

        reserva.setViagens(List.of(trecho));
        ConsultarLocalizadorResponse response = new ConsultarLocalizadorResponse();
        response.setReservas(List.of(reserva));
        return response;
    }

    private Passageiro passageiro(String nome, String tipo, String bilheteNumero, String status) {
        Bilhete bilhete = new Bilhete();
        bilhete.setNumero(bilheteNumero);
        bilhete.setStatus(status);
        Passageiro passageiro = new Passageiro();
        passageiro.setNome(nome);
        passageiro.setFaixaEtaria(tipo);
        passageiro.setBilhetes(List.of(bilhete));
        return passageiro;
    }

    private Trecho prepararDiagnosticoTarifacao() throws Exception {
        prepararSimulacaoConjunta();
        simulacao.setTrechosIndicesJson("[0]");
        simulacao.setCompanhiaIata("AD");
        Trecho opcao = opcaoPesquisa("VIAGEM-ORIGINAL", "CGB", "BSB", "4257", "AZU", "Azul");
        opcao.setCompanhia(new com.confApi.hub.aereo.dto.Companhia(1, "AD", "AZUL"));
        opcao.getVoos().get(0).setCiaMandatoria(opcao.getCompanhia());
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(opcao)));
        return opcao;
    }

    @Test
    void diagnosticoConexaoDevePreservarClasseEBaseDeCadaVoo() throws Exception {
        Trecho opcao = prepararDiagnosticoTarifacao();
        Voo primeiro = voo("CGB", "VCP", "4257");
        Voo segundo = voo("VCP", "BSB", "2780");
        primeiro.setIdentificacaoDoVoo("ID-4257");
        segundo.setIdentificacaoDoVoo("ID-2780");
        opcao.setVoos(List.of(primeiro, segundo));
        var detalhe1 = new com.confApi.aereo.dto.FamiliaPrecoInter();
        detalhe1.setNumeroVoo("4257");
        detalhe1.setClasse("Y");
        detalhe1.setBaseTarifaria("YBR");
        detalhe1.setFamilia(new com.confApi.aereo.dto.Familia("Azul", "AZU"));
        var detalhe2 = new com.confApi.aereo.dto.FamiliaPrecoInter();
        detalhe2.setNumeroVoo("2780");
        detalhe2.setClasse("B");
        detalhe2.setBaseTarifaria("BBR");
        detalhe2.setFamilia(new com.confApi.aereo.dto.Familia("Azul", "AZU"));
        opcao.getFamilias().get(0).setFamiliaPrecoInterList(List.of(detalhe1, detalhe2));
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(opcao)));
        service.simular(SIMULACAO_ID, simular(0, 0));
        ArgumentCaptor<TarifarRequest> captor = ArgumentCaptor.forClass(TarifarRequest.class);
        verify(aereoClient).tarifarEstrita(captor.capture());
        var classes = captor.getValue().getClasses();
        assertEquals(List.of("4257", "2780"), classes.stream().map(c -> c.getNumero()).toList());
        org.junit.jupiter.api.Assertions.assertAll(
            () -> assertEquals(List.of("Y", "B"), classes.stream().map(c -> c.getClasse()).toList()),
            () -> assertEquals(List.of("YBR", "BBR"), classes.stream().map(c -> c.getBaseTarifaria()).toList())
        );
    }

    @Test
    void diagnosticoFamiliaDeveUsarIdentificadorDaOfertaSelecionada() throws Exception {
        Trecho opcao = prepararDiagnosticoTarifacao();
        opcao.getFamilias().get(0).setIdentificacaoDaViagem("VIAGEM-FAMILIA-SELECIONADA");
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(opcao)));
        service.simular(SIMULACAO_ID, simular(0, 0));
        ArgumentCaptor<TarifarRequest> captor = ArgumentCaptor.forClass(TarifarRequest.class);
        verify(aereoClient).tarifarEstrita(captor.capture());
        assertEquals("VIAGEM-FAMILIA-SELECIONADA", captor.getValue().getIdentificacaoViagem());
    }

    @Test
    void diagnosticoPrecoConfirmadoDeveGerarPrevia() throws Exception {
        prepararDiagnosticoTarifacao();
        prepararTarifacaoPermitida();
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("PREVIA_DISPONIVEL", response.getStatus());
        assertNotNull(response.getPrevia());
    }

    @Test
    void diagnosticoRespostaNulaReproduzAvisoDoPrint() throws Exception {
        prepararDiagnosticoTarifacao();
        when(aereoClient.tarifarEstrita(any())).thenReturn(null);
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals("Nao foi possivel confirmar essa tarifa", response.getTitulo());
        assertNull(response.getPrevia());
        verify(aereoClient, never()).pesquisarDisponibilidadeEstrita(any());
    }

    @Test
    void diagnosticoRespostaSemPrecoReproduzAvisoDoPrint() throws Exception {
        prepararDiagnosticoTarifacao();
        when(aereoClient.tarifarEstrita(any())).thenReturn(new TarifarResponse());
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals("Nao foi possivel confirmar essa tarifa", response.getTitulo());
        assertNull(response.getPrevia());
    }

    @Test
    void diagnosticoErroDoFornecedorEhOcultadoPeloAvisoGenerico() throws Exception {
        prepararDiagnosticoTarifacao();
        var tarifa = new TarifarResponse();
        var erro = new com.confApi.aereo.dto.ExceptionDetail();
        erro.setMessage("Sessao de pesquisa expirada - diagnostico sintetico");
        tarifa.setException(erro);
        when(aereoClient.tarifarEstrita(any())).thenReturn(tarifa);
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals("A disponibilidade pode ter mudado. Escolha outra opcao ou refaca a pesquisa.", response.getMensagem());
        assertFalse(response.getMensagem().contains("Sessao"));
    }

    @Test
    void diagnosticoNovaTentativaRepeteViagemSemAtualizarDisponibilidade() throws Exception {
        prepararDiagnosticoTarifacao();
        when(aereoClient.tarifarEstrita(any())).thenReturn(new TarifarResponse());
        var primeira = service.simular(SIMULACAO_ID, simular(0, 0));
        var segunda = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("AGUARDANDO_OPCAO", primeira.getStatus());
        assertEquals("AGUARDANDO_OPCAO", segunda.getStatus());
        ArgumentCaptor<TarifarRequest> captor = ArgumentCaptor.forClass(TarifarRequest.class);
        verify(aereoClient, org.mockito.Mockito.times(2)).tarifarEstrita(captor.capture());
        assertEquals(captor.getAllValues().get(0), captor.getAllValues().get(1));
        verify(aereoClient, never()).pesquisarDisponibilidadeEstrita(any());
    }

    @Test
    void falhaDeIntegracaoNaoDeveSerInformadaComoTarifaIndisponivel() throws Exception {
        prepararDiagnosticoTarifacao();
        when(aereoClient.tarifarEstrita(any())).thenThrow(new AereoClient.TarifacaoException("TIMEOUT"));
        var response = service.simular(SIMULACAO_ID, simular(0, 0));
        assertEquals("AGUARDANDO_OPCAO", response.getStatus());
        assertEquals("FALHA_INTEGRACAO_TARIFACAO", response.getMotivoBloqueio());
        assertTrue(response.getMensagem().contains("servico de tarifacao"));
        assertFalse(response.getMensagem().contains("disponibilidade pode ter mudado"));
        assertEquals("AGUARDANDO_OPCAO", simulacao.getStatus());
        assertNull(response.getPrevia());
    }

    @Test
    void conexaoComDetalheDuplicadoDevePedirNovaPesquisaSemTarifar() throws Exception {
        var opcao = prepararDiagnosticoTarifacao();
        var detalhe = new com.confApi.aereo.dto.FamiliaPrecoInter();
        detalhe.setNumeroVoo("4257");
        opcao.getFamilias().get(0).setFamiliaPrecoInterList(List.of(detalhe, detalhe));
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(opcao)));
        assertThrows(RegraDeNegocioException.class, () -> service.simular(SIMULACAO_ID, simular(0, 0)));
        verify(aereoClient, never()).tarifarEstrita(any());
        assertEquals("AGUARDANDO_OPCAO", simulacao.getStatus());
    }

    @Test
    void conexaoSemDetalheDoVooDevePedirNovaPesquisaSemTarifar() throws Exception {
        var opcao = prepararDiagnosticoTarifacao();
        var detalhe = new com.confApi.aereo.dto.FamiliaPrecoInter();
        detalhe.setNumeroVoo("9999");
        opcao.getFamilias().get(0).setFamiliaPrecoInterList(List.of(detalhe));
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(opcao)));
        assertThrows(RegraDeNegocioException.class, () -> service.simular(SIMULACAO_ID, simular(0, 0)));
        verify(aereoClient, never()).tarifarEstrita(any());
    }

    @Test
    void detalheParcialDevePreservarFallbackDaFamilia() throws Exception {
        var opcao = prepararDiagnosticoTarifacao();
        var detalhe = new com.confApi.aereo.dto.FamiliaPrecoInter();
        detalhe.setNumeroVoo("4257");
        detalhe.setClasse("B");
        opcao.getFamilias().get(0).setFamiliaPrecoInterList(List.of(detalhe));
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(opcao)));
        service.simular(SIMULACAO_ID, simular(0, 0));
        ArgumentCaptor<TarifarRequest> captor = ArgumentCaptor.forClass(TarifarRequest.class);
        verify(aereoClient).tarifarEstrita(captor.capture());
        assertEquals("B", captor.getValue().getClasses().get(0).getClasse());
        assertEquals("YBR", captor.getValue().getClasses().get(0).getBaseTarifaria());
        assertEquals("AZU", captor.getValue().getClasses().get(0).getFamilia());
        assertEquals("VIAGEM-ORIGINAL", captor.getValue().getIdentificacaoViagem());
    }

    @Test
    void idaEVoltaDevemUsarIdentificadoresDasFamiliasSelecionadas() throws Exception {
        prepararSimulacaoConjunta();
        var ida = opcaoPesquisa("IDA-ORIGINAL", "CGB", "BSB", "1234");
        ida.getFamilias().get(0).setIdentificacaoDaViagem("IDA-FAMILIA");
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(ida)));
        service.simular(SIMULACAO_ID, simular(0, 0));
        var volta = opcaoPesquisa("VOLTA-ORIGINAL", "BSB", "CGB", "5678");
        volta.getFamilias().get(0).setIdentificacaoDaViagem("VOLTA-FAMILIA");
        simulacao.setResultadosJson(mapper.writeValueAsString(List.of(volta)));
        prepararTarifacaoPermitida();
        service.simular(SIMULACAO_ID, simular(0, 0));
        ArgumentCaptor<TarifarRequest> captor = ArgumentCaptor.forClass(TarifarRequest.class);
        verify(aereoClient).tarifarEstrita(captor.capture());
        assertEquals("IDA-FAMILIA", captor.getValue().getIdentificacaoViagem());
        assertEquals("VOLTA-FAMILIA", captor.getValue().getIdentificacaoDaViagemVolta());
    }
}
