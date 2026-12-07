package com.confApi.wooba.sales;

import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.util.TelegramErrorAlert;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

class WoobaReservedAirReservationPollingServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final WoobaSalesClient woobaSalesClient = mock(WoobaSalesClient.class);
    private final WoobaAirReservationService airReservationService = mock(WoobaAirReservationService.class);
    private final WoobaSalesProperties properties = new WoobaSalesProperties();

    @Test
    void deveBuscarReservasAereasReservadasEProcessarDetails() throws Exception {
        WoobaReservedAirReservationPollingService service = service(5, 200);
        when(woobaSalesClient.list(any(JsonNode.class))).thenReturn(objectMapper.readTree("""
                {
                  "Success": true,
                  "Transactions": [
                    {
                      "TransactionType": 1,
                      "TransactionTypeDescription": "AirReservation",
                      "UniqueId": "AIR-RESERVADA-1",
                      "Locator": "ABC123",
                      "LastUpdate": "2026-06-17T15:00:00",
                      "TransactionState": 2,
                      "TransactionStateDescription": "Reserved"
                    },
                    {
                      "TransactionType": 100,
                      "TransactionTypeDescription": "AirTicket",
                      "UniqueId": "TKT-EMITIDA-1",
                      "Locator": "ABC123",
                      "LastUpdate": "2026-06-17T15:01:00",
                      "TransactionState": 4,
                      "TransactionStateDescription": "Issued"
                    },
                    {
                      "TransactionType": 1,
                      "TransactionTypeDescription": "AirReservation",
                      "UniqueId": "AIR-EMITIDA-1",
                      "Locator": "XYZ123",
                      "LastUpdate": "2026-06-17T15:02:00",
                      "TransactionState": 4,
                      "TransactionStateDescription": "Issued"
                    },
                    {
                      "TransactionType": 1,
                      "TransactionTypeDescription": "AirReservation",
                      "TransactionUniqueId": "AIR-RESERVADA-2",
                      "Locator": "DEF456",
                      "LastUpdate": "2026-06-17T15:03:00",
                      "TransactionState": 2,
                      "TransactionStateDescription": "Reserved"
                    }
                  ]
                }
                """));
        when(airReservationService.processarTransactionUniqueId("AIR-RESERVADA-1"))
                .thenReturn(syncResult(true, false));
        when(airReservationService.processarTransactionUniqueId("AIR-RESERVADA-2"))
                .thenReturn(syncResult(false, true));

        WoobaReservedAirReservationPollingResult result = service.executarAgora();

        assertEquals(4, result.getEncontradas());
        assertEquals(2, result.getProcessadas());
        assertEquals(1, result.getCriadas());
        assertEquals(1, result.getAtualizadas());
        assertEquals(2, result.getIgnoradas());
        assertEquals(0, result.getErros());
        assertTrue(result.getUniqueIdsProcessados().contains("AIR-RESERVADA-1"));
        assertTrue(result.getUniqueIdsProcessados().contains("AIR-RESERVADA-2"));

        ArgumentCaptor<JsonNode> requestCaptor = ArgumentCaptor.forClass(JsonNode.class);
        verify(woobaSalesClient).list(requestCaptor.capture());
        JsonNode request = requestCaptor.getValue();
        assertEquals("LastUpdate", request.path("FilterDateType").asText());
        assertEquals(1, request.path("TransactionTypes").get(0).asInt());
        assertEquals(2, request.path("TransactionStates").get(0).asInt());

        verify(airReservationService).processarTransactionUniqueId("AIR-RESERVADA-1");
        verify(airReservationService).processarTransactionUniqueId("AIR-RESERVADA-2");
    }

    @Test
    void naoDeveReprocessarMesmaReservaComMesmoLastUpdateDentroDaJanela() throws Exception {
        WoobaReservedAirReservationPollingService service = service(5, 200);
        when(woobaSalesClient.list(any(JsonNode.class))).thenReturn(objectMapper.readTree("""
                {
                  "Transactions": [
                    {
                      "TransactionType": 1,
                      "TransactionTypeDescription": "AirReservation",
                      "UniqueId": "AIR-RESERVADA-1",
                      "Locator": "ABC123",
                      "LastUpdate": "2026-06-17T15:00:00",
                      "TransactionState": 2,
                      "TransactionStateDescription": "Reserved"
                    }
                  ]
                }
                """));
        when(airReservationService.processarTransactionUniqueId("AIR-RESERVADA-1"))
                .thenReturn(syncResult(true, false));

        WoobaReservedAirReservationPollingResult primeiraExecucao = service.executarAgora();
        WoobaReservedAirReservationPollingResult segundaExecucao = service.executarAgora();

        assertEquals(1, primeiraExecucao.getProcessadas());
        assertEquals(0, segundaExecucao.getProcessadas());
        assertEquals(1, segundaExecucao.getPuladasCache());
        verify(airReservationService, times(1)).processarTransactionUniqueId("AIR-RESERVADA-1");
    }

    @Test
    void deveInformarLocalizadorEIdentificadorAusenteSemConsultarDetails() throws Exception {
        WoobaReservedAirReservationPollingService service = service(5, 200);
        WoobaImportacaoAlertas alertas = mock(WoobaImportacaoAlertas.class);
        ReflectionTestUtils.setField(service, "importacaoAlertas", alertas);
        when(woobaSalesClient.list(any(JsonNode.class))).thenReturn(objectMapper.readTree("""
                {"Transactions":[{"TransactionType":1,"TransactionState":2,"Locator":"ABC123"}]}
                """));

        WoobaReservedAirReservationPollingResult result = service.executarAgora();

        assertEquals(1, result.getErros());
        verify(alertas).campoAusente("ABC123", "UniqueId");
        verifyNoInteractions(airReservationService);
    }

    @Test
    void deveAlertarFalhaNaConsultaERelancarParaOAgendador() {
        WoobaReservedAirReservationPollingService service = service(5, 200);
        WoobaImportacaoAlertas alertas = mock(WoobaImportacaoAlertas.class);
        ReflectionTestUtils.setField(service, "importacaoAlertas", alertas);
        IllegalStateException falha = new IllegalStateException("Wooba indisponivel");
        when(woobaSalesClient.list(any(JsonNode.class))).thenThrow(falha);

        assertSame(falha, assertThrows(IllegalStateException.class, service::executarAgora));

        verify(alertas).erro(service, null, "Falha no polling Wooba de reservas aereas reservadas.", falha);
    }

    private WoobaReservedAirReservationPollingService service(long lookbackMinutes, int maxItemsPerCycle) {
        properties.setOffset("-03:00:00");
        return new WoobaReservedAirReservationPollingService(
                woobaSalesClient,
                properties,
                airReservationService,
                lookbackMinutes,
                maxItemsPerCycle,
                false,
                false
        );
    }

    private WoobaAirReservationSyncResult syncResult(boolean created, boolean updated) {
        WoobaAirReservationSyncResult result = WoobaAirReservationSyncResult.processed(new ReservaAereo());
        result.setCreated(created);
        result.setUpdated(updated);
        return result;
    }
}

class WoobaImportacaoAlertasTest {
    private final TelegramErrorAlert telegram = mock(TelegramErrorAlert.class);
    private final Clock clock = mock(Clock.class);
    private final Instant inicio = Instant.parse("2026-12-03T12:00:00Z");
    private final ObjectMapper mapper = new ObjectMapper();
    private final Duration janela = Duration.ofHours(24);
    private final WoobaImportacaoAlertas alertas = new WoobaImportacaoAlertas(telegram, mapper, true, janela, clock);

    @BeforeEach
    void preparar() {
        when(clock.instant()).thenReturn(inicio);
        when(telegram.tentarEnviar(any(), anyString(), any())).thenReturn(true);
    }

    @Test
    void identificaMesmoCampoNasDuasCamadasEEnviaSomenteResumo() {
        var erro = new WoobaCampoAusenteException(" pcgkl ", "companhia operadora IB");

        alertas.erro(this, "outro", "resultado do Manager", new IllegalStateException(erro));
        alertas.campoAusente("PCGKL", "companhia operadora IB");
        alertas.campoAusente("pcgkl", "aeroporto GRU");

        verify(telegram).tentarEnviar(eq(alertas), eq("Localizador PCGKL: campo companhia operadora IB não existe."), isNull());
        verify(telegram).tentarEnviar(eq(alertas), eq("Localizador PCGKL: campo aeroporto GRU não existe."), isNull());
        verifyNoMoreInteractions(telegram);
    }

    @Test
    void deduplicaHttpMesmoComTimestampDiferenteEPreservaOutrasFalhas() {
        var primeiro = erroHttp("1", "companhia ausente");
        var repetido = erroHttp("2", "companhia ausente");
        var outroErro = erroHttp("3", "sistema ausente");

        alertas.erro(this, "PCGKL", "POST reserva", primeiro);
        alertas.erro(this, "pcgkl", "polling", new IllegalStateException(repetido));
        alertas.erro(this, "PCGKL", "POST reserva", outroErro);
        alertas.erro(this, "WJIFML", "POST reserva", repetido);

        verify(telegram).tentarEnviar(this, "POST reserva", primeiro);
        verify(telegram).tentarEnviar(this, "POST reserva", outroErro);
        verify(telegram).tentarEnviar(this, "POST reserva", repetido);
        verifyNoMoreInteractions(telegram);
    }

    @Test
    void resumoManualNaoEnviaExcecaoEDeduplicaMesmoErroEmOutraEntrada() {
        var erro = new IllegalStateException("detalhes do fornecedor");

        alertas.erroSemDetalhes(this, "PCGKL", "confira o localizador", erro);
        alertas.erro(this, "PCGKL", "outra tentativa", new IllegalArgumentException(erro));

        verify(telegram).tentarEnviar(this, "confira o localizador", null);
        verifyNoMoreInteractions(telegram);
    }

    @Test
    void depoisDaJanelaPodeAlertarNovamente() {
        alertas.aviso(this, "PCGKL", "erro de validação");
        when(clock.instant()).thenReturn(inicio.plus(janela));
        alertas.aviso(this, "PCGKL", "erro de validação");

        verify(telegram, times(2)).tentarEnviar(this, "erro de validação", null);
    }

    @Test
    void falhaDeEntregaPermiteNovaTentativa() {
        when(telegram.tentarEnviar(any(), anyString(), any())).thenReturn(false, true);

        alertas.aviso(this, "PCGKL", "erro de validação");
        alertas.aviso(this, "PCGKL", "erro de validação");
        alertas.aviso(this, "PCGKL", "erro de validação");

        verify(telegram, times(2)).tentarEnviar(this, "erro de validação", null);
    }

    @Test
    void respeitaConfiguracaoDeTelegramDesabilitado() {
        var desabilitado = new WoobaImportacaoAlertas(telegram, mapper, false, janela, clock);

        desabilitado.campoAusente("PCGKL", "moeda");
        desabilitado.erro(this, "PCGKL", "erro", new IllegalStateException());
        desabilitado.aviso(this, "PCGKL", "aviso");

        verifyNoMoreInteractions(telegram);
    }

    private static HttpClientErrorException erroHttp(String timestamp, String mensagem) {
        String body = """
                {"timestamp":"%s","status":400,"path":"/reservaAereo","message":"%s"}
                """.formatted(timestamp, mensagem);
        return HttpClientErrorException.create(BAD_REQUEST, "Bad Request", HttpHeaders.EMPTY,
                body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
