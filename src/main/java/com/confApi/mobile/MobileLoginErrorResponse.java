package com.confApi.mobile;

import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestControllerAdvice(assignableTypes = MobileApi.class)
class MobileLoginErrorResponse implements ResponseBodyAdvice<Object> {
    private static final String IDENTIFICATION = "/api/mobile/identificar";
    private static final String LOGIN = "/api/mobile/entrar";
    private static final String RECOGNITION = "/api/mobile/services/manager/dispositivo/reconhecer";

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converter) {
        return returnType.hasMethodAnnotation(ExceptionHandler.class);
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType mediaType,
                                  Class<? extends HttpMessageConverter<?>> converter,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (!(body instanceof Map<?, ?> error) || !(error.get("code") instanceof String code)
                || !(request instanceof ServletServerHttpRequest servlet)) {
            return body;
        }
        HttpServletRequest incoming = servlet.getServletRequest();
        String path = incoming.getRequestURI().substring(incoming.getContextPath().length());
        boolean identification = "POST".equals(incoming.getMethod()) && IDENTIFICATION.equals(path);
        boolean login = "POST".equals(incoming.getMethod()) && LOGIN.equals(path);
        boolean lookup = "GET".equals(incoming.getMethod())
                && path.matches(MobileLoginDiagnostics.DEVICE_LOOKUP + "[^/]+");
        boolean recognition = "POST".equals(incoming.getMethod()) && RECOGNITION.equals(path);
        boolean sendingCode = "POST".equals(incoming.getMethod()) && "/api/mobile/codigo/enviar".equals(path);
        if (!identification && !login && !lookup && !recognition && !sendingCode) return body;

        return switch (code) {
            case "DADOS_INVALIDOS" -> invalidInput(incoming, code);
            case "PROVA_INVALIDA" -> invalidProof(incoming, code, identification || login);
            case "ACESSO_INVALIDO" -> identification || login ? accessRejected(code, identification) : body;
            case "CANAL_INDISPONIVEL" -> sendingCode ? codeSendError(code, "channel", "Canal habilitado.",
                    "O canal escolhido está indisponível para envio do código.") : body;
            case "CONTATO_INDISPONIVEL" -> sendingCode ? codeSendError(code, "contato", "Contato cadastrado e válido.",
                    "O contato cadastrado pode estar ausente ou em formato inválido.") : body;
            case "AGUARDE_PARA_REENVIAR", "AGUARDE_PARA_TENTAR_NOVAMENTE" -> sendingCode
                    ? codeSendError(code, "tentativa", "Intervalo de reenvio respeitado.",
                            "O reenvio está temporariamente limitado. Aguarde antes de tentar de novo.") : body;
            case "INTEGRACAO_INDISPONIVEL", "AUTENTICACAO_INTEGRACAO_INDISPONIVEL" -> sendingCode
                    ? codeSendError(code, "envio", "Serviço de envio disponível.",
                            "A ConfApi não conseguiu concluir a comunicação com a integração de envio.") : body;
            default -> body;
        };
    }

    private LoginError codeSendError(String code, String field, String expected, String explanation) {
        return new LoginError(code, List.of(new RejectedField(field, code, expected)), List.of(explanation));
    }

    private LoginError invalidInput(HttpServletRequest request, String code) {
        List<RejectedField> rejected = new ArrayList<>();
        var observed = MobileLoginDiagnostics.fields(request);
        if (observed != null) {
            addRejected(rejected, "login", observed.loginShape(),
                    "De 1 a 100 letras, números, pontos, sublinhados, arrobas ou hífens.");
            addRejected(rejected, "deviceId", observed.deviceShape(),
                    "Identificador da instalação com 36 caracteres hexadecimais ou hífens.");
        }
        if (rejected.isEmpty()) {
            rejected.add(new RejectedField("requisicao", "DADOS_INVALIDOS", "Dados válidos para esta etapa do login."));
        }
        return new LoginError(code, rejected, List.of(
                "Um campo obrigatório pode estar ausente, vazio ou em formato inválido."));
    }

    private void addRejected(List<RejectedField> rejected, String field, MobileLoginDiagnostics.FieldObservation observation,
                             String expected) {
        if (!observation.matchesFormat()) {
            rejected.add(new RejectedField(field, observation.shape().name(), expected));
        }
    }

    private LoginError invalidProof(HttpServletRequest request, String code, boolean publicKey) {
        if (publicKey) {
            return new LoginError(code, List.of(new RejectedField("publicJwk", "CHAVE_INVALIDA", "Chave pública EC P-256.")),
                    List.of("A chave pública enviada pode estar malformada ou ser incompatível com o app."));
        }
        String proof = request.getHeader("DPoP");
        String reason = proof == null || proof.isBlank() ? "AUSENTE" : "PROVA_INVALIDA";
        return new LoginError(code, List.of(new RejectedField("DPoP", reason, "Prova de segurança vinculada à sessão.")),
                List.of("A prova pode estar ausente ou malformada.", "O horário do aparelho pode estar incorreto.",
                        "A prova pode não corresponder à sessão ou ao endereço da API."));
    }

    private LoginError accessRejected(String code, boolean identification) {
        return identification
                ? new LoginError(code, List.of(new RejectedField("login", code, "Login válido e ativo.")),
                        List.of("O login pode estar incorreto ou inativo.", "O serviço de usuários pode ter devolvido um perfil inválido."))
                : new LoginError(code, List.of(new RejectedField("credenciais", code, "Credenciais válidas de uma conta ativa.")),
                        List.of("As credenciais podem estar incorretas ou a conta indisponível para autenticação."));
    }

    record LoginError(String code, List<RejectedField> camposRejeitados, List<String> possiveisErros) {}
    record RejectedField(String campo, String motivo, String esperado) {}
}
