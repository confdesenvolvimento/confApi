package com.confApi.chatconfianca.v2;

import com.confApi.chatgpt.dto.ChatActionDTO;
import com.confApi.chatgpt.dto.ChatAlertaTarifaIdaVoltaDTO;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Interpretação e validação da proposta. A gravação pertence ao portal autenticado. */
final class ChatAlertaTarifaIdaVolta {
    static final String CODIGO = "revisar_alerta_tarifa_ida_volta";
    private static final String SCHEMA = "chat.alerta-tarifa-ida-volta.v1";
    private static final Locale BRASIL = Locale.forLanguageTag("pt-BR");
    private static final BigDecimal MAIOR_META = new BigDecimal("99999999.99");
    private static final String VALOR = "(?:R\\$\\s*)?(?<inteiro>\\d{1,3}(?:\\.\\d{3})+|\\d{1,8})"
            + "(?<decimal>,\\d{1,2})?(?:\\s+(?<mil>mil)\\b)?(?:\\s+reais)?(?![\\d/]|[.,-]\\d)"
            + "(?!\\s+(?:adultos?|pessoas?|crian[cç]as?|dias?|noites?|parcelas?|de (?:janeiro|fevereiro|mar[cç]o|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro))\\b)";
    private static final Pattern TETO = Pattern.compile(
            "(?iu)\\b(?:at[eé]|(?:no )?m[aá]ximo(?: de)?|(?:valor|or[cç]amento|teto)\\s+(?:total\\s+)?(?:de\\s+)?|"
                    + "abaixo de|por menos de)\\s*" + VALOR);
    private static final String TRECHO = "(?<trecho>ida(?!\\s+(?:e|ou|[+/])\\s+(?:a\\s+)?(?:volta|retorno)\\b)"
            + "|(?<!\\bida\\s{1,12}(?:e|ou|[+/])\\s{1,12}(?:a\\s{1,12})?)(?:volta|retorno))\\b";
    private static final Pattern META_APOS_TRECHO = Pattern.compile(
            "(?iu)\\b" + TRECHO + "\\s*(?:[:=]\\s*|(?:por\\s+)?at[eé]\\s+|no m[aá]ximo(?: de)?\\s+|por\\s+|de\\s+|(?=R\\$))" + VALOR);
    private static final Pattern META_ANTES_TRECHO = Pattern.compile(
            "(?iu)(?<![\\p{L}\\d])(?:(?:at[eé]|no m[aá]ximo(?: de)?|meta de)\\s+|(?=(?:R\\$|\\d+[.,]\\d|\\d+\\s+(?:mil|reais)\\b)))"
                    + VALOR + "\\s+(?:na|da|no|do|para (?:a|o)|de)\\s+" + TRECHO);
    private static final String DATA_BR = "(\\d{1,2}/\\d{1,2}/\\d{4}|\\d{4}-\\d{2}-\\d{2})";
    private static final Pattern IDA = Pattern.compile(
            "\\bida\\b[^\\d]{0,40}" + DATA_BR + "(?:\\s+(?:a|ate)\\s+(?:o dia )?" + DATA_BR + ")?");
    private static final Pattern VOLTA_ATE = Pattern.compile(
            "\\b(?:volta|voltar|retorno|retornar)\\b[^\\d]{0,24}\\bate\\s+(?:(?:o )?dia )?" + DATA_BR);
    private static final DateTimeFormatter DIA_BR = DateTimeFormatter
            .ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern IATA = Pattern.compile("[A-Z]{3}");
    // Aliases de cidades reconhecidas explicitamente no texto, para o fallback sem classificador.
    private static final Map<String, String> IATAS_CIDADES = Map.of(
            "fortaleza", "FOR", "sao paulo", "SAO", "rio de janeiro", "RIO", "cuiaba", "CGB");
    private static final String CIDADE = "(" + String.join("|", IATAS_CIDADES.keySet()) + ")";
    private static final Pattern ROTA_CIDADES = Pattern.compile(
            "\\bde " + CIDADE + " para " + CIDADE + "\\b(?=$| (?:entre|em|no dia|do dia|dia|ate|voltar|voltando|retorno)\\b)");
    private static final Pattern ADULTOS = Pattern.compile("\\b([1-9])\\s+(?:adultos?|passageir[oa]s?|pessoas?)\\b");

    private ChatAlertaTarifaIdaVolta() {
    }

    static boolean pedido(String frase) {
        if (!viagemAerea(frase)) {
            return false;
        }
        String texto = ChatV2Planner.normalizar(frase);
        if (orientacaoOuRecusa(texto)) {
            return false;
        }
        boolean pesquisa = texto.matches(".*\\b(?:pesquisar|pesquise|buscar|busque|cotar|quero|preciso|procurar|procure)\\b.*");
        return desejaCriar(frase) || (pesquisa && metas(frase).informada());
    }

    static boolean desejaCriar(String frase) {
        String texto = ChatV2Planner.normalizar(frase);
        return !outroProduto(texto) && !orientacaoOuRecusa(texto)
                && (texto.matches(".*\\b(?:deixe|deixar|crie|criar|cadastre|cadastrar|configure|configurar|ative|ativar|receber|gere|gerar)\\b"
                        + ".{0,32}\\b(?:alerta|monitor)\\b.*")
                    || texto.matches(".*\\b(?:quero|solicito) (?:um |uma )?(?:alerta|monitor)\\b.*")
                    || (viagemAerea(frase) && texto.matches(".*\\b(?:monitorar|monitore|avise|avisar)\\b.*")));
    }

    static boolean referenciaViagemAnterior(String frase) {
        String texto = ChatV2Planner.normalizar(frase);
        return texto.matches("(?:quero |gostaria de |pode |posso |por favor )?"
                + "(?:(?:criar|crie|deixar|deixe|cadastrar|cadastre|configurar|configure|ativar|ative|receber|gerar|gere) )?"
                + "(?:um |uma |o |a )?(?:alerta|monitor)(?: de (?:tarifa|preco))?"
                + "(?:(?: para| de| sobre) (?:essa|esta|a mesma) (?:viagem|rota|pesquisa|passagem))?[? ]*");
    }

    static boolean viagemAerea(String frase) {
        String texto = ChatV2Planner.normalizar(frase);
        if (outroProduto(texto)) {
            return false;
        }
        return texto.matches(".*\\b(passage(?:m|ns)|voos?|tarifas?|aereo|aerea)\\b.*")
                || (texto.matches(".*\\bde\\b.+\\bpara\\b.+")
                    && texto.matches(".*\\b(ir|indo|viajar|viajo|viagem|saindo|embarcar|ida|volta|voltar|retorno|retornar)\\b.*"));
    }

    private static boolean outroProduto(String texto) {
        return texto.matches(".*\\b(hotel|hoteis|hospedagem|pacote|multitrecho|onibus|rodoviario|trem)\\b.*");
    }

    private static boolean orientacaoOuRecusa(String texto) {
        return texto.matches(".*\\b(?:como|onde)\\b.{0,30}\\b(alerta|monitor)\\b.*")
                || texto.matches(".*\\b(?:sem|dispenso|nao (?:quero|crie|cadastre|preciso de))\\b.{0,20}\\b(alerta|monitor)\\b.*");
    }

    static ChatV2Capability modalidade(String frase, ChatV2Plan anterior) {
        String texto = ChatV2Planner.normalizar(frase);
        if (texto.matches(".*\\b(?:so|somente|apenas) ida\\b.*") || texto.matches(".*\\bsem (?:a )?volta\\b.*")) {
            return ChatV2Capability.TARIFA_IDA;
        }
        if (texto.matches(".*\\b(volta|voltar|voltando|retorno|retornando|retornar)\\b.*")) {
            return ChatV2Capability.TARIFA_VOLTA;
        }
        if (anterior != null) {
            if (anterior.capability() == ChatV2Capability.TARIFA_VOLTA
                    || anterior.getParametros().keySet().stream().anyMatch(chave -> chave.startsWith("dataVolta") || "mesVolta".equals(chave))) {
                return ChatV2Capability.TARIFA_VOLTA;
            }
        }
        return ChatV2Capability.TARIFA_IDA;
    }

    static void preparar(ChatV2Plan plano, String mensagem, ChatV2Plan anterior, LocalDate hoje) {
        plano.setAlertaTarifaSolicitado(true);
        Metas informadas = metas(mensagem);
        boolean continuar = plano.isContinuar() && anterior != null && anterior.isAlertaTarifaSolicitado()
                && plano.capability() == anterior.capability();
        plano.setValorAlvoAlertaTarifa(informadas.total() == null && continuar
                ? anterior.getValorAlvoAlertaTarifa() : informadas.total());
        plano.setValorAlvoIdaAlertaTarifa(informadas.ida() == null && continuar
                ? anterior.getValorAlvoIdaAlertaTarifa() : informadas.ida());
        plano.setValorAlvoVoltaAlertaTarifa(informadas.volta() == null && continuar
                ? anterior.getValorAlvoVoltaAlertaTarifa() : informadas.volta());
        Map<String, String> parametros = plano.getParametros();
        String texto = ChatV2Planner.normalizar(mensagem);
        var cidades = ROTA_CIDADES.matcher(texto);
        if (cidades.find()) {
            parametros.putIfAbsent("origem", IATAS_CIDADES.get(cidades.group(1)));
            parametros.putIfAbsent("destino", IATAS_CIDADES.get(cidades.group(2)));
        }

        aplicarDatasExplicitas(texto, parametros);
        parametros = ChatAlertaDatasNaturais.complementar(mensagem, parametros, hoje);
        plano.setParametros(parametros);
        var quantidade = ADULTOS.matcher(texto);
        if (quantidade.find()) {
            parametros.put("adt", quantidade.group(1));
        }
        if (plano.isFiltroBagagemPendente()) {
            return;
        }
        if (texto.matches(".*\\b(criancas?|bebes?|infantil|menores)\\b.*")
                || texto.matches(".*\\b(executiva|primeira classe|premium)\\b.*")
                || parametros.containsKey("duracaoMinimaDias")
                || parametros.containsKey("duracaoMaximaDias")) {
            plano.setAlertaTarifaSolicitado(false);
            plano.setValorAlvoAlertaTarifa(null);
            plano.setValorAlvoIdaAlertaTarifa(null);
            plano.setValorAlvoVoltaAlertaTarifa(null);
            return;
        }
        if (!codigoValido(parametros.get("origem")) || !codigoValido(parametros.get("destino"))
                || parametros.get("origem").equals(parametros.get("destino"))) {
            boolean origemValida = codigoValido(parametros.get("origem"));
            boolean destinoValido = codigoValido(parametros.get("destino"));
            plano.setPergunta(origemValida && !destinoValido ? "Qual é o destino da viagem?"
                    : !origemValida && destinoValido ? "Qual é a origem da viagem?"
                    : "Quais são a origem e o destino da viagem?");
            return;
        }
        boolean idaVolta = plano.capability() == ChatV2Capability.TARIFA_VOLTA;
        if (!idaVolta) {
            parametros.keySet().removeAll(Set.of("dataVolta", "dataVoltaInicio", "dataVoltaFim", "mesVolta"));
            copiarParametro(parametros, "dataIdaInicio", "dataInicio");
            copiarParametro(parametros, "dataIdaFim", "dataFim");
            copiarParametro(parametros, "mesIda", "mes");
        }
        var ida = periodo(parametros, "Ida");
        var volta = periodo(parametros, "Volta");
        String adultos = parametros.get("adt");
        if (adultos != null && !adultos.matches("[1-9]")) {
            plano.setPergunta("Quantos adultos viajarão? Informe uma quantidade entre 1 e 9.");
            return;
        }
        if (ida.inicio() == null || ida.fim() == null) {
            plano.setPergunta("Qual é o período de ida da viagem?");
        } else if (!idaValida(ida, hoje)) {
            plano.setPergunta("Informe um período futuro de até 30 dias para a ida.");
        } else if (idaVolta && volta.fim() == null) {
            plano.setPergunta("Qual é a data limite para a volta?");
        } else if (idaVolta && !voltaValida(ida, volta)) {
            plano.setPergunta("Confira a volta. Ela precisa ocorrer depois da ida e em até 30 dias a partir do início da viagem.");
        } else {
            padronizarPeriodo(parametros, "Ida", ida);
            if (idaVolta) {
                padronizarPeriodo(parametros, "Volta", volta);
            } else {
                parametros.remove("mes");
                parametros.put("dataInicio", ida.inicio().toString());
                parametros.put("dataFim", ida.fim().toString());
            }
            plano.setPergunta(null);
        }
    }

    static ChatAlertaTarifaIdaVoltaDTO proposta(ChatV2Plan plano) {
        Map<String, String> parametros = plano.getParametros();
        int adultos = Integer.parseInt(parametros.getOrDefault("adt", "1"));
        return new ChatAlertaTarifaIdaVoltaDTO(SCHEMA,
                parametros.get("origem"), parametros.get("destino"),
                parametros.get("dataIdaInicio"), parametros.get("dataIdaFim"),
                parametros.get("dataVoltaInicio"), parametros.get("dataVoltaFim"),
                adultos, plano.getValorAlvoAlertaTarifa(), plano.getValorAlvoIdaAlertaTarifa(),
                parametros.containsKey("dataVoltaFim") ? plano.getValorAlvoVoltaAlertaTarifa() : null);
    }

    static void aplicarJanelaDeConsulta(ChatAlertaTarifaIdaVoltaDTO alerta, Map<String, Object> args) {
        if (alerta.dataVoltaFim() == null) {
            return;
        }
        LocalDate primeiraVolta = LocalDate.parse(alerta.dataIdaInicio()).plusDays(1);
        if (alerta.dataVoltaInicio() == null || LocalDate.parse(alerta.dataVoltaInicio()).isBefore(primeiraVolta)) {
            args.put("dataVoltaInicio", primeiraVolta.toString());
        }
        args.put("duracaoMinimaDias", 1);
    }

    static ChatActionDTO acao(ChatAlertaTarifaIdaVoltaDTO alerta) {
        return new ChatActionDTO(CODIGO, "Revisar alerta", "Confira as datas e o valor antes de ativar o alerta.",
                null, null, true, false, false, null, null, alerta);
    }

    static String textoDaConsulta(String texto, String status, BigDecimal melhorTotal, ChatAlertaTarifaIdaVoltaDTO alerta) {
        boolean idaVolta = alerta.dataVoltaFim() != null;
        BigDecimal referencia = !idaVolta && alerta.valorAlvoIda() != null ? alerta.valorAlvoIda() : alerta.valorAlvo();
        String resultado = switch (status) {
            case "OK" -> alerta.adultos() == 1 ? texto
                    : "O cache tem referências para 1 adulto. A confirmação de preço para "
                        + alerta.adultos() + " adultos depende de uma cotação.";
            case "ERROR" -> "A pesquisa de tarifas está indisponível agora.";
            default -> "Não encontrei no cache um itinerário para os critérios informados.";
        };
        if ("OK".equals(status) && alerta.adultos() == 1 && melhorTotal != null && referencia != null) {
            String orcamento = NumberFormat.getCurrencyInstance(BRASIL).format(referencia);
            String escopo = idaVolta ? "combinado de ida e volta" : "da ida";
            resultado += "\nO menor valor " + escopo + " no cache ficou "
                    + (melhorTotal.compareTo(referencia) <= 0 ? "dentro" : "acima") + " do orçamento de " + orcamento + ".";
        }
        String revisao = idaVolta ? "Você pode revisar os alertas e definir uma meta para cada trecho."
                : "Você pode revisar o alerta da ida.";
        return resultado + "\n" + revisao;
    }

    private static Metas metas(String mensagem) {
        StringBuilder orcamento = new StringBuilder(mensagem);
        var porTrecho = new HashMap<String, Set<BigDecimal>>();
        for (Pattern formato : List.of(META_APOS_TRECHO, META_ANTES_TRECHO)) {
            var valores = formato.matcher(mensagem);
            while (valores.find()) {
                BigDecimal meta = valorMonetario(valores);
                String trecho = "ida".equalsIgnoreCase(valores.group("trecho")) ? "ida" : "volta";
                if (meta != null) {
                    porTrecho.computeIfAbsent(trecho, key -> new HashSet<>()).add(meta);
                }
                for (int i = valores.start(); i < valores.end(); i++) {
                    orcamento.setCharAt(i, ' ');
                }
            }
        }
        var teto = TETO.matcher(orcamento);
        BigDecimal total = teto.find() ? valorMonetario(teto) : null;
        return new Metas(teto.find() ? null : total,
                valorUnico(porTrecho.get("ida")), valorUnico(porTrecho.get("volta")));
    }

    private static BigDecimal valorUnico(Set<BigDecimal> valores) {
        return valores != null && valores.size() == 1 ? valores.iterator().next() : null;
    }

    private static BigDecimal valorMonetario(Matcher valor) {
        String decimal = valor.group("decimal");
        BigDecimal numero = new BigDecimal(valor.group("inteiro").replace(".", "")
                + (decimal == null ? "" : decimal.replace(',', '.')));
        if (valor.group("mil") != null) {
            numero = numero.movePointRight(3);
        }
        if (numero.signum() <= 0 || numero.compareTo(MAIOR_META) > 0) {
            return null;
        }
        return numero.setScale(2, RoundingMode.UNNECESSARY);
    }

    private static void copiarParametro(Map<String, String> parametros, String destino, String origem) {
        String valor = parametros.get(origem);
        if (valor != null) {
            parametros.putIfAbsent(destino, valor);
        }
    }

    private static boolean codigoValido(String valor) {
        return valor != null && IATA.matcher(valor).matches();
    }

    private static void aplicarDatasExplicitas(String texto, Map<String, String> parametros) {
        var ida = IDA.matcher(texto);
        if (ida.find()) {
            LocalDate inicio = lerData(ida.group(1));
            LocalDate fim = ida.group(2) == null ? inicio : lerData(ida.group(2));
            if (inicio != null && fim != null) {
                padronizarPeriodo(parametros, "Ida", new Periodo(inicio, fim));
            }
        }
        var volta = VOLTA_ATE.matcher(texto);
        if (volta.find()) {
            LocalDate fim = lerData(volta.group(1));
            if (fim != null) {
                padronizarPeriodo(parametros, "Volta", new Periodo(null, fim));
            }
        }
    }

    private static Periodo periodo(Map<String, String> parametros, String trecho) {
        LocalDate exata = lerData(parametros.get("data" + trecho));
        if (exata != null) {
            return new Periodo(exata, exata);
        }
        String mes = parametros.get("mes" + trecho);
        if (mes != null) {
            try {
                YearMonth periodo = YearMonth.parse(mes);
                return new Periodo(periodo.atDay(1), periodo.atEndOfMonth());
            } catch (DateTimeParseException invalida) {
                return new Periodo(null, null);
            }
        }
        return new Periodo(lerData(parametros.get("data" + trecho + "Inicio")),
                lerData(parametros.get("data" + trecho + "Fim")));
    }

    private static void padronizarPeriodo(Map<String, String> parametros, String trecho, Periodo periodo) {
        parametros.remove("data" + trecho);
        parametros.remove("mes" + trecho);
        parametros.remove("data" + trecho + "Inicio");
        if (periodo.inicio() != null) {
            parametros.put("data" + trecho + "Inicio", periodo.inicio().toString());
        }
        parametros.put("data" + trecho + "Fim", periodo.fim().toString());
    }

    private static LocalDate lerData(String valor) {
        if (valor == null) {
            return null;
        }
        try {
            return LocalDate.parse(valor, valor.contains("/") ? DIA_BR : DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeParseException invalida) {
            return null;
        }
    }

    private static boolean idaValida(Periodo ida, LocalDate hoje) {
        return !ida.inicio().isBefore(hoje) && !ida.fim().isBefore(ida.inicio())
                && ChronoUnit.DAYS.between(ida.inicio(), ida.fim()) <= 30;
    }

    private static boolean voltaValida(Periodo ida, Periodo volta) {
        LocalDate inicioVolta = volta.inicio() == null ? ida.inicio().plusDays(1) : volta.inicio();
        return !volta.fim().isBefore(inicioVolta) && volta.fim().isAfter(ida.inicio())
                && ChronoUnit.DAYS.between(ida.inicio(), volta.fim()) <= 30;
    }

    private record Metas(BigDecimal total, BigDecimal ida, BigDecimal volta) {
        boolean informada() {
            return total != null || ida != null || volta != null;
        }
    }

    private record Periodo(LocalDate inicio, LocalDate fim) {
    }
}
