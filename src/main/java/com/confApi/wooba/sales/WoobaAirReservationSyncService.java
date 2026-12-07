package com.confApi.wooba.sales;

import com.confApi.db.confManager.aeroporto.Aeroporto;
import com.confApi.db.confManager.bilhete.BilheteAereo;
import com.confApi.db.confManager.companhiaAerea.CompanhiaAerea;
import com.confApi.db.confManager.formaPagamento.FormaPagamento;
import com.confApi.db.confManager.notificacao.NotificacaoApi;
import com.confApi.db.confManager.notificacao.NotificacaoConfigDTO;
import com.confApi.db.confManager.passageiro.Passageiro;
import com.confApi.db.confManager.recebimento.Recebimento;
import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.db.confManager.trecho.Trecho;
import com.confApi.db.confManager.usuario.Usuario;
import com.confApi.db.confManager.voo.Voo;
import com.confApi.endPoints.recebimento.RecebimentoApi;
import com.confApi.endPoints.reservaAereo.ReservaAereoApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

@Service
public class WoobaAirReservationSyncService {

    private static final Logger LOG = Logger.getLogger(WoobaAirReservationSyncService.class.getName());
    private static final Integer STATUS_ATIVO = 1;
    private static final Integer STATUS_CANCELADO = 2;
    private static final Integer STATUS_EMITIDO = 3;

    private final ReservaAereoApi reservaAereoApi;
    private final RecebimentoApi recebimentoApi;
    private final NotificacaoApi notificacaoApi;

    @Autowired(required = false)
    private WoobaImportacaoAlertas alertas;

    @Autowired
    private WoobaClienteImportacao importacaoClientes = new WoobaClienteImportacao(false);

    public WoobaAirReservationSyncService(ReservaAereoApi reservaAereoApi,
                                          RecebimentoApi recebimentoApi,
                                          NotificacaoApi notificacaoApi) {
        this.reservaAereoApi = reservaAereoApi;
        this.recebimentoApi = recebimentoApi;
        this.notificacaoApi = notificacaoApi;
    }

    public synchronized WoobaAirReservationSyncResult sincronizar(ReservaAereo reservaWooba) {
        String motivoIgnorar = motivoIgnorar(reservaWooba);
        if (motivoIgnorar != null) {
            return WoobaAirReservationSyncResult.ignored(motivoIgnorar, reservaWooba);
        }

        normalizarDatasObrigatorias(reservaWooba);

        WoobaAirReservationSyncResult ignorada = validarReserva(reservaWooba);
        if (ignorada != null) {
            LOG.log(Level.WARNING, "Reserva Wooba nao sincronizada: {0}", ignorada.getReason());
            return ignorada;
        }

        WoobaClienteImportacao.validarCliente(reservaWooba);

        reservaWooba.setLocalizador(reservaWooba.getLocalizador().trim().toUpperCase(Locale.ROOT));

        Map<String, List<BilheteAereo>> bilhetesWooba = bilhetesPorPassageiro(reservaWooba);
        List<Recebimento> recebimentosWooba = new ArrayList<>(safeList(reservaWooba.getRecebimentos()));

        ReservaAereo reservaDb = reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(
                reservaWooba.getLocalizador(),
                reservaWooba.getCodgCompanhiaAerea()
        );

        WoobaAirReservationSyncResult result;
        boolean novaReserva = reservaDb == null || reservaDb.getCodgReservaAereo() == null;

        if (novaReserva) {
            WoobaAirReservationMapper.validarValoresParaGravacao(reservaWooba);
            validarItinerarioParaCriacao(reservaWooba);
            ReservaAereo payloadCriacao = prepararReservaParaCriacao(reservaWooba);
            reservaDb = reservaAereoApi.criar(payloadCriacao);
            validarReservaExistente(reservaDb, reservaWooba);
            reservaDb = recarregarReserva(reservaDb, reservaWooba);
            validarReservaExistente(reservaDb, reservaWooba);
            result = WoobaAirReservationSyncResult.processed(reservaDb);
            result.setCreated(true);
            if (STATUS_ATIVO.equals(valorStatus(reservaWooba))) {
                notificarReservaCriada(reservaDb);
                result.setCreatedNotificationSent(true);
            }
        } else {
            validarReservaExistente(reservaDb, reservaWooba);
            if (reservaWooba.getClienteWooba() != null) {
                reservaDb = vincularCliente(reservaDb, reservaWooba);
            }
            result = WoobaAirReservationSyncResult.processed(reservaDb);
        }

        boolean statusMudouParaEmitido = !STATUS_EMITIDO.equals(valorStatus(reservaDb))
                && STATUS_EMITIDO.equals(valorStatus(reservaWooba));

        // O POST idempotente pode devolver a reserva criada por outra instancia.
        // Nesse caso o status recebido ainda precisa ser aplicado ao mesmo ID.
        atualizarStatusReservaSeNecessario(reservaDb, reservaWooba, result);

        sincronizarBilhetes(reservaDb, reservaWooba, bilhetesWooba, result);
        sincronizarRecebimentos(
                reservaDb,
                recebimentosWooba,
                STATUS_CANCELADO.equals(valorStatus(reservaWooba)),
                result
        );

        List<String> bilhetesEmitidosAlterados = bilhetesEmitidosAlterados(result, bilhetesWooba);
        if (STATUS_EMITIDO.equals(valorStatus(reservaWooba))
                && (statusMudouParaEmitido || !bilhetesEmitidosAlterados.isEmpty())) {
            notificarReservaEmitida(reservaDb, bilhetesEmitidosAlterados);
            result.setIssuedNotificationSent(true);
        }

        result.setUpdated(result.isUpdated()
                || !result.getBilhetesGravados().isEmpty()
                || !result.getBilhetesAtualizados().isEmpty()
                || result.getPagamentosGravados() > 0
                || result.getPagamentosAtualizados() > 0);
        result.setReserva(recarregarReserva(reservaDb, reservaWooba));

        return result;
    }

    private ReservaAereo vincularCliente(ReservaAereo existente, ReservaAereo entrada) {
        ReservaAereo vinculo = new ReservaAereo();
        vinculo.setCodgReservaAereo(existente.getCodgReservaAereo());
        vinculo.setFonte(entrada.getFonte());
        vinculo.setLocalizador(entrada.getLocalizador());
        vinculo.setCodgCompanhiaAerea(entrada.getCodgCompanhiaAerea());
        vinculo.setCodgAgencia(entrada.getCodgAgencia());
        vinculo.setCodgUsuarioCriacao(entrada.getCodgUsuarioCriacao());
        vinculo.setRegraReserva(entrada.getRegraReserva());
        vinculo.setClienteWooba(entrada.getClienteWooba());
        ReservaAereo confirmada = reservaAereoApi.criar(vinculo);
        validarReservaExistente(confirmada, entrada);
        if (!Objects.equals(confirmada.getCodgReservaAereo(), existente.getCodgReservaAereo())) {
            throw new IllegalStateException("Manager retornou outra reserva ao vincular o cliente.");
        }
        return confirmada;
    }

    private void validarReservaExistente(ReservaAereo existente, ReservaAereo entrada) {
        if (existente == null || existente.getCodgReservaAereo() == null || existente.getCodgReservaAereo() <= 0) {
            throw new IllegalStateException("Manager nao confirmou o ID da reserva Wooba.");
        }
        if (!entrada.getLocalizador().equalsIgnoreCase(defaultString(existente.getLocalizador()).trim())) {
            throw new IllegalStateException("Manager retornou outro localizador para a reserva Wooba.");
        }
        if (existente.getCodgCompanhiaAerea() == null || !Objects.equals(
                WoobaAirlineCodeNormalizer.canonicalIata(entrada.getCodgCompanhiaAerea().getIataCia()),
                WoobaAirlineCodeNormalizer.canonicalIata(existente.getCodgCompanhiaAerea().getIataCia()))) {
            throw new IllegalStateException("Manager retornou outra companhia para a reserva Wooba.");
        }
        if (existente.getCodgAgencia() == null || !Objects.equals(
                entrada.getCodgAgencia().getCodgAgencia(), existente.getCodgAgencia().getCodgAgencia())) {
            throw new IllegalStateException("Reserva existente em outra agencia. Conferencia manual necessaria.");
        }
        if (!Integer.valueOf(2).equals(existente.getFonte())) {
            throw new IllegalStateException("Reserva existente de outra origem. Conferencia manual necessaria.");
        }
        String airExistente = identificadorAir(existente.getRegraReserva());
        String airEntrada = identificadorAir(entrada.getRegraReserva());
        if (airExistente != null && airEntrada != null && !airExistente.equals(airEntrada)) {
            throw new IllegalStateException("Localizador associado a outra transacao AIR Wooba. Conferencia manual necessaria.");
        }
    }

    private String identificadorAir(String regra) {
        String unique = regraValue(regra, "WoobaUniqueId");
        if (!isBlank(unique) && unique.toUpperCase(Locale.ROOT).startsWith("AIR-")) return unique;
        return regraValue(regra, "WoobaAirUniqueId");
    }

    private String motivoIgnorar(ReservaAereo reserva) {
        if (reserva == null) {
            return null;
        }

        if (reserva.getClienteWooba() != null) {
            return importacaoClientes.permite(reserva) ? null : "Importação de clientes da ApiSales desabilitada.";
        }
        if ("true".equalsIgnoreCase(regraValue(reserva.getRegraReserva(), "WoobaCustomer"))) {
            return "Context.Customer informado sem identificação estruturada.";
        }

        return null;
    }

    private WoobaAirReservationSyncResult validarReserva(ReservaAereo reserva) {
        if (reserva == null) {
            return ignorarCampoAusente(null, "Reserva aerea nao informada.", "reserva aérea");
        }
        if (isBlank(reserva.getLocalizador())) {
            return ignorarCampoAusente(reserva, "Reserva aerea sem localizador.", "localizador");
        }
        if (reserva.getCodgCompanhiaAerea() == null || reserva.getCodgCompanhiaAerea().getCodgCompanhiaAerea() == null) {
            return ignorarCampoAusente(reserva, "Companhia aerea nao localizada no Manager para aplicar localizador + cia.",
                    campoCompanhia(reserva.getCodgCompanhiaAerea(), "da reserva"));
        }
        if (reserva.getCodgAgencia() == null || reserva.getCodgAgencia().getCodgAgencia() == null) {
            Integer idWooba = reserva.getCodgAgencia() == null ? null : reserva.getCodgAgencia().getIdWoobaAgencia();
            return ignorarCampoAusente(reserva, "Agencia nao localizada no Manager.",
                    idWooba == null ? "agência (Agency.Id)" : "cadastro da agência Wooba " + idWooba);
        }
        if (reserva.getCodgUsuarioCriacao() == null || reserva.getCodgUsuarioCriacao().getCodgUsuario() == null) {
            Usuario usuario = reserva.getCodgUsuarioCriacao();
            return ignorarCampoAusente(reserva, "Usuario nao localizado no Manager.",
                    usuario == null || isBlank(usuario.getLoginUsuario())
                    ? "usuário (User.Username)" : "cadastro do usuário no Manager");
        }
        return null;
    }

    private WoobaAirReservationSyncResult ignorarCampoAusente(ReservaAereo reserva, String motivo, String campo) {
        WoobaAirReservationSyncResult resultado = WoobaAirReservationSyncResult.ignored(motivo, reserva);
        avisarCampoAusente(resultado, reserva == null ? null : reserva.getLocalizador(), campo);
        return resultado;
    }

    private void validarItinerarioParaCriacao(ReservaAereo reserva) {
        String localizador = reserva.getLocalizador();
        for (Trecho trecho : safeList(reserva.getTrechos())) {
            exigirCompanhia(localizador, trecho.getCodgCompanhiaAerea(), "do trecho");
            exigirAeroporto(localizador, trecho.getCodgAeroportoOrigem(), "de origem");
            exigirAeroporto(localizador, trecho.getCodgAeroportoDestino(), "de destino");
            for (Voo voo : safeList(trecho.getVoos())) {
                exigirCompanhia(localizador, voo.getCodgCompanhiaAerea(), "do voo");
                if (voo.getCodgCompanhiaAereaOperada() != null) {
                    exigirCompanhia(localizador, voo.getCodgCompanhiaAereaOperada(), "operadora");
                }
                if (voo.getCodgCompanhiaAereaCodeShare() != null) {
                    exigirCompanhia(localizador, voo.getCodgCompanhiaAereaCodeShare(), "codeshare");
                }
                exigirAeroporto(localizador, voo.getCodgAeroportoOrigem(), "de origem");
                exigirAeroporto(localizador, voo.getCodgAeroportoDestino(), "de destino");
            }
        }
    }

    private void exigirCompanhia(String localizador, CompanhiaAerea companhia, String referencia) {
        if (companhia == null || isBlank(companhia.getIataCia()) || companhia.getCodgCompanhiaAerea() == null) {
            throw new WoobaCampoAusenteException(localizador, campoCompanhia(companhia, referencia));
        }
    }

    private String campoCompanhia(CompanhiaAerea companhia, String referencia) {
        return companhia == null || isBlank(companhia.getIataCia())
                ? "IATA da companhia " + referencia : "cadastro da companhia " + companhia.getIataCia();
    }

    private void exigirAeroporto(String localizador, Aeroporto aeroporto, String referencia) {
        String iata = aeroporto == null ? null : aeroporto.getIataAeroporto();
        if (isBlank(iata) || aeroporto.getCodgAeroporto() == null) {
            throw new WoobaCampoAusenteException(localizador, isBlank(iata)
                    ? "IATA do aeroporto " + referencia : "cadastro do aeroporto " + iata);
        }
    }

    private void normalizarDatasObrigatorias(ReservaAereo reserva) {
        if (reserva == null) {
            return;
        }

        Date agora = new Date();
        if (reserva.getDataCriacao() == null) {
            reserva.setDataCriacao(agora);
        }
        if (reserva.getDataLimiteEmissao() == null) {
            reserva.setDataLimiteEmissao(firstDate(
                    reserva.getDataEmissao(),
                    reserva.getDataCriacao(),
                    agora
            ));
        }
    }

    private ReservaAereo prepararReservaParaCriacao(ReservaAereo reservaWooba) {
        reservaWooba.setCodgReservaAereo(null);
        reservaWooba.setRecebimentos(null);

        for (Passageiro passageiro : safeList(reservaWooba.getPassageiros())) {
            passageiro.setCodgPassageiro(0);
            passageiro.setBilhetes(null);
        }

        return reservaWooba;
    }

    private ReservaAereo recarregarReserva(ReservaAereo reservaDb, ReservaAereo reservaWooba) {
        ReservaAereo recarregada = reservaAereoApi.findByLocalizadorCompanhiaParaSincronizacao(
                reservaWooba.getLocalizador(),
                reservaWooba.getCodgCompanhiaAerea()
        );
        if (recarregada != null && recarregada.getCodgReservaAereo() != null) {
            return recarregada;
        }
        throw new IllegalStateException("Manager nao confirmou a reconsulta da reserva Wooba.");
    }

    private void atualizarStatusReservaSeNecessario(ReservaAereo reservaDb,
                                                    ReservaAereo reservaWooba,
                                                    WoobaAirReservationSyncResult result) {
        Integer statusDb = valorStatus(reservaDb);
        Integer statusWooba = valorStatus(reservaWooba);
        if (Objects.equals(statusDb, statusWooba)) {
            return;
        }

        if (STATUS_CANCELADO.equals(statusWooba)) {
            reservaAereoApi.cancelar(
                    reservaDb.getCodgReservaAereo(),
                    reservaWooba.getDataCancelamento(),
                    reservaWooba.getDescMotivoCancelamento(),
                    codgUsuario(reservaWooba.getCodgUsuarioCriacao())
            );
        } else if (statusWooba != null) {
            reservaAereoApi.atualizarStatus(reservaDb.getCodgReservaAereo(), statusWooba);
        }

        result.setUpdated(true);
    }

    private void sincronizarBilhetes(ReservaAereo reservaDb,
                                     ReservaAereo reservaWooba,
                                     Map<String, List<BilheteAereo>> bilhetesWooba,
                                     WoobaAirReservationSyncResult result) {
        if (bilhetesWooba.isEmpty() || reservaDb == null || reservaDb.getCodgReservaAereo() == null) {
            return;
        }

        List<Passageiro> passageirosPayload = new ArrayList<>();
        List<String> gravados = new ArrayList<>();
        List<String> atualizados = new ArrayList<>();

        Map<String, Passageiro> passageirosDb = passageirosPorChave(reservaDb.getPassageiros());
        Map<String, BilheteAereo> bilhetesDb = bilhetesPorNumero(reservaDb.getPassageiros());

        for (Map.Entry<String, List<BilheteAereo>> entry : bilhetesWooba.entrySet()) {
            Passageiro passageiroDb = passageirosDb.get(entry.getKey());
            if (passageiroDb == null || passageiroDb.getCodgPassageiro() <= 0) {
                LOG.log(Level.WARNING, "Passageiro nao localizado para sincronizar bilhete. Localizador: {0}, chavePax: {1}",
                        new Object[]{reservaDb.getLocalizador(), entry.getKey()});
                avisarCampoAusente(result, reservaDb.getLocalizador(), "passageiro do bilhete no Manager");
                continue;
            }

            List<BilheteAereo> bilhetesPayload = new ArrayList<>();
            for (BilheteAereo bilheteWooba : entry.getValue()) {
                if (bilheteWooba == null || isBlank(bilheteWooba.getNumrBilhete())) {
                    continue;
                }

                String numeroBilhete = bilheteWooba.getNumrBilhete().trim();
                BilheteAereo bilheteDb = bilhetesDb.get(numeroBilhete);
                if (bilheteDb == null) {
                    bilhetesPayload.add(prepararBilheteParaPersistir(bilheteWooba, null, reservaWooba));
                    gravados.add(numeroBilhete);
                } else if (bilheteMudou(bilheteDb, bilheteWooba)) {
                    bilhetesPayload.add(prepararBilheteParaPersistir(bilheteWooba, bilheteDb, reservaWooba));
                    atualizados.add(numeroBilhete);
                }
            }

            if (!bilhetesPayload.isEmpty()) {
                Passageiro passageiroPayload = new Passageiro();
                passageiroPayload.setCodgPassageiro(passageiroDb.getCodgPassageiro());
                passageiroPayload.setBilhetes(bilhetesPayload);
                passageirosPayload.add(passageiroPayload);
            }
        }

        if (passageirosPayload.isEmpty() && Objects.equals(valorStatus(reservaDb), valorStatus(reservaWooba))) {
            return;
        }

        ReservaAereo payload = new ReservaAereo();
        payload.setCodgReservaAereo(reservaDb.getCodgReservaAereo());
        payload.setStatus(reservaWooba.getStatus());
        payload.setDataEmissao(firstDate(
                reservaWooba.getDataEmissao(),
                primeiraDataEmissao(bilhetesPayload(passageirosPayload)),
                reservaDb.getDataEmissao()
        ));
        payload.setCodgUsuarioEmissao(codgUsuario(reservaWooba.getCodgUsuarioCriacao()));
        payload.setPassageiros(passageirosPayload);

        reservaAereoApi.atualizar(reservaDb.getCodgReservaAereo(), payload);
        result.setBilhetesGravados(gravados);
        result.setBilhetesAtualizados(atualizados);
    }

    private BilheteAereo prepararBilheteParaPersistir(BilheteAereo bilheteWooba,
                                                      BilheteAereo bilheteDb,
                                                      ReservaAereo reservaWooba) {
        BilheteAereo bilhete = new BilheteAereo();
        bilhete.setCodgBilhete(bilheteDb == null ? null : bilheteDb.getCodgBilhete());
        bilhete.setNumrBilhete(bilheteWooba.getNumrBilhete());
        bilhete.setStatus(bilheteWooba.getStatus());
        bilhete.setDataEmissao(firstDate(
                bilheteWooba.getDataEmissao(),
                bilheteDb == null ? null : bilheteDb.getDataEmissao(),
                reservaWooba.getDataEmissao(),
                reservaWooba.getDataCriacao(),
                new Date()
        ));
        bilhete.setDataCancelamento(bilheteWooba.getDataCancelamento());
        return bilhete;
    }

    private List<BilheteAereo> bilhetesPayload(List<Passageiro> passageirosPayload) {
        List<BilheteAereo> bilhetes = new ArrayList<>();
        for (Passageiro passageiro : safeList(passageirosPayload)) {
            bilhetes.addAll(safeList(passageiro.getBilhetes()));
        }
        return bilhetes;
    }

    private Date primeiraDataEmissao(List<BilheteAereo> bilhetes) {
        for (BilheteAereo bilhete : safeList(bilhetes)) {
            if (bilhete != null && bilhete.getDataEmissao() != null) {
                return bilhete.getDataEmissao();
            }
        }
        return null;
    }

    private boolean bilheteMudou(BilheteAereo bilheteDb, BilheteAereo bilheteWooba) {
        return !Objects.equals(bilheteDb.getStatus(), bilheteWooba.getStatus())
                || !sameTime(bilheteDb.getDataEmissao(), bilheteWooba.getDataEmissao())
                || !sameTime(bilheteDb.getDataCancelamento(), bilheteWooba.getDataCancelamento());
    }

    private void sincronizarRecebimentos(ReservaAereo reservaDb,
                                         List<Recebimento> recebimentosWooba,
                                         boolean reservaCancelada,
                                         WoobaAirReservationSyncResult result) {
        if (reservaDb == null || reservaDb.getCodgReservaAereo() == null) {
            return;
        }

        if (recebimentosWooba == null || recebimentosWooba.isEmpty()) {
            if (reservaCancelada) {
                cancelarRecebimentosExistentes(reservaDb, consultarRecebimentosPersistidos(reservaDb), result);
            }
            return;
        }

        int gravados = 0;
        int atualizados = 0;
        List<Recebimento> enviadosSemId = new ArrayList<>();
        for (Recebimento recebimentoWooba : recebimentosWooba) {
            if (!recebimentoValidoParaPersistir(recebimentoWooba)) {
                String campo = campoRecebimento(recebimentoWooba);
                LOG.log(Level.WARNING, "Recebimento Wooba ignorado. Localizador: {0}. Campo ausente: {1}",
                        new Object[]{reservaDb.getLocalizador(), campo});
                avisarCampoAusente(result, reservaDb.getLocalizador(), campo);
                continue;
            }

            validarRecebimentoNoContexto(recebimentoWooba, reservaDb, false);
            WoobaPagamentoIdentidade.exigirIdentidadeForte(recebimentoWooba);
            // A reserva embutida pode ter sido lida antes da gravacao em outra instancia.
            List<Recebimento> recebimentosDb = consultarRecebimentosPersistidos(reservaDb);
            Recebimento recebimentoDb = encontrarRecebimento(recebimentosDb, recebimentoWooba);
            if (recebimentoDb == null) {
                WoobaPagamentoIdentidade.validarCriacao(recebimentosDb, recebimentoWooba);
                if (recebimentoWooba.getCodgRecebimento() != null
                        || enviadosSemId.stream().anyMatch(enviado -> mesmoRecebimento(enviado, recebimentoWooba))) {
                    throw new IllegalStateException("Manager nao confirmou o ID do recebimento da reserva "
                            + reservaDb.getCodgReservaAereo());
                }
                recebimentoWooba.setCodgReservaAereo(new ReservaAereo(reservaDb.getCodgReservaAereo()));
                recebimentoApi.gravar(recebimentoWooba);
                enviadosSemId.add(recebimentoWooba);
                gravados++;
            } else {
                if (recebimentoWooba.getCodgRecebimento() != null
                        && !Objects.equals(recebimentoWooba.getCodgRecebimento(), recebimentoDb.getCodgRecebimento())) {
                    throw new IllegalStateException("ID informado diverge da identidade do recebimento Wooba.");
                }
                if (recebimentoMudou(recebimentoDb, recebimentoWooba)) {
                    Recebimento payload = prepararRecebimentoParaAtualizar(recebimentoDb, recebimentoWooba, reservaDb);
                    recebimentoApi.atualizar(recebimentoDb.getCodgRecebimento(), payload);
                    atualizados++;
                }
            }
        }

        result.setPagamentosGravados(gravados);
        result.setPagamentosAtualizados(atualizados);
    }

    private String campoRecebimento(Recebimento recebimento) {
        if (recebimento == null || recebimento.getValrRecebimento() == null) {
            return "valor do recebimento";
        }
        FormaPagamento forma = recebimento.getCodgFormaPagto();
        return forma == null || isBlank(forma.getNomeFormaPagto())
                ? "forma de pagamento" : "cadastro da forma de pagamento " + forma.getNomeFormaPagto();
    }

    private List<Recebimento> consultarRecebimentosPersistidos(ReservaAereo reservaDb) {
        List<Recebimento> recebimentos = recebimentoApi.findByReservaAereoParaSincronizacao(reservaDb.getCodgReservaAereo());
        if (recebimentos == null) {
            throw new IllegalStateException("Manager nao confirmou os recebimentos da reserva "
                    + reservaDb.getCodgReservaAereo());
        }
        for (Recebimento recebimento : recebimentos) validarRecebimentoNoContexto(recebimento, reservaDb, true);
        return recebimentos.stream()
                .filter(recebimento -> recebimento.getCodgGatewayCartao() == null)
                .collect(java.util.stream.Collectors.toList());
    }

    private void validarRecebimentoNoContexto(Recebimento recebimento, ReservaAereo reservaDb, boolean persistido) {
        if (recebimento == null || (persistido && recebimento.getCodgRecebimento() == null)
                || (recebimento.getCodgRecebimento() != null && recebimento.getCodgRecebimento() <= 0)) {
            throw new IllegalStateException("Manager retornou ou recebeu recebimento sem ID valido.");
        }
        if (recebimento.getCodgReservaAereo() != null && !Objects.equals(
                reservaDb.getCodgReservaAereo(), recebimento.getCodgReservaAereo().getCodgReservaAereo())) {
            throw new IllegalStateException("Recebimento pertence a outra reserva. Conferencia manual necessaria.");
        }
    }

    private void cancelarRecebimentosExistentes(ReservaAereo reservaDb,
                                                List<Recebimento> recebimentosDb,
                                                WoobaAirReservationSyncResult result) {
        int atualizados = 0;
        for (Recebimento recebimentoDb : safeList(recebimentosDb)) {
            if (!WoobaPagamentoIdentidade.pagamentoImportadoDaWooba(recebimentoDb)) {
                continue;
            }

            Double valorCancelado = valorCanceladoDoRecebimento(recebimentoDb);
            if (Integer.valueOf(0).equals(recebimentoDb.getStatus())
                    && sameDouble(recebimentoDb.getValrCancelado(), valorCancelado)) {
                continue;
            }

            Recebimento payload = prepararRecebimentoParaCancelamento(recebimentoDb, reservaDb, valorCancelado);
            recebimentoApi.atualizar(recebimentoDb.getCodgRecebimento(), payload);
            atualizados++;
        }

        result.setPagamentosAtualizados(result.getPagamentosAtualizados() + atualizados);
    }

    private Recebimento prepararRecebimentoParaCancelamento(Recebimento recebimentoDb,
                                                            ReservaAereo reservaDb,
                                                            Double valorCancelado) {
        recebimentoDb.setCodgReservaAereo(new ReservaAereo(reservaDb.getCodgReservaAereo()));
        recebimentoDb.setStatus(0);
        recebimentoDb.setValrCancelado(valorCancelado);
        return recebimentoDb;
    }

    private Double valorCanceladoDoRecebimento(Recebimento recebimento) {
        return firstDouble(
                valorMaiorQueZero(recebimento.getValrRecebimento()),
                valorMaiorQueZero(recebimento.getValrCancelado()),
                0.0
        );
    }

    private boolean recebimentoValidoParaPersistir(Recebimento recebimento) {
        return recebimento != null
                && recebimento.getValrRecebimento() != null
                && recebimento.getCodgFormaPagto() != null
                && recebimento.getCodgFormaPagto().getCodgFormaPagto() != null;
    }

    private Recebimento prepararRecebimentoParaAtualizar(Recebimento recebimentoDb,
                                                         Recebimento recebimentoWooba,
                                                         ReservaAereo reservaDb) {
        recebimentoWooba.setCodgRecebimento(recebimentoDb.getCodgRecebimento());
        recebimentoWooba.setCodgReservaAereo(new ReservaAereo(reservaDb.getCodgReservaAereo()));
        if (recebimentoWooba.getLink() == null) {
            recebimentoWooba.setLink(recebimentoDb.getLink());
        }
        if (recebimentoWooba.getQrcodePix() == null) {
            recebimentoWooba.setQrcodePix(recebimentoDb.getQrcodePix());
        }
        if (recebimentoWooba.getCopiacolaPix() == null) {
            recebimentoWooba.setCopiacolaPix(recebimentoDb.getCopiacolaPix());
        }
        if (WoobaPagamentoIdentidade.normalizar(recebimentoWooba.getCodgTransacao()) == null) {
            recebimentoWooba.setCodgTransacao(recebimentoDb.getCodgTransacao());
        }
        if (WoobaPagamentoIdentidade.normalizar(recebimentoWooba.getOrderGatewayCartao()) == null) {
            recebimentoWooba.setOrderGatewayCartao(recebimentoDb.getOrderGatewayCartao());
        }
        return recebimentoWooba;
    }

    private Recebimento encontrarRecebimento(List<Recebimento> recebimentosDb, Recebimento recebimentoWooba) {
        Recebimento encontrado = null;
        for (Recebimento recebimentoDb : recebimentosDb) {
            if (mesmoRecebimento(recebimentoDb, recebimentoWooba)) {
                if (encontrado != null) {
                    throw new IllegalStateException("Mais de um recebimento para a identidade Wooba. Conferencia manual necessaria.");
                }
                encontrado = recebimentoDb;
            }
        }
        return encontrado;
    }

    private boolean mesmoRecebimento(Recebimento recebimentoDb, Recebimento recebimentoWooba) {
        return WoobaPagamentoIdentidade.mesmoPagamento(recebimentoDb, recebimentoWooba);
    }

    private boolean recebimentoMudou(Recebimento recebimentoDb, Recebimento recebimentoWooba) {
        return !sameDouble(recebimentoDb.getValrRecebimento(), recebimentoWooba.getValrRecebimento())
                || !Objects.equals(recebimentoDb.getStatus(), recebimentoWooba.getStatus())
                || !sameDouble(recebimentoDb.getValrCancelado(), recebimentoWooba.getValrCancelado())
                || !Objects.equals(formaPagamentoId(recebimentoDb.getCodgFormaPagto()), formaPagamentoId(recebimentoWooba.getCodgFormaPagto()))
                || !sameTime(recebimentoDb.getDataRecebimento(), recebimentoWooba.getDataRecebimento())
                || !sameString(recebimentoDb.getMensagem(), recebimentoWooba.getMensagem());
    }

    private void notificarReservaCriada(ReservaAereo reserva) {
        NotificacaoConfigDTO notificacao = notificacaoBase(reserva);
        notificacao.setTituloNotificacao("Reserva aerea criada");
        notificacao.setSubTituloNotificacao("Localizador " + reserva.getLocalizador());
        notificacao.setDescricaoNotificacao("A reserva aerea " + reserva.getLocalizador() + " criada com sucesso no portal do agente.");
        notificacaoApi.criarParaUsuario(notificacao);
    }

    private void notificarReservaEmitida(ReservaAereo reserva, List<String> bilhetes) {
        NotificacaoConfigDTO notificacao = notificacaoBase(reserva);
        String bilhetesTexto = bilhetes == null || bilhetes.isEmpty() ? "sem bilhetes novos informados" : String.join(", ", bilhetes);
        notificacao.setTituloNotificacao("Reserva aerea emitida");
        notificacao.setSubTituloNotificacao("Localizador " + reserva.getLocalizador());
        notificacao.setDescricaoNotificacao("A reserva aerea " + reserva.getLocalizador()
                + " foi emitida. Bilhetes: " + bilhetesTexto + ".");
        notificacaoApi.criarParaUsuario(notificacao);
    }

    private NotificacaoConfigDTO notificacaoBase(ReservaAereo reserva) {
        NotificacaoConfigDTO notificacao = new NotificacaoConfigDTO();
        notificacao.setCodgUsuario(codgUsuario(reserva.getCodgUsuarioCriacao()));
        if (reserva.getCodgAgencia() != null) {
            notificacao.setCodgAgencia(reserva.getCodgAgencia().getCodgAgencia());
            if (reserva.getCodgAgencia().getCodgUnidade() != null) {
                notificacao.setCodgUnidade(reserva.getCodgAgencia().getCodgUnidade().getCodgUnidade());
            }
        }
        return notificacao;
    }

    private Map<String, List<BilheteAereo>> bilhetesPorPassageiro(ReservaAereo reserva) {
        Map<String, List<BilheteAereo>> result = new HashMap<>();
        for (Passageiro passageiro : safeList(reserva.getPassageiros())) {
            List<BilheteAereo> bilhetes = safeList(passageiro.getBilhetes()).stream()
                    .filter(bilhete -> bilhete != null && !isBlank(bilhete.getNumrBilhete()))
                    .collect(Collectors.toList());
            if (!bilhetes.isEmpty()) {
                result.put(chavePassageiro(passageiro), bilhetes);
            }
        }
        return result;
    }

    private Map<String, Passageiro> passageirosPorChave(List<Passageiro> passageiros) {
        Map<String, Passageiro> result = new HashMap<>();
        for (Passageiro passageiro : safeList(passageiros)) {
            result.put(chavePassageiro(passageiro), passageiro);
        }
        return result;
    }

    private Map<String, BilheteAereo> bilhetesPorNumero(List<Passageiro> passageiros) {
        Map<String, BilheteAereo> result = new HashMap<>();
        for (Passageiro passageiro : safeList(passageiros)) {
            for (BilheteAereo bilhete : safeList(passageiro.getBilhetes())) {
                if (bilhete != null && !isBlank(bilhete.getNumrBilhete())) {
                    result.put(bilhete.getNumrBilhete().trim(), bilhete);
                }
            }
        }
        return result;
    }

    private List<String> bilhetesEmitidosAlterados(WoobaAirReservationSyncResult result,
                                                   Map<String, List<BilheteAereo>> bilhetesWooba) {
        Set<String> alterados = new HashSet<>();
        alterados.addAll(result.getBilhetesGravados());
        alterados.addAll(result.getBilhetesAtualizados());

        if (alterados.isEmpty()) {
            return Collections.emptyList();
        }

        List<String> emitidos = new ArrayList<>();
        for (List<BilheteAereo> bilhetes : bilhetesWooba.values()) {
            for (BilheteAereo bilhete : bilhetes) {
                if (bilhete != null
                        && Integer.valueOf(1).equals(bilhete.getStatus())
                        && alterados.contains(bilhete.getNumrBilhete())) {
                    emitidos.add(bilhete.getNumrBilhete());
                }
            }
        }
        return emitidos;
    }

    private String chavePassageiro(Passageiro passageiro) {
        if (passageiro == null) {
            return "";
        }
        if (!isBlank(passageiro.getIdPassageiroCia())) {
            return "ID:" + passageiro.getIdPassageiroCia().trim().toUpperCase(Locale.ROOT);
        }
        return ("NM:" + defaultString(passageiro.getNomePassageiro()) + "|"
                + defaultString(passageiro.getSobrenomePassageiro()) + "|"
                + passageiro.getTipoPassageiro()).toUpperCase(Locale.ROOT);
    }

    private String regraValue(String regra, String key) {
        if (isBlank(regra) || isBlank(key)) {
            return null;
        }

        String prefix = key + "=";
        for (String part : regra.split(";")) {
            String item = part.trim();
            if (item.startsWith(prefix)) {
                return item.substring(prefix.length()).trim();
            }
        }
        return null;
    }

    private Integer valorStatus(ReservaAereo reserva) {
        return reserva == null ? null : reserva.getStatus();
    }

    private Integer codgUsuario(Usuario usuario) {
        return usuario == null ? null : usuario.getCodgUsuario();
    }

    private Integer formaPagamentoId(FormaPagamento formaPagamento) {
        return formaPagamento == null ? null : formaPagamento.getCodgFormaPagto();
    }

    private Date firstDate(Date... values) {
        if (values == null) {
            return null;
        }
        for (Date value : values) {
            if (value != null) {
                return value;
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

    private Double valorMaiorQueZero(Double value) {
        return value != null && value > 0 ? value : null;
    }

    private boolean sameTime(Date left, Date right) {
        if (left == null && right == null) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        return left.getTime() == right.getTime();
    }

    private boolean sameDouble(Double left, Double right) {
        if (left == null && right == null) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        return Math.abs(left - right) < 0.001;
    }

    private boolean sameString(String left, String right) {
        return Objects.equals(defaultString(left).trim(), defaultString(right).trim());
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? Collections.emptyList() : values;
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private void avisarCampoAusente(WoobaAirReservationSyncResult resultado, String localizador, String campo) {
        resultado.registrarCampoAusente(localizador, campo);
        if (alertas != null) {
            alertas.campoAusente(localizador, campo);
        }
    }
}
