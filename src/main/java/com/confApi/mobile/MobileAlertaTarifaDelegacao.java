package com.confApi.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class MobileAlertaTarifaDelegacao {
    private MobileAlertaTarifaDelegacao() {}

    static Map<String, String> headers(MobileSessions.Session sessao, String agenciaRecebida, String unidadeRecebida,
                                       String metodo, String caminho, long instante, String segredo) {
        JsonNode perfil = sessao.profile;
        String usuario = id(perfil.path("id").asText());
        String agencia = id(agenciaRecebida);
        String unidade = unidadeRecebida == null ? "" : id(unidadeRecebida);
        if (usuario.isEmpty()) throw new MobileFailure(403, "USUARIO_DIVERGENTE");
        if (agencia.isEmpty() || unidadeRecebida != null && unidade.isEmpty()) {
            throw new MobileFailure(400, "ESCOPO_OPERACAO_INVALIDO");
        }

        String agenciaPerfil = id(perfil.path("agencia").path("codgAgencia").asText());
        if (agenciaPerfil.isEmpty()) agenciaPerfil = id(perfil.path("agencia").path("id").asText());
        if (!agenciaPerfil.isEmpty() && !agenciaPerfil.equals(agencia)) {
            throw new MobileFailure(403, "AGENCIA_DIVERGENTE");
        }

        String timestamp = Long.toString(instante);
        String mensagem = String.join("\n", usuario, agencia, unidade, metodo, "/" + caminho, timestamp);
        Map<String, String> headers = new HashMap<>();
        headers.put("X-Agencia-Id", agencia);
        if (!unidade.isEmpty()) headers.put("X-Unidade-Id", unidade);
        headers.put("X-Alerta-Mobile-Usuario", usuario);
        headers.put("X-Alerta-Mobile-Timestamp", timestamp);
        headers.put("X-Alerta-Mobile-Assinatura", assinar(mensagem, segredo));
        return Map.copyOf(headers);
    }

    private static String id(String valor) {
        if (valor == null || !valor.matches("[1-9][0-9]{0,9}")) return "";
        return Long.parseLong(valor) <= Integer.MAX_VALUE ? valor : "";
    }

    private static String assinar(String mensagem, String segredo) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(mensagem.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new MobileFailure(503, "CONFIGURACAO_INDISPONIVEL");
        }
    }
}
