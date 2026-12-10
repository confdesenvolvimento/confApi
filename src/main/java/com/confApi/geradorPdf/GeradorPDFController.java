package com.confApi.geradorPdf;

import com.confApi.geradorPdf.aereo.GeradorAereoPDF;
import com.confApi.geradorPdf.aereo.GeradorAereoPDFModel;
import com.confApi.geradorPdf.carro.GeradorCarroPDFModel;
import com.confApi.geradorPdf.hotel.GeradorHotelPDFModel;
import com.confApi.geradorPdf.rodoviario.GeradorRodoviarioPDFModel;
import com.confApi.geradorPdf.seguro.GeradorSeguroPDFModel;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;

@RestController
@RequestMapping("/api/geradorPDF")
public class GeradorPDFController {

    private static final System.Logger LOGGER =
            System.getLogger(GeradorPDFController.class.getName());

    @Autowired
    private GeradorPDFService geradorPDFService;

    @PostMapping("/gerarAereoPDF")
    public ResponseEntity<byte[]> geradorAereoPdf(
            @RequestBody GeradorAereoPDFModel geradorAereoPDFModel) throws IOException {
        byte[] pdfBytes = geradorPDFService.gerarPopularAereoPDF(geradorAereoPDFModel);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentLength(pdfBytes.length);
        headers.setContentDisposition(ContentDisposition.inline()
                .filename("reserva-"
                          + geradorAereoPDFModel.getReservaAereoModel().getLocalizador()
                          + ".pdf")
                .build());

        return new ResponseEntity<>(pdfBytes, headers, HttpStatus.OK);
    }

    @PostMapping("/reservaAereo")
    public void geradorPdf2(
            @RequestBody GeradorAereoPDFModel geradorAereoPDFModel) throws IOException {
        geradorPDFService.popularAereoPDF(geradorAereoPDFModel);
    }

    @PostMapping("/reservaHotel")
    public void geradorHotelPdf(@RequestBody GeradorHotelPDFModel geradorHotelPDFModel) {
        geradorPDFService.popularHotelPDF(geradorHotelPDFModel);
    }

    @PostMapping("/reservaCarro")
    public void geradorCarroPdf(@RequestBody GeradorCarroPDFModel geradorCarroPDFModel) {
        geradorPDFService.popularCarroPDF(geradorCarroPDFModel);
    }

    @PostMapping(value = {"/gerarCarroPDF", "/gerarCarroPDF/"},
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> gerarCarroPDF(@RequestBody GeradorCarroPDFModel modelo) {
        if (modelo == null || modelo.getReservaCarroModelPDF() == null) {
            return ResponseEntity.badRequest().build();
        }

        try {
            byte[] pdfBytes = geradorPDFService.gerarPopularCarroPDF(modelo);
            if (pdfBytes == null || pdfBytes.length < 5
                || pdfBytes[0] != '%' || pdfBytes[1] != 'P'
                || pdfBytes[2] != 'D' || pdfBytes[3] != 'F'
                || pdfBytes[4] != '-') {
                LOGGER.log(System.Logger.Level.ERROR,
                        "O serviço retornou um PDF de carro inválido.");
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
            }

            String localizador = modelo.getReservaCarroModelPDF().getLocalizadorSistema();
            if (localizador == null || localizador.isBlank()) {
                localizador = modelo.getReservaCarroModelPDF().getLocalizadorLocadora();
            }
            if (localizador == null || localizador.isBlank()) {
                localizador = "reserva";
            }
            localizador = localizador.trim().replaceAll("[^A-Za-z0-9_-]", "_");

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_PDF);
            headers.setContentLength(pdfBytes.length);
            headers.setContentDisposition(ContentDisposition.inline()
                    .filename("reserva-carro-" + localizador + ".pdf")
                    .build());
            headers.setCacheControl("no-store");

            return new ResponseEntity<>(pdfBytes, headers, HttpStatus.OK);
        } catch (RestClientException | IllegalStateException ex) {
            LOGGER.log(System.Logger.Level.ERROR,
                    "Falha ao consultar o serviço de geração do PDF do carro.", ex);
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
    }

    @PostMapping({"/reservaRodoviario", "/reservaRodoviario/"})
    public void geradorRodoviarioPdf(@RequestBody GeradorRodoviarioPDFModel modelo) {
        geradorPDFService.popularRodoviarioPDF(modelo);
    }

    @PostMapping({"/gerarRodoviarioPDF", "/gerarRodoviarioPDF/"})
    public ResponseEntity<byte[]> gerarRodoviarioPDF(
            @RequestBody GeradorRodoviarioPDFModel modelo) {
        byte[] pdfBytes = geradorPDFService.gerarPopularRodoviarioPDF(modelo);
        String localizador = modelo.getReservaRodoviarioModelPDF().getLocalizador().trim()
                .replaceAll("[^A-Za-z0-9_-]", "_");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentLength(pdfBytes.length);
        headers.setContentDisposition(ContentDisposition.inline()
                .filename("reserva-rodoviaria-" + localizador + ".pdf")
                .build());

        return new ResponseEntity<>(pdfBytes, headers, HttpStatus.OK);
    }

    @PostMapping("/reservaSeguro")
    public void geradorSeguroPdf(@RequestBody GeradorSeguroPDFModel geradorSeguroPDFModel) {
        System.out.println("chegou no geradorSeguroPDFModel:: " + geradorSeguroPDFModel);
        geradorPDFService.popularSeguroPDF(geradorSeguroPDFModel);
    }

    @PostMapping("/reservaAereoApp")
    public void geradorPdfApp(@RequestBody GeradorAereoPDF geradorAereoPDF) throws IOException {
        geradorPDFService.popularAereoPDFApp(geradorAereoPDF);
    }
}
