package com.confApi.aereo;

import com.confApi.aereo.dto.ConsultarLocalizadorResponse;
import com.confApi.confApp.*;
import com.confApi.config.UrlConfig;
import com.confApi.db.confManager.usuario.Usuario;
import com.confApi.endPoints.usuario.UsuarioApi;
import com.confApi.hub.aereo.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** Fluxo HTTP simulado: nenhuma emissão ou gravação real é realizada. */
class AereoEmissaoBilhetePersistenciaTest {
    private final String hubOriginal = UrlConfig.URL_CONFIANCA_HUB;
    private final String managerOriginal = UrlConfig.URL_CONFIANCA_MANAGER;
    private AereoClientV2 client;
    private MockRestServiceServer server;
    private ReservaAereoModel entrada;
    private String retornoEmissao = "{}";
    private boolean erroHttp;
    private static final String BASE = "http://fixture/manager/";
    private static final String BILHETE = "{\"codgBilhete\":91,\"numrBilhete\":\"999-0000000001\",\"status\":1,\"dataCancelamento\":null}";

    @BeforeEach void setup() {
        UrlConfig.URL_CONFIANCA_HUB = "http://fixture/hub/";
        UrlConfig.URL_CONFIANCA_MANAGER = BASE;
        RestTemplate rest = new RestTemplate();
        server = MockRestServiceServer.bindTo(rest).build();
        client = new AereoClientV2(rest);
        ConfAppService auth = mock(ConfAppService.class);
        ConfAppResp token = new ConfAppResp(); token.setToken("fixture");
        when(auth.token()).thenReturn(token);
        ReflectionTestUtils.setField(client,"confAppService",auth);
        UsuarioApi usuarios = mock(UsuarioApi.class);
        Usuario usuario = new Usuario(); usuario.setCodgUsuario(42);
        when(usuarios.consultaUsuarioByLogin(anyString())).thenReturn(usuario);
        ReflectionTestUtils.setField(client,"usuarioApi",usuarios);
        entrada = new ReservaAereoModel(); entrada.setCodgReservaAereoDB(77L);
        entrada.setLocalizador("ABC123"); entrada.setSistema("Wooba"); entrada.setUsuarioCriacao("fixture");
        entrada.setUsuarioCriacao2(usuario);
        entrada.setStatusReserva("Emitida");
        var agencia = new com.confApi.db.confManager.agencia.dto.Agencia(99);
        agencia.setCodgUnidade(new com.confApi.db.confManager.unidade.dto.Unidade(7)); entrada.setAgencia(agencia);
        PassageiroModel pax = new PassageiroModel(); pax.setCodgPassageiroDb(88);
        pax.setNome("PASSAGEIRO"); pax.setSobrenome("TESTE");
        BilheteModel bilhete = new BilheteModel(); bilhete.setNumeroBilhete("999-0000000001");
        bilhete.setStatus(1); bilhete.setDataEmissao(new Date(1794316541000L));
        pax.setBilhetes(List.of(bilhete)); entrada.setPassageiros(List.of(pax));
        AereoService conversor = mock(AereoService.class);
        var passageirosEmitidos = entrada.getPassageiros();
        when(conversor.convertToReservaAereoModel(any(ConsultarLocalizadorResponse.class),eq(entrada),eq(true))).thenAnswer(call -> {
            entrada.setStatusReserva("Emitida"); entrada.setPassageiros(passageirosEmitidos); return entrada;
        });
        ReflectionTestUtils.setField(client,"aereoService",conversor);
    }

    @AfterEach void restore() { UrlConfig.URL_CONFIANCA_HUB=hubOriginal; UrlConfig.URL_CONFIANCA_MANAGER=managerOriginal; }

    @Test void confirmaGravacaoDoBilheteAntesDeMarcarComoEmitida() {
        iniciar(1, "[]"); gravar(HttpStatus.CREATED);
        confirmarCompleta();
        assertNull(client.emitir(entrada,false).getMsg()); server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 30, 35})
    void normalizaCartaoWoobaDoAppNoHubENoRecebimento(int codigoEnviado) throws Exception {
        preencherCartaoDoApp(codigoEnviado);
        server.expect(requestTo("http://fixture/hub/api/aereo/emitir"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.formaDePagamento").value(2))
                .andExpect(jsonPath("$.bandeiraCartao").value("VI"))
                .andExpect(jsonPath("$.numeroCartao").value("4111111111111111"))
                .andExpect(jsonPath("$.parcelas").value(2))
                .andRespond(withSuccess(retornoEmissao, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://fixture/hub/api/aereo/consultar"))
                .andRespond(withSuccess("{\"reservas\":[{\"localizador\":\"ABC123\"}]}", MediaType.APPLICATION_JSON));

        String bilhetes = "[" + BILHETE + "]";
        releitura(reservaJson(1, bilhetes));
        releitura(reservaJson(1, bilhetes));
        marcarEmitida();
        releitura(reservaJson(3, bilhetes));
        server.expect(requestTo(BASE + "notificacao?tipo=Exclusivo"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "recebimento/Wooba?autorizacao=false"))
                .andExpect(jsonPath("$.codgFormaPagto.codgFormaPagto").value(2))
                .andRespond(withSuccess());

        assertNull(client.emitir(entrada, false).getMsg());
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 70})
    void preservaFormaSemDadosDeCartao(int codigoEnviado) {
        entrada.setFormaPagamentoSelecionada(new FormaPagamentoModel(codigoEnviado));
        entrada.setRecebimento(new RecebimentoModel());
        entrada.getRecebimento().setCartaoSelecionado(new CartaoModel());
        conferirFormaSemConfirmarEmissao(codigoEnviado, false);
    }

    @Test
    void preservaContratoDaEmissaoPorLink() throws Exception {
        preencherCartaoDoApp(35);
        conferirFormaSemConfirmarEmissao(35, true);
    }

    private void preencherCartaoDoApp(int codigoEnviado) throws Exception {
        new com.fasterxml.jackson.databind.ObjectMapper().readerForUpdating(entrada).readValue("""
                {"formaPagamentoSelecionada":{"codgFormaPagto":%1$d},
                 "recebimento":{"codgFormaPagamento":%1$d,"formaDePagamento":{"codgFormaPagto":%1$d},
                   "cartaoSelecionado":{"siglaBandeira":"VI","numeroCartao":"4111111111111111",
                     "codgSegurancaCartao":"123","titularBandeira":"TITULAR TESTE","validadeCartao":"04/28",
                     "quantidadeParcelas":"2","parcelasCartao":[{"numeroDaParcela":2}],
                     "parcelaSelecionada":{"numeroDaParcela":2}},
                   "valorPagamento":100,"statusRecebimento":1}}
                """.formatted(codigoEnviado));
    }

    private void conferirFormaSemConfirmarEmissao(int codigoEsperado, boolean link) {
        server.expect(requestTo("http://fixture/hub/api/aereo/emitir"))
                .andExpect(jsonPath("$.formaDePagamento").value(codigoEsperado))
                .andRespond(withSuccess(retornoEmissao, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://fixture/hub/api/aereo/consultar"))
                .andRespond(withSuccess("{\"reservas\":[]}", MediaType.APPLICATION_JSON));

        assertNotNull(client.emitir(entrada, link).getMsg());
        server.verify();
    }


    @Test void naoNotificaQuandoManagerNaoConfirmouStatusEmitida() {
        iniciar(1, "[]");
        gravar(HttpStatus.CREATED);
        String bilhetes = "[" + BILHETE + "]";
        releitura(reservaJson(1, bilhetes));
        marcarEmitida();
        releitura(reservaJson(1, bilhetes));
        assertTrue(client.emitir(entrada, false).getMsg().contains("estado emitido"));
        server.verify();
    }

    @Test void naoGravaBilhetesDeReservaCancelada() {
        iniciar(2, "[]");
        assertTrue(client.emitir(entrada, false).getMsg().contains("mesma reserva"));
        server.verify();
    }
    @Test void falhaAoGravarBilheteNaoViraSucesso() {
        iniciar(1,"[]"); gravar(HttpStatus.INTERNAL_SERVER_ERROR);
        assertTrue(client.emitir(entrada,false).getMsg().contains("gravação dos bilhetes")); server.verify();
    }

    @Test void resposta201SemBilheteNaReleituraNaoViraSucesso() {
        iniciar(1,"[]"); gravar(HttpStatus.CREATED); releitura(reservaJson(1,"[]"));
        assertTrue(client.emitir(entrada,false).getMsg().contains("gravação dos bilhetes")); server.verify();
    }

    @ParameterizedTest @ValueSource(strings={"cancelado","outraReserva","outroPassageiro","outroBilhete"})
    void releituraExigeBilheteAtivoNaMesmaReservaEPassageiro(String caso) {
        iniciar(1,"[]"); gravar(HttpStatus.CREATED);
        String confirmada=reservaJson(1,"["+BILHETE+"]");
        confirmada=switch(caso) {
            case "cancelado" -> confirmada.replace("\"dataCancelamento\":null","\"dataCancelamento\":1794316541000");
            case "outraReserva" -> confirmada.replace("\"codgReservaAereo\":77","\"codgReservaAereo\":78");
            case "outroPassageiro" -> confirmada.replace("\"codgPassageiro\":88","\"codgPassageiro\":89").replace("PASSAGEIRO","OUTRO");
            default -> confirmada.replace("999-0000000001","999-0000000002");
        };
        releitura(confirmada);
        assertTrue(client.emitir(entrada,false).getMsg().contains("gravação dos bilhetes")); server.verify();
    }

    @Test void bilheteJaPersistidoNaoEhInseridoOutraVez() {
        iniciar(1,"["+BILHETE+"]"); confirmarCompleta();
        assertNull(client.emitir(entrada,false).getMsg()); server.verify();
    }

    @Test void passageiroSemVinculoNaoEhIgnorado() {
        iniciar(1,"[]"); entrada.getPassageiros().get(0).setCodgPassageiroDb(89);
        entrada.getPassageiros().get(0).setNome("OUTRO");
        assertTrue(client.emitir(entrada,false).getMsg().contains("passageiro")); server.verify();
    }

    @Test void erroNoRetornoComBilhetesConfirmadosAtualizaBancoSemReemitir() {
        retornoEmissao="{\"exception\":{\"message\":\"Retorno inconclusivo\"}}";
        iniciar(1,"[]"); gravar(HttpStatus.CREATED); confirmarCompleta();
        assertNull(client.emitir(entrada,false).getMsg()); server.verify();
    }
    @Test void erroHttpComBilhetesConfirmadosAtualizaBancoSemReemitir() {
        erroHttp=true;
        iniciar(1,"[]"); gravar(HttpStatus.CREATED); confirmarCompleta();
        assertNull(client.emitir(entrada,false).getMsg()); server.verify();
    }
    @ParameterizedTest @ValueSource(strings={"[]","[{\"localizador\":\"OUTRO1\"}]"})
    void consultaVaziaOuDivergenteNaoGravaBancoNemUsaBilhetesDoPedido(String reservas) {
        server.expect(requestTo("http://fixture/hub/api/aereo/emitir")).andRespond(withSuccess("{\"exception\":{\"message\":\"SSR FOID\"}}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://fixture/hub/api/aereo/consultar")).andRespond(withSuccess("{\"reservas\":"+reservas+"}",MediaType.APPLICATION_JSON));
        assertEquals("SSR FOID",client.emitir(entrada,false).getMsg());server.verify();
    }

    @ParameterizedTest @NullSource @ValueSource(ints={0,-1})
    void chaveInternaInvalidaBloqueiaEmissaoEConsultaMesmoComBackOffice(Integer codigoInterno) {
        entrada.getAgencia().setCodgAgencia(codigoInterno);
        entrada.getAgencia().setCodgSistemaBackOffice("333");

        assertTrue(client.emitir(entrada, false).getMsg().contains("Código interno da agência"));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"completa", "idsFornecedor", "semBilhete", "passageiroOmitido", "homonimoAmbiguo", "bilheteRepetido"})
    void confereDoisPassageirosDaReservaAntesDeFinalizar(String cenario) throws Exception {
        ReflectionTestUtils.setField(client, "aereoService", new AereoService());
        var documentos = new com.fasterxml.jackson.databind.ObjectMapper().readValue("""
                {"documentosPassageiros":[
                  {"idPassageiro":"7","nome":"PASSAGEIRO","sobrenome":"TESTE","documento":{"tipo":1,"numero":"01234567890"}},
                  {"idPassageiro":"8","nome":"PASSAGEIRO","sobrenome":"TESTE","documento":{"tipo":1,"numero":"11122233344"}}
                ]}
                """, ReservaAereoModel.class);
        entrada.setDocumentosPassageiros(documentos.getDocumentosPassageiros());

        server.expect(requestTo("http://fixture/hub/api/aereo/emitir"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.agencia.codgAgenciaInterno").value(99))
                .andExpect(jsonPath("$.documentosPassageiros[0].idPassageiro").value("7"))
                .andExpect(jsonPath("$.documentosPassageiros[1].idPassageiro").value("8"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        boolean usaIds = "idsFornecedor".equals(cenario);
        boolean semNomesDoMeio = usaIds || "homonimoAmbiguo".equals(cenario);
        boolean completa = usaIds || "completa".equals(cenario);
        String meio1 = semNomesDoMeio ? "" : "ALFA";
        String meio2 = semNomesDoMeio ? "" : "BETA";
        String p1 = passageiroDoFornecedor(meio1, usaIds ? "1" : "", "999-0000000001");
        String p2 = passageiroDoFornecedor(meio2, usaIds ? "2" : "", switch (cenario) {
            case "semBilhete" -> null;
            case "bilheteRepetido" -> "9990000000001";
            default -> "999-0000000002";
        });
        String passageiros = "passageiroOmitido".equals(cenario) ? p1 : p2 + "," + p1;
        server.expect(requestTo("http://fixture/hub/api/aereo/consultar"))
                .andExpect(jsonPath("$.agencia.codgAgenciaInterno").value(99))
                .andRespond(withSuccess("""
                        {"reservas":[{"localizador":"ABC123","status":"Emitida","sistema":"Wooba",
                          "valorReserva":{"valorBase":{"total":200}},"passageiros":[%s]}]}
                        """.formatted(passageiros), MediaType.APPLICATION_JSON));
        releitura(reservaDoisPassageiros(1, "[]", "[]"));
        if (completa) {
            gravar(89, "999-0000000002", HttpStatus.CREATED);
            gravar(HttpStatus.CREATED);
            String segundo = BILHETE.replace("0000000001", "0000000002").replace(":91", ":92");
            releitura(reservaDoisPassageiros(1, "[" + BILHETE + "]", "[" + segundo + "]"));
            marcarEmitida();
            releitura(reservaDoisPassageiros(3, "[" + BILHETE + "]", "[" + segundo + "]"));
            concluir();
        }

        var resultado = client.emitir(entrada, false);
        if (completa) {
            assertNull(resultado.getMsg());
            assertEquals(List.of(89, 88), resultado.getPassageiros().stream().map(PassageiroModel::getCodgPassageiroDb).toList());
        } else {
            assertTrue(resultado.getMsg().contains("todos os passageiros"));
        }
        server.verify();
    }

    private String passageiroDoFornecedor(String meio, String id, String bilhete) {
        return """
                {"nome":"PASSAGEIRO","nomeDoMeio":"%s","sobrenome":"TESTE","idPassageiro":"%s","bilhetes":[%s]}
                """.formatted(meio, id, bilhete == null ? "" : """
                {"numero":"%s","status":"Ativa"}
                """.formatted(bilhete));
    }

    private String reservaDoisPassageiros(int status, String bilhetes1, String bilhetes2) {
        return """
                {"codgReservaAereo":77,"localizador":"ABC123","status":%d,
                 "codgUsuarioCriacao":{"codgUsuario":42,"loginUsuario":"fixture"},
                 "passageiros":[
                   {"codgPassageiro":88,"nomePassageiro":"PASSAGEIRO","meioNomePassageiro":"ALFA","sobrenomePassageiro":"TESTE","idPassageiroCia":"1","bilhetes":%s},
                   {"codgPassageiro":89,"nomePassageiro":"PASSAGEIRO","meioNomePassageiro":"BETA","sobrenomePassageiro":"TESTE","idPassageiroCia":"2","bilhetes":%s}
                 ]}
                """.formatted(status, bilhetes1, bilhetes2);
    }

    private void marcarEmitida() {
        server.expect(requestTo(BASE + "reservaAereo/emitir/77")).andExpect(method(HttpMethod.PUT)).andRespond(withSuccess());
    }

    private void confirmarCompleta() {
        String bilhetes = "[" + BILHETE + "]";
        releitura(reservaJson(1, bilhetes));
        marcarEmitida();
        releitura(reservaJson(3, bilhetes));
        concluir();
    }

    private void iniciar(int status,String bilhetes) {
        server.expect(requestTo("http://fixture/hub/api/aereo/emitir"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.agencia.codgAgenciaInterno").value(99))
            .andExpect(jsonPath("$.agencia.codgAgencia").value("99"))
            .andRespond(erroHttp ? withStatus(HttpStatus.INTERNAL_SERVER_ERROR) : withSuccess(retornoEmissao,MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://fixture/hub/api/aereo/consultar"))
            .andExpect(jsonPath("$.agencia.codgAgenciaInterno").value(99))
            .andRespond(withSuccess("{\"reservas\":[{\"localizador\":\"ABC123\"}]}",MediaType.APPLICATION_JSON));
        releitura(reservaJson(status,bilhetes));
    }
    private String reservaJson(int status,String bilhetes) {
        return "{\"codgReservaAereo\":77,\"localizador\":\"ABC123\",\"status\":"+status
            +",\"passageiros\":[{\"codgPassageiro\":88,\"nomePassageiro\":\"PASSAGEIRO\",\"sobrenomePassageiro\":\"TESTE\",\"bilhetes\":"+bilhetes+"}]}";
    }
    private void gravar(HttpStatus status) {
        gravar(88, "999-0000000001", status);
    }

    private void gravar(int codgPassageiro, String numero, HttpStatus status) {
        server.expect(requestTo(BASE+"bilheteAereo")).andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.codgPassageiro.codgPassageiro").value(codgPassageiro))
            .andExpect(jsonPath("$.numrBilhete").value(numero))
            .andExpect(jsonPath("$.status").value(1)).andRespond(withStatus(status));
    }
    private void releitura(String json) {
        server.expect(requestTo(BASE+"reservaAereo/localizador/ABC123"))
            .andExpect(method(HttpMethod.GET)).andRespond(withSuccess(json,MediaType.APPLICATION_JSON));
    }
    private void concluir() {
        server.expect(requestTo(BASE+"notificacao?tipo=Exclusivo")).andRespond(withSuccess("[]",MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE+"recebimento/Wooba?autorizacao=false")).andRespond(withSuccess());
    }
}
