package com.confApi.mobile;

import com.confApi.geradorPdf.GeradorPDFService;
import com.confApi.geradorPdf.seguro.GeradorSeguroPDFModel;
import com.confApi.geradorPdf.seguro.PlanoViagemReservaSeguroPDF;
import com.confApi.geradorPdf.seguro.ReservaSeguroModelPDF;
import com.confApi.geradorPdf.seguro.ReservaSeguroModelPDF.ContatoEmergenciaSeguroPDF;
import com.confApi.geradorPdf.seguro.ReservaSeguroModelPDF.CoberturaSeguroPDF;
import com.confApi.geradorPdf.seguro.ReservaSeguroModelPDF.RecebimentoSeguroPDF;
import com.confApi.geradorPdf.seguro.ReservaSeguroModelPDF.SeguradoSeguroPDF;
import com.confApi.seguros.SegurosService;
import com.confApi.seguros.dto.SeguradoDTO;
import com.confApi.seguros.dto.SeguroReservaDTO;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.Date;
import org.springframework.stereotype.Component;

@Component
final class MobileSeguroPlano {
    private final MobileUpstream upstream;
    private final SegurosService seguros;
    private final GeradorPDFService pdf;
    private final MobileReservaEmail envios;

    MobileSeguroPlano(MobileUpstream upstream, SegurosService seguros, GeradorPDFService pdf, MobileReservaEmail envios) {
        this.upstream = upstream;
        this.seguros = seguros;
        this.pdf = pdf;
        this.envios = envios;
    }

    void enviar(int id, JsonNode pedido, MobileSessions.Session sessao) {
        var evento = MobileReservaEmail.Evento.doPedido(pedido);
        JsonNode registro = upstream.call("manager", "seguroReserva/findById/" + id, "GET", null);
        String localizador = registro.path("localizador").asText("");
        if (registro.path("codgReservaSeguro").asInt() != id || localizador.isBlank()) {
            throw new MobileFailure(404, "RESERVA_INDISPONIVEL");
        }
        int agenciaId = registro.path("codgAgencia").path("codgAgencia").asInt();
        JsonNode conta = MobileReservaEmail.conta(upstream, sessao, agenciaId,
                registro.path("codgUsuarioCriacao").path("codgUsuario").asInt());
        int status = registro.path("status").asInt(-1);
        if ((status != 1 && status != 2)
                || (evento == MobileReservaEmail.Evento.CRIACAO && (status != 1
                    || !localizador.equalsIgnoreCase(pedido.path("localizador").asText())))
                || (evento == MobileReservaEmail.Evento.CANCELAMENTO && status != 2)) {
            throw new MobileFailure(409, "RESERVA_SEGURO_NAO_CONFIRMADA_PARA_ENVIO");
        }
        envios.enviar("seguro", id, evento, () -> enviarPlano(id, status, localizador, pedido, conta, agenciaId, evento));
    }

    private void enviarPlano(int id, int status, String localizador, JsonNode pedido, JsonNode conta, int agenciaId,
            MobileReservaEmail.Evento evento) {
        SeguroReservaDTO reserva = seguros.carregarReserva(localizador);
        if (reserva == null || !Integer.valueOf(id).equals(reserva.getCodgReservaSeguro())
                || !Integer.valueOf(agenciaId).equals(reserva.getCodgAgencia())
                || !Integer.valueOf(status).equals(reserva.getStatus()) || reserva.getSegurados() == null
                || reserva.getSegurados().isEmpty() || reserva.getCobertura() == null) {
            throw new MobileFailure(409, "DADOS_SEGURO_INCOMPLETOS");
        }
        var agencia = MobileReservaEmail.agencia(upstream, agenciaId);
        var ator = MobileReservaEmail.usuario(conta, agencia);
        ReservaSeguroModelPDF modelo = montar(reserva);
        boolean cancelada = status == 2;
        String para = evento.automatico() ? null : MobileCarroPlano.email(pedido.path("emailPara").asText(), false);
        String copia = evento.automatico() ? null : MobileCarroPlano.email(pedido.path("emailCopia").asText(), true);
        String lista = evento.automatico() ? MobileReservaEmail.enderecos(ator.getEmails(), agencia.getEmail()) : null;
        String destinatarios = MobileReservaEmail.enderecos(para, lista);
        MobileReservaEmail.exigirEndereco(destinatarios);
        if (evento.automatico()) {
            String[] partes = destinatarios.split(";", 2);
            para = partes[0];
            lista = partes.length == 2 ? partes[1] : null;
        }
        String assunto = (cancelada ? "Cancelamento Reserva Seguro - " : "Reserva Seguro - ") + localizador;
        String mensagem = cancelada ? "Informamos que a reserva de seguro foi cancelada."
                : "Segue o comprovante da reserva de seguro conforme solicitado.";
        var plano = new PlanoViagemReservaSeguroPDF(assunto, mensagem, para, copia, false,
                pedido.path("semValores").asBoolean(false), lista);
        pdf.enviarSeguroPDFConfirmado(new GeradorSeguroPDFModel(modelo, ator, plano));
    }

    private static ReservaSeguroModelPDF montar(SeguroReservaDTO reserva) {
        ReservaSeguroModelPDF modelo = new ReservaSeguroModelPDF();
        modelo.setCodgReservaSeguroDB(reserva.getCodgReservaSeguro().longValue());
        modelo.setLocalizador(reserva.getLocalizador());
        modelo.setStatus(reserva.getStatus());
        modelo.setDataCriacao(reserva.getDataCriacao());
        modelo.setDataEmissao(reserva.getDataEmissao());
        modelo.setDataCancelamento(reserva.getDataCancelamento());
        modelo.setDataInicioCobertura(reserva.getDataInicioCobertura());
        modelo.setDataFinalCobertura(reserva.getDataFinalCobertura());
        modelo.setStatusPagamentoCliente(reserva.getStatusPagamentoCliente());
        modelo.setNomeAgencia(reserva.getNomeAgencia());
        modelo.setNomeUsuario(reserva.getNomeUsuario());
        modelo.setValorTotal(decimal(reserva.getValorTotalReservaMarkup()));
        var cobertura = reserva.getCobertura();
        modelo.setCobertura(new CoberturaSeguroPDF(cobertura.getFornecedor(), cobertura.getIdPlano(),
                cobertura.getNomePlano(), cobertura.getUrlLogo()));
        modelo.setSegurados(reserva.getSegurados().stream().map(MobileSeguroPlano::segurado).toList());
        if (reserva.getRecebimentos() != null) {
            modelo.setRecebimentos(reserva.getRecebimentos().stream().map(pagamento -> new RecebimentoSeguroPDF(
                    pagamento.getCodgFormaPagamento(), pagamento.getNomeFormaPagamento(), pagamento.getStatusRecebimento(),
                    null, pagamento.getDataRecebimento(), decimal(pagamento.getValorEntrada()),
                    decimal(pagamento.getValorPagamento()), null, null)).toList());
        }
        var contato = reserva.getContatoEmergencia();
        if (contato != null) modelo.setContatoEmergencia(new ContatoEmergenciaSeguroPDF(
                contato.getNome(), contato.getTelefone(), contato.getEmail()));
        return modelo;
    }

    private static SeguradoSeguroPDF segurado(SeguradoDTO segurado) {
        Date nascimento = null;
        if (segurado.getNascimento() != null && segurado.getNascimento().matches("\\d{4}-\\d{2}-\\d{2}")) {
            nascimento = java.sql.Date.valueOf(segurado.getNascimento());
        }
        return new SeguradoSeguroPDF(segurado.getNome(), segurado.getSobrenome(), segurado.getSexo(), segurado.getCpf(),
                nascimento, segurado.getTelefone(), segurado.getEmail(), segurado.getNumeroApolice(),
                segurado.getEndpointPdf(), segurado.getPaisDestino());
    }

    private static BigDecimal decimal(Double valor) { return valor == null ? null : BigDecimal.valueOf(valor); }
}
