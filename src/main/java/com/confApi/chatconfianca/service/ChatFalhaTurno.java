package com.confApi.chatconfianca.service;

import com.confApi.chatgpt.service.ChatService;
import com.confApi.chatgpt.service.OpenAiUnavailableException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.net.ssl.SSLException;

/** Diagnóstico técnico de um turno sem copiar mensagens nem respostas de integração. */
record ChatFalhaTurno(String codigo, String resultado, String tipo, String pontosDoCodigo) {
    private static final Pattern CODIGO_OPENAI = Pattern.compile(
            "OPENAI_(?:(?:RESPONSES_)?HTTP_[1-5][0-9]{2}|EMPTY_RESPONSE|INVALID_JSON|INVALID_RESPONSE|MISSING_COMPLETION)");

    static ChatFalhaTurno de(String etapa, Exception erro) {
        Throwable causa = erro;
        if (erro instanceof ChatService.ClassificacaoIndisponivel classificacao) {
            etapa = "CLASSIFICACAO";
            causa = classificacao.getCause();
        }
        String pontos = Arrays.stream(causa.getStackTrace())
                .filter(ponto -> ponto.getClassName().startsWith("com.confApi."))
                .limit(5)
                .map(StackTraceElement::toString)
                .collect(Collectors.joining(","));
        String resultado = causa instanceof IOException ? "ERRO_INTEGRACAO" : "ERRO_INTERNO";
        return new ChatFalhaTurno(etapa + "_" + detalhe(causa), resultado, causa.getClass().getName(), pontos);
    }

    private static String detalhe(Throwable causa) {
        if (causa instanceof OpenAiUnavailableException) {
            String codigo = causa.getMessage();
            return codigo != null && CODIGO_OPENAI.matcher(codigo).matches() ? codigo : "OPENAI_INDISPONIVEL";
        }
        if (causa instanceof SocketTimeoutException) return "TIMEOUT";
        if (causa instanceof UnknownHostException) return "DNS";
        if (causa instanceof ConnectException) return "CONEXAO";
        if (causa instanceof SSLException) return "TLS";
        if (causa instanceof InterruptedIOException) return "IO_INTERROMPIDA";
        return causa instanceof IOException ? "IO_FALHOU" : "FALHA_INTERNA";
    }
}
