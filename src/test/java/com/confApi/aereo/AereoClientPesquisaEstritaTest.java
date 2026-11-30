package com.confApi.aereo;

import com.confApi.aereo.dto.PesquisaRequestDTO;
import com.confApi.aereo.dto.PesquisaResponse;
import com.confApi.confApp.ConfAppResp;
import com.confApi.confApp.ConfAppService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SuppressWarnings({"unchecked", "rawtypes"})
class AereoClientPesquisaEstritaTest {
    private final RestTemplate rest = mock(RestTemplate.class);
    private final ConfAppService auth = mock(ConfAppService.class);
    private final AereoClient client = new AereoClient(rest);
    private final PesquisaRequestDTO request = new PesquisaRequestDTO();

    @BeforeEach void setup() {
        com.confApi.config.UrlConfig.URL_CONFIANCA_HUB = "http://localhost.invalid";
        ReflectionTestUtils.setField(client, "confAppService", auth);
        ConfAppResp token = new ConfAppResp();
        token.setToken("token-teste");
        when(auth.token()).thenReturn(token);
    }

    @Test void respostaVaziaValidaNaoEErro() {
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), any(ParameterizedTypeReference.class)))
                .thenReturn(ResponseEntity.ok(List.of()));
        assertTrue(client.pesquisarDisponibilidadeEstrita(request).isEmpty());
    }

    @Test void respostaComOpcoesMantemContrato() {
        List<PesquisaResponse> retorno = List.of(new PesquisaResponse());
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), any(ParameterizedTypeReference.class)))
                .thenReturn(ResponseEntity.ok(retorno));
        assertSame(retorno, client.pesquisarDisponibilidadeEstrita(request));
    }

    @Test void timeoutTemCodigoSeguroSemPayloadNemCausa() {
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), any(ParameterizedTypeReference.class)))
                .thenThrow(new ResourceAccessException("payload-privado", new SocketTimeoutException("segredo")));
        AereoClient.ConsultaDisponibilidadeException erro = assertThrows(AereoClient.ConsultaDisponibilidadeException.class,
                () -> client.pesquisarDisponibilidadeEstrita(request));
        assertEquals("TIMEOUT", erro.getCodigo());
        assertFalse(erro.getMessage().contains("payload-privado"));
        assertNull(erro.getCause());
    }

    @Test void status503NaoViraListaVazia() {
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), any(ParameterizedTypeReference.class)))
                .thenReturn(ResponseEntity.status(503).build());
        assertEquals("RESPOSTA_INVALIDA", assertThrows(AereoClient.ConsultaDisponibilidadeException.class,
                () -> client.pesquisarDisponibilidadeEstrita(request)).getCodigo());
    }

    @Test void respostaSemCorpoNaoViraListaVazia() {
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), any(ParameterizedTypeReference.class)))
                .thenReturn(ResponseEntity.noContent().build());
        assertEquals("RESPOSTA_INVALIDA", assertThrows(AereoClient.ConsultaDisponibilidadeException.class,
                () -> client.pesquisarDisponibilidadeEstrita(request)).getCodigo());
    }

    @Test void falhaAutenticacaoNaoInvocaFornecedor() {
        when(auth.token()).thenThrow(new IllegalStateException("token-privado"));
        assertEquals("ERRO_CONSULTA", assertThrows(AereoClient.ConsultaDisponibilidadeException.class,
                () -> client.pesquisarDisponibilidadeEstrita(request)).getCodigo());
        verifyNoInteractions(rest);
    }

    @Test void consumidorLegadoAindaRecebeFallback() {
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), any(ParameterizedTypeReference.class)))
                .thenThrow(new ResourceAccessException("falha teste"));
        assertTrue(client.pesquisarDisponibilidade(request).isEmpty());
    }

    @Test void tarifacaoTimeoutNaoViraDtoVazioENaoExpoeCausa() {
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(com.confApi.aereo.dto.TarifarResponse.class)))
                .thenThrow(new ResourceAccessException("senha-privada", new SocketTimeoutException("token-privado")));
        var erro = assertThrows(AereoClient.TarifacaoException.class,
                () -> client.tarifarEstrita(new com.confApi.aereo.dto.TarifarRequest()));
        assertEquals("TIMEOUT", erro.getCodigo());
        assertNull(erro.getCause());
        assertFalse(erro.getMessage().contains("privad"));
    }

    @Test void tarifacaoHttp503NaoViraFaltaDeDisponibilidade() {
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(com.confApi.aereo.dto.TarifarResponse.class)))
                .thenReturn(ResponseEntity.status(503).build());
        assertEquals("HTTP_ERRO", assertThrows(AereoClient.TarifacaoException.class,
                () -> client.tarifarEstrita(new com.confApi.aereo.dto.TarifarRequest())).getCodigo());
    }

    @Test void tarifacaoSemCorpoPossuiCodigoProprio() {
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(com.confApi.aereo.dto.TarifarResponse.class)))
                .thenReturn(ResponseEntity.noContent().build());
        assertEquals("RESPOSTA_VAZIA", assertThrows(AereoClient.TarifacaoException.class,
                () -> client.tarifarEstrita(new com.confApi.aereo.dto.TarifarRequest())).getCodigo());
    }

    @Test void tarifacaoValidaMantemMesmoObjeto() {
        var response = new com.confApi.aereo.dto.TarifarResponse();
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(com.confApi.aereo.dto.TarifarResponse.class)))
                .thenReturn(ResponseEntity.ok(response));
        assertSame(response, client.tarifarEstrita(new com.confApi.aereo.dto.TarifarRequest()));
    }

    @Test void tarifacaoLegadaMantemFallbackSemAtingirOutrosClientes() {
        when(rest.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(com.confApi.aereo.dto.TarifarResponse.class)))
                .thenReturn(ResponseEntity.noContent().build());
        assertNotNull(client.tarifar(new com.confApi.aereo.dto.TarifarRequest()));
    }
}
