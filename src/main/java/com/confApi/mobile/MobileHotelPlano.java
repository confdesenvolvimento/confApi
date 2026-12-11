package com.confApi.mobile;

import com.confApi.db.confManager.hotel.model.ReservaHotelModel;
import com.confApi.db.confManager.hotel.model.TarifaHotel;
import com.confApi.db.confManager.hotelQuartoValor.HotelQuartoValor;
import com.confApi.db.confManager.reservaHotel.dto.ReservaHotel;
import com.confApi.db.confManager.usuario.Usuario;
import com.confApi.geradorPdf.GeradorPDFService;
import com.confApi.geradorPdf.hotel.EnvioReservaHotelPDF;
import com.confApi.geradorPdf.hotel.PlanoViagemReservaHotelPDF;
import com.confApi.geradorPdf.hotel.ReservaHotelModelPDF;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class MobileHotelPlano {
    private final MobileUpstream upstream;
    private final ObjectMapper mapper;
    private final GeradorPDFService pdf;
    private final MobileReservaEmail envios;
    private final String emailOperacao;

    MobileHotelPlano(MobileUpstream upstream, ObjectMapper mapper, GeradorPDFService pdf,
            MobileReservaEmail envios,
            @Value("${confianca.mobile.reserva-email.hotel:hoteis@confiancaturismo.com.br}") String emailOperacao) {
        this.upstream = upstream;
        this.mapper = mapper;
        this.pdf = pdf;
        this.envios = envios;
        this.emailOperacao = emailOperacao;
    }

    void enviar(int id, JsonNode pedido, MobileSessions.Session sessao) {
        var evento = MobileReservaEmail.Evento.doPedido(pedido);
        JsonNode registro = upstream.call("manager", "reservaHotel/" + id, "GET", null);
        String localizador = registro.path("localizador").asText("");
        if (registro.path("codgReservaHotel").asInt() != id || localizador.isBlank()) {
            throw new MobileFailure(404, "RESERVA_INDISPONIVEL");
        }
        int agenciaId = registro.path("codgAgencia").path("codgAgencia").asInt();
        JsonNode criador = registro.path("codgUsuarioCriacao");
        JsonNode conta = MobileReservaEmail.conta(upstream, sessao, agenciaId, criador.path("codgUsuario").asInt());
        int status = registro.path("status").asInt(-1);
        if ((status != 0 && status != 1 && status != 2)
                || (evento == MobileReservaEmail.Evento.CRIACAO && (status != 1
                    || !localizador.equalsIgnoreCase(pedido.path("localizador").asText())
                    || !registro.path("observacaoOmnibees").asText("").isBlank()
                    || !registro.path("divergenciasOperacao").isEmpty()))
                || (evento == MobileReservaEmail.Evento.CANCELAMENTO && status != 2)) {
            throw new MobileFailure(409, "RESERVA_HOTEL_NAO_CONFIRMADA_PARA_ENVIO");
        }
        if (evento == MobileReservaEmail.Evento.CANCELAMENTO) {
            for (JsonNode recebimento : registro.path("recebimentos")) {
                if (recebimento.path("status").asInt(-1) != 0) {
                    throw new MobileFailure(409, "CANCELAMENTO_PAGAMENTO_PENDENTE");
                }
            }
        }
        envios.enviar("hotel", id, evento, () -> enviarPlano(registro, pedido, conta, agenciaId, evento));
    }

    private void enviarPlano(JsonNode registro, JsonNode pedido, JsonNode conta, int agenciaId,
            MobileReservaEmail.Evento evento) {
        ReservaHotel hotel = mapper.convertValue(registro, ReservaHotel.class);
        if (hotel.getCodgHotel() == null || hotel.getCodgSistema() == null || hotel.getHotelQuartoValorList() == null
                || hotel.getHotelQuartoValorList().isEmpty()) {
            throw new MobileFailure(409, "DADOS_HOTEL_INCOMPLETOS");
        }
        // O serviço de e-mail usa apenas o nome e o login do criador para identificação no PDF.
        Usuario criador = new Usuario(registro.path("codgUsuarioCriacao").path("codgUsuario").asInt());
        criador.setNomeCompleto(registro.path("codgUsuarioCriacao").path("nomeCompleto").asText(""));
        criador.setLoginUsuario(registro.path("codgUsuarioCriacao").path("loginUsuario").asText(""));
        hotel.setCodgUsuarioCriacao(criador);
        hotel.getHotelQuartoValorList().forEach(quarto -> {
            if (quarto.getHotelHospedeList() == null) quarto.setHotelHospedeList(List.of());
        });
        var agencia = MobileReservaEmail.agencia(upstream, agenciaId);
        var ator = MobileReservaEmail.usuario(conta, agencia);
        var modelo = new ReservaHotelModelPDF(new ReservaHotelModel(hotel), agencia);
        modelo.setCodgReservaHotelDB(hotel.getCodgReservaHotel().longValue());
        modelo.setTarifaTotalReserva(totais(hotel.getHotelQuartoValorList()));
        boolean cancelada = hotel.getStatus() == 2;

        String para = evento.automatico() ? null : MobileCarroPlano.email(pedido.path("emailPara").asText(), false);
        String copia = evento.automatico() ? null : MobileCarroPlano.email(pedido.path("emailCopia").asText(), true);
        String lista = evento.automatico()
                ? MobileReservaEmail.enderecos(ator.getEmails(), agencia.getEmail(), emailOperacao) : null;
        MobileReservaEmail.exigirEndereco(MobileReservaEmail.enderecos(para, lista));
        String assunto = (cancelada ? "Reserva Hotel Cancelada - " : "Reserva Hotel - ") + modelo.getLocalizador();
        String mensagem = cancelada ? "Informamos que a reserva de hotel foi cancelada."
                : "Segue o plano de viagem conforme solicitado.";
        var plano = new PlanoViagemReservaHotelPDF(assunto, mensagem, para, copia, false,
                pedido.path("semValores").asBoolean(false), lista);
        pdf.enviarHotelPDFConfirmado(new EnvioReservaHotelPDF(modelo, ator, plano));
    }

    private static TarifaHotel totais(List<HotelQuartoValor> quartos) {
        var totais = new TarifaHotel();
        totais.setMoeda("BRL");
        totais.setMediaDiaria(somar(quartos, HotelQuartoValor::getValorDiariaMarkup));
        totais.setTotalDiarias(somar(quartos, HotelQuartoValor::getValorTotalEstadiaMarkup));
        totais.setValorTotalEstadiaComMarkupBrl(totais.getTotalDiarias());
        totais.setValorTaxaIss(somar(quartos, HotelQuartoValor::getValorTaxaIss));
        totais.setValorTaxaServico(somar(quartos, HotelQuartoValor::getValorTaxaServico));
        return totais;
    }

    private static double somar(List<HotelQuartoValor> quartos, Function<HotelQuartoValor, Double> valor) {
        return quartos.stream().map(valor).filter(Objects::nonNull).mapToDouble(Double::doubleValue).sum();
    }
}
