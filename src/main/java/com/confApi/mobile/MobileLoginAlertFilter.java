package com.confApi.mobile;

import com.confApi.hub.telegram.TelegramService;
import com.confApi.hub.telegram.dto.MensagemRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.annotation.PreDestroy;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
class MobileLoginAlertFilter extends OncePerRequestFilter {
    static final String FAILURE_ATTRIBUTE = MobileLoginAlertFilter.class.getName() + ".failure";
    private static final Logger LOG = LoggerFactory.getLogger(MobileLoginAlertFilter.class);
    private static final long COOLDOWN = Duration.ofMinutes(1).toNanos();
    private static final ZoneId CUIABA = ZoneId.of("America/Cuiaba");
    private static final Set<String> PUBLIC_CODES = Set.of(
            "ACESSO_INVALIDO", "AGUARDE_PARA_TENTAR_NOVAMENTE", "AGUARDE_PARA_REENVIAR", "AUTENTICACAO_INTEGRACAO_INDISPONIVEL",
            "CANAL_INDISPONIVEL", "CONTATO_INDISPONIVEL",
            "AUTENTICACAO_NECESSARIA", "CONFIGURACAO_INDISPONIVEL", "CONFIGURACAO_INVALIDA", "DADOS_INVALIDOS",
            "DESTINO_INDISPONIVEL", "DESTINO_NAO_AUTORIZADO", "DESTINO_NAO_CONFIGURADO",
            "DISPOSITIVO_NAO_AUTORIZADO", "INTEGRACAO_INDISPONIVEL", "MANAGER_PERSISTENCIA_NAO_ATUALIZADO",
            "MOBILE_INDISPONIVEL", "PERFIL_INDISPONIVEL", "PERSISTENCIA_INDISPONIVEL", "PROVA_INVALIDA",
            "PROVA_REUTILIZADA", "RESPOSTA_INVALIDA", "SESSAO_EXPIRADA", "SESSAO_INVALIDA", "SESSAO_REVOGADA",
            "SESSOES_INDISPONIVEIS", "USUARIO_INATIVO", "USUARIO_INDISPONIVEL");

    private final TelegramService telegram;
    private final boolean enabled;
    private final Map<AlertKey, Long> lastAlert = new HashMap<>();
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(
            1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(16), task -> {
                Thread thread = new Thread(task, "mobile-login-telegram");
                thread.setDaemon(true);
                return thread;
            });

    MobileLoginAlertFilter(TelegramService telegram,
            @Value("${confianca.mobile.login-telegram-alerts:false}") boolean enabled) {
        this.telegram = telegram;
        this.enabled = enabled;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Stage stage = enabled ? Stage.from(request) : null;
        if (stage == null) {
            chain.doFilter(request, response);
            return;
        }

        Instant receivedAt = Instant.now();
        int status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        try {
            chain.doFilter(request, response);
            status = response.getStatus();
        } finally {
            if (status >= 400 && status <= 599) {
                Object observed = request.getAttribute(FAILURE_ATTRIBUTE);
                report(stage, request, status, observed instanceof MobileFailure failure ? failure : null, receivedAt);
            }
        }
    }

    private void report(Stage stage, HttpServletRequest request, int status, MobileFailure failure, Instant receivedAt) {
        String context = switch (request.getContextPath()) {
            case "" -> "raiz";
            case "/confApi3" -> "/confApi3";
            case "/confApi4" -> "/confApi4";
            default -> null;
        };
        String code = failure != null && PUBLIC_CODES.contains(failure.code) ? failure.code : "HTTP_" + status;
        MobileFailure.Integration integration = failure == null ? null : failure.integration;
        int integrationStatus = failure == null ? 0 : failure.integrationStatus;
        MobileFailure.CommunicationFailure integrationFailure = failure == null ? null : failure.integrationFailure;
        MobileFailure.ProfileIssue profileIssue = failure == null ? null : failure.profileIssue;
        String channel = MobileLoginDiagnostics.codeChannel(request);
        if (!allow(new AlertKey(stage, context, status, code, integration, integrationStatus, integrationFailure, profileIssue, channel))) return;

        String diagnostic = "Horário " + ZonedDateTime.now(CUIABA).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                + "\nEtapa " + stage.label + "\nConfApi HTTP " + status + " " + code;
        if (context != null) diagnostic += "\nContexto " + context;
        if (integration != null) diagnostic += "\nIntegração " + integration;
        if (integrationStatus > 0) diagnostic += "\nIntegração HTTP " + integrationStatus;
        if (integrationFailure != null) diagnostic += "\nFalha de comunicação " + integrationFailure;
        if (profileIssue != null) diagnostic += "\nResposta da identificação " + profileIssue;

        LOG.warn("Falha no login mobile\n{}", diagnostic);
        MensagemRequest message = new MensagemRequest(diagnostic + MobileLoginDiagnostics.describe(request, code, receivedAt));
        message.setProjeto("CONFAPI - login mobile");
        message.setClasse("MobileApi");
        message.setMetodo(stage.label);
        try {
            executor.execute(() -> {
                try {
                    telegram.enviarLogDeErros(message);
                } catch (RuntimeException ignored) {
                    LOG.warn("Falha ao encaminhar alerta de login mobile para o Telegram.");
                }
            });
        } catch (RejectedExecutionException ignored) {
            // A indisponibilidade do canal de alertas não interfere no login.
        }
    }

    private synchronized boolean allow(AlertKey key) {
        long now = System.nanoTime();
        lastAlert.values().removeIf(previous -> now - previous >= COOLDOWN);
        return lastAlert.putIfAbsent(key, now) == null;
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    private record AlertKey(Stage stage, String context, int status, String code, MobileFailure.Integration integration,
                            int integrationStatus, MobileFailure.CommunicationFailure integrationFailure,
                            MobileFailure.ProfileIssue profileIssue, String channel) {}

    private enum Stage {
        CONFIGURACAO("Configuração inicial"),
        IDENTIFICACAO("Identificação"),
        SENHA("Autenticação com senha"),
        ENVIO_CODIGO("Envio do código de acesso"),
        CONSULTA_APARELHO("Consulta do aparelho"),
        RECONHECIMENTO_APARELHO("Reconhecimento do aparelho");

        private final String label;

        Stage(String label) {
            this.label = label;
        }

        static Stage from(HttpServletRequest request) {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            if ("POST".equals(request.getMethod())) {
                return switch (path) {
                    case "/api/mobile/identificar" -> IDENTIFICACAO;
                    case "/api/mobile/entrar" -> SENHA;
                    case "/api/mobile/codigo/enviar" -> ENVIO_CODIGO;
                    case "/api/mobile/services/manager/dispositivo/reconhecer" -> RECONHECIMENTO_APARELHO;
                    default -> null;
                };
            }
            if ("GET".equals(request.getMethod())) {
                if ("/api/mobile/config".equals(path)) return CONFIGURACAO;
                if (path.matches("/api/mobile/services/manager/dispositivo/login/[^/]+")) return CONSULTA_APARELHO;
            }
            return null;
        }
    }
}
