package com.confApi.mobile;

import com.confApi.model.RecebimentoModel;
import com.confApi.rodoviario.RodoviarioIntegracaoException;
import com.confApi.rodoviario.RodoviarioReservaService;
import com.confApi.rodoviario.dto.RodoviarioCompraModel;
import com.confApi.rodoviario.dto.RodoviarioReservaOperacaoResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

@Component
final class MobileRodoviarioPreReserva {
    private static final String TABELA = "ConfiancaManger.rodoviario_pre_reserva_mobile";
    // Superior ao timeout das chamadas consecutivas de pagamento, emissão e sincronização.
    private static final Duration LIMITE_OPERACAO = Duration.ofMinutes(30);

    private enum Fase { RESERVANDO, PENDENTE, PAGANDO, CONFERENCIA, CONCLUIDA, EXPIRADA, FALHOU }

    private record PreReserva(String protocolo, int agencia, int usuario, Fase fase, Instant atualizado,
                              Instant expira, String booking, BigDecimal valor, String pedido, String trechos,
                              Integer idReserva, Integer idRecebimento, String mensagem) {}

    private static final RowMapper<PreReserva> LINHA = (row, i) -> new PreReserva(
            row.getString("protocolo"), row.getInt("agencia"), row.getInt("usuario"),
            Fase.valueOf(row.getString("fase")), row.getTimestamp("atualizado_em").toInstant(),
            row.getTimestamp("expira_em") == null ? null : row.getTimestamp("expira_em").toInstant(),
            row.getString("booking"), row.getBigDecimal("valor"), row.getString("pedido"),
            row.getString("trechos"), row.getObject("id_reserva", Integer.class),
            row.getObject("id_recebimento", Integer.class), row.getString("mensagem"));

    private final RodoviarioReservaService reservas;
    private final JdbcTemplate banco;
    private final ObjectMapper json;

    MobileRodoviarioPreReserva(RodoviarioReservaService reservas, @Qualifier("dataSource") DataSource dados, ObjectMapper json) {
        this.reservas = reservas;
        this.banco = new JdbcTemplate(dados);
        this.banco.setQueryTimeout(5);
        this.json = json;
    }

    JsonNode criar(RodoviarioCompraModel pedido, int agencia, int usuario) {
        String protocolo = protocolo(pedido.getDadosManager().getChaveIdempotencia());
        reservas.validarPreReserva(pedido);
        try {
            banco.update("INSERT INTO " + TABELA + " (protocolo, agencia, usuario, fase, atualizado_em) VALUES (?, ?, ?, ?, ?)",
                    protocolo, agencia, usuario, Fase.RESERVANDO.name(), agora());
        } catch (DuplicateKeyException repetida) {
            PreReserva existente = obter(protocolo, agencia);
            if (existente.usuario() != usuario) throw new MobileFailure(404, "RESERVA_INDISPONIVEL");
            return exibir(existente);
        }

        var reserva = obter(protocolo, agencia);
        RodoviarioReservaOperacaoResponse resultado;
        try {
            resultado = reservas.abrirPreReserva(pedido);
        } catch (RuntimeException ex) {
            atualizar(reserva, Fase.FALHOU, null, null, null, null, null, null,
                    "O fornecedor não confirmou as poltronas. Consulte a disponibilidade antes de tentar novamente.");
            return exibir(obter(protocolo, agencia));
        }
        if (!resultado.isSuccess()) {
            atualizar(reserva, Fase.FALHOU, null, null, null, null, null, null, resultado.getMensagem());
            return exibir(obter(protocolo, agencia));
        }
        JsonNode booking = resultado.getFornecedor().path("dados");
        Instant expira = OffsetDateTime.parse(booking.path("expiraEm").asText()).toInstant();
        var pedidoEmissao = json.createObjectNode();
        pedidoEmissao.set("dadosManager", json.valueToTree(pedido.getDadosManager()));
        pedidoEmissao.set("emissao", ((ObjectNode) pedido.getEmissao().deepCopy())
                .put("codigoReserva", resultado.getCodigoReservaTemporaria()));
        atualizar(reserva, Fase.PENDENTE, expira, resultado.getCodigoReservaTemporaria(),
                resultado.getValorAtualizado(), pedidoEmissao.toString(), resumir(booking.path("trechos")).toString(),
                null, null);
        return exibir(obter(protocolo, agencia));
    }

    JsonNode listar(int agencia) {
        var lista = json.createArrayNode();
        banco.query("SELECT * FROM " + TABELA + " WHERE agencia = ? AND fase IN "
                        + "('RESERVANDO','PENDENTE','PAGANDO','CONFERENCIA') ORDER BY atualizado_em DESC LIMIT 100",
                LINHA, agencia).stream().map(this::atualizarPrazo)
                .filter(item -> item.fase() != Fase.EXPIRADA && item.fase() != Fase.FALHOU)
                .forEach(item -> lista.add(exibir(item)));
        return lista;
    }

    JsonNode consultar(String protocolo, int agencia, String token) {
        var reserva = atualizarPrazo(obter(protocolo(protocolo), agencia));
        if (reserva.fase() == Fase.CONFERENCIA) {
            try {
                var resultado = reservas.reconciliarPreReserva(compra(reserva), token, reserva.idRecebimento());
                Integer id = idConfirmado(resultado);
                if (id != null) {
                    atualizar(reserva, Fase.CONCLUIDA, null, null, reserva.valor(), null, null,
                            id, "Pagamento confirmado.");
                    reserva = obter(reserva.protocolo(), agencia);
                }
            } catch (RodoviarioIntegracaoException ex) {
                // Consulta de compra por referência é segura enquanto o pagamento anterior estiver inconclusivo.
                if (ex.getStatus() == 401 || ex.getStatus() == 403) throw ex;
            }
        }
        return exibir(reserva);
    }

    JsonNode pagar(String protocolo, int agencia, String token, JsonNode dados) {
        var reserva = atualizarPrazo(obter(protocolo(protocolo), agencia));
        if (reserva.fase() != Fase.PENDENTE) return exibir(reserva);
        var recebimento = json.convertValue(dados, RecebimentoModel.class);
        if (recebimento == null || recebimento.getValorPagamento() == null
                || !Double.isFinite(recebimento.getValorPagamento())
                || BigDecimal.valueOf(recebimento.getValorPagamento()).compareTo(reserva.valor()) != 0) {
            return ((ObjectNode) exibir(reserva)).put("mensagem", "Confira o total atualizado antes de pagar.");
        }
        var pedido = compra(reserva);
        pedido.setRecebimento(recebimento);
        reservas.validarPagamentoPreReserva(pedido);

        if (!atualizar(reserva, Fase.PAGANDO, reserva.expira(), reserva.booking(), reserva.valor(),
                reserva.pedido(), reserva.trechos(), null, null)) {
            return exibir(obter(reserva.protocolo(), agencia));
        }
        reserva = obter(reserva.protocolo(), agencia);
        try {
            String protocoloAtivo = reserva.protocolo();
            var resultado = reservas.pagarPreReserva(pedido, token, id -> {
                int alterados = banco.update("UPDATE " + TABELA + " SET id_recebimento=? "
                        + "WHERE protocolo=? AND agencia=? AND fase='PAGANDO'", id, protocoloAtivo, agencia);
                if (alterados != 1) throw new IllegalStateException("Vínculo do recebimento indisponível.");
            });
            finalizarPagamento(reserva, resultado);
        } catch (RuntimeException ex) {
            marcarConferencia(reserva);
        }
        return exibir(obter(reserva.protocolo(), agencia));
    }

    private void finalizarPagamento(PreReserva reserva, RodoviarioReservaOperacaoResponse resultado) {
        Integer id = idConfirmado(resultado);
        if (id != null) {
            atualizar(reserva, Fase.CONCLUIDA, null, null, reserva.valor(), null, null, id, "Pagamento confirmado.");
            return;
        }
        if (resultado.isRequerConferencia()) {
            marcarConferencia(reserva);
            return;
        }
        BigDecimal preco = resultado.getValorAtualizado();
        if ("PRECO_ALTERADO".equals(resultado.getCodigo()) && preco != null) {
            atualizar(reserva, Fase.PENDENTE, reserva.expira(), reserva.booking(), preco,
                    reserva.pedido(), reserva.trechos(), null, resultado.getMensagem());
        } else if ("PAGAMENTO_RECUSADO".equals(resultado.getCodigo())) {
            atualizar(reserva, Fase.PENDENTE, reserva.expira(), reserva.booking(), reserva.valor(),
                    reserva.pedido(), reserva.trechos(), null, resultado.getMensagem());
        } else {
            atualizar(reserva, Fase.FALHOU, null, null, reserva.valor(), null, reserva.trechos(),
                    null, "A reserva não está disponível para pagamento. Atualize a pesquisa.");
        }
    }

    private void marcarConferencia(PreReserva reserva) {
        atualizar(reserva, Fase.CONFERENCIA, reserva.expira(), reserva.booking(), reserva.valor(),
                reserva.pedido(), reserva.trechos(), null, "Pagamento em conferência. Atualize a situação desta reserva.");
    }

    private Integer idConfirmado(RodoviarioReservaOperacaoResponse resultado) {
        return resultado.isSuccess() && !resultado.isRequerConferencia() && resultado.getReserva() != null
                && resultado.getReserva().getReserva() != null
                ? resultado.getReserva().getReserva().getCodgReservaRodoviario() : null;
    }

    private PreReserva atualizarPrazo(PreReserva reserva) {
        Instant agora = Instant.now();
        if (reserva.fase() == Fase.PENDENTE && !reserva.expira().isAfter(agora)) {
            atualizar(reserva, Fase.EXPIRADA, reserva.expira(), null, reserva.valor(), null, reserva.trechos(),
                    null, "O prazo da reserva expirou. Pesquise novamente para selecionar outras poltronas.");
        } else if ((reserva.fase() == Fase.RESERVANDO || reserva.fase() == Fase.PAGANDO)
                && reserva.atualizado().plus(LIMITE_OPERACAO).isBefore(agora)) {
            if (reserva.fase() == Fase.PAGANDO) marcarConferencia(reserva);
            if (reserva.fase() == Fase.RESERVANDO) {
                atualizar(reserva, Fase.FALHOU, null, null, null, null, null, null, "Reserva interrompida.");
            }
        } else {
            return reserva;
        }
        return obter(reserva.protocolo(), reserva.agencia());
    }

    private boolean atualizar(PreReserva atual, Fase fase, Instant expira, String booking, BigDecimal valor, String pedido,
                              String trechos, Integer idReserva, String mensagem) {
        return banco.update("UPDATE " + TABELA + " SET fase=?, atualizado_em=?, expira_em=?, booking=?, valor=?, "
                        + "pedido=?, trechos=?, id_reserva=?, mensagem=? WHERE protocolo=? AND agencia=? AND fase=? "
                        + "AND atualizado_em=?",
                fase.name(), agora(), expira == null ? null : Timestamp.from(expira), booking, valor, pedido, trechos,
                idReserva, mensagem, atual.protocolo(), atual.agencia(), atual.fase().name(), Timestamp.from(atual.atualizado())) == 1;
    }

    @Scheduled(fixedDelayString = "3600000", initialDelayString = "3600000")
    void limparExpiradas() {
        Timestamp limite = Timestamp.from(Instant.now().minus(Duration.ofDays(1)));
        banco.update("DELETE FROM " + TABELA
                + " WHERE (fase IN ('FALHOU','EXPIRADA','CONCLUIDA','RESERVANDO') AND atualizado_em < ?) "
                + "OR (fase = 'PENDENTE' AND expira_em < ?)", limite, limite);
    }

    private PreReserva obter(String protocolo, int agencia) {
        return banco.query("SELECT * FROM " + TABELA + " WHERE protocolo=? AND agencia=?", LINHA, protocolo, agencia)
                .stream().findFirst().orElseThrow(() -> new MobileFailure(404, "RESERVA_INDISPONIVEL"));
    }

    private RodoviarioCompraModel compra(PreReserva reserva) {
        var pedido = json.convertValue(ler(reserva.pedido()), RodoviarioCompraModel.class);
        pedido.getDadosManager().getValores().setValorTotalNet(reserva.valor());
        pedido.getDadosManager().getValores().setValorTotalMkp(reserva.valor());
        return pedido;
    }

    private JsonNode resumir(JsonNode trechos) {
        var resumo = json.createArrayNode();
        for (var trecho : trechos) {
            ObjectNode item = resumo.addObject();
            for (String campo : List.of("origem", "destino", "viacao")) {
                var local = item.putObject(campo);
                local.put("nome", trecho.path(campo).path("nome").asText());
                local.put("nomeExibicao", trecho.path(campo).path("nomeExibicao").asText());
            }
            item.put("partida", trecho.path("partida").asText());
            item.put("chegada", trecho.path("chegada").asText());
            var passageiros = item.putArray("passageiros");
            for (var passageiro : trecho.path("passageiros")) {
                passageiros.addObject().put("nome", passageiro.path("nome").asText())
                        .put("poltrona", passageiro.path("poltrona").asText());
            }
        }
        return resumo;
    }

    private JsonNode exibir(PreReserva item) {
        var dados = json.createObjectNode().put("protocolo", item.protocolo()).put("fase", item.fase().name());
        if (item.expira() != null) dados.put("expiraEm", item.expira().toString());
        if (item.valor() != null) dados.put("valorTotal", item.valor());
        if (item.idReserva() != null) dados.put("idReserva", item.idReserva());
        if (item.mensagem() != null) dados.put("mensagem", item.mensagem());
        if (item.trechos() != null) dados.set("trechos", ler(item.trechos()));
        return dados;
    }

    private JsonNode ler(String valor) {
        try {
            return json.readTree(valor);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Dados da pré-reserva indisponíveis.");
        }
    }

    private static Timestamp agora() {
        return Timestamp.from(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
    }

    private static String protocolo(String valor) {
        if (valor == null || !valor.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
            throw new MobileFailure(400, "PROTOCOLO_INVALIDO");
        }
        return valor;
    }
}
