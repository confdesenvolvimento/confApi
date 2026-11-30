package com.confApi.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;
import org.springframework.web.util.UriUtils;

import javax.servlet.http.HttpServletRequest;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.regex.Pattern;

@ControllerAdvice(assignableTypes = MobileApi.class)
class MobileLoginDiagnostics extends RequestBodyAdviceAdapter {
    private static final String ATTRIBUTE = MobileLoginDiagnostics.class.getName() + ".fields";
    private static final String CODE_CHANNEL = MobileLoginDiagnostics.class.getName() + ".codeChannel";
    static final String DEVICE_LOOKUP = "/api/mobile/services/manager/dispositivo/login/";
    private static final Pattern LOGIN = Pattern.compile("[\\p{L}0-9._@-]{1,100}");
    private static final Pattern DEVICE_ID = Pattern.compile("[a-fA-F0-9-]{36}");
    private static final Pattern MODEL = Pattern.compile("[A-Za-z0-9 ._()/+-]{1,64}");
    private static final Pattern VERSION = Pattern.compile("[0-9]+(?:[.][0-9]+){0,5}");
    private final boolean enabled;

    MobileLoginDiagnostics(@Value("${confianca.mobile.login-telegram-alerts:false}") boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public boolean supports(MethodParameter parameter, Type target, Class<? extends HttpMessageConverter<?>> converter) {
        return JsonNode.class.equals(target) && parameter.getMethod() != null
                && ("identify".equals(parameter.getMethod().getName()) || "login".equals(parameter.getMethod().getName())
                || "send".equals(parameter.getMethod().getName()));
    }

    @Override
    public Object afterBodyRead(Object body, HttpInputMessage message, MethodParameter parameter, Type target,
                                Class<? extends HttpMessageConverter<?>> converter) {
        if (body instanceof JsonNode json && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes current) {
            if ("send".equals(parameter.getMethod().getName())) {
                String channel = switch (json.path("channel").asText("sms")) {
                    case "sms" -> "sms";
                    case "whatsapp" -> "whatsapp";
                    case "email" -> "email";
                    default -> "inválido";
                };
                current.getRequest().setAttribute(CODE_CHANNEL, channel);
            } else {
                var login = json.path("login");
                var device = json.path("deviceId");
                current.getRequest().setAttribute(ATTRIBUTE, new Fields(
                        enabled && login.isTextual() ? safeLogin(login.textValue()) : null,
                        shape(login, LOGIN), shape(device, DEVICE_ID), json.hasNonNull("publicJwk")));
            }
        }
        return body;
    }

    static String describe(HttpServletRequest request, String code, Instant receivedAt) {
        var details = new StringBuilder();
        Object observed = request.getAttribute(ATTRIBUTE);
        if (observed instanceof Fields fields) {
            append(details, "Login", fields.login());
            append(details, "Campo login", fields.loginShape().shape().label);
            append(details, "Campo deviceId", fields.deviceShape().shape().label);
            append(details, "Chave pública no corpo", fields.publicKey() ? "presente" : "ausente");
        } else {
            append(details, "Login", loginFromDeviceLookup(request));
        }
        append(details, "Canal de envio", codeChannel(request));
        append(details, "Modelo", allowed(request.getHeader("X-ConfApp-Model"), MODEL));
        String os = request.getHeader("X-ConfApp-OS");
        if ("Android".equals(os) || "iOS".equals(os)) append(details, "Sistema", os);
        append(details, "Versão do sistema", allowed(request.getHeader("X-ConfApp-OS-Version"), VERSION));
        append(details, "Versão do app", allowed(request.getHeader("X-ConfApp-Version"), VERSION));
        append(details, "Compilação do app", allowed(request.getHeader("X-ConfApp-Build"), VERSION));
        if ("PROVA_INVALIDA".equals(code)) {
            append(details, "Sessão no cabeçalho", request.getHeader("Authorization") == null ? "ausente" : "presente");
            append(details, "Horário declarado na prova", proofTime(request.getHeader("DPoP"), receivedAt));
        }
        return details.toString();
    }

    static String codeChannel(HttpServletRequest request) {
        Object observed = request.getAttribute(CODE_CHANNEL);
        return observed instanceof String channel ? channel : null;
    }

    static Fields fields(HttpServletRequest request) {
        Object observed = request.getAttribute(ATTRIBUTE);
        return observed instanceof Fields fields ? fields : null;
    }

    private static FieldObservation shape(JsonNode field, Pattern format) {
        String text = field.asText();
        boolean matchesFormat = format.matcher(text).matches();
        FieldShape shape;
        if (field.isMissingNode() || field.isNull()) shape = FieldShape.AUSENTE;
        else if (!field.isTextual()) shape = FieldShape.TIPO_INVALIDO;
        else if (text.isBlank()) shape = FieldShape.VAZIO;
        else shape = matchesFormat ? FieldShape.ESPERADO : FieldShape.FORMATO_INVALIDO;
        return new FieldObservation(shape, matchesFormat);
    }

    private static String loginFromDeviceLookup(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!path.startsWith(DEVICE_LOOKUP)) return null;
        try {
            String segment = path.substring(DEVICE_LOOKUP.length());
            if (segment.length() > 1200) return null;
            return safeLogin(UriUtils.decode(segment, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException invalidEncoding) {
            return null;
        }
    }

    private static String safeLogin(String value) {
        if (value == null || !LOGIN.matcher(value).matches() || value.matches("[A-Za-z0-9_-]{43}")
                || (value.startsWith("eyJ") && value.indexOf('.') > 0)) return null;
        return value;
    }

    private static String proofTime(String proof, Instant receivedAt) {
        if (proof == null || proof.isBlank()) return "prova ausente";
        if (proof.length() > 8192) return "formato inválido";
        try {
            var issuedAt = SignedJWT.parse(proof).getJWTClaimsSet().getIssueTime();
            if (issuedAt == null) return "ausente";
            long tolerance = MobileProofs.timeToleranceAt(receivedAt);
            if (issuedAt.toInstant().isBefore(receivedAt.minusSeconds(tolerance))) {
                return "mais de " + tolerance + " segundos atrás";
            }
            if (issuedAt.toInstant().isAfter(receivedAt.plusSeconds(tolerance))) {
                return "mais de " + tolerance + " segundos adiantado";
            }
            return "dentro da janela esperada";
        } catch (Exception invalidProof) {
            return "formato inválido";
        }
    }

    private static String allowed(String value, Pattern pattern) {
        return value != null && value.length() <= 64 && pattern.matcher(value).matches() ? value : null;
    }

    private static void append(StringBuilder details, String label, String value) {
        if (value != null) details.append('\n').append(label).append(' ').append(value);
    }

    record Fields(String login, FieldObservation loginShape, FieldObservation deviceShape, boolean publicKey) {}
    record FieldObservation(FieldShape shape, boolean matchesFormat) {}

    enum FieldShape {
        AUSENTE("ausente"),
        TIPO_INVALIDO("não textual"),
        VAZIO("vazio"),
        ESPERADO("formato esperado"),
        FORMATO_INVALIDO("formato inválido");

        private final String label;

        FieldShape(String label) {
            this.label = label;
        }
    }
}
