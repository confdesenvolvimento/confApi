package com.confApi.recebimento;

import com.confApi.confApp.ConfAppResp;
import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.confApi.seguros.dto.SeguroCompraModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RecebimentoSeguroRoteamentoTest {
    @Test
    void encaminhaCompraDeSeguroComSomenteOCodigoDoSistema() throws Exception {
        String managerAnterior = UrlConfig.URL_CONFIANCA_MANAGER;
        UrlConfig.URL_CONFIANCA_MANAGER = "http://manager.example.test/";
        try {
            var transporte = new RestTemplate();
            var manager = MockRestServiceServer.bindTo(transporte).build();
            var autenticacao = mock(ConfAppService.class);
            var sessao = new ConfAppResp();
            sessao.setToken("fixture-manager");
            when(autenticacao.token()).thenReturn(sessao);
            var service = new RecebimentoService();
            ReflectionTestUtils.setField(service, "confAppService", autenticacao);
            ReflectionTestUtils.setField(service, "restTemplate", transporte);
            var compra = new ObjectMapper().readValue("""
                    {"sistema":{"codgSistema":6},"recebimento":{
                      "valorPagamento":123.45,"formaDePagamento":{"codgFormaPagto":2}
                    }}
                    """, SeguroCompraModel.class);
            manager.expect(requestTo("http://manager.example.test/recebimento/SEGURO?autorizacao=false"))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fixture-manager"))
                    .andExpect(jsonPath("$.valrRecebimento").value(123.45))
                    .andRespond(withSuccess("{\"codgRecebimento\":42,\"status\":1}", MediaType.APPLICATION_JSON));

            assertEquals(42, service.criarRecebimento(compra).getCodgRecebimento());
            manager.verify();
        } finally {
            UrlConfig.URL_CONFIANCA_MANAGER = managerAnterior;
        }
    }
}
