package com.confApi.mobile;

import com.confApi.rodoviario.RodoviarioReservaService;
import com.confApi.rodoviario.dto.RodoviarioCompraModel;
import com.confApi.rodoviario.dto.RodoviarioReservaOperacaoResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MobileRodoviarioPreReservaTest {
    @Test void reabreReservaDaAgenciaEDesabilitaNovaCobrancaAposFalhaInconclusiva() throws Exception {
        var dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE SCHEMA ConfiancaManger");
        jdbc.execute("""
                CREATE TABLE ConfiancaManger.rodoviario_pre_reserva_mobile (
                  protocolo CHAR(36) PRIMARY KEY, agencia INT, usuario INT, fase VARCHAR(16),
                  atualizado_em TIMESTAMP(3), expira_em TIMESTAMP(3), booking VARCHAR(255), valor DECIMAL(15,2),
                  pedido MEDIUMTEXT, trechos MEDIUMTEXT, id_reserva INT, id_recebimento INT, mensagem VARCHAR(255))
                """);
        var json = new ObjectMapper();
        var servico = mock(RodoviarioReservaService.class);
        var protocolo = UUID.randomUUID().toString();
        var pedido = json.readValue("""
                {"reservaRodoviario":{},"emissao":{"email":"teste@example.test"},
                 "dadosManager":{"chaveIdempotencia":"%s","reserva":{"codgAgencia":7,"codgUsuarioCriacao":9},
                 "valores":{"valorTotalMkp":22.40}}}
                """.formatted(protocolo), RodoviarioCompraModel.class);
        var fornecedor = json.readTree("""
                {"dados":{"expiraEm":"%s","trechos":[{"passageiros":[{"nome":"Teste QA",
                 "poltrona":"01","documento":"11111111111"}]}]}}
                """.formatted(OffsetDateTime.now().plusMinutes(10)));
        var booking = new RodoviarioReservaOperacaoResponse();
        booking.setSuccess(true);
        booking.setCodigoReservaTemporaria("booking123");
        booking.setValorAtualizado(new BigDecimal("22.40"));
        booking.setFornecedor(fornecedor);
        when(servico.abrirPreReserva(any())).thenReturn(booking);

        var primeiraInstancia = new MobileRodoviarioPreReserva(servico, dataSource, json);
        JsonNode detalhe = primeiraInstancia.criar(pedido, 7, 9);
        assertEquals("PENDENTE", detalhe.path("fase").asText());
        assertFalse(detalhe.toString().contains("11111111111"));
        verify(servico, never()).pagarPreReserva(any(), anyString(), any());

        var segundaInstancia = new MobileRodoviarioPreReserva(servico, dataSource, json);
        assertEquals(protocolo, segundaInstancia.listar(7).get(0).path("protocolo").asText());
        assertThrows(MobileFailure.class, () -> segundaInstancia.consultar(protocolo, 8, "teste"));
        assertEquals("PENDENTE", segundaInstancia.criar(pedido, 7, 9).path("fase").asText());
        verify(servico, times(1)).abrirPreReserva(any());

        var recebimento = json.readTree("""
                {"codgFormaPagamento":1,"valorPagamento":22.40,"formaDePagamento":{"codgFormaPagto":1}}
                """);
        when(servico.pagarPreReserva(any(), eq("teste"), any())).thenAnswer(chamada -> {
            Consumer<Integer> guardar = chamada.getArgument(2);
            guardar.accept(500);
            assertEquals("PAGANDO", primeiraInstancia.pagar(protocolo, 7, "teste", recebimento).path("fase").asText());
            throw new IllegalStateException("Resposta do fornecedor indisponível");
        });
        assertEquals("CONFERENCIA", segundaInstancia.pagar(protocolo, 7, "teste", recebimento).path("fase").asText());
        assertEquals("CONFERENCIA", primeiraInstancia.pagar(protocolo, 7, "teste", recebimento).path("fase").asText());
        verify(servico, times(1)).pagarPreReserva(any(), eq("teste"), any());

        when(servico.reconciliarPreReserva(any(), eq("teste"), eq(500))).thenReturn(new RodoviarioReservaOperacaoResponse());
        segundaInstancia.consultar(protocolo, 7, "teste");
        verify(servico).reconciliarPreReserva(any(), eq("teste"), eq(500));
    }
}
