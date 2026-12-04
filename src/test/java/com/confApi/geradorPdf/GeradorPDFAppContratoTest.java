package com.confApi.geradorPdf;

import com.confApi.db.confManager.usuario.dto.UsuarioConfDto;
import com.confApi.db.confManager.usuario.Usuario;
import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.endPoints.agencia.Agencia;
import com.confApi.endPoints.reservaAereo.ReservaAereoApi;
import com.confApi.endPoints.reservaAereo.ReservaAereoConsultarLocalizadorRequest;
import com.confApi.endPoints.reservaAereo.ReservaAereoResponse;
import com.confApi.endPoints.reservaAereo.ReservaAereoService;
import com.confApi.endPoints.usuario.UsuarioResponse;
import com.confApi.geradorPdf.aereo.*;
import com.confApi.hub.aereo.ConsultarLocalizadorResponseHub;
import com.confApi.hub.aereo.ReservaAereoModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GeradorPDFAppContratoTest {
    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json().build();

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"reservas\":[]}", "{\"reservas\":[{\"localizador\":\"OUTRO1\"}]}",
            "{\"exception\":\"INDISPONIVEL\"}"})
    void montaPdfComDadosDoManagerQuandoHubNaoConfirmaReserva(String jsonHub) throws Exception {
        var api = mock(ReservaAereoApi.class);
        var service = new ReservaAereoService();
        ReflectionTestUtils.setField(service, "reservaAereoApi", api);
        when(api.reservaAereoConsultaLocalizadorDb("ABC123")).thenReturn(reservaDoManager());
        when(api.reservaAereoConsultaLocalizadorHub(any())).thenReturn(
                mapper.readValue(jsonHub, ConsultarLocalizadorResponseHub.class));
        var usuario = new UsuarioResponse(new Usuario());
        usuario.setAgencia(new Agencia(42));
        var pedido = new GeradorAereoPDF();
        pedido.setReservaLocalizaodr("ABC123");
        pedido.setSemValores(true);

        var resposta = service.consultarLocalizadorParaEmail(
                new ReservaAereoConsultarLocalizadorRequest(pedido, new Agencia(42)), usuario);
        var plano = new PlanoViagemReservaAereoPDF(pedido);
        var envio = new EnvioReservaAereoPDF(new GeradorAereoPDFModel(new ReservaAereoModel(resposta), new UsuarioConfDto(), plano));
        var pdf = envio.getReservaAereoModelPDF();
        assertEquals("ABC123", pdf.getLocalizador());
        assertEquals("Emitida", pdf.getStatusReserva());
        assertTrue(plano.isSemValores());
        assertEquals("1110000000000", pdf.getPassageiros().get(0).getBilhetes().get(0).getNumeroBilhete());
        assertEquals(123.0, pdf.getValorTotalReserva());
        var voo = pdf.getTrechos().get(0).getVoos().get(0);
        assertEquals("MAO", voo.getOrigem().getCodigoIata());
        assertEquals("FOR", voo.getDestino().getCodigoIata());
        assertEquals("LA", voo.getCiaMandatoria().getCodigoIata());
        assertEquals("CIALA1", voo.getLocalizadorCia());
        assertEquals("4510", voo.getNumeroVoo());
        assertNotNull(voo.getDataPartida());
    }

    @Test void recusaUsarDadosDoManagerDeOutraAgenciaMesmoComCodigoNoPedido() throws Exception {
        var api = mock(ReservaAereoApi.class);
        var service = new ReservaAereoService();
        ReflectionTestUtils.setField(service, "reservaAereoApi", api);
        when(api.reservaAereoConsultaLocalizadorDb("ABC123")).thenReturn(reservaDoManager());
        when(api.reservaAereoConsultaLocalizadorHub(any())).thenReturn(new ConsultarLocalizadorResponseHub());
        var usuario = new UsuarioResponse(new Usuario());
        usuario.setAgencia(new Agencia(69));
        var pedido = new GeradorAereoPDF();
        pedido.setReservaLocalizaodr("ABC123");
        var consulta = new ReservaAereoConsultarLocalizadorRequest(pedido, new Agencia(42));

        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> service.consultarLocalizadorParaEmail(consulta, usuario)).getRawStatusCode());
    }

    private ReservaAereo reservaDoManager() throws Exception {
        return mapper.readValue("""
            {"codgReservaAereo":77,"localizador":"ABC123","status":3,
             "codgAgencia":{"codgAgencia":42},"codgUsuarioCriacao":{"codgUsuario":9},
             "codgCompanhiaAerea":{"codgCompanhiaAerea":3,"iataCia":"LA","nomeCia":"LATAM"},
             "passageiros":[{"tipoPassageiro":1,"nomePassageiro":"TESTE","sobrenomePassageiro":"PASSAGEIRO",
               "bilhetes":[{"numrBilhete":"1110000000000","status":1}],"reservaValores":[{"valorTarifa":123}]}],
             "trechos":[{"codgAeroportoOrigem":{"iataAeroporto":"MAO","nomeAeroporto":"Manaus"},
               "codgAeroportoDestino":{"iataAeroporto":"FOR","nomeAeroporto":"Fortaleza"},
               "voos":[{"numeroVoo":"4510","localizadorCia":"CIALA1",
                 "codgCompanhiaAerea":{"iataCia":"LA","nomeCia":"LATAM"},
                 "codgAeroportoOrigem":{"iataAeroporto":"MAO","nomeAeroporto":"Manaus"},
                 "codgAeroportoDestino":{"iataAeroporto":"FOR","nomeAeroporto":"Fortaleza"},
                 "dataHoraPartida":"2026-12-20T12:50:00Z","dataHoraChegada":"2026-12-20T16:20:00Z"}]}]}
            """, ReservaAereo.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"bagagens\":null,\"assentos\":null,", "\"bagagens\":[],", "\"bagagens\":[],\"assentos\":[],"})
    void montaPdfCanceladoComListasOpcionaisAusentes(String listas) throws Exception {
        var hub = mapper.readValue("""
            {"reservas":[{"localizador":"ABC123","status":"Cancelada","sistema":"Wooba",
              "passageiros":[{"nome":"TESTE","sobrenome":"PASSAGEIRO"}],
              "viagens":[{"companhia":{"codigoIata":"G3"},"origem":{"codigoIata":"GIG"},
                "destino":{"codigoIata":"SJK"},"voos":[{%s
                  "numeroVoo":"2116","ciaMandatoria":{"codigoIata":"G3"},
                  "origem":{"codigoIata":"GIG"},"destino":{"codigoIata":"SJK"}}]}]}]}
            """.formatted(listas), ConsultarLocalizadorResponseHub.class);
        var db = mapper.readValue("""
            {"codgReservaAereo":77,"localizador":"ABC123","status":2,
             "codgCompanhiaAerea":{"codgCompanhiaAerea":3,"iataCia":"G3"},
             "codgAgencia":{"codgAgencia":42,"nomeAgencia":"Agência Teste"},
             "codgUsuarioCriacao":{"codgUsuario":9,"loginUsuario":"operador"}}
            """, ReservaAereo.class);
        var reserva = new ReservaAereoModel(new ReservaAereoResponse(hub, db));
        var envio = new EnvioReservaAereoPDF(new GeradorAereoPDFModel(reserva, new UsuarioConfDto(), new PlanoViagemReservaAereoPDF()));
        var pdf = envio.getReservaAereoModelPDF();
        assertEquals("Cancelada", pdf.getStatusReserva());
        assertEquals("ABC123", pdf.getLocalizador());
        assertEquals(77L, pdf.getCodgReservaAereoDB());
        assertEquals(1, pdf.getPassageiros().size());
        var voo = pdf.getTrechos().get(0).getVoos().get(0);
        assertEquals("2116", voo.getNumeroVoo());
        assertTrue(voo.getBagagens().isEmpty());
        assertTrue(voo.getAssentos().isEmpty());
    }

    @Test
    void preservaAssuntoEMensagemDeCancelamentoDoApp() throws Exception {
        var request = mapper.readValue("""
            {"reservaLocalizaodr":"ABC123","emails":"operador@example.test;agencia@example.test",
             "semValores":false,"assunto":"Reserva Aérea Cancelada - ABC123",
             "mensagem":"A reserva aérea foi cancelada com sucesso."}
            """, GeradorAereoPDF.class);
        var plano = new PlanoViagemReservaAereoPDF(request);
        assertEquals("Reserva Aérea Cancelada - ABC123", plano.getAssunto());
        assertEquals("A reserva aérea foi cancelada com sucesso.", plano.getMensagem());
        assertEquals("operador@example.test;agencia@example.test", plano.getEmailPara());
    }

    @Test
    void mantemEnvioLegadoSemCamposOpcionais() throws Exception {
        var request = mapper.readValue("{\"reservaLocalizaodr\":\"ABC123\"}", GeradorAereoPDF.class);
        var plano = new PlanoViagemReservaAereoPDF(request);
        assertEquals("Plano de viagem - ABC123", plano.getAssunto());
        assertTrue(plano.getMensagem().contains("ABC123"));
        assertFalse(plano.isSemValores());
    }

    @Test
    void assuntoEmBrancoUsaPadraoEMantemSemValores() throws Exception {
        var request = mapper.readValue("""
            {"reservaLocalizaodr":"ABC123","assunto":" ","mensagem":" ","semValores":true}
            """, GeradorAereoPDF.class);
        var plano = new PlanoViagemReservaAereoPDF(request);
        assertEquals("Plano de viagem - ABC123", plano.getAssunto());
        assertTrue(plano.getMensagem().contains("ABC123"));
        assertTrue(plano.isSemValores());
    }
}
