package com.confApi.wooba.sales;

import com.confApi.db.confManager.agencia.dto.Agencia;
import com.confApi.db.confManager.aeroporto.Aeroporto;
import com.confApi.db.confManager.bilhete.BilheteAereo;
import com.confApi.db.confManager.companhiaAerea.CompanhiaAerea;
import com.confApi.db.confManager.formaPagamento.FormaPagamento;
import com.confApi.db.confManager.notificacao.NotificacaoApi;
import com.confApi.db.confManager.passageiro.Passageiro;
import com.confApi.db.confManager.recebimento.Recebimento;
import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.db.confManager.trecho.Trecho;
import com.confApi.db.confManager.usuario.Usuario;
import com.confApi.db.confManager.voo.Voo;
import com.confApi.endPoints.recebimento.RecebimentoApi;
import com.confApi.endPoints.reservaAereo.ReservaAereoApi;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WoobaAirReservationSyncServiceTest {

    private final ReservaAereoApi reservaAereoApi = mock(ReservaAereoApi.class);
    private final RecebimentoApi recebimentoApi = mock(RecebimentoApi.class);
    private final NotificacaoApi notificacaoApi = mock(NotificacaoApi.class);
    private final WoobaAirReservationSyncService service =
            new WoobaAirReservationSyncService(reservaAereoApi, recebimentoApi, notificacaoApi);

    @Test
    void deveConsultarIdQuandoRecebimentoDaReservaVierSemId() {
        ReservaAereo wooba = reservaWooba("ABC123", 3);
        ReservaAereo db = reservaDb("ABC123", 3);
        db.setRecebimentos(List.of(recebimento("1234567890", 2)));
        Recebimento persistido = recebimento("9876543210", 2);
        persistido.setCodgRecebimento(88);
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any()))
                .thenReturn(db);
        when(recebimentoApi.findByReservaAereoParaSincronizacao(999)).thenReturn(List.of(persistido));

        service.sincronizar(wooba);

        verify(recebimentoApi).atualizar(eq(88), any());
        verify(recebimentoApi, never()).gravar(any());
    }

    @Test
    void deveRecuperarIdDoPagamentoGravadoAntesDeAtualizarNaMesmaSincronizacao() {
        ReservaAereo wooba = reservaWooba("ABC123", 3);
        wooba.setRecebimentos(List.of(recebimento("1234567890", 2), recebimento("1234567890", 1)));
        ReservaAereo db = reservaDb("ABC123", 3);
        Recebimento persistido = recebimento("1234567890", 2);
        persistido.setCodgRecebimento(88);
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any()))
                .thenReturn(db);
        when(recebimentoApi.findByReservaAereoParaSincronizacao(999))
                .thenReturn(List.of(), List.of(persistido));

        service.sincronizar(wooba);

        verify(recebimentoApi, times(1)).gravar(any());
        verify(recebimentoApi).atualizar(eq(88), any());
    }

    @Test
    void deveFalharSemAtualizarOuDuplicarQuandoManagerNaoConfirmarId() {
        ReservaAereo wooba = reservaWooba("ABC123", 3);
        wooba.setRecebimentos(List.of(recebimento("1234567890", 2), recebimento("1234567890", 1)));
        ReservaAereo db = reservaDb("ABC123", 3);
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any()))
                .thenReturn(db);
        when(recebimentoApi.findByReservaAereoParaSincronizacao(999)).thenReturn(List.of());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> service.sincronizar(wooba));

        verify(recebimentoApi, times(1)).gravar(any());
        verify(recebimentoApi, never()).atualizar(any(), any());
    }

    @Test
    void deveRejeitarConsultaComRecebimentoSemId() {
        ReservaAereo db = reservaDb("ABC123", 3);
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any()))
                .thenReturn(db);
        when(recebimentoApi.findByReservaAereoParaSincronizacao(999))
                .thenReturn(List.of(recebimento("1234567890", 2)));

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> service.sincronizar(reservaWooba("ABC123", 3)));

        verify(recebimentoApi, never()).gravar(any());
        verify(recebimentoApi, never()).atualizar(any(), any());
    }
    @Test
    void deveCriarReservaSincronizarBilhetePagamentoENotificar() throws Exception {
        ReservaAereo reservaWooba = reservaWooba("ABC123", 3);
        reservaWooba.setIata("57546020");
        reservaWooba.setPcc("CGB0G");
        reservaWooba.setTipoTarifa("CONS");

        ReservaAereo reservaDb = reservaDb("ABC123", 3);
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any(CompanhiaAerea.class)))
                .thenReturn(null, reservaDb, reservaDb);
        when(reservaAereoApi.criar(any())).thenReturn(reservaDb);
        when(recebimentoApi.findByReservaAereoParaSincronizacao(999)).thenReturn(List.of());

        WoobaAirReservationSyncResult result = service.sincronizar(reservaWooba);

        assertTrue(result.isCreated());
        assertEquals(List.of("1234567890"), result.getBilhetesGravados());
        assertEquals(1, result.getPagamentosGravados());
        assertFalse(result.isCreatedNotificationSent());
        assertTrue(result.isIssuedNotificationSent());

        ArgumentCaptor<ReservaAereo> criacaoCaptor = ArgumentCaptor.forClass(ReservaAereo.class);
        verify(reservaAereoApi).criar(criacaoCaptor.capture());
        assertEquals("57546020", criacaoCaptor.getValue().getIata());
        assertEquals("CGB0G", criacaoCaptor.getValue().getPcc());
        assertEquals("CONS", criacaoCaptor.getValue().getTipoTarifa());
        assertNull(criacaoCaptor.getValue().getRecebimentos());
        assertNull(criacaoCaptor.getValue().getPassageiros().get(0).getBilhetes());
        String passageiroNovoJson = new ObjectMapper()
                .writeValueAsString(criacaoCaptor.getValue().getPassageiros().get(0));
        assertFalse(passageiroNovoJson.contains("\"codgPassageiro\":0"));

        verify(reservaAereoApi).atualizar(eq(999), any(ReservaAereo.class));
        verify(recebimentoApi).gravar(any(Recebimento.class));
        verify(notificacaoApi, times(1)).criarParaUsuario(any());
    }

    @Test
    void deveCriarReservaAtivaSemBilheteEPagamento() {
        ReservaAereo reservaWooba = reservaWooba("ATV123", 1);
        reservaWooba.setDataCriacao(null);
        reservaWooba.setDataLimiteEmissao(null);
        reservaWooba.setDataEmissao(null);
        reservaWooba.getPassageiros().get(0).setBilhetes(List.of());
        reservaWooba.setRecebimentos(List.of());

        ReservaAereo reservaDb = reservaDb("ATV123", 1);
        reservaDb.setDataEmissao(null);
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ATV123"), any(CompanhiaAerea.class)))
                .thenReturn(null, reservaDb, reservaDb);
        when(reservaAereoApi.criar(any())).thenReturn(reservaDb);

        WoobaAirReservationSyncResult result = service.sincronizar(reservaWooba);

        assertTrue(result.isCreated());
        assertTrue(result.getBilhetesGravados().isEmpty());
        assertEquals(0, result.getPagamentosGravados());
        assertTrue(result.isCreatedNotificationSent());
        assertFalse(result.isIssuedNotificationSent());

        ArgumentCaptor<ReservaAereo> criacaoCaptor = ArgumentCaptor.forClass(ReservaAereo.class);
        verify(reservaAereoApi).criar(criacaoCaptor.capture());
        ReservaAereo payloadCriacao = criacaoCaptor.getValue();
        assertEquals(1, payloadCriacao.getStatus());
        assertNotNull(payloadCriacao.getDataCriacao());
        assertNotNull(payloadCriacao.getDataLimiteEmissao());
        assertNull(payloadCriacao.getDataEmissao());
        assertNull(payloadCriacao.getIata());
        assertNull(payloadCriacao.getPcc());
        assertNull(payloadCriacao.getRecebimentos());
        assertNull(payloadCriacao.getPassageiros().get(0).getBilhetes());

        verify(reservaAereoApi, never()).atualizar(any(), any());
        verify(reservaAereoApi, never()).atualizarStatus(any(), any());
        verify(recebimentoApi, never()).gravar(any());
        verify(notificacaoApi, times(1)).criarParaUsuario(any());
    }

    @Test
    void deveAtualizarBilheteEPagamentoExistentes() {
        ReservaAereo reservaWooba = reservaWooba("ABC123", 3);
        ReservaAereo reservaDb = reservaDb("ABC123", 1);

        BilheteAereo bilheteDb = new BilheteAereo();
        bilheteDb.setCodgBilhete(77);
        bilheteDb.setNumrBilhete("1234567890");
        bilheteDb.setStatus(0);
        reservaDb.getPassageiros().get(0).setBilhetes(List.of(bilheteDb));

        Recebimento recebimentoDb = recebimento("1234567890", 2);
        recebimentoDb.setCodgRecebimento(88);
        reservaDb.setRecebimentos(List.of(recebimentoDb));
        when(recebimentoApi.findByReservaAereoParaSincronizacao(999)).thenReturn(List.of(recebimentoDb));

        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any(CompanhiaAerea.class)))
                .thenReturn(reservaDb, reservaDb);

        WoobaAirReservationSyncResult result = service.sincronizar(reservaWooba);

        assertEquals(List.of("1234567890"), result.getBilhetesAtualizados());
        assertEquals(1, result.getPagamentosAtualizados());
        verify(reservaAereoApi, never()).criar(any());
        verify(reservaAereoApi).atualizarStatus(999, 3);
        verify(reservaAereoApi).atualizar(eq(999), any(ReservaAereo.class));
        verify(recebimentoApi).atualizar(eq(88), any(Recebimento.class));
        verify(recebimentoApi, never()).gravar(any());
    }

    @Test
    void deveCancelarReservaQuandoStatusForCancelado() {
        ReservaAereo reservaWooba = reservaWooba("ABC123", 2);
        reservaWooba.setDataCancelamento(new Date());
        ReservaAereo reservaDb = reservaDb("ABC123", 1);

        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any(CompanhiaAerea.class)))
                .thenReturn(reservaDb, reservaDb);

        service.sincronizar(reservaWooba);

        verify(reservaAereoApi).cancelar(eq(999), any(Date.class), any(), eq(33));
        verify(reservaAereoApi, never()).atualizarStatus(eq(999), eq(2));
    }

    @Test
    void devePreservarDataEmissaoAoCancelarBilheteExistente() {
        Date dataEmissaoOriginal = new Date(1760000000000L);
        Date dataCancelamento = new Date(1761000000000L);
        ReservaAereo reservaWooba = reservaWooba("ABC123", 2);
        reservaWooba.setDataEmissao(null);
        reservaWooba.setDataCancelamento(dataCancelamento);
        BilheteAereo bilheteWooba = reservaWooba.getPassageiros().get(0).getBilhetes().get(0);
        bilheteWooba.setStatus(0);
        bilheteWooba.setDataEmissao(null);
        bilheteWooba.setDataCancelamento(dataCancelamento);

        ReservaAereo reservaDb = reservaDb("ABC123", 3);
        reservaDb.setDataEmissao(null);
        BilheteAereo bilheteDb = new BilheteAereo();
        bilheteDb.setCodgBilhete(77);
        bilheteDb.setNumrBilhete("1234567890");
        bilheteDb.setStatus(1);
        bilheteDb.setDataEmissao(dataEmissaoOriginal);
        reservaDb.getPassageiros().get(0).setBilhetes(List.of(bilheteDb));

        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any(CompanhiaAerea.class)))
                .thenReturn(reservaDb, reservaDb);

        service.sincronizar(reservaWooba);

        ArgumentCaptor<ReservaAereo> payloadCaptor = ArgumentCaptor.forClass(ReservaAereo.class);
        verify(reservaAereoApi).atualizar(eq(999), payloadCaptor.capture());
        ReservaAereo payload = payloadCaptor.getValue();
        assertEquals(dataEmissaoOriginal, payload.getDataEmissao());
        assertNotNull(payload.getPassageiros());
        assertEquals(dataEmissaoOriginal, payload.getPassageiros().get(0).getBilhetes().get(0).getDataEmissao());
        assertEquals(dataCancelamento, payload.getPassageiros().get(0).getBilhetes().get(0).getDataCancelamento());
    }

    @Test
    void deveAtualizarPagamentoComoCancelado() {
        ReservaAereo reservaWooba = reservaWooba("ABC123", 2);
        Recebimento recebimentoWooba = recebimento("1234567890", 0);
        recebimentoWooba.setValrCancelado(1265.27);
        reservaWooba.setRecebimentos(List.of(recebimentoWooba));

        ReservaAereo reservaDb = reservaDb("ABC123", 3);
        Recebimento recebimentoDb = recebimento("1234567890", 1);
        recebimentoDb.setCodgRecebimento(88);
        recebimentoDb.setValrCancelado(0.0);
        reservaDb.setRecebimentos(List.of(recebimentoDb));
        when(recebimentoApi.findByReservaAereoParaSincronizacao(999)).thenReturn(List.of(recebimentoDb));

        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any(CompanhiaAerea.class)))
                .thenReturn(reservaDb, reservaDb);

        service.sincronizar(reservaWooba);

        ArgumentCaptor<Recebimento> recebimentoCaptor = ArgumentCaptor.forClass(Recebimento.class);
        verify(recebimentoApi).atualizar(eq(88), recebimentoCaptor.capture());
        Recebimento payload = recebimentoCaptor.getValue();
        assertEquals(0, payload.getStatus());
        assertEquals(1265.27, payload.getValrCancelado(), 0.001);
        assertEquals(999, payload.getCodgReservaAereo().getCodgReservaAereo());
    }

    @Test
    void deveCancelarRecebimentoExistenteQuandoReservaCanceladaVierSemPagamentos() {
        ReservaAereo reservaWooba = reservaWooba("ABC123", 2);
        reservaWooba.setRecebimentos(List.of());
        reservaWooba.getPassageiros().get(0).setBilhetes(List.of());

        ReservaAereo reservaDb = reservaDb("ABC123", 3);
        reservaDb.setRecebimentos(null);
        Recebimento recebimentoDb = recebimento("1234567890", 1);
        recebimentoDb.setCodgRecebimento(88);
        recebimentoDb.setValrRecebimento(854.64);
        recebimentoDb.setValrCancelado(0.0);

        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any(CompanhiaAerea.class)))
                .thenReturn(reservaDb, reservaDb);
        Recebimento rede = recebimento("1234567890", 1);
        rede.setCodgRecebimento(89);
        rede.setCodgGatewayCartao(new com.confApi.db.confManager.gatewayCartao.GatewayCartao());
        rede.setValrCancelado(0.0);
        when(recebimentoApi.findByReservaAereoParaSincronizacao(999)).thenReturn(List.of(recebimentoDb, rede));

        WoobaAirReservationSyncResult result = service.sincronizar(reservaWooba);

        assertEquals(1, result.getPagamentosAtualizados());
        assertEquals(1, rede.getStatus());
        assertEquals(0.0, rede.getValrCancelado());
        verify(recebimentoApi, never()).atualizar(eq(89), any());
        ArgumentCaptor<Recebimento> recebimentoCaptor = ArgumentCaptor.forClass(Recebimento.class);
        verify(recebimentoApi).atualizar(eq(88), recebimentoCaptor.capture());
        Recebimento payload = recebimentoCaptor.getValue();
        assertEquals(0, payload.getStatus());
        assertEquals(854.64, payload.getValrCancelado(), 0.001);
        assertEquals(999, payload.getCodgReservaAereo().getCodgReservaAereo());
    }

    @Test
    void deveRejeitarReservaDeOutraOrigemAntesDeSincronizar() {
        ReservaAereo db = reservaDb("ABC123", 3);
        db.setFonte(1);
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any())).thenReturn(db);

        IllegalStateException erro = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> service.sincronizar(reservaWooba("ABC123", 3)));

        assertTrue(erro.getMessage().contains("outra origem"));
        verify(reservaAereoApi, never()).criar(any());
        verify(reservaAereoApi, never()).atualizar(any(), any());
        org.mockito.Mockito.verifyNoInteractions(recebimentoApi, notificacaoApi);
    }

    @Test
    void deveRejeitarPagamentoIdentificadoSomentePorBilhete() {
        ReservaAereo wooba = reservaWooba("ABC123", 3);
        wooba.getRecebimentos().get(0).setMensagem(
                "WoobaPaymentScope=TKT; WoobaPaymentType=Customer; WoobaPaymentTicket=1234567890");
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("ABC123"), any()))
                .thenReturn(reservaDb("ABC123", 3));

        IllegalStateException erro = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> service.sincronizar(wooba));

        assertTrue(erro.getMessage().contains("sem identidade forte"));
        org.mockito.Mockito.verifyNoInteractions(recebimentoApi);
    }

    @Test
    void deveIdentificarCompanhiaOperadoraSemCadastroAntesDeCriarReserva() {
        ReservaAereo reserva = reservaWooba("ABC123", 1);
        Aeroporto origem = new Aeroporto("GRU");
        origem.setCodgAeroporto(101);
        Aeroporto destino = new Aeroporto("MAD");
        destino.setCodgAeroporto(102);
        Trecho trecho = new Trecho();
        trecho.setCodgCompanhiaAerea(reserva.getCodgCompanhiaAerea());
        trecho.setCodgAeroportoOrigem(origem);
        trecho.setCodgAeroportoDestino(destino);
        Voo voo = new Voo();
        voo.setCodgCompanhiaAerea(reserva.getCodgCompanhiaAerea());
        voo.setCodgAeroportoOrigem(origem);
        voo.setCodgAeroportoDestino(destino);
        voo.setCodgCompanhiaAereaOperada(new CompanhiaAerea("YW"));
        trecho.setVoos(List.of(voo));
        reserva.setTrechos(List.of(trecho));

        WoobaCampoAusenteException erro = assertThrows(WoobaCampoAusenteException.class,
                () -> service.sincronizar(reserva));

        assertEquals("ABC123", erro.getLocalizador());
        assertEquals("cadastro da companhia YW", erro.getCampo());
        verify(reservaAereoApi, never()).criar(any());
    }

    @Test
    void deveIgnorarQuandoAgenciaNaoExiste() {
        ReservaAereo reserva = reservaWooba("ABC123", 1);
        reserva.getCodgAgencia().setCodgAgencia(null);

        WoobaAirReservationSyncResult result = service.sincronizar(reserva);

        assertEquals("IGNORED", result.getAction());
        assertEquals("ABC123", result.causaCampoAusente().getLocalizador());
        assertEquals("agência (Agency.Id)", result.causaCampoAusente().getCampo());
        verify(reservaAereoApi, never()).criar(any());
        verify(reservaAereoApi, never()).atualizar(any(), any());
    }

    @Test
    void deveIgnorarSemGravarQuandoContextCustomerVierPreenchido() {
        ReservaAereo reserva = reservaWooba("AVP5AG", 1);
        reserva.setRegraReserva("WoobaUniqueId=AIR-CUSTOMER; WoobaCustomer=true; WoobaCustomerId=13659; WoobaCustomerName=TREVO OPERACIONAL");

        WoobaAirReservationSyncResult result = service.sincronizar(reserva);

        assertEquals("IGNORED", result.getAction());
        assertTrue(result.getReason().contains("Context.Customer informado"));
        verify(reservaAereoApi, never()).findByLocalizadorCompanhiaParaSincronizacao(any(), any(CompanhiaAerea.class));
        verify(reservaAereoApi, never()).criar(any());
        verify(reservaAereoApi, never()).atualizar(any(), any());
        verify(recebimentoApi, never()).gravar(any());
        verify(notificacaoApi, never()).criarParaUsuario(any());
    }

    @ParameterizedTest
    @ValueSource(ints = {22, 333})
    void deveCriarReservaComClienteEmAgenciasDiferentes(int agencia) {
        ReflectionTestUtils.setField(service, "importacaoClientes", new WoobaClienteImportacao(true));
        ReservaAereo entrada = reservaWooba("CLIENTE", 1);
        entrada.getCodgAgencia().setCodgAgencia(agencia);
        entrada.getPassageiros().get(0).setBilhetes(List.of());
        entrada.setRecebimentos(List.of());
        entrada.setClienteWooba(new WoobaClienteContexto("341", "Cliente teste"));
        ReservaAereo salva = reservaDb("CLIENTE", 1);
        salva.getCodgAgencia().setCodgAgencia(agencia);
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("CLIENTE"), any()))
                .thenReturn(null, salva);
        when(reservaAereoApi.criar(any())).thenReturn(salva);

        assertTrue(service.sincronizar(entrada).isCreated());
        verify(reservaAereoApi).criar(entrada);
    }

    @Test
    void deveVincularClienteDeReservaExistenteComSeuIdEsperado() {
        ReflectionTestUtils.setField(service, "importacaoClientes", new WoobaClienteImportacao(true));
        ReservaAereo entrada = reservaWooba("PILOTO", 1);
        entrada.getPassageiros().get(0).setBilhetes(List.of());
        entrada.setRecebimentos(List.of());
        entrada.setClienteWooba(new WoobaClienteContexto("341", "Cliente piloto"));
        entrada.setRegraReserva("WoobaUniqueId=AIR-PILOTO; WoobaAirUniqueId=AIR-PAI");
        ReservaAereo existente = reservaDb("PILOTO", 1);
        existente.setRegraReserva("WoobaUniqueId=AIR-PILOTO");
        when(reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(eq("PILOTO"), any()))
                .thenReturn(existente);
        when(reservaAereoApi.criar(any())).thenReturn(existente);

        assertFalse(service.sincronizar(entrada).isCreated());

        ArgumentCaptor<ReservaAereo> captor = ArgumentCaptor.forClass(ReservaAereo.class);
        verify(reservaAereoApi).criar(captor.capture());
        assertEquals(999, captor.getValue().getCodgReservaAereo());
        assertEquals(entrada.getClienteWooba(), captor.getValue().getClienteWooba());
        assertNull(captor.getValue().getRecebimentos());
        verify(notificacaoApi, never()).criarParaUsuario(any());
    }

    private ReservaAereo reservaWooba(String localizador, Integer status) {
        ReservaAereo reserva = new ReservaAereo();
        reserva.setFonte(2);
        reserva.setLocalizador(localizador);
        reserva.setStatus(status);
        reserva.setDataCriacao(new Date());
        reserva.setDataEmissao(new Date());

        CompanhiaAerea cia = new CompanhiaAerea();
        cia.setCodgCompanhiaAerea(11);
        cia.setIataCia("G3");
        reserva.setCodgCompanhiaAerea(cia);

        Agencia agencia = new Agencia();
        agencia.setCodgAgencia(22);
        agencia.setCodgSistemaBackOffice("026907");
        reserva.setCodgAgencia(agencia);

        Usuario usuario = new Usuario();
        usuario.setCodgUsuario(33);
        usuario.setLoginUsuario("joelson");
        reserva.setCodgUsuarioCriacao(usuario);

        Passageiro passageiro = passageiro("1.1", 0);
        BilheteAereo bilhete = new BilheteAereo();
        bilhete.setNumrBilhete("1234567890");
        bilhete.setStatus(1);
        bilhete.setDataEmissao(new Date());
        passageiro.setBilhetes(List.of(bilhete));
        reserva.setPassageiros(List.of(passageiro));

        reserva.setRecebimentos(List.of(recebimento("1234567890", 1)));
        return reserva;
    }

    private ReservaAereo reservaDb(String localizador, Integer status) {
        ReservaAereo reserva = reservaWooba(localizador, status);
        reserva.setCodgReservaAereo(999);
        reserva.setRecebimentos(null);

        Passageiro passageiro = passageiro("1.1", 555);
        passageiro.setBilhetes(List.of());
        reserva.setPassageiros(List.of(passageiro));
        return reserva;
    }

    private Passageiro passageiro(String idPassageiroCia, int codgPassageiro) {
        Passageiro passageiro = new Passageiro();
        passageiro.setCodgPassageiro(codgPassageiro);
        passageiro.setIdPassageiroCia(idPassageiroCia);
        passageiro.setNomePassageiro("JOAO");
        passageiro.setSobrenomePassageiro("SILVA");
        passageiro.setTipoPassageiro(1);
        return passageiro;
    }

    private Recebimento recebimento(String ticket, Integer status) {
        FormaPagamento formaPagamento = new FormaPagamento();
        formaPagamento.setCodgFormaPagto(7);
        formaPagamento.setNomeFormaPagto("FATURADO");

        Recebimento recebimento = new Recebimento();
        recebimento.setCodgFormaPagto(formaPagamento);
        recebimento.setValrRecebimento(1265.27);
        recebimento.setStatus(status);
        recebimento.setDataRecebimento(new Date());
        recebimento.setQtdeParcela(1);
        recebimento.setMensagem("WoobaPaymentScope=TKT; WoobaPaymentId=PAYMENT-TEST-1; "
                + "WoobaPaymentType=Customer; WoobaPaymentTicket=" + ticket);
        return recebimento;
    }
}
