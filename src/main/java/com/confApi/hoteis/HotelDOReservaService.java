package com.confApi.hoteis;

import com.confApi.db.confManager.hotel.model.HotelPreReserva;
import com.confApi.db.confManager.reservaHotel.dto.ReservaHotel;
import com.confApi.hoteis.model.reserva.ReservarRequestFront;
import com.confApi.hub.hotel.dto.HotelReserva;
import com.confApi.hub.hotel.dto.ReservasHotelRs;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HotelDOReservaService {
    private static final Pattern REFERENCIA = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Pattern LOCALIZADOR = Pattern.compile("HotelDO:[0-9]{1,32}");
    private static final Duration RETENCAO = Duration.ofHours(2);
    private static final int LIMITE_TENTATIVAS = 500;
    private final Map<String, Tentativa> tentativas = new HashMap<>();
    private final HotelClientV2 client;
    private final HotelServiceV2 integracao;

    public HotelDOReservaService(HotelClientV2 client, HotelServiceV2 integracao) {
        this.client = client;
        this.integracao = integracao;
    }

    public record Acompanhamento(String referencia, String localizador) {}

    static final class EmProcessamento extends RuntimeException {
        private final Acompanhamento acompanhamento;

        private EmProcessamento(Tentativa tentativa) {
            acompanhamento = new Acompanhamento(tentativa.pedido.getIdentificador(), tentativa.localizador);
        }

        Acompanhamento acompanhamento() {
            return acompanhamento;
        }
    }

    private static final class Tentativa {
        private final Instant criada = Instant.now();
        private final String dono;
        private final HotelPreReserva preReserva;
        private final ReservarRequestFront pedido;
        private String localizador;
        private boolean enviada;
        private ReservaHotel confirmada;

        private Tentativa(String dono, HotelPreReserva preReserva, ReservarRequestFront pedido) {
            this.dono = dono;
            this.preReserva = preReserva;
            this.pedido = pedido;
        }
    }

    ReservaHotel reservar(HotelPreReserva preReserva, Principal principal) {
        String dono = dono(principal);
        String referencia = validarReferencia(preReserva.getIdentificador());
        Tentativa tentativa = obterTentativa(referencia, dono, preReserva);
        synchronized (tentativa) {
            if (tentativa.enviada) return consultar(tentativa);
            tentativa.enviada = true;
            HotelReserva retorno;
            try {
                retorno = integracao.efetuarReserva(tentativa.pedido);
            } catch (ResponseStatusException e) {
                // A única rejeição com este status na integração é a modalidade indisponível antes do book.
                if (e.getStatus() == HttpStatus.CONFLICT
                        && HotelServiceV2.PAGAMENTO_HOTELDO_INDISPONIVEL.equals(e.getReason())) tentativa.enviada = false;
                throw e;
            } catch (RestClientException e) {
                throw new EmProcessamento(tentativa);
            }
            return conferir(tentativa, retorno);
        }
    }

    ReservaHotel consultar(String referencia, Principal principal) {
        Tentativa tentativa = obterTentativa(validarReferencia(referencia), dono(principal), null);
        synchronized (tentativa) {
            if (!tentativa.enviada) throw tentativaNaoEncontrada();
            return consultar(tentativa);
        }
    }

    private ReservaHotel consultar(Tentativa tentativa) {
        if (tentativa.confirmada != null) return tentativa.confirmada;
        String identificador = tentativa.localizador == null
                ? tentativa.pedido.getIdentificador() : tentativa.localizador;
        HotelReserva retorno;
        try {
            retorno = integracao.consultarReservaHotelDO(identificador);
        } catch (RestClientException e) {
            throw new EmProcessamento(tentativa);
        }
        return conferir(tentativa, retorno);
    }

    private ReservaHotel conferir(Tentativa tentativa, HotelReserva retorno) {
        if (retorno == null || retorno.getReservasHotelRsList() == null || retorno.getReservasHotelRsList().size() != 1) {
            throw new EmProcessamento(tentativa);
        }
        ReservasHotelRs fornecedor = retorno.getReservasHotelRsList().get(0);
        if (fornecedor == null || fornecedor.getIdentificador() == null || !LOCALIZADOR.matcher(fornecedor.getIdentificador()).matches()
                || !Objects.equals(tentativa.pedido.getCodgHotel(), retorno.getCodgHotel())
                || tentativa.localizador != null && !tentativa.localizador.equals(fornecedor.getIdentificador())) {
            throw new EmProcessamento(tentativa);
        }
        tentativa.localizador = fornecedor.getIdentificador();
        String status = fornecedor.getStatus();
        if ("Cancelled".equalsIgnoreCase(status) || "RequestDenied".equalsIgnoreCase(status)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "O HotelDO encerrou a reserva sem confirmação.");
        }
        if (!"Reserved".equalsIgnoreCase(status) && !"Confirmed".equalsIgnoreCase(status)) {
            throw new EmProcessamento(tentativa);
        }
        try {
            tentativa.confirmada = client.gravarReservaConfirmada(retorno, tentativa.preReserva, tentativa.pedido, false);
            return tentativa.confirmada;
        } catch (RuntimeException e) {
            throw new EmProcessamento(tentativa);
        }
    }

    private synchronized Tentativa obterTentativa(String referencia, String dono, HotelPreReserva preReserva) {
        Instant limite = Instant.now().minus(RETENCAO);
        tentativas.values().removeIf(tentativa -> tentativa.criada.isBefore(limite));
        Tentativa existente = tentativas.get(referencia);
        if (existente != null) {
            if (!dono.equals(existente.dono)) throw tentativaNaoEncontrada();
            return existente;
        }
        if (preReserva == null) throw tentativaNaoEncontrada();
        if (tentativas.size() >= LIMITE_TENTATIVAS) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        Tentativa tentativa = new Tentativa(dono, preReserva, client.prepararReserva(preReserva));
        tentativas.put(referencia, tentativa);
        return tentativa;
    }

    private static String validarReferencia(String referencia) {
        if (referencia == null || !REFERENCIA.matcher(referencia).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe a referência externa da reserva HotelDO.");
        }
        return referencia;
    }

    private static String dono(Principal principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return principal.getName();
    }

    private static ResponseStatusException tentativaNaoEncontrada() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "A tentativa HotelDO não está disponível para acompanhamento.");
    }
}
