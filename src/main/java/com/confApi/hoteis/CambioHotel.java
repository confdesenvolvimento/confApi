package com.confApi.hoteis;

import com.confApi.db.confManager.cambio.Cambio;
import com.confApi.db.confManager.cambio.CambioService;
import com.confApi.db.confManager.hotel.model.HotelAcomodacao;
import com.confApi.db.confManager.hotel.model.HotelResponse;
import com.confApi.db.confManager.hotel.model.TarifaHotel;
import com.confApi.hoteis.model.reserva.HotelAcomodacaoFront;
import com.confApi.hoteis.model.reserva.ReservarRequestFront;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

final class CambioHotel {
    private static final double CAMBIO_PADRAO_LEGADO = 8.0;

    private CambioHotel() {
    }

    static List<HotelResponse> aplicar(List<HotelResponse> hoteis, List<Cambio> cambios) {
        if (hoteis == null || hoteis.isEmpty()) return hoteis;
        Map<String, Double> cotacoesRest = cotacoes(cambios, true);
        Map<String, Double> cotacoesLegadas = cotacoes(cambios, false);
        List<HotelResponse> resultados = new ArrayList<>();
        for (HotelResponse hotel : hoteis) {
            if (hotel != null && !aplicarRest8(hotel, cotacoesRest)) continue;
            if (hotel != null) {
                tarifasDosQuartos(hotel).filter(tarifa -> !rest8(tarifa.getReferenciaOfertaOmnibees()))
                        .forEach(tarifa -> tarifa.setCambio(cotacoesLegadas.getOrDefault(
                                normalizar(tarifa.getMoeda()), CAMBIO_PADRAO_LEGADO)));
            }
            resultados.add(hotel);
        }
        return resultados;
    }

    private static boolean aplicarRest8(HotelResponse hotel, Map<String, Double> cotacoes) {
        for (TarifaHotel tarifa : tarifasRest8(hotel).toList()) {
            Double cambio = cotacaoRest8(tarifa.getMoeda(), cotacoes);
            if (cambio == null) return false;
            tarifa.setCambio(cambio);
        }
        return true;
    }

    static Stream<TarifaHotel> tarifasRest8(HotelResponse hotel) {
        return Stream.concat(Stream.ofNullable(hotel.getTarifasHotel()),
                        Stream.concat(tarifasDosQuartos(hotel), tarifas(hotel.getAcomodacoes())))
                .filter(tarifa -> rest8(tarifa.getReferenciaOfertaOmnibees()))
                .distinct();
    }

    private static Stream<TarifaHotel> tarifasDosQuartos(HotelResponse hotel) {
        if (hotel.getQuartoPesquisa() == null) return Stream.empty();
        return hotel.getQuartoPesquisa().stream().filter(Objects::nonNull)
                .flatMap(quarto -> tarifas(quarto.getAcomodacoes()));
    }

    private static Stream<TarifaHotel> tarifas(List<HotelAcomodacao> acomodacoes) {
        if (acomodacoes == null) return Stream.empty();
        return acomodacoes.stream().filter(Objects::nonNull).map(HotelAcomodacao::getTarifaHotel)
                .filter(Objects::nonNull);
    }

    static Map<String, Double> validarReserva(ReservarRequestFront pedido, CambioService cambioService) {
        if (pedido == null || pedido.getAcomodacoes() == null) return Map.of();
        var tarifas = pedido.getAcomodacoes().stream().filter(Objects::nonNull)
                .map(HotelAcomodacaoFront::getTarifaHotel).filter(Objects::nonNull)
                .filter(tarifa -> rest8(tarifa.getReferenciaOfertaOmnibees())).toList();
        if (tarifas.isEmpty()) return Map.of();

        boolean precisaCotacao = tarifas.stream().map(tarifa -> siglaRest8(tarifa.getMoeda()))
                .anyMatch(sigla -> sigla != null && !"BRL".equals(sigla));
        Map<String, Double> cotacoes = precisaCotacao ? cotacoes(cambioService.findUltimoCambio(), true) : Map.of();
        Map<String, Double> cotacaoPorCodigo = new HashMap<>();
        for (var tarifa : tarifas) {
            Double cotacao = cotacaoRest8(tarifa.getMoeda(), cotacoes);
            if (cotacao == null) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "A tarifa Omnibees REST está sem cotação de moeda válida. Faça uma nova pesquisa.");
            }
            cotacaoPorCodigo.put(tarifa.getMoeda(), cotacao);
        }
        return cotacaoPorCodigo;
    }

    static boolean rest8(String referencia) {
        return referencia != null && referencia.startsWith("REST8:");
    }

    private static Double cotacaoRest8(String codigo, Map<String, Double> cotacoes) {
        String sigla = siglaRest8(codigo);
        if (sigla == null) return null;
        return "BRL".equals(sigla) ? Double.valueOf(1.0) : cotacoes.get(sigla);
    }

    private static String siglaRest8(String codigo) {
        String moeda = normalizar(codigo);
        // Exemplos do Omnibees Pull CERT 8.0: GetHotelRatePlans e GetHotelAvailCalendar.
        return switch (moeda) {
            case "16" -> "BRL";
            case "34" -> "EUR";
            case "109" -> "USD";
            default -> moeda.matches("[A-Z]{3}") ? moeda : null;
        };
    }

    private static Map<String, Double> cotacoes(List<Cambio> cambios, boolean paraBrl) {
        Map<String, Double> cotacoes = new HashMap<>();
        if (cambios == null) return cotacoes;
        for (Cambio cambio : cambios) {
            if (cambio == null || cambio.getMoeda() == null) continue;
            String sigla = normalizar(cambio.getMoeda().getSigla());
            Double valor = cambio.getValorCotacao();
            if (sigla.isEmpty() || valor == null) continue;
            if (paraBrl && (!Double.isFinite(valor) || valor <= 0
                    || (cambio.getMoedaPara() != null && !"BRL".equals(normalizar(cambio.getMoedaPara().getSigla()))))) {
                continue;
            }
            cotacoes.putIfAbsent(sigla, valor);
        }
        return cotacoes;
    }

    private static String normalizar(String moeda) {
        return moeda == null ? "" : moeda.trim().toUpperCase(Locale.ROOT);
    }
}
