package com.confApi.hoteis;

import com.confApi.cacheHotel.cidade.CacheHotelCidadeAPI;
import com.confApi.confApp.ConfAppResp;
import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.confApi.hoteis.model.pesquisa.HotelPesquisaModelFront;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HotelClientPesquisaHotelDOTest {
    private static final String CACHE = "https://cache.test/cidadeHtl/hoteldo?codigoCidade=";
    private static final String HUB = "https://hub.test/api/hotel/disponibilidade";
    private final RestTemplate http = new RestTemplate();
    private final HotelClient cliente = new HotelClient(http);
    private String hubOriginal;
    private String cacheOriginal;
    private MockRestServiceServer servidorCache;
    private MockRestServiceServer servidorPesquisa;
    private MockRestServiceServer servidorHub;

    @BeforeEach
    void configurarClientes() {
        hubOriginal = UrlConfig.URL_CONFIANCA_HUB;
        cacheOriginal = UrlConfig.URL_CONFIANCA_CACHEHOTEL;
        UrlConfig.URL_CONFIANCA_HUB = "https://hub.test/";
        UrlConfig.URL_CONFIANCA_CACHEHOTEL = "https://cache.test/";

        var autenticacao = mock(ConfAppService.class);
        var token = new ConfAppResp();
        token.setToken("token-fixture");
        when(autenticacao.token()).thenReturn(token);
        ReflectionTestUtils.setField(cliente, "confAppService", autenticacao);

        var cache = new CacheHotelCidadeAPI();
        ReflectionTestUtils.setField(cliente, "cacheHotelCidadeAPI", cache);
        servidorCache = MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(cache, "cidadeHotelDOHttp")).build();
        servidorPesquisa = MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(cliente, "pesquisaHttp")).build();
        servidorHub = MockRestServiceServer.bindTo(http).build();
    }

    @AfterEach
    void restaurarConfiguracao() {
        UrlConfig.URL_CONFIANCA_HUB = hubOriginal;
        UrlConfig.URL_CONFIANCA_CACHEHOTEL = cacheOriginal;
        servidorCache.verify();
        servidorPesquisa.verify();
        servidorHub.verify();
    }

    @ParameterizedTest
    @CsvSource({"2851556,35826,6574", "3850858,31926,1242"})
    void enviaCodigoDoBancoAoHotelDO(String codigoCidade, int idCidade, String codigoHotelDO) {
        servidorCache.expect(requestTo(CACHE + codigoCidade + "&idCidade=" + idCidade))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer token-fixture"))
                .andRespond(withSuccess("{\"codgHoteldo\":\"" + codigoHotelDO + "\"}", MediaType.APPLICATION_JSON));
        servidorPesquisa.expect(requestTo(HUB + "/rapida/HotelDO"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.codgCidade").value(codigoCidade))
                .andExpect(jsonPath("$.codgCidadeHotelDO").value(codigoHotelDO))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        cliente.pesquisar(pesquisa(codigoCidade, idCidade), "HotelDO");
    }

    @Test
    void omiteCodigoQuandoCidadeNaoEstaMapeada() {
        servidorCache.expect(requestTo(CACHE + "999")).andRespond(withStatus(HttpStatus.NO_CONTENT));
        servidorPesquisa.expect(requestTo(HUB + "/rapida/HotelDO"))
                .andExpect(jsonPath("$.codgCidadeHotelDO").doesNotExist())
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        cliente.pesquisar(pesquisa("999", null), "HotelDO");
    }

    @Test
    void ezLinkNaoConsultaCodigoHotelDO() {
        servidorPesquisa.expect(requestTo(HUB + "/rapida/EZLink"))
                .andExpect(jsonPath("$.codgCidadeHotelDO").doesNotExist())
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        cliente.pesquisar(pesquisa("3850858", 31926), "EZLink");
    }

    @Test
    void disponibilidadeCompletaContinuaSeCacheDeCidadeEstiverIndisponivel() {
        servidorCache.expect(requestTo(CACHE + "3850858&idCidade=31926"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        servidorHub.expect(requestTo(HUB))
                .andExpect(jsonPath("$.codgCidadeHotelDO").doesNotExist())
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        cliente.pesquisar(pesquisa("3850858", 31926));
    }

    private HotelPesquisaModelFront pesquisa(String codigoCidade, Integer idCidade) {
        var pedido = new HotelPesquisaModelFront();
        pedido.setCodgCidade(codigoCidade);
        pedido.setCodgCidadeDb(idCidade);
        return pedido;
    }
}
