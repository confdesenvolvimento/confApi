package com.confApi.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class MobileProdutosTest {
    @Test void revisoesPrivadasComprovamFormatoEProprietarioDaSessao() throws Exception {
        assertDoesNotThrow(() -> MobileRoutes.require("manager", "GET", "api/orcamento/12/materiais-hotel/4/exportacao/pdf", null));
        assertThrows(MobileFailure.class, () -> MobileRoutes.require("manager", "GET", "api/orcamento-passageiros/publico/token", null));
        var usuario = sessao();
        assertThrows(MobileFailure.class, () -> MobileUpstream.identidadeIndividual(usuario));
        usuario.managerUserToken = "credencial-individual-de-teste";
        assertEquals("credencial-individual-de-teste", MobileUpstream.identidadeIndividual(usuario).get("X-Usuario-Token"));
        var material = ler("""
            {"orcamentoId":12,"revisao":4,"cotacao":{"tituloOrcamento":"Viagem de teste","itens":[{"codgOrcamentoItem":7,"descricao":"Ida para teste"}]},
             "grupos":[{"opcoes":[{"codigo":"I01","itemId":7,"trechos":[{"tipo":"I","familias":[{"nome":"Básica","valorTotal":73.21}]}]}]}]}
            """);
        var texto = MobileOrcamentoArquivo.gerar(material, "txt");
        assertTrue(new String(texto.getBody(), StandardCharsets.UTF_8).contains("Versão 4"));
        assertTrue(texto.getHeaders().getContentDisposition().getFilename().endsWith("-v4.txt"));
        var pdf = MobileOrcamentoArquivo.gerar(material, "pdf");
        assertEquals("%PDF", new String(pdf.getBody(), 0, 4, StandardCharsets.UTF_8));
        var png = MobileOrcamentoArquivo.gerar(material, "png");
        assertEquals("PNG", new String(png.getBody(), 1, 3, StandardCharsets.UTF_8));
    }

    @Test void taxaCarroEhCalculadaSobreSelecaoDoFornecedorEConferidaNoTotal() throws Exception {
        var usuario = sessao();
        var retorno = ler("""
            [{"tokenSession":"selecao1","success":true,"carro":{
              "valoresCarro":{"valorTotalComTaxaEmissaoEquivalente":124.00},"carroItems":[
                {"id":1,"descricao":"Obrigatório","tipo":"mandatory","valor":10.25},
                {"id":7,"descricao":"Opcional","tipo":"optional","valor":10.00}]}}]
            """);
        MobileCarroTaxa.anotar(retorno, MobileCarroTaxa.ler(ler("{\"tipo\":\"percentual\",\"valor\":7.5}")), "busca1", usuario);
        assertEquals(9.30, retorno.path(0).path("taxaExtraBrl").asDouble());
        var pedido = (ObjectNode) ler("""
           {"reservaCarro":{"token":"selecao1","itensAdicionais":[{"index":7,"quantity":2}]},
            "valorTaxaExtraBrl":9.30,"recebimento":{"valorPagamento":163.55,"valorEntrada":163.55}}
           """);
        assertDoesNotThrow(() -> MobileCarroTaxa.validar(pedido, usuario));
        var semTaxa = pedido.deepCopy();
        semTaxa.remove("valorTaxaExtraBrl");
        assertEquals("TAXA_EXTRA_CARRO_INVALIDA",
                assertThrows(MobileFailure.class, () -> MobileCarroTaxa.validar(semTaxa, usuario)).code);
        assertEquals("COTACAO_CARRO_EXPIRADA", assertThrows(MobileFailure.class, () -> MobileCarroTaxa.validar(pedido, sessao())).code);
        pedido.with("recebimento").put("valorPagamento", 163.54);
        assertEquals("TOTAL_CARRO_DIVERGENTE", assertThrows(MobileFailure.class, () -> MobileCarroTaxa.validar(pedido, usuario)).code);
    }

    @Test void reservaLegadaSemTaxaAceitaAdicionaisEZeroExplicito() throws Exception {
        var usuario = sessao();
        var pedido = (ObjectNode) ler("""
            {"reservaCarro":{"token":"legada","itensAdicionais":[{"index":7,"quantity":2}]},
             "recebimento":{"valorPagamento":348.18,"valorEntrada":348.18}}
            """);
        assertDoesNotThrow(() -> MobileCarroTaxa.validar(pedido, usuario));
        pedido.putNull("valorTaxaExtraBrl");
        assertDoesNotThrow(() -> MobileCarroTaxa.validar(pedido, usuario));
        pedido.put("valorTaxaExtraBrl", 0);
        assertDoesNotThrow(() -> MobileCarroTaxa.validar(pedido, usuario));
        pedido.put("valorTaxaExtraBrl", "invalida");
        assertEquals("TAXA_EXTRA_CARRO_INVALIDA", assertThrows(MobileFailure.class, () -> MobileCarroTaxa.validar(pedido, usuario)).code);
    }

    @Test void somenteAsOperacoesRodoviariasDoAppEstaoHabilitadas() {
        for (String path : new String[]{"pesquisar", "mapadeassentos", "reservar", "sincronizar", "consultarReserva", "cancelarReserva", "plano", "preReservar", "consultarPreReserva", "pagarPreReserva"}) {
            assertDoesNotThrow(() -> MobileRoutes.require("confapi", "POST", "v1/rodoviario/" + path, null));
        }
        assertDoesNotThrow(() -> MobileRoutes.require("confapi", "GET", "v1/rodoviario/findAllReservas", null));
        assertDoesNotThrow(() -> MobileRoutes.require("confapi", "GET", "v1/rodoviario/preReservas", null));
        assertThrows(MobileFailure.class, () -> MobileRoutes.require("confapi", "POST", "v1/rodoviario/emitir", null));
        assertThrows(MobileFailure.class, () -> MobileRoutes.require("manager", "POST", "reservaRodoviario/salvarCompleta", null));
    }

    private static JsonNode ler(String json) throws Exception { return MobileUpstream.JSON.readTree(json); }
    private static MobileSessions.Session sessao() {
        return new MobileSessions.Session("usuario.teste", "dispositivo-teste", MobileUpstream.JSON.createObjectNode().put("id", 7), true);
    }
}
