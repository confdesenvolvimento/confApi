package com.confApi.hoteis;

import com.confApi.db.confManager.hotel.model.HotelAcomodacao;
import com.confApi.db.confManager.hotel.model.HotelPreReserva;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import com.confApi.db.confManager.reservaHotel.dto.ReservaHotel;
import com.confApi.hub.hotel.dto.HotelPoliticaCancelamento;
import com.confApi.hub.hotel.dto.HotelReserva;

/** Contrato Ezlink usado tambem na ConfAPI; instantes nao recebem o ajuste de -3h do Manager. */
public final class HotelPrazosEzlink {
    private static final DateTimeFormatter EXIBICAO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss XXX")
            .withZone(ZoneId.of("America/Sao_Paulo"));

    private HotelPrazosEzlink() { }

    public static boolean isEzlink(HotelPreReserva origem) {
        return origem != null && origem.getHotel() != null
                && ("EZLink".equalsIgnoreCase(origem.getHotel().getNomeSistema())
                || "5".equals(origem.getHotel().getCodigoSistema()));
    }

    public static void ajustarPesquisa(HotelAcomodacao quarto) {
        ajustarPesquisa(quarto, Instant.now());
    }

    public static void ajustarPesquisa(HotelAcomodacao quarto, Instant agora) {
        if (quarto == null) return;
        Prazo prazo = avaliar(quarto.getIsNaoReembolsavel(), quarto.getPoliticaCancelamento());
        quarto.setPrazoPagamentoFornecedor(data(prazo.limite()));
        quarto.setPrazoPagamentoCliente(data(prazo.cliente()));
        quarto.setIsNaoReembolsavel(prazo.naoReembolsavel() || prazo.expirou(agora));
        quarto.setDescricaoRegraCancelamento(prazo.descricao(agora));
    }

    /** A confirmacao e autoritativa: politica vazia/invalida nao recupera prazo antigo da pesquisa. */
    public static boolean aplicarConfirmacao(ReservaHotel destino, HotelPreReserva origem, HotelReserva confirmacao) {
        if (!isEzlink(origem)) return false;
        List<Prazo> prazos = new ArrayList<>();
        var selecionadas = origem.getAcomodacao();
        var reservas = confirmacao == null ? null : confirmacao.getReservasHotelRsList();
        var confirmadas = reservas == null || reservas.size() != 1 || reservas.get(0) == null
                ? null : reservas.get(0).getAcomodacoes();
        boolean completa = selecionadas != null && !selecionadas.isEmpty() && confirmadas != null
                && confirmadas.size() == selecionadas.size();
        if (confirmadas != null) {
            for (int i = 0; i < confirmadas.size(); i++) {
                var quarto = confirmadas.get(i);
                if (quarto == null) {
                    prazos.add(new Prazo(null, false));
                    continue;
                }
                Boolean naoReembolsavel = quarto.getIsNaoReembolsavel();
                // DTOs legados podem omitir a flag. Nunca relacionar quartos apenas pela posicao.
                if (naoReembolsavel == null && selecionadas != null) {
                    String codigo = quarto.getCodgRoom();
                    var correspondentes = selecionadas.stream().filter(q -> q != null && codigo != null
                            && codigo.equals(q.getCodgRoom())).toList();
                    if (correspondentes.size() == 1) naoReembolsavel = correspondentes.get(0).getIsNaoReembolsavel();
                }
                prazos.add(avaliar(naoReembolsavel, quarto.getPoliticaCancelamento()));
            }
        }
        boolean naoReembolsavel = prazos.stream().anyMatch(Prazo::naoReembolsavel);
        Instant limite = completa && prazos.stream().allMatch(p -> p.limite() != null)
                ? prazos.stream().map(Prazo::limite).min(Instant::compareTo).orElse(null) : null;
        Prazo prazo = new Prazo(limite, naoReembolsavel);
        destino.setDataLimiteEmissao(timestamp(limite));
        destino.setPrazoPagamentoFornecedor(timestamp(limite));
        destino.setPrazoPagamentoCliente(timestamp(prazo.cliente()));
        destino.setDescricaoRegraCancelamento(prazo.descricao(Instant.now()));
        return true;
    }

    private static Prazo avaliar(Boolean naoReembolsavel, List<HotelPoliticaCancelamento> politicas) {
        boolean restrita = Boolean.TRUE.equals(naoReembolsavel);
        boolean incompleta = politicas == null || politicas.isEmpty();
        Instant limite = null;
        if (politicas != null) for (HotelPoliticaCancelamento politica : politicas) {
            if (politica == null) { incompleta = true; continue; }
            restrita |= Boolean.TRUE.equals(politica.getNaoReembolsavel());
            Double valor = politica.getAmount(), percentual = politica.getPercent();
            if ((valor != null && (!Double.isFinite(valor) || valor < 0))
                    || (percentual != null && (!Double.isFinite(percentual) || percentual < 0))) {
                incompleta = true;
                continue;
            }
            // Uma etapa explicitamente sem multa nao encerra o periodo gratuito.
            if ((valor != null || percentual != null)
                    && !(valor != null && valor > 0 || percentual != null && percentual > 0)) continue;
            Instant inicio = instante(politica.getDataLimite());
            if (inicio == null) incompleta = true;
            else if (limite == null || inicio.isBefore(limite)) limite = inicio;
        }
        return new Prazo(incompleta ? null : limite, restrita);
    }

    private static Instant instante(String valor) {
        if (valor == null || valor.isBlank()) return null;
        String texto = valor.trim();
        try {
            // Date do Hub pode ser serializado como epoch em milissegundos.
            if (texto.matches("-?\\d{13}")) return Instant.ofEpochMilli(Long.parseLong(texto));
            if (!texto.matches("\\d{4}-\\d{2}-\\d{2}T.*")) return null;
            if (texto.matches(".*[+-]\\d{4}$")) texto = texto.substring(0, texto.length() - 2)
                    + ":" + texto.substring(texto.length() - 2);
            return OffsetDateTime.parse(texto, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant();
        } catch (java.time.DateTimeException | NumberFormatException ex) {
            return null; // Data parcial, sem fuso ou impossivel exige conferencia.
        }
    }

    private record Prazo(Instant limite, boolean naoReembolsavel) {
        Instant cliente() { return limite == null ? null : limite.minus(48, ChronoUnit.HOURS); }
        boolean expirou(Instant agora) { return cliente() != null && !agora.isBefore(cliente()); }
        String descricao(Instant agora) {
            if (naoReembolsavel) return "Reserva não reembolsável. Cancelamento sujeito à multa do fornecedor.";
            if (limite == null) return "Prazo de cancelamento não informado para todos os quartos. Consulte as condições do fornecedor.";
            if (expirou(agora)) return "Cancelamento com multa. O prazo de cancelamento sem multa já expirou.";
            return "Cancelamento sem multa até " + EXIBICAO.format(cliente());
        }
    }

    private static Date data(Instant instante) { return instante == null ? null : Date.from(instante); }
    private static Timestamp timestamp(Instant instante) { return instante == null ? null : Timestamp.from(instante); }
}
