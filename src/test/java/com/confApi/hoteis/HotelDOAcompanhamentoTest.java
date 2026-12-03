package com.confApi.hoteis;

import com.confApi.db.confManager.hotel.model.HotelPreReserva;
import com.confApi.db.confManager.reservaHotel.dto.ReservaHotel;
import com.confApi.hoteis.model.reserva.ReservarRequestFront;
import com.confApi.hub.hotel.dto.HotelReserva;
import com.confApi.hub.hotel.dto.ReservasHotelRs;
import java.security.Principal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HotelDOAcompanhamentoTest {
    private static final String REFERENCIA = "20fc31f9-662f-43c3-8326-ffe42a16ea40";
    private static final String LOCALIZADOR = "HotelDO:10967952152";
    private final Principal usuario = () -> "teste";
    private final HotelClientV2 client = mock(HotelClientV2.class);
    private final HotelServiceV2 integracao = mock(HotelServiceV2.class);
    private final HotelDOReservaService service = new HotelDOReservaService(client, integracao);
    private final HotelPreReserva preReserva = new HotelPreReserva();
    private final ReservarRequestFront pedido = new ReservarRequestFront();

    @BeforeEach
    void preparar() {
        preReserva.setIdentificador(REFERENCIA);
        pedido.setIdentificador(REFERENCIA);
        pedido.setCodgHotel("272559");
        when(client.prepararReserva(preReserva)).thenReturn(pedido);
    }

    @Test
    void pendenciaRetornaLocalizadorEGravaDepoisDeConfirmadoSemRecomprar() {
        when(integracao.efetuarReserva(pedido)).thenReturn(reserva("Pending"));
        HotelReserva confirmada = reserva("Reserved");
        when(integracao.consultarReservaHotelDO(LOCALIZADOR)).thenReturn(reserva("Pending"), confirmada);
        ReservaHotel gravada = new ReservaHotel();
        when(client.gravarReservaConfirmada(confirmada, preReserva, pedido, false)).thenReturn(gravada);

        var pendente = assertThrows(HotelDOReservaService.EmProcessamento.class, () -> service.reservar(preReserva, usuario));
        assertEquals(LOCALIZADOR, pendente.acompanhamento().localizador());
        assertEquals(HttpStatus.ACCEPTED, new HotelControllerV2(client, service).acompanharHotelDO(pendente).getStatusCode());
        verify(client, never()).gravarReservaConfirmada(any(), any(), any(), anyBoolean());
        assertThrows(HotelDOReservaService.EmProcessamento.class, () -> service.consultar(REFERENCIA, usuario));
        assertSame(gravada, service.consultar(REFERENCIA, usuario));
        assertSame(gravada, service.reservar(preReserva, usuario));
        verify(client, times(1)).gravarReservaConfirmada(confirmada, preReserva, pedido, false);
        verify(integracao, times(1)).efetuarReserva(pedido);
    }

    @Test
    void timeoutDaCompraConsultaReferenciaOriginalSomenteParaODono() {
        when(integracao.efetuarReserva(pedido)).thenThrow(new ResourceAccessException("timeout"));
        var pendente = assertThrows(HotelDOReservaService.EmProcessamento.class, () -> service.reservar(preReserva, usuario));
        assertNull(pendente.acompanhamento().localizador());
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ResponseStatusException.class, () -> service.consultar(REFERENCIA, () -> "outro")).getStatus());
        when(integracao.consultarReservaHotelDO(REFERENCIA)).thenReturn(reserva("Pending"));
        assertThrows(HotelDOReservaService.EmProcessamento.class, () -> service.consultar(REFERENCIA, usuario));
        verify(integracao, times(1)).efetuarReserva(pedido);
        verify(integracao, times(1)).consultarReservaHotelDO(REFERENCIA);
    }

    private static HotelReserva reserva(String status) {
        ReservasHotelRs item = new ReservasHotelRs();
        item.setIdentificador(LOCALIZADOR);
        item.setStatus(status);
        HotelReserva reserva = new HotelReserva();
        reserva.setCodgHotel("272559");
        reserva.setReservasHotelRsList(List.of(item));
        return reserva;
    }
}
