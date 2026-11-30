package com.confApi.hoteis;

import com.confApi.db.confManager.hotel.model.HotelAcomodacao;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;
import com.confApi.hub.hotel.dto.HotelPoliticaCancelamento;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class HotelPrazosEzlinkTest {
    private static final Instant LIMITE = Instant.parse("2099-01-05T12:34:56.123Z");
    private static final Instant CLIENTE = LIMITE.minusSeconds(48 * 3600);

    @ParameterizedTest
    @ValueSource(strings = {"UTC", "America/Sao_Paulo", "America/Cuiaba"})
    void isoComOffsetEEpochPreservamInstanteEMargemDe48Horas(String fuso) {
        TimeZone anterior = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(fuso));
            for (String valor : List.of(LIMITE.toString(), "2099-01-05T09:34:56.123-03:00",
                    "2099-01-05T09:34:56.123-0300", String.valueOf(LIMITE.toEpochMilli()))) {
                var quarto = quarto(politica(valor, 100.0, 0.0));
                HotelPrazosEzlink.ajustarPesquisa(quarto, CLIENTE.minusSeconds(1));
                assertEquals(LIMITE, quarto.getPrazoPagamentoFornecedor().toInstant());
                assertEquals(CLIENTE, quarto.getPrazoPagamentoCliente().toInstant());
                assertFalse(quarto.getIsNaoReembolsavel());
                assertTrue(quarto.getDescricaoRegraCancelamento().contains("03/01/2099 09:34:56 -03:00"));
            }
        } finally { TimeZone.setDefault(anterior); }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"invalida", "2099-02-30T12:00:00Z", "2099-01-05", "2099-01-05T12:00:00",
            "2099-01-05T24:00:00Z", "2099-01-05T12:00:00Z lixo", "4071299696", "+999999999-01-01T12:00:00Z"})
    void dataIncompletaOuInvalidaNaoUsaRelogioNemOutraPenalidade(String valor) {
        var quarto = quarto(politica(valor, 100.0, 0.0), politica(LIMITE.toString(), 200.0, 0.0));
        HotelPrazosEzlink.ajustarPesquisa(quarto, CLIENTE.minusSeconds(1));
        assertNull(quarto.getPrazoPagamentoFornecedor());
        assertNull(quarto.getPrazoPagamentoCliente());
        assertFalse(quarto.getDescricaoRegraCancelamento().contains("sem multa"));
    }

    @Test
    void menorPenalidadePositivaValeIndependentementeDaOrdemEMultaZero() {
        for (boolean inverter : List.of(false, true)) {
            var primeiro = politica(LIMITE.toString(), 0.0, 10.0);
            var segundo = politica(LIMITE.plusSeconds(86400).toString(), 200.0, 0.0);
            var gratis = politica("2099-01-01T00:00:00Z", 0.0, 0.0);
            var quarto = inverter ? quarto(gratis, segundo, primeiro) : quarto(primeiro, segundo, gratis);
            HotelPrazosEzlink.ajustarPesquisa(quarto, CLIENTE.minusSeconds(1));
            assertEquals(LIMITE, quarto.getPrazoPagamentoFornecedor().toInstant());
        }
    }

    @Test
    void somenteMultaZeroNaoInventaData() {
        var quarto = quarto(politica(LIMITE.toString(), 0.0, 0.0));
        HotelPrazosEzlink.ajustarPesquisa(quarto, CLIENTE);
        assertNull(quarto.getPrazoPagamentoFornecedor());
        assertFalse(quarto.getDescricaoRegraCancelamento().contains("sem multa"));
    }

    @Test
    void noLimiteExatoJaNaoPrometeCancelamentoGratuito() {
        for (long delta : new long[]{-1, 0, 1}) {
            var quarto = quarto(politica(LIMITE.toString(), 100.0, 0.0));
            HotelPrazosEzlink.ajustarPesquisa(quarto, CLIENTE.plusMillis(delta));
            assertEquals(delta >= 0, quarto.getIsNaoReembolsavel());
            assertEquals(delta >= 0, quarto.getDescricaoRegraCancelamento().contains("expirou"));
        }
    }

    @Test
    void naoReembolsavelNoQuartoOuNaPoliticaPrevaleceSobreDataFutura() {
        for (boolean flagNoQuarto : List.of(false, true)) {
            var politica = politica(LIMITE.toString(), 100.0, 0.0);
            politica.setNaoReembolsavel(!flagNoQuarto);
            var quarto = quarto(politica); quarto.setIsNaoReembolsavel(flagNoQuarto);
            HotelPrazosEzlink.ajustarPesquisa(quarto, CLIENTE.minusSeconds(1));
            assertTrue(quarto.getIsNaoReembolsavel());
            assertTrue(quarto.getDescricaoRegraCancelamento().contains("não reembolsável"));
        }
    }

    @Test
    void politicaNulaOuValorNaoFinitoExigemConferencia() {
        for (HotelPoliticaCancelamento invalida : Arrays.asList(null, politica(LIMITE.toString(), Double.NaN, 0.0),
                politica(LIMITE.toString(), -10.0, 0.0))) {
            var quarto = quarto(politica(LIMITE.toString(), 100.0, 0.0), invalida);
            HotelPrazosEzlink.ajustarPesquisa(quarto, CLIENTE.minusSeconds(1));
            assertNull(quarto.getPrazoPagamentoFornecedor());
        }
    }

    @Test
    void contratoDistingueFlagOmitidaDeFalsoExplicito() throws Exception {
        var mapper = new ObjectMapper();
        assertNull(mapper.readValue("{}", com.confApi.hub.hotel.dto.HotelAcomodacao.class).getIsNaoReembolsavel());
        assertEquals(Boolean.FALSE, mapper.readValue("{\"isNaoReembolsavel\":false}",
                com.confApi.hub.hotel.dto.HotelAcomodacao.class).getIsNaoReembolsavel());
    }

    private static HotelAcomodacao quarto(HotelPoliticaCancelamento... politicas) {
        var quarto = new HotelAcomodacao(); quarto.setSistema("EZLink");
        quarto.setPoliticaCancelamento(Arrays.asList(politicas)); return quarto;
    }
    private static HotelPoliticaCancelamento politica(String prazo, Double valor, Double percentual) {
        var politica = new HotelPoliticaCancelamento(); politica.setDataLimite(prazo);
        politica.setAmount(valor); politica.setPercent(percentual); return politica;
    }
}
