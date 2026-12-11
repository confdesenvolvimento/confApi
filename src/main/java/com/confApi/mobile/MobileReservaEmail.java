package com.confApi.mobile;

import com.confApi.db.confManager.agencia.dto.Agencia;
import com.confApi.db.confManager.usuario.dto.UsuarioConfDto;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

@Component
final class MobileReservaEmail {
    private static final Pattern EMAIL = Pattern.compile("[^@\\s,;&<>]+@[^@\\s,;&<>]+\\.[^@\\s,;&<>]+");
    private static final int LIMITE_ENVIOS = 10_000;
    private final Set<String> emAndamento = new LinkedHashSet<>();
    private final Set<String> enviados = new LinkedHashSet<>();

    enum Evento {
        MANUAL, CRIACAO, CANCELAMENTO;

        static Evento doPedido(JsonNode pedido) {
            return switch (pedido.path("evento").asText("")) {
                case "" -> MANUAL;
                case "criacao" -> CRIACAO;
                case "cancelamento" -> CANCELAMENTO;
                default -> throw new MobileFailure(400, "EVENTO_EMAIL_INVALIDO");
            };
        }

        boolean automatico() { return this != MANUAL; }
    }

    void enviar(String produto, int id, Evento evento, Runnable operacao) {
        if (!evento.automatico()) {
            transmitir(operacao);
            return;
        }
        String chave = produto + "/" + id + "/" + evento;
        synchronized (this) {
            if (enviados.contains(chave)) return;
            if (!emAndamento.add(chave)) throw new MobileFailure(409, "ENVIO_EM_ANDAMENTO");
        }
        try {
            transmitir(operacao);
            synchronized (this) {
                enviados.add(chave);
                if (enviados.size() > LIMITE_ENVIOS) enviados.remove(enviados.iterator().next());
            }
        } finally {
            synchronized (this) { emAndamento.remove(chave); }
        }
    }

    private static void transmitir(Runnable operacao) {
        try { operacao.run(); }
        catch (RestClientException ex) { throw new MobileFailure(502, "ENVIO_PLANO_NAO_CONFIRMADO"); }
    }

    static JsonNode conta(MobileUpstream upstream, MobileSessions.Session sessao, int agencia, int criador) {
        int usuario = sessao.profile.path("id").asInt();
        JsonNode conta = upstream.call("manager", "usuario/findByLogin/" + sessao.login, "GET", null);
        int agenciaUsuario = conta.path("agencia").path("codgAgencia").asInt();
        if (usuario <= 0 || agencia <= 0 || conta.path("codgUsuario").asInt() != usuario
                || conta.path("status").asInt() != 1
                || (agenciaUsuario > 0 ? agenciaUsuario != agencia : usuario != criador)) {
            throw new MobileFailure(403, "RESERVA_INDISPONIVEL");
        }
        return conta;
    }

    static Agencia agencia(MobileUpstream upstream, int id) {
        JsonNode registro = upstream.call("manager", "agencia/por-codigo-interno/" + id, "GET", null);
        if (registro.path("codgAgencia").asInt() != id) throw new MobileFailure(502, "AGENCIA_INDISPONIVEL");
        Agencia agencia = new Agencia(id);
        agencia.setNomeAgencia(registro.path("nomeAgencia").asText(null));
        agencia.setLogomarca(registro.path("logomarca").asText(null));
        agencia.setEmail(registro.path("email").asText(null));
        agencia.setTelefone(registro.path("telefone").asText(null));
        agencia.setEndereco(registro.path("endereco").asText(null));
        return agencia;
    }

    static UsuarioConfDto usuario(JsonNode conta, Agencia agencia) {
        UsuarioConfDto usuario = new UsuarioConfDto();
        usuario.setCodgUsuario(conta.path("codgUsuario").asInt());
        usuario.setNomeUsuario(conta.path("nomeCompleto").asText());
        usuario.setEmails(enderecos(conta.path("email").asText(null)));
        usuario.setAgencia(agencia);
        return usuario;
    }

    static String enderecos(String... valores) {
        return String.join(";", Arrays.stream(valores)
                .filter(java.util.Objects::nonNull)
                .flatMap(valor -> Arrays.stream(valor.split("[;,]")))
                .map(String::strip)
                .filter(email -> email.length() <= 254 && EMAIL.matcher(email).matches())
                .map(email -> email.toLowerCase(Locale.ROOT))
                .distinct().toList());
    }

    static void exigirEndereco(String enderecos) {
        if (enderecos.isBlank()) throw new MobileFailure(400, "DESTINATARIO_EMAIL_INDISPONIVEL");
    }
}
