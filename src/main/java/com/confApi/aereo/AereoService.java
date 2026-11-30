package com.confApi.aereo;

import com.confApi.aereo.dto.*;
import com.confApi.aereo.eNums.FlagTipoPassageiro;
import com.confApi.aereo.eNums.StatusBilhete;
import com.confApi.db.confManager.aeroporto.Aeroporto;
import com.confApi.db.confManager.agencia.dto.Agencia;
import com.confApi.db.confManager.bilhete.BilheteAereo;
import com.confApi.db.confManager.companhiaAerea.CompanhiaAerea;
import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.db.confManager.reservaValor.ReservaValor;
import com.confApi.db.confManager.sistema.Sistema;
import com.confApi.db.confManager.usuario.Usuario;
import com.confApi.hub.aereo.*;
import com.confApi.hub.aereo.dto.*;
import com.confApi.hub.aereo.dto.Bilhete;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AereoService {

    public ReservaAereoModel convertToReservaAereoModel(
            ConsultarLocalizadorResponse reservasApiModel,
            ReservaAereoModel reservaAerea,
            Boolean isVendaWooba
    ) {
        if (reservasApiModel == null
                || reservasApiModel.getReservas() == null
                || reservasApiModel.getReservas().isEmpty()) {
            return reservaAerea;
        }

        Reserva reservaApi = reservasApiModel.getReservas().get(0);

        reservaAerea.setLocalizador(reservaApi.getLocalizador());
        reservaAerea.setSistema(reservaApi.getSistema());
        reservaAerea.setDataCriacao(reservaApi.getDataCriacao());
        reservaAerea.setDataEmissao(reservaApi.getDataEmissao());
        reservaAerea.setStatusReserva(reservaApi.getStatus());

        if (reservaApi.getViagens() != null && !reservaApi.getViagens().isEmpty()) {
            reservaAerea.setCompanhiaAerea(
                    reservaApi.getViagens().get(0).getCompanhia().getDescricao()
            );
        }

        if (reservaAerea.getContatos() == null) {
            reservaAerea.setContatos(new ArrayList<>());
        }

        if (reservaApi.getContatos() != null) {
            for (Contato contato : reservaApi.getContatos()) {
                ContatoModel contatoModel = new ContatoModel();
                contatoModel.setNome(contato.getNome());
                contatoModel.setEmail(contato.getEmail());
                contatoModel.setNumeroDDD(contato.getNumeroDDD());
                contatoModel.setNumeroDDI(contato.getNumeroDDI());
                contatoModel.setNumeroTelefone(contato.getNumeroTelefone());

                reservaAerea.getContatos().add(contatoModel);
            }
        }

        if (reservaAerea.getPassageiros() == null) {
            reservaAerea.setPassageiros(new ArrayList<>());
        }

        if (reservaApi.getPassageiros() != null) {
            for (Passageiro paxApi : reservaApi.getPassageiros()) {
                PassageiroModel pax = new PassageiroModel();

                pax.setNome(paxApi.getNome());
                pax.setNomeDoMeio(paxApi.getNomeDoMeio());
                pax.setSobrenome(paxApi.getSobrenome());
                pax.setIdPassageiro(paxApi.getIdPassageiro());
                pax.setFaixaEtaria(paxApi.getFaixaEtaria());

                if (paxApi.getDocumento() != null) {
                    pax.setCpf(paxApi.getDocumento().getNumero());
                    pax.setDocumento(new DocumentoPassageiro(
                            paxApi.getDocumento().getNacionalidade(),
                            paxApi.getDocumento().getNumero(),
                            paxApi.getDocumento().getPaisEmissor(),
                            paxApi.getDocumento().getTipo()
                    ));
                }

                if (paxApi.getNascimento() != null) {
                    pax.setNascimento(paxApi.getNascimento());
                }

                if (paxApi.getBilhetes() != null) {
                    pax.setBilhetes(new ArrayList<>());

                    for (Bilhete bilheteApi : paxApi.getBilhetes()) {
                        BilheteModel b = new BilheteModel();

                        b.setDataCancelamento(null);
                        b.setDataEmissao(bilheteApi.getDataDeEmissao());
                        b.setNumeroBilhete(bilheteApi.getNumero());

                        if ("Ativa".equalsIgnoreCase(bilheteApi.getStatus())) {
                            b.setStatus(StatusBilhete.Ativo.statusBilhete);
                        } else if ("Cancelado".equalsIgnoreCase(bilheteApi.getStatus())) {
                            b.setStatus(StatusBilhete.Cancelado.statusBilhete);
                        } else {
                            b.setStatus(StatusBilhete.Indefinido.statusBilhete);
                        }

                        pax.getBilhetes().add(b);
                    }
                }

                reservaAerea.getPassageiros().add(pax);
            }
        }

        if (reservaApi.getPrazoEmissao() != null) {
            reservaAerea.setPrazoReserva(converterPrazoEmissao(reservaApi.getPrazoEmissao()));
        }

        if (reservaAerea.getTrechos() == null) {
            reservaAerea.setTrechos(new ArrayList<>());
        }

        if (reservaApi.getViagens() != null) {
            reservaAerea.getTrechos().addAll(reservaApi.getViagens());
        }

        if (Boolean.TRUE.equals(isVendaWooba)) {
            popularValoresReserva(reservaAerea, reservaApi);
        }

        return reservaAerea;
    }

    public void populaReservaFromDB(ReservaAereo reservaDB, ReservaAereoModel reservaAerea) {
        if (reservaDB == null || reservaAerea == null) {
            return;
        }

        reservaAerea.setUsuarioCriacao(reservaDB.getCodgUsuarioCriacao().getLoginUsuario());
        reservaAerea.setUsuarioCriacao2(reservaDB.getCodgUsuarioCriacao());
        reservaAerea.setCodgReservaAereoDB(Long.valueOf(reservaDB.getCodgReservaAereo()));
        reservaAerea.setDataCriacao(reservaDB.getDataCriacao());

        if (reservaAerea.getLocalizador() == null) {
            reservaAerea.setLocalizador(reservaDB.getLocalizador());
        }

        if (reservaDB.getDataEmissao() != null) {
            reservaAerea.setDataEmissao(reservaDB.getDataEmissao());
        }

        reservaAerea.setAgencia(reservaDB.getCodgAgencia());
        reservaAerea.setCodgCompanhiaAerea(reservaDB.getCodgCompanhiaAerea());

        if (reservaDB.getCodgReservaPacote() != null) {
            reservaAerea.setIsPacote(true);
            reservaAerea.setReservaPacote(reservaDB.getCodgReservaPacote());
        } else {
            reservaAerea.setIsPacote(false);
        }

        if (reservaDB.getDataCancelamento() != null) {
            reservaAerea.setDataCancelamento(reservaDB.getDataCancelamento());
        }

        if (reservaDB.getFonte() != null) {
            if (reservaDB.getFonte() == 1) {
                reservaAerea.setFonte("CONF_HUB");
            } else if (reservaDB.getFonte() == 0) {
                reservaAerea.setFonte("CONF_APP");
            } else if (reservaDB.getFonte() == 2) {
                reservaAerea.setFonte("PORTAL");
            }
        }

        popularPassageirosFromDB(reservaDB, reservaAerea);
        popularTrechosFromDB(reservaDB, reservaAerea);
        popularRecebimentosFromDB(reservaDB, reservaAerea);
    }

    public PreReserva montarPreReservaTarifada(
            PreReserva preReserva,
            TarifarResponse tarifaResponse) {

        if (preReserva == null || tarifaResponse == null) {
            return null;
        }

        if (tarifaResponse.getException() != null) {
            return null;
        }

        PreReserva preRes1 = new PreReserva();

        preRes1.setTrechos(new ArrayList<>());
        preRes1.setPassageiros(preReserva.getPassageiros());

        preRes1.setQtdAdt(preReserva.getQtdAdt());
        preRes1.setQtdChd(preReserva.getQtdChd());
        preRes1.setQtdInf(preReserva.getQtdInf());

        preRes1.setTipoTrecho(preReserva.getTipoTrecho());
        preRes1.setTipoVooPesquisa(preReserva.getTipoVooPesquisa());

        Preco preco = tarifaResponse.getPreco();
        if (preco == null) {
            return null;
        }

        double tarifa = preco.getTotalTarifa() != null ? preco.getTotalTarifa()
                : preco.getTarifa() != null ? preco.getTarifa() : 0.0;
        double taxaEmbarque = preco.getTotalTaxaEmbarque() != null ? preco.getTotalTaxaEmbarque() : 0.0;
        double taxaDu = preco.getTotalTaxaServico() != null ? preco.getTotalTaxaServico() : 0.0;
        double rav = preco.getValorRAV() != null ? preco.getValorRAV() : 0.0;
        double taxas = (preco.getTotalTaxaAssento() != null ? preco.getTotalTaxaAssento() : 0.0)
                + (preco.getTotalTaxaBagagem() != null ? preco.getTotalTaxaBagagem() : 0.0)
                + (preco.getTotalTaxaDeCombustivel() != null ? preco.getTotalTaxaDeCombustivel() : 0.0)
                + (preco.getTotalTaxaMenorDesacompanhado() != null ? preco.getTotalTaxaMenorDesacompanhado() : 0.0);
        double total = preco.getTotalGeral() != null ? preco.getTotalGeral()
                : preco.getTotal() != null ? preco.getTotal() : 0.0;

        preRes1.setValorTotalTarifa(tarifa);
        preRes1.setValorTotalTaxaDu(taxaDu);
        preRes1.setValorTotalTaxaEmbarque(taxaEmbarque);
        preRes1.setValorTotalRav(rav);
        preRes1.setValorTotalTaxas(taxas);
        preRes1.setValorTotalGeral(total);
        preRes1.setValorTotalMkp(0.00);

        if (tarifaResponse.getTrecho1() != null) {
            preRes1.getTrechos().addAll(tarifaResponse.getTrecho1());
        }

        if (tarifaResponse.getTrecho2() != null) {
            preRes1.getTrechos().addAll(tarifaResponse.getTrecho2());
        }

        // preencher valores ADT/CHD/INF aqui

        return preRes1;
    }

    public void populaReservaToReservaDB(Reserva reservaDB, PreReserva preReserva) {
        if (reservaDB == null || preReserva == null) {
            return;
        }

        popularVoos(reservaDB, preReserva);
        popularPassageiros(reservaDB, preReserva);
    }

    private void popularVoos(Reserva reservaDB, PreReserva preReserva) {
        if (preReserva.getTrechos() == null || reservaDB.getViagens() == null) {
            return;
        }

        for (Trecho trechoReserva : preReserva.getTrechos()) {
            if (trechoReserva == null || trechoReserva.getVoos() == null) {
                continue;
            }

            for (TrechoReserva trechoDB : reservaDB.getViagens()) {
                if (trechoDB == null || trechoDB.getVoos() == null) {
                    continue;
                }

                for (Voo vooReserva : trechoReserva.getVoos()) {
                    if (vooReserva == null || vooReserva.getNumeroVoo() == null) {
                        continue;
                    }

                    for (Voo vooDB : trechoDB.getVoos()) {
                        if (vooDB == null || vooDB.getNumeroVoo() == null) {
                            continue;
                        }

                        if (isMesmoVoo(vooReserva, vooDB)) {
                            popularDadosVoo(vooDB, vooReserva, trechoReserva.getFamiliaSelecionada());
                        }
                    }
                }
            }
        }
    }

    private void popularDadosVoo(Voo vooDB, Voo vooReserva, FamiliaPreco familiaSelecionada) {
        if (familiaSelecionada != null) {
            String nomeFamiliaSelecionada = nomeFamilia(familiaSelecionada);
            vooDB.setFamilia(primeiroTexto(
                    nomeFamiliaSelecionada,
                    vooReserva.getFamilia(),
                    vooDB.getFamilia()
            ));
            vooDB.setClasse(primeiroTexto(
                    vooReserva.getClasse(),
                    familiaSelecionada.getClasse(),
                    vooDB.getClasse()
            ));
            vooDB.setCabine(primeiroTexto(
                    vooReserva.getCabine(),
                    familiaSelecionada.getCabine(),
                    vooDB.getCabine()
            ));
            vooDB.setBagagemInclusa(
                    vooReserva.getBagagemInclusa() != null
                            ? vooReserva.getBagagemInclusa()
                            : familiaSelecionada.getBagagemInclusa() != null
                                    ? familiaSelecionada.getBagagemInclusa()
                                    : vooDB.getBagagemInclusa()
            );
            vooDB.setBagagemQuantidade(
                    vooReserva.getBagagemQuantidade() != null
                            ? vooReserva.getBagagemQuantidade()
                            : familiaSelecionada.getBagagemQuantidade() != null
                                    ? familiaSelecionada.getBagagemQuantidade()
                                    : vooDB.getBagagemQuantidade()
            );
            vooDB.setBagagemPeso(
                    vooReserva.getBagagemPeso() != null
                            ? vooReserva.getBagagemPeso()
                            : familiaSelecionada.getBagagemPeso() != null
                                    ? familiaSelecionada.getBagagemPeso()
                                    : vooDB.getBagagemPeso()
            );

            String codigoFamiliaSelecionada = familiaSelecionada.getFamilia() != null
                    ? familiaSelecionada.getFamilia().getCodgFamilia()
                    : null;
            vooDB.setFamiliaCodigo(primeiroTexto(
                    vooReserva.getFamiliaCodigo(),
                    codigoFamiliaSelecionada,
                    vooDB.getFamiliaCodigo(),
                    familiaSelecionada.getBaseTarifaria()
            ));
            vooDB.setBaseTarifaria(primeiroTexto(
                    vooReserva.getBaseTarifaria(),
                    familiaSelecionada.getBaseTarifaria(),
                    vooDB.getBaseTarifaria()
            ));
        } else {
            vooDB.setFamilia(primeiroTexto(vooReserva.getFamilia(), vooDB.getFamilia()));
            vooDB.setFamiliaCodigo(primeiroTexto(vooReserva.getFamiliaCodigo(), vooDB.getFamiliaCodigo()));
            vooDB.setBaseTarifaria(primeiroTexto(vooReserva.getBaseTarifaria(), vooDB.getBaseTarifaria()));
            vooDB.setClasse(primeiroTexto(vooReserva.getClasse(), vooDB.getClasse()));
            vooDB.setCabine(primeiroTexto(vooReserva.getCabine(), vooDB.getCabine()));
            if (vooReserva.getBagagemInclusa() != null) {
                vooDB.setBagagemInclusa(vooReserva.getBagagemInclusa());
            }
            if (vooReserva.getBagagemQuantidade() != null) {
                vooDB.setBagagemQuantidade(vooReserva.getBagagemQuantidade());
            }
            if (vooReserva.getBagagemPeso() != null) {
                vooDB.setBagagemPeso(vooReserva.getBagagemPeso());
            }
        }

        vooDB.setEquipamento(primeiroTexto(vooReserva.getEquipamento(), vooDB.getEquipamento()));
        vooDB.setDuracao(primeiroTexto(vooReserva.getDuracao(), vooDB.getDuracao()));
        vooDB.setBagagemUnidadeDeMedida(primeiroTexto(
                vooReserva.getBagagemUnidadeDeMedida(),
                vooDB.getBagagemUnidadeDeMedida()
        ));
        vooDB.setIdentificacaoDoVoo(primeiroTexto(
                vooReserva.getIdentificacaoDoVoo(),
                vooDB.getIdentificacaoDoVoo()
        ));

        if (vooReserva.getQtdEscalas() != null) {
            vooDB.setQtdEscalas(vooReserva.getQtdEscalas());
        }
        if (vooReserva.getBagagemIndicador() != null) {
            vooDB.setBagagemIndicador(vooReserva.getBagagemIndicador());
        }
        if (vooReserva.getTipoSegmento() != null) {
            vooDB.setTipoSegmento(vooReserva.getTipoSegmento());
        }
        if (vooReserva.getConexao() != null) {
            vooDB.setConexao(vooReserva.getConexao());
        }
        if (vooReserva.getIsConexao() != null) {
            vooDB.setIsConexao(vooReserva.getIsConexao());
        }
        if (vooReserva.getIsCodeShare() != null) {
            vooDB.setIsCodeShare(vooReserva.getIsCodeShare());
        }
        if (vooReserva.getCiaOperadora() != null) {
            vooDB.setCiaOperadora(vooReserva.getCiaOperadora());
        }
        if (vooReserva.getCiaMandatoria() != null) {
            vooDB.setCiaMandatoria(vooReserva.getCiaMandatoria());
        }
    }

    private boolean isMesmoVoo(Voo vooReserva, Voo vooDB) {
        if (!vooReserva.getNumeroVoo().equalsIgnoreCase(vooDB.getNumeroVoo())) {
            return false;
        }

        return isMesmoAeroporto(vooReserva.getOrigem(), vooDB.getOrigem())
                && isMesmoAeroporto(vooReserva.getDestino(), vooDB.getDestino());
    }

    private boolean isMesmoAeroporto(
            com.confApi.hub.aereo.dto.Aeroporto primeiro,
            com.confApi.hub.aereo.dto.Aeroporto segundo
    ) {
        if (primeiro == null || segundo == null
                || primeiro.getCodigoIata() == null || segundo.getCodigoIata() == null) {
            return true;
        }
        return primeiro.getCodigoIata().equalsIgnoreCase(segundo.getCodigoIata());
    }

    private String primeiroTexto(String... valores) {
        for (String valor : valores) {
            if (valor != null && !valor.isBlank()) {
                return valor;
            }
        }
        return null;
    }

    private String nomeFamilia(FamiliaPreco familiaSelecionada) {
        if (familiaSelecionada == null) {
            return null;
        }

        if (familiaSelecionada.getFamilia() != null) {
            String descricao = familiaSelecionada.getFamilia().getDescricaoFamilia();
            if (descricao != null && !descricao.isBlank()) {
                return descricao;
            }
        }

        return familiaSelecionada.getNomeFamilia();
    }

    private String codigoFamilia(FamiliaPreco familiaSelecionada) {
        if (familiaSelecionada == null || familiaSelecionada.getFamilia() == null) {
            return null;
        }
        return familiaSelecionada.getFamilia().getCodgFamilia();
    }

    private FamiliaPreco familiaSelecionadaParaVoo(PreReserva preReserva, Voo vooReferencia) {
        if (preReserva == null || preReserva.getTrechos() == null || vooReferencia == null
                || vooReferencia.getNumeroVoo() == null) {
            return null;
        }

        for (com.confApi.aereo.dto.Trecho trecho : preReserva.getTrechos()) {
            if (trecho == null || trecho.getFamiliaSelecionada() == null || trecho.getVoos() == null) {
                continue;
            }

            for (Voo voo : trecho.getVoos()) {
                if (voo != null && voo.getNumeroVoo() != null && isMesmoVoo(voo, vooReferencia)) {
                    return trecho.getFamiliaSelecionada();
                }
            }
        }

        return null;
    }

    private void popularPassageiros(Reserva reservaDB, PreReserva preReserva) {
        if (reservaDB.getPassageiros() == null || preReserva.getPassageiros() == null) {
            return;
        }

        for (Passageiro paxDB : reservaDB.getPassageiros()) {
            if (paxDB == null) {
                continue;
            }

            for (PassageiroModel passageiro : preReserva.getPassageiros()) {
                if (passageiro == null) {
                    continue;
                }

                if (!isMesmoPassageiro(paxDB, passageiro)) {
                    continue;
                }

                paxDB.setEmail(passageiro.getEmail());

                if (passageiro.getNascimento() != null && !passageiro.getNascimento().isBlank()) {
                    LocalDate localDate = NascimentoAereo.parse(passageiro.getNascimento());

                    Instant instant = localDate
                            .atTime(12, 0)
                            .atZone(ZoneId.systemDefault())
                            .toInstant();

                    paxDB.setDataNascimento(Date.from(instant));
                }
            }
        }
    }

    private void popularTrechosFromDB(ReservaAereo reservaDB, ReservaAereoModel reservaAerea) {
        if (reservaDB.getTrechos() == null || reservaAerea.getTrechos() == null) {
            return;
        }

        for (TrechoReserva trechoReserva : reservaAerea.getTrechos()) {
            if (trechoReserva == null || trechoReserva.getVoos() == null) {
                continue;
            }

            for (Voo vooModel : trechoReserva.getVoos()) {
                if (vooModel == null || vooModel.getNumeroVoo() == null) {
                    continue;
                }

                for (com.confApi.db.confManager.trecho.Trecho trechoDB : reservaDB.getTrechos()) {
                    if (trechoDB == null || trechoDB.getVoos() == null) {
                        continue;
                    }

                    for (com.confApi.db.confManager.voo.Voo vooDB : trechoDB.getVoos()) {
                        if (vooDB == null || vooDB.getNumeroVoo() == null) {
                            continue;
                        }

                        if (!vooModel.getNumeroVoo().equalsIgnoreCase(vooDB.getNumeroVoo())) {
                            continue;
                        }

                        vooModel.setBaseTarifaria(vooDB.getFamilia());

                        if (trechoReserva.getCompanhia() != null
                                && trechoReserva.getCompanhia().getCodigoIata() != null
                                && isCompanhiaComCss(trechoReserva.getCompanhia().getCodigoIata())) {

                            vooModel.setDescricaocss(
                                    "color_"
                                            + vooModel.getFamiliaCodigo()
                                            + "_"
                                            + trechoReserva.getCompanhia().getCodigoIata()
                            );
                        }
                    }
                }
            }
        }
    }

    private boolean isCompanhiaComCss(String codigoIata) {
        return "JJ".equalsIgnoreCase(codigoIata)
                || "LA".equalsIgnoreCase(codigoIata)
                || "G3".equalsIgnoreCase(codigoIata)
                || "AD".equalsIgnoreCase(codigoIata);
    }

    private void popularRecebimentosFromDB(ReservaAereo reservaDB, ReservaAereoModel reservaAerea) {
        if (reservaDB.getRecebimentos() == null) {
            return;
        }

        reservaAerea.setRecebimentos(new ArrayList<>());

        for (com.confApi.db.confManager.recebimento.Recebimento recebimentoDB : reservaDB.getRecebimentos()) {
            if (recebimentoDB == null) {
                continue;
            }

            RecebimentoModel recebimentoModel = new RecebimentoModel();

            if (recebimentoDB.getCodgFormaPagto() != null) {
                recebimentoModel.setCodgFormaPagamento(
                        recebimentoDB.getCodgFormaPagto().getCodgFormaPagto()
                );
                recebimentoModel.setNomeFormaPagamento(
                        recebimentoDB.getCodgFormaPagto().getNomeFormaPagto()
                );
            }

            recebimentoModel.setValorPagamento(recebimentoDB.getValrRecebimento());
            recebimentoModel.setValorEntrada(recebimentoDB.getValrEntrada());
            recebimentoModel.setStatusRecebimento(recebimentoDB.getStatus());
            recebimentoModel.setDataRecebimento(recebimentoDB.getDataRecebimento());
            recebimentoModel.setCodgRecebimento(recebimentoDB.getCodgRecebimento());
            recebimentoModel.setLink(recebimentoDB.getLink());

            if (recebimentoDB.getNumrCartao() != null) {
                CartaoModel cartaoModel = new CartaoModel();

                cartaoModel.setNumeroCartao(mascararNumeroCartao(recebimentoDB.getNumrCartao()));
                cartaoModel.setTitularBandeira(recebimentoDB.getTitularCartao());
                cartaoModel.setCodgAutorizacao(recebimentoDB.getCodgAutCartao());

                if (recebimentoDB.getQtdeParcela() != null) {
                    cartaoModel.setQuantidadeParcelas(recebimentoDB.getQtdeParcela().toString());
                }

                ParcelaCartaoModel parcela = new ParcelaCartaoModel();
                parcela.setValorPrimeiraParcela(recebimentoDB.getValrPrimeiraParcela());
                parcela.setValorDemaisParcelas(recebimentoDB.getValrDemaisParcela());

                cartaoModel.setParcelaSelecionada(parcela);
                recebimentoModel.setCartaoSelecionado(cartaoModel);
            }

            reservaAerea.getRecebimentos().add(recebimentoModel);
        }
    }

    private String mascararNumeroCartao(String numeroCartao) {
        if (numeroCartao == null || numeroCartao.length() <= 4) {
            return numeroCartao;
        }

        String ultimosDigitos = numeroCartao.substring(numeroCartao.length() - 4);

        return "**** **** **** " + ultimosDigitos;
    }

    private boolean isMesmoPassageiro(Passageiro paxDB, PassageiroModel passageiro) {
        return paxDB.getNome() != null
                && paxDB.getSobrenome() != null
                && passageiro.getNome() != null
                && passageiro.getSobrenome() != null
                && paxDB.getNome().equalsIgnoreCase(passageiro.getNome())
                && paxDB.getSobrenome().equalsIgnoreCase(passageiro.getSobrenome());
    }

    private String normalizarCpf(String valor) {
        if (valor == null) {
            return null;
        }
        String cpf = valor.replaceAll("[.\\-\\s]", "");
        return cpf.matches("[0-9]{11}") ? cpf : null;
    }

    private String cpfDoDocumento(DocumentoPassageiro documento) {
        // No contrato aéreo Wooba, tipo 1 identifica CPF; passaporte é tipo 2.
        return documento != null && Integer.valueOf(1).equals(documento.getTipo())
                ? normalizarCpf(documento.getNumero()) : null;
    }

    private String cpfParaPersistencia(Passageiro passageiro, PreReserva preReserva) {
        String cpf = normalizarCpf(passageiro.getCpf());
        if (cpf != null) {
            return cpf;
        }
        cpf = cpfDoDocumento(passageiro.getDocumento());
        if (cpf != null || preReserva.getPassageiros() == null) {
            return cpf;
        }

        // O fornecedor pode omitir CPF no retorno. Recupera o valor já informado
        // sem alterar o contrato enviado pelo aplicativo ou pelo portal.
        String encontrado = null;
        for (PassageiroModel original : preReserva.getPassageiros()) {
            if (original == null || !isMesmoPassageiro(passageiro, original)
                    || (passageiro.getFaixaEtaria() != null && original.getFaixaEtaria() != null
                    && !passageiro.getFaixaEtaria().equalsIgnoreCase(original.getFaixaEtaria()))) {
                continue;
            }
            String candidato = normalizarCpf(original.getCpf());
            if (candidato == null) {
                candidato = cpfDoDocumento(original.getDocumento());
            }
            if (candidato != null) {
                if (encontrado != null && !encontrado.equals(candidato)) {
                    // Não atribuir CPF de outro passageiro quando houver homônimos.
                    return null;
                }
                encontrado = candidato;
            }
        }
        return encontrado;
    }

    public ReservaAereo convertToReservaAereo(Reserva reservaResp, PreReserva preReserva) {
        ReservaAereo reservaAereo = new ReservaAereo();
        reservaAereo.setCodgAgencia(preReserva.getUsuario().getAgencia());
        reservaAereo.setCodgCompanhiaAerea(new CompanhiaAerea(reservaResp.getViagens().get(0).getCompanhia().getCodigoIata()));
        String sistema = reservaResp.getSistema();
        if (sistema == null || sistema.isBlank()) {
            sistema = preReserva.getSistema();
        }
        if (sistema == null || sistema.isBlank()) {
            throw new IllegalArgumentException("Sistema de origem da reserva não informado.");
        }
        // O Manager resolve o nome cadastrado; o ID 1 é Azul, não uma origem genérica.
        reservaAereo.setCodgSistema(new Sistema(sistema.trim(), null));
        reservaAereo.setCodgUsuarioCancelamento(null);
        reservaAereo.setCodgUsuarioCriacao(new Usuario(preReserva.getUsuario().getId()));
        reservaAereo.setCodgUsuarioEmissao(null);
        reservaAereo.setDataCancelamento(null);
        reservaAereo.setDataCriacao(new Date());
        reservaAereo.setDataEmissao(null);
        // reservaAereo.setCodgReservaPacote(new ReservaPacote(1));

        String prazoEmissao = reservaResp.getPrazoEmissao();

        String formattedDate = prazoEmissao.replaceAll(":(?=[0-9]{2}$)", "");
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSZ");
        LocalDateTime ldt = LocalDateTime.parse(formattedDate, formatter);
        ZonedDateTime zdt = ldt.atZone(ZoneId.of("America/Sao_Paulo"));
        Date prazo = Date.from(zdt.toInstant());

        // reservaAereo.setDataLimiteEmissao(convertStringToDate(reservaResp.getPrazoEmissao()));
        reservaAereo.setDataLimiteEmissao(prazo);
        reservaAereo.setDescMotivoCancelamento(null);
        reservaAereo.setLocalizador(reservaResp.getLocalizador());
        reservaAereo.setStatus(1);

        if (reservaAereo.getPassageiros() == null) {
            reservaAereo.setPassageiros(new ArrayList<>());
        }
        for (Passageiro passageiro : reservaResp.getPassageiros()) {
            com.confApi.db.confManager.passageiro.Passageiro paxDB = new com.confApi.db.confManager.passageiro.Passageiro();
            paxDB.setNomePassageiro(passageiro.getNome());
            paxDB.setMeioNomePassageiro(passageiro.getNomeDoMeio());
            paxDB.setSobrenomePassageiro(passageiro.getSobrenome());
            if (passageiro.getSexo() == null) {
                passageiro.setSexo("M");
            }
            if (passageiro.getSexo().equalsIgnoreCase("M")) {
                paxDB.setSexo(1);
            } else {
                paxDB.setSexo(0);
            }
            if (passageiro.getFaixaEtaria().equalsIgnoreCase("ADT")) {
                paxDB.setTipoPassageiro(FlagTipoPassageiro.ADT.getTipoPax());
            } else if (passageiro.getFaixaEtaria().equalsIgnoreCase("CHD")) {
                paxDB.setTipoPassageiro(FlagTipoPassageiro.CHD.getTipoPax());
            } else if (passageiro.getFaixaEtaria().equalsIgnoreCase("INF")) {
                paxDB.setTipoPassageiro(FlagTipoPassageiro.INF.getTipoPax());
            }
            paxDB.setCpf(cpfParaPersistencia(passageiro, preReserva));
            paxDB.setTelefone(reservaResp.getContatos().get(0).getNumeroDDD() + reservaResp.getContatos().get(0).getNumeroTelefone());
            paxDB.setCelular(reservaResp.getContatos().get(0).getNumeroDDD() + reservaResp.getContatos().get(0).getNumeroTelefone());
            if (passageiro.getDocumento() != null && passageiro.getDocumento().getNumero() != null) {
                paxDB.setNumrDocumento(passageiro.getDocumento().getNumero());
            } else {
                paxDB.setNumrDocumento(passageiro.getCpf());
            }

            paxDB.setDataNascimento(passageiro.getDataNascimento());

            paxDB.setEmail(passageiro.getEmail());
            paxDB.setIdPassageiroCia(passageiro.getIdPassageiro());
            if (paxDB.getReservaValores() == null) {
                paxDB.setReservaValores(new ArrayList<>());
            }
            for (ValorPassageiro valorR : reservaResp.getValorReserva().getValorBase().getValorPassageiroList()) {
                if (valorR.getNomePassageiro().equalsIgnoreCase(paxDB.getNomePassageiro() + " " + paxDB.getSobrenomePassageiro())) {
                    if (paxDB.getTipoPassageiro() == FlagTipoPassageiro.ADT.getTipoPax()) {
                        for (ReservaValoresAereo reservaAereoValoresADT : preReserva.getValoresReservaAdt()) {
                            ReservaValoresAereo valores = valoresReservaPassageiro(reservaAereoValoresADT, valorR);
                            populaPassageirosToDB(valores, paxDB, reservaResp);
                        }
                    } else if (paxDB.getTipoPassageiro() == FlagTipoPassageiro.CHD.getTipoPax()) {
                        for (ReservaValoresAereo reservaAereoValoresChd : preReserva.getValoresReservaChd()) {
                            ReservaValoresAereo valores = valoresReservaPassageiro(reservaAereoValoresChd, valorR);
                            populaPassageirosToDB(valores, paxDB, reservaResp);
                        }
                    } else if (paxDB.getTipoPassageiro() == FlagTipoPassageiro.INF.getTipoPax()) {
                        for (ReservaValoresAereo reservaAereoValoresInf : preReserva.getValoresReservaInf()) {
                            ReservaValoresAereo valores = valoresReservaPassageiro(reservaAereoValoresInf, valorR);
                            populaPassageirosToDB(valores, paxDB, reservaResp);
                        }

                    }
                }
            }

            reservaAereo.getPassageiros().add(paxDB);
        }

        if (reservaAereo.getTrechos() == null) {
            reservaAereo.setTrechos(new ArrayList<>());
        }

        for (TrechoReserva trechoReserva : reservaResp.getViagens()) {
            com.confApi.db.confManager.trecho.Trecho trechoDB = new com.confApi.db.confManager.trecho.Trecho();
            trechoDB.setCodgAeroportoDestino(new Aeroporto(trechoReserva.getDestino().getCodigoIata()));
            trechoDB.setCodgAeroportoOrigem(new Aeroporto(trechoReserva.getOrigem().getCodigoIata()));
            trechoDB.setCodgCompanhiaAerea(new CompanhiaAerea(trechoReserva.getCompanhia().getCodigoIata()));

            for (Voo voo : trechoReserva.getVoos()) {
                com.confApi.db.confManager.voo.Voo vooDB = new com.confApi.db.confManager.voo.Voo();
                FamiliaPreco familiaSelecionada = familiaSelecionadaParaVoo(preReserva, voo);
                vooDB.setCodgAeroportoOrigem(new Aeroporto(voo.getOrigem().getCodigoIata()));
                vooDB.setCodgAeroportoDestino(new Aeroporto(voo.getDestino().getCodigoIata()));
                vooDB.setCodgCompanhiaAerea(new CompanhiaAerea(voo.getCiaMandatoria().getCodigoIata()));
                vooDB.setNumeroVoo(voo.getNumeroVoo());
                vooDB.setBaseTarifa(primeiroTexto(voo.getFamiliaCodigo(), voo.getBaseTarifaria()));
                vooDB.setClasseTarifa(voo.getClasse());
                vooDB.setAeronave(voo.getEquipamento());
                vooDB.setQtdEscalas(voo.getQtdEscalas());
                vooDB.setFamilia(primeiroTexto(nomeFamilia(familiaSelecionada), voo.getFamilia()));
                vooDB.setCodgFamilia(primeiroTexto(codigoFamilia(familiaSelecionada), voo.getFamiliaCodigo()));
                vooDB.setDataHoraPartida(new Timestamp(voo.getDataPartida().getTime()));
                vooDB.setDataHoraChegada(new Timestamp(voo.getDataChegada().getTime()));
                vooDB.setTipoRota(voo.getTipoSegmento());
                vooDB.setQtdBagagem(voo.getBagagemQuantidade());
                vooDB.setPesoBagagem(voo.getBagagemPeso());
                if (voo.getCiaOperadora() != null) {
                    vooDB.setCodgCompanhiaAereaOperada(new CompanhiaAerea(voo.getCiaOperadora().getCodigoIata()));
                } else {
                    vooDB.setCodgCompanhiaAereaOperada(new CompanhiaAerea(voo.getCiaMandatoria().getCodigoIata()));
                }
                boolean companhiasDiferentes = voo.getCiaOperadora() != null
                        && voo.getCiaOperadora().getCodigoIata() != null
                        && voo.getCiaMandatoria() != null
                        && voo.getCiaMandatoria().getCodigoIata() != null
                        && !voo.getCiaOperadora().getCodigoIata()
                                .equalsIgnoreCase(voo.getCiaMandatoria().getCodigoIata());
                boolean isCodeShare = Boolean.TRUE.equals(voo.getIsCodeShare()) || companhiasDiferentes;
                vooDB.setFlagCodeShare(isCodeShare ? 1 : 0);
                if (isCodeShare) {
                    vooDB.setCodgCompanhiaAereaCodeShare(
                            new CompanhiaAerea(voo.getCiaOperadora().getCodigoIata())
                    );
                }
                vooDB.setStatusVoo(voo.getStatus());
                vooDB.setLocalizadorCia(voo.getLocalizadorCia());
                vooDB.setCabine(voo.getCabine());
                if (trechoDB.getVoos() == null) {
                    trechoDB.setVoos(new ArrayList<>());
                }
                trechoDB.getVoos().add(vooDB);
            }
            reservaAereo.getTrechos().add(trechoDB);

        }

        try {
            ObjectMapper objectMapper = new ObjectMapper();
            String agenciaJson = objectMapper.writeValueAsString(reservaAereo);
        } catch (JsonProcessingException ex) {
            ex.printStackTrace();
        }
        reservaAereo.setFonte(preReserva.getFonte());
        return reservaAereo;
    }

    private ReservaValoresAereo valoresReservaPassageiro(ReservaValoresAereo comercial, ValorPassageiro fornecedor) {
        // Cada passageiro usa seu próprio preço; a pré-reserva é compartilhada por faixa etária.
        ReservaValoresAereo valores = new ReservaValoresAereo(fornecedor);
        valores.setValorTarifaNet(fornecedor.getValorTarifaNet() != null
                ? fornecedor.getValorTarifaNet() : fornecedor.getTarifa());
        valores.setTaxaRav(fornecedor.getRAV() != null ? fornecedor.getRAV() : comercial.getTaxaRav());
        valores.setTaxaRc(fornecedor.getRC() != null ? fornecedor.getRC() : comercial.getTaxaRc());
        valores.setValorMkp(comercial.getValorMkp());
        valores.setPercMkp(comercial.getPercMkp());
        valores.setMoeda(comercial.getMoeda());
        valores.setValorTxCombustivel(fornecedor.getValorTaxaCombustivel() != null
                ? fornecedor.getValorTaxaCombustivel() : comercial.getValorTxCombustivel());
        return valores;
    }

    private void popularValoresReserva(ReservaAereoModel reservaAerea, Reserva reservaApi) {
        if (reservaApi.getValorReserva() == null
                || reservaApi.getValorReserva().getValorBase() == null) {
            reservaAerea.setMsg("Não é possível carregar a reserva após o embarque.");
            return;
        }

        if (reservaAerea.getPassageiros() != null) {
            for (PassageiroModel paxModel : reservaAerea.getPassageiros()) {
                paxModel.setValores(new ArrayList<>());
            }
        }

        if (reservaApi.getValorReserva().getValorBase().getValorPassageiroList() != null
                && reservaAerea.getPassageiros() != null) {

            for (ValorPassageiro vPax :
                    reservaApi.getValorReserva().getValorBase().getValorPassageiroList()) {

                for (PassageiroModel paxModel : reservaAerea.getPassageiros()) {
                    if (vPax.getNomePassageiro() != null
                            && paxModel.getNome() != null
                            && paxModel.getSobrenome() != null
                            && vPax.getNomePassageiro().contains(paxModel.getNome())
                            && vPax.getNomePassageiro().contains(paxModel.getSobrenome())) {

                        ReservaValoresAereo valor = new ReservaValoresAereo();
                        valor.setValorTarifa(vPax.getTarifa());
                        valor.setTaxaDu(vPax.getTaxaDU());
                        valor.setValorTaxaEmbarque(vPax.getTaxaEmbarque());
                        valor.setTotalGeral(vPax.getTotal());
                        valor.setTaxaRav(vPax.getRAV());
                        valor.setTaxaRc(vPax.getRC());

                        paxModel.getValores().add(valor);
                        break;
                    }
                }
            }
        }

        reservaAerea.setValorTotalReserva(
                reservaApi.getValorReserva().getValorBase().getTotal()
        );
        reservaAerea.setTarifaGeral(
                reservaApi.getValorReserva().getValorBase().getTarifa()
        );
        reservaAerea.setTaxaEmbarqueGeral(
                reservaApi.getValorReserva().getValorBase().getTaxaEmbarque()
        );
        reservaAerea.setTaxaDUGeral(
                reservaApi.getValorReserva().getValorBase().getTaxaDU()
        );
        reservaAerea.setTaxaAssento(
                reservaApi.getValorReserva().getValorBase().getTaxaAssento()
        );
    }

    public void populaPassageirosToDB(ReservaValoresAereo reservaAereoValores,
                                      com.confApi.db.confManager.passageiro.Passageiro paxDB,
                                      Reserva reservaResp) {
        ReservaValor reservaValorDB = new ReservaValor();

        reservaValorDB.setPercMkp(reservaAereoValores.getPercMkp());
        reservaValorDB.setValorDu(reservaAereoValores.getTaxaDu());
        reservaValorDB.setValorMkp(reservaAereoValores.getValorMkp());
        reservaValorDB.setValorRav(reservaAereoValores.getTaxaRav());
        reservaValorDB.setValorRc(reservaAereoValores.getTaxaRc());
        reservaValorDB.setValorTarifa(reservaAereoValores.getValorTarifa());
        reservaValorDB.setValorTarifaNet(reservaAereoValores.getValorTarifaNet());
        reservaValorDB.setValorTaxaCombustivel(reservaAereoValores.getValorTxCombustivel());
        reservaValorDB.setValorTaxaEmbarque(reservaAereoValores.getValorTaxaEmbarque());
        reservaValorDB.setMoeda(reservaAereoValores.getMoeda());
        reservaValorDB.setValorAssento(reservaAereoValores.getTaxaAssento());
        paxDB.getReservaValores().add(reservaValorDB);
    }

    private void popularPassageirosFromDB(ReservaAereo reservaDB, ReservaAereoModel reservaAerea) {
        if (reservaDB.getPassageiros() == null || reservaAerea.getPassageiros() == null) {
            return;
        }

        reservaAerea.setTaxaRAVGeral(0.0);
        reservaAerea.setTaxaRCGeral(0.0);

        vincularPassageiros(reservaDB, reservaAerea.getPassageiros()).forEach((passageiroModel, passageiroDB) -> {
            passageiroModel.setCodgPassageiroDb(passageiroDB.getCodgPassageiro());
            popularContatoPassageiroFromDB(passageiroDB, passageiroModel);
            popularDocumentoPassageiroFromDB(passageiroDB, passageiroModel);
            popularSexoPassageiroFromDB(passageiroDB, passageiroModel);
            popularValoresPassageiroFromDB(passageiroDB, passageiroModel, reservaAerea);
            popularBilhetesPassageiroFromDB(passageiroDB, passageiroModel);
        });
    }

    private void popularContatoPassageiroFromDB(
            com.confApi.db.confManager.passageiro.Passageiro passageiroDB,
            PassageiroModel passageiroModel
    ) {
        if (passageiroModel.getTelefone() == null) {
            ContatoModel contato = new ContatoModel();
            contato.setEmail(passageiroDB.getEmail());
            contato.setNumeroTelefone(passageiroDB.getCelular());
            passageiroModel.setTelefone(contato);
            return;
        }

        passageiroModel.getTelefone().setEmail(passageiroDB.getEmail());
        passageiroModel.getTelefone().setNumeroTelefone(passageiroDB.getCelular());
    }

    private void popularDocumentoPassageiroFromDB(
            com.confApi.db.confManager.passageiro.Passageiro passageiroDB,
            PassageiroModel passageiroModel
    ) {
        if (passageiroModel.getDocumento() == null) {
            DocumentoPassageiro documento = new DocumentoPassageiro();
            documento.setNumero(passageiroDB.getCpf());
            passageiroModel.setDocumento(documento);
            return;
        }

        if (passageiroDB.getCpf() != null) {
            passageiroModel.getDocumento().setNumero(passageiroDB.getCpf());
        }
    }

    private void popularSexoPassageiroFromDB(
            com.confApi.db.confManager.passageiro.Passageiro passageiroDB,
            PassageiroModel passageiroModel
    ) {
        if (passageiroDB.getSexo() == null) {
            return;
        }

        if (passageiroDB.getSexo() == 1) {
            passageiroModel.setSexo("M");
        } else {
            passageiroModel.setSexo("F");
        }
    }

    private void popularValoresPassageiroFromDB(
            com.confApi.db.confManager.passageiro.Passageiro passageiroDB,
            PassageiroModel passageiroModel,
            ReservaAereoModel reservaAerea
    ) {
        if (passageiroDB.getReservaValores() == null) {
            return;
        }

        for (ReservaValor reservaValorDB : passageiroDB.getReservaValores()) {
            ReservaValoresAereo reservaValoresAereo = new ReservaValoresAereo();

            reservaValoresAereo.setPercMkp(reservaValorDB.getPercMkp());
            reservaValoresAereo.setTaxaDu(reservaValorDB.getValorDu());
            reservaValoresAereo.setValorMkp(reservaValorDB.getValorMkp());
            reservaValoresAereo.setValorTarifa(reservaValorDB.getValorTarifa());
            reservaValoresAereo.setValorTarifaNet(reservaValorDB.getValorTarifaNet());
            reservaValoresAereo.setValorTaxaEmbarque(reservaValorDB.getValorTaxaEmbarque());
            reservaValoresAereo.setValorTxCombustivel(reservaValorDB.getValorTaxaCombustivel());
            reservaValoresAereo.setTaxaAssento(reservaValorDB.getValorAssento());

            if (passageiroModel.getValores() != null && !passageiroModel.getValores().isEmpty()) {
                reservaValoresAereo.setTaxaRav(passageiroModel.getValores().get(0).getTaxaRav());
                reservaValoresAereo.setTaxaRc(passageiroModel.getValores().get(0).getTaxaRc());
            } else {
                reservaValoresAereo.setTaxaRav(reservaValorDB.getValorRav());
                reservaValoresAereo.setTaxaRc(reservaValorDB.getValorRc());
            }

            reservaAerea.setTaxaRAVGeral(
                    reservaAerea.getTaxaRAVGeral() + getDoubleValue(reservaValoresAereo.getTaxaRav())
            );

            reservaAerea.setTaxaRCGeral(
                    reservaAerea.getTaxaRCGeral() + getDoubleValue(reservaValoresAereo.getTaxaRc())
            );

            if (getDoubleValue(reservaValoresAereo.getValorTxCombustivel()) > 0.0) {
                reservaAerea.setIsExibirTxCombustivel(true);
            }

            if (reservaAerea.getTaxaRAVGeral() > 0.0) {
                reservaAerea.setIsExibirRav(true);
            }

            if (reservaAerea.getTaxaRCGeral() > 0.0) {
                reservaAerea.setIsExibirRC(true);
            }

            passageiroModel.setValores(new ArrayList<>());
            passageiroModel.getValores().add(reservaValoresAereo);
        }
    }

    private Double getDoubleValue(Double valor) {
        return valor == null ? 0.0 : valor;
    }

    private void popularBilhetesPassageiroFromDB(
            com.confApi.db.confManager.passageiro.Passageiro passageiroDB,
            PassageiroModel passageiroModel
    ) {
        if (passageiroDB.getBilhetes() == null) {
            return;
        }

        if (passageiroModel.getBilhetes() == null) {
            passageiroModel.setBilhetes(new ArrayList<>());
        }

        for (BilheteAereo bilheteDB : passageiroDB.getBilhetes()) {
            if (bilheteDB == null || bilheteDB.getNumrBilhete() == null) {
                continue;
            }

            boolean existeBilhete = false;

            for (BilheteModel bilheteModel : passageiroModel.getBilhetes()) {
                if (bilheteModel.getNumeroBilhete() != null
                        && bilheteModel.getNumeroBilhete().equalsIgnoreCase(bilheteDB.getNumrBilhete())) {
                    existeBilhete = true;
                    break;
                }
            }

            if (existeBilhete) {
                continue;
            }

            BilheteModel bilheteModel = new BilheteModel();
            bilheteModel.setDataCancelamento(bilheteDB.getDataCancelamento());
            bilheteModel.setDataEmissao(bilheteDB.getDataEmissao());
            bilheteModel.setNumeroBilhete(bilheteDB.getNumrBilhete());

            if (bilheteDB.getStatus() != null && bilheteDB.getStatus() == 1) {
                bilheteModel.setStatus(StatusBilhete.Ativo.statusBilhete);
            } else if (bilheteDB.getStatus() != null && bilheteDB.getStatus() == 0) {
                bilheteModel.setStatus(StatusBilhete.Cancelado.statusBilhete);
            } else {
                bilheteModel.setStatus(StatusBilhete.Indefinido.statusBilhete);
            }

            passageiroModel.getBilhetes().add(bilheteModel);
        }
    }

    static Map<PassageiroModel, com.confApi.db.confManager.passageiro.Passageiro> vincularPassageiros(
            ReservaAereo reserva, List<PassageiroModel> consultados) {
        if (reserva.getPassageiros() == null || consultados == null) return Map.of();

        var vinculos = new LinkedHashMap<PassageiroModel, com.confApi.db.confManager.passageiro.Passageiro>();
        var contagem = new HashMap<Object, Integer>();
        for (PassageiroModel consultado : consultados) {
            if (consultado == null) continue;
            var registrado = vincularPassageiro(reserva.getPassageiros(), consultado);
            if (registrado != null) {
                vinculos.put(consultado, registrado);
                contagem.merge(chavePassageiro(registrado), 1, Integer::sum);
            }
        }
        vinculos.values().removeIf(registrado -> contagem.get(chavePassageiro(registrado)) > 1);
        return vinculos;
    }

    private static Object chavePassageiro(com.confApi.db.confManager.passageiro.Passageiro passageiro) {
        return passageiro.getCodgPassageiro() > 0 ? passageiro.getCodgPassageiro() : passageiro;
    }

    private static com.confApi.db.confManager.passageiro.Passageiro vincularPassageiro(
            List<com.confApi.db.confManager.passageiro.Passageiro> registrados, PassageiroModel consultado) {
        String nome = normalizarNome(consultado.getNome());
        String sobrenome = normalizarNome(consultado.getSobrenome());
        if (nome.isEmpty() || sobrenome.isEmpty()) return null;

        String meio = normalizarNome(consultado.getNomeDoMeio());
        var candidatos = registrados.stream()
                .filter(registrado -> registrado != null
                        && nome.equalsIgnoreCase(normalizarNome(registrado.getNomePassageiro()))
                        && sobrenome.equalsIgnoreCase(normalizarNome(registrado.getSobrenomePassageiro())))
                .filter(registrado -> {
                    String meioRegistrado = normalizarNome(registrado.getMeioNomePassageiro());
                    return meio.isEmpty() || meioRegistrado.isEmpty() || meio.equalsIgnoreCase(meioRegistrado);
                })
                .toList();
        if (!meio.isEmpty()) {
            var porNomeCompleto = candidatos.stream()
                    .filter(registrado -> meio.equalsIgnoreCase(normalizarNome(registrado.getMeioNomePassageiro())))
                    .toList();
            if (!porNomeCompleto.isEmpty()) candidatos = porNomeCompleto;
        }
        String idFornecedor = normalizarNome(consultado.getIdPassageiro());
        if (!idFornecedor.isEmpty()) {
            var porId = candidatos.stream()
                    .filter(registrado -> idFornecedor.equals(normalizarNome(registrado.getIdPassageiroCia())))
                    .toList();
            if (!porId.isEmpty()) return porId.size() == 1 ? porId.get(0) : null;
        }
        return candidatos.size() == 1 ? candidatos.get(0) : null;
    }

    private static String normalizarNome(String valor) {
        return valor == null ? "" : valor.strip().replaceAll("\\s+", " ");
    }

    private Date converterPrazoEmissao(String prazoEmissao) {
        String formattedDate = prazoEmissao.replaceAll(":(?=[0-9]{2}$)", "");

        DateTimeFormatter formatter =
                DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSZ");

        LocalDateTime ldt = LocalDateTime.parse(formattedDate, formatter);
        ZonedDateTime zdt = ldt.atZone(ZoneId.of("America/Sao_Paulo"));

        return Date.from(zdt.toInstant());
    }

    private String convertDataApi(Date data) {
        if (data == null) {
            return null;
        }

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy");

        return data.toInstant()
                .atZone(ZoneId.of("America/Sao_Paulo"))
                .toLocalDate()
                .format(formatter);
    }
}
