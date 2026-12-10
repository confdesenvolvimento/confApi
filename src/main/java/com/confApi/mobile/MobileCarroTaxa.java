package com.confApi.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class MobileCarroTaxa {
    record Taxa(boolean percentual, BigDecimal valor) {}
    record Opcional(BigDecimal valor) {}
    record Cotacao(BigDecimal baseComObrigatorios, BigDecimal taxa, Map<Integer, Opcional> opcionais, Instant expira) {}

    static Taxa ler(JsonNode entrada) {
        if (!entrada.isObject() || !entrada.path("valor").isNumber()) throw invalida();
        boolean percentual = switch (entrada.path("tipo").asText()) {
            case "fixa" -> false;
            case "percentual" -> true;
            default -> throw invalida();
        };
        BigDecimal valor = entrada.path("valor").decimalValue();
        if (valor.signum() <= 0 || valor.stripTrailingZeros().scale() > 2
                || valor.compareTo(BigDecimal.valueOf(percentual ? 100 : 9999)) > 0) throw invalida();
        return new Taxa(percentual, valor);
    }

    static void anotar(JsonNode retorno, Taxa taxa, String tokenPesquisa, MobileSessions.Session sessao) {
        if (!retorno.isArray()) return;
        for (JsonNode item : retorno) {
            if (!(item instanceof ObjectNode resposta) || !item.path("success").asBoolean(true) || !item.path("carro").isObject()) continue;
            JsonNode carro = item.path("carro");
            BigDecimal base = base(carro.path("valoresCarro"));
            BigDecimal valorTaxa = moeda(taxa.percentual() ? base.multiply(taxa.valor()).movePointLeft(2) : taxa.valor());
            if (base.signum() <= 0 || valorTaxa.signum() <= 0) throw invalida();
            var opcionais = new HashMap<Integer, Opcional>();
            BigDecimal total = base;
            for (JsonNode extra : carro.path("carroItems")) {
                if (extra.path("descricao").asText().isBlank()) continue;
                BigDecimal valor = extra.path("valorEquivalente").isNumber() ? extra.path("valorEquivalente").decimalValue()
                        : extra.path("valor").decimalValue();
                String tipo = extra.path("tipo").asText().toLowerCase(Locale.ROOT);
                if ("mandatory".equals(tipo)) total = total.add(valor);
                else if (!"included".equals(tipo)) {
                    int codigo = extra.path("id").asInt(extra.path("index").asInt(-1));
                    if (codigo >= 0) opcionais.put(codigo, new Opcional(valor));
                }
            }
            String token = item.path("tokenSession").asText(tokenPesquisa);
            if (token == null || token.isBlank() || token.length() > 4096) throw invalida();
            var cotacao = new Cotacao(total, valorTaxa, Map.copyOf(opcionais), Instant.now().plusSeconds(900));
            synchronized (sessao.taxasCarro) {
                sessao.taxasCarro.values().removeIf(c -> !c.expira().isAfter(Instant.now()));
                while (sessao.taxasCarro.size() >= 12) sessao.taxasCarro.remove(sessao.taxasCarro.keySet().iterator().next());
                sessao.taxasCarro.put(token, cotacao);
            }
            resposta.put("taxaExtraBrl", valorTaxa);
        }
    }

    static void validar(JsonNode pedido, MobileSessions.Session sessao) {
        JsonNode taxaInformada = pedido.path("valorTaxaExtraBrl");
        if (pedido.hasNonNull("valorTaxaExtraBrl") && !taxaInformada.isNumber()) throw invalida();
        BigDecimal declarada = taxaInformada.decimalValue();
        if (declarada.signum() < 0) throw invalida();
        JsonNode reserva = pedido.path("reservaCarro");
        Cotacao cotacao;
        synchronized (sessao.taxasCarro) { cotacao = sessao.taxasCarro.get(reserva.path("token").asText()); }
        if (cotacao == null && declarada.signum() == 0) return;
        if (cotacao == null || !cotacao.expira().isAfter(Instant.now())) {
            throw new MobileFailure(409, "COTACAO_CARRO_EXPIRADA");
        }
        if (cotacao.taxa().compareTo(declarada) != 0) throw invalida();
        var ids = new HashSet<Integer>();
        BigDecimal total = cotacao.baseComObrigatorios().add(cotacao.taxa());
        for (JsonNode extra : reserva.path("itensAdicionais")) {
            int id = extra.path("index").asInt(-1);
            int quantidade = extra.path("quantity").asInt(0);
            Opcional opcional = cotacao.opcionais().get(id);
            if (opcional == null || quantidade < 1 || quantidade > 100 || !ids.add(id)) throw invalida();
            total = total.add(opcional.valor().multiply(BigDecimal.valueOf(quantidade)));
        }
        JsonNode recebimento = pedido.path("recebimento");
        BigDecimal esperado = moeda(total);
        if (esperado.compareTo(moeda(recebimento.path("valorPagamento").decimalValue())) != 0
                || esperado.compareTo(moeda(recebimento.path("valorEntrada").decimalValue())) != 0) {
            throw new MobileFailure(409, "TOTAL_CARRO_DIVERGENTE");
        }
    }

    private static BigDecimal base(JsonNode valores) {
        for (String campo : List.of("valorTotalComTaxaEmissaoEquivalente", "valorTotalEquivalente", "totalPODEquivalente",
                "valorTotalComTaxaEmissao", "valorTotal")) {
            if (valores.path(campo).isNumber()) return valores.path(campo).decimalValue();
        }
        return BigDecimal.ZERO;
    }

    private static BigDecimal moeda(BigDecimal valor) { return valor.setScale(2, RoundingMode.HALF_UP); }
    private static MobileFailure invalida() { return new MobileFailure(400, "TAXA_EXTRA_CARRO_INVALIDA"); }
}
