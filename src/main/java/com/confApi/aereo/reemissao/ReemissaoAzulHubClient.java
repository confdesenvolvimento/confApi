package com.confApi.aereo.reemissao;

import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import javax.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.*;
import org.springframework.web.server.ResponseStatusException;

@Component
public class ReemissaoAzulHubClient {
    private static final Logger LOG = LoggerFactory.getLogger(ReemissaoAzulHubClient.class);
    private final ConfAppService auth;
    private final ObjectMapper mapper;
    private final String baseConfigurada;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public ReemissaoAzulHubClient(ConfAppService auth, ObjectMapper mapper,
            @org.springframework.beans.factory.annotation.Value("${reemissao-azul.hub-url:}") String baseConfigurada) {
        this.auth = auth;
        this.mapper = mapper;
        this.baseConfigurada = baseConfigurada;
    }

    private URI endpoint(String acao) {
        String base = baseConfigurada.isBlank() ? UrlConfig.URL_CONFIANCA_HUB : baseConfigurada;
        URI uri = URI.create(base);
        String host = uri.getHost();
        boolean httpLocal = "http".equalsIgnoreCase(uri.getScheme())
                && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host));
        if (!(httpLocal || "https".equalsIgnoreCase(uri.getScheme())) || host == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalStateException("A reemissao requer um endereco local ou uma conexao HTTPS com o Hub.");
        }
        return URI.create(base.replaceAll("/+$", "") + "/api/aereo/reemissao-azul/" + acao);
    }
    public JsonNode executar(String acao, JsonNode pedido) {
        try {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint(acao))
                .timeout(Duration.ofSeconds(300)).header("Content-Type", "application/json").header("Authorization", "Bearer " + auth.token().getToken())
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(pedido)));
        if ("concluir".equals(acao)) {
            var attrs = RequestContextHolder.getRequestAttributes();
            if (attrs instanceof ServletRequestAttributes s) {
                HttpServletRequest origem = s.getRequest();
                for (String key : List.of("X-Usuario-Token", "X-Antifraude-Operacao", "X-Antifraude-IP", "X-Antifraude-Contexto", "X-Antifraude-Sessao")) {
                    String value = origem.getHeader(key); if (value != null && !value.isBlank()) request.header(key, value);
                }
            }
        }
        // Transporte sem log de corpos/cartao e sem repeticao de mutacoes.
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            LOG.warn("Reemissao Azul: Hub retornou HTTP {} na acao {}", status, acao);
            if (status == HttpStatus.SERVICE_UNAVAILABLE.value()) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "O Hub está indisponível para confirmar a operação de reemissão Azul.");
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "O Hub não confirmou a operação de reemissão Azul.");
        }
        return mapper.readTree(response.body());
        } catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException("Espera pela operacao interrompida."); }
        catch (java.io.IOException ex) { throw new IllegalStateException("Nao foi possivel confirmar a resposta do Hub.", ex); }
    }
}
