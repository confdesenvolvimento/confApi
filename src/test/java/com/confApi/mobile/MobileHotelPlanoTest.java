package com.confApi.mobile;

import com.confApi.geradorPdf.GeradorPDFService;
import com.confApi.geradorPdf.hotel.EnvioReservaHotelPDF;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MobileHotelPlanoTest {
    private final ObjectMapper json = new ObjectMapper();
    private final MobileUpstream upstream = mock(MobileUpstream.class);
    private final GeradorPDFService pdf = mock(GeradorPDFService.class);
    private final MobileHotelPlano plano = new MobileHotelPlano(upstream, json, pdf, new MobileReservaEmail(), "operacao@example.com");
    private final MobileSessions.Session sessao = new MobileSessions.Session("teste", "aparelho", json.createObjectNode().put("id", 7), true);

    @BeforeEach
    void conta() throws Exception {
        when(upstream.call("manager", "usuario/findByLogin/teste", "GET", null)).thenReturn(json.readTree("""
                {"codgUsuario":7,"status":1,"email":"usuario@example.com","agencia":{"codgAgencia":13}}
                """));
        when(upstream.call("manager", "agencia/por-codigo-interno/13", "GET", null)).thenReturn(json.readTree("""
                {"codgAgencia":13,"nomeAgencia":"Agência","email":"agencia@example.com"}
                """));
    }

    @Test
    void enviaUmaVezAposConfirmacaoDoManagerComTodosOsQuartos() throws Exception {
        when(upstream.call("manager", "reservaHotel/42", "GET", null)).thenReturn(json.readTree("""
                {"codgReservaHotel":42,"localizador":"HOTEL-42","status":1,"codgAgencia":{"codgAgencia":13},
                 "codgUsuarioCriacao":{"codgUsuario":7,"loginUsuario":"teste","nomeCompleto":"Usuário","senha":"nao-enviar"},
                 "codgHotel":{"nomeHotel":"Hotel"},"codgSistema":{"nomeSistema":"EZLink"},
                 "hotelQuartoValorList":[{"valorTotalEstadiaMarkup":100.0},{"valorTotalEstadiaMarkup":200.0}]}
                """));
        var pedido = json.readTree("{\"evento\":\"criacao\",\"localizador\":\"HOTEL-42\"}");
        plano.enviar(42, pedido, sessao);
        plano.enviar(42, pedido, sessao);

        var enviado = ArgumentCaptor.forClass(EnvioReservaHotelPDF.class);
        verify(pdf).enviarHotelPDFConfirmado(enviado.capture());
        var payload = enviado.getValue();
        assertEquals("usuario@example.com;agencia@example.com;operacao@example.com", payload.getPlanoViagemReservaHotelPDF().getEmailsList());
        assertEquals(2, payload.getReservaHotelModelPDF().getHotel().getAcomodacoes().size());
        assertEquals(300.0, payload.getReservaHotelModelPDF().getTarifaTotalReserva().getValorTotalEstadiaComMarkupBrl());
        assertNull(payload.getReservaHotelModelPDF().getCodgUsuarioCriacao().getSenha());
    }

    @Test
    void recusaEnvioSemRegistroOuComLocalizadorDivergente() throws Exception {
        var pedido = json.readTree("{\"evento\":\"criacao\",\"localizador\":\"HOTEL-42\"}");
        when(upstream.call("manager", "reservaHotel/42", "GET", null)).thenReturn(json.createObjectNode(), json.readTree("""
                {"codgReservaHotel":42,"localizador":"OUTRO","status":1,"codgAgencia":{"codgAgencia":13}}
                """));
        assertEquals(404, assertThrows(MobileFailure.class, () -> plano.enviar(42, pedido, sessao)).status);
        assertEquals(409, assertThrows(MobileFailure.class, () -> plano.enviar(42, pedido, sessao)).status);
        verifyNoInteractions(pdf);
    }
}
