package com.confApi.mobile;

import com.confApi.carros.dto.CarroReservaDetalheDTO;
import com.confApi.geradorPdf.GeradorPDFService;
import com.confApi.geradorPdf.carro.GeradorCarroPDFModel;
import com.confApi.geradorPdf.carro.PlanoViagemReservaCarroPDF;
import com.confApi.geradorPdf.carro.ReservaCarroModelPDF;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class MobileCarroPlano {
    private final MobileUpstream upstream;
    private final ObjectMapper mapper;
    private final GeradorPDFService pdf;
    private final MobileReservaEmail envios;
    private final String emailOperacao;

    MobileCarroPlano(MobileUpstream upstream, ObjectMapper mapper, GeradorPDFService pdf,
            MobileReservaEmail envios,
            @Value("${confianca.mobile.reserva-email.carro:carros@confiancaturismo.com.br}") String emailOperacao) {
        this.upstream = upstream;
        this.mapper = mapper;
        this.pdf = pdf;
        this.envios = envios;
        this.emailOperacao = emailOperacao;
    }

    void enviar(int id, int agencia, JsonNode pedido, MobileSessions.Session sessao) {
        var evento = MobileReservaEmail.Evento.doPedido(pedido);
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

        int status = reserva.path("statusReserva").asInt(-1);
        if ((evento == MobileReservaEmail.Evento.CRIACAO && status != 1)
                || (evento == MobileReservaEmail.Evento.CANCELAMENTO && status != 2)) {
            throw new MobileFailure(409, "RESERVA_CARRO_NAO_CONFIRMADA_PARA_ENVIO");
        }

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
        var agenciaEmail = MobileReservaEmail.agencia(upstream, agencia);
        modelo.setAgencia(agenciaEmail);
        var ator = MobileReservaEmail.usuario(conta, agenciaEmail);
        String destinatario = evento.automatico() ? null : email(pedido.path("emailPara").asText(), false).toLowerCase(java.util.Locale.ROOT);
        String copia = evento.automatico() ? null : email(pedido.path("emailCopia").asText(), true).toLowerCase(java.util.Locale.ROOT);
        String lista = evento.automatico() ? MobileReservaEmail.enderecos(ator.getEmails(), agenciaEmail.getEmail(), emailOperacao) : null;
        MobileReservaEmail.exigirEndereco(MobileReservaEmail.enderecos(destinatario, lista));
        var plano = new PlanoViagemReservaCarroPDF();
        plano.setEmailPara(destinatario);
        plano.setEmailCopia(copia);
        plano.setSemValores(semValores);
        String localizador = reserva.path("localizadorSistema").asText(reserva.path("localizadorLocadora").asText());
        plano.setAssunto((status == 2 ? "Cancelamento Reserva Carro - " : "Reserva Carro - ") + localizador);
        plano.setMensagem(status == 2 ? "Informamos que a reserva de veículo foi cancelada."
                : "Segue o plano de viagem da sua reserva de carro.");
        plano.setEmailsList(lista);
        envios.enviar("carro", id, evento, () -> pdf.enviarCarroPDFConfirmado(new GeradorCarroPDFModel(modelo, ator, plano)));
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
