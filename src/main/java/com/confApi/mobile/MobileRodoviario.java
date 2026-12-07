package com.confApi.mobile;

import com.confApi.db.confManager.rodoviario.RodoviarioManagerClient;
import com.confApi.db.confManager.usuario.dto.UsuarioConfDto;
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
import org.springframework.web.client.RestClientException;

import java.util.Map;

@Component
final class MobileRodoviario {
    private final MobileUpstream upstream;
    private final RodoviarioManagerClient manager;
    private final RodoviarioReservaService reservas;
    private final GeradorPDFService pdf;
    private final ObjectMapper mapper;

    MobileRodoviario(MobileUpstream upstream, RodoviarioManagerClient manager, RodoviarioReservaService reservas,
                      GeradorPDFService pdf, ObjectMapper mapper) {
        this.upstream = upstream;
        this.manager = manager;
        this.reservas = reservas;
        this.pdf = pdf;
        this.mapper = mapper;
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
        if (dados == null || !dados.isObject()) throw new MobileFailure(400, "DADOS_INVALIDOS");
        if ("reservar".equals(operacao) || "sincronizar".equals(operacao)) {
            JsonNode escopo = dados.path("dadosManager").path("reserva");
            if (escopo.path("codgUsuarioCriacao").asInt() != idUsuario || escopo.path("codgAgencia").asInt() != agencia
                    || escopo.path("codgSistema").asInt() != 8) throw new MobileFailure(403, "ESCOPO_OPERACAO_INVALIDO");
            // Confirma a credencial individual e o vínculo antes de realizar efeitos no fornecedor.
            filtro.add("size", "1");
            manager.crud(RodoviarioManagerClient.Recurso.reservas, null, HttpMethod.GET, null, filtro, token);
            RodoviarioCompraModel compra = mapper.convertValue(dados, RodoviarioCompraModel.class);
            return resposta(mapper.valueToTree("reservar".equals(operacao) ? reservas.reservar(compra, token) : reservas.reconciliar(compra, token)));
        }
        int id = dados.path("codgReservaRodoviario").asInt();
        if (id <= 0) throw new MobileFailure(400, "DADOS_INVALIDOS");
        var detalhe = manager.detalhe(id, token);
        if (detalhe == null || detalhe.getReserva() == null) throw new MobileFailure(404, "RESERVA_INDISPONIVEL");
        if (!Integer.valueOf(agencia).equals(detalhe.getReserva().getCodgAgencia())) throw new MobileFailure(403, "AGENCIA_DIVERGENTE");
        if ("plano".equals(operacao)) {
            enviarPlano(dados, mapper.valueToTree(detalhe), conta, idUsuario);
            return ResponseEntity.noContent().build();
        }
        RodoviarioConsultaRequest consulta = new RodoviarioConsultaRequest();
        consulta.setCodgReservaRodoviario(id);
        String email = mapper.valueToTree(detalhe).path("passageiros").path(0).path("email").asText(conta.path("email").asText());
        consulta.setConsulta(mapper.createObjectNode().put("sistema", "QueroPassagem").put("email", email));
        consulta.setMotivo(dados.path("motivo").asText());
        return resposta(mapper.valueToTree("consultarReserva".equals(operacao)
                ? reservas.consultarReserva(consulta, token) : reservas.cancelarReserva(consulta, token, false)));
    }

    private void enviarPlano(JsonNode dado, JsonNode detalhe, JsonNode conta, int idUsuario) {
        String para = MobileCarroPlano.email(dado.path("emailPara").asText(), false);
        String copia = MobileCarroPlano.email(dado.path("emailCopia").asText(), true);
        boolean semValores = dado.path("semValores").asBoolean(false);
        var modelo = new ReservaRodoviarioModelPDF(detalhe);
        var usuario = new UsuarioConfDto();
        usuario.setCodgUsuario(idUsuario);
        usuario.setNomeUsuario(conta.path("nomeCompleto").asText());
        usuario.setEmails(conta.path("email").asText());
        var plano = new PlanoViagemReservaRodoviarioPDF("Plano de viagem · Rodoviário", "Segue o plano de viagem da sua reserva.",
                para, copia, false, semValores, copia.isEmpty() || copia.equalsIgnoreCase(para) ? para : para + ";" + copia);
        try { pdf.popularRodoviarioPDF(new GeradorRodoviarioPDFModel(modelo, usuario, plano)); }
        catch (RestClientException ex) { throw new MobileFailure(502, "ENVIO_PLANO_NAO_CONFIRMADO"); }
    }

    static ResponseEntity<?> falha(RodoviarioIntegracaoException ex) {
        int status = ex.getStatus();
        if (status == 401) throw new MobileFailure(403, "CREDENCIAL_INDIVIDUAL_INDISPONIVEL");
        if (status < 400 || status > 599) status = 502;
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code", "OPERACAO_RODOVIARIA_" + status,
                "message", "Não foi possível concluir a operação rodoviária. Confira a situação da reserva."));
    }

    private static ResponseEntity<?> resposta(JsonNode resultado) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(MobileUpstream.sanitized(resultado));
    }
}
