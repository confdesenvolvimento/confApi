package com.confApi.vendasmanuais;

import com.confApi.confApp.ConfAppService;
import com.confApi.config.UrlConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@RestController
@RequestMapping("/v1/vendas-manuais")
public class VendasManuaisController {
    private final RestTemplate http;
    private final ConfAppService applicationAuth;
    private final ObjectMapper mapper;

    public VendasManuaisController(@Qualifier("rodoviarioRestTemplate") RestTemplate http,
                                  ConfAppService applicationAuth, ObjectMapper mapper) {
        this.http = http;
        this.applicationAuth = applicationAuth;
        this.mapper = mapper;
    }

    @GetMapping("/opcoes")
    public ResponseEntity<byte[]> opcoes(@RequestHeader("X-Usuario-Token") String usuario) {
        return encaminhar(HttpMethod.GET, usuario, null, "opcoes");
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> criar(@RequestHeader("X-Usuario-Token") String usuario, @RequestBody byte[] venda) {
        return encaminhar(HttpMethod.POST, usuario, venda);
    }

    @GetMapping("/{id}")
    public ResponseEntity<byte[]> consultar(@RequestHeader("X-Usuario-Token") String usuario,
                                            @PathVariable String id) {
        if (!id.matches("MAN-[0-9a-fA-F-]{36}")) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return encaminhar(HttpMethod.GET, usuario, null, id);
    }

    private ResponseEntity<byte[]> encaminhar(HttpMethod metodo, String usuario, byte[] corpo, String... sufixo) {
        if (usuario.isBlank()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Informe o token do usuário.");
        if (corpo != null && corpo.length > 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "O lançamento excede o tamanho permitido.");
        }
        String base = UrlConfig.URL_CONFIANCA_MANAGER;
        if (base == null || base.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Manager indisponível.");
        }
        URI uri = UriComponentsBuilder.fromHttpUrl(base).pathSegment("vendasManuais")
                .pathSegment(sufixo).build().encode().toUri();
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(token());
        headers.set("X-Usuario-Token", usuario);
        if (corpo != null) headers.setContentType(MediaType.APPLICATION_JSON);

        try {
            ResponseEntity<byte[]> origem = http.exchange(uri, metodo, new HttpEntity<>(corpo, headers), byte[].class);
            return resposta(origem.getStatusCodeValue(), origem.getBody());
        } catch (HttpStatusCodeException ex) {
            int status = ex.getRawStatusCode();
            if (status >= 400 && status < 500 || status == 503) {
                return resposta(status, mensagemManager(ex.getResponseBodyAsByteArray()));
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Falha na consulta de vendas manuais no Manager.");
        } catch (ResourceAccessException ex) {
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Tempo limite na consulta de vendas manuais no Manager.");
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Resposta inválida do Manager.");
        }
    }

    private byte[] mensagemManager(byte[] corpo) {
        try {
            JsonNode node = mapper.readTree(corpo);
            JsonNode mensagem = node == null ? null : node.path("mensagem");
            if (mensagem != null && mensagem.isTextual()) {
                return mapper.writeValueAsBytes(mapper.createObjectNode().put("mensagem", mensagem.textValue()));
            }
        } catch (java.io.IOException ex) {
            // O Manager pode responder sem corpo em erros de autenticação.
        }
        return new byte[0];
    }

    private ResponseEntity<byte[]> resposta(int status, byte[] corpo) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore()).body(corpo);
    }

    private String token() {
        try {
            var resposta = applicationAuth.token();
            if (resposta != null && resposta.getToken() != null && !resposta.getToken().isBlank()) return resposta.getToken();
        } catch (RuntimeException ex) {
            // A exceção de autenticação pode carregar a requisição original.
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Autenticação do Manager indisponível.");
    }
}
