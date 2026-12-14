package com.confApi.db.confManager.seguro.reserva;

import com.confApi.db.confManager.seguro.reserva.DTO.CancelamentoRequestDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("manager/seguro/reserva")
public class SeguroReservaController {

    @Autowired
    private SeguroReservaService seguroReservaService;

    @GetMapping("/findAll")
    public List<SeguroReserva> findAllSeguroReservas(){
        return seguroReservaService.findAll();
    }

    @GetMapping("/findById/{id}")
    public ResponseEntity<SeguroReserva> findSeguroReservaById(@PathVariable Integer id){
        Optional<SeguroReserva>seguroReserva = seguroReservaService.findById(id);
        return seguroReserva.map(ResponseEntity::ok).orElseGet(()->ResponseEntity.notFound().build());
    }
    
    @GetMapping("/findByLocalizador/{localizador}")
    public ResponseEntity<SeguroReserva> findByLocalizador(@PathVariable String localizador){
        Optional<SeguroReserva>seguroReserva = seguroReservaService.findByLocalizador(localizador);
        return seguroReserva.map(ResponseEntity::ok).orElseGet(()->ResponseEntity.notFound().build());
    }

    @PostMapping("/save")
    public SeguroReserva createSeguroReserva(@RequestBody SeguroReserva seguroReserva){
        return seguroReservaService.save(seguroReserva);
    }

    @PutMapping("/updateById/{id}")
    public ResponseEntity<SeguroReserva> updateSeguroReservaById(@RequestBody SeguroReserva seguroReserva,
                                                                 @PathVariable Integer id){

        if(!seguroReservaService.findById(id).isPresent()){
            return ResponseEntity.notFound().build();
        }

        seguroReserva.setCodgReservaSeguro(id);

        return ResponseEntity.ok(seguroReservaService.save(seguroReserva));
    }

    @DeleteMapping("/deleteById/{id}")
    public ResponseEntity<Void> deleteSeguroReservaById(@PathVariable Integer id){

        if(!seguroReservaService.findById(id).isPresent()){
            return ResponseEntity.notFound().build();
        }

        seguroReservaService.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/cancelar/{id}")
    public ResponseEntity<Void> cancelarReserva(@RequestBody CancelamentoRequestDTO cancelamentoRequestDTO,
            @PathVariable Integer id,
            @RequestHeader(value = "X-Usuario-Token", required = false) String tokenUsuario,
            @RequestHeader(value = "X-Cancelamento-Tentativa", required = false) String tentativa){

        if (!seguroReservaService.findById(id).isPresent()){
            return ResponseEntity.notFound().build();
        }
        cancelamentoRequestDTO.setCodgReserva(id);
        seguroReservaService.cancelarReservaSeguro(cancelamentoRequestDTO, tokenUsuario, tentativa);

        return ResponseEntity.noContent().build();
    }
}
