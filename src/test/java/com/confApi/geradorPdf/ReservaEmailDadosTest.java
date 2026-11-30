package com.confApi.geradorPdf;

import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.endPoints.reservaAereo.ReservaAereoResponse;
import com.confApi.geradorPdf.aereo.ReservaAereoModelPDF;
import com.confApi.geradorPdf.aereo.EnvioReservaAereoPDF;
import com.confApi.geradorPdf.aereo.GeradorAereoPDFModel;
import com.confApi.geradorPdf.aereo.PlanoViagemReservaAereoPDF;
import com.confApi.db.confManager.usuario.dto.UsuarioConfDto;
import com.confApi.hub.aereo.ConsultarLocalizadorResponseHub;
import com.confApi.hub.aereo.ReservaAereoModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.TimeZone;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ReservaEmailDadosTest {
    private final ObjectMapper mapper = new ObjectMapper();

    private ConsultarLocalizadorResponseHub hub() throws Exception {
        return mapper.readValue("""
            {"reservas":[{"localizador":"TESTE1","status":"Ativa",
              "dataCriacao":"2026-11-24T12:00:00Z","prazoEmissao":"2026-11-24T23:59:00Z",
              "passageiros":[{"nome":"TESTE","sobrenome":"PASSAGEIRO","faixaEtaria":"ADT",
                              "nascimento":"1956-05-30T00:00:00Z"}],
              "valorReserva":{"valorBase":{"tarifa":2247.93,"taxaEmbarque":34.55,
                              "taxaDU":224.79,"total":2507.27}}}]}
            """, ConsultarLocalizadorResponseHub.class);
    }

    private ReservaAereo db(String passageiros) throws Exception {
        return mapper.readValue("""
            {"codgReservaAereo":77,"localizador":"TESTE1",
             "codgCompanhiaAerea":{"codgCompanhiaAerea":1,"iataCia":"LA"},
             "codgUsuarioCriacao":{"codgUsuario":9,"loginUsuario":"operador"},
             "codgAgencia":{"codgAgencia":42,"nomeAgencia":"Agencia Teste",
                            "logomarca":"https://cdn.portaldoagente.com.br/Logomarcas/teste.png"},
             "passageiros":%s}
            """.formatted(passageiros), ReservaAereo.class);
    }

    private String passageiro() {
        return """
            [{"codgPassageiro":1,"nomePassageiro":"TESTE","sobrenomePassageiro":"PASSAGEIRO",
              "tipoPassageiro":1,"dataNascimento":"1956-05-30",
              "reservaValores":[{"valorTarifa":2247.93,"valorTarifaNet":2247.93,
                 "valorTaxaEmbarque":34.55,"valorDu":224.79}]}]
            """;
    }

    @Test
    void naoSomaHubManagerENetNaMesmaReserva() throws Exception {
        var response = new ReservaAereoResponse(hub(), db(passageiro()));
        var pdf = new ReservaAereoModelPDF(new ReservaAereoModel(response));
        assertEquals(2247.93, pdf.getTarifaGeral(), .001);
        assertEquals(34.55, pdf.getTaxaEmbarqueGeral(), .001);
        assertEquals(224.79, pdf.getTaxaDUGeral(), .001);
        assertEquals(2507.27, pdf.getValorTotalReserva(), .001);
        assertEquals(2247.93, response.getTarifaNetGeral(), .001);
        assertEquals(2507.27, pdf.getPassageiros().get(0).getValores().get(0).getTotalGeral(), .001);
        assertEquals("https://cdn.portaldoagente.com.br/Logomarcas/teste.png", pdf.getAgencia().getLogomarca());
    }

    @Test
    void enviaDadosCorrigidosNoContratoExistenteDoServicoDeEmail() throws Exception {
        var reserva = new ReservaAereoModel(new ReservaAereoResponse(hub(), db(passageiro())));
        var plano = new PlanoViagemReservaAereoPDF();
        plano.setAssunto("Reserva Aérea Criada - TESTE1");
        plano.setEmailPara("teste@example.test");
        var envio = new EnvioReservaAereoPDF(new GeradorAereoPDFModel(reserva, new UsuarioConfDto(), plano));
        var json = mapper.valueToTree(envio);
        var dados = json.path("reservaAereoModelPDF");
        assertEquals("30/05/1956", dados.path("passageiros").get(0).path("nascimento").asText());
        assertEquals("https://cdn.portaldoagente.com.br/Logomarcas/teste.png", dados.path("agencia").path("logomarca").asText());
        assertEquals(2507.27, dados.path("valorTotalReserva").asDouble(), .001);
        assertEquals(2247.93, dados.path("tarifaGeral").asDouble(), .001);
        assertEquals(3, json.size());
        // Amostra sintética para conferir compatibilidade com o template original.
        Files.createDirectories(Path.of("target", "preview"));
        mapper.writeValue(Path.of("target", "preview", "reserva-email.json").toFile(), envio);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UTC", "America/Sao_Paulo", "America/Cuiaba", "Pacific/Honolulu"})
    void formataNascimentoSemMudarODiaConformeFusoDoServidor(String fuso) throws Exception {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(fuso));
            var pdf = new ReservaAereoModelPDF(new ReservaAereoModel(new ReservaAereoResponse(hub(), db(passageiro()))));
            assertEquals("30/05/1956", pdf.getPassageiros().get(0).getNascimento());
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void incluiTodasAsTaxasETodosOsRegistrosSemSomarCustoNet() throws Exception {
        var response = new ReservaAereoResponse(hub(), db("""
            [{"nomePassageiro":"TESTE","sobrenomePassageiro":"PASSAGEIRO","tipoPassageiro":1,
              "reservaValores":[{"valorTarifa":100,"valorTarifaNet":90,"valorDu":10,
                "valorTaxaEmbarque":20,"valorRav":5,"valorRc":3,"valorTaxaCombustivel":7,"valorAssento":15},
                {"valorTarifa":50,"valorTarifaNet":40}]},
             {"nomePassageiro":"BEBE","sobrenomePassageiro":"PASSAGEIRO","tipoPassageiro":3,
              "reservaValores":[{"valorTarifa":0,"valorTaxaEmbarque":2}]}]
            """));
        assertEquals(212, response.getValorTotalReserva(), .001);
        assertEquals(150, response.getTarifaGeral(), .001);
        assertEquals(22, response.getTaxaEmbarqueGeral(), .001);
        assertEquals(15, response.getTaxaAssento(), .001);
        assertEquals(2, response.getPassageiros().get(0).getValores().size());
        assertEquals("INF", response.getPassageiros().get(1).getFaixaEtaria());
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "null", "[{\"nomePassageiro\":\"TESTE\",\"reservaValores\":[]}]"})
    void mantemResumoHubQuandoManagerNaoTemValores(String passageiros) throws Exception {
        var response = new ReservaAereoResponse(hub(), db(passageiros));
        assertEquals(2507.27, response.getValorTotalReserva(), .001);
        assertEquals(2247.93, response.getTarifaGeral(), .001);
    }

    @Test
    void usaPassageirosValoresENascimentoDoManagerSemPassageirosNoHub() throws Exception {
        var hub = hub();
        hub.getReservas().get(0).setPassageiros(null);
        var response = new ReservaAereoResponse(hub, db(passageiro()));
        assertEquals(2507.27, response.getValorTotalReserva(), .001);
        assertEquals("30/05/1956", response.getPassageiros().get(0).getNascimento());
    }

    @Test
    void aceitaNascimentoAusenteEValoresZeroDoManager() throws Exception {
        var hub = hub();
        hub.getReservas().get(0).getPassageiros().get(0).setNascimento(null);
        var response = new ReservaAereoResponse(hub, db("""
            [{"nomePassageiro":"TESTE","sobrenomePassageiro":"PASSAGEIRO",
              "reservaValores":[{"valorTarifa":0}]}]
            """));
        assertNull(response.getPassageiros().get(0).getNascimento());
        assertEquals(0, response.getValorTotalReserva(), .001);
    }
}
