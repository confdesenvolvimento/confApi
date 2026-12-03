package com.confApi.hoteis;

import com.confApi.confApp.ConfAppResp;
import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.confApi.db.confManager.hotel.model.HotelPreReserva;
import com.confApi.hoteis.model.reserva.ReservarRequestFront;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class HotelDOReservaV2Test {
    @Test
    void encaminhaSelecaoReferenciaECheckoutEPropagaRecusaDePagamento() throws Exception {
        HotelPreReserva pedido = new ObjectMapper().readValue("""
                {
                  "identificador": "referencia-teste",
                  "hotel": {"codigoHotelSistema": "123", "nomeSistema": "HotelDO"},
                  "acomodacao": [{
                    "sistema": "HotelDO", "tarifaHotel": {"moeda": "BRL", "valorTotalEstadiaNet": 500},
                    "hotelDO": {"hotelId": "123", "roompackId": "pacote-teste", "roomReference": 1}
                  }],
                  "hotelDO": {
                    "contactData": {"email": "teste@example.invalid"},
                    "payment": {"option_type": "CURRENT_ACCOUNT"}
                  }
                }
                """, HotelPreReserva.class);
        RestTemplate http = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
        HotelServiceV2 service = new HotelServiceV2(http);
        ConfAppService auth = mock(ConfAppService.class);
        ConfAppResp token = new ConfAppResp();
        token.setToken("local-test");
        when(auth.token()).thenReturn(token);
        ReflectionTestUtils.setField(service, "confAppService", auth);

        String mensagem = "A forma de pagamento não está habilitada para a cotação HotelDO.";
        String urlOriginal = UrlConfig.URL_CONFIANCA_HUB;
        UrlConfig.URL_CONFIANCA_HUB = "http://hub.invalid";
        try {
            server.expect(r -> assertEquals("/api/hotel/efetuarReserva", r.getURI().getPath()))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(jsonPath("$.identificador").value("referencia-teste"))
                    .andExpect(jsonPath("$.acomodacoes[0].hotelDO.roompackId").value("pacote-teste"))
                    .andExpect(jsonPath("$.hotelDO.contactData.email").value("teste@example.invalid"))
                    .andExpect(jsonPath("$.hotelDO.payment.option_type").value("CURRENT_ACCOUNT"))
                    .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON)
                            .body("{\"message\":\"" + mensagem + "\"}"));

            ResponseStatusException erro = assertThrows(ResponseStatusException.class,
                    () -> service.efetuarReserva(new ReservarRequestFront(pedido)));
            assertEquals(HttpStatus.CONFLICT, erro.getStatus());
            assertEquals(mensagem, erro.getReason());
            server.verify();
        } finally {
            UrlConfig.URL_CONFIANCA_HUB = urlOriginal;
        }
    }
}
