package com.confApi.mobile;

import com.confApi.carros.dto.CarroReservaDetalheDTO;
import com.confApi.geradorPdf.GeradorPDFService;
import com.confApi.geradorPdf.carro.GeradorCarroPDFModel;
import com.confApi.geradorPdf.carro.PlanoViagemReservaCarroPDF;
import com.confApi.geradorPdf.carro.ReservaCarroModelPDF;
import com.confApi.db.confManager.usuario.dto.UsuarioConfDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

@Component
final class MobileCarroPlano {
    private final MobileUpstream upstream;
    private final ObjectMapper mapper;
    private final GeradorPDFService pdf;

    MobileCarroPlano(MobileUpstream upstream, ObjectMapper mapper, GeradorPDFService pdf) {
        this.upstream = upstream;
        this.mapper = mapper;
        this.pdf = pdf;
    }

    void enviar(int id, int agencia, JsonNode pedido, MobileSessions.Session sessao) {
        String destinatario = email(pedido.path("emailPara").asText(), false);
        String copia = email(pedido.path("emailCopia").asText(), true);
        boolean semValores = pedido.path("semValores").asBoolean(false);
        JsonNode detalhe = upstream.call("manager", "carroReserva/detalhe/" + id, "GET", null);
        JsonNode reserva = detalhe.path("carroReserva");
        if (detalhe.path("codgReservaCarro").asInt() != id || !reserva.isObject()) throw indisponivel(404);
        int agenciaReserva = reserva.path("agencia").path("codgAgencia").asInt();
        int usuario = sessao.profile.path("id").asInt();
        JsonNode conta = upstream.call("manager", "usuario/findByLogin/" + sessao.login, "GET", null);
        int agenciaUsuario = conta.path("agencia").path("codgAgencia").asInt();
        boolean vinculo = agenciaUsuario > 0 ? agenciaUsuario == agencia
                : reserva.path("usuario").path("codgUsuario").asInt() == usuario;
        if (usuario <= 0 || conta.path("codgUsuario").asInt() != usuario || conta.path("status").asInt() != 1
                || agencia <= 0 || agenciaReserva != agencia || !vinculo) throw indisponivel(403);

        CarroReservaDetalheDTO dados;
        try { dados = mapper.convertValue(detalhe, CarroReservaDetalheDTO.class); }
        catch (IllegalArgumentException ex) { throw indisponivel(502); }
        var condutores = dados.getCondutores();
        var modelo = new ReservaCarroModelPDF(id, dados.getCarroReserva(), dados.getCarro(), dados.getCarroValor(),
                condutores == null || condutores.isEmpty() ? null : condutores.get(0), dados.getItens(), null, null, null);
        modelo.setObservacaoInterna(null);
        if (semValores) {
            modelo.setValorTotalReservaMarkup(null);
            modelo.setValorTarifaMarkup(null);
            modelo.setValorTaxas(null);
            modelo.setValorExtras(null);
            modelo.setValorMultaCancelamento(null);
            modelo.getAdicionais().forEach(adicional -> adicional.setTotal(null));
        }
        var ator = new UsuarioConfDto();
        ator.setCodgUsuario(usuario);
        ator.setNomeUsuario(conta.path("nomeCompleto").asText());
        ator.setEmails(conta.path("email").asText());
        ator.setAgencia(dados.getCarroReserva().getAgencia());
        var plano = new PlanoViagemReservaCarroPDF();
        plano.setEmailPara(destinatario);
        plano.setEmailCopia(copia);
        plano.setSemValores(semValores);
        plano.setAssunto("Plano de viagem · Reserva de carro");
        plano.setMensagem("Segue o plano de viagem da sua reserva de carro.");
        plano.setEmailsList(copia.isEmpty() || copia.equalsIgnoreCase(destinatario) ? destinatario : destinatario + ";" + copia);
        try { pdf.enviarCarroPDFConfirmado(new GeradorCarroPDFModel(modelo, ator, plano)); }
        catch (RestClientException ex) { throw new MobileFailure(502, "ENVIO_PLANO_NAO_CONFIRMADO"); }
    }

    static String email(String valor, boolean opcional) {
        String endereco = valor.strip();
        if (opcional && endereco.isEmpty()) return endereco;
        if (endereco.length() > 254 || !endereco.matches("[^\\s@;,&<>]+@[^\\s@;,&<>]+\\.[^\\s@;,&<>]+")) {
            throw new MobileFailure(400, "EMAIL_INVALIDO");
        }
        return endereco;
    }

    private static MobileFailure indisponivel(int status) { return new MobileFailure(status, "RESERVA_CARRO_INDISPONIVEL"); }
}
