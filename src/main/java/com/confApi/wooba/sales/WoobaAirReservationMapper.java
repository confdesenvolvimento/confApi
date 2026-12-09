package com.confApi.wooba.sales;

import com.confApi.db.confManager.aeroporto.Aeroporto;
import com.confApi.db.confManager.agencia.dto.Agencia;
import com.confApi.db.confManager.bilhete.BilheteAereo;
import com.confApi.db.confManager.companhiaAerea.CompanhiaAerea;
import com.confApi.db.confManager.formaPagamento.FormaPagamento;
import com.confApi.db.confManager.passageiro.Passageiro;
import com.confApi.db.confManager.recebimento.Recebimento;
import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.db.confManager.reservaValor.ReservaValor;
import com.confApi.db.confManager.sistema.Sistema;
import com.confApi.db.confManager.trecho.Trecho;
import com.confApi.db.confManager.usuario.Usuario;
import com.confApi.db.confManager.voo.Voo;
import com.confApi.wooba.sales.dto.WoobaSalesDetailsResponse;
import com.confApi.wooba.webhook.WoobaWebhookRequest;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

@Component
public class WoobaAirReservationMapper {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of("America/Sao_Paulo");

    private static final List<DateTimeFormatter> DATE_TIME_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE_TIME,
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")
    );

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd/MM/yyyy")
    );

    public ReservaAereo toReservaAereo(WoobaSalesDetailsResponse details, WoobaWebhookRequest webhook) {
        if (details == null || details.getTransaction() == null || details.getTransaction().isNull()) {
            throw new IllegalArgumentException("Details da Wooba sem Transaction.");
        }

        JsonNode transaction = details.getTransaction();
        JsonNode header = transaction.path("Header");
        JsonNode context = transaction.path("Context");
        JsonNode productDetail = transaction.path("ProductDetail");
        JsonNode airDetail = resolveAirDetail(productDetail);
        Integer woobaStatus = intValue(header, "TransactionState");
        String statusDescription = text(header, "TransactionStateDescription");
        Date lastUpdate = parseDate(text(header, "LastUpdate"));
        Date issueDate = parseDate(text(airDetail, "IssueDate"));

        ReservaAereoMapeada reserva = new ReservaAereoMapeada();
        reserva.setLocalizador(firstNonBlank(text(header, "Locator"), webhook != null ? webhook.getLocator() : null));
        JsonNode providerContext = productDetail.path("Provider").path("Context");
        reserva.setIata(firstNonBlank(text(providerContext, "Iata")));
        reserva.setPcc(firstNonBlank(text(providerContext, "PCC")));
        reserva.setTipoTarifa("CONS");
        reserva.setStatus(mapManagerStatus(woobaStatus, statusDescription));
        reserva.setDataCriacao(firstDate(
                parseDate(text(productDetail, "InsertDate")),
                lastUpdate,
                webhook != null ? parseDate(webhook.getLastUpdate()) : null,
                new Date()
        ));
        reserva.setDataLimiteEmissao(firstDate(
                parseDate(text(airDetail, "Deadline")),
                issueDate,
                lastUpdate,
                reserva.getDataCriacao()
        ));

        if (isIssued(woobaStatus, statusDescription) || (isCanceled(woobaStatus, statusDescription) && issueDate != null)) {
            reserva.setDataEmissao(firstDate(issueDate, lastUpdate));
        }
        if (isCanceled(woobaStatus, statusDescription)) {
            reserva.setDataCancelamento(lastUpdate);
            reserva.setDescMotivoCancelamento(statusDescription);
        }

        reserva.setClienteWooba(mapClienteWooba(context.path("Customer")));
        reserva.setRegraReserva(buildRegraReserva(header, reserva.getClienteWooba() != null, airDetail,
                transaction.path("Links")));
        reserva.setFonte(2);
        reserva.setCodgSistema(new Sistema(2));
        CompanhiaAerea companhiaReserva = mapCompanhiaAerea(airDetail);
        reserva.setCodgCompanhiaAerea(companhiaReserva);
        reserva.setCodgAgencia(mapAgencia(context.path("Agency")));
        reserva.setCodgUsuarioCriacao(mapUsuario(transaction.path("User")));
        reserva.setPassageiros(mapPassageiros(airDetail, header, issueDate, lastUpdate, woobaStatus, statusDescription, reserva));
        reserva.setTrechos(mapTrechos(airDetail.path("Flights"), woobaStatus, statusDescription, companhiaReserva));
        reserva.setRecebimentos(mapRecebimentos(transaction.path("Payments"), isCanceled(woobaStatus, statusDescription), paymentScope(header)));
        try {
            reserva.setValorTotalReserva(resolveValorTotal(airDetail.path("MonetaryDetail"), reserva.getLocalizador()));
        } catch (WoobaCampoAusenteException | WoobaMoedaDivergenteException erro) {
            reserva.registrarErroValores(erro);
            reserva.setValorTotalReserva(null);
        }

        return reserva;
    }

    // Os detalhes também são usados para conferir reservas e sincronizar bilhetes existentes.
    static void validarValoresParaGravacao(ReservaAereo reserva) {
        if (reserva instanceof ReservaAereoMapeada mapeada && mapeada.erroValores != null) {
            throw mapeada.erroValores;
        }
    }

    private static final class ReservaAereoMapeada extends ReservaAereo {
        @JsonIgnore
        private IllegalArgumentException erroValores;

        private void registrarErroValores(IllegalArgumentException erro) {
            if (erroValores == null) {
                erroValores = erro;
            }
        }
    }

    private JsonNode resolveAirDetail(JsonNode productDetail) {
        JsonNode airReservationDetail = productDetail.path("AirReservationDetail");
        if (airReservationDetail != null && airReservationDetail.isObject()) {
            return airReservationDetail;
        }

        JsonNode airTicketDetail = productDetail.path("AirTicketDetail");
        if (airTicketDetail != null && airTicketDetail.isObject()) {
            return airTicketDetail;
        }

        return airReservationDetail;
    }

    private CompanhiaAerea mapCompanhiaAerea(JsonNode airDetail) {
        String iata = WoobaAirlineCodeNormalizer.canonicalIata(text(airDetail.path("Airline"), "Code"));
        String nome = firstNonBlank(
                text(airDetail.path("Airline"), "Name"),
                text(airDetail.path("Airline"), "Description")
        );

        if (isBlank(iata) && airDetail.path("Flights").isArray() && airDetail.path("Flights").size() > 0) {
            JsonNode firstFlight = airDetail.path("Flights").get(0);
            iata = WoobaAirlineCodeNormalizer.canonicalIata(text(firstFlight.path("MarketingAirline"), "Code"));
        }

        CompanhiaAerea cia = new CompanhiaAerea();
        cia.setIataCia(iata);
        cia.setNomeCia(nome);
        return isBlank(iata) && isBlank(nome) ? null : cia;
    }

    private Agencia mapAgencia(JsonNode agencyNode) {
        if (agencyNode == null || agencyNode.isMissingNode() || agencyNode.isNull()) {
            return null;
        }

        Agencia agencia = new Agencia();
        agencia.setIdWoobaAgencia(intValue(agencyNode, "Id"));
        agencia.setNomeAgencia(text(agencyNode, "Name"));
        agencia.setCnpj(text(agencyNode.path("Document"), "Number"));
        agencia.setCodgSistemaBackOffice(text(agencyNode.path("BackofficeDetail"), "Code"));
        return agencia;
    }

    private Usuario mapUsuario(JsonNode userNode) {
        if (userNode == null || userNode.isMissingNode() || userNode.isNull()) {
            return null;
        }

        Usuario usuario = new Usuario();
        usuario.setCodigoWooba(intValue(userNode, "Id"));
        usuario.setNomeCompleto(text(userNode, "Name"));
        usuario.setLoginUsuario(text(userNode, "Username"));
        usuario.setEmail(text(userNode, "Email"));
        usuario.setCpf(text(userNode.path("Document"), "Number"));
        return usuario;
    }

    private List<Recebimento> mapRecebimentos(JsonNode paymentsNode, boolean transacaoCancelada, String scope) {
        List<Recebimento> recebimentos = new ArrayList<>();
        if (paymentsNode == null || !paymentsNode.isArray()) {
            return recebimentos;
        }

        for (JsonNode paymentNode : paymentsNode) {
            if (!isCustomerPayment(paymentNode)) {
                continue;
            }

            Recebimento recebimento = new Recebimento();
            Double valor = firstDouble(
                    doubleValue(paymentNode, "TransactionAmount"),
                    doubleValue(paymentNode, "Amount")
            );
            Integer parcelas = defaultPaymentInstallments(paymentNode);
            JsonNode creditCardNode = paymentNode.path("CreditCard");
            boolean pagamentoCancelado = isPagamentoCancelado(paymentNode, transacaoCancelada);

            recebimento.setValrRecebimento(valor);
            recebimento.setStatus(mapStatusRecebimento(
                    intValue(paymentNode, "PaymentState"),
                    text(paymentNode, "PaymentStateDescription"),
                    pagamentoCancelado
            ));
            recebimento.setDataRecebimento(parseDate(text(paymentNode, "Date")));
            recebimento.setCodgFormaPagto(mapFormaPagamento(paymentNode));
            recebimento.setQtdeParcela(parcelas);
            recebimento.setValrEntrada(0.0);
            recebimento.setValrPrimeiraParcela(firstDouble(
                    doubleValue(creditCardNode, "FirstInstallmentAmount"),
                    parcelValue(valor, parcelas)
            ));
            recebimento.setValrDemaisParcela(firstDouble(
                    doubleValue(creditCardNode, "OtherInstallmentsAmount"),
                    parcelValue(valor, parcelas)
            ));
            recebimento.setCodgTransacao(firstNonBlank(text(paymentNode, "MerchantTransactionId"), text(paymentNode, "ProviderTransactionId")));
            recebimento.setOrderGatewayCartao(validPaymentId(text(paymentNode, "Id")));
            recebimento.setValrCancelado(pagamentoCancelado ? valor : 0.0);
            recebimento.setMensagem(buildPagamentoMensagem(paymentNode, scope));
            mapCreditCard(creditCardNode, recebimento);

            recebimentos.add(recebimento);
        }

        return recebimentos;
    }

    private String validPaymentId(String paymentId) {
        if (isBlank(paymentId) || "0".equals(paymentId.trim())) {
            return null;
        }
        return paymentId.trim();
    }

    private boolean isCustomerPayment(JsonNode paymentNode) {
        Integer paymentType = intValue(paymentNode, "PaymentType");
        String description = text(paymentNode, "PaymentTypeDescription");
        return Integer.valueOf(1).equals(paymentType) || "Customer".equalsIgnoreCase(defaultString(description));
    }

    private FormaPagamento mapFormaPagamento(JsonNode paymentNode) {
        FormaPagamento formaPagamento = new FormaPagamento();
        formaPagamento.setNomeFormaPagto(mapFormaPagamentoNome(text(paymentNode, "PaymentFormDescription")));
        return formaPagamento;
    }

    private String mapFormaPagamentoNome(String woobaPaymentFormDescription) {
        if (isBlank(woobaPaymentFormDescription)) {
            return null;
        }

        String normalized = woobaPaymentFormDescription.trim();
        if ("Invoice".equalsIgnoreCase(normalized) || "InvoicedPayment".equalsIgnoreCase(normalized)
                || "Credit".equalsIgnoreCase(normalized)) {
            return "FATURADO";
        }
        if ("CreditCard".equalsIgnoreCase(normalized) || "Credit Card".equalsIgnoreCase(normalized)) {
            return "CARTAO";
        }
        if ("Pix".equalsIgnoreCase(normalized)) {
            return "PIX";
        }
        return normalized;
    }

    private Integer defaultPaymentInstallments(JsonNode paymentNode) {
        Integer installments = intValue(paymentNode, "Installments");
        if (installments != null && installments > 0) {
            return installments;
        }

        JsonNode creditCard = paymentNode.path("CreditCard");
        installments = intValue(creditCard, "Installments");
        return installments != null && installments > 0 ? installments : 1;
    }

    private Double parcelValue(Double value, Integer installments) {
        if (value == null) {
            return null;
        }
        if (installments == null || installments <= 1) {
            return value;
        }
        return value / installments;
    }

    private Integer mapStatusRecebimento(Integer paymentState, String paymentStateDescription, boolean pagamentoCancelado) {
        if (pagamentoCancelado) {
            return 0;
        }
        if (Integer.valueOf(4).equals(paymentState) || containsIgnoreCase(paymentStateDescription, "Confirmed")) {
            return 1;
        }
        if (isPaymentCanceled(paymentStateDescription) || Integer.valueOf(5).equals(paymentState)) {
            return 0;
        }
        return 2;
    }

    private boolean isPagamentoCancelado(JsonNode paymentNode, boolean transacaoCancelada) {
        return transacaoCancelada
                || isPaymentCanceled(text(paymentNode, "PaymentStateDescription"))
                || Integer.valueOf(5).equals(intValue(paymentNode, "PaymentState"))
                || hasCanceledPaymentLink(paymentNode.path("Links"));
    }

    private boolean isPaymentCanceled(String paymentStateDescription) {
        return containsIgnoreCase(paymentStateDescription, "Canceled")
                || containsIgnoreCase(paymentStateDescription, "Cancelled");
    }

    private boolean hasCanceledPaymentLink(JsonNode links) {
        if (links == null || !links.isArray()) {
            return false;
        }
        for (JsonNode link : links) {
            if (Integer.valueOf(5).equals(intValue(link, "TransactionState"))
                    || isPaymentCanceled(text(link, "TransactionStateDescription"))) {
                return true;
            }
        }
        return false;
    }

    private void mapCreditCard(JsonNode creditCardNode, Recebimento recebimento) {
        if (creditCardNode == null || creditCardNode.isMissingNode() || creditCardNode.isNull()) {
            return;
        }

        recebimento.setNumrCartao(firstNonBlank(
                text(creditCardNode, "Number"),
                text(creditCardNode, "MaskedNumber"),
                text(creditCardNode, "CardNumber")
        ));
        recebimento.setValidadeCartao(firstNonBlank(
                text(creditCardNode, "ExpirationDate"),
                text(creditCardNode, "Expiration"),
                text(creditCardNode, "Validity")
        ));
        recebimento.setTitularCartao(firstNonBlank(
                text(creditCardNode, "HolderName"),
                text(creditCardNode, "Holder"),
                text(creditCardNode, "Name")
        ));
        recebimento.setCodgAutCartao(firstNonBlank(
                text(creditCardNode, "AuthorizationCode"),
                text(creditCardNode, "AuthorizationNumber")
        ));
    }

    private String paymentScope(JsonNode header) {
        String uniqueId = firstNonBlank(text(header, "UniqueId"), text(header, "TransactionUniqueId"));
        String id = defaultString(uniqueId).trim().toUpperCase(Locale.ROOT);
        String porId = id.startsWith("AIR-") ? "AIR" : id.startsWith("TKT-") ? "TKT" : null;
        Integer type = intValue(header, "TransactionType");
        String description = text(header, "TransactionTypeDescription");
        String porTipo = Integer.valueOf(1).equals(type) ? "AIR" : Integer.valueOf(100).equals(type) ? "TKT" : null;
        if (type == null) {
            if ("AirReservation".equalsIgnoreCase(defaultString(description))) porTipo = "AIR";
            if ("AirTicket".equalsIgnoreCase(defaultString(description))) porTipo = "TKT";
        }
        if (porId != null && porTipo != null && !porId.equals(porTipo)) {
            throw new IllegalArgumentException("Tipo e UniqueId da transacao Wooba divergem quanto a origem AIR/TKT do pagamento.");
        }
        return porId != null ? porId : porTipo;
    }

    private String buildPagamentoMensagem(JsonNode paymentNode, String scope) {
        StringBuilder mensagem = new StringBuilder();
        JsonNode creditCardNode = paymentNode.path("CreditCard");
        JsonNode posNode = creditCardNode.path("POS");
        // Primeiro campo: nao depende dos Links do pagamento nem altera os identificadores existentes.
        appendRegra(mensagem, "WoobaPaymentScope", scope);
        appendRegra(mensagem, "WoobaPaymentId", text(paymentNode, "Id"));
        appendRegra(mensagem, "WoobaPaymentType", text(paymentNode, "PaymentTypeDescription"));
        appendRegra(mensagem, "WoobaPaymentForm", text(paymentNode, "PaymentFormDescription"));
        appendRegra(mensagem, "WoobaPaymentState", text(paymentNode, "PaymentStateDescription"));
        appendRegra(mensagem, "WoobaPaymentCurrency", text(paymentNode, "CurrencyCode"));
        appendRegra(mensagem, "WoobaMerchantTransactionId", text(paymentNode, "MerchantTransactionId"));
        appendRegra(mensagem, "WoobaProviderTransactionId", text(paymentNode, "ProviderTransactionId"));
        appendRegra(mensagem, "WoobaPaymentTicket", firstPaymentLinkTicket(paymentNode.path("Links")));
        appendRegra(mensagem, "WoobaPaymentUniqueId", firstPaymentLinkUniqueId(paymentNode.path("Links")));
        appendRegra(mensagem, "WoobaRegisterCode", text(paymentNode.path("Register").path("BackofficeDetail"), "Code"));
        appendRegra(mensagem, "WoobaRegisterName", text(paymentNode.path("Register"), "Name"));
        appendRegra(mensagem, "WoobaCardBrandCode", text(creditCardNode, "BrandCode"));
        appendRegra(mensagem, "WoobaCardBrand", text(creditCardNode, "BrandDescription"));
        appendRegra(mensagem, "WoobaCardProofOfSale", text(creditCardNode, "ProofOfSale"));
        appendRegra(mensagem, "WoobaCardPaymentAccountReference", text(creditCardNode, "PaymentAccountReference"));
        appendRegra(mensagem, "WoobaCardPosId", text(posNode, "Id"));
        appendRegra(mensagem, "WoobaCardPosName", text(posNode, "Name"));
        appendRegra(mensagem, "WoobaCardPosMerchantId", text(posNode, "MerchantId"));
        return mensagem.length() == 0 ? null : mensagem.toString();
    }

    private String firstPaymentLinkTicket(JsonNode links) {
        JsonNode firstLink = firstArrayItem(links);
        return firstLink == null ? null : text(firstLink, "Ticket");
    }

    private String firstPaymentLinkUniqueId(JsonNode links) {
        JsonNode firstLink = firstArrayItem(links);
        return firstLink == null ? null : text(firstLink, "UniqueId");
    }

    private JsonNode firstArrayItem(JsonNode node) {
        if (node == null || !node.isArray() || node.size() == 0) {
            return null;
        }
        return node.get(0);
    }

    private List<Passageiro> mapPassageiros(JsonNode airDetail,
                                            JsonNode header,
                                            Date issueDate,
                                            Date lastUpdate,
                                            Integer woobaStatus,
                                            String statusDescription,
                                            ReservaAereoMapeada reserva) {
        List<Passageiro> passageiros = new ArrayList<>();
        JsonNode passengersNode = airDetail.path("Passengers");
        JsonNode reservationMonetaryDetail = airDetail.path("MonetaryDetail");
        if (passengersNode == null || !passengersNode.isArray()) {
            return passageiros;
        }

        int index = 0;
        for (JsonNode passengerNode : passengersNode) {
            Passageiro passageiro = new Passageiro();
            JsonNode personNode = passengerNode.path("Person");

            passageiro.setNomePassageiro(text(personNode, "FirstName"));
            passageiro.setMeioNomePassageiro(text(personNode, "MiddleName"));
            passageiro.setSobrenomePassageiro(text(personNode, "Surname"));
            passageiro.setSexo(mapSexo(personNode));
            passageiro.setTipoPassageiro(mapTipoPassageiro(text(passengerNode, "TypeCode")));
            passageiro.setEmail(text(passengerNode, "Email"));
            passageiro.setCpf(text(personNode.path("Document"), "Number"));
            passageiro.setNumrDocumento(firstNonBlank(
                    text(personNode.path("Document"), "Number"),
                    text(personNode.path("IdentityDocument"), "Number")
            ));
            passageiro.setIdPassageiroCia(text(passengerNode, "ProviderId"));
            passageiro.setTelefone(mapTelefone(passengerNode.path("Phone")));
            passageiro.setCelular(passageiro.getTelefone());
            passageiro.setDataNascimento(firstDate(
                    parseDate(text(personNode, "BirthDate")),
                    parseDate(text(personNode, "Birthday")),
                    parseDate(text(personNode, "DateOfBirth"))
            ));
            passageiro.setBilhetes(mapBilhetes(passengerNode, airDetail, header, issueDate, lastUpdate, woobaStatus, statusDescription, index));

            JsonNode passengerMonetaryDetail = passengerNode.path("MonetaryDetail");
            try {
                ReservaValor reservaValor = mapReservaValor(
                        hasMonetaryInfo(passengerMonetaryDetail) ? passengerMonetaryDetail : (index == 0 ? reservationMonetaryDetail : null),
                        reserva.getLocalizador());
                if (reservaValor != null) {
                    List<ReservaValor> valores = new ArrayList<>();
                    valores.add(reservaValor);
                    passageiro.setReservaValores(valores);
                }
            } catch (WoobaCampoAusenteException | WoobaMoedaDivergenteException erro) {
                reserva.registrarErroValores(erro);
            }

            passageiros.add(passageiro);
            index++;
        }

        return passageiros;
    }

    private List<BilheteAereo> mapBilhetes(JsonNode passengerNode,
                                           JsonNode airDetail,
                                           JsonNode header,
                                           Date issueDate,
                                           Date lastUpdate,
                                           Integer woobaStatus,
                                           String statusDescription,
                                           int passengerIndex) {
        List<String> tickets = new ArrayList<>();
        addTicket(tickets, text(passengerNode, "Ticket"));
        if (tickets.isEmpty()) {
            addTicket(tickets, text(header, "Ticket"));
        }

        if (passengerIndex == 0 && airDetail.path("ConjunctiveTicket").isArray()) {
            for (JsonNode conjunctiveTicket : airDetail.path("ConjunctiveTicket")) {
                addTicket(tickets, conjunctiveTicket.asText());
            }
        }

        if (tickets.isEmpty()) {
            return null;
        }

        List<BilheteAereo> bilhetes = new ArrayList<>();
        for (String ticket : tickets) {
            BilheteAereo bilhete = new BilheteAereo();
            bilhete.setNumrBilhete(ticket);
            bilhete.setStatus(mapStatusBilhete(woobaStatus, statusDescription));
            bilhete.setDataEmissao(firstDate(issueDate, isIssued(woobaStatus, statusDescription) ? lastUpdate : null));
            bilhete.setDataCancelamento(isCanceled(woobaStatus, statusDescription) ? lastUpdate : null);
            bilhetes.add(bilhete);
        }

        return bilhetes;
    }

    private void addTicket(List<String> tickets, String ticket) {
        if (isBlank(ticket)) {
            return;
        }

        String normalized = ticket.trim();
        if (!tickets.contains(normalized)) {
            tickets.add(normalized);
        }
    }

    private List<Trecho> mapTrechos(JsonNode flightsNode,
                                    Integer woobaStatus,
                                    String statusDescription,
                                    CompanhiaAerea companhiaReserva) {
        List<Trecho> trechos = new ArrayList<>();
        if (flightsNode == null || !flightsNode.isArray()) {
            return trechos;
        }

        for (JsonNode flightNode : flightsNode) {
            CompanhiaAerea cia = firstCompanhia(
                    mapCompanhiaAereaFromFlight(flightNode.path("MarketingAirline")),
                    companhiaReserva
            );
            CompanhiaAerea ciaOperada = firstCompanhia(
                    mapCompanhiaAereaFromFlight(flightNode.path("OperationAirline")),
                    cia
            );
            Aeroporto origem = new Aeroporto(text(flightNode, "DepartureAirportCode"));
            Aeroporto destino = new Aeroporto(text(flightNode, "ArrivalAirportCode"));
            Date dataPartida = parseFlightDateTime(text(flightNode, "DepartureDate"), text(flightNode, "DepartureTime"));
            Date dataChegada = parseFlightDateTime(text(flightNode, "ArrivalDate"), text(flightNode, "ArrivalTime"));

            Voo voo = new Voo();
            voo.setCodgCompanhiaAerea(cia);
            voo.setCodgCompanhiaAereaOperada(ciaOperada);
            voo.setNumeroVoo(text(flightNode, "FlightNumber"));
            voo.setCodgAeroportoOrigem(origem);
            voo.setCodgAeroportoDestino(destino);
            voo.setBaseTarifa(text(flightNode, "FareBasisCode"));
            voo.setClasseTarifa(text(flightNode, "ClassOfService"));
            voo.setAeronave(text(flightNode, "EquipmentType"));
            voo.setFamilia(text(flightNode.path("Brand"), "Name"));
            voo.setCodgFamilia(text(flightNode.path("Brand"), "Code"));
            voo.setDataHoraPartida(toTimestamp(dataPartida));
            voo.setDataHoraChegada(toTimestamp(dataChegada));
            voo.setQtdBagagem(defaultInt(intValue(flightNode.path("Baggage"), "Quantity")));
            voo.setPesoBagagem(defaultDouble(doubleValue(flightNode.path("Baggage"), "MaximumWeight")));
            voo.setLocalizadorCia(text(flightNode, "AirlineLocator"));
            voo.setStatusVoo(mapStatusVoo(woobaStatus, statusDescription));
            voo.setFlagCodeShare(Boolean.TRUE.equals(booleanValue(flightNode, "CodeShare")) ? 1 : 0);

            Trecho trecho = new Trecho();
            trecho.setCodgCompanhiaAerea(cia);
            trecho.setCodgAeroportoOrigem(origem);
            trecho.setCodgAeroportoDestino(destino);
            trecho.setDataPartida(dataPartida);
            trecho.setDataChegada(dataChegada);
            trecho.setVoos(List.of(voo));

            trechos.add(trecho);
        }

        return trechos;
    }

    private CompanhiaAerea firstCompanhia(CompanhiaAerea primary, CompanhiaAerea fallback) {
        if (primary != null && !isBlank(primary.getIataCia())) {
            return primary;
        }
        return fallback;
    }

    private CompanhiaAerea mapCompanhiaAereaFromFlight(JsonNode airlineNode) {
        if (airlineNode == null || airlineNode.isMissingNode() || airlineNode.isNull()) {
            return null;
        }

        String code = WoobaAirlineCodeNormalizer.canonicalIata(text(airlineNode, "Code"));
        String name = firstNonBlank(text(airlineNode, "Name"), text(airlineNode, "Description"));
        if (isBlank(code) && isBlank(name)) {
            return null;
        }

        CompanhiaAerea companhiaAerea = new CompanhiaAerea();
        companhiaAerea.setIataCia(code);
        companhiaAerea.setNomeCia(name);
        return companhiaAerea;
    }

    private ReservaValor mapReservaValor(JsonNode monetaryDetails, String localizador) {
        List<MonetaryItem> sale = monetaryItems(monetaryDetails, "Sale");
        List<MonetaryItem> net = monetaryItems(monetaryDetails, "Net");
        if (sale.isEmpty() && net.isEmpty()) {
            return null;
        }

        String currency = resolveCurrency(sale.isEmpty() ? net : sale, localizador);
        ReservaValor valor = new ReservaValor();
        valor.setMoeda(currency);
        valor.setValorTarifa(monetaryAmount(sale, currency, localizador, info -> info.describedAs("FarePrice")));
        valor.setValorTarifaNet(firstDouble(
                monetaryAmount(net, currency, localizador, info -> info.describedAs("FarePrice")),
                valor.getValorTarifa()));
        valor.setValorTaxaEmbarque(monetaryAmount(sale, currency, localizador, info -> info.describedAs("Tax")));
        valor.setValorRav(monetaryAmount(sale, currency, localizador,
                info -> info.describedAs("Rav"), info -> info.hasType(5)));
        valor.setValorDu(monetaryAmount(sale, currency, localizador,
                info -> info.hasCode("DU"), info -> info.describedAs("Du"), info -> info.hasType(4)));
        valor.setValorRc(monetaryAmount(sale, currency, localizador,
                info -> info.hasType(6), info -> info.describedAs("Fee")));
        valor.setValorMkp(sumDouble(
                monetaryAmount(sale, currency, localizador, info -> info.describedAs("MkpFarePrice")),
                monetaryAmount(sale, currency, localizador, info -> info.describedAs("MkpDu")),
                monetaryAmount(sale, currency, localizador, info -> info.describedAs("Markup"))
        ));
        valor.setValorTaxaCombustivel(0.0);
        valor.setValorAssento(0.0);
        return valor;
    }

    private Double resolveValorTotal(JsonNode monetaryDetails, String localizador) {
        List<MonetaryItem> totals = monetaryItems(monetaryDetails, "Sale").stream()
                .filter(info -> info.describedAs("Total"))
                .toList();
        if (totals.isEmpty()) {
            return 0.0;
        }
        String currency = resolveCurrency(totals, localizador);
        return monetaryAmount(totals, currency, localizador, info -> true);
    }

    private List<MonetaryItem> monetaryItems(JsonNode monetaryDetails, String detailDescription) {
        List<MonetaryItem> items = new ArrayList<>();
        if (monetaryDetails == null || !monetaryDetails.isArray()) {
            return items;
        }

        for (JsonNode detail : monetaryDetails) {
            JsonNode monetaryInfo = detail.path("MonetaryInfo");
            if (!detailDescription.equalsIgnoreCase(text(detail, "MonetaryDetailTypeDescription"))
                    || !monetaryInfo.isArray()) {
                continue;
            }
            for (JsonNode info : monetaryInfo) {
                Double amount = doubleValue(info, "Amount");
                if (amount != null) {
                    items.add(new MonetaryItem(
                            text(info, "MonetaryInfoTypeDescription"),
                            text(info, "Code"),
                            text(info, "Description"),
                            intValue(info, "MonetaryInfoType"),
                            normalizeCurrency(text(info, "CurrencyCode")),
                            amount));
                }
            }
        }
        return items;
    }

    private String resolveCurrency(List<MonetaryItem> items, String localizador) {
        List<String> currencies = matchingCurrencies(items, info -> info.describedAs("Total"));
        if (currencies.isEmpty()) {
            currencies = matchingCurrencies(items, info -> info.describedAs("FarePrice"));
        }
        if (currencies.isEmpty()) {
            currencies = matchingCurrencies(items, info -> true);
        }
        if (currencies.isEmpty()) {
            throw new WoobaCampoAusenteException(localizador, "ReservaValor.moeda");
        }
        if (currencies.size() == 1) {
            return currencies.get(0);
        }
        // A ApiSales pode fornecer o mesmo componente em mais de uma moeda.
        // Mantém a preferência histórica quando BRL está entre as opções declaradas.
        if (currencies.contains("BRL")) {
            return "BRL";
        }
        throw new WoobaMoedaDivergenteException(localizador);
    }

    private List<String> matchingCurrencies(List<MonetaryItem> items, Predicate<MonetaryItem> matches) {
        return items.stream()
                .filter(matches)
                .map(MonetaryItem::currency)
                .filter(currency -> currency != null)
                .distinct()
                .toList();
    }

    @SafeVarargs
    private final Double monetaryAmount(List<MonetaryItem> items, String currency, String localizador,
                                        Predicate<MonetaryItem>... criteria) {
        boolean missingCurrency = false;
        boolean differentCurrency = false;
        for (Predicate<MonetaryItem> matches : criteria) {
            for (MonetaryItem item : items) {
                if (!matches.test(item)) {
                    continue;
                }
                if (currency.equals(item.currency())) {
                    return item.amount();
                }
                if (item.currency() == null) {
                    missingCurrency = true;
                } else {
                    differentCurrency = true;
                }
            }
        }
        if (missingCurrency) {
            throw new WoobaCampoAusenteException(localizador, "ReservaValor.moeda");
        }
        if (differentCurrency) {
            throw new WoobaMoedaDivergenteException(localizador);
        }
        return null;
    }

    private String normalizeCurrency(String currency) {
        return isBlank(currency) ? null : currency.trim().toUpperCase(Locale.ROOT);
    }

    private static final class WoobaMoedaDivergenteException extends IllegalArgumentException {
        private WoobaMoedaDivergenteException(String localizador) {
            super("Localizador " + localizador
                    + ". Os valores da ApiSales estão em moedas diferentes, sem valores equivalentes na mesma moeda.");
        }
    }

    private record MonetaryItem(String typeDescription, String code, String description, Integer type,
                                String currency, double amount) {
        boolean describedAs(String expected) {
            return expected.equalsIgnoreCase(typeDescription);
        }

        boolean hasCode(String expected) {
            return expected.equalsIgnoreCase(code) || expected.equalsIgnoreCase(description);
        }

        boolean hasType(int expected) {
            return Integer.valueOf(expected).equals(type);
        }
    }

    private boolean hasMonetaryInfo(JsonNode monetaryDetails) {
        if (monetaryDetails == null || !monetaryDetails.isArray()) {
            return false;
        }

        for (JsonNode detail : monetaryDetails) {
            if (detail.path("MonetaryInfo").isArray() && detail.path("MonetaryInfo").size() > 0) {
                return true;
            }
        }

        return false;
    }

    private String buildRegraReserva(JsonNode header, boolean temCliente, JsonNode airDetail, JsonNode links) {
        StringBuilder regra = new StringBuilder();
        appendRegra(regra, "WoobaUniqueId", firstNonBlank(text(header, "UniqueId"), text(header, "TransactionUniqueId")));
        appendRegra(regra, "WoobaAirUniqueId", relatedAirUniqueId(links));
        appendRegra(regra, "WoobaTransactionType", text(header, "TransactionTypeDescription"));
        appendRegra(regra, "WoobaTransactionState", text(header, "TransactionStateDescription"));
        appendRegra(regra, "WoobaTicket", text(header, "Ticket"));
        if (temCliente) {
            appendRegra(regra, "WoobaCustomer", "true");
        }
        appendRegra(regra, "Route", text(airDetail, "RouteDescription"));
        return regra.length() == 0 ? null : regra.toString();
    }

    private WoobaClienteContexto mapClienteWooba(JsonNode cliente) {
        if (cliente.isMissingNode() || cliente.isNull()) {
            return null;
        }
        JsonNode id = cliente.path("Id");
        String idExterno = id.isIntegralNumber() || id.isTextual() ? id.asText() : null;
        return new WoobaClienteContexto(idExterno, cliente.path("Name").textValue());
    }

    private String relatedAirUniqueId(JsonNode links) {
        if (links == null || !links.isArray()) {
            return null;
        }

        for (JsonNode link : links) {
            String transactionType = text(link, "TransactionTypeDescription");
            if (Integer.valueOf(1).equals(intValue(link, "TransactionType"))
                    || "AirReservation".equalsIgnoreCase(defaultString(transactionType))) {
                return firstNonBlank(text(link, "UniqueId"), text(link, "TransactionUniqueId"));
            }
        }

        return null;
    }

    private void appendRegra(StringBuilder regra, String key, String value) {
        if (isBlank(value)) {
            return;
        }

        if (regra.length() > 0) {
            regra.append("; ");
        }
        regra.append(key).append("=").append(value);
    }

    private Integer mapSexo(JsonNode personNode) {
        Integer gender = intValue(personNode, "Gender");
        if (gender != null) {
            return gender;
        }

        String description = text(personNode, "GenderDescription");
        if ("Male".equalsIgnoreCase(description) || "M".equalsIgnoreCase(description)) {
            return 1;
        }
        if ("Female".equalsIgnoreCase(description) || "F".equalsIgnoreCase(description)) {
            return 2;
        }
        return 0;
    }

    private int mapTipoPassageiro(String typeCode) {
        if (typeCode == null) {
            return 0;
        }

        String normalized = typeCode.trim().toUpperCase(Locale.ROOT);
        if ("ADT".equals(normalized) || "ADULT".equals(normalized)) {
            return 1;
        }
        if ("CHD".equals(normalized) || "CNN".equals(normalized) || "CHILD".equals(normalized)) {
            return 2;
        }
        if ("INF".equals(normalized) || "INFANT".equals(normalized)) {
            return 3;
        }
        return 0;
    }

    private String mapTelefone(JsonNode phoneNode) {
        if (phoneNode == null || phoneNode.isMissingNode() || phoneNode.isNull()) {
            return null;
        }

        String fullNumber = firstNonBlank(
                text(phoneNode, "Number"),
                text(phoneNode, "PhoneNumber"),
                text(phoneNode, "CompleteNumber")
        );
        if (!isBlank(fullNumber)) {
            return fullNumber;
        }

        String ddi = text(phoneNode, "InternationalCode");
        String ddd = text(phoneNode, "AreaCode");
        String number = text(phoneNode, "LocalNumber");
        return joinNonBlank(ddi, ddd, number);
    }

    private Date parseFlightDateTime(String date, String time) {
        Date parsedDate = parseDate(date);
        if (parsedDate == null || isBlank(time)) {
            return parsedDate;
        }

        try {
            LocalDate localDate = parsedDate.toInstant().atZone(DEFAULT_ZONE).toLocalDate();
            LocalTime localTime = LocalTime.parse(time.trim(), DateTimeFormatter.ofPattern("HH:mm"));
            return Date.from(LocalDateTime.of(localDate, localTime).atZone(DEFAULT_ZONE).toInstant());
        } catch (DateTimeParseException e) {
            return parsedDate;
        }
    }

    private Date parseDate(String value) {
        if (isBlank(value)) {
            return null;
        }

        String normalized = value.trim();

        try {
            OffsetDateTime parsed = OffsetDateTime.parse(normalized, DateTimeFormatter.ISO_OFFSET_DATE_TIME);
            return Date.from(parsed.toInstant());
        } catch (DateTimeParseException ignored) {
            // Tenta os formatos sem timezone abaixo.
        }

        for (DateTimeFormatter formatter : DATE_TIME_FORMATS) {
            try {
                LocalDateTime parsed = LocalDateTime.parse(normalized, formatter);
                return Date.from(parsed.atZone(DEFAULT_ZONE).toInstant());
            } catch (DateTimeParseException ignored) {
                // Tenta o proximo formato.
            }
        }

        for (DateTimeFormatter formatter : DATE_FORMATS) {
            try {
                LocalDate parsed = LocalDate.parse(normalized, formatter);
                return Date.from(parsed.atStartOfDay(DEFAULT_ZONE).toInstant());
            } catch (DateTimeParseException ignored) {
                // Tenta o proximo formato.
            }
        }

        return null;
    }

    private Timestamp toTimestamp(Date value) {
        return value == null ? null : new Timestamp(value.getTime());
    }

    private Date firstDate(Date... dates) {
        if (dates == null) {
            return null;
        }

        for (Date date : dates) {
            if (date != null) {
                return date;
            }
        }
        return null;
    }

    private Double firstDouble(Double... values) {
        if (values == null) {
            return null;
        }

        for (Double value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private Double sumDouble(Double... values) {
        if (values == null) {
            return null;
        }

        double total = 0.0;
        boolean hasValue = false;
        for (Double value : values) {
            if (value == null) {
                continue;
            }
            total += value;
            hasValue = true;
        }
        return hasValue ? total : null;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }

        for (String value : values) {
            if (!isBlank(value)) {
                return value;
            }
        }
        return null;
    }

    private String text(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }

        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }

        return value.asText();
    }

    private Integer intValue(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }

        JsonNode value = node.path(field);
        return value.isNumber() ? value.asInt() : null;
    }

    private Double doubleValue(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }

        JsonNode value = node.path(field);
        return value.isNumber() ? value.asDouble() : null;
    }

    private Boolean booleanValue(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }

        JsonNode value = node.path(field);
        return value.isBoolean() ? value.asBoolean() : null;
    }

    private int defaultInt(Integer value) {
        return value == null ? 0 : value;
    }

    private double defaultDouble(Double value) {
        return value == null ? 0.0 : value;
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }

    private boolean isIssued(Integer status, String statusDescription) {
        return Integer.valueOf(4).equals(status) || containsIgnoreCase(statusDescription, "Issued");
    }

    private boolean isCanceled(Integer status, String statusDescription) {
        return Integer.valueOf(5).equals(status) || containsIgnoreCase(statusDescription, "Canceled");
    }

    private Integer mapManagerStatus(Integer woobaStatus, String statusDescription) {
        if (isIssued(woobaStatus, statusDescription)) {
            return 3;
        }
        if (isCanceled(woobaStatus, statusDescription)) {
            return 2;
        }
        if (Integer.valueOf(1).equals(woobaStatus)
                || Integer.valueOf(2).equals(woobaStatus)
                || Integer.valueOf(3).equals(woobaStatus)
                || Integer.valueOf(6).equals(woobaStatus)) {
            return 1;
        }
        return woobaStatus;
    }

    private Integer mapStatusBilhete(Integer woobaStatus, String statusDescription) {
        if (isCanceled(woobaStatus, statusDescription)) {
            return 0;
        }
        return 1;
    }

    private String mapStatusVoo(Integer woobaStatus, String statusDescription) {
        if (isCanceled(woobaStatus, statusDescription)) {
            return "HX";
        }
        return "HK";
    }

    private boolean containsIgnoreCase(String value, String expected) {
        return value != null && expected != null
                && value.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private String joinNonBlank(String... values) {
        StringBuilder builder = new StringBuilder();
        if (values == null) {
            return null;
        }

        for (String value : values) {
            if (isBlank(value)) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(value.trim());
        }

        return builder.length() == 0 ? null : builder.toString();
    }
}
