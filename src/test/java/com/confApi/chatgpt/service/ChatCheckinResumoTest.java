package com.confApi.chatgpt.service;

import com.confApi.db.wooba.checkin.dto.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChatCheckinResumoTest {
    private final ZoneId zona = ZoneId.of("America/Cuiaba");
    private final ChatCheckinResumo formatter = new ChatCheckinResumo(Clock.fixed(
            LocalDateTime.of(2026, 9, 22, 0, 0).atZone(zona).toInstant(), zona));

    private CheckinRQ consulta() {
        CheckinRQ rq = new CheckinRQ("AGENCIA-SESSAO", 2);
        rq.setDataForm("22/09/2026"); rq.setDataTo("25/09/2026"); return rq;
    }
    private TrechoCheckin trecho(String data, String hora) {
        TrechoCheckin t = new TrechoCheckin();
        t.setData(data == null ? null : Date.from(LocalDate.parse(data).atStartOfDay(zona).toInstant()));
        t.setHora(hora); t.setDe("CGB"); t.setPara("GRU"); t.setCompanhia("JJ"); t.setVoo("1234"); return t;
    }
    private Checkin72Horas reserva(Integer status, TrechoCheckin... trechos) {
        Checkin72Horas r = new Checkin72Horas(); r.setStatusReserva(status); r.setLocalizadorCompanhia("ABC123");
        r.setTrechosMultiplaConexao(Arrays.asList(trechos)); r.setPassageiro("Passageiro Teste"); return r;
    }
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> itens(Map<String, Object> payload) { return (List<Map<String, Object>>) payload.get("reservaCheckInIA"); }
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> trechos(Map<String, Object> item) { return (List<Map<String, Object>>) item.get("trechosMultiplaConexao"); }

    @Test void janelaDoContratoIncluiHojeEAteTresDiasDepoisSemMesesDistantes() {
        var resultado = formatter.montar(List.of(reserva(2, trecho("2026-09-21", "23:59"),
                trecho("2026-09-22", "00:00"), trecho("2026-09-25", "23:59"),
                trecho("2026-09-26", "00:00"), trecho("2027-01-05", "10:00"))), consulta());
        var voos = trechos(itens(resultado).get(0));
        assertEquals(List.of("22/09/2026", "25/09/2026"), voos.stream().map(v -> v.get("data")).toList());
        String texto = (String) resultado.get("textoResposta");
        assertTrue(texto.contains("22/09/2026 a 25/09/2026 (inclusive)"));
        assertFalse(texto.contains("2027")); assertFalse(texto.matches("(?s).*\\b[0-9]{13}\\b.*"));
    }
    @Test void naoUsaDataDaReservaQuandoTrechosEstaoForaDaJanela() {
        Checkin72Horas r = reserva(2, trecho("2027-01-05", "10:00"));
        r.setData(trecho("2026-09-22", "10:00").getData());
        var resultado = formatter.montar(List.of(r), consulta());
        assertTrue(itens(resultado).isEmpty()); assertEquals("SEM_RESULTADO", resultado.get("statusConsulta"));
    }
    @Test void filtraCanceladasReservadasENulosMesmoComDataValida() {
        assertTrue(itens(formatter.montar(Arrays.asList(null, reserva(3, trecho("2026-09-22", "10:00")),
                reserva(1, trecho("2026-09-22", "10:00")), reserva(null, trecho("2026-09-22", "10:00"))), consulta())).isEmpty());
    }
    @Test void dataAusenteNaoVira1970OuSucessoInventado() {
        var resultado = formatter.montar(List.of(reserva(2, trecho(null, "10:00"))), consulta());
        assertTrue(itens(resultado).isEmpty());
        assertTrue(((String) resultado.get("textoResposta")).contains("sem data ou horário de trecho válido"));
        assertFalse(resultado.toString().contains("1970"));
    }
    @Test void consolidaListasEEliminaTrechoDuplicadoSemModificarObjetoDeOrigem() {
        var perto = trecho("2026-09-23", "11:00"); var longe = trecho("2027-01-05", "10:00");
        var r = reserva(2, perto, longe); r.setTrechosIda(List.of(perto));
        var resultado = formatter.montar(List.of(r), consulta());
        assertEquals(1, trechos(itens(resultado).get(0)).size()); assertEquals(2, r.getTrechosMultiplaConexao().size());
    }
    @Test void textoNaoExibeContatoInternoBilheteOuDizQueCheckinEstaAberto() {
        var r = reserva(2, trecho("2026-09-22", "10:00"));
        r.setEmail("interno@example.invalid"); r.setNumeroDoBilhete("BILHETE-INTERNO");
        r.setLinkCheckin("https://example.invalid/checkin");
        var resultado = formatter.montar(List.of(r), consulta());
        assertTrue(resultado.toString().contains("https://example.invalid/checkin"));
        assertFalse(resultado.toString().contains("interno@example.invalid"));
        assertFalse(resultado.toString().contains("BILHETE-INTERNO"));
        assertTrue(((String) resultado.get("textoResposta")).contains("nenhum check-in foi realizado"));
    }
    @Test void rejeitaLinkExecutavelEHtmlNoTexto() {
        var r = reserva(2, trecho("2026-09-22", "10:00"));
        r.setLinkCheckin("javascript:alert(1)"); r.setPassageiro("<script>alert(1)</script>");
        String texto = (String) formatter.montar(List.of(r), consulta()).get("textoResposta");
        assertFalse(texto.contains("javascript:")); assertFalse(texto.contains("<script>"));
    }
    @Test void vaziaExplicaPeriodoSemRecuperarLocalizadorDeOutraAcao() {
        var resultado = formatter.montar(null, consulta());
        assertEquals("SEM_RESULTADO", resultado.get("statusConsulta")); assertTrue(itens(resultado).isEmpty());
        assertTrue(((String) resultado.get("textoResposta")).contains("agência deste atendimento"));
    }
    @Test void ordenaPorDataSemOrdenacaoLexicograficaBrasileira() {
        CheckinRQ rq = consulta(); rq.setDataForm("29/09/2026"); rq.setDataTo("02/10/2026");
        var fimMes = new ChatCheckinResumo(Clock.fixed(LocalDate.of(2026, 9, 29).atStartOfDay(zona).toInstant(), zona));
        var resultado = fimMes.montar(List.of(reserva(2, trecho("2026-10-02", "10:00")),
                reserva(2, trecho("2026-09-29", "10:00"))), rq);
        assertEquals("29/09/2026", itens(resultado).get(0).get("data"));
    }

    @Test void regressao1951ExcluiOntemEHorarioDeHojeJaPassado() {
        var agora = new ChatCheckinResumo(Clock.fixed(LocalDateTime.of(2026, 10, 24, 10, 30)
                .atZone(zona).toInstant(), zona));
        var rq = agora.consultaProximos("AGENCIA-SESSAO");
        var resultado = agora.montar(List.of(reserva(2, trecho("2026-10-23", "23:59"),
                trecho("2026-10-24", "10:29"), trecho("2026-10-24", "11:00"))), rq);
        var voos = trechos(itens(resultado).get(0));
        assertEquals(1, voos.size()); assertEquals("11:00", voos.get(0).get("hora"));
        assertFalse(resultado.toString().contains("23/10/2026"));
    }
    @Test void regressao1941NaoIncluiJaneiro2027ComoProximoEmOutubro() {
        var agora = new ChatCheckinResumo(Clock.fixed(LocalDateTime.of(2026, 10, 23, 10, 0)
                .atZone(zona).toInstant(), zona));
        var resultado = agora.montar(List.of(reserva(2, trecho("2027-01-10", "12:00"))),
                agora.consultaProximos("AGENCIA-SESSAO"));
        assertEquals("SEM_RESULTADO", resultado.get("statusConsulta"));
        assertFalse(resultado.toString().contains("2027"));
    }
    @Test void regressao1794Formata1200ComDataSemTimestampOuHoraSolta() {
        var resultado = formatter.montar(List.of(reserva(2, trecho("2026-09-22", "1200"))), consulta());
        assertEquals("12:00", trechos(itens(resultado).get(0)).get(0).get("hora"));
        assertTrue(resultado.get("textoResposta").toString().contains("22/09/2026 às 12:00"));
        assertFalse(resultado.get("textoResposta").toString().contains("1200"));
    }
    @Test void excluiHorarioAusenteInvalidoEDataSentinelaComAviso() {
        var resultado = formatter.montar(List.of(reserva(2, trecho("2026-09-22", null),
                trecho("2026-09-22", "2460"), trecho("0001-01-01", "12:00"))), consulta());
        assertTrue(itens(resultado).isEmpty());
        assertTrue(resultado.get("textoResposta").toString().contains("sem data ou horário"));
        assertFalse(resultado.toString().contains("0001"));
    }
    @Test void excluiTrechoCanceladoOuEmbarcadoSemConfundirNaoEmbarcado() {
        var cancelado = trecho("2026-09-22", "12:00"); cancelado.setStatusEmbarque("Cancelado");
        var embarcado = trecho("2026-09-22", "13:00"); embarcado.setStatusEmbarque("EMBARCADO");
        var ativo = trecho("2026-09-22", "14:00"); ativo.setStatusEmbarque("NÃO EMBARCADO");
        var resultado = formatter.montar(List.of(reserva(2, cancelado, embarcado, ativo)), consulta());
        assertEquals(1, trechos(itens(resultado).get(0)).size());
        assertEquals("14:00", trechos(itens(resultado).get(0)).get(0).get("hora"));
    }
    @Test void janelaUsaFusoDoRelogioMesmoQuandoUtcJaEstaNoDiaSeguinte() {
        var agora = new ChatCheckinResumo(Clock.fixed(Instant.parse("2026-10-25T02:00:00Z"), zona));
        var rq = agora.consultaProximos("AGENCIA-SESSAO");
        assertEquals("24/10/2026", rq.getDataForm()); assertEquals("27/10/2026", rq.getDataTo());
        assertEquals("AGENCIA-SESSAO", rq.getIdErp());
        assertEquals(zona.getId(), agora.montar(List.of(), rq).get("fusoReferencia"));
    }
    @Test void fusoDaDataDaFonteEhExplicitoNaoConfundidoComReferenciaDaConsulta() {
        var agora = new ChatCheckinResumo(Clock.fixed(Instant.parse("2026-10-25T02:00:00Z"), zona),
                ZoneId.of("America/Sao_Paulo"));
        var voo = trecho("2026-10-25", "12:00");
        voo.setData(Date.from(LocalDate.of(2026, 10, 25).atStartOfDay(ZoneId.of("America/Sao_Paulo")).toInstant()));
        var resultado = agora.montar(List.of(reserva(2, voo)), agora.consultaProximos("AGENCIA-SESSAO"));
        assertEquals("25/10/2026", itens(resultado).get(0).get("data"));
    }
    @Test void rejeitaJanelaAmpliadaOuPassadaEmVezDeChamaLaDeProxima() {
        var rq = consulta(); rq.setDataForm("21/09/2026");
        assertThrows(IllegalArgumentException.class, () -> formatter.montar(List.of(), rq));
        rq.setDataForm("22/09/2026"); rq.setDataTo("26/09/2026");
        assertThrows(IllegalArgumentException.class, () -> formatter.montar(List.of(), rq));
    }
    @Test void reconhecePedidoFactualSemDesviarOrientacaoOuListagemGenerica() {
        for (String input : List.of("quais sao meus proximos check-ins?", "check in", "checkin", "meus proximos embarques", "voos de hoje"))
            assertTrue(ChatCheckinResumo.pedidoCheckins(input), input);
        for (String input : List.of("onde faco check-in?", "como fazer checkin?", "listar minhas reservas", "pesquisar voos para janeiro"))
            assertFalse(ChatCheckinResumo.pedidoCheckins(input), input);
    }
}
