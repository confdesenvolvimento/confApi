package com.confApi.wooba.sales;

import com.confApi.util.TelegramErrorAlert;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Component
public class WoobaImportacaoAlertas {
    private static final int MAX_ALERTAS = 4096;
    private static final int MAX_CAUSAS = 8;

    private final TelegramErrorAlert telegram;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final boolean habilitado;
    private final Duration janela;
    private final Map<Chave, Envio> alertas = new LinkedHashMap<>();

    @Autowired
    public WoobaImportacaoAlertas(TelegramErrorAlert telegram, ObjectMapper mapper,
                                  @Value("${wooba.telegram.enabled:true}") boolean habilitado,
                                  @Value("${wooba.telegram.dedup-minutes:1440}") long minutos) {
        this(telegram, mapper, habilitado, Duration.ofMinutes(Math.max(1, minutos)), Clock.systemUTC());
    }

    WoobaImportacaoAlertas(TelegramErrorAlert telegram, ObjectMapper mapper, boolean habilitado,
                           Duration janela, Clock clock) {
        this.telegram = telegram;
        this.mapper = mapper;
        this.habilitado = habilitado;
        this.janela = janela;
        this.clock = clock;
    }

    public void campoAusente(String localizador, String campo) {
        String reserva = normalizarLocalizador(localizador);
        String campoSeguro = limitar(campo);
        enviar(new Chave(reserva, "campo:" + campoSeguro.toLowerCase(Locale.ROOT)), this,
                referencia(reserva) + ": campo " + campoSeguro + " não existe.", null);
    }

    public void erro(Object origem, String localizador, String contexto, Throwable erro) {
        erro(origem, localizador, contexto, erro, true);
    }

    public void erroSemDetalhes(Object origem, String localizador, String contexto, Throwable erro) {
        erro(origem, localizador, contexto, erro, false);
    }

    public void aviso(Object origem, String localizador, String motivo) {
        String reserva = normalizarLocalizador(localizador);
        enviar(new Chave(reserva, "aviso:" + limitar(motivo)), origem, motivo, null);
    }

    private void erro(Object origem, String localizador, String contexto, Throwable erro, boolean incluirDetalhes) {
        if (!habilitado) return;
        Throwable causa = erro;
        for (int i = 0; causa != null && i < MAX_CAUSAS; i++) {
            if (causa instanceof WoobaCampoAusenteException ausente) {
                String reserva = normalizarLocalizador(ausente.getLocalizador());
                campoAusente(reserva.isEmpty() ? localizador : reserva, ausente.getCampo());
                return;
            }
            if (causa.getCause() == null || causa.getCause() == causa) break;
            causa = causa.getCause();
        }
        if (causa == null) {
            aviso(origem, localizador, contexto);
            return;
        }
        String reserva = normalizarLocalizador(localizador);
        String motivo = identidade(causa);
        if (reserva.isEmpty()) motivo += "|" + limitar(contexto);
        enviar(new Chave(reserva, motivo), origem, contexto, incluirDetalhes ? erro : null);
    }

    private String identidade(Throwable erro) {
        if (erro instanceof RestClientResponseException http) {
            String status = erro.getClass().getName() + ":" + http.getRawStatusCode();
            byte[] resposta = http.getResponseBodyAsByteArray();
            if (resposta.length == 0 || resposta.length > 8192) return status;
            try {
                JsonNode dados = mapper.readTree(http.getResponseBodyAsString());
                if (dados != null && dados.isObject()) {
                    return status + "|" + limitar(dados.path("path").asText()) + "|"
                            + limitar(dados.path("code").asText()) + "|"
                            + limitar(dados.path("error").asText()) + "|"
                            + limitar(dados.path("message").asText());
                }
            } catch (JsonProcessingException ignored) {
                // Respostas de texto simples tambem podem indicar motivos distintos.
            }
            return status + "|" + limitar(http.getResponseBodyAsString());
        }
        return erro.getClass().getName() + ":" + limitar(erro.getMessage());
    }

    private void enviar(Chave chave, Object origem, String mensagem, Throwable erro) {
        if (!habilitado) return;
        Envio envio = reservar(chave);
        if (envio == null) return;

        if (!telegram.tentarEnviar(origem, mensagem, erro)) liberar(chave, envio);
    }

    private synchronized Envio reservar(Chave chave) {
        Instant agora = clock.instant();
        var anteriores = alertas.values().iterator();
        while (anteriores.hasNext() && !anteriores.next().expiraEm().isAfter(agora)) {
            anteriores.remove();
        }
        if (alertas.containsKey(chave)) return null;
        if (alertas.size() == MAX_ALERTAS) alertas.remove(alertas.keySet().iterator().next());
        Envio envio = new Envio(agora.plus(janela));
        alertas.put(chave, envio);
        return envio;
    }

    private synchronized void liberar(Chave chave, Envio envio) {
        if (alertas.get(chave) == envio) alertas.remove(chave);
    }

    private static String normalizarLocalizador(String localizador) {
        return localizador == null ? "" : localizador.trim().toUpperCase(Locale.ROOT);
    }

    private static String referencia(String localizador) {
        return localizador.isEmpty() ? "Reserva sem localizador" : "Localizador " + localizador;
    }

    private static String limitar(String valor) {
        if (valor == null) return "";
        String limpo = valor.strip();
        return limpo.length() <= 350 ? limpo : limpo.substring(0, 350);
    }

    private record Chave(String localizador, String motivo) { }

    private record Envio(Instant expiraEm) { }
}
