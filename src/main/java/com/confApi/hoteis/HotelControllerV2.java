package com.confApi.hoteis;

import com.confApi.db.confManager.hotel.model.HotelPreReserva;
import com.confApi.db.confManager.hotel.model.HotelResponse;
import com.confApi.db.confManager.hotel.model.ReservaHotelModel;
import com.confApi.db.confManager.reservaHotel.dto.ReservaHotel;
import com.confApi.hoteis.model.pesquisa.HotelPesquisaModelFront;
import com.confApi.hoteis.model.reserva.CancelarReservaRequestHotelFront;
import com.confApi.hoteis.model.reserva.HotelCarregaModelFront;
import com.confApi.hub.hotel.dto.HotelReserva;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.security.Principal;

@RestController
@RequestMapping("/v2/hoteis")
public class HotelControllerV2 {

    private final HotelClientV2 service;
    private final HotelDOReservaService hotelDO;

    public HotelControllerV2(HotelClientV2 service, HotelDOReservaService hotelDO) {
        this.service = service;
        this.hotelDO = hotelDO;
    }

    @PostMapping("/pesquisar")
    public List<HotelResponse> pesquisar(@RequestBody HotelPesquisaModelFront req) {
        return service.pesquisar(req);
    }

    @PostMapping("/efetuarReserva")
    public ReservaHotel efetuarReserva(@RequestBody HotelPreReserva req, Principal principal) {
        if (req.getHotel() != null && "HotelDO".equalsIgnoreCase(req.getHotel().getNomeSistema())) {
            return hotelDO.reservar(req, principal);
        }
        return service.efetuarReserva(req);
    }

    @PostMapping("/consultarConfirmacaoHotelDO")
    public ReservaHotel consultarConfirmacaoHotelDO(@RequestBody ConsultaHotelDO req, Principal principal) {
        return hotelDO.consultar(req.referencia(), principal);
    }

    public record ConsultaHotelDO(String referencia) {}

    @ExceptionHandler(HotelDOReservaService.EmProcessamento.class)
    ResponseEntity<HotelDOReservaService.Acompanhamento> acompanharHotelDO(HotelDOReservaService.EmProcessamento falha) {
        return ResponseEntity.accepted().body(falha.acompanhamento());
    }

    @ExceptionHandler(ReservaOmnibeesFalha.class)
    ResponseEntity<ReservaOmnibeesFalha.Resposta> informarFalhaOmnibees(ReservaOmnibeesFalha falha) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(falha.resposta());
    }

    @PostMapping("/carregarReserva")
    public HotelReserva carregarReserva(@RequestBody HotelCarregaModelFront req) {
        return service.carregarReserva(req);
    }

    @PostMapping("/cancelaHotel")
    public String cancelarReserva(@RequestBody ReservaHotelModel req) {
        return service.cancelarReserva(req);
    }
}
