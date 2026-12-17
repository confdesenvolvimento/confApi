package com.confApi.chatconfianca.v2;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/** Extrai janelas com mês escrito por extenso e resolve o ano pela data da conversa. */
final class ChatAlertaDatasNaturais {
    private static final List<String> MESES = List.of("janeiro", "fevereiro", "marco", "abril", "maio", "junho",
            "julho", "agosto", "setembro", "outubro", "novembro", "dezembro");
    private static final String DIA = "(?:dia )?(\\d{1,2})";
    private static final String MES_E_ANO = " de (" + String.join("|", MESES) + ")(?: de (\\d{4}))?\\b";
    private static final String DATA = DIA + MES_E_ANO;
    private static final Pattern JANELA = Pattern.compile(
            "\\b(?:entre |de )" + DIA + "(?:" + MES_E_ANO + ")? (?:e|a|ate) " + DATA);
    private static final Pattern DIA_IDA = Pattern.compile("\\b(?:em |no dia |dia )" + DATA);
    private static final Pattern MARCA_VOLTA = Pattern.compile(
            "(?<!ida e )\\b(?:volta|voltar|voltando|retorno|retornar|retornando)\\b");
    private static final Pattern LIMITE_VOLTA = Pattern.compile("^(?: ate | no maximo (?:ate )?)" + DATA);
    private static final Pattern DIA_VOLTA = Pattern.compile("^ (?:em |no dia |para )?" + DATA);

    private ChatAlertaDatasNaturais() {
    }

    static Map<String, String> complementar(String mensagem, Map<String, String> argumentos, LocalDate hoje) {
        var dados = new LinkedHashMap<>(argumentos);
        String texto = ChatV2Planner.normalizar(mensagem).replaceAll("\\s+", " ").strip();
        var marca = MARCA_VOLTA.matcher(texto);
        int posicaoVolta = marca.find() ? marca.start() : texto.length();
        String textoIda = texto.substring(0, posicaoVolta);
        Periodo ida = janela(textoIda, hoje);
        if (ida == null) {
            var dia = DIA_IDA.matcher(textoIda);
            if (dia.find()) {
                LocalDate data = dia(dia, 1).resolver(hoje);
                if (data != null) ida = new Periodo(data, data);
            }
        }
        if (ida != null) preencher(dados, "Ida", ida);
        if (posicaoVolta == texto.length()) return dados;

        String textoVolta = texto.substring(marca.end());
        LocalDate idaInicio = ida == null ? dataIso(dados.get("dataIdaInicio")) : ida.inicio();
        if (idaInicio == null) idaInicio = dataIso(dados.get("dataIda"));
        if (idaInicio == null) idaInicio = dataIso(dados.get("dataInicio"));
        LocalDate referencia = idaInicio == null ? hoje : idaInicio.plusDays(1);
        var limite = LIMITE_VOLTA.matcher(textoVolta);
        if (limite.find()) {
            LocalDate fim = dia(limite, 1).resolver(referencia);
            if (fim != null) preencher(dados, "Volta", new Periodo(null, fim));
            return dados;
        }
        Periodo volta = janela(textoVolta, referencia);
        if (volta == null) {
            var dia = DIA_VOLTA.matcher(textoVolta);
            if (dia.find()) {
                LocalDate data = dia(dia, 1).resolver(referencia);
                if (data != null) volta = new Periodo(data, data);
            }
        }
        if (volta != null) preencher(dados, "Volta", volta);
        return dados;
    }

    private static Periodo janela(String texto, LocalDate referencia) {
        var padrao = JANELA.matcher(texto);
        if (!padrao.find()) return null;
        Dia fim = dia(padrao, 4);
        if (padrao.group(2) == null) {
            LocalDate inicio = new Dia(Integer.parseInt(padrao.group(1)), fim.mes(), fim.ano()).resolver(referencia);
            if (inicio == null) return null;
            LocalDate ultima = fim.noAno(inicio.getYear());
            return ultima == null ? null : new Periodo(inicio, ultima);
        }
        LocalDate inicio = dia(padrao, 1).resolver(referencia);
        if (inicio == null) return null;
        LocalDate ultima = fim.mes() == inicio.getMonth() && fim.ano() == null
                ? fim.noAno(inicio.getYear()) : fim.resolver(inicio);
        return ultima == null ? null : new Periodo(inicio, ultima);
    }

    private static Dia dia(MatchResult partes, int indice) {
        String ano = partes.group(indice + 2);
        return new Dia(Integer.parseInt(partes.group(indice)), Month.of(MESES.indexOf(partes.group(indice + 1)) + 1),
                ano == null ? null : Integer.valueOf(ano));
    }

    private static void preencher(Map<String, String> dados, String trecho, Periodo periodo) {
        dados.remove("mes" + trecho);
        dados.remove("data" + trecho);
        dados.remove("data" + trecho + "Inicio");
        if (periodo.inicio() != null) dados.put("data" + trecho + "Inicio", periodo.inicio().toString());
        dados.put("data" + trecho + "Fim", periodo.fim().toString());
    }

    private static LocalDate dataIso(String texto) {
        try {
            return texto == null ? null : LocalDate.parse(texto);
        } catch (DateTimeException ex) {
            return null;
        }
    }

    private record Dia(int dia, Month mes, Integer ano) {
        LocalDate resolver(LocalDate referencia) {
            if (ano != null) return noAno(ano);
            int anoReferente = referencia.getYear();
            LocalDate data = noAno(anoReferente);
            return data == null || data.isBefore(referencia) ? noAno(anoReferente + 1) : data;
        }

        LocalDate noAno(int ano) {
            var mesNoAno = YearMonth.of(ano, mes);
            return mesNoAno.isValidDay(dia) ? mesNoAno.atDay(dia) : null;
        }
    }

    private record Periodo(LocalDate inicio, LocalDate fim) { }
}
