package com.confApi.chatgpt.service;

import com.confApi.db.wooba.checkin.dto.Checkin72Horas;
import com.confApi.db.wooba.checkin.dto.CheckinRQ;
import com.confApi.db.wooba.checkin.dto.TrechoCheckin;
import java.net.URI;
import java.text.Normalizer;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.*;

/** Filters individual flight segments and renders facts without a second model call. */
final class ChatCheckinResumo {
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final Set<String> STATUS_ENCERRADOS = Set.of(
            "CANCELADO", "CANCELADA", "CANCELLED", "CANCELED", "EMBARCADO", "EMBARCADA",
            "DECOLADO", "DECOLADA", "CONCLUIDO", "CONCLUIDA", "REALIZADO", "REALIZADA");
    private final ZoneId zonaDados;
    private final Clock relogio;

    // Keep the query window and the departure cutoff stable during the Manager request.
    ChatCheckinResumo() { this(Clock.fixed(Instant.now(), ZoneId.systemDefault())); }
    ChatCheckinResumo(ZoneId zona) { this(Clock.system(zona), zona); }
    ChatCheckinResumo(Clock relogio) { this(relogio, relogio.getZone()); }
    ChatCheckinResumo(Clock relogio, ZoneId zonaDados) {
        this.relogio = Objects.requireNonNull(relogio);
        this.zonaDados = Objects.requireNonNull(zonaDados);
    }

    CheckinRQ consultaProximos(String idErp) {
        LocalDate hoje = LocalDate.now(relogio);
        CheckinRQ consulta = new CheckinRQ(idErp, 2);
        consulta.setDataForm(DATA.format(hoje));
        consulta.setDataTo(DATA.format(hoje.plusDays(3)));
        return consulta;
    }

    static boolean pedidoCheckins(String mensagem) {
        if (mensagem == null || mensagem.isBlank()) return false;
        String normalizada = Normalizer.normalize(mensagem, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        if (normalizada.matches("(?s).*\\b(?:onde|como|hotel|hoteis|hospedagem|hospedagens)\\b.*")) return false;
        return normalizada.matches("(?s).*\\b(?:check[\\s-]*ins?|proximos\\s+embarques|embarques\\s+proximos|voos\\s+de\\s+hoje)\\b.*");
    }

    Map<String, Object> montar(List<Checkin72Horas> reservas, CheckinRQ consulta) {
        LocalDate inicio = LocalDate.parse(consulta.getDataForm(), DATA);
        LocalDate fim = LocalDate.parse(consulta.getDataTo(), DATA);
        LocalDateTime agora = LocalDateTime.now(relogio);
        LocalDate hoje = agora.toLocalDate();
        if (fim.isBefore(inicio) || inicio.isBefore(hoje) || fim.isAfter(hoje.plusDays(3))) {
            throw new IllegalArgumentException("Período de próximos embarques inválido.");
        }
        List<Map<String, Object>> itens = new ArrayList<>();
        boolean trechoComDataOuHoraInvalida = false;
        for (Checkin72Horas reserva : reservas == null ? Collections.<Checkin72Horas>emptyList() : reservas) {
            if (reserva == null || !Objects.equals(2, reserva.getStatusReserva())) continue;
            List<TrechoCheckin> originais = new ArrayList<>();
            adicionar(originais, reserva.getTrechosIda());
            adicionar(originais, reserva.getTrechosVolta());
            adicionar(originais, reserva.getTrechosMultiplaConexao());
            Map<String, Map<String, Object>> trechos = new LinkedHashMap<>();
            for (TrechoCheckin trecho : originais) {
                if (trecho == null || encerrado(trecho.getStatusEmbarque())) continue;
                LocalDate data = data(trecho.getData());
                LocalTime hora = hora(trecho.getHora());
                if (data == null || hora == null) {
                    trechoComDataOuHoraInvalida = true;
                    continue;
                }
                if (data.isBefore(inicio) || data.isAfter(fim) || data.atTime(hora).isBefore(agora)) continue;
                String horaFormatada = HORA.format(hora);
                Map<String, Object> voo = new LinkedHashMap<>();
                voo.put("data", DATA.format(data));
                voo.put("hora", horaFormatada);
                voo.put("de", texto(trecho.getDe()));
                voo.put("para", texto(trecho.getPara()));
                voo.put("companhia", texto(trecho.getCompanhia()));
                voo.put("voo", texto(trecho.getVoo()));
                String chave = String.join("|", data.toString(), horaFormatada, (String) voo.get("de"),
                        (String) voo.get("para"), (String) voo.get("companhia"), (String) voo.get("voo"));
                trechos.putIfAbsent(chave, voo);
            }
            // The reservation's date is not a substitute for missing segment dates.
            if (originais.isEmpty()) trechoComDataOuHoraInvalida = true;
            if (trechos.isEmpty()) continue;
            List<Map<String, Object>> ordenados = new ArrayList<>(trechos.values());
            ordenados.sort(Comparator.comparing((Map<String, Object> voo) -> LocalDate.parse((String) voo.get("data"), DATA))
                    .thenComparing(voo -> (String) voo.get("hora")));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("localizadorCompanhia", texto(reserva.getLocalizadorCompanhia()));
            item.put("passageiro", texto(reserva.getPassageiro()));
            item.put("companhia", texto(reserva.getCompanhia()));
            item.put("statusReserva", 2);
            item.put("data", ordenados.get(0).get("data"));
            item.put("trechosMultiplaConexao", ordenados);
            item.put("linkCheckin", link(reserva.getLinkCheckin()));
            itens.add(item);
        }
        itens.sort(Comparator.comparing((Map<String, Object> item) -> LocalDate.parse((String) item.get("data"), DATA))
                .thenComparing(item -> (String) item.get("localizadorCompanhia")));
        Map<String, Object> resposta = new LinkedHashMap<>();
        resposta.put("statusConsulta", itens.isEmpty() ? "SEM_RESULTADO" : "DADOS_CONSULTADOS");
        resposta.put("dataInicio", DATA.format(inicio));
        resposta.put("dataFim", DATA.format(fim));
        resposta.put("fusoReferencia", relogio.getZone().getId());
        resposta.put("reservaCheckInIA", itens);
        resposta.put("textoResposta", render(itens, inicio, fim, trechoComDataOuHoraInvalida));
        return resposta;
    }

    private String render(List<Map<String, Object>> itens, LocalDate inicio, LocalDate fim, boolean trechoComDataOuHoraInvalida) {
        String periodo = DATA.format(inicio) + " a " + DATA.format(fim) + " (inclusive)";
        StringBuilder out = new StringBuilder(itens.isEmpty()
                ? "Não há reservas emitidas com embarques entre " + periodo + " retornadas para a agência deste atendimento."
                : "Embarques da agência entre " + periodo + ":");
        for (Map<String, Object> item : itens) {
            out.append("\n\nLocalizador: ").append(ou((String) item.get("localizadorCompanhia"), "não informado"));
            if (!((String) item.get("passageiro")).isBlank()) out.append(" — Passageiro: ").append(item.get("passageiro"));
            @SuppressWarnings("unchecked") List<Map<String, Object>> trechos = (List<Map<String, Object>>) item.get("trechosMultiplaConexao");
            for (Map<String, Object> voo : trechos) {
                out.append("\n- ").append(voo.get("data")).append(" às ").append(voo.get("hora"));
                out.append(" — ").append(ou((String) voo.get("de"), "origem não informada"))
                        .append(" → ").append(ou((String) voo.get("para"), "destino não informado"));
                if (!((String) voo.get("companhia")).isBlank()) out.append(" — ").append(voo.get("companhia"));
                if (!((String) voo.get("voo")).isBlank()) out.append(" voo ").append(voo.get("voo"));
            }
            if (!((String) item.get("linkCheckin")).isBlank()) out.append("\nCheck-in: ").append(item.get("linkCheckin"));
        }
        if (trechoComDataOuHoraInvalida) {
            out.append("\n\nAlguns registros vieram sem data ou horário de trecho válido e não foram incluídos. Confirme-os na reserva ou com o atendimento.");
        }
        if (!itens.isEmpty()) out.append("\n\nDatas e horários conforme o cadastro dos voos. A abertura do check-in depende da companhia; nenhum check-in foi realizado por esta consulta.");
        return out.toString();
    }

    private LocalDate data(Date value) {
        if (value == null) return null;
        LocalDate data = Instant.ofEpochMilli(value.getTime()).atZone(zonaDados).toLocalDate();
        return data.getYear() < 1900 || data.getYear() > 9999 ? null : data;
    }

    private static LocalTime hora(String value) {
        if (value == null) return null;
        String horario = value.trim();
        try {
            if (horario.matches("\\d{3,4}")) {
                int compacto = Integer.parseInt(horario);
                return LocalTime.of(compacto / 100, compacto % 100);
            }
            if (horario.matches("\\d{1,2}:\\d{2}(:\\d{2})?")) {
                String[] partes = horario.split(":");
                return LocalTime.of(Integer.parseInt(partes[0]), Integer.parseInt(partes[1]),
                        partes.length == 3 ? Integer.parseInt(partes[2]) : 0);
            }
        } catch (DateTimeException ex) {
            return null;
        }
        return null;
    }

    private static boolean encerrado(String value) {
        if (value == null) return false;
        String status = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
                .trim().toUpperCase(Locale.ROOT);
        return STATUS_ENCERRADOS.contains(status);
    }
    private static void adicionar(List<TrechoCheckin> target, List<TrechoCheckin> source) { if (source != null) target.addAll(source); }
    private static String texto(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cntrl}]", " ").replace("<", "&lt;").replace(">", "&gt;").trim();
    }
    private static String ou(String value, String fallback) { return value.isBlank() ? fallback : value; }
    private static String link(String value) {
        if (value == null || value.isBlank()) return "";
        try {
            URI uri = URI.create(value.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) return "";
            return uri.toASCIIString();
        } catch (IllegalArgumentException ignored) { return ""; }
    }
}
