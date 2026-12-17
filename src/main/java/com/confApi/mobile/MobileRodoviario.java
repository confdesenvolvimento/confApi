package com.confApi.mobile;

import com.confApi.db.confManager.rodoviario.RodoviarioManagerClient;
import com.confApi.geradorPdf.GeradorPDFService;
import com.confApi.geradorPdf.rodoviario.GeradorRodoviarioPDFModel;
import com.confApi.geradorPdf.rodoviario.PlanoViagemReservaRodoviarioPDF;
import com.confApi.geradorPdf.rodoviario.ReservaRodoviarioModelPDF;
import com.confApi.rodoviario.RodoviarioIntegracaoException;
import com.confApi.rodoviario.RodoviarioReservaService;
import com.confApi.rodoviario.dto.RodoviarioCompraModel;
import com.confApi.rodoviario.dto.RodoviarioConsultaRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;

import java.util.Map;

@Component
final class MobileRodoviario {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(MobileRodoviario.class);
    private final MobileUpstream upstream;
    private final RodoviarioManagerClient manager;
    private final RodoviarioReservaService reservas;
    private final GeradorPDFService pdf;
    private final ObjectMapper mapper;
    private final MobileReservaEmail envios;
    private final MobileRodoviarioPreReserva previas;

    MobileRodoviario(MobileUpstream upstream, RodoviarioManagerClient manager, RodoviarioReservaService reservas,
                      GeradorPDFService pdf, ObjectMapper mapper, MobileReservaEmail envios,
                      MobileRodoviarioPreReserva previas) {
        this.upstream = upstream;
        this.manager = manager;
        this.reservas = reservas;
        this.pdf = pdf;
        this.mapper = mapper;
        this.envios = envios;
        this.previas = previas;
    }

    ResponseEntity<?> operar(String operacao, int agencia, MobileSessions.Session sessao, JsonNode dados) {
        String token = MobileUpstream.identidadeIndividual(sessao).get("X-Usuario-Token");
        int idUsuario = sessao.profile.path("id").asInt();
        JsonNode conta = upstream.call("manager", "usuario/findByLogin/" + sessao.login, "GET", null);
        if (idUsuario <= 0 || idUsuario != conta.path("codgUsuario").asInt() || conta.path("status").asInt() != 1) {
            throw new MobileFailure(403, "USUARIO_DIVERGENTE");
        }
        int agenciaUsuario = conta.path("agencia").path("codgAgencia").asInt();
        if (agenciaUsuario > 0 && agenciaUsuario != agencia) throw new MobileFailure(403, "AGENCIA_DIVERGENTE");
        var filtro = new LinkedMultiValueMap<String, String>();
        filtro.add("codgAgencia", String.valueOf(agencia));
        if ("findAllReservas".equals(operacao)) {
            filtro.add("size", "100");
            return resposta(manager.crud(RodoviarioManagerClient.Recurso.reservas, null, HttpMethod.GET, null, filtro, token));
        }
        if ("preReservas".equals(operacao)) return resposta(previas.listar(agencia));
        if (dados == null || !dados.isObject()) throw new MobileFailure(400, "DADOS_INVALIDOS");
        if ("consultarPreReserva".equals(operacao)) {
            return resposta(previas.consultar(dados.path("protocolo").asText(), agencia, token));
        }
        if ("pagarPreReserva".equals(operacao)) {
            return resposta(previas.pagar(dados.path("protocolo").asText(), agencia, token, dados.get("recebimento")));
        }
        if (java.util.Set.of("reservar", "sincronizar", "preReservar").contains(operacao)) {
            JsonNode escopo = dados.path("dadosManager").path("reserva");
            if (escopo.path("codgUsuarioCriacao").asInt() != idUsuario || escopo.path("codgAgencia").asInt() != agencia
                    || escopo.path("codgSistema").asInt() != 8) throw new MobileFailure(403, "ESCOPO_OPERACAO_INVALIDO");
            // Confirma a credencial individual e o vínculo antes de realizar efeitos no fornecedor.
            filtro.add("size", "1");
            manager.crud(RodoviarioManagerClient.Recurso.reservas, null, HttpMethod.GET, null, filtro, token);
            RodoviarioCompraModel compra = mapper.convertValue(dados, RodoviarioCompraModel.class);
            if ("preReservar".equals(operacao)) return resposta(previas.criar(compra, agencia, idUsuario));
            return resposta(mapper.valueToTree("reservar".equals(operacao)
                    ? reservas.reservar(compra, token, true) : reservas.reconciliar(compra, token)));
        }
        int id = dados.path("codgReservaRodoviario").asInt();
        if (id <= 0) throw new MobileFailure(400, "DADOS_INVALIDOS");
        var detalhe = manager.detalhe(id, token);
        if (detalhe == null || detalhe.getReserva() == null) throw new MobileFailure(404, "RESERVA_INDISPONIVEL");
        if (!Integer.valueOf(agencia).equals(detalhe.getReserva().getCodgAgencia())) throw new MobileFailure(403, "AGENCIA_DIVERGENTE");
        if ("plano".equals(operacao)) {
            enviarPlano(dados, mapper.valueToTree(detalhe), conta, id, agencia, token);
            return ResponseEntity.noContent().build();
        }
        if (!java.util.Set.of("consultarReserva", "cancelarReserva").contains(operacao)) {
            throw new MobileFailure(404, "OPERACAO_INDISPONIVEL");
        }
        RodoviarioConsultaRequest consulta = new RodoviarioConsultaRequest();
        consulta.setCodgReservaRodoviario(id);
        String email = emailCompra(mapper.valueToTree(detalhe));
        if (email.isBlank()) email = MobileReservaEmail.enderecos(conta.path("email").asText());
        if (email.isBlank()) throw new MobileFailure(422, "EMAIL_COMPRA_INDISPONIVEL");
        email = email.split(";", 2)[0];
        consulta.setConsulta(mapper.createObjectNode().put("sistema", "QueroPassagem").put("email", email));
        consulta.setMotivo(dados.path("motivo").asText());
        return resposta(mapper.valueToTree("consultarReserva".equals(operacao)
                ? reservas.consultarReserva(consulta, token) : reservas.cancelarReserva(consulta, token, false)));
    }

    private void enviarPlano(JsonNode dado, JsonNode detalhe, JsonNode conta, int id, int agenciaId, String token) {
        var evento = MobileReservaEmail.Evento.doPedido(dado);
        JsonNode reserva = detalhe.path("reserva");
        int status = reserva.path("status").asInt(-1);
        boolean emitida = status == 1 || (status == 0 && reserva.hasNonNull("dataEmissao"));
        if ((evento == MobileReservaEmail.Evento.CRIACAO && !emitida)
                || (evento == MobileReservaEmail.Evento.CANCELAMENTO && status != 2)) {
            throw new MobileFailure(409, "RESERVA_RODOVIARIA_NAO_CONFIRMADA_PARA_ENVIO");
        }
        var agencia = MobileReservaEmail.agencia(upstream, agenciaId);
        String para = evento.automatico() ? emailCompra(detalhe)
                : MobileCarroPlano.email(dado.path("emailPara").asText(), false);
        String copia = evento.automatico() ? MobileReservaEmail.enderecos(agencia.getEmail())
                : MobileCarroPlano.email(dado.path("emailCopia").asText(), true);
        MobileReservaEmail.exigirEndereco(para);
        var usuario = MobileReservaEmail.usuario(conta, agencia);
        var modelo = new ReservaRodoviarioModelPDF(detalhe, mapper.valueToTree(usuario));
        String assunto = (status == 2 ? "Cancelamento Reserva Rodoviária - " : "Plano de viagem - Reserva Rodoviária ")
                + modelo.getLocalizador();
        String mensagem = status == 2 ? "Informamos que a reserva rodoviária foi cancelada."
                : "Segue em anexo o plano de viagem da reserva rodoviária.";
        var plano = new PlanoViagemReservaRodoviarioPDF(assunto, mensagem,
                para, copia, false, dado.path("semValores").asBoolean(false), null);
        envios.enviar("rodoviario", id, evento, () -> {
            pdf.popularRodoviarioPDF(new GeradorRodoviarioPDFModel(modelo, usuario, plano));
            try {
                String destinatarios = MobileReservaEmail.enderecos(para, copia);
                manager.trocar("reservaRodoviario/" + id + "/historico", HttpMethod.POST,
                        Map.of("descricao", "Plano de viagem enviado para: " + destinatarios), null, token, Void.class, true);
            } catch (RuntimeException ex) {
                LOG.warn("Plano rodoviário enviado, mas histórico indisponível para a reserva {}.", id);
            }
        });
    }

    private static String emailCompra(JsonNode detalhe) {
        for (JsonNode origem : java.util.List.of(detalhe.path("reserva"), detalhe, detalhe.path("emissao"), detalhe.path("consulta"))) {
            String email = MobileReservaEmail.enderecos(origem.path("emailCompra").asText(null), origem.path("email").asText(null));
            if (!email.isBlank()) return email.split(";", 2)[0];
        }
        for (JsonNode passageiro : detalhe.path("passageiros")) {
            String email = MobileReservaEmail.enderecos(passageiro.path("email").asText(null));
            if (!email.isBlank()) return email.split(";", 2)[0];
        }
        return "";
    }

    static ResponseEntity<?> falha(RodoviarioIntegracaoException ex) {
        int status = ex.getStatus();
        if (status == 401) throw new MobileFailure(403, "CREDENCIAL_INDIVIDUAL_INDISPONIVEL");
        String codigo = ex.getResposta().path("codigo").asText();
        if (status == 409 && ("RODOVIARIO_VINCULADO_PACOTE".equals(codigo)
                || "CANCELAMENTO_EM_CONFERENCIA".equals(codigo))) {
            String mensagem = "RODOVIARIO_VINCULADO_PACOTE".equals(codigo)
                    ? "Desvincule o rodoviário do pacote antes de cancelar ou estornar."
                    : "O cancelamento rodoviário está em conferência. Consulte a reserva antes de repetir.";
            return ResponseEntity.status(409).cacheControl(CacheControl.noStore()).body(Map.of("code", codigo, "message", mensagem));
        }
        if ("COMPRA_NAO_LOCALIZADA_POR_REFERENCIA".equals(codigo)) {
            return ResponseEntity.status(409).cacheControl(CacheControl.noStore()).body(Map.of(
                    "code", "COMPRA_NAO_LOCALIZADA_POR_REFERENCIA",
                    "message", "Compra ainda não localizada pelo fornecedor. Confira novamente ou consulte o suporte antes de repetir o pagamento."));
        }
        if (status < 400 || status > 599) status = 502;
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code", "OPERACAO_RODOVIARIA_" + status,
                "message", "Não foi possível concluir a operação rodoviária. Confira a situação da reserva."));
    }

    private static ResponseEntity<?> resposta(JsonNode resultado) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(MobileUpstream.sanitized(resultado));
    }
}
