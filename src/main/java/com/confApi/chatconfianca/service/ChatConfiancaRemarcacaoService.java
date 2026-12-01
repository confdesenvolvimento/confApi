package com.confApi.chatconfianca.service;

import com.confApi.aereo.AereoClient;
import com.confApi.aereo.dto.ClasseSelecionada;
import com.confApi.aereo.dto.ConsultarLocalizadorRequest;
import com.confApi.aereo.dto.ConsultarLocalizadorResponse;
import com.confApi.aereo.dto.FamiliaPreco;
import com.confApi.aereo.dto.FamiliaPrecoInter;
import com.confApi.aereo.dto.ParametrosPesquisa;
import com.confApi.aereo.dto.PassageiroTipoQtd;
import com.confApi.aereo.dto.PesquisaRequestDTO;
import com.confApi.aereo.dto.PesquisaResponse;
import com.confApi.aereo.dto.Preco;
import com.confApi.aereo.dto.PrecoTipo;
import com.confApi.aereo.dto.Reserva;
import com.confApi.aereo.dto.Sistema;
import com.confApi.aereo.dto.TarifarRequest;
import com.confApi.aereo.dto.TarifarResponse;
import com.confApi.aereo.dto.Trecho;
import com.confApi.aereo.dto.ValorBase;
import com.confApi.aereo.dto.ValorPassageiro;
import com.confApi.aereo.eNums.Classe;
import com.confApi.aereo.eNums.Ordenacao;
import com.confApi.aereo.eNums.TipoBagagem;
import com.confApi.aereo.eNums.TipoConsulta;
import com.confApi.aereo.eNums.TipoPesquisa;
import com.confApi.aereo.eNums.TipoTarifa;
import com.confApi.chatconfianca.client.ChatConfiancaManagerClient;
import com.confApi.chatconfianca.dto.enums.StatusConversa;
import com.confApi.chatconfianca.dto.enums.PrioridadeConversa;
import com.confApi.chatconfianca.dto.model.Conversa;
import com.confApi.chatconfianca.dto.model.ConversaEvento;
import com.confApi.chatconfianca.dto.model.SimulacaoRemarcacao;
import com.confApi.chatconfianca.dto.remarcacao.RemarcacaoRequest;
import com.confApi.chatconfianca.dto.remarcacao.RemarcacaoSimulacaoResponse;
import com.confApi.chatconfianca.dto.remarcacao.ReservasEmitidasRemarcacaoResponse;
import com.confApi.chatconfianca.dto.request.AdicionarTagConversaRequest;
import com.confApi.chatconfianca.dto.response.SessaoChatResponse;
import com.confApi.db.confManager.aeroporto.AeroportoService;
import com.confApi.db.confManager.regraAereaAlteracao.RegraAereaAlteracaoManagerService;
import com.confApi.db.confManager.regraAereaAlteracao.dto.RegraAereaAlteracaoCalculoResponse;
import com.confApi.db.confManager.regraAereaAlteracao.dto.RegraAereaAlteracaoConsultaRequest;
import com.confApi.db.confManager.regraAereaAlteracao.dto.RegraAereaAlteracaoConsultaResponse;
import com.confApi.db.confManager.reservaAereo.ReservaAereo;
import com.confApi.db.confManager.reservaValor.ReservaValor;
import com.confApi.endPoints.reservaAereo.ReservaAereoApi;
import com.confApi.exception.RegraDeNegocioException;
import com.confApi.hub.aereo.dto.Aeroporto;
import com.confApi.hub.aereo.dto.Bilhete;
import com.confApi.hub.aereo.dto.Companhia;
import com.confApi.hub.aereo.dto.Passageiro;
import com.confApi.hub.aereo.dto.TrechoReserva;
import com.confApi.hub.aereo.dto.Voo;
import com.confApi.hub.enumerador.TipoLimite;
import com.confApi.hub.limites.LimitesService;
import com.confApi.hub.limites.dto.Disponibilidade;
import com.confApi.hub.limites.dto.LimiteCredito;
import com.confApi.hub.limites.dto.LimiteCreditoRQ;
import com.confApi.hub.limites.dto.StatusResponse;
import com.confApi.model.IdentificacaoAgenciaModel;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

@Service
public class ChatConfiancaRemarcacaoService {
    private static final Logger LOG = Logger.getLogger(ChatConfiancaRemarcacaoService.class.getName());
    private static final String SCHEMA = "chat.reschedule.v1";
    private static final String VALIDANDO = "VALIDANDO";
    private static final String AGUARDANDO_TRECHO = "AGUARDANDO_TRECHO";
    private static final String AGUARDANDO_PASSAGEIROS = "AGUARDANDO_PASSAGEIROS";
    private static final String AGUARDANDO_CRITERIOS = "AGUARDANDO_CRITERIOS";
    private static final String PESQUISANDO = "PESQUISANDO";
    private static final String AGUARDANDO_OPCAO = "AGUARDANDO_OPCAO";
    private static final String CALCULANDO = "CALCULANDO";
    private static final String PREVIA_DISPONIVEL = "PREVIA_DISPONIVEL";
    private static final String ENCAMINHADO = "ENCAMINHADO";
    private static final String NAO_ELEGIVEL = "NAO_ELEGIVEL";
    private static final String ERRO = "ERRO";
    private static final String EXPIRADO = "EXPIRADO";
    private static final String CANCELADO = "CANCELADO";
    private static final String ESCOPO_TODOS = "TODOS";
    private static final String ESCOPO_INDIVIDUAL = "INDIVIDUAL";
    private static final String NOVO_VALOR_MINIMO_IGUAL_OU_MAIOR = "IGUAL_OU_MAIOR";
    private static final String MENSAGEM_TARIFA_ABAIXO_MINIMO =
            "A regra da companhia permite a remarcacao somente para tarifa igual ou superior a tarifa original.";
    private static final String AVISO_REGRAS_PENDENTES =
            "Nao foi possivel consultar todas as regras da companhia agora. "
                    + "Continue a solicitacao de remarcacao; a equipe validara as regras e os valores antes de concluir.";
    private static final int PAGAMENTO_FATURA = 1;
    private static final int PAGAMENTO_CARTAO = 2;
    private static final BigDecimal LIMITE_DU_DIFERENCA_TARIFA = new BigDecimal("400.00");
    private static final BigDecimal DU_MINIMA_REMARCACAO = new BigDecimal("40.00");
    private static final BigDecimal PERCENTUAL_DU_ACIMA_LIMITE = new BigDecimal("0.10");
    private static final String PAGAMENTO_AGUARDANDO_PREFERENCIA = "AGUARDANDO_PREFERENCIA";
    private static final String PAGAMENTO_PREFERENCIA_REGISTRADA = "PREFERENCIA_REGISTRADA";
    private static final String PAGAMENTO_PREFERENCIA_SUJEITA_VALIDACAO =
            "PREFERENCIA_REGISTRADA_SUJEITA_VALIDACAO";
    private static final String PAGAMENTO_NAO_APLICAVEL = "NAO_APLICAVEL";
    private static final String FORMA_DISPONIVEL = "DISPONIVEL";
    private static final String FORMA_INDISPONIVEL = "INDISPONIVEL";
    private static final String FORMA_SUJEITA_VALIDACAO = "SUJEITA_VALIDACAO";
    private static final DateTimeFormatter DATA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final int LIMITE_OPCOES = 50;
    private static final int STATUS_RESERVA_EMITIDA = 3;
    private static final int PAGINA_PADRAO_RESERVAS = 0;
    private static final int TAMANHO_PADRAO_RESERVAS = 10;
    private static final int TAMANHO_MAXIMO_RESERVAS = 50;
    private static final String CAMINHO_RESERVAS_EMITIDAS =
            "chat-confianca/consultas/remarcacoes/reservas-emitidas";
    private static final Set<String> COMPANHIAS_SUPORTADAS_REMARCACAO =
            Set.of("G3", "LA", "JJ", "AD");
    private static final Set<String> STATUS_FINAIS_CONSULTAVEIS = Set.of(
            ENCAMINHADO, NAO_ELEGIVEL, ERRO, EXPIRADO, CANCELADO);

    private final ChatConfiancaManagerClient manager;
    private final ChatConfiancaService chatService;
    private final AereoClient aereoClient;
    private final AeroportoService aeroportoService;
    private final RegraAereaAlteracaoManagerService regraService;
    private final LimitesService limitesService;
    private final ObjectMapper mapper;
    private final ReservaAereoApi reservaAereoApi;

    /**
     * Mantem o rateio dos valores originais por trecho disponivel para testes
     * com fornecedores. Por padrao, a simulacao usa o valor integral da reserva.
     */
    @Value("${chat-confianca.remarcacao.ratear-valores-originais-por-trecho:false}")
    private boolean ratearValoresOriginaisPorTrecho;

    public ChatConfiancaRemarcacaoService(ChatConfiancaManagerClient manager,
                                          ChatConfiancaService chatService,
                                          AereoClient aereoClient,
                                          AeroportoService aeroportoService,
                                          RegraAereaAlteracaoManagerService regraService,
                                          LimitesService limitesService,
                                          ObjectMapper mapper,
                                          ReservaAereoApi reservaAereoApi) {
        this.manager = manager;
        this.chatService = chatService;
        this.aereoClient = aereoClient;
        this.aeroportoService = aeroportoService;
        this.regraService = regraService;
        this.limitesService = limitesService;
        this.mapper = mapper;
        this.reservaAereoApi = reservaAereoApi;
    }

    public ReservasEmitidasRemarcacaoResponse listarReservasEmitidas(
            Long conversaId,
            Integer codgUsuario,
            String busca,
            LocalDate dataEmissaoInicio,
            LocalDate dataEmissaoFim,
            Integer page,
            Integer size) {
        Conversa conversa = validarConversaSolicitante(conversaId, codgUsuario);
        validarConversaConfiaAtiva(conversa);
        validarSessaoConversa(conversa, codgUsuario);
        validarPeriodoEmissao(dataEmissaoInicio, dataEmissaoFim);

        int pagina = normalizarPagina(page);
        int tamanho = normalizarTamanhoPagina(size);
        return consultarReservasEmitidasManager(
                conversa.getCodgAgencia(),
                null,
                busca,
                dataEmissaoInicio,
                dataEmissaoFim,
                pagina,
                tamanho);
    }

    /** Abre o contexto do botao da reserva sem classificar texto nem chamar a IA. */
    public Conversa abrirConversa(RemarcacaoRequest.AbrirConversa request) {
        if (request == null || request.getCodgUsuario() == null
                || request.getReservaId() == null || request.getReservaId() <= 0
                || vazio(request.getLocalizador())) {
            throw regra(400, "Informe o usuario, o identificador e o localizador da reserva.");
        }
        SessaoChatResponse sessao = chatService.montarSessao(
                request.getCodgUsuario(), request.getCodgAgenciaSessao());
        if (sessao == null || sessao.getAgencia() == null
                || sessao.getAgencia().getCodgAgencia() == null) {
            throw regra(403, "Usuario nao esta vinculado a uma agencia valida.");
        }
        Integer agencia = sessao.getAgencia().getCodgAgencia();
        // Nao cria conversas para reservas fora da agencia ou referencias divergentes.
        ReservasEmitidasRemarcacaoResponse.Item reserva = resolverReservaSelecionada(
                agencia, request.getReservaId(), request.getLocalizador());
        String localizador = reserva.getLocalizador().trim().toUpperCase(Locale.ROOT);
        String mensagem = "Solicitada simulacao de remarcacao da reserva " + localizador + ".";
        String metadados = mapper.createObjectNode()
                .put("origem", "CONFIA")
                .put("prioridade", "NORMAL")
                .put("intencaoAtual", "simular_remarcacao")
                .put("reservaId", reserva.getReservaId())
                .put("localizador", localizador)
                .toString();
        Conversa conversa = chatService.iniciarConversaAssistida(
                request.getCodgUsuario(), null, "Simulacao de remarcacao - " + localizador,
                mensagem, PrioridadeConversa.NORMAL, metadados, agencia);
        chatService.registrarMensagemUsuarioAssistida(
                conversa.getId(), request.getCodgUsuario(), mensagem);
        return conversa;
    }

    public RemarcacaoSimulacaoResponse iniciar(RemarcacaoRequest.Iniciar request) {
        if (request == null || request.getConversaId() == null || request.getCodgUsuario() == null
                || vazio(request.getLocalizador())) {
            throw regra(400, "Informe a conversa, o usuario e o localizador da reserva.");
        }

        Conversa conversa = validarConversaSolicitante(request.getConversaId(), request.getCodgUsuario());
        validarConversaConfiaAtiva(conversa);
        SessaoChatResponse sessao = validarSessaoConversa(conversa, request.getCodgUsuario());
        String localizador = request.getLocalizador().trim().toUpperCase(Locale.ROOT);
        ReservasEmitidasRemarcacaoResponse.Item reservaSelecionada = resolverReservaSelecionada(
                conversa.getCodgAgencia(), request.getReservaId(), localizador);

        SimulacaoRemarcacao simulacao = new SimulacaoRemarcacao();
        simulacao.setConversaId(conversa.getId());
        simulacao.setReservaAereoId(reservaSelecionada.getReservaId());
        simulacao.setLocalizador(reservaSelecionada.getLocalizador().trim().toUpperCase(Locale.ROOT));
        simulacao.setCodgUsuario(request.getCodgUsuario());
        simulacao.setCodgAgencia(conversa.getCodgAgencia());
        Integer codgUnidade = conversa.getCodgUnidade();
        if (codgUnidade == null && sessao.getUnidade() != null) {
            codgUnidade = sessao.getUnidade().getCodgUnidade();
        }
        simulacao.setCodgUnidade(codgUnidade);
        simulacao.setCompanhiaIata(reservaSelecionada.getCompanhiaIata());
        simulacao.setStatus(VALIDANDO);
        simulacao.setExpiraEm(LocalDateTime.now().plusMinutes(30));
        simulacao = salvar(simulacao);
        registrarEvento(simulacao, "REMARCACAO_SIMULACAO_INICIADA",
                "Simulacao de alteracao iniciada para a reserva " + simulacao.getLocalizador() + ".", null);

        Reserva reserva = carregarReserva(simulacao, sessao, reservaSelecionada);
        String impedimento = validarReserva(reserva);
        if (impedimento != null) {
            return bloquear(simulacao, impedimento);
        }

        List<Integer> indicesElegiveis = indicesTrechosElegiveis(reserva);
        if (indicesElegiveis.isEmpty()) {
            return bloquear(simulacao,
                    "Nao encontrei trecho futuro nacional, ativo e sem codeshare que possa ser simulado automaticamente.");
        }

        if (indicesElegiveis.size() == 1) {
            RemarcacaoSimulacaoResponse response = prepararTrecho(simulacao, reserva, indicesElegiveis.get(0));
            registrarCard(simulacao, response);
            return response;
        }

        simulacao.setStatus(AGUARDANDO_TRECHO);
        simulacao = salvar(simulacao);
        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                "Qual trecho deseja alterar?",
                "Escolha o trecho que deseja alterar. A regra da companhia indicara se os demais tambem precisam ser remarcados.");
        response.setTrechos(montarTrechos(reserva, indicesElegiveis, null));
        preencherSelecaoIdaVolta(response, reserva, indicesElegiveis);
        registrarEvento(simulacao, "REMARCACAO_AGUARDANDO_TRECHO",
                "Aguardando escolha do trecho da reserva.", null);
        registrarCard(simulacao, response);
        return response;
    }

    public RemarcacaoSimulacaoResponse selecionarTrecho(Long id, RemarcacaoRequest.SelecionarTrecho request) {
        if (request == null || request.getCodgUsuario() == null
                || (request.getTrechoIndice() == null && request.getTrechosIndices() == null)) {
            throw regra(400, "Informe o usuario e o trecho.");
        }
        SimulacaoRemarcacao simulacao = buscarValidar(id, request.getCodgUsuario());
        Reserva reserva = carregarReserva(simulacao, montarSessao(simulacao));
        List<Integer> elegiveis = indicesTrechosElegiveis(reserva);
        if (request.getTrechosIndices() != null) {
            List<Integer> indices = request.getTrechosIndices();
            List<Integer> idaVolta = indicesIdaVolta(reserva, elegiveis);
            if (indices.size() != 2 || indices.stream().anyMatch(java.util.Objects::isNull)
                    || new HashSet<>(indices).size() != 2
                    || idaVolta.size() != 2 || !new HashSet<>(indices).equals(new HashSet<>(idaVolta))
                    || (request.getTrechoIndice() != null && !indices.contains(request.getTrechoIndice()))) {
                throw regra(400, "Selecione a ida e a volta elegiveis da mesma reserva e companhia.");
            }
            RemarcacaoSimulacaoResponse response = prepararTrecho(
                    simulacao, reserva, idaVolta.get(0), idaVolta);
            registrarCard(simulacao, response);
            return response;
        }
        if (!elegiveis.contains(request.getTrechoIndice())) {
            throw regra(400, "O trecho selecionado nao esta elegivel para simulacao.");
        }
        RemarcacaoSimulacaoResponse response = prepararTrecho(simulacao, reserva, request.getTrechoIndice());
        registrarCard(simulacao, response);
        return response;
    }

    public RemarcacaoSimulacaoResponse selecionarPassageiros(
            Long id,
            RemarcacaoRequest.SelecionarPassageiros request) {
        if (request == null || request.getCodgUsuario() == null || vazio(request.getEscopo())) {
            throw regra(400, "Informe o usuario e quem deseja remarcar.");
        }
        SimulacaoRemarcacao simulacao = buscarValidar(id, request.getCodgUsuario());
        if (simulacao.getTrechoIndice() == null) {
            throw regra(409, "Selecione o trecho antes dos passageiros.");
        }

        Reserva reserva = carregarReserva(simulacao, montarSessao(simulacao));
        TrechoReserva trecho = trecho(reserva, simulacao.getTrechoIndice());
        List<RemarcacaoSimulacaoResponse.Passageiro> passageiros = montarPassageiros(
                reserva, indicesTrechosSimulacao(simulacao));
        String escopo = request.getEscopo().trim().toUpperCase(Locale.ROOT);
        List<Integer> indicesSelecionados = new ArrayList<>();

        if (ESCOPO_TODOS.equals(escopo)) {
            if (!permiteSelecionarTodos(passageiros)) {
                throw regra(409,
                        "A selecao de todos nao esta disponivel. Verifique os bilhetes e o adulto responsavel pelo bebe.");
            }
            passageiros.forEach(item -> indicesSelecionados.add(item.getIndice()));
        } else if (ESCOPO_INDIVIDUAL.equals(escopo)) {
            if (request.getPassageiroIndice() == null) {
                throw regra(400, "Selecione o passageiro.");
            }
            RemarcacaoSimulacaoResponse.Passageiro passageiro = passageiros.stream()
                    .filter(item -> request.getPassageiroIndice().equals(item.getIndice()))
                    .findFirst()
                    .orElseThrow(() -> regra(400, "Passageiro nao pertence a reserva atual."));
            if (!passageiro.isElegivel()) {
                throw regra(409, primeiro(passageiro.getMotivoInelegibilidade(),
                        "Passageiro nao elegivel para este trecho."));
            }
            if ("INF".equals(passageiro.getTipo())) {
                throw regra(409, "Bebe deve ser remarcado com o adulto responsavel. Selecione todos ou fale com um atendente.");
            }
            indicesSelecionados.add(passageiro.getIndice());
        } else {
            throw regra(400, "Escolha um passageiro ou todos.");
        }

        salvarSelecaoPassageiros(simulacao, escopo, indicesSelecionados, passageiros);
        limparResultadosPosteriores(simulacao);
        simulacao.setStatus(AGUARDANDO_CRITERIOS);
        simulacao.setMotivoBloqueio(null);
        simulacao = salvar(simulacao);

        marcarPassageirosSelecionados(passageiros, indicesSelecionados);
        Map<String, Object> dadosEvento = new LinkedHashMap<>();
        dadosEvento.put("escopo", escopo);
        dadosEvento.put("passageiros", indicesSelecionados);
        registrarEvento(simulacao, "REMARCACAO_PASSAGEIROS_SELECIONADOS",
                ESCOPO_TODOS.equals(escopo)
                        ? "Todos os passageiros foram selecionados."
                        : "Passageiro selecionado para a simulacao.",
                json(dadosEvento));

        RemarcacaoSimulacaoResponse response = respostaCriterios(simulacao, trecho,
                "Passageiros confirmados. Informe a nova data e, se desejar, um periodo.");
        response.setPassageiros(passageiros);
        response.setPermiteSelecionarTodos(permiteSelecionarTodos(passageiros));
        registrarCard(simulacao, response);
        return response;
    }

    public RemarcacaoSimulacaoResponse pesquisar(Long id, RemarcacaoRequest.Pesquisar request) {
        if (request == null || request.getCodgUsuario() == null || request.getData() == null) {
            throw regra(400, "Informe o usuario e a data desejada.");
        }
        SimulacaoRemarcacao simulacao = buscarValidar(id, request.getCodgUsuario());
        if (simulacao.getTrechoIndice() == null) {
            throw regra(409, "Selecione o trecho antes de pesquisar novos voos.");
        }
        validarDataPesquisa(request.getData());
        LocalDate minimaConjunta = dataMinimaTrechoAtual(simulacao);
        if (request.getData().isBefore(minimaConjunta)) {
            throw regra(400, "A volta nao pode partir antes da chegada do voo de ida selecionado.");
        }
        SessaoChatResponse sessao = montarSessao(simulacao);
        Reserva reserva = carregarReserva(simulacao, sessao);
        List<Passageiro> passageirosSelecionados = passageirosSelecionados(reserva, simulacao);
        if (passageirosSelecionados.isEmpty()) {
            throw regra(409, "Selecione quem deseja remarcar antes de pesquisar novos voos.");
        }
        TrechoReserva original = trecho(reserva, simulacao.getTrechoIndice());
        simulacao.setStatus(PESQUISANDO);
        simulacao.setCriteriosJson(json(request));
        simulacao = salvar(simulacao);
        PesquisaRequestDTO pesquisa = montarPesquisa(
                simulacao, original, sessao, request, passageirosSelecionados);
        List<PesquisaResponse> retornos;
        try {
            retornos = aereoClient.pesquisarDisponibilidadeEstrita(pesquisa);
        } catch (AereoClient.ConsultaDisponibilidadeException ex) {
            return respostaFalhaPesquisa(simulacao, original, request, ex.getCodigo());
        } catch (RuntimeException ex) {
            // Nao reutiliza mensagens, causas ou payloads do fornecedor no chat/log.
            return respostaFalhaPesquisa(simulacao, original, request, "ERRO_CONSULTA");
        }
        if (retornos == null) {
            return respostaFalhaPesquisa(simulacao, original, request, "RESPOSTA_INVALIDA");
        }
        if (!retornos.isEmpty() && retornos.stream().allMatch(java.util.Objects::isNull)) {
            return respostaFalhaPesquisa(simulacao, original, request, "RESPOSTA_INVALIDA");
        }
        boolean erroFornecedor = retornos.stream().filter(java.util.Objects::nonNull)
                .anyMatch(item -> item.getException() != null);
        boolean recebeuOpcoes = retornos.stream().filter(java.util.Objects::nonNull)
                .anyMatch(item -> item.getTrechos1() != null && !item.getTrechos1().isEmpty());
        if (erroFornecedor && !recebeuOpcoes) {
            return respostaFalhaPesquisa(simulacao, original, request, "ERRO_CONSULTA");
        }
        ResultadoFiltroPesquisa filtro = filtrarOpcoes(
                retornos, simulacao, request, reserva, passageirosSelecionados);
        List<Trecho> opcoes = filtro.opcoes;

        if (opcoes.isEmpty()) {
            simulacao.setStatus(AGUARDANDO_CRITERIOS);
            simulacao.setResultadosJson(null);
            simulacao = salvar(simulacao);
            RemarcacaoSimulacaoResponse response = respostaCriteriosPesquisa(simulacao, original, request,
                    mensagemPesquisaSemOpcao(filtro));
            registrarEvento(simulacao, "REMARCACAO_PESQUISA_SEM_RESULTADO",
                    "Pesquisa sem opcoes compativeis.", json(diagnosticoPesquisa(filtro, simulacao, request)));
            registrarCard(simulacao, response);
            return response;
        }

        simulacao.setResultadosJson(json(opcoes));
        removerSelecoesAPartir(simulacao, simulacao.getTrechoIndice());
        SelecaoPersistida selecaoAtualizada = selecaoPersistida(simulacao);
        selecaoAtualizada.setFalhasTarifacao(0);
        selecaoAtualizada.setRecuperacaoTarifacaoNecessaria(false);
        simulacao.setOfertaSelecionadaJson(json(selecaoAtualizada));
        simulacao.setStatus(AGUARDANDO_OPCAO);
        simulacao = salvar(simulacao);
        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                "Opcoes encontradas",
                "Escolha o voo e a familia tarifaria para calcular a previa.");
        response.setCriterios(montarCriterios(original, request.getData(), request.getPeriodo(),
                Boolean.TRUE.equals(request.getSomenteDireto())));
        ajustarDataMinimaConjunta(response, simulacao);
        response.setOpcoes(montarOpcoes(opcoes));
        registrarEvento(simulacao, "REMARCACAO_OPCOES_ENCONTRADAS",
                opcoes.size() + " opcoes apresentadas ao solicitante.", json(diagnosticoPesquisa(filtro, simulacao, request)));
        registrarCard(simulacao, response);
        return response;
    }

    private RemarcacaoSimulacaoResponse respostaFalhaPesquisa(
            SimulacaoRemarcacao simulacao,
            TrechoReserva original,
            RemarcacaoRequest.Pesquisar request,
            String codigo) {
        String seguro = "TIMEOUT".equals(codigo) ? "TIMEOUT"
                : "RESPOSTA_INVALIDA".equals(codigo) ? "RESPOSTA_INVALIDA" : "ERRO_CONSULTA";
        simulacao.setStatus(AGUARDANDO_CRITERIOS);
        simulacao.setResultadosJson(null);
        simulacao = salvar(simulacao);
        String mensagem = "TIMEOUT".equals(seguro)
                ? "A consulta de novos voos demorou alem do limite e nao pode ser concluida. "
                : "Nao foi possivel consultar a disponibilidade de novos voos agora. ";
        RemarcacaoSimulacaoResponse response = respostaCriteriosPesquisa(simulacao, original, request,
                mensagem + "Isso nao significa que nao existam voos. Tente pesquisar novamente "
                        + "ou fale com um atendente. Nenhuma alteracao ou cobranca foi realizada.");
        Map<String, Object> diagnostico = criteriosPesquisaSeguros(simulacao, request);
        diagnostico.put("codigo", seguro);
        registrarEvento(simulacao, "REMARCACAO_PESQUISA_INDISPONIVEL",
                "Consulta de disponibilidade nao concluida.", json(diagnostico));
        registrarCard(simulacao, response);
        return response;
    }

    private RemarcacaoSimulacaoResponse respostaCriteriosPesquisa(
            SimulacaoRemarcacao simulacao,
            TrechoReserva original,
            RemarcacaoRequest.Pesquisar request,
            String mensagem) {
        RemarcacaoSimulacaoResponse response = respostaCriterios(simulacao, original, mensagem);
        response.setCriterios(montarCriterios(original, request.getData(), request.getPeriodo(),
                Boolean.TRUE.equals(request.getSomenteDireto())));
        ajustarDataMinimaConjunta(response, simulacao);
        return response;
    }

    private String mensagemPesquisaSemOpcao(ResultadoFiltroPesquisa filtro) {
        if (filtro.opcoesRecebidas == 0) {
            return "A consulta foi concluida, mas a companhia nao retornou opcoes de voo para esta rota e data. "
                    + "Tente outra data ou fale com um atendente.";
        }
        if (filtro.familiasSemDadosTarifarios > 0) {
            return "A companhia retornou opcoes, mas nenhuma pode ser apresentada com os criterios e regras atuais. "
                    + "Faltam valores tarifarios necessarios para confirmar a regra de tarifa minima em parte das opcoes. "
                    + detalhesOutrosDescartes(filtro)
                    + "Tente outra data ou fale com um atendente.";
        }
        if (filtro.familiasAbaixoTarifaMinima > 0) {
            return "A pesquisa do trecho selecionado foi concluida, mas nenhuma opcao atende aos criterios e regras atuais. "
                    + "Foram descartadas familias com tarifa abaixo da "
                    + (ratearValoresOriginaisPorTrecho ? "tarifa original do trecho" : "tarifa do bilhete original")
                    + " exigida pela regra aprovada. "
                    + detalhesOutrosDescartes(filtro)
                    + "Tente outra data ou periodo, ou fale com um atendente.";
        }
        return "A companhia retornou opcoes, mas nenhuma atende aos criterios da remarcacao "
                + "(" + motivosDescartesCriterios(filtro) + "). "
                + "Tente outra data ou ajuste os filtros.";
    }

    private String detalhesOutrosDescartes(ResultadoFiltroPesquisa filtro) {
        return filtro.opcoesForaCriterios > 0 || filtro.opcoesForaCronologia > 0
                ? "Tambem houve descartes por " + motivosDescartesCriterios(filtro) + ". " : "";
    }

    private String motivosDescartesCriterios(ResultadoFiltroPesquisa filtro) {
        List<String> motivos = new ArrayList<>();
        for (Map.Entry<MotivoIncompatibilidade, Integer> entry : filtro.descartesCriterios.entrySet()) {
            if (entry.getValue() <= 0) continue;
            motivos.add(switch (entry.getKey()) {
                case ROTA -> "rota diferente da reserva";
                case COMPANHIA -> "companhia diferente da reserva";
                case DIRETO -> "voos com conexoes ou paradas quando foi solicitado voo direto";
                case CODESHARE -> "voos codeshare nao permitidos neste fluxo";
                case PERIODO -> "horario fora do periodo solicitado";
                case DADOS_INVALIDOS -> "dados de voo ou familias tarifarias indisponiveis";
                default -> "criterios do voo";
            });
        }
        if (filtro.opcoesForaCronologia > 0) motivos.add("cronologia incompativel com o itinerario selecionado");
        return motivos.isEmpty() ? "familias tarifarias indisponiveis" : String.join("; ", motivos);
    }

    private Map<String, Object> criteriosPesquisaSeguros(SimulacaoRemarcacao simulacao, RemarcacaoRequest.Pesquisar request) {
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("data", request.getData().toString());
        String periodo = vazio(request.getPeriodo()) ? "QUALQUER" : request.getPeriodo().trim().toUpperCase(Locale.ROOT);
        dados.put("periodo", Set.of("QUALQUER", "MANHA", "TARDE", "NOITE").contains(periodo) ? periodo : "OUTRO");
        dados.put("somenteDireto", Boolean.TRUE.equals(request.getSomenteDireto()));
        dados.put("trechoIndice", simulacao.getTrechoIndice());
        return dados;
    }

    private Map<String, Object> diagnosticoPesquisa(ResultadoFiltroPesquisa filtro, SimulacaoRemarcacao simulacao,
                                                   RemarcacaoRequest.Pesquisar request) {
        Map<String, Object> dados = criteriosPesquisaSeguros(simulacao, request);
        dados.put("codigo", !filtro.opcoes.isEmpty() ? "OPCOES_ENCONTRADAS"
                : filtro.opcoesRecebidas == 0 ? "FORNECEDOR_SEM_OPCOES"
                : filtro.familiasSemDadosTarifarios > 0 ? "DADOS_TARIFARIOS_INSUFICIENTES"
                : filtro.familiasAbaixoTarifaMinima > 0 ? "REGRAS_TARIFARIAS" : "CRITERIOS_SEM_OPCOES");
        dados.put("opcoesRecebidas", filtro.opcoesRecebidas);
        dados.put("retornosComFalha", filtro.retornosComFalha);
        dados.put("opcoesForaCriterios", filtro.opcoesForaCriterios);
        dados.put("descartesCriterios", filtro.descartesCriterios);
        dados.put("opcoesForaCronologia", filtro.opcoesForaCronologia);
        dados.put("opcoesSemFamilias", filtro.opcoesSemFamilias);
        dados.put("familiasAbaixoTarifaMinima", filtro.familiasAbaixoTarifaMinima);
        dados.put("familiasSemDadosTarifarios", filtro.familiasSemDadosTarifarios);
        dados.put("opcoesApresentadas", filtro.opcoes.size());
        return dados;
    }

    public RemarcacaoSimulacaoResponse simular(Long id, RemarcacaoRequest.Simular request) {
        if (request == null || request.getCodgUsuario() == null || request.getOpcaoIndice() == null
                || request.getFamiliaIndice() == null) {
            throw regra(400, "Informe o usuario, o voo e a familia tarifaria.");
        }
        SimulacaoRemarcacao simulacao = buscarValidar(id, request.getCodgUsuario());
        if (selecaoPersistida(simulacao).isRecuperacaoTarifacaoNecessaria()) {
            throw regra(409, "Refaca a pesquisa de voos antes de tentar calcular novamente.");
        }
        List<Trecho> opcoes = lerOpcoes(simulacao.getResultadosJson());
        Trecho opcao = item(opcoes, request.getOpcaoIndice(), "Opcao de voo invalida ou expirada.");
        FamiliaPreco familia = item(opcao.getFamilias(), request.getFamiliaIndice(), "Familia tarifaria invalida.");

        SessaoChatResponse sessao = montarSessao(simulacao);
        Reserva reserva = carregarReserva(simulacao, sessao);
        List<Passageiro> passageirosSelecionados = passageirosSelecionados(reserva, simulacao);
        if (passageirosSelecionados.isEmpty()) {
            throw regra(409, "Selecione quem deseja remarcar antes de calcular a previa.");
        }

        RemarcacaoSimulacaoResponse.OpcaoVoo opcaoView = montarOpcao(opcao, request.getOpcaoIndice());
        RemarcacaoSimulacaoResponse.Familia familiaView = montarFamilia(familia, request.getFamiliaIndice());
        SelecaoPersistida selecao = selecaoPersistida(simulacao);
        validarCronologiaSelecao(simulacao, selecao, opcao);
        SelecaoTrechoPersistida escolha = adicionarSelecaoTrecho(selecao, simulacao.getTrechoIndice(), opcao, familia,
                opcaoView, familiaView);
        escolha.setCriteriosPesquisa(vazio(simulacao.getCriteriosJson()) ? null
                : ler(simulacao.getCriteriosJson(), RemarcacaoRequest.Pesquisar.class));
        escolha.setResultadosPesquisa(opcoes);
        simulacao.setOfertaSelecionadaJson(json(selecao));
        simulacao.setCalculoJson(null);
        limparPreferenciaPagamento(simulacao);

        List<Integer> indicesObrigatorios = indicesTrechosSimulacao(simulacao);
        Integer proximoTrecho = proximoTrechoPendente(indicesObrigatorios, selecao);
        if (proximoTrecho != null) {
            TrechoReserva proximoOriginal = trecho(reserva, proximoTrecho);
            ativarTrecho(simulacao, proximoOriginal, proximoTrecho);
            simulacao.setCriteriosJson(null);
            simulacao.setResultadosJson(null);
            simulacao.setStatus(AGUARDANDO_CRITERIOS);
            simulacao = salvar(simulacao);

            RemarcacaoSimulacaoResponse response = respostaCriterios(simulacao, proximoOriginal,
                    "Trecho selecionado. Agora escolha a data e o voo do proximo trecho. "
                            + "O valor total sera calculado depois da escolha dos dois voos.");
            preencherPassageirosSelecionados(response, simulacao);
            registrarEvento(simulacao, "REMARCACAO_CONJUNTA_PROXIMO_TRECHO",
                    "Primeiro trecho selecionado; aguardando a selecao do trecho "
                            + simulacao.getOrigem() + " - " + simulacao.getDestino() + ".",
                    json(Map.of("trechoIndice", proximoTrecho,
                            "trechosObrigatorios", indicesObrigatorios)));
            registrarCard(simulacao, response);
            return response;
        }

        TarifarRequest pedidoTarifacao = montarTarifacao(
                ordenarSelecoes(indicesObrigatorios, selecao), passageirosSelecionados);
        simulacao.setStatus(CALCULANDO);
        simulacao = salvar(simulacao);
        TarifarResponse tarifa;
        try {
            tarifa = aereoClient.tarifarEstrita(pedidoTarifacao);
        } catch (AereoClient.TarifacaoException ex) {
            String codigo = Set.of("TIMEOUT", "HTTP_ERRO", "RESPOSTA_VAZIA", "ERRO_INTEGRACAO")
                    .contains(ex.getCodigo() == null ? "" : ex.getCodigo()) ? ex.getCodigo() : "ERRO_INTEGRACAO";
            return respostaFalhaTarifacao(simulacao, reserva, codigo, true);
        } catch (RuntimeException ex) {
            return respostaFalhaTarifacao(simulacao, reserva, "ERRO_INTEGRACAO", true);
        }
        if (tarifa != null && Boolean.TRUE.equals(tarifa.getSessaoExpirada())) {
            return respostaFalhaTarifacao(simulacao, reserva, "OFERTA_EXPIRADA", false);
        }
        if (tarifa == null || tarifa.getException() != null || tarifa.getPreco() == null) {
            return respostaFalhaTarifacao(simulacao, reserva, "RESPOSTA_INVALIDA", false);
        }

        if (!possuiTarifaParaTodos(tarifa.getPreco(), passageirosSelecionados)) {
            return respostaFalhaTarifacao(simulacao, reserva, "PRECOS_INCOMPLETOS", false);
        }

        List<SelecaoTrechoPersistida> selecoesOrdenadas =
                ordenarSelecoes(indicesObrigatorios, selecao);
        SelecaoTrechoPersistida primeiraSelecao = selecoesOrdenadas.get(0);
        selecao.setOpcao(primeiraSelecao.getOpcaoView());
        selecao.setFamilia(primeiraSelecao.getFamiliaView());
        TrechoReserva original = trecho(reserva, indicesObrigatorios.get(0));
        String impedimentoRegra = revalidarRegrasPendentes(simulacao, reserva);
        if (impedimentoRegra != null) return bloquear(simulacao, impedimentoRegra);
        CalculoPassageiros calculoPassageiros;
        try {
            calculoPassageiros = montarPreviaPassageiros(
                    reserva, original, tarifa.getPreco(), passageirosSelecionados,
                    primeiraSelecao.getOpcaoView(), primeiraSelecao.getFamiliaView(),
                    selecoesOrdenadas, indicesObrigatorios, simulacao);
        } catch (DadosTarifacaoException ex) {
            return respostaFalhaTarifacao(simulacao, reserva, ex.codigo, false);
        }
        if (!calculoPassageiros.isPermitido()) {
            simulacao.setRegraSnapshotJson(json(calculoPassageiros.getRegras()));
            return bloquear(simulacao, calculoPassageiros.getMotivo());
        }
        RemarcacaoSimulacaoResponse.Previa previa = calculoPassageiros.getPrevia();
        selecao.setFalhasTarifacao(0);
        simulacao.setOfertaSelecionadaJson(json(selecao));
        simulacao.setCalculoJson(json(previa));
        simulacao.setRegraId(calculoPassageiros.getRegraId());
        simulacao.setRegraSnapshotJson(json(calculoPassageiros.getRegras()));
        limparPreferenciaPagamento(simulacao);
        simulacao.setPagamentoStatus(exigeFormaPagamento(previa)
                ? PAGAMENTO_AGUARDANDO_PREFERENCIA
                : PAGAMENTO_NAO_APLICAVEL);
        simulacao.setStatus(PREVIA_DISPONIVEL);
        simulacao = salvar(simulacao);

        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                previa.isCalculoCompleto() ? "Previa da alteracao" : "Resumo da solicitacao de remarcacao",
                previa.isCalculoCompleto()
                        ? "Confira os valores estimados. Um atendente precisa validar a disponibilidade e concluir a remarcacao."
                        : AVISO_REGRAS_PENDENTES);
        response.setPrevia(previa);
        preencherTrechoOriginal(response, simulacao);
        preencherPassageirosSelecionados(response, simulacao);
        preencherPagamento(response, simulacao, previa, true);
        Map<String, Object> dadosEvento = new LinkedHashMap<>();
        dadosEvento.put("totalEstimado", previa.getTotalEstimado());
        dadosEvento.put("companhia", simulacao.getCompanhiaIata());
        registrarEvento(simulacao, "REMARCACAO_PREVIA_GERADA",
                "Previa de remarcacao gerada para atendimento.", json(dadosEvento));
        registrarCard(simulacao, response);
        return response;
    }

    private RemarcacaoSimulacaoResponse respostaFalhaTarifacao(
            SimulacaoRemarcacao simulacao, Reserva reserva, String codigo, boolean falhaIntegracao) {
        SelecaoPersistida selecao = selecaoPersistida(simulacao);
        selecao.setFalhasTarifacao(selecao.getFalhasTarifacao() + 1);
        boolean recuperar = selecao.getFalhasTarifacao() >= 3 || "OFERTA_EXPIRADA".equals(codigo);
        selecao.setRecuperacaoTarifacaoNecessaria(recuperar);
        if (recuperar) {
            simulacao.setResultadosJson(null);
            for (SelecaoTrechoPersistida escolha : selecao.getTrechos()) {
                escolha.setResultadosPesquisa(null);
                escolha.setOpcao(null);
                escolha.setFamilia(null);
            }
            Integer primeiroTrecho = proximoTrechoPendente(indicesTrechosSimulacao(simulacao), selecao);
            if (primeiroTrecho != null && !primeiroTrecho.equals(simulacao.getTrechoIndice())) {
                RemarcacaoRequest.Pesquisar criterios = selecao.getTrechos().stream()
                        .filter(escolha -> primeiroTrecho.equals(escolha.getTrechoIndice()))
                        .map(SelecaoTrechoPersistida::getCriteriosPesquisa)
                        .filter(java.util.Objects::nonNull)
                        .findFirst().orElse(null);
                ativarTrecho(simulacao, trecho(reserva, primeiroTrecho), primeiroTrecho);
                simulacao.setCriteriosJson(criterios == null ? null : json(criterios));
            }
        }
        simulacao.setOfertaSelecionadaJson(json(selecao));
        simulacao.setCalculoJson(null);
        limparPreferenciaPagamento(simulacao);
        simulacao.setStatus(recuperar ? AGUARDANDO_CRITERIOS : AGUARDANDO_OPCAO);
        simulacao = salvar(simulacao);
        String mensagem = switch (codigo) {
            case "TIMEOUT" -> "O servico de tarifacao demorou alem do limite. Tente novamente ou refaca a pesquisa.";
            case "HTTP_ERRO", "RESPOSTA_VAZIA", "ERRO_INTEGRACAO" ->
                    "O servico de tarifacao esta indisponivel no momento. Tente novamente ou refaca a pesquisa.";
            case "OFERTA_EXPIRADA" -> "A sessao da oferta expirou. Refaca a pesquisa para consultar tarifas atualizadas.";
            case "PRECOS_ORIGINAIS_INCOMPLETOS", "TAXAS_ORIGINAIS_AMBIGUAS" ->
                    "Nao foi possivel identificar os valores originais de cada passageiro, sem estimar medias. Solicite a conferencia de um atendente.";
            case "PRECOS_INCOMPLETOS", "PRECOS_INCONSISTENTES" ->
                    "A companhia nao retornou valores completos e consistentes para os passageiros selecionados. Escolha outra opcao ou refaca a pesquisa.";
            default -> "A disponibilidade pode ter mudado. Escolha outra opcao ou refaca a pesquisa.";
        };
        if (recuperar) mensagem += " Faca uma nova pesquisa ou solicite ajuda a um atendente para continuar.";
        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                falhaIntegracao ? "Nao foi possivel consultar a tarifa" : "Nao foi possivel confirmar essa tarifa", mensagem);
        if (falhaIntegracao) response.setMotivoBloqueio("FALHA_INTEGRACAO_TARIFACAO");
        if (recuperar) {
            RemarcacaoRequest.Pesquisar criterios = vazio(simulacao.getCriteriosJson()) ? null
                    : ler(simulacao.getCriteriosJson(), RemarcacaoRequest.Pesquisar.class);
            response.setCriterios(montarCriterios(trecho(reserva, simulacao.getTrechoIndice()),
                    criterios == null ? null : criterios.getData(), criterios == null ? null : criterios.getPeriodo(),
                    criterios != null && Boolean.TRUE.equals(criterios.getSomenteDireto())));
            ajustarDataMinimaConjunta(response, simulacao);
        } else {
            response.setOpcoes(montarOpcoes(lerOpcoes(simulacao.getResultadosJson())));
        }
        registrarEvento(simulacao, "REMARCACAO_TARIFACAO_INDISPONIVEL",
                "Tarifa selecionada nao pode ser confirmada.", json(Map.of(
                        "codigo", codigo, "tentativasSemProgresso", selecao.getFalhasTarifacao(),
                        "recuperacaoNecessaria", recuperar, "correlacao", java.util.UUID.randomUUID().toString())));
        registrarCard(simulacao, response);
        return response;
    }

    public RemarcacaoSimulacaoResponse selecionarFormaPagamento(
            Long id,
            RemarcacaoRequest.SelecionarFormaPagamento request) {
        if (request == null || request.getCodgUsuario() == null || request.getCodigo() == null) {
            throw regra(400, "Informe o usuario e a forma de pagamento.");
        }
        SimulacaoRemarcacao simulacao = buscarValidar(id, request.getCodgUsuario());
        RemarcacaoSimulacaoResponse.Previa previa = validarPreviaDisponivel(simulacao);
        if (!exigeFormaPagamento(previa)) {
            throw regra(409, "Esta previa nao possui diferenca a pagar.");
        }

        List<RemarcacaoSimulacaoResponse.FormaPagamento> formas =
                montarFormasPagamento(simulacao, totalPrevia(previa));
        RemarcacaoSimulacaoResponse.FormaPagamento forma = formas.stream()
                .filter(item -> request.getCodigo().equals(item.getCodigo()))
                .findFirst()
                .orElseThrow(() -> regra(400, "Forma de pagamento invalida."));
        if (!forma.isDisponivel()) {
            throw regra(409, primeiro(forma.getMensagem(),
                    "A forma de pagamento selecionada nao esta disponivel."));
        }

        LocalDateTime agora = LocalDateTime.now();
        simulacao.setFormaPagamentoCodigo(forma.getCodigo());
        simulacao.setFormaPagamentoDescricao(forma.getDescricao());
        simulacao.setPagamentoStatus(FORMA_SUJEITA_VALIDACAO.equals(forma.getStatus())
                ? PAGAMENTO_PREFERENCIA_SUJEITA_VALIDACAO
                : PAGAMENTO_PREFERENCIA_REGISTRADA);
        simulacao.setPagamentoSelecionadoEm(agora);
        simulacao = salvar(simulacao);

        RemarcacaoSimulacaoResponse.FormaPagamento selecionada = formaSelecionada(simulacao);
        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                "Preferencia de pagamento registrada",
                "Nenhuma cobranca foi realizada. O atendente confirmara o valor e a forma de pagamento.");
        response.setPrevia(previa);
        response.setExigeFormaPagamento(true);
        response.setFormasPagamento(formas);
        response.setFormaPagamentoSelecionada(selecionada);
        response.setPermiteEncaminhar(chatService.departamentoRemarcacaoDisponivel(simulacao.getConversaId()));
        preencherTrechoOriginal(response, simulacao);
        preencherPassageirosSelecionados(response, simulacao);

        Map<String, Object> dadosEvento = new LinkedHashMap<>();
        dadosEvento.put("codigo", forma.getCodigo());
        dadosEvento.put("chave", forma.getChave());
        dadosEvento.put("descricao", forma.getDescricao());
        dadosEvento.put("statusDisponibilidade", forma.getStatus());
        dadosEvento.put("selecionadaEm", agora);
        registrarEvento(simulacao, "REMARCACAO_FORMA_PAGAMENTO_SELECIONADA",
                "Preferencia de pagamento registrada: " + forma.getDescricao() + ".",
                json(dadosEvento));
        registrarCard(simulacao, response);
        return response;
    }

    public RemarcacaoSimulacaoResponse encaminhar(Long id, RemarcacaoRequest.Encaminhar request) {
        if (request == null || request.getCodgUsuario() == null) {
            throw regra(400, "Informe o usuario.");
        }
        SimulacaoRemarcacao simulacao = buscarValidar(id, request.getCodgUsuario());
        RemarcacaoSimulacaoResponse.Previa previa = null;
        if (PREVIA_DISPONIVEL.equals(simulacao.getStatus())) {
            previa = validarPreviaDisponivel(simulacao);
            if (exigeFormaPagamento(previa) && !possuiPreferenciaPagamento(simulacao)) {
                throw regra(409,
                        "Escolha como prefere pagar a diferenca antes de falar com o atendente.");
            }
        } else if (!NAO_ELEGIVEL.equals(simulacao.getStatus())) {
            throw regra(409,
                    "Conclua a previa da remarcacao antes de falar com o atendente.");
        }

        chatService.encaminharConversaParaDepartamentoRemarcacao(
                simulacao.getConversaId(), request.getCodgUsuario(),
                "Cliente solicitou concluir a remarcacao da reserva " + simulacao.getLocalizador()
                        + " com base na simulacao " + simulacao.getId() + ".");
        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                "Solicitacao encaminhada",
                previa != null && !previa.isCalculoCompleto()
                        ? "A equipe recebeu sua solicitacao e os voos escolhidos. As regras e os valores serao confirmados no atendimento."
                        : "A equipe recebeu a reserva, o voo escolhido, a regra e a previa calculada.");
        response.setStatus(ENCAMINHADO);
        response.setPrevia(previa);
        response.setExigeFormaPagamento(exigeFormaPagamento(previa));
        response.setFormaPagamentoSelecionada(formaSelecionada(simulacao));
        preencherTrechoOriginal(response, simulacao);
        response.setPermiteEncaminhar(false);

        String resumo = montarResumoEncaminhamento(simulacao);
        Map<String, Object> contexto = new LinkedHashMap<>();
        contexto.put("schema", SCHEMA);
        contexto.put("remarcacao", response);
        contexto.put("handoffSchema", "chat.reschedule.handoff.v2");
        contexto.put("simulacaoId", simulacao.getId());
        contexto.put("localizador", simulacao.getLocalizador());
        contexto.put("oferta", vazio(simulacao.getOfertaSelecionadaJson())
                ? null : ler(simulacao.getOfertaSelecionadaJson(), SelecaoPersistida.class));
        contexto.put("previa", previa);
        contexto.put("pagamento", formaSelecionada(simulacao));
        chatService.registrarMensagemSistema(simulacao.getConversaId(), resumo, json(contexto));

        String statusAnterior = simulacao.getStatus();
        try {
            simulacao.setStatus(ENCAMINHADO);
            simulacao = salvar(simulacao);
        } catch (RuntimeException ex) {
            simulacao.setStatus(statusAnterior);
            throw ex;
        }
        adicionarTagRemarcacao(simulacao, request.getCodgUsuario());
        registrarEventoNaoBloqueante(simulacao, "REMARCACAO_ENCAMINHADA",
                "Simulacao encaminhada para conclusao com atendente.", simulacao.getCalculoJson());
        return response;
    }

    private String montarResumoEncaminhamento(SimulacaoRemarcacao simulacao) {
        StringBuilder resumo = new StringBuilder("Simulacao de remarcacao #")
                .append(simulacao.getId())
                .append(" | Reserva ").append(simulacao.getLocalizador());
        if (!vazio(simulacao.getOrigem()) && !vazio(simulacao.getDestino())) {
            resumo.append(" | Trecho ").append(simulacao.getOrigem()).append("-").append(simulacao.getDestino());
        }
        if (!vazio(simulacao.getOfertaSelecionadaJson())) {
            SelecaoPersistida selecao = ler(simulacao.getOfertaSelecionadaJson(), SelecaoPersistida.class);
            if (selecao.getOpcao() != null) {
                resumo.append(" | Voo ").append(selecao.getOpcao().getNumerosVoos())
                        .append(" em ").append(selecao.getOpcao().getDataPartida())
                        .append(" ").append(selecao.getOpcao().getHoraPartida());
            }
            if (selecao.getFamilia() != null) {
                resumo.append(" | Familia ").append(selecao.getFamilia().getNome());
            }
        }
        if (!vazio(simulacao.getCalculoJson())) {
            RemarcacaoSimulacaoResponse.Previa previa = ler(
                    simulacao.getCalculoJson(), RemarcacaoSimulacaoResponse.Previa.class);
            if (previa.getPassageiros() != null && !previa.getPassageiros().isEmpty()) {
                resumo.append(" | Passageiro(s) ")
                        .append(previa.getPassageiros().stream()
                                .map(RemarcacaoSimulacaoResponse.PreviaPassageiro::getNome)
                                .filter(nome -> !vazio(nome))
                                .collect(Collectors.joining(", ")));
            }
            BigDecimal total = previa.getTotalSelecionado() == null
                    ? previa.getTotalEstimado() : previa.getTotalSelecionado();
            if (total != null) {
                resumo.append(" | Total estimado ")
                        .append(primeiro(previa.getMoeda(), "BRL"))
                        .append(" ").append(total);
            }
            if (!previa.isCalculoCompleto()) {
                resumo.append(" | Regras, multa e total pendentes de validacao pelo atendente");
            }
        }
        RemarcacaoSimulacaoResponse.FormaPagamento pagamento = formaSelecionada(simulacao);
        if (pagamento != null) {
            resumo.append(" | Pagamento preferido ").append(pagamento.getDescricao());
        }
        resumo.append(". Validar novamente disponibilidade, regra e valores antes de concluir.");
        return resumo.toString();
    }

    public RemarcacaoSimulacaoResponse voltar(Long id, RemarcacaoRequest.Voltar request) {
        if (request == null || request.getCodgUsuario() == null) {
            throw regra(400, "Informe o usuario para voltar uma etapa.");
        }
        SimulacaoRemarcacao simulacao = buscarValidar(id, request.getCodgUsuario());
        if (simulacao.getVersao() != null
                && !simulacao.getVersao().equals(request.getVersaoEsperada())) {
            throw regra(409, "A simulacao foi atualizada. Atualize o card antes de voltar uma etapa.");
        }
        String destino = labelVoltar(simulacao);
        if (destino == null) {
            throw regra(409, "Nao e possivel voltar uma etapa no estado atual da simulacao.");
        }

        String statusAnterior = simulacao.getStatus();
        List<Integer> indices = indicesTrechosSimulacao(simulacao);
        int ordem = indices.indexOf(simulacao.getTrechoIndice());
        Reserva reservaTrechos = null;
        List<Integer> trechosElegiveis = null;
        if (AGUARDANDO_PASSAGEIROS.equals(statusAnterior)) {
            reservaTrechos = carregarReserva(simulacao, montarSessao(simulacao));
            trechosElegiveis = indicesTrechosElegiveis(reservaTrechos);
            if (trechosElegiveis.isEmpty()) {
                throw regra(409, "A reserva nao possui mais trechos elegiveis. Inicie uma nova simulacao.");
            }
            limparResultadosPosteriores(simulacao);
            simulacao.setPassageirosJson(null);
            simulacao.setTrechoIndice(null);
            simulacao.setOrigem(null);
            simulacao.setDestino(null);
            simulacao.setTrechoOriginalJson(null);
            simulacao.setTrechosIndicesJson(null);
            simulacao.setTrechosOriginaisJson(null);
            simulacao.setRegraId(null);
            simulacao.setRegraSnapshotJson(null);
            simulacao.setStatus(AGUARDANDO_TRECHO);
        } else if (AGUARDANDO_CRITERIOS.equals(statusAnterior) && ordem == 0) {
            PassageirosPersistidos passageiros = selecaoPassageiros(simulacao);
            passageiros.setEscopo(null);
            passageiros.setIndices(new ArrayList<>());
            if (passageiros.getPassageiros() != null) {
                passageiros.getPassageiros().forEach(item -> item.setSelecionado(false));
            }
            simulacao.setPassageirosJson(json(passageiros));
            limparResultadosPosteriores(simulacao);
            simulacao.setStatus(AGUARDANDO_PASSAGEIROS);
        } else if (AGUARDANDO_CRITERIOS.equals(statusAnterior)) {
            restaurarPesquisaTrecho(simulacao, indices.get(ordem - 1), false);
        } else if (AGUARDANDO_OPCAO.equals(statusAnterior)) {
            removerSelecoesAPartir(simulacao, simulacao.getTrechoIndice());
            simulacao.setResultadosJson(null);
            simulacao.setStatus(AGUARDANDO_CRITERIOS);
        } else if (PREVIA_DISPONIVEL.equals(statusAnterior)) {
            restaurarPesquisaTrecho(simulacao, indices.get(indices.size() - 1), true);
        }
        simulacao.setCalculoJson(null);
        limparPreferenciaPagamento(simulacao);
        simulacao.setMotivoBloqueio(null);
        simulacao = salvar(simulacao);

        RemarcacaoSimulacaoResponse response;
        if (AGUARDANDO_TRECHO.equals(simulacao.getStatus())) {
            response = respostaBase(simulacao, "Qual trecho deseja alterar?",
                    "Escolha novamente o trecho ou a remarcacao de ida e volta.");
            response.setTrechos(montarTrechos(reservaTrechos, trechosElegiveis, null));
            preencherSelecaoIdaVolta(response, reservaTrechos, trechosElegiveis);
        } else {
            response = montarRespostaConsulta(simulacao);
            response.setMensagem("Etapa anterior recuperada. Confira os dados para continuar a simulacao.");
        }
        registrarEvento(simulacao, "REMARCACAO_ETAPA_ANTERIOR",
                "Retorno de " + statusAnterior + " para " + simulacao.getStatus() + ".",
                json(Map.of("statusAnterior", statusAnterior, "statusAtual", simulacao.getStatus())));
        registrarCard(simulacao, response);
        return response;
    }

    private String labelVoltar(SimulacaoRemarcacao simulacao) {
        if (simulacao == null || simulacao.getStatus() == null
                || STATUS_FINAIS_CONSULTAVEIS.contains(simulacao.getStatus())
                || (simulacao.getExpiraEm() != null && !simulacao.getExpiraEm().isAfter(LocalDateTime.now()))) {
            return null;
        }
        List<Integer> indices = indicesTrechosSimulacao(simulacao);
        int ordem = indices.indexOf(simulacao.getTrechoIndice());
        if (ordem < 0) return null;
        if (AGUARDANDO_PASSAGEIROS.equals(simulacao.getStatus())) return "Voltar aos trechos";
        if (AGUARDANDO_OPCAO.equals(simulacao.getStatus())) return "Voltar \u00e0 pesquisa";
        if (AGUARDANDO_CRITERIOS.equals(simulacao.getStatus())) {
            if (ordem == 0) return "Voltar aos passageiros";
            SelecaoTrechoPersistida anterior = selecaoTrecho(simulacao, indices.get(ordem - 1));
            return possuiPesquisaSalva(anterior)
                    ? "Voltar aos voos do trecho anterior" : "Voltar \u00e0 pesquisa anterior";
        }
        if (PREVIA_DISPONIVEL.equals(simulacao.getStatus())) {
            Integer ultimo = indices.get(indices.size() - 1);
            return possuiPesquisaSalva(selecaoTrecho(simulacao, ultimo))
                    || (ultimo.equals(simulacao.getTrechoIndice()) && !vazio(simulacao.getResultadosJson()))
                    ? "Voltar aos voos" : "Voltar \u00e0 pesquisa";
        }
        return null;
    }

    private SelecaoTrechoPersistida selecaoTrecho(SimulacaoRemarcacao simulacao, Integer indice) {
        return selecaoPersistida(simulacao).getTrechos().stream()
                .filter(item -> indice.equals(item.getTrechoIndice())).findFirst().orElse(null);
    }

    private boolean possuiPesquisaSalva(SelecaoTrechoPersistida escolha) {
        return escolha != null && escolha.getResultadosPesquisa() != null
                && !escolha.getResultadosPesquisa().isEmpty();
    }

    private void restaurarPesquisaTrecho(SimulacaoRemarcacao simulacao, Integer indice,
                                          boolean permitePesquisaAtual) {
        SelecaoTrechoPersistida escolha = selecaoTrecho(simulacao, indice);
        boolean mesmoTrecho = indice.equals(simulacao.getTrechoIndice());
        String criterios = escolha != null && escolha.getCriteriosPesquisa() != null
                ? json(escolha.getCriteriosPesquisa())
                : permitePesquisaAtual && mesmoTrecho ? simulacao.getCriteriosJson() : null;
        String resultados = possuiPesquisaSalva(escolha) ? json(escolha.getResultadosPesquisa())
                : permitePesquisaAtual && mesmoTrecho ? simulacao.getResultadosJson() : null;
        TrechoReserva original = trechoOriginalPersistido(simulacao, indice);
        ativarTrecho(simulacao, original, indice);
        simulacao.setCriteriosJson(criterios);
        simulacao.setResultadosJson(resultados);
        removerSelecoesAPartir(simulacao, indice);
        simulacao.setStatus(vazio(resultados) ? AGUARDANDO_CRITERIOS : AGUARDANDO_OPCAO);
    }

    private TrechoReserva trechoOriginalPersistido(SimulacaoRemarcacao simulacao, Integer indice) {
        if (!vazio(simulacao.getTrechosOriginaisJson())) {
            try {
                List<TrechoReserva> originais = mapper.readValue(simulacao.getTrechosOriginaisJson(),
                        new TypeReference<List<TrechoReserva>>() { });
                int ordem = indicesTrechosSimulacao(simulacao).indexOf(indice);
                if (ordem >= 0 && ordem < originais.size() && originais.get(ordem) != null) {
                    return originais.get(ordem);
                }
            } catch (JsonProcessingException ex) {
                throw regra(500, "Nao foi possivel recuperar os trechos originais da simulacao.");
            }
        }
        if (indice.equals(simulacao.getTrechoIndice()) && !vazio(simulacao.getTrechoOriginalJson())) {
            return ler(simulacao.getTrechoOriginalJson(), TrechoReserva.class);
        }
        return trecho(carregarReserva(simulacao, montarSessao(simulacao)), indice);
    }

    private void removerSelecoesAPartir(SimulacaoRemarcacao simulacao, Integer indice) {
        List<Integer> indices = indicesTrechosSimulacao(simulacao);
        int ordem = indices.indexOf(indice);
        SelecaoPersistida selecao = selecaoPersistida(simulacao);
        selecao.getTrechos().removeIf(item -> indices.indexOf(item.getTrechoIndice()) < 0
                || indices.indexOf(item.getTrechoIndice()) >= ordem);
        selecao.setOpcao(null);
        selecao.setFamilia(null);
        if (!selecao.getTrechos().isEmpty()) {
            SelecaoTrechoPersistida primeira = selecao.getTrechos().get(0);
            selecao.setOpcao(primeira.getOpcaoView());
            selecao.setFamilia(primeira.getFamiliaView());
        }
        simulacao.setOfertaSelecionadaJson(selecao.getTrechos().isEmpty()
                && !selecao.isRecuperacaoTarifacaoNecessaria() ? null : json(selecao));
    }

    public RemarcacaoSimulacaoResponse consultar(Long id, Integer codgUsuario) {
        SimulacaoRemarcacao simulacao = buscarValidarParaConsulta(id, codgUsuario);
        return montarRespostaConsulta(simulacao);
    }

    private RemarcacaoSimulacaoResponse montarRespostaConsulta(SimulacaoRemarcacao simulacao) {
        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                tituloStatus(simulacao.getStatus()), mensagemStatus(simulacao));
        if (AGUARDANDO_TRECHO.equals(simulacao.getStatus())) {
            Reserva reserva = carregarReserva(simulacao, montarSessao(simulacao));
            List<Integer> elegiveis = indicesTrechosElegiveis(reserva);
            response.setTrechos(montarTrechos(reserva, elegiveis, null));
            preencherSelecaoIdaVolta(response, reserva, elegiveis);
        }
        if (AGUARDANDO_PASSAGEIROS.equals(simulacao.getStatus())
                || AGUARDANDO_CRITERIOS.equals(simulacao.getStatus())) {
            PassageirosPersistidos persistidos = selecaoPassageiros(simulacao);
            List<RemarcacaoSimulacaoResponse.Passageiro> passageiros = persistidos.getPassageiros();
            if (passageiros == null || passageiros.isEmpty()) {
                Reserva reserva = carregarReserva(simulacao, montarSessao(simulacao));
                if (reserva != null && simulacao.getTrechoIndice() != null) {
                    passageiros = montarPassageiros(
                            reserva, indicesTrechosSimulacao(simulacao));
                }
            }
            if (passageiros != null) {
                marcarPassageirosSelecionados(passageiros, persistidos.getIndices());
                response.setPassageiros(passageiros);
                response.setPermiteSelecionarTodos(permiteSelecionarTodos(passageiros));
            }
        }
        if (!vazio(simulacao.getCriteriosJson())) {
            RemarcacaoRequest.Pesquisar criterios = ler(simulacao.getCriteriosJson(), RemarcacaoRequest.Pesquisar.class);
            response.setCriterios(new RemarcacaoSimulacaoResponse.Criterios());
            response.getCriterios().setOrigem(simulacao.getOrigem());
            response.getCriterios().setDestino(simulacao.getDestino());
            response.getCriterios().setCompanhia(simulacao.getCompanhiaIata());
            response.getCriterios().setDataSugerida(criterios.getData());
            response.getCriterios().setPeriodo(criterios.getPeriodo());
            response.getCriterios().setSomenteDireto(Boolean.TRUE.equals(criterios.getSomenteDireto()));
            response.setPreferenciasRestauradas(criterios.getData() != null);
        }
        if (AGUARDANDO_CRITERIOS.equals(simulacao.getStatus())
                && response.getCriterios() == null && !vazio(simulacao.getTrechoOriginalJson())) {
            TrechoReserva original = ler(simulacao.getTrechoOriginalJson(), TrechoReserva.class);
            response.setCriterios(montarCriterios(original, dataOriginal(original), "QUALQUER", false));
        }
        ajustarDataMinimaConjunta(response, simulacao);
        if (AGUARDANDO_CRITERIOS.equals(simulacao.getStatus())
                || PREVIA_DISPONIVEL.equals(simulacao.getStatus())
                || ENCAMINHADO.equals(simulacao.getStatus())) {
            preencherTrechoOriginal(response, simulacao);
        }
        if (!vazio(simulacao.getResultadosJson())) {
            response.setOpcoes(montarOpcoes(lerOpcoes(simulacao.getResultadosJson())));
        }
        RemarcacaoSimulacaoResponse.Previa previa = null;
        if (!vazio(simulacao.getCalculoJson())) {
            previa = ler(simulacao.getCalculoJson(), RemarcacaoSimulacaoResponse.Previa.class);
            response.setPrevia(previa);
        }
        if (PREVIA_DISPONIVEL.equals(simulacao.getStatus())) {
            preencherPassageirosSelecionados(response, simulacao);
            preencherPagamento(response, simulacao, previa, true);
        } else {
            response.setExigeFormaPagamento(false);
            response.setFormaPagamentoSelecionada(formaSelecionada(simulacao));
        response.setPermiteEncaminhar(NAO_ELEGIVEL.equals(simulacao.getStatus())
                && chatService.departamentoRemarcacaoDisponivel(simulacao.getConversaId()));
        }
        return response;
    }

    private RemarcacaoSimulacaoResponse prepararTrecho(SimulacaoRemarcacao simulacao,
                                                        Reserva reserva,
                                                        Integer indice) {
        return prepararTrecho(simulacao, reserva, indice, null);
    }

    private RemarcacaoSimulacaoResponse prepararTrecho(SimulacaoRemarcacao simulacao,
                                                        Reserva reserva,
                                                        Integer indice,
                                                        List<Integer> indicesEscolhidos) {
        TrechoReserva trecho = trecho(reserva, indice);
        simulacao.setTrechoIndice(indice);
        simulacao.setOrigem(iata(trecho.getOrigem()));
        simulacao.setDestino(iata(trecho.getDestino()));
        simulacao.setCompanhiaIata(companhiaTrecho(trecho));
        simulacao.setTrechoOriginalJson(json(trecho));

        RegraAereaAlteracaoConsultaResponse regra = consultarRegra(
                montarRequestRegra(reserva, trecho, null, null));
        simulacao.setRegraSnapshotJson(json(regra));
        simulacao.setRegraId(regra == null || regra.getRegra() == null ? null : regra.getRegra().getId());
        if (!falhaTecnicaRegra(regra) && !regraPermite(regra)) {
            String motivo = regra == null || vazio(regra.getMensagem())
                    ? "Nao foi possivel confirmar uma regra aprovada para esse trecho."
                    : regra.getMensagem();
            return bloquear(simulacao, motivo, false);
        }

        List<Integer> indicesObrigatorios = resolverIndicesTrechosObrigatorios(
                reserva, indice, regra);
        if (indicesEscolhidos != null) {
            if (!indicesEscolhidos.containsAll(indicesObrigatorios)) {
                throw regra(409, "A selecao nao contempla todos os trechos exigidos pela companhia.");
            }
            indicesObrigatorios = new ArrayList<>(indicesEscolhidos);
        }
        if (indicesObrigatorios.size() > 2) {
            return bloquear(simulacao,
                    "A regra exige remarcacao conjunta de mais de dois trechos. "
                            + "A equipe precisa tratar este itinerario manualmente.",
                    false);
        }
        if (indicesObrigatorios.size() > 1) {
            List<Integer> idaVolta = indicesIdaVolta(reserva, indicesTrechosElegiveis(reserva));
            if (idaVolta.size() == 2
                    && new HashSet<>(idaVolta).equals(new HashSet<>(indicesObrigatorios))) {
                indicesObrigatorios = idaVolta;
            }
            List<RegraAereaAlteracaoConsultaResponse> regras = new ArrayList<>();
            for (Integer indiceConjunto : indicesObrigatorios) {
                RegraAereaAlteracaoConsultaResponse regraTrecho = indiceConjunto.equals(indice)
                        ? regra : consultarRegra(montarRequestRegra(
                                reserva, trecho(reserva, indiceConjunto), null, null));
                if (!falhaTecnicaRegra(regraTrecho) && (!regraPermite(regraTrecho)
                        || (!falhaTecnicaRegra(regra) && !regrasCompativeis(regra, regraTrecho)))) {
                    return bloquear(simulacao,
                            "Os trechos possuem regras diferentes ou nao homologadas para calculo conjunto. "
                                    + "A equipe precisa analisar a remarcacao de ida e volta.", false);
                }
                if (!indicesObrigatorios.containsAll(resolverIndicesTrechosObrigatorios(
                        reserva, indiceConjunto, regraTrecho))) {
                    return bloquear(simulacao,
                            "A regra da companhia exige outros trechos para concluir a remarcacao. "
                                    + "A equipe precisa analisar este itinerario.", false);
                }
                regras.add(regraTrecho);
            }
            simulacao.setRegraSnapshotJson(json(regras));
            trecho = trecho(reserva, indicesObrigatorios.get(0));
            ativarTrecho(simulacao, trecho, indicesObrigatorios.get(0));
        }
        simulacao.setTrechosIndicesJson(json(indicesObrigatorios));
        simulacao.setTrechosOriginaisJson(json(indicesObrigatorios.stream()
                .map(item -> trecho(reserva, item))
                .collect(Collectors.toList())));

        Map<String, Object> dadosEvento = new LinkedHashMap<>();
        dadosEvento.put("trechoIndice", indice);
        dadosEvento.put("trechosObrigatorios", indicesObrigatorios);
        dadosEvento.put("remarcacaoConjunta", indicesObrigatorios.size() > 1);
        dadosEvento.put("regraId", simulacao.getRegraId());
        if (regrasPendentes(simulacao)) {
            registrarEvento(simulacao, "REMARCACAO_REGRA_PENDENTE_VALIDACAO", AVISO_REGRAS_PENDENTES, null);
        }
        registrarEvento(simulacao, "REMARCACAO_TRECHO_SELECIONADO",
                "Trecho " + simulacao.getOrigem() + " - " + simulacao.getDestino() + " selecionado.",
                json(dadosEvento));
        return prepararPassageiros(simulacao, reserva, trecho);
    }

    private boolean falhaTecnicaRegra(RegraAereaAlteracaoConsultaResponse regra) {
        return regra == null || "ERRO_CONSULTA".equalsIgnoreCase(regra.getStatus());
    }

    private RegraAereaAlteracaoConsultaResponse consultarRegra(RegraAereaAlteracaoConsultaRequest request) {
        RegraAereaAlteracaoConsultaResponse response = regraService.simular(request);
        if (response != null) return response;
        response = new RegraAereaAlteracaoConsultaResponse();
        response.setStatus("ERRO_CONSULTA");
        return response;
    }

    private boolean regrasPendentes(SimulacaoRemarcacao simulacao) {
        return regrasSnapshot(simulacao).stream().anyMatch(this::falhaTecnicaRegra);
    }

    /** Reconsulta somente as regras que falharam, sem perder recusas comerciais confirmadas. */
    private String revalidarRegrasPendentes(SimulacaoRemarcacao simulacao, Reserva reserva) {
        if (!regrasPendentes(simulacao)) return null;
        List<Integer> indices = indicesTrechosSimulacao(simulacao);
        List<RegraAereaAlteracaoConsultaResponse> anteriores = regrasSnapshot(simulacao);
        List<RegraAereaAlteracaoConsultaResponse> atuais = new ArrayList<>();
        RegraAereaAlteracaoConsultaResponse referencia = null;
        for (int ordem = 0; ordem < indices.size(); ordem++) {
            Integer indice = indices.get(ordem);
            RegraAereaAlteracaoConsultaResponse atual = ordem < anteriores.size() ? anteriores.get(ordem) : null;
            if (falhaTecnicaRegra(atual)) {
                atual = consultarRegra(montarRequestRegra(reserva, trecho(reserva, indice), null, null));
            }
            atuais.add(atual);
            if (falhaTecnicaRegra(atual)) continue;
            if (!regraPermite(atual)) {
                return primeiro(atual.getMensagem(), "A regra da companhia nao permite esta remarcacao.");
            }
            if (!indices.containsAll(resolverIndicesTrechosObrigatorios(reserva, indice, atual))) {
                return "A regra da companhia exige a remarcacao conjunta de outros trechos. A equipe precisa analisar a solicitacao.";
            }
            if (referencia != null && !regrasCompativeis(referencia, atual)) {
                return "Os trechos possuem regras diferentes para calculo conjunto. A equipe precisa analisar a solicitacao.";
            }
            referencia = atual;
        }
        simulacao.setRegraSnapshotJson(json(atuais));
        return null;
    }

    private RemarcacaoSimulacaoResponse prepararPassageiros(
            SimulacaoRemarcacao simulacao,
            Reserva reserva,
            TrechoReserva trecho) {
        List<RemarcacaoSimulacaoResponse.Passageiro> passageiros = montarPassageiros(
                reserva, indicesTrechosSimulacao(simulacao));
        List<RemarcacaoSimulacaoResponse.Passageiro> elegiveis = passageiros.stream()
                .filter(RemarcacaoSimulacaoResponse.Passageiro::isElegivel)
                .collect(Collectors.toList());
        if (elegiveis.isEmpty()) {
            return bloquear(simulacao,
                    "Nenhum passageiro possui bilhete ativo para o trecho selecionado.", false);
        }

        limparResultadosPosteriores(simulacao);
        simulacao.setMotivoBloqueio(null);
        boolean somenteUmPassageiro = passageiros.size() == 1 && elegiveis.size() == 1;
        if (somenteUmPassageiro) {
            if ("INF".equals(elegiveis.get(0).getTipo())) {
                return bloquear(simulacao,
                        "Bebe deve ser remarcado com o adulto responsavel. A equipe precisa analisar a reserva.",
                        false);
            }
            List<Integer> indices = List.of(elegiveis.get(0).getIndice());
            salvarSelecaoPassageiros(simulacao, ESCOPO_INDIVIDUAL, indices, passageiros);
            marcarPassageirosSelecionados(passageiros, indices);
            simulacao.setStatus(AGUARDANDO_CRITERIOS);
            simulacao = salvar(simulacao);
            RemarcacaoSimulacaoResponse response = respostaCriterios(simulacao, trecho,
                    "Passageiro confirmado. Informe a nova data e, se desejar, um periodo.");
            response.setPassageiros(passageiros);
            response.setPermiteSelecionarTodos(true);
            return response;
        }

        salvarSelecaoPassageiros(simulacao, null, List.of(), passageiros);
        simulacao.setStatus(AGUARDANDO_PASSAGEIROS);
        simulacao = salvar(simulacao);
        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                "Quem deseja remarcar?",
                "Escolha um passageiro ou todos. Passageiros indisponiveis precisam de atendimento humano.");
        response.setPassageiros(passageiros);
        response.setPermiteSelecionarTodos(permiteSelecionarTodos(passageiros));
        registrarEvento(simulacao, "REMARCACAO_AGUARDANDO_PASSAGEIROS",
                "Aguardando escolha dos passageiros para o trecho.", null);
        return response;
    }

    private List<RemarcacaoSimulacaoResponse.Passageiro> montarPassageiros(
            Reserva reserva,
            TrechoReserva trecho) {
        if (reserva == null || reserva.getViagens() == null) {
            return new ArrayList<>();
        }
        int indice = reserva.getViagens().indexOf(trecho);
        return montarPassageiros(reserva, indice < 0 ? List.of() : List.of(indice));
    }

    private List<RemarcacaoSimulacaoResponse.Passageiro> montarPassageiros(
            Reserva reserva,
            List<Integer> indicesTrechos) {
        List<RemarcacaoSimulacaoResponse.Passageiro> resultado = new ArrayList<>();
        if (reserva == null || reserva.getPassageiros() == null) {
            return resultado;
        }
        for (int indice = 0; indice < reserva.getPassageiros().size(); indice++) {
            Passageiro origem = reserva.getPassageiros().get(indice);
            RemarcacaoSimulacaoResponse.Passageiro dto = new RemarcacaoSimulacaoResponse.Passageiro();
            dto.setIndice(indice);
            dto.setIdentificador(identificadorPassageiro(origem, indice));
            dto.setNome(nomePassageiro(origem, indice));
            dto.setTipo(tipoPassageiro(origem));
            String impedimento = null;
            for (Integer trechoIndice : indicesTrechos) {
                TrechoReserva trechoObrigatorio = trecho(reserva, trechoIndice);
                impedimento = impedimentoPassageiroTrecho(origem, trechoObrigatorio);
                if (impedimento != null) {
                    impedimento += " Trecho " + iata(trechoObrigatorio.getOrigem())
                            + "-" + iata(trechoObrigatorio.getDestino()) + ".";
                    break;
                }
            }
            dto.setElegivel(impedimento == null);
            dto.setMotivoInelegibilidade(impedimento);
            resultado.add(dto);
        }
        return resultado;
    }

    private String impedimentoPassageiroTrecho(Passageiro passageiro, TrechoReserva trecho) {
        if (passageiro == null || passageiro.getBilhetes() == null || passageiro.getBilhetes().isEmpty()) {
            return "Passageiro sem bilhete emitido.";
        }
        boolean possuiBilheteAtivo = false;
        for (Bilhete bilhete : passageiro.getBilhetes()) {
            if (!bilheteAtivo(bilhete)) {
                continue;
            }
            possuiBilheteAtivo = true;
            if (bilheteContemplaTrecho(bilhete, trecho)) {
                return null;
            }
        }
        return possuiBilheteAtivo
                ? "Bilhete nao contempla o trecho selecionado."
                : "Bilhete cancelado ou reembolsado.";
    }

    private boolean bilheteAtivo(Bilhete bilhete) {
        if (bilhete == null || vazio(bilhete.getNumero())) {
            return false;
        }
        String status = normalizar(bilhete.getStatus());
        return !status.contains("cancel")
                && !status.contains("reembols")
                && !status.contains("utilizado")
                && !status.contains("voado")
                && !status.contains("flown");
    }

    private boolean bilheteContemplaTrecho(Bilhete bilhete, TrechoReserva trecho) {
        if (bilhete.getVoos() == null || bilhete.getVoos().isEmpty()) {
            return true;
        }
        if (trecho == null || trecho.getVoos() == null || trecho.getVoos().isEmpty()) {
            return false;
        }
        for (Voo vooBilhete : bilhete.getVoos()) {
            for (Voo vooTrecho : trecho.getVoos()) {
                if (mesmoVoo(vooBilhete, vooTrecho)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean mesmoVoo(Voo primeiro, Voo segundo) {
        if (primeiro == null || segundo == null
                || vazio(primeiro.getNumeroVoo()) || vazio(segundo.getNumeroVoo())) {
            return false;
        }
        boolean mesmoNumero = primeiro.getNumeroVoo().replaceAll("[^0-9A-Za-z]", "")
                .equalsIgnoreCase(segundo.getNumeroVoo().replaceAll("[^0-9A-Za-z]", ""));
        if (!mesmoNumero) return false;
        if (primeiro.getDataPartida() == null || segundo.getDataPartida() == null) return true;
        LocalDate dataPrimeiro = Instant.ofEpochMilli(primeiro.getDataPartida().getTime())
                .atZone(ZoneId.systemDefault()).toLocalDate();
        LocalDate dataSegundo = Instant.ofEpochMilli(segundo.getDataPartida().getTime())
                .atZone(ZoneId.systemDefault()).toLocalDate();
        return dataPrimeiro.equals(dataSegundo);
    }

    private String identificadorPassageiro(Passageiro passageiro, int indice) {
        if (passageiro != null && !vazio(passageiro.getIdPassageiro())) {
            return passageiro.getIdPassageiro();
        }
        if (passageiro != null && passageiro.getBilhetes() != null) {
            for (Bilhete bilhete : passageiro.getBilhetes()) {
                if (bilhete != null && !vazio(bilhete.getPaxRef())) {
                    return bilhete.getPaxRef();
                }
            }
        }
        return "PAX-" + indice;
    }

    private String nomePassageiro(Passageiro passageiro, int indice) {
        if (passageiro == null) {
            return "Passageiro " + (indice + 1);
        }
        StringJoiner nome = new StringJoiner(" ");
        if (!vazio(passageiro.getNome())) nome.add(passageiro.getNome().trim());
        if (!vazio(passageiro.getNomeDoMeio())) nome.add(passageiro.getNomeDoMeio().trim());
        if (!vazio(passageiro.getSobrenome())) nome.add(passageiro.getSobrenome().trim());
        String resultado = nome.toString().trim();
        return vazio(resultado) ? "Passageiro " + (indice + 1) : resultado;
    }

    private String tipoPassageiro(Passageiro passageiro) {
        String faixa = normalizar(passageiro == null ? null : passageiro.getFaixaEtaria());
        if (faixa.contains("inf") || faixa.contains("bebe")) return "INF";
        if (faixa.contains("chd") || faixa.contains("crianc")) return "CHD";
        return "ADT";
    }

    private void salvarSelecaoPassageiros(
            SimulacaoRemarcacao simulacao,
            String escopo,
            List<Integer> indices,
            List<RemarcacaoSimulacaoResponse.Passageiro> passageiros) {
        PassageirosPersistidos persistidos = new PassageirosPersistidos();
        persistidos.setEscopo(escopo);
        persistidos.setIndices(indices == null ? new ArrayList<>() : new ArrayList<>(indices));
        persistidos.setPassageiros(passageiros == null ? new ArrayList<>() : new ArrayList<>(passageiros));
        simulacao.setPassageirosJson(json(persistidos));
    }

    private PassageirosPersistidos selecaoPassageiros(SimulacaoRemarcacao simulacao) {
        if (simulacao == null || vazio(simulacao.getPassageirosJson())) {
            return new PassageirosPersistidos();
        }
        try {
            return mapper.readValue(simulacao.getPassageirosJson(), PassageirosPersistidos.class);
        } catch (JsonProcessingException ex) {
            return new PassageirosPersistidos();
        }
    }

    private List<Passageiro> passageirosSelecionados(Reserva reserva, SimulacaoRemarcacao simulacao) {
        PassageirosPersistidos persistidos = selecaoPassageiros(simulacao);
        List<Passageiro> resultado = new ArrayList<>();
        if (reserva == null || reserva.getPassageiros() == null || persistidos.getIndices() == null) {
            return resultado;
        }
        for (Integer indice : persistidos.getIndices()) {
            if (indice != null && indice >= 0 && indice < reserva.getPassageiros().size()) {
                Passageiro passageiro = reserva.getPassageiros().get(indice);
                if (passageiro != null) resultado.add(passageiro);
            }
        }
        return resultado;
    }

    private void marcarPassageirosSelecionados(
            List<RemarcacaoSimulacaoResponse.Passageiro> passageiros,
            List<Integer> indices) {
        Set<Integer> selecionados = indices == null ? Set.of() : new HashSet<>(indices);
        passageiros.forEach(item -> item.setSelecionado(selecionados.contains(item.getIndice())));
    }

    private boolean permiteSelecionarTodos(
            List<RemarcacaoSimulacaoResponse.Passageiro> passageiros) {
        if (passageiros == null || passageiros.isEmpty()
                || passageiros.stream().anyMatch(item -> !item.isElegivel())) {
            return false;
        }
        boolean possuiBebe = passageiros.stream().anyMatch(item -> "INF".equals(item.getTipo()));
        boolean possuiAdulto = passageiros.stream().anyMatch(item -> "ADT".equals(item.getTipo()));
        return !possuiBebe || possuiAdulto;
    }

    private void limparResultadosPosteriores(SimulacaoRemarcacao simulacao) {
        simulacao.setCriteriosJson(null);
        simulacao.setResultadosJson(null);
        simulacao.setOfertaSelecionadaJson(null);
        simulacao.setCalculoJson(null);
        limparPreferenciaPagamento(simulacao);
    }

    private RemarcacaoSimulacaoResponse bloquear(SimulacaoRemarcacao simulacao, String motivo) {
        return bloquear(simulacao, motivo, true);
    }

    private RemarcacaoSimulacaoResponse bloquear(SimulacaoRemarcacao simulacao, String motivo, boolean registrarCard) {
        limparPreferenciaPagamento(simulacao);
        simulacao.setPagamentoStatus(PAGAMENTO_NAO_APLICAVEL);
        simulacao.setStatus(NAO_ELEGIVEL);
        simulacao.setMotivoBloqueio(motivo);
        simulacao = salvar(simulacao);
        registrarEvento(simulacao, "REMARCACAO_NAO_ELEGIVEL", motivo, simulacao.getRegraSnapshotJson());
        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                "Simulacao precisa de analise humana", motivo);
        response.setPermiteEncaminhar(chatService.departamentoRemarcacaoDisponivel(simulacao.getConversaId()));
        if (registrarCard) {
            registrarCard(simulacao, response);
        }
        return response;
    }

    private String validarReserva(Reserva reserva) {
        if (reserva == null) return "Nao foi possivel carregar a reserva informada.";
        if (normalizar(reserva.getStatus()).contains("cancel")) return "A reserva esta cancelada.";
        if (reserva.getDataEmissao() == null && !possuiBilhetes(reserva)) return "A reserva ainda nao esta emitida.";
        if (reserva.getPassageiros() == null || reserva.getPassageiros().isEmpty()) {
            return "A reserva nao retornou passageiros.";
        }
        if (!possuiBilhetes(reserva)) return "A reserva nao possui bilhetes emitidos.";
        if (reserva.getViagens() == null || reserva.getViagens().isEmpty()) return "A reserva nao retornou trechos.";
        return null;
    }

    private List<Integer> indicesTrechosElegiveis(Reserva reserva) {
        List<Integer> resultado = new ArrayList<>();
        Set<String> nacionais = aeroportoService.findIatasAeroportosNacionais();
        if (nacionais == null || nacionais.isEmpty() || reserva == null || reserva.getViagens() == null) {
            return resultado;
        }
        for (int i = 0; i < reserva.getViagens().size(); i++) {
            TrechoReserva trecho = reserva.getViagens().get(i);
            if (trecho == null || trecho.getVoos() == null || trecho.getVoos().isEmpty()) continue;
            String origem = iata(trecho.getOrigem());
            String destino = iata(trecho.getDestino());
            if (!nacionais.contains(origem) || !nacionais.contains(destino)) continue;
            if (!trechoFuturo(trecho) || !trechoStatusElegivel(trecho)
                    || trechoCodeshare(trecho) || vazio(companhiaTrecho(trecho))) continue;
            resultado.add(i);
        }
        return resultado;
    }

    private boolean trechoStatusElegivel(TrechoReserva trecho) {
        for (Voo voo : trecho.getVoos()) {
            String status = normalizar(voo == null ? null : voo.getStatus());
            if (status.contains("cancel") || status.contains("voado") || status.contains("flown")
                    || status.contains("utilizado") || status.contains("reembols")) {
                return false;
            }
        }
        return true;
    }

    private boolean trechoFuturo(TrechoReserva trecho) {
        Voo primeiro = primeiroVoo(trecho);
        return primeiro != null && dataHora(primeiro, true).isAfter(LocalDateTime.now());
    }

    private boolean trechoCodeshare(TrechoReserva trecho) {
        String companhia = companhiaTrecho(trecho);
        for (Voo voo : trecho.getVoos()) {
            if (Boolean.TRUE.equals(voo.getIsCodeShare())) return true;
            String mandatoria = voo.getCiaMandatoria() == null ? null : voo.getCiaMandatoria().getCodigoIata();
            String operadora = voo.getCiaOperadora() == null ? null : voo.getCiaOperadora().getCodigoIata();
            if (!vazio(mandatoria) && !vazio(operadora)
                    && !companhiasEquivalentes(mandatoria, operadora)) return true;
            if (!vazio(mandatoria) && !vazio(companhia)
                    && !companhiasEquivalentes(mandatoria, companhia)) return true;
        }
        return false;
    }

    private ReservasEmitidasRemarcacaoResponse.Item resolverReservaSelecionada(
            Integer codgAgencia,
            Integer reservaId,
            String localizador) {
        if (codgAgencia == null) {
            throw regra(409, "A conversa nao possui agencia vinculada.");
        }
        if (vazio(localizador)) {
            throw regra(400, "Informe o localizador exato da reserva selecionada.");
        }
        String localizadorExato = localizador.trim().toUpperCase(Locale.ROOT);

        if (reservaId != null) {
            ReservasEmitidasRemarcacaoResponse response = consultarReservasEmitidasManager(
                    codgAgencia,
                    reservaId,
                    null,
                    null,
                    null,
                    PAGINA_PADRAO_RESERVAS,
                    TAMANHO_PADRAO_RESERVAS);
            List<ReservasEmitidasRemarcacaoResponse.Item> itens = itensReserva(response).stream()
                    .filter(item -> item != null && reservaId.equals(item.getReservaId()))
                    .collect(Collectors.toList());
            if (itens.isEmpty()) {
                throw regra(404, "Reserva emitida nao encontrada para a agencia desta conversa.");
            }
            if (itens.size() != 1) {
                throw regra(409, "A selecao da reserva ficou ambigua. Atualize a lista e selecione novamente.");
            }
            return validarReservaSelecionada(itens.get(0), localizadorExato);
        }

        ReservasEmitidasRemarcacaoResponse response = consultarReservasEmitidasManager(
                codgAgencia,
                null,
                localizadorExato,
                null,
                null,
                PAGINA_PADRAO_RESERVAS,
                TAMANHO_MAXIMO_RESERVAS);
        if (response.getTotalElements() != null
                && response.getTotalElements() > itensReserva(response).size()) {
            throw regra(409,
                    "A busca retornou muitas reservas. Selecione a reserva pelo identificador exibido.");
        }
        List<ReservasEmitidasRemarcacaoResponse.Item> exatas = itensReserva(response).stream()
                .filter(java.util.Objects::nonNull)
                .filter(item -> !vazio(item.getLocalizador()))
                .filter(item -> localizadorExato.equalsIgnoreCase(item.getLocalizador().trim()))
                .collect(Collectors.toList());
        if (exatas.isEmpty()) {
            throw regra(404, "Reserva emitida nao encontrada para a agencia desta conversa.");
        }
        if (exatas.size() != 1) {
            throw regra(409,
                    "Existe mais de uma reserva com este localizador. Selecione uma opcao da lista.");
        }
        return validarReservaSelecionada(exatas.get(0), localizadorExato);
    }

    private ReservasEmitidasRemarcacaoResponse.Item validarReservaSelecionada(
            ReservasEmitidasRemarcacaoResponse.Item item,
            String localizadorExato) {
        if (item == null || item.getReservaId() == null
                || vazio(item.getLocalizador())
                || !localizadorExato.equalsIgnoreCase(item.getLocalizador().trim())) {
            throw regra(409, "A reserva selecionada nao corresponde ao localizador informado.");
        }
        if (!Integer.valueOf(STATUS_RESERVA_EMITIDA).equals(item.getStatus())
                || item.getDataEmissao() == null) {
            throw regra(409, "A reserva selecionada nao esta emitida.");
        }
        if (!companhiaSuportadaRemarcacao(item.getCompanhiaIata())) {
            throw regra(409,
                    "A simulacao automatica esta disponivel somente para as companhias G3, LA, JJ e AD.");
        }
        if (!item.isDisponivelSimulacao()
                || item.getQuantidadeBilhetesAtivos() == null
                || item.getQuantidadeBilhetesAtivos() < 1) {
            throw regra(409, primeiro(
                    item.getMotivoIndisponibilidade(),
                    "A reserva selecionada nao esta disponivel para simulacao."));
        }
        return item;
    }

    private ReservasEmitidasRemarcacaoResponse consultarReservasEmitidasManager(
            Integer codgAgencia,
            Integer reservaId,
            String busca,
            LocalDate dataEmissaoInicio,
            LocalDate dataEmissaoFim,
            int page,
            int size) {
        if (codgAgencia == null) {
            throw regra(409, "A conversa nao possui agencia vinculada.");
        }
        StringBuilder path = new StringBuilder(CAMINHO_RESERVAS_EMITIDAS);
        adicionarParametroConsulta(path, "codgAgencia", codgAgencia);
        adicionarParametroConsulta(path, "reservaId", reservaId);
        adicionarParametroConsulta(path, "busca", normalizarBusca(busca));
        adicionarParametroConsulta(path, "dataEmissaoInicio", dataEmissaoInicio);
        adicionarParametroConsulta(path, "dataEmissaoFim", dataEmissaoFim);
        adicionarParametroConsulta(path, "page", page);
        adicionarParametroConsulta(path, "size", size);

        ReservasEmitidasRemarcacaoResponse response = manager.get(
                path.toString(), ReservasEmitidasRemarcacaoResponse.class);
        if (response == null) {
            response = new ReservasEmitidasRemarcacaoResponse();
            response.setPage(page);
            response.setSize(size);
            response.setTotalElements(0L);
            response.setTotalPages(0);
            response.setHasNext(false);
        } else if (response.getItems() == null) {
            response.setItems(new ArrayList<>());
        }
        return response;
    }

    private List<ReservasEmitidasRemarcacaoResponse.Item> itensReserva(
            ReservasEmitidasRemarcacaoResponse response) {
        return response == null || response.getItems() == null
                ? Collections.emptyList() : response.getItems();
    }

    private void adicionarParametroConsulta(StringBuilder path, String nome, Object valor) {
        if (valor == null) {
            return;
        }
        path.append(path.indexOf("?") < 0 ? '?' : '&')
                .append(nome)
                .append('=')
                .append(URLEncoder.encode(String.valueOf(valor), StandardCharsets.UTF_8));
    }

    private String normalizarBusca(String busca) {
        if (vazio(busca)) {
            return null;
        }
        String normalizada = busca.trim();
        if (normalizada.length() > 120) {
            throw regra(400, "A busca deve possuir no maximo 120 caracteres.");
        }
        return normalizada;
    }

    private void validarPeriodoEmissao(LocalDate inicio, LocalDate fim) {
        if (inicio != null && fim != null && inicio.isAfter(fim)) {
            throw regra(400, "A data inicial de emissao nao pode ser posterior a data final.");
        }
    }

    private int normalizarPagina(Integer page) {
        int valor = page == null ? PAGINA_PADRAO_RESERVAS : page;
        if (valor < 0) {
            throw regra(400, "A pagina nao pode ser negativa.");
        }
        return valor;
    }

    private int normalizarTamanhoPagina(Integer size) {
        int valor = size == null ? TAMANHO_PADRAO_RESERVAS : size;
        if (valor < 1 || valor > TAMANHO_MAXIMO_RESERVAS) {
            throw regra(400, "O tamanho da pagina deve estar entre 1 e 50.");
        }
        return valor;
    }

    private Reserva carregarReserva(SimulacaoRemarcacao simulacao, SessaoChatResponse sessao) {
        ReservasEmitidasRemarcacaoResponse.Item reservaSelecionada = null;
        if (simulacao.getReservaAereoId() != null) {
            reservaSelecionada = resolverReservaSelecionada(
                    simulacao.getCodgAgencia(),
                    simulacao.getReservaAereoId(),
                    simulacao.getLocalizador());
        }
        return carregarReserva(simulacao, sessao, reservaSelecionada);
    }

    private Reserva carregarReserva(
            SimulacaoRemarcacao simulacao,
            SessaoChatResponse sessao,
            ReservasEmitidasRemarcacaoResponse.Item reservaSelecionada) {
        ConsultarLocalizadorResponse response = aereoClient.carregarReserva(
                montarConsultaLocalizador(simulacao, sessao, reservaSelecionada));
        if (response == null || response.getException() != null || response.getReservas() == null) {
            return null;
        }

        List<Reserva> correspondenciasExatas = response.getReservas().stream()
                .filter(item -> item != null && simulacao.getLocalizador().equalsIgnoreCase(item.getLocalizador()))
                .collect(Collectors.toList());
        if (correspondenciasExatas.isEmpty()) {
            return null;
        }
        if (correspondenciasExatas.size() == 1) {
            Reserva unica = correspondenciasExatas.get(0);
            if (reservaSelecionada == null
                    || correspondeCompanhia(unica, reservaSelecionada.getCompanhiaIata())) {
                return unica;
            }
            throw regra(409,
                    "A reserva carregada nao corresponde a companhia da opcao selecionada.");
        }

        if (reservaSelecionada != null) {
            List<Reserva> desambiguadas = correspondenciasExatas.stream()
                    .filter(item -> correspondeCompanhia(item, reservaSelecionada.getCompanhiaIata()))
                    .collect(Collectors.toList());
            if (desambiguadas.size() == 1) {
                return desambiguadas.get(0);
            }
        }

        throw regra(409,
                "Existe mais de uma reserva com este localizador. Selecione a reserva pelo identificador exibido.");
    }

    private ConsultarLocalizadorRequest montarConsultaLocalizador(SimulacaoRemarcacao simulacao,
                                                                   SessaoChatResponse sessao,
                                                                   ReservasEmitidasRemarcacaoResponse.Item reservaSelecionada) {
        ConsultarLocalizadorRequest request = new ConsultarLocalizadorRequest();
        request.setSistema("Wooba");
        request.setLocalizador(simulacao.getLocalizador());
        var agenciaSessao = sessao == null ? null : sessao.getAgencia();
        Integer codigoInterno = agenciaSessao == null ? null : agenciaSessao.getCodgAgencia();
        if (codigoInterno == null || codigoInterno <= 0 || !codigoInterno.equals(simulacao.getCodgAgencia())) {
            throw regra(403, "Usuario nao pertence a agencia da simulacao.");
        }
        com.confApi.aereo.dto.Agencia agencia = new com.confApi.aereo.dto.Agencia();
        agencia.setCodgAgencia(Integer.toString(codigoInterno));
        agencia.setCodgAgenciaInterno(codigoInterno);
        agencia.setNome(agenciaSessao.getNomeAgencia());
        agencia.setUnidade(sessao.getUnidade() == null ? null : sessao.getUnidade().getNomeUnidade());
        agencia.setCodgSistemaBackoffice(agenciaSessao.getCodgSistemaBackoffice());
        request.setAgencia(agencia);

        IdentificacaoAgenciaModel identificacao = new IdentificacaoAgenciaModel();
        identificacao.setCodgAgencia(simulacao.getCodgAgencia());
        identificacao.setCodgUnidade(simulacao.getCodgUnidade());
        identificacao.setCodgUsuario(simulacao.getCodgUsuario());
        identificacao.setCodgErp(inteiro(sessao.getAgencia() == null ? null : sessao.getAgencia().getCodgSistemaBackoffice()));
        request.setIdentificacaoAgenciaModel(identificacao);
        return request;
    }

    private boolean correspondeCompanhia(Reserva reserva, String companhiaEsperada) {
        if (vazio(companhiaEsperada) || reserva == null || reserva.getViagens() == null) {
            return false;
        }
        String companhiaCanonicaEsperada = companhiaCanonica(companhiaEsperada);
        return reserva.getViagens().stream()
                .filter(java.util.Objects::nonNull)
                .map(this::companhiaTrecho)
                .map(this::companhiaCanonica)
                .anyMatch(companhiaCanonicaEsperada::equals);
    }

    private boolean companhiaSuportadaRemarcacao(String companhiaIata) {
        return !vazio(companhiaIata)
                && COMPANHIAS_SUPORTADAS_REMARCACAO.contains(
                companhiaIata.trim().toUpperCase(Locale.ROOT));
    }

    private String companhiaCanonica(String companhiaIata) {
        if (vazio(companhiaIata)) {
            return "";
        }
        String codigo = companhiaIata.trim().toUpperCase(Locale.ROOT);
        return "JJ".equals(codigo) || "LA".equals(codigo) ? "LATAM" : codigo;
    }

    private boolean companhiasEquivalentes(String primeira, String segunda) {
        return companhiaCanonica(primeira).equals(companhiaCanonica(segunda));
    }

    private String companhiaIataPesquisa(String companhiaIata) {
        if (vazio(companhiaIata)) {
            return companhiaIata;
        }
        String codigo = companhiaIata.trim().toUpperCase(Locale.ROOT);
        return "JJ".equals(codigo) ? "LA" : codigo;
    }

    private PesquisaRequestDTO montarPesquisa(SimulacaoRemarcacao simulacao,
                                               TrechoReserva original,
                                               SessaoChatResponse sessao,
                                               RemarcacaoRequest.Pesquisar criterios,
                                               List<Passageiro> passageirosSelecionados) {
        PesquisaRequestDTO request = new PesquisaRequestDTO();
        request.setAgencia(simulacao.getCodgAgencia() == null ? null : String.valueOf(simulacao.getCodgAgencia()));
        request.setUnidade(simulacao.getCodgUnidade() == null ? null : String.valueOf(simulacao.getCodgUnidade()));
        request.setTipoPesquisa(TipoPesquisa.ONEWAY);
        request.setTipoConsulta(TipoConsulta.NACIONAL);
        request.setAeroportoOrigem(new Aeroporto(simulacao.getOrigem(), descricao(original.getOrigem())));
        request.setAeroportoDestino(new Aeroporto(simulacao.getDestino(), descricao(original.getDestino())));
        request.setDataIda(Date.from(criterios.getData().atStartOfDay(ZoneId.systemDefault()).toInstant()));
        Map<String, Integer> passageiros = contagensPassageiros(passageirosSelecionados);
        request.setQtdADT(passageiros.getOrDefault("ADT", 0));
        request.setQtdCHD(passageiros.getOrDefault("CHD", 0));
        request.setQtdINF(passageiros.getOrDefault("INF", 0));
        request.setPesquisa(new ParametrosPesquisa(Classe.ECONOMICA, Ordenacao.VALOR,
                TipoBagagem.TODAS_AS_OPCOES, TipoTarifa.OW));
        request.setSistemas(Collections.singletonList(new Sistema(0, "WO", 0)));
        Companhia companhia = new Companhia();
        companhia.setId(idCompanhia(original));
        String companhiaIataPesquisa = companhiaIataPesquisa(simulacao.getCompanhiaIata());
        companhia.setCodigoIata(companhiaIataPesquisa);
        companhia.setDescricao(companhiaIataPesquisa);
        request.setCompanhias(Collections.singletonList(companhia));
        IdentificacaoAgenciaModel identificacao = new IdentificacaoAgenciaModel();
        identificacao.setCodgAgencia(simulacao.getCodgAgencia());
        identificacao.setCodgUnidade(simulacao.getCodgUnidade());
        identificacao.setCodgUsuario(simulacao.getCodgUsuario());
        identificacao.setCodgErp(inteiro(sessao.getAgencia() == null ? null : sessao.getAgencia().getCodgSistemaBackoffice()));
        request.setIdentificacaoAgenciaModel(identificacao);
        return request;
    }

    private ResultadoFiltroPesquisa filtrarOpcoes(List<PesquisaResponse> respostas,
                                       SimulacaoRemarcacao simulacao,
                                       RemarcacaoRequest.Pesquisar criterios,
                                       Reserva reserva,
                                       List<Passageiro> passageirosSelecionados) {
        ResultadoFiltroPesquisa diagnostico = new ResultadoFiltroPesquisa();
        if (respostas == null) return diagnostico;
        boolean exigeTarifaMinima = indicesTrechosSimulacao(simulacao).size() == 1
                && exigeTarifaIgualOuMaior(regraSnapshot(simulacao));
        List<Trecho> resultado = new ArrayList<>();
        Set<String> chaves = new HashSet<>();
        for (PesquisaResponse resposta : respostas) {
            if (resposta != null && resposta.getException() != null) diagnostico.retornosComFalha++;
            if (resposta == null || resposta.getTrechos1() == null) continue;
            for (Trecho trecho : resposta.getTrechos1()) {
                diagnostico.opcoesRecebidas++;
                MotivoIncompatibilidade motivo = avaliarCompatibilidade(trecho, simulacao, criterios);
                if (motivo != MotivoIncompatibilidade.COMPATIVEL) {
                    diagnostico.opcoesForaCriterios++;
                    diagnostico.descartesCriterios.merge(motivo, 1, Integer::sum);
                    continue;
                }
                if (!cronologiaOpcaoCompativel(simulacao, trecho)) {
                    diagnostico.opcoesForaCronologia++;
                    continue;
                }
                if (exigeTarifaMinima) {
                    filtrarFamiliasPorTarifaMinima(trecho, reserva, passageirosSelecionados, diagnostico);
                }
                if (trecho.getFamilias() == null || trecho.getFamilias().isEmpty()) {
                    diagnostico.opcoesSemFamilias++;
                    continue;
                }
                String chave = numerosVoos(trecho) + "|" + horaPrimeiroVoo(trecho) + "|" + trecho.getSistema();
                if (chaves.add(chave)) resultado.add(trecho);
            }
        }
        resultado.sort(java.util.Comparator.comparing(this::valorMenor,
                java.util.Comparator.nullsLast(BigDecimal::compareTo)));
        diagnostico.opcoes = resultado.stream().limit(LIMITE_OPCOES).collect(Collectors.toList());
        return diagnostico;
    }

    private void filtrarFamiliasPorTarifaMinima(
            Trecho trecho,
            Reserva reserva,
            List<Passageiro> passageirosSelecionados,
            ResultadoFiltroPesquisa diagnostico) {
        if (trecho == null || trecho.getFamilias() == null) return;
        trecho.setFamilias(trecho.getFamilias().stream()
                .filter(familia -> {
                    ResultadoTarifaMinima resultado = avaliarTarifaMinima(familia, reserva, passageirosSelecionados);
                    if (resultado == ResultadoTarifaMinima.ABAIXO_MINIMO) diagnostico.familiasAbaixoTarifaMinima++;
                    if (resultado == ResultadoTarifaMinima.DADOS_INCOMPLETOS) diagnostico.familiasSemDadosTarifarios++;
                    return resultado == ResultadoTarifaMinima.COMPATIVEL;
                })
                .collect(Collectors.toList()));
    }

    private ResultadoTarifaMinima avaliarTarifaMinima(
            FamiliaPreco familia,
            Reserva reserva,
            List<Passageiro> passageirosSelecionados) {
        Preco preco = familia == null ? null : familia.getPreco();
        if (preco == null || reserva == null || reserva.getPassageiros() == null
                || passageirosSelecionados == null || passageirosSelecionados.isEmpty()) {
            return ResultadoTarifaMinima.DADOS_INCOMPLETOS;
        }

        if (possuiTarifaParaTodos(preco, passageirosSelecionados)) {
            try {
                NormalizacaoPreco normalizacao = identificarNormalizacaoPreco(preco, passageirosSelecionados);
                Map<String, Integer> quantidadesPorTipo = contagensPassageiros(passageirosSelecionados);
                for (Passageiro passageiro : passageirosSelecionados) {
                    int indice = reserva.getPassageiros().indexOf(passageiro);
                    BigDecimal tarifaOriginal = valoresOriginaisPassageiro(reserva, passageiro, indice).getTarifa();
                    String tipo = tipoPassageiro(passageiro);
                    normalizacao.proximoPassageiro(tipo);
                    BigDecimal novaTarifa = normalizacao.porPassageiro(
                            decimal(precoTipo(preco, tipo).getValorTarifa()),
                            quantidadesPorTipo.getOrDefault(tipo, 1), ComponentePreco.TARIFA);
                    if (tarifaOriginal == null || novaTarifa == null) return ResultadoTarifaMinima.DADOS_INCOMPLETOS;
                    if (!tarifaIgualOuMaior(tarifaOriginal, novaTarifa)) return ResultadoTarifaMinima.ABAIXO_MINIMO;
                }
                return ResultadoTarifaMinima.COMPATIVEL;
            } catch (DadosTarifacaoException ex) {
                return ResultadoTarifaMinima.DADOS_INCOMPLETOS;
            }
        }

        BigDecimal novaTarifaTotal = decimal(preco.getTotalTarifa());
        if (novaTarifaTotal == null && passageirosSelecionados.size() == 1) {
            novaTarifaTotal = decimal(preco.getTarifa());
        }
        BigDecimal tarifaOriginal = tarifaOriginalPassageiros(reserva, passageirosSelecionados);
        if (tarifaOriginal == null || novaTarifaTotal == null) return ResultadoTarifaMinima.DADOS_INCOMPLETOS;
        return tarifaIgualOuMaior(tarifaOriginal, novaTarifaTotal)
                ? ResultadoTarifaMinima.COMPATIVEL : ResultadoTarifaMinima.ABAIXO_MINIMO;
    }

    private enum ResultadoTarifaMinima { COMPATIVEL, ABAIXO_MINIMO, DADOS_INCOMPLETOS }

    private static class ResultadoFiltroPesquisa {
        private List<Trecho> opcoes = new ArrayList<>();
        private int opcoesRecebidas;
        private int retornosComFalha;
        private int opcoesForaCriterios;
        private final Map<MotivoIncompatibilidade, Integer> descartesCriterios = new LinkedHashMap<>();
        private int opcoesForaCronologia;
        private int opcoesSemFamilias;
        private int familiasAbaixoTarifaMinima;
        private int familiasSemDadosTarifarios;
    }

    private BigDecimal tarifaOriginalPassageiros(
            Reserva reserva,
            List<Passageiro> passageirosSelecionados) {
        if (reserva == null || reserva.getPassageiros() == null
                || passageirosSelecionados == null || passageirosSelecionados.isEmpty()) {
            return null;
        }
        BigDecimal total = BigDecimal.ZERO;
        for (Passageiro passageiro : passageirosSelecionados) {
            int indice = reserva.getPassageiros().indexOf(passageiro);
            BigDecimal tarifa;
            try {
                tarifa = valoresOriginaisPassageiro(reserva, passageiro, indice).getTarifa();
            } catch (DadosTarifacaoException ex) {
                return null;
            }
            if (tarifa == null) return null;
            total = total.add(tarifa);
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private enum MotivoIncompatibilidade { COMPATIVEL, DADOS_INVALIDOS, ROTA, COMPANHIA, DIRETO, CODESHARE, PERIODO }

    private MotivoIncompatibilidade avaliarCompatibilidade(Trecho trecho,
                                     SimulacaoRemarcacao simulacao,
                                     RemarcacaoRequest.Pesquisar criterios) {
        if (trecho == null || trecho.getVoos() == null || trecho.getVoos().isEmpty()
                || trecho.getFamilias() == null || trecho.getFamilias().isEmpty()) return MotivoIncompatibilidade.DADOS_INVALIDOS;
        if (!simulacao.getOrigem().equalsIgnoreCase(iata(trecho.getOrigem()))
                || !simulacao.getDestino().equalsIgnoreCase(iata(trecho.getDestino()))) return MotivoIncompatibilidade.ROTA;
        if (!companhiasEquivalentes(simulacao.getCompanhiaIata(), companhiaTrecho(trecho))) return MotivoIncompatibilidade.COMPANHIA;
        if (Boolean.TRUE.equals(criterios.getSomenteDireto())
                && (trecho.getVoos().size() > 1 || (trecho.getNumeroParadas() != null && trecho.getNumeroParadas() > 0))) return MotivoIncompatibilidade.DIRETO;
        for (Voo voo : trecho.getVoos()) {
            if (Boolean.TRUE.equals(voo.getIsCodeShare())) return MotivoIncompatibilidade.CODESHARE;
            String iata = voo.getCiaMandatoria() == null ? null : voo.getCiaMandatoria().getCodigoIata();
            if (!vazio(iata) && !companhiasEquivalentes(simulacao.getCompanhiaIata(), iata)) return MotivoIncompatibilidade.COMPANHIA;
        }
        return periodoCompativel(horaPrimeiroVoo(trecho), criterios.getPeriodo())
                ? MotivoIncompatibilidade.COMPATIVEL : MotivoIncompatibilidade.PERIODO;
    }

    private TarifarRequest montarTarifacao(
            List<SelecaoTrechoPersistida> selecoes,
            List<Passageiro> passageirosSelecionados) {
        if (selecoes == null || selecoes.isEmpty()) {
            throw regra(409, "Selecione os voos obrigatorios antes de calcular a previa.");
        }
        Trecho primeiroTrecho = selecoes.get(0).getOpcao();
        TarifarRequest request = new TarifarRequest();
        request.setSistema(primeiroTrecho.getSistema());
        request.setAgencia(null);
        request.setClasses(new ArrayList<>());
        for (int indiceSelecao = 0; indiceSelecao < selecoes.size(); indiceSelecao++) {
            SelecaoTrechoPersistida selecao = selecoes.get(indiceSelecao);
            Trecho trecho = selecao.getOpcao();
            FamiliaPreco familia = selecao.getFamilia();
            if (trecho == null || familia == null) {
                throw regra(409, "A selecao dos trechos obrigatorios esta incompleta.");
            }
            if (!java.util.Objects.equals(primeiroTrecho.getSistema(), trecho.getSistema())) {
                throw regra(409,
                        "Os trechos obrigatorios foram encontrados em sistemas diferentes. "
                                + "A equipe precisa concluir esta remarcacao manualmente.");
            }
            if (indiceSelecao == 0) {
                request.setIdentificacaoViagem(primeiro(familia.getIdentificacaoDaViagem(), trecho.getIdentificacaoDaViagem()));
            } else if (indiceSelecao == 1) {
                request.setIdentificacaoDaViagemVolta(primeiro(familia.getIdentificacaoDaViagem(), trecho.getIdentificacaoDaViagem()));
            } else {
                throw regra(409,
                        "A tarifacao automatica suporta no maximo dois trechos obrigatorios.");
            }
            for (Voo voo : trecho.getVoos()) {
                FamiliaPrecoInter detalhe = detalheTarifarioVoo(familia, voo);
                ClasseSelecionada classe = new ClasseSelecionada();
                classe.setBaseTarifaria(primeiro(detalhe == null ? null : detalhe.getBaseTarifaria(), familia.getBaseTarifaria()));
                classe.setClasse(primeiro(detalhe == null ? null : detalhe.getClasse(), familia.getClasse()));
                classe.setFamilia(primeiro(detalhe == null || detalhe.getFamilia() == null
                                ? null : detalhe.getFamilia().getCodgFamilia(),
                        familia.getFamilia() == null ? null : familia.getFamilia().getCodgFamilia()));
                classe.setNumero(voo.getNumeroVoo());
                classe.setIdentificacaoDeVoo(voo.getIdentificacaoDoVoo());
                classe.setSistema(trecho.getSistema());
                classe.setTrecho(indiceSelecao + 1);
                request.getClasses().add(classe);
            }
        }
        request.setPassageiroTipoQtds(new ArrayList<>());
        contagensPassageiros(passageirosSelecionados).forEach((tipo, quantidade) -> {
            if (quantidade > 0) {
                PassageiroTipoQtd item = new PassageiroTipoQtd();
                item.setTipo(tipo);
                item.setQuantidade(quantidade);
                request.getPassageiroTipoQtds().add(item);
            }
        });
        return request;
    }

    private FamiliaPrecoInter detalheTarifarioVoo(FamiliaPreco familia, Voo voo) {
        if (familia.getFamiliaPrecoInterList() == null || familia.getFamiliaPrecoInterList().isEmpty()) return null;
        List<FamiliaPrecoInter> detalhes = familia.getFamiliaPrecoInterList().stream()
                .filter(item -> item != null && !vazio(item.getNumeroVoo()) && !vazio(voo.getNumeroVoo())
                        && item.getNumeroVoo().trim().equals(voo.getNumeroVoo().trim()))
                .collect(Collectors.toList());
        if (detalhes.size() != 1) {
            throw regra(409, "Nao foi possivel identificar a tarifa de cada voo da conexao. Refaca a pesquisa.");
        }
        return detalhes.get(0);
    }

    private RegraAereaAlteracaoConsultaRequest montarRequestRegra(Reserva reserva,
                                                                  TrechoReserva trecho,
                                                                  BigDecimal novaTarifa,
                                                                  BigDecimal novasTaxas) {
        return montarRequestRegra(
                reserva,
                trecho,
                valorTarifaOriginal(reserva),
                valorTaxasOriginais(reserva),
                novaTarifa,
                novasTaxas,
                BigDecimal.ZERO,
                decimal(reserva.getValorReserva() == null ? null : reserva.getValorReserva().getValor()),
                Math.max(1, reserva.getPassageiros() == null ? 0 : reserva.getPassageiros().size()),
                1);
    }

    private RegraAereaAlteracaoConsultaRequest montarRequestRegra(
            Reserva reserva,
            TrechoReserva trecho,
            BigDecimal tarifaOriginal,
            BigDecimal taxasOriginais,
            BigDecimal novaTarifa,
            BigDecimal novasTaxas,
            BigDecimal taxaServico,
            BigDecimal totalOriginal,
            int quantidadePassageiros,
            int quantidadeTrechos) {
        Voo voo = primeiroVoo(trecho);
        RegraAereaAlteracaoConsultaRequest request = new RegraAereaAlteracaoConsultaRequest();
        request.setCompanhia(companhiaTrecho(trecho));
        request.setMercado("NACIONAL");
        request.setFamiliaTarifaria(voo == null ? null : primeiro(voo.getFamilia(), voo.getFamiliaCodigo()));
        request.setCodigoTarifario(voo == null ? null : primeiro(voo.getFamiliaCodigo(), voo.getBaseTarifaria()));
        request.setClasseReserva(voo == null ? null : primeiro(voo.getClasse(), primeiraLetra(voo.getBaseTarifaria())));
        request.setTipoEvento("REMARCACAO");
        request.setMomento("ANTES_EMBARQUE");
        request.setValorTarifa(tarifaOriginal);
        request.setValorTaxas(taxasOriginais);
        request.setValorNovaTarifa(novaTarifa);
        request.setValorNovasTaxas(novasTaxas);
        request.setTaxaServico(zero(taxaServico));
        request.setValorTotalReserva(totalOriginal);
        request.setDataEmissaoReserva(reserva == null ? null : reserva.getDataEmissao());
        request.setQuantidadePassageiros(Math.max(1, quantidadePassageiros));
        request.setQuantidadeTrechos(Math.max(1, quantidadeTrechos));
        request.setExigirRegraAprovada(true);
        request.setValidadeMaximaDias(90);
        return request;
    }

    private CalculoPassageiros montarPreviaPassageiros(
            Reserva reserva,
            TrechoReserva trecho,
            Preco preco,
            List<Passageiro> passageirosSelecionados,
            RemarcacaoSimulacaoResponse.OpcaoVoo opcao,
            RemarcacaoSimulacaoResponse.Familia familia,
            List<SelecaoTrechoPersistida> selecoes,
            List<Integer> indicesTrechos,
            SimulacaoRemarcacao simulacao) {
        CalculoPassageiros resultado = new CalculoPassageiros();
        RemarcacaoSimulacaoResponse.Previa previa = new RemarcacaoSimulacaoResponse.Previa();
        previa.setVoo(opcao);
        previa.setFamilia(familia);
        for (SelecaoTrechoPersistida selecao : selecoes) {
            RemarcacaoSimulacaoResponse.TrechoSelecionado item =
                    new RemarcacaoSimulacaoResponse.TrechoSelecionado();
            item.setTrechoIndice(selecao.getTrechoIndice());
            item.setVoo(selecao.getOpcaoView());
            item.setFamilia(selecao.getFamiliaView());
            previa.getTrechosSelecionados().add(item);
        }
        previa.setMoeda(vazio(preco.getMoeda()) ? "BRL" : preco.getMoeda());
        previa.setTarifaOriginal(BigDecimal.ZERO);
        previa.setNovaTarifa(BigDecimal.ZERO);
        previa.setMulta(BigDecimal.ZERO);
        previa.setDiferencaTarifaria(BigDecimal.ZERO);
        previa.setDiferencaTaxas(BigDecimal.ZERO);
        previa.setTaxaServico(BigDecimal.ZERO);
        previa.setTotalEstimado(BigDecimal.ZERO);
        previa.setTotalSelecionado(BigDecimal.ZERO);
        previa.setCalculoCompleto(!regrasPendentes(simulacao));
        if (regrasPendentes(simulacao)) resultado.getRegras().addAll(regrasSnapshot(simulacao));

        boolean houveRateioOriginal = false;
        String resumoRegra = null;
        String familiaOriginal = familiasOriginais(reserva, indicesTrechos);
        Boolean familiaTarifariaAlterada = indicesTrechos.size() > 1
                ? familiaTarifariaAlterada(reserva, indicesTrechos, selecoes)
                : null;
        Map<Integer, List<BigDecimal>> taxasEmbarquePorTrecho =
                carregarTaxasEmbarquePorTrecho(reserva, passageirosSelecionados);
        Map<String, Integer> quantidadesPorTipo = contagensPassageiros(passageirosSelecionados);
        NormalizacaoPreco normalizacaoPreco = identificarNormalizacaoPreco(preco, passageirosSelecionados);
        Map<Integer, ValoresPassageiro> valoresOriginais = new HashMap<>();
        // Valida todos antes de consultar regras: nunca calcula com medias ou identidades ambiguas.
        for (Passageiro passageiro : passageirosSelecionados) {
            int indice = reserva.getPassageiros().indexOf(passageiro);
            ValoresPassageiro valores = valoresOriginaisPassageiro(reserva, passageiro, indice, indicesTrechos.size());
            if (valores.getTarifa() == null) throw new DadosTarifacaoException("PRECOS_ORIGINAIS_INCOMPLETOS");
            valoresOriginais.put(indice, valores);
        }
        for (Passageiro passageiro : passageirosSelecionados) {
            int indice = reserva.getPassageiros().indexOf(passageiro);
            ValoresPassageiro originais = valoresOriginais.get(indice);
            houveRateioOriginal = houveRateioOriginal || originais.isRateado();
            String tipoPassageiro = tipoPassageiro(passageiro);
            normalizacaoPreco.proximoPassageiro(tipoPassageiro);
            int quantidadeTipo = quantidadesPorTipo.getOrDefault(tipoPassageiro, 1);
            PrecoTipo novoPreco = precoTipo(preco, tipoPassageiro);
            BigDecimal novaTarifa = normalizacaoPreco.porPassageiro(
                    decimal(novoPreco == null ? null : novoPreco.getValorTarifa()),
                    quantidadeTipo, ComponentePreco.TARIFA);
            BigDecimal novaTaxaEmbarqueTrecho = novasTaxasPassageiro(
                    novoPreco, quantidadeTipo, normalizacaoPreco);
            BigDecimal novaTaxaEmbarque = indicesTrechos.size() > 1
                    ? novaTaxaEmbarqueTrecho
                    : novaTaxaEmbarqueComTrechos(
                            novaTaxaEmbarqueTrecho,
                            originais,
                            taxasEmbarquePorTrecho.get(indice),
                            simulacao.getTrechoIndice(),
                            reserva.getViagens() == null ? 0 : reserva.getViagens().size());
            // O valor enviado ao Manager representa somente o acréscimo de DU/taxas
            // de serviço. A tarifa original já pode conter DU, RC e RAV.
            BigDecimal taxaServicoNova = novaTaxaServicoPassageiro(
                    novoPreco, quantidadeTipo, normalizacaoPreco);
            BigDecimal taxaServicoOriginal = taxaServicoOriginal(originais);
            BigDecimal diferencaTarifariaParaDu = diferencaTarifariaParaDu(
                    originais.getTarifa(), novaTarifa);
            BigDecimal diferencaTaxaServico = calcularDuRemarcacao(
                    diferencaTarifariaParaDu,
                    taxaServicoNova,
                    taxaServicoOriginal);

            BigDecimal tarifaNaoAlterada = originais.getTarifaIntegral().subtract(originais.getTarifa());
            BigDecimal taxaNaoAlterada = originais.getTaxaEmbarqueIntegral().subtract(zero(originais.getTaxaEmbarque()));
            RegraAereaAlteracaoConsultaRequest regraRequest = montarRequestRegra(
                    reserva,
                    trecho,
                    originais.getTarifaIntegral(),
                    originais.getTaxaEmbarqueIntegral(),
                    novaTarifa.add(tarifaNaoAlterada),
                    novaTaxaEmbarque.add(taxaNaoAlterada),
                    diferencaTaxaServico,
                    originais.getTotalIntegral(),
                    1,
                    indicesTrechos.size());
            regraRequest.setFamiliaTarifariaAlterada(familiaTarifariaAlterada);
            RegraAereaAlteracaoConsultaResponse regra = consultarRegra(regraRequest);
            resultado.getRegras().add(regra);
            RegraAereaAlteracaoConsultaResponse regraMinimo = falhaTecnicaRegra(regra)
                    ? regraSnapshot(simulacao) : regra;
            if (exigeTarifaIgualOuMaior(regraMinimo)
                    && !tarifaIgualOuMaior(originais.getTarifa(), novaTarifa)) {
                resultado.setMotivo(MENSAGEM_TARIFA_ABAIXO_MINIMO);
                return resultado;
            }
            RegraAereaAlteracaoCalculoResponse calculo = regra == null ? null : regra.getCalculo();
            boolean calculoIncompleto = calculo == null
                    || !Boolean.TRUE.equals(calculo.getCalculoCompleto());
            boolean regraPendente = falhaTecnicaRegra(regra);
            if (!regraPendente && (!regraPermite(regra) || calculoIncompleto)) {
                String nome = nomePassageiro(passageiro, indice < 0 ? 0 : indice);
                String motivo = calculoIncompleto
                        ? "Nao foi possivel obter todos os valores necessarios para calcular " + nome + "."
                        : regra == null || vazio(regra.getMensagem())
                                ? "Nao foi possivel homologar a regra para " + nome + "."
                                : regra.getMensagem();
                resultado.setMotivo(motivo);
                return resultado;
            }
            if (!regraPendente && !indicesTrechos.containsAll(resolverIndicesTrechosObrigatorios(
                    reserva, indicesTrechos.get(0), regra))) {
                resultado.setMotivo("A regra da companhia exige a remarcacao conjunta de outros trechos.");
                return resultado;
            }
            if (regraPendente) {
                // Mantem somente valores conhecidos. Multa e total nao podem ser inferidos sem a regra.
                previa.setCalculoCompleto(false);
                calculo = new RegraAereaAlteracaoCalculoResponse();
                calculo.setValorTarifaBase(originais.getTarifa());
                calculo.setValorNovaTarifa(novaTarifa);
                calculo.setValorTaxasBase(originais.getTaxaEmbarque());
                calculo.setValorNovasTaxas(novaTaxaEmbarque);
            }
            if (resultado.getRegraId() == null && regra.getRegra() != null) {
                resultado.setRegraId(regra.getRegra().getId());
            }
            resumoRegra = primeiro(resumoRegra, regra.getMensagem(), calculo.getResumo());

            RemarcacaoSimulacaoResponse.PreviaPassageiro item =
                    new RemarcacaoSimulacaoResponse.PreviaPassageiro();
            item.setIndice(indice);
            item.setIdentificador(identificadorPassageiro(passageiro, indice < 0 ? 0 : indice));
            item.setNome(nomePassageiro(passageiro, indice < 0 ? 0 : indice));
            item.setTipo(tipoPassageiro(passageiro));
            item.setFamiliaOriginal(familiaOriginal);
            item.setTarifaOriginal(ratearValoresOriginaisPorTrecho ? originais.getTarifa() : zero(calculo.getValorTarifaBase()));
            item.setNovaTarifa(ratearValoresOriginaisPorTrecho ? novaTarifa : zero(calculo.getValorNovaTarifa()));
            item.setTaxaEmbarqueOriginal(zero(calculo.getValorTaxasBase()));
            item.setNovaTaxaEmbarque(zero(calculo.getValorNovasTaxas()));
            item.setTaxaServicoOriginal(taxaServicoOriginal);
            item.setNovaTaxaServico(taxaServicoNova);
            item.setMulta(regraPendente ? null : zero(calculo.getValorMulta()));
            item.setMultaIsentaPorAntecedencia(regraPendente ? null : Boolean.TRUE.equals(calculo.getMultaIsentaPorAntecedencia()));
            item.setLimiteHorasIsencaoMulta(calculo.getLimiteHorasIsencaoMulta());
            item.setDiferencaTarifaria(regraPendente ? null : zero(calculo.getDiferencaTarifaria()));
            item.setDiferencaTaxaEmbarque(diferencaNaoNegativa(
                    calculo.getValorNovasTaxas(), calculo.getValorTaxasBase()));
            item.setTaxaDu(regraPendente ? null : zero(calculo.getTaxaServico()));
            item.setTotalEstimado(regraPendente ? null : zero(calculo.getTotalPrevisto()));
            item.setCalculoCompleto(!regraPendente);
            previa.getPassageiros().add(item);

            previa.setTarifaOriginal(somar(previa.getTarifaOriginal(), item.getTarifaOriginal()));
            previa.setNovaTarifa(somar(previa.getNovaTarifa(), item.getNovaTarifa()));
            previa.setMulta(somar(previa.getMulta(), item.getMulta()));
            previa.setDiferencaTarifaria(somar(
                    previa.getDiferencaTarifaria(), item.getDiferencaTarifaria()));
            previa.setDiferencaTaxas(somar(
                    previa.getDiferencaTaxas(), item.getDiferencaTaxaEmbarque()));
            previa.setTaxaServico(somar(previa.getTaxaServico(), item.getTaxaDu()));
            previa.setTotalEstimado(somar(previa.getTotalEstimado(), item.getTotalEstimado()));
        }

        previa.setTotalSelecionado(previa.getTotalEstimado());
        previa.setRegraResumo(resumoRegra);
        previa.setAviso(indicesTrechos.size() > 1
                ? "A regra da companhia foi aplicada conjuntamente aos "
                        + indicesTrechos.size() + " trechos selecionados. "
                        + "Esta e uma estimativa; valores e assentos dependem de validacao final."
                : houveRateioOriginal
                ? "Estimativa por passageiro com valores originais rateados entre os trechos. "
                        + "A companhia e o atendente devem validar valores e assentos antes da conclusao."
                : "Esta e uma estimativa por passageiro, nao uma alteracao concluida. "
                        + "Valores e assentos dependem de nova validacao pela companhia.");
        if (!previa.isCalculoCompleto()) {
            previa.setMulta(null);
            previa.setDiferencaTarifaria(null);
            previa.setTaxaServico(null);
            previa.setTotalEstimado(null);
            previa.setTotalSelecionado(null);
            previa.setRegraResumo(AVISO_REGRAS_PENDENTES);
            previa.setAviso("Multa e valor total a confirmar pela equipe. Nenhuma alteracao ou cobranca foi realizada.");
        }
        LocalDateTime validadeTarifa = LocalDateTime.now().plusMinutes(15);
        previa.setValidoAte(simulacao.getExpiraEm() != null && simulacao.getExpiraEm().isBefore(validadeTarifa)
                ? simulacao.getExpiraEm() : validadeTarifa);
        resultado.setPrevia(previa);
        resultado.setPermitido(true);
        return resultado;
    }

    private RemarcacaoSimulacaoResponse respostaCriterios(SimulacaoRemarcacao simulacao,
                                                           TrechoReserva trecho,
                                                           String mensagem) {
        RemarcacaoSimulacaoResponse response = respostaBase(simulacao,
                "Quando deseja viajar?", mensagem);
        response.setCriterios(montarCriterios(trecho, dataOriginal(trecho), "QUALQUER", false));
        if (!vazio(simulacao.getCriteriosJson())) {
            RemarcacaoRequest.Pesquisar criterios = ler(simulacao.getCriteriosJson(), RemarcacaoRequest.Pesquisar.class);
            if (criterios.getData() != null) {
                response.setCriterios(montarCriterios(trecho, criterios.getData(), criterios.getPeriodo(),
                        Boolean.TRUE.equals(criterios.getSomenteDireto())));
                response.setPreferenciasRestauradas(true);
            }
        }
        ajustarDataMinimaConjunta(response, simulacao);
        // Mantem no card os dados reais de cada voo do trecho original, inclusive conexoes.
        response.setTrechos(List.of(montarTrecho(trecho, simulacao.getTrechoIndice(), true)));
        return response;
    }

    private RemarcacaoSimulacaoResponse.Criterios montarCriterios(TrechoReserva trecho,
                                                                   LocalDate data,
                                                                   String periodo,
                                                                   boolean direto) {
        RemarcacaoSimulacaoResponse.Criterios criterios = new RemarcacaoSimulacaoResponse.Criterios();
        criterios.setOrigem(iata(trecho.getOrigem()));
        criterios.setDestino(iata(trecho.getDestino()));
        criterios.setCompanhia(companhiaTrecho(trecho));
        criterios.setDataMinima(LocalDate.now());
        criterios.setDataMaxima(LocalDate.now().plusDays(330));
        criterios.setDataSugerida(data.isBefore(LocalDate.now()) ? LocalDate.now() : data);
        criterios.setPeriodo(vazio(periodo) ? "QUALQUER" : periodo.toUpperCase(Locale.ROOT));
        criterios.setSomenteDireto(direto);
        criterios.setObservacao("A rota e a companhia sao mantidas conforme a reserva original.");
        return criterios;
    }

    private List<RemarcacaoSimulacaoResponse.Trecho> montarTrechos(Reserva reserva,
                                                                   List<Integer> indices,
                                                                   Integer selecionado) {
        List<RemarcacaoSimulacaoResponse.Trecho> resultado = new ArrayList<>();
        for (Integer indice : indices) {
            TrechoReserva item = trecho(reserva, indice);
            resultado.add(montarTrecho(item, indice, indice.equals(selecionado)));
        }
        return resultado;
    }

    private RemarcacaoSimulacaoResponse.Trecho montarTrecho(
            TrechoReserva item,
            Integer indice,
            boolean selecionado) {
        if (item == null || item.getVoos() == null || item.getVoos().isEmpty()) {
            throw regra(409, "O trecho original nao possui dados de voo.");
        }
        Voo primeiro = primeiroVoo(item);
        Voo ultimo = item.getVoos().get(item.getVoos().size() - 1);
        RemarcacaoSimulacaoResponse.Trecho dto = new RemarcacaoSimulacaoResponse.Trecho();
        dto.setIndice(indice);
        dto.setOrigem(iata(item.getOrigem()));
        dto.setDestino(iata(item.getDestino()));
        dto.setCompanhia(companhiaTrecho(item));
        dto.setDataPartida(formatarData(primeiro.getDataPartida()));
        dto.setHoraPartida(primeiro.getHoraPartida());
        dto.setDataChegada(formatarData(ultimo.getDataChegada()));
        dto.setHoraChegada(ultimo.getHoraChegada());
        dto.setNumeroVoos(numerosVoos(item));
        for (Voo voo : item.getVoos()) {
            dto.getVoos().add(montarVoo(voo, dto.getCompanhia()));
        }
        dto.setSelecionado(selecionado);
        return dto;
    }

    private String companhiaVoo(Voo voo, String fallback) {
        if (voo != null && voo.getCiaMandatoria() != null
                && !vazio(voo.getCiaMandatoria().getCodigoIata())) {
            return voo.getCiaMandatoria().getCodigoIata().toUpperCase(Locale.ROOT);
        }
        if (voo != null && voo.getCiaOperadora() != null
                && !vazio(voo.getCiaOperadora().getCodigoIata())) {
            return voo.getCiaOperadora().getCodigoIata().toUpperCase(Locale.ROOT);
        }
        return fallback;
    }

    private RemarcacaoSimulacaoResponse.Voo montarVoo(Voo voo, String companhiaFallback) {
        RemarcacaoSimulacaoResponse.Voo dto = new RemarcacaoSimulacaoResponse.Voo();
        dto.setCompanhia(companhiaVoo(voo, companhiaFallback));
        dto.setNumero(voo == null ? null : voo.getNumeroVoo());
        dto.setOrigem(voo == null ? null : iata(voo.getOrigem()));
        dto.setDestino(voo == null ? null : iata(voo.getDestino()));
        dto.setDataPartida(voo == null ? null : formatarData(voo.getDataPartida()));
        dto.setHoraPartida(voo == null ? null : voo.getHoraPartida());
        dto.setDataChegada(voo == null ? null : formatarData(voo.getDataChegada()));
        dto.setHoraChegada(voo == null ? null : voo.getHoraChegada());
        dto.setDuracao(voo == null ? null : voo.getDuracao());
        dto.setEquipamento(voo == null ? null : voo.getEquipamento());
        return dto;
    }

    private List<RemarcacaoSimulacaoResponse.OpcaoVoo> montarOpcoes(List<Trecho> opcoes) {
        List<RemarcacaoSimulacaoResponse.OpcaoVoo> resultado = new ArrayList<>();
        for (int i = 0; i < opcoes.size(); i++) resultado.add(montarOpcao(opcoes.get(i), i));
        return resultado;
    }

    private RemarcacaoSimulacaoResponse.OpcaoVoo montarOpcao(Trecho trecho, Integer indice) {
        Voo primeiro = trecho.getVoos().get(0);
        Voo ultimo = trecho.getVoos().get(trecho.getVoos().size() - 1);
        RemarcacaoSimulacaoResponse.OpcaoVoo dto = new RemarcacaoSimulacaoResponse.OpcaoVoo();
        dto.setIndice(indice);
        dto.setSistema(trecho.getSistema());
        dto.setCompanhia(companhiaTrecho(trecho));
        dto.setOrigem(iata(trecho.getOrigem()));
        dto.setDestino(iata(trecho.getDestino()));
        dto.setDataPartida(formatarData(primeiro.getDataPartida()));
        dto.setHoraPartida(primeiro.getHoraPartida());
        dto.setDataChegada(formatarData(ultimo.getDataChegada()));
        dto.setHoraChegada(ultimo.getHoraChegada());
        dto.setDuracao(primeiro(trecho.getTempoDeDuracao(), primeiro.getDuracao()));
        dto.setParadas(trecho.getNumeroParadas() == null ? Math.max(0, trecho.getVoos().size() - 1) : trecho.getNumeroParadas());
        dto.setNumerosVoos(numerosVoos(trecho));
        for (Voo voo : trecho.getVoos()) {
            dto.getVoos().add(montarVoo(voo, dto.getCompanhia()));
        }
        dto.setMenorValor(valorMenor(trecho));
        for (int i = 0; i < trecho.getFamilias().size(); i++) {
            dto.getFamilias().add(montarFamilia(trecho.getFamilias().get(i), i));
        }
        return dto;
    }

    private RemarcacaoSimulacaoResponse.Familia montarFamilia(FamiliaPreco familia, Integer indice) {
        RemarcacaoSimulacaoResponse.Familia dto = new RemarcacaoSimulacaoResponse.Familia();
        dto.setIndice(indice);
        dto.setNome(familia.getFamilia() == null ? primeiro(familia.getTipo(), "Tarifa")
                : primeiro(familia.getFamilia().getDescricaoFamilia(), familia.getFamilia().getCodgFamilia()));
        dto.setCabine(familia.getCabine());
        dto.setClasse(familia.getClasse());
        dto.setBagagem(descricaoBagagem(familia));
        dto.setValor(valorFamilia(familia));
        return dto;
    }

    private RemarcacaoSimulacaoResponse respostaBase(SimulacaoRemarcacao simulacao,
                                                      String titulo,
                                                      String mensagem) {
        RemarcacaoSimulacaoResponse response = new RemarcacaoSimulacaoResponse();
        response.setId(simulacao.getId());
        response.setVersao(simulacao.getVersao());
        String labelVoltar = labelVoltar(simulacao);
        response.setPermiteVoltar(labelVoltar != null);
        response.setLabelVoltar(labelVoltar);
        response.setConversaId(simulacao.getConversaId());
        response.setStatus(simulacao.getStatus());
        response.setLocalizador(simulacao.getLocalizador());
        response.setCompanhiaIata(simulacao.getCompanhiaIata());
        response.setTitulo(titulo);
        response.setMensagem(mensagem);
        response.setMotivoBloqueio(simulacao.getMotivoBloqueio());
        response.setAvisoRegras(regrasPendentes(simulacao) ? AVISO_REGRAS_PENDENTES : null);
        response.setExpiraEm(simulacao.getExpiraEm());
        List<Integer> indices = indicesTrechosSimulacao(simulacao);
        response.setRemarcacaoConjunta(indices.size() > 1);
        response.setRemarcacaoConjuntaObrigatoria(indices.size() > 1
                && regrasSnapshot(simulacao).stream().anyMatch(item -> item.getRegra() != null
                        && Boolean.TRUE.equals(item.getRegra().getExigeRemarcacaoConjunta())));
        response.setQuantidadeTrechos(indices.size());
        int ordemAtual = indices.indexOf(simulacao.getTrechoIndice());
        response.setOrdemTrechoAtual(ordemAtual < 0 ? null : ordemAtual + 1);
        SelecaoPersistida selecao = selecaoPersistida(simulacao);
        for (Integer indice : indices) {
            selecao.getTrechos().stream().filter(item -> indice.equals(item.getTrechoIndice()))
                    .findFirst().ifPresent(item -> {
                        RemarcacaoSimulacaoResponse.TrechoSelecionado selecionado =
                                new RemarcacaoSimulacaoResponse.TrechoSelecionado();
                        selecionado.setTrechoIndice(indice);
                        selecionado.setVoo(item.getOpcaoView());
                        selecionado.setFamilia(item.getFamiliaView());
                        response.getTrechosSelecionados().add(selecionado);
                    });
        }
        return response;
    }

    private RemarcacaoSimulacaoResponse.Previa validarPreviaDisponivel(
            SimulacaoRemarcacao simulacao) {
        if (simulacao == null || !PREVIA_DISPONIVEL.equals(simulacao.getStatus())) {
            throw regra(409, "A previa nao esta disponivel para esta acao.");
        }
        if (vazio(simulacao.getCalculoJson())) {
            throw regra(409, "A previa nao possui valores calculados.");
        }
        RemarcacaoSimulacaoResponse.Previa previa =
                ler(simulacao.getCalculoJson(), RemarcacaoSimulacaoResponse.Previa.class);
        if (previa.getValidoAte() == null || !previa.getValidoAte().isAfter(LocalDateTime.now())) {
            throw regra(409,
                    "A previa de valores expirou. Refaca a pesquisa antes de continuar.");
        }
        return previa;
    }

    private void preencherPagamento(
            RemarcacaoSimulacaoResponse response,
            SimulacaoRemarcacao simulacao,
            RemarcacaoSimulacaoResponse.Previa previa,
            boolean consultarFatura) {
        boolean exige = exigeFormaPagamento(previa);
        response.setExigeFormaPagamento(exige);
        response.setFormaPagamentoSelecionada(formaSelecionada(simulacao));
        if (exige && consultarFatura) {
            response.setFormasPagamento(montarFormasPagamento(simulacao, totalPrevia(previa)));
        }
        response.setPermiteEncaminhar((!exige || possuiPreferenciaPagamento(simulacao))
                && chatService.departamentoRemarcacaoDisponivel(simulacao.getConversaId()));
    }

    private void preencherTrechoOriginal(
            RemarcacaoSimulacaoResponse response,
            SimulacaoRemarcacao simulacao) {
        if (response == null || simulacao == null || vazio(simulacao.getTrechoOriginalJson())) {
            return;
        }
        try {
            if (!vazio(simulacao.getTrechosOriginaisJson())) {
                List<TrechoReserva> originais = mapper.readValue(
                        simulacao.getTrechosOriginaisJson(),
                        new TypeReference<List<TrechoReserva>>() { });
                List<Integer> indices = indicesTrechosSimulacao(simulacao);
                List<RemarcacaoSimulacaoResponse.Trecho> trechos = new ArrayList<>();
                for (int i = 0; i < originais.size(); i++) {
                    Integer indice = i < indices.size() ? indices.get(i) : i;
                    trechos.add(montarTrecho(originais.get(i), indice, true));
                }
                response.setTrechos(trechos);
                return;
            }
            TrechoReserva original = ler(simulacao.getTrechoOriginalJson(), TrechoReserva.class);
            response.setTrechos(List.of(
                    montarTrecho(original, simulacao.getTrechoIndice(), true)));
        } catch (Exception ex) {
            LOG.log(Level.WARNING,
                    "Nao foi possivel reconstruir o trecho original no handoff da simulacao "
                            + simulacao.getId() + ". O encaminhamento sera mantido.",
                    ex);
        }
    }

    private void preencherPassageirosSelecionados(
            RemarcacaoSimulacaoResponse response,
            SimulacaoRemarcacao simulacao) {
        if (response == null || simulacao == null) {
            return;
        }
        PassageirosPersistidos persistidos = selecaoPassageiros(simulacao);
        List<RemarcacaoSimulacaoResponse.Passageiro> passageiros = persistidos.getPassageiros();
        if (passageiros == null || passageiros.isEmpty()) {
            return;
        }
        marcarPassageirosSelecionados(passageiros, persistidos.getIndices());
        response.setPassageiros(passageiros);
        response.setPermiteSelecionarTodos(permiteSelecionarTodos(passageiros));
    }

    private List<RemarcacaoSimulacaoResponse.FormaPagamento> montarFormasPagamento(
            SimulacaoRemarcacao simulacao,
            BigDecimal total) {
        List<RemarcacaoSimulacaoResponse.FormaPagamento> formas = new ArrayList<>();
        formas.add(avaliarFatura(simulacao, total));

        RemarcacaoSimulacaoResponse.FormaPagamento cartao =
                novaFormaPagamento(PAGAMENTO_CARTAO, "CARTAO", "Cartao");
        cartao.setDisponivel(true);
        cartao.setStatus(FORMA_DISPONIVEL);
        cartao.setMensagem("Pagamento orientado pelo atendente.");
        formas.add(cartao);
        return formas;
    }

    private RemarcacaoSimulacaoResponse.FormaPagamento avaliarFatura(
            SimulacaoRemarcacao simulacao,
            BigDecimal total) {
        RemarcacaoSimulacaoResponse.FormaPagamento fatura =
                novaFormaPagamento(PAGAMENTO_FATURA, "FATURA", "Faturado");
        String codgErp;
        try {
            SessaoChatResponse sessao = montarSessao(simulacao);
            codgErp = sessao == null || sessao.getAgencia() == null
                    ? null : sessao.getAgencia().getCodgSistemaBackoffice();
        } catch (Exception ex) {
            LOG.log(Level.WARNING,
                    "Nao foi possivel carregar a agencia para validar a fatura da simulacao "
                            + simulacao.getId(), ex);
            return faturaSujeitaValidacao(fatura);
        }
        if (vazio(codgErp)) {
            return faturaSujeitaValidacao(fatura);
        }

        try {
            LimiteCreditoRQ request = new LimiteCreditoRQ(codgErp);
            StatusResponse status = limitesService.checkLimiteApi(request);
            if (status == null || (status.getStatusCode() != 0 && status.getStatusCode() != 200)) {
                return faturaSujeitaValidacao(fatura);
            }

            Disponibilidade disponibilidade = limitesService.consultaLimiteApi(request);
            if (disponibilidade == null
                    || !Boolean.TRUE.equals(disponibilidade.getConsultaConfirmada())
                    || disponibilidade.getLimiteCredito() == null) {
                return faturaSujeitaValidacao(fatura);
            }

            List<LimiteCredito> limitesFaturados = disponibilidade.getLimiteCredito().stream()
                    .filter(java.util.Objects::nonNull)
                    .filter(item -> TipoLimite.FATURADO.equals(item.getTipoLimite()))
                    .collect(Collectors.toList());
            if (limitesFaturados.isEmpty()) {
                fatura.setDisponivel(false);
                fatura.setStatus(FORMA_INDISPONIVEL);
                fatura.setMensagem("Sem limite faturado disponivel.");
                return fatura;
            }

            List<BigDecimal> valores = limitesFaturados.stream()
                    .map(LimiteCredito::getTotalDisponivel)
                    .map(this::valorMonetario)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toList());
            if (valores.isEmpty()) {
                return faturaSujeitaValidacao(fatura);
            }
            BigDecimal disponivel = valores.stream().max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
            if (disponivel.compareTo(zero(total)) >= 0) {
                fatura.setDisponivel(true);
                fatura.setStatus(FORMA_DISPONIVEL);
                fatura.setMensagem("Limite disponivel para o valor.");
            } else {
                fatura.setDisponivel(false);
                fatura.setStatus(FORMA_INDISPONIVEL);
                fatura.setMensagem("Limite insuficiente para o valor.");
            }
            return fatura;
        } catch (Exception ex) {
            LOG.log(Level.WARNING,
                    "Nao foi possivel confirmar o limite faturado da simulacao " + simulacao.getId(),
                    ex);
            return faturaSujeitaValidacao(fatura);
        }
    }

    private RemarcacaoSimulacaoResponse.FormaPagamento faturaSujeitaValidacao(
            RemarcacaoSimulacaoResponse.FormaPagamento fatura) {
        fatura.setDisponivel(true);
        fatura.setStatus(FORMA_SUJEITA_VALIDACAO);
        fatura.setMensagem("Sujeito a validacao do atendente.");
        return fatura;
    }

    private RemarcacaoSimulacaoResponse.FormaPagamento novaFormaPagamento(
            int codigo,
            String chave,
            String descricao) {
        RemarcacaoSimulacaoResponse.FormaPagamento forma =
                new RemarcacaoSimulacaoResponse.FormaPagamento();
        forma.setCodigo(codigo);
        forma.setChave(chave);
        forma.setDescricao(descricao);
        return forma;
    }

    private RemarcacaoSimulacaoResponse.FormaPagamento formaSelecionada(
            SimulacaoRemarcacao simulacao) {
        if (!possuiPreferenciaPagamento(simulacao)) {
            return null;
        }
        int codigo = simulacao.getFormaPagamentoCodigo();
        RemarcacaoSimulacaoResponse.FormaPagamento forma = novaFormaPagamento(
                codigo,
                codigo == PAGAMENTO_FATURA ? "FATURA" : "CARTAO",
                primeiro(simulacao.getFormaPagamentoDescricao(),
                        codigo == PAGAMENTO_FATURA ? "Faturado" : "Cartao"));
        forma.setDisponivel(true);
        forma.setStatus(simulacao.getPagamentoStatus());
        forma.setMensagem(PAGAMENTO_PREFERENCIA_SUJEITA_VALIDACAO.equals(simulacao.getPagamentoStatus())
                ? "Sujeito a validacao do atendente."
                : "Registrado para confirmacao do atendente.");
        forma.setSelecionadaEm(simulacao.getPagamentoSelecionadoEm());
        return forma;
    }

    private boolean possuiPreferenciaPagamento(SimulacaoRemarcacao simulacao) {
        if (simulacao == null
                || vazio(simulacao.getPagamentoStatus())
                || !simulacao.getPagamentoStatus().startsWith(PAGAMENTO_PREFERENCIA_REGISTRADA)) {
            return false;
        }
        return Integer.valueOf(PAGAMENTO_FATURA).equals(simulacao.getFormaPagamentoCodigo())
                || Integer.valueOf(PAGAMENTO_CARTAO).equals(simulacao.getFormaPagamentoCodigo());
    }

    private void limparPreferenciaPagamento(SimulacaoRemarcacao simulacao) {
        simulacao.setFormaPagamentoCodigo(null);
        simulacao.setFormaPagamentoDescricao(null);
        simulacao.setPagamentoStatus(null);
        simulacao.setPagamentoSelecionadoEm(null);
    }

    private boolean exigeFormaPagamento(RemarcacaoSimulacaoResponse.Previa previa) {
        return previa != null && previa.isCalculoCompleto() && totalPrevia(previa).compareTo(BigDecimal.ZERO) > 0;
    }

    private BigDecimal totalPrevia(RemarcacaoSimulacaoResponse.Previa previa) {
        if (previa == null) {
            return BigDecimal.ZERO;
        }
        return zero(previa.getTotalSelecionado() == null
                ? previa.getTotalEstimado() : previa.getTotalSelecionado());
    }

    private BigDecimal valorMonetario(String valor) {
        if (vazio(valor)) {
            return null;
        }
        String normalizado = valor.trim()
                .replace("R$", "")
                .replace("\u00A0", "")
                .replace(" ", "");
        if (normalizado.contains(",")) {
            normalizado = normalizado.replace(".", "").replace(",", ".");
        }
        try {
            return new BigDecimal(normalizado).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void adicionarTagRemarcacao(SimulacaoRemarcacao simulacao, Integer codgUsuario) {
        try {
            AdicionarTagConversaRequest request = new AdicionarTagConversaRequest();
            request.setConversaId(simulacao.getConversaId());
            request.setCodgUsuario(codgUsuario);
            request.setNome("Remarca\u00e7\u00e3o a\u00e9rea");
            request.setCorHex("#FF6B00");
            request.setGestor(false);
            chatService.adicionarTagConversa(request);
        } catch (Exception ex) {
            LOG.log(Level.WARNING,
                    "Handoff concluido, mas nao foi possivel adicionar a tag de remarcacao a conversa "
                            + simulacao.getConversaId(), ex);
            try {
                registrarEvento(simulacao, "REMARCACAO_TAG_NAO_APLICADA",
                        "Nao foi possivel adicionar a tag Remarcacao aerea; o encaminhamento foi mantido.",
                        null);
            } catch (Exception eventoEx) {
                LOG.log(Level.WARNING,
                        "Nao foi possivel registrar a falha ao adicionar a tag de remarcacao.",
                        eventoEx);
            }
        }
    }

    private void registrarEventoNaoBloqueante(
            SimulacaoRemarcacao simulacao,
            String tipo,
            String descricao,
            String dadosJson) {
        try {
            registrarEvento(simulacao, tipo, descricao, dadosJson);
        } catch (Exception ex) {
            LOG.log(Level.WARNING,
                    "Handoff concluido, mas nao foi possivel registrar o evento " + tipo
                            + " da simulacao " + simulacao.getId() + ".",
                    ex);
        }
    }

    private void registrarCard(SimulacaoRemarcacao simulacao, RemarcacaoSimulacaoResponse response) {
        Map<String, Object> conteudo = new LinkedHashMap<>();
        conteudo.put("schema", SCHEMA);
        conteudo.put("remarcacao", response);
        chatService.registrarMensagemBot(simulacao.getConversaId(), response.getMensagem(), json(conteudo));
    }

    private void registrarEvento(SimulacaoRemarcacao simulacao,
                                  String tipo,
                                  String descricao,
                                  String dadosJson) {
        ConversaEvento evento = new ConversaEvento();
        evento.setConversaId(simulacao.getConversaId());
        evento.setTipoEvento(tipo);
        evento.setCodgUsuario(simulacao.getCodgUsuario());
        evento.setDescricao(descricao);
        evento.setDadosJson(dadosJson);
        manager.post("chat-confianca/persistencia/conversa-eventos", evento, ConversaEvento.class);
    }

    private SimulacaoRemarcacao salvar(SimulacaoRemarcacao simulacao) {
        return manager.post("chat-confianca/persistencia/simulacoes-remarcacao", simulacao, SimulacaoRemarcacao.class);
    }

    private SimulacaoRemarcacao buscarValidar(Long id, Integer codgUsuario) {
        return buscarValidar(id, codgUsuario, true);
    }

    private SimulacaoRemarcacao buscarValidarParaConsulta(Long id, Integer codgUsuario) {
        return buscarValidar(id, codgUsuario, false);
    }

    private SimulacaoRemarcacao buscarValidar(Long id, Integer codgUsuario, boolean mutacao) {
        if (id == null || codgUsuario == null) throw regra(400, "Informe a simulacao e o usuario.");
        SimulacaoRemarcacao simulacao = manager.get(
                "chat-confianca/persistencia/simulacoes-remarcacao/" + id, SimulacaoRemarcacao.class);
        if (simulacao == null) throw regra(404, "Simulacao nao encontrada.");
        if (!codgUsuario.equals(simulacao.getCodgUsuario())) throw regra(403, "Usuario nao pertence a simulacao.");
        Conversa conversa = validarConversaSolicitante(simulacao.getConversaId(), codgUsuario);
        if (mutacao || !STATUS_FINAIS_CONSULTAVEIS.contains(simulacao.getStatus())) {
            validarConversaConfiaAtiva(conversa);
            validarSessaoConversa(conversa, codgUsuario);
            if (!java.util.Objects.equals(conversa.getCodgAgencia(), simulacao.getCodgAgencia())) {
                throw regra(409, "A agencia da simulacao nao corresponde mais a agencia da conversa.");
            }
        }
        if (EXPIRADO.equals(simulacao.getStatus())
                || (simulacao.getExpiraEm() != null && simulacao.getExpiraEm().isBefore(LocalDateTime.now()))) {
            throw regra(409, "A simulacao expirou. Inicie uma nova pesquisa para obter valores atuais.");
        }
        return simulacao;
    }

    private Conversa validarConversaSolicitante(Long conversaId, Integer codgUsuario) {
        if (conversaId == null || codgUsuario == null) {
            throw regra(400, "Informe a conversa e o usuario.");
        }
        Conversa conversa = chatService.buscarConversa(conversaId, codgUsuario, false);
        if (conversa == null) throw regra(404, "Conversa nao encontrada.");
        if (!codgUsuario.equals(conversa.getSolicitanteCodgUsuario())) {
            throw regra(403, "Usuario nao e o solicitante da conversa.");
        }
        return conversa;
    }

    private void validarConversaConfiaAtiva(Conversa conversa) {
        boolean statusAtivo = conversa != null
                && (conversa.getStatus() == StatusConversa.NOVA
                || conversa.getStatus() == StatusConversa.AGUARDANDO_SOLICITANTE);
        if (!statusAtivo || conversa.getAtendenteResponsavelCodgUsuario() != null
                || !metadadosOrigemConfia(conversa.getMetadadosJson())) {
            throw regra(409,
                    "A simulacao de remarcacao somente pode continuar em uma conversa ativa com a ConfIA.");
        }
    }

    private boolean metadadosOrigemConfia(String metadadosJson) {
        if (vazio(metadadosJson)) {
            return false;
        }
        try {
            JsonNode metadados = mapper.readTree(metadadosJson);
            JsonNode origem = metadados == null ? null : metadados.get("origem");
            return origem != null && origem.isTextual()
                    && "CONFIA".equalsIgnoreCase(origem.asText().trim());
        } catch (JsonProcessingException exception) {
            return false;
        }
    }

    private SessaoChatResponse validarSessaoConversa(Conversa conversa, Integer codgUsuario) {
        if (conversa == null || conversa.getCodgAgencia() == null) {
            throw regra(409, "A conversa nao possui agencia vinculada.");
        }
        SessaoChatResponse sessao = chatService.montarSessao(codgUsuario, conversa.getCodgAgencia());
        Integer agenciaSessao = sessao == null || sessao.getAgencia() == null
                ? null : sessao.getAgencia().getCodgAgencia();
        if (!conversa.getCodgAgencia().equals(agenciaSessao)) {
            throw regra(403, "Usuario nao pertence a agencia da conversa.");
        }
        return sessao;
    }

    private SessaoChatResponse montarSessao(SimulacaoRemarcacao simulacao) {
        return chatService.montarSessao(simulacao.getCodgUsuario(), simulacao.getCodgAgencia());
    }

    private TrechoReserva trecho(Reserva reserva, Integer indice) {
        return item(reserva == null ? null : reserva.getViagens(), indice, "Trecho nao encontrado na reserva atual.");
    }

    private <T> T item(List<T> lista, Integer indice, String mensagem) {
        if (lista == null || indice == null || indice < 0 || indice >= lista.size() || lista.get(indice) == null) {
            throw regra(400, mensagem);
        }
        return lista.get(indice);
    }

    private boolean regraPermite(RegraAereaAlteracaoConsultaResponse response) {
        return response != null && response.getRegra() != null
                && Boolean.TRUE.equals(response.getRegra().getPermiteAlteracao())
                && response.getStatus() != null && response.getStatus().startsWith("PERMITIDA");
    }

    private RegraAereaAlteracaoConsultaResponse regraSnapshot(SimulacaoRemarcacao simulacao) {
        List<RegraAereaAlteracaoConsultaResponse> regras = regrasSnapshot(simulacao);
        return regras.stream().filter(item -> !falhaTecnicaRegra(item)).findFirst().orElse(null);
    }

    private List<RegraAereaAlteracaoConsultaResponse> regrasSnapshot(SimulacaoRemarcacao simulacao) {
        if (simulacao == null || vazio(simulacao.getRegraSnapshotJson())) return List.of();
        try {
            JsonNode root = mapper.readTree(simulacao.getRegraSnapshotJson());
            if (root.isArray()) {
                return mapper.convertValue(root,
                        new TypeReference<List<RegraAereaAlteracaoConsultaResponse>>() { });
            }
            return List.of(mapper.treeToValue(root, RegraAereaAlteracaoConsultaResponse.class));
        } catch (JsonProcessingException | IllegalArgumentException ex) {
            throw regra(500, "As regras salvas na simulacao estao invalidas.");
        }
    }

    private boolean regrasCompativeis(RegraAereaAlteracaoConsultaResponse primeira,
                                      RegraAereaAlteracaoConsultaResponse segunda) {
        return regraPermite(primeira) && regraPermite(segunda)
                && primeira.getRegra().getId() != null
                && primeira.getRegra().getId().equals(segunda.getRegra().getId());
    }

    private boolean exigeTarifaIgualOuMaior(RegraAereaAlteracaoConsultaResponse response) {
        return response != null && response.getRegra() != null
                && NOVO_VALOR_MINIMO_IGUAL_OU_MAIOR.equalsIgnoreCase(
                        response.getRegra().getNovoValorMinimo() == null
                                ? null : response.getRegra().getNovoValorMinimo().trim());
    }

    private boolean tarifaIgualOuMaior(BigDecimal tarifaOriginal, BigDecimal novaTarifa) {
        return tarifaOriginal != null && novaTarifa != null
                && novaTarifa.setScale(2, RoundingMode.HALF_UP)
                        .compareTo(tarifaOriginal.setScale(2, RoundingMode.HALF_UP)) >= 0;
    }

    private boolean possuiBilhetes(Reserva reserva) {
        return reserva.getPassageiros() != null && reserva.getPassageiros().stream()
                .filter(java.util.Objects::nonNull)
                .anyMatch(p -> p.getBilhetes() != null && !p.getBilhetes().isEmpty());
    }

    private Map<String, Integer> contagensPassageiros(List<Passageiro> passageiros) {
        Map<String, Integer> resultado = new LinkedHashMap<>();
        resultado.put("ADT", 0);
        resultado.put("CHD", 0);
        resultado.put("INF", 0);
        if (passageiros != null) {
            for (Passageiro passageiro : passageiros) {
                String tipo = tipoPassageiro(passageiro);
                resultado.put(tipo, resultado.getOrDefault(tipo, 0) + 1);
            }
        }
        if (resultado.values().stream().mapToInt(Integer::intValue).sum() == 0) resultado.put("ADT", 1);
        return resultado;
    }

    private List<Integer> resolverIndicesTrechosObrigatorios(
            Reserva reserva,
            Integer indiceSelecionado,
            RegraAereaAlteracaoConsultaResponse regra) {
        if (regra == null || regra.getRegra() == null
                || !Boolean.TRUE.equals(regra.getRegra().getExigeRemarcacaoConjunta())) {
            return List.of(indiceSelecionado);
        }
        TrechoReserva selecionado = trecho(reserva, indiceSelecionado);
        String companhia = companhiaCanonica(companhiaTrecho(selecionado));
        if (vazio(companhia)) {
            return List.of(indiceSelecionado);
        }
        List<Integer> elegiveis = indicesTrechosElegiveis(reserva);
        List<Integer> resultado = elegiveis.stream()
                .filter(indice -> companhia.equals(companhiaCanonica(
                        companhiaTrecho(trecho(reserva, indice)))))
                .sorted()
                .collect(Collectors.toList());
        if (!resultado.contains(indiceSelecionado)) {
            resultado.add(indiceSelecionado);
            Collections.sort(resultado);
        }
        return resultado.isEmpty() ? List.of(indiceSelecionado) : resultado;
    }

    private void preencherSelecaoIdaVolta(RemarcacaoSimulacaoResponse response,
                                          Reserva reserva, List<Integer> elegiveis) {
        List<Integer> indices = indicesIdaVolta(reserva, elegiveis);
        response.setIndicesTrechosIdaVolta(indices);
        response.setPermiteSelecionarIdaVolta(indices.size() == 2);
    }

    /** Apenas o par inverso, elegivel e com cronologia conhecida pode ser escolhido junto. */
    private List<Integer> indicesIdaVolta(Reserva reserva, List<Integer> elegiveis) {
        if (reserva == null || reserva.getViagens() == null || reserva.getViagens().size() != 2
                || elegiveis == null || elegiveis.size() != 2) return List.of();
        TrechoReserva primeiro = trecho(reserva, elegiveis.get(0));
        TrechoReserva segundo = trecho(reserva, elegiveis.get(1));
        if (!companhiasEquivalentes(companhiaTrecho(primeiro), companhiaTrecho(segundo))
                || vazio(iata(primeiro.getOrigem())) || vazio(iata(primeiro.getDestino()))
                || !iata(primeiro.getOrigem()).equals(iata(segundo.getDestino()))
                || !iata(primeiro.getDestino()).equals(iata(segundo.getOrigem()))) return List.of();
        LocalDateTime primeiraPartida = limiteTrecho(primeiro.getVoos(), true);
        LocalDateTime primeiraChegada = limiteTrecho(primeiro.getVoos(), false);
        LocalDateTime segundaPartida = limiteTrecho(segundo.getVoos(), true);
        LocalDateTime segundaChegada = limiteTrecho(segundo.getVoos(), false);
        if (primeiraPartida == null || primeiraChegada == null || segundaPartida == null
                || segundaChegada == null) return List.of();
        // Cada comparacao ocorre no mesmo aeroporto; horarios de cidades distintas
        // podem usar fusos diferentes e nao determinam a duracao do voo.
        boolean primeiroAntes = segundaPartida.isAfter(primeiraChegada);
        boolean segundoAntes = primeiraPartida.isAfter(segundaChegada);
        if (primeiroAntes && !segundoAntes) return List.copyOf(elegiveis);
        if (segundoAntes && !primeiroAntes) return List.of(elegiveis.get(1), elegiveis.get(0));
        return List.of();
    }

    private LocalDateTime limiteTrecho(List<Voo> voos, boolean partida) {
        if (voos == null || voos.isEmpty()) return null;
        Voo voo = voos.get(partida ? 0 : voos.size() - 1);
        if (voo == null) return null;
        Date data = partida ? voo.getDataPartida() : voo.getDataChegada();
        String hora = partida ? voo.getHoraPartida() : voo.getHoraChegada();
        if (data == null || vazio(hora)) return null;
        try {
            String digitos = hora.trim().replace(":", "");
            if (!digitos.matches("\\d{4}(\\d{2})?")) return null;
            LocalTime horario = LocalTime.of(Integer.parseInt(digitos.substring(0, 2)),
                    Integer.parseInt(digitos.substring(2, 4)),
                    digitos.length() == 6 ? Integer.parseInt(digitos.substring(4, 6)) : 0);
            return Instant.ofEpochMilli(data.getTime()).atZone(ZoneId.systemDefault())
                    .toLocalDate().atTime(horario);
        } catch (java.time.DateTimeException | NumberFormatException ex) {
            return null;
        }
    }

    private LocalDate dataMinimaTrechoAtual(SimulacaoRemarcacao simulacao) {
        LocalDate minima = LocalDate.now();
        List<Integer> indices = indicesTrechosSimulacao(simulacao);
        int ordem = indices.indexOf(simulacao.getTrechoIndice());
        if (ordem <= 0) return minima;
        for (SelecaoTrechoPersistida item : selecaoPersistida(simulacao).getTrechos()) {
            if (indices.get(ordem - 1).equals(item.getTrechoIndice()) && item.getOpcao() != null
                    && !vazio(simulacao.getOrigem())
                    && simulacao.getOrigem().equals(iata(item.getOpcao().getDestino()))) {
                LocalDateTime chegada = limiteTrecho(item.getOpcao().getVoos(), false);
                if (chegada != null && chegada.toLocalDate().isAfter(minima)) minima = chegada.toLocalDate();
            }
        }
        return minima;
    }

    private void ajustarDataMinimaConjunta(RemarcacaoSimulacaoResponse response,
                                           SimulacaoRemarcacao simulacao) {
        if (response.getCriterios() == null) return;
        LocalDate minima = dataMinimaTrechoAtual(simulacao);
        response.getCriterios().setDataMinima(minima);
        response.getCriterios().setDataMaxima(LocalDate.now().plusDays(330));
        if (response.getCriterios().getDataSugerida() == null
                || response.getCriterios().getDataSugerida().isBefore(minima)) {
            response.getCriterios().setDataSugerida(minima);
        }
    }

    private boolean cronologiaOpcaoCompativel(SimulacaoRemarcacao simulacao, Trecho opcao) {
        try {
            validarCronologiaSelecao(simulacao, selecaoPersistida(simulacao), opcao);
            return true;
        } catch (RegraDeNegocioException ex) {
            return false;
        }
    }

    private void validarCronologiaSelecao(SimulacaoRemarcacao simulacao,
                                          SelecaoPersistida selecao, Trecho opcao) {
        List<Integer> indices = indicesTrechosSimulacao(simulacao);
        if (indices.size() < 2) return;
        LocalDateTime partida = opcao == null ? null : limiteTrecho(opcao.getVoos(), true);
        LocalDateTime chegada = opcao == null ? null : limiteTrecho(opcao.getVoos(), false);
        if (partida == null || chegada == null) {
            throw regra(409, "O voo nao retornou datas e horarios validos para a remarcacao de ida e volta.");
        }
        int ordem = indices.indexOf(simulacao.getTrechoIndice());
        if (ordem < 0) throw regra(409, "O trecho ativo nao pertence a remarcacao atual.");
        for (SelecaoTrechoPersistida item : selecao.getTrechos()) {
            int ordemSalva = indices.indexOf(item.getTrechoIndice());
            if (ordemSalva < 0 || ordemSalva == ordem || item.getOpcao() == null) continue;
            if (item.getOpcao() != null) {
                String anteriorDestino = ordemSalva < ordem
                        ? iata(item.getOpcao().getDestino()) : iata(opcao.getDestino());
                String proximaOrigem = ordemSalva < ordem
                        ? iata(opcao.getOrigem()) : iata(item.getOpcao().getOrigem());
                if (vazio(anteriorDestino) || !anteriorDestino.equals(proximaOrigem)) continue;
            }
            LocalDateTime limite = item.getOpcao() == null ? null
                    : limiteTrecho(item.getOpcao().getVoos(), ordemSalva > ordem);
            if (limite == null || (ordemSalva < ordem && !partida.isAfter(limite))
                    || (ordemSalva > ordem && !limite.isAfter(chegada))) {
                throw regra(409, "A volta deve partir depois da chegada do voo de ida selecionado.");
            }
        }
    }

    private List<Integer> indicesTrechosSimulacao(SimulacaoRemarcacao simulacao) {
        if (simulacao == null) {
            return new ArrayList<>();
        }
        if (!vazio(simulacao.getTrechosIndicesJson())) {
            try {
                return mapper.readValue(
                        simulacao.getTrechosIndicesJson(),
                        new TypeReference<List<Integer>>() { });
            } catch (JsonProcessingException ex) {
                throw regra(500, "Os trechos obrigatorios salvos na simulacao estao invalidos.");
            }
        }
        return simulacao.getTrechoIndice() == null
                ? new ArrayList<>() : new ArrayList<>(List.of(simulacao.getTrechoIndice()));
    }

    private SelecaoPersistida selecaoPersistida(SimulacaoRemarcacao simulacao) {
        if (simulacao == null || vazio(simulacao.getOfertaSelecionadaJson())) {
            return new SelecaoPersistida();
        }
        SelecaoPersistida selecao = ler(
                simulacao.getOfertaSelecionadaJson(), SelecaoPersistida.class);
        if (selecao.getTrechos() == null) {
            selecao.setTrechos(new ArrayList<>());
        }
        return selecao;
    }

    private SelecaoTrechoPersistida adicionarSelecaoTrecho(
            SelecaoPersistida selecao,
            Integer trechoIndice,
            Trecho opcao,
            FamiliaPreco familia,
            RemarcacaoSimulacaoResponse.OpcaoVoo opcaoView,
            RemarcacaoSimulacaoResponse.Familia familiaView) {
        if (selecao.getTrechos() == null) {
            selecao.setTrechos(new ArrayList<>());
        }
        selecao.getTrechos().removeIf(item -> java.util.Objects.equals(
                item.getTrechoIndice(), trechoIndice));
        SelecaoTrechoPersistida item = new SelecaoTrechoPersistida();
        item.setTrechoIndice(trechoIndice);
        item.setOpcao(opcao);
        item.setFamilia(familia);
        item.setOpcaoView(opcaoView);
        item.setFamiliaView(familiaView);
        selecao.getTrechos().add(item);
        if (selecao.getOpcao() == null) {
            selecao.setOpcao(opcaoView);
            selecao.setFamilia(familiaView);
        }
        return item;
    }

    private Integer proximoTrechoPendente(
            List<Integer> indicesObrigatorios,
            SelecaoPersistida selecao) {
        Set<Integer> selecionados = selecao.getTrechos().stream()
                .filter(item -> item.getOpcao() != null && item.getFamilia() != null)
                .map(SelecaoTrechoPersistida::getTrechoIndice)
                .collect(Collectors.toSet());
        return indicesObrigatorios.stream()
                .filter(indice -> !selecionados.contains(indice))
                .findFirst()
                .orElse(null);
    }

    private List<SelecaoTrechoPersistida> ordenarSelecoes(
            List<Integer> indicesObrigatorios,
            SelecaoPersistida selecao) {
        Map<Integer, SelecaoTrechoPersistida> porIndice = selecao.getTrechos().stream()
                .collect(Collectors.toMap(
                        SelecaoTrechoPersistida::getTrechoIndice,
                        item -> item,
                        (primeiro, segundo) -> segundo,
                        LinkedHashMap::new));
        List<SelecaoTrechoPersistida> resultado = new ArrayList<>();
        for (Integer indice : indicesObrigatorios) {
            SelecaoTrechoPersistida item = porIndice.get(indice);
            if (item == null || item.getOpcao() == null || item.getFamilia() == null) {
                throw regra(409, "Selecione todos os trechos obrigatorios antes de calcular a previa.");
            }
            resultado.add(item);
        }
        return resultado;
    }

    private void ativarTrecho(
            SimulacaoRemarcacao simulacao,
            TrechoReserva trecho,
            Integer indice) {
        simulacao.setTrechoIndice(indice);
        simulacao.setOrigem(iata(trecho.getOrigem()));
        simulacao.setDestino(iata(trecho.getDestino()));
        simulacao.setCompanhiaIata(companhiaTrecho(trecho));
        simulacao.setTrechoOriginalJson(json(trecho));
    }

    private BigDecimal valorTarifaOriginal(Reserva reserva) {
        ValorBase base = reserva.getValorReserva() == null ? null : reserva.getValorReserva().getValorBase();
        return ratear(decimal(base == null ? null : base.getTarifa()), reserva);
    }

    private BigDecimal valorTaxasOriginais(Reserva reserva) {
        ValorBase base = reserva.getValorReserva() == null ? null : reserva.getValorReserva().getValorBase();
        if (base == null) return BigDecimal.ZERO;
        BigDecimal taxas = zero(decimal(base.getTaxaEmbarque()))
                .add(zero(decimal(base.getTaxaDU())))
                .add(zero(decimal(base.getRAV())))
                .add(zero(decimal(base.getRC())))
                .add(zero(decimal(base.getTaxaAssento())));
        return ratear(taxas, reserva);
    }

    private BigDecimal ratear(BigDecimal valor, Reserva reserva) {
        if (valor == null) return null;
        if (!ratearValoresOriginaisPorTrecho) return valor;
        int trechos = reserva.getViagens() == null || reserva.getViagens().isEmpty() ? 1 : reserva.getViagens().size();
        return valor.divide(BigDecimal.valueOf(trechos), 2, RoundingMode.HALF_UP);
    }

    private boolean possuiTarifaParaTodos(Preco preco, List<Passageiro> passageiros) {
        if (preco == null || passageiros == null || passageiros.isEmpty()) return false;
        for (Passageiro passageiro : passageiros) {
            PrecoTipo tipo = precoTipo(preco, tipoPassageiro(passageiro));
            if (tipo == null || !tipo.isValorTarifaInformado() || tipo.getValorTarifa() == null) return false;
        }
        return true;
    }

    private PrecoTipo precoTipo(Preco preco, String tipo) {
        if (preco == null) return null;
        if ("INF".equals(tipo)) return preco.getPrecoBebe();
        if ("CHD".equals(tipo)) return preco.getPrecoCrianca();
        return preco.getPrecoAdulto();
    }

    /**
     * A tarifacao normalmente retorna os valores unitarios de cada tipo de
     * passageiro. Alguns fornecedores, porem, retornam o total do tipo (por
     * exemplo, R$ 400 para dois ADT de R$ 200). Identificamos esse caso pelos
     * totais informados na propria resposta antes de montar a previa.
     */
    private NormalizacaoPreco identificarNormalizacaoPreco(
            Preco preco,
            List<Passageiro> passageiros) {
        for (Map.Entry<String, Integer> entrada : contagensPassageiros(passageiros).entrySet()) {
            if (entrada.getValue() <= 0) continue;
            PrecoTipo tipo = precoTipo(preco, entrada.getKey());
            if (tipo == null || (tipo.getQuantidade() != null && !tipo.getQuantidade().equals(entrada.getValue()))) {
                throw new DadosTarifacaoException("PRECOS_INCONSISTENTES");
            }
            validarValoresPreco(tipo.getValorTarifa(), tipo.getValorTaxaEmbarque(), tipo.getValorTaxaCombustivel(),
                    tipo.getValorTaxaAssento(), tipo.getValorTaxaBagagem(), tipo.getValorTaxaMenorDesacompanhado(),
                    tipo.getValorTaxaServico(), tipo.getValorFee(), tipo.getValorRav());
        }
        validarValoresPreco(preco.getTotalTarifa(), preco.getTarifa(), preco.getTotalTaxaEmbarque(),
                preco.getTotalTaxaDeCombustivel(), preco.getTotalTaxaAssento(), preco.getTotalTaxaBagagem(),
                preco.getTotalTaxaMenorDesacompanhado(), preco.getTotalTaxaServico());
        return new NormalizacaoPreco(
                componenteAgrupado(preco, passageiros, ComponentePreco.TARIFA),
                componenteAgrupado(preco, passageiros, ComponentePreco.TAXA_EMBARQUE),
                componenteAgrupado(preco, passageiros, ComponentePreco.TAXA_COMBUSTIVEL),
                componenteAgrupado(preco, passageiros, ComponentePreco.TAXA_ASSENTO),
                componenteAgrupado(preco, passageiros, ComponentePreco.TAXA_BAGAGEM),
                componenteAgrupado(preco, passageiros, ComponentePreco.TAXA_MENOR),
                componenteAgrupado(preco, passageiros, ComponentePreco.TAXA_SERVICO));
    }

    private void validarValoresPreco(Double... valores) {
        for (Double valor : valores) {
            if (valor != null && (!Double.isFinite(valor) || valor < 0)) {
                throw new DadosTarifacaoException("PRECOS_INCONSISTENTES");
            }
        }
    }

    private boolean componenteAgrupado(
            Preco preco,
            List<Passageiro> passageiros,
            ComponentePreco componente) {
        BigDecimal totalInformado = totalComponente(preco, componente);

        Map<String, Integer> quantidades = contagensPassageiros(passageiros);
        BigDecimal totalPorTipo = BigDecimal.ZERO;
        BigDecimal totalPorPassageiro = BigDecimal.ZERO;
        for (Map.Entry<String, Integer> entrada : quantidades.entrySet()) {
            int quantidade = entrada.getValue() == null ? 0 : entrada.getValue();
            if (quantidade <= 0) continue;
            PrecoTipo precoTipo = precoTipo(preco, entrada.getKey());
            BigDecimal valor = valorComponente(precoTipo, componente);
            if (valor == null) continue;
            totalPorTipo = totalPorTipo.add(valor);
            totalPorPassageiro = totalPorPassageiro.add(
                    valor.multiply(BigDecimal.valueOf(quantidade)));
        }
        if (totalInformado == null) {
            if (totalPorTipo.compareTo(totalPorPassageiro) == 0) return false;
            throw new DadosTarifacaoException("PRECOS_INCONSISTENTES");
        }
        if (toleranciaTotal(totalInformado, totalPorPassageiro)) return false;
        if (toleranciaTotal(totalInformado, totalPorTipo)) return true;
        throw new DadosTarifacaoException("PRECOS_INCONSISTENTES");
    }

    private BigDecimal totalComponente(Preco preco, ComponentePreco componente) {
        if (preco == null) return null;
        switch (componente) {
            case TARIFA:
                return decimal(preco.getTotalTarifa() != null ? preco.getTotalTarifa() : preco.getTarifa());
            case TAXA_EMBARQUE:
                return decimal(preco.getTotalTaxaEmbarque());
            case TAXA_COMBUSTIVEL:
                return decimal(preco.getTotalTaxaDeCombustivel());
            case TAXA_ASSENTO:
                return decimal(preco.getTotalTaxaAssento());
            case TAXA_BAGAGEM:
                return decimal(preco.getTotalTaxaBagagem());
            case TAXA_MENOR:
                return decimal(preco.getTotalTaxaMenorDesacompanhado());
            case TAXA_SERVICO:
                return decimal(preco.getTotalTaxaServico());
            default:
                return null;
        }
    }

    private BigDecimal valorComponente(PrecoTipo preco, ComponentePreco componente) {
        if (preco == null) return null;
        switch (componente) {
            case TARIFA:
                return decimal(preco.getValorTarifa());
            case TAXA_EMBARQUE:
                return decimal(preco.getValorTaxaEmbarque());
            case TAXA_COMBUSTIVEL:
                return decimal(preco.getValorTaxaCombustivel());
            case TAXA_ASSENTO:
                return decimal(preco.getValorTaxaAssento());
            case TAXA_BAGAGEM:
                return decimal(preco.getValorTaxaBagagem());
            case TAXA_MENOR:
                return decimal(preco.getValorTaxaMenorDesacompanhado());
            case TAXA_SERVICO:
                return novaTaxaServicoPassageiro(preco);
            default:
                return null;
        }
    }

    private boolean toleranciaTotal(BigDecimal informado, BigDecimal calculado) {
        return informado.subtract(calculado).abs().compareTo(new BigDecimal("0.01")) <= 0;
    }

    private BigDecimal novasTaxasPassageiro(PrecoTipo preco) {
        if (preco == null) return null;
        return zero(decimal(preco.getValorTaxaEmbarque()))
                .add(zero(decimal(preco.getValorTaxaCombustivel())))
                .add(zero(decimal(preco.getValorTaxaAssento())))
                .add(zero(decimal(preco.getValorTaxaBagagem())))
                .add(zero(decimal(preco.getValorTaxaMenorDesacompanhado())));
    }

    private BigDecimal novasTaxasPassageiro(
            PrecoTipo preco,
            int quantidade,
            NormalizacaoPreco normalizacao) {
        if (preco == null) return null;
        return zero(normalizacao.porPassageiro(
                        decimal(preco.getValorTaxaEmbarque()), quantidade,
                        ComponentePreco.TAXA_EMBARQUE))
                .add(zero(normalizacao.porPassageiro(
                        decimal(preco.getValorTaxaCombustivel()), quantidade,
                        ComponentePreco.TAXA_COMBUSTIVEL)))
                .add(zero(normalizacao.porPassageiro(
                        decimal(preco.getValorTaxaAssento()), quantidade,
                        ComponentePreco.TAXA_ASSENTO)))
                .add(zero(normalizacao.porPassageiro(
                        decimal(preco.getValorTaxaBagagem()), quantidade,
                        ComponentePreco.TAXA_BAGAGEM)))
                .add(zero(normalizacao.porPassageiro(
                        decimal(preco.getValorTaxaMenorDesacompanhado()), quantidade,
                        ComponentePreco.TAXA_MENOR)));
    }

    private BigDecimal novaTaxaEmbarqueComTrechos(
            BigDecimal novaTaxaTrecho,
            ValoresPassageiro originais,
            List<BigDecimal> taxasPorTrecho,
            Integer trechoSelecionado,
            int quantidadeTrechos) {
        BigDecimal nova = zero(novaTaxaTrecho);
        if (quantidadeTrechos <= 1 || originais == null) {
            return nova;
        }
        if (ratearValoresOriginaisPorTrecho) {
            // Modo de teste: preserva o comportamento legado, sem recompor
            // os trechos a partir do valor integral da reserva.
            return nova;
        }

        BigDecimal originalTotal = zero(originais.getTaxaEmbarqueIntegral());
        if (originalTotal.signum() == 0) {
            originalTotal = zero(originais.getTaxaEmbarque());
        }

        BigDecimal originalTrecho = null;
        if (taxasPorTrecho != null
                && trechoSelecionado != null
                && trechoSelecionado >= 0
                && trechoSelecionado < taxasPorTrecho.size()) {
            originalTrecho = zero(taxasPorTrecho.get(trechoSelecionado));
        }

        // Reservas antigas podem nao possuir os valores separados por trecho.
        // Nesse caso, a melhor aproximacao disponivel e distribuir apenas a taxa
        // original para identificar o valor que permanece no trecho nao alterado.
        if (originalTrecho == null) {
            originalTrecho = originalTotal.divide(
                    BigDecimal.valueOf(quantidadeTrechos), 2, RoundingMode.HALF_UP);
        }

        BigDecimal originalNaoAlterado = originalTotal.subtract(originalTrecho);
        if (originalNaoAlterado.signum() < 0) {
            originalNaoAlterado = BigDecimal.ZERO;
        }
        return nova.add(originalNaoAlterado).setScale(2, RoundingMode.HALF_UP);
    }

    private Map<Integer, List<BigDecimal>> carregarTaxasEmbarquePorTrecho(
            Reserva reserva, List<Passageiro> passageirosSelecionados) {
        Map<Integer, List<BigDecimal>> resultado = new HashMap<>();
        if (reserva == null
                || vazio(reserva.getLocalizador())
                || reserva.getViagens() == null
                || reserva.getViagens().size() <= 1
                || reserva.getPassageiros() == null
                || reservaAereoApi == null) {
            return resultado;
        }

        try {
            ReservaAereo reservaDb = reservaAereoApi
                    .reservaAereoConsultaLocalizadorDb(reserva.getLocalizador());
            if (reservaDb == null || reservaDb.getPassageiros() == null) {
                return resultado;
            }

            int quantidadeTrechos = reserva.getViagens().size();
            for (Passageiro passageiro : passageirosSelecionados) {
                int indice = reserva.getPassageiros().indexOf(passageiro);
                com.confApi.db.confManager.passageiro.Passageiro passageiroDb =
                        localizarPassageiroDb(reservaDb, reserva, passageiro, indice);
                if (passageiroDb == null
                        || passageiroDb.getReservaValores() == null
                        || passageiroDb.getReservaValores().size() != quantidadeTrechos) {
                    continue;
                }

                List<BigDecimal> taxas = new ArrayList<>();
                for (ReservaValor valor : passageiroDb.getReservaValores()) {
                    taxas.add(decimal(valor == null ? null : valor.getValorTaxaEmbarque()));
                }
                resultado.put(indice, taxas);
            }
        } catch (DadosTarifacaoException ex) {
            throw ex;
        } catch (Exception ex) {
            LOG.log(Level.FINE,
                    "Nao foi possivel carregar taxas de embarque por trecho para a remarcacao.", ex);
        }
        return resultado;
    }

    private com.confApi.db.confManager.passageiro.Passageiro localizarPassageiroDb(
            ReservaAereo reservaDb,
            Reserva reserva,
            Passageiro passageiro,
            int indice) {
        return associarPassageiro(reserva, passageiro, indice, reservaDb.getPassageiros(),
                item -> item.getCpf(), item ->
                        (item.getNomePassageiro() == null ? "" : item.getNomePassageiro()) + " "
                                + (item.getSobrenomePassageiro() == null ? "" : item.getSobrenomePassageiro()),
                "TAXAS_ORIGINAIS_AMBIGUAS");
    }

    private BigDecimal novaTaxaServicoPassageiro(PrecoTipo preco) {
        if (preco == null) return BigDecimal.ZERO;
        return zero(decimal(preco.getValorTaxaServico()))
                .add(zero(decimal(preco.getValorFee())))
                .add(zero(decimal(preco.getValorRav())));
    }

    private BigDecimal novaTaxaServicoPassageiro(
            PrecoTipo preco,
            int quantidade,
            NormalizacaoPreco normalizacao) {
        return normalizacao == null
                ? novaTaxaServicoPassageiro(preco)
                : normalizacao.porPassageiro(
                        novaTaxaServicoPassageiro(preco), quantidade,
                        ComponentePreco.TAXA_SERVICO);
    }

    private BigDecimal diferencaTarifariaParaDu(BigDecimal tarifaOriginal, BigDecimal novaTarifa) {
        if (tarifaOriginal == null || novaTarifa == null) {
            return null;
        }
        BigDecimal diferenca = novaTarifa.subtract(tarifaOriginal);
        return diferenca.signum() < 0 ? BigDecimal.ZERO : diferenca.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal calcularDuRemarcacao(BigDecimal diferencaTarifaria,
                                            BigDecimal taxaServicoNova,
                                            BigDecimal taxaServicoOriginal) {
        if (diferencaTarifaria == null) {
            return diferencaNaoNegativa(taxaServicoNova, taxaServicoOriginal);
        }
        if (diferencaTarifaria.compareTo(LIMITE_DU_DIFERENCA_TARIFA) <= 0) {
            return DU_MINIMA_REMARCACAO;
        }
        return diferencaTarifaria.multiply(PERCENTUAL_DU_ACIMA_LIMITE)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal taxaServicoOriginal(ValoresPassageiro valores) {
        if (valores == null) return BigDecimal.ZERO;
        return zero(valores.getTaxaDu())
                .add(zero(valores.getTaxaRc()))
                .add(zero(valores.getRav()))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal diferencaNaoNegativa(BigDecimal novo, BigDecimal original) {
        BigDecimal diferenca = zero(novo).subtract(zero(original));
        return diferenca.signum() > 0
                ? diferenca.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
    }

    private ValoresPassageiro valoresOriginaisPassageiro(
            Reserva reserva,
            Passageiro passageiro,
            int indice) {
        return valoresOriginaisPassageiro(reserva, passageiro, indice, 1);
    }

    private ValoresPassageiro valoresOriginaisPassageiro(
            Reserva reserva, Passageiro passageiro, int indice, int trechosSelecionados) {
        ValoresPassageiro resultado = new ValoresPassageiro();
        ValorBase base = reserva.getValorReserva() == null
                ? null : reserva.getValorReserva().getValorBase();
        ValorPassageiro valorPassageiro = localizarValorPassageiro(reserva, base, passageiro, indice);
        if (valorPassageiro != null) {
            resultado.setTarifa(decimal(valorPassageiro.getTarifa()));
            resultado.setTaxaEmbarque(zero(decimal(valorPassageiro.getTaxaEmbarque())));
            resultado.setTaxaDu(decimal(valorPassageiro.getTaxaDU()));
            resultado.setTaxaRc(decimal(valorPassageiro.getRC()));
            resultado.setRav(decimal(valorPassageiro.getRAV()));
            resultado.setTotal(decimal(valorPassageiro.getTotal()));
        } else if (base != null && reserva.getPassageiros() != null && reserva.getPassageiros().size() == 1
                && (base.getValorPassageiroList() == null || base.getValorPassageiroList().isEmpty())) {
            // O total da reserva so identifica um passageiro quando ele e o unico.
            resultado.setTarifa(decimal(base.getTarifa()));
            resultado.setTaxaEmbarque(zero(decimal(base.getTaxaEmbarque())));
            resultado.setTaxaDu(decimal(base.getTaxaDU()));
            resultado.setTaxaRc(decimal(base.getRC()));
            resultado.setRav(decimal(base.getRAV()));
            resultado.setTotal(decimal(base.getTotal()));
        }
        if (resultado.getTotal() == null && resultado.getTarifa() != null) {
            resultado.setTotal(somar(resultado.getTarifa(), resultado.getTaxaEmbarque()));
        }
        resultado.setTarifaIntegral(resultado.getTarifa());
        resultado.setTaxaEmbarqueIntegral(zero(resultado.getTaxaEmbarque()));
        resultado.setTotalIntegral(resultado.getTotal());
        int trechos = reserva.getViagens() == null ? 1 : Math.max(1, reserva.getViagens().size());
        if (ratearValoresOriginaisPorTrecho && trechosSelecionados < trechos) {
            resultado.setTarifa(parcelaTrechos(resultado.getTarifa(), trechosSelecionados, trechos));
            resultado.setTaxaEmbarque(parcelaTrechos(resultado.getTaxaEmbarque(), trechosSelecionados, trechos));
            resultado.setTaxaDu(parcelaTrechos(resultado.getTaxaDu(), trechosSelecionados, trechos));
            resultado.setTaxaRc(parcelaTrechos(resultado.getTaxaRc(), trechosSelecionados, trechos));
            resultado.setRav(parcelaTrechos(resultado.getRav(), trechosSelecionados, trechos));
            resultado.setTotal(parcelaTrechos(resultado.getTotal(), trechosSelecionados, trechos));
            resultado.setRateado(true);
        }
        return resultado;
    }

    private BigDecimal parcelaTrechos(BigDecimal valor, int selecionados, int total) {
        return valor == null ? null : valor.multiply(BigDecimal.valueOf(selecionados))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private ValorPassageiro localizarValorPassageiro(
            Reserva reserva,
            ValorBase base,
            Passageiro passageiro,
            int indice) {
        if (base == null || base.getValorPassageiroList() == null
                || base.getValorPassageiroList().isEmpty()) {
            return null;
        }
        return associarPassageiro(reserva, passageiro, indice, base.getValorPassageiroList(),
                ValorPassageiro::getCpf, ValorPassageiro::getNomePassageiro, "PRECOS_ORIGINAIS_INCOMPLETOS");
    }

    private <T> T associarPassageiro(Reserva reserva, Passageiro passageiro, int indice, List<T> valores,
                                   java.util.function.Function<T, String> documento,
                                   java.util.function.Function<T, String> nomeValor, String codigoAmbiguidade) {
        String cpf = somenteDigitos(passageiro == null ? null : passageiro.getCpf());
        String nome = normalizar(nomePassageiro(passageiro, Math.max(0, indice)));
        List<T> porCpf = valores.stream().filter(java.util.Objects::nonNull)
                .filter(item -> !vazio(cpf) && cpf.equals(somenteDigitos(documento.apply(item)))).toList();
        long passageirosComCpf = reserva.getPassageiros().stream().filter(java.util.Objects::nonNull)
                .filter(item -> !vazio(cpf) && cpf.equals(somenteDigitos(item.getCpf()))).count();
        if (porCpf.size() == 1 && passageirosComCpf == 1) return porCpf.get(0);
        List<T> candidatos = porCpf.isEmpty() ? valores : porCpf;
        List<T> porNome = candidatos.stream().filter(java.util.Objects::nonNull)
                .filter(item -> vazio(cpf) || vazio(somenteDigitos(documento.apply(item)))
                        || cpf.equals(somenteDigitos(documento.apply(item))))
                .filter(item -> !vazio(nome) && nome.equals(normalizar(nomeValor.apply(item)))).toList();
        long passageirosComNome = reserva.getPassageiros().stream().filter(java.util.Objects::nonNull)
                .filter(item -> nome.equals(normalizar(nomePassageiro(item, 0)))).count();
        if (porNome.size() == 1 && passageirosComNome == 1) return porNome.get(0);
        if (!porCpf.isEmpty() || !porNome.isEmpty()) throw new DadosTarifacaoException(codigoAmbiguidade);
        return null;
    }

    private String familiaOriginal(TrechoReserva trecho) {
        Voo voo = primeiroVoo(trecho);
        if (voo == null) return null;
        return primeiro(voo.getFamilia(), voo.getFamiliaCodigo(), voo.getBaseTarifaria());
    }

    private String familiasOriginais(Reserva reserva, List<Integer> indicesTrechos) {
        if (indicesTrechos == null || indicesTrechos.isEmpty()) {
            return null;
        }
        return indicesTrechos.stream()
                .map(indice -> familiaOriginal(trecho(reserva, indice)))
                .filter(familia -> !vazio(familia))
                .distinct()
                .collect(Collectors.joining(" / "));
    }

    private boolean familiaTarifariaAlterada(
            Reserva reserva,
            List<Integer> indicesTrechos,
            List<SelecaoTrechoPersistida> selecoes) {
        if (reserva == null || indicesTrechos == null || indicesTrechos.isEmpty()
                || selecoes == null || selecoes.isEmpty()) {
            return true;
        }
        Map<Integer, SelecaoTrechoPersistida> selecoesPorTrecho = selecoes.stream()
                .filter(java.util.Objects::nonNull)
                .filter(item -> item.getTrechoIndice() != null)
                .collect(Collectors.toMap(
                        SelecaoTrechoPersistida::getTrechoIndice,
                        item -> item,
                        (primeiro, segundo) -> segundo));
        for (Integer indice : indicesTrechos) {
            SelecaoTrechoPersistida selecao = selecoesPorTrecho.get(indice);
            if (selecao == null
                    || !mesmaFamiliaTarifaria(
                            trecho(reserva, indice), selecao.getFamilia())) {
                return true;
            }
        }
        return false;
    }

    private boolean mesmaFamiliaTarifaria(
            TrechoReserva original,
            FamiliaPreco novaFamilia) {
        Voo vooOriginal = primeiroVoo(original);
        if (vooOriginal == null || novaFamilia == null) {
            return false;
        }
        String codigoOriginal = chaveFamilia(vooOriginal.getFamiliaCodigo());
        String codigoNovo = chaveFamilia(novaFamilia.getFamilia() == null
                ? null : novaFamilia.getFamilia().getCodgFamilia());
        if (!vazio(codigoOriginal) && !vazio(codigoNovo)) {
            return codigoOriginal.equals(codigoNovo);
        }

        String nomeOriginal = chaveFamilia(primeiro(
                vooOriginal.getFamilia(), vooOriginal.getFamiliaCodigo()));
        String nomeNovo = chaveFamilia(novaFamilia.getFamilia() == null
                ? novaFamilia.getTipo()
                : primeiro(novaFamilia.getFamilia().getDescricaoFamilia(),
                        novaFamilia.getTipo()));
        return !vazio(nomeOriginal) && !vazio(nomeNovo)
                && nomeOriginal.equals(nomeNovo);
    }

    private String chaveFamilia(String valor) {
        return normalizar(valor).replaceAll("[^a-z0-9]", "");
    }

    private BigDecimal somar(BigDecimal primeiro, BigDecimal segundo) {
        return zero(primeiro).add(zero(segundo)).setScale(2, RoundingMode.HALF_UP);
    }

    private String somenteDigitos(String valor) {
        return valor == null ? "" : valor.replaceAll("[^0-9]", "");
    }

    private BigDecimal valorTarifa(Preco preco) {
        return primeiroDecimal(preco.getTotalTarifa(), preco.getTarifa());
    }

    private BigDecimal valorTaxas(Preco preco, BigDecimal tarifa) {
        BigDecimal total = primeiroDecimal(preco.getTotalGeral(), preco.getTotal());
        if (total != null && tarifa != null) {
            BigDecimal diferenca = total.subtract(tarifa);
            return diferenca.signum() < 0 ? BigDecimal.ZERO : diferenca.setScale(2, RoundingMode.HALF_UP);
        }
        return zero(decimal(preco.getTotalTaxaEmbarque()))
                .add(zero(decimal(preco.getTotalTaxaServico())))
                .add(zero(decimal(preco.getTotalTaxaDeCombustivel())))
                .add(zero(decimal(preco.getTotalTaxaAssento())))
                .add(zero(decimal(preco.getTotalTaxaBagagem())));
    }

    private BigDecimal valorMenor(Trecho trecho) {
        if (trecho == null || trecho.getFamilias() == null) return null;
        return trecho.getFamilias().stream().map(this::valorFamilia).filter(java.util.Objects::nonNull)
                .min(BigDecimal::compareTo).orElse(null);
    }

    private BigDecimal valorFamilia(FamiliaPreco familia) {
        if (familia == null || familia.getPreco() == null) return null;
        Preco preco = familia.getPreco();
        BigDecimal total = primeiroDecimal(preco.getTotalGeral(), preco.getTotal(), preco.getTotalTarifa(), preco.getTarifa());
        if (total != null && total.signum() > 0) return total;
        // TotalGeral nasce com zero no DTO; sozinho, ele nao confirma gratuidade.
        return primeiroDecimal(preco.getTotal(), preco.getTotalTarifa(), preco.getTarifa());
    }

    private String descricaoBagagem(FamiliaPreco familia) {
        if (!Boolean.TRUE.equals(familia.getBagagemInclusa())
                && (familia.getBagagemQuantidade() == null || familia.getBagagemQuantidade() < 1)) return "Sem bagagem despachada";
        if (familia.getBagagemQuantidade() != null && familia.getBagagemQuantidade() > 0) {
            return familia.getBagagemQuantidade() + " bagagem(ns)"
                    + (familia.getBagagemPeso() == null ? "" : " de ate " + familia.getBagagemPeso().intValue() + " kg");
        }
        return "Bagagem incluida";
    }

    private String companhiaTrecho(TrechoReserva trecho) {
        if (trecho == null) return null;
        if (trecho.getCompanhia() != null && !vazio(trecho.getCompanhia().getCodigoIata())) {
            return trecho.getCompanhia().getCodigoIata().toUpperCase(Locale.ROOT);
        }
        Voo voo = primeiroVoo(trecho);
        return voo == null || voo.getCiaMandatoria() == null ? null : voo.getCiaMandatoria().getCodigoIata();
    }

    private String companhiaTrecho(Trecho trecho) {
        if (trecho == null) return null;
        if (trecho.getCompanhia() != null && !vazio(trecho.getCompanhia().getCodigoIata())) {
            return trecho.getCompanhia().getCodigoIata().toUpperCase(Locale.ROOT);
        }
        if (trecho.getVoos() == null || trecho.getVoos().isEmpty()) return null;
        Voo voo = trecho.getVoos().get(0);
        return voo.getCiaMandatoria() == null ? null : voo.getCiaMandatoria().getCodigoIata();
    }

    private Integer idCompanhia(TrechoReserva trecho) {
        if (trecho.getCompanhia() != null && trecho.getCompanhia().getId() != null) return trecho.getCompanhia().getId();
        Voo voo = primeiroVoo(trecho);
        return voo == null || voo.getCiaMandatoria() == null ? 0 : voo.getCiaMandatoria().getId();
    }

    private Voo primeiroVoo(TrechoReserva trecho) {
        return trecho == null || trecho.getVoos() == null || trecho.getVoos().isEmpty() ? null : trecho.getVoos().get(0);
    }

    private String numerosVoos(TrechoReserva trecho) {
        return trecho == null || trecho.getVoos() == null ? "" : trecho.getVoos().stream()
                .map(Voo::getNumeroVoo).filter(v -> !vazio(v)).collect(Collectors.joining(" / "));
    }

    private String numerosVoos(Trecho trecho) {
        return trecho == null || trecho.getVoos() == null ? "" : trecho.getVoos().stream()
                .map(Voo::getNumeroVoo).filter(v -> !vazio(v)).collect(Collectors.joining(" / "));
    }

    private String horaPrimeiroVoo(Trecho trecho) {
        return trecho == null || trecho.getVoos() == null || trecho.getVoos().isEmpty()
                ? null : trecho.getVoos().get(0).getHoraPartida();
    }

    private boolean periodoCompativel(String hora, String periodo) {
        if (vazio(periodo) || "QUALQUER".equalsIgnoreCase(periodo)) return true;
        int valor = horaInt(hora);
        return switch (periodo.toUpperCase(Locale.ROOT)) {
            case "MANHA" -> valor >= 5 && valor < 12;
            case "TARDE" -> valor >= 12 && valor < 18;
            case "NOITE" -> valor >= 18 || valor < 5;
            default -> true;
        };
    }

    private int horaInt(String valor) {
        return horaLocal(valor).getHour();
    }

    private LocalDateTime dataHora(Voo voo, boolean partida) {
        Date data = partida ? voo.getDataPartida() : voo.getDataChegada();
        String hora = partida ? voo.getHoraPartida() : voo.getHoraChegada();
        LocalDate dia = data == null ? LocalDate.now() : Instant.ofEpochMilli(data.getTime())
                .atZone(ZoneId.systemDefault()).toLocalDate();
        return LocalDateTime.of(dia, horaLocal(hora));
    }

    private LocalTime horaLocal(String valor) {
        if (vazio(valor)) return LocalTime.MIDNIGHT;
        String digitos = valor.replaceAll("[^0-9]", "");
        try {
            if (digitos.length() >= 4) return LocalTime.of(Integer.parseInt(digitos.substring(0, 2)), Integer.parseInt(digitos.substring(2, 4)));
            if (valor.contains(":")) {
                String[] partes = valor.split(":");
                return LocalTime.of(Integer.parseInt(partes[0]), Integer.parseInt(partes[1].replaceAll("[^0-9]", "")));
            }
        } catch (DateTimeParseException | NumberFormatException ignored) {
        }
        return LocalTime.MIDNIGHT;
    }

    private LocalDate dataOriginal(TrechoReserva trecho) {
        Voo voo = primeiroVoo(trecho);
        return voo == null || voo.getDataPartida() == null ? LocalDate.now()
                : Instant.ofEpochMilli(voo.getDataPartida().getTime()).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private void validarDataPesquisa(LocalDate data) {
        if (data.isBefore(LocalDate.now())) throw regra(400, "A data da pesquisa nao pode estar no passado.");
        if (data.isAfter(LocalDate.now().plusDays(330))) throw regra(400, "A data ultrapassa a janela de pesquisa de 330 dias.");
    }

    private String iata(Aeroporto aeroporto) {
        return aeroporto == null || aeroporto.getCodigoIata() == null ? null : aeroporto.getCodigoIata().toUpperCase(Locale.ROOT);
    }

    private String descricao(Aeroporto aeroporto) {
        return aeroporto == null ? null : aeroporto.getDescricao();
    }

    private String formatarData(Date data) {
        return data == null ? null : Instant.ofEpochMilli(data.getTime()).atZone(ZoneId.systemDefault()).toLocalDate().format(DATA_BR);
    }

    private BigDecimal primeiroDecimal(Double... valores) {
        if (valores == null) return null;
        BigDecimal zeroInformado = null;
        for (Double valor : valores) {
            if (valor == null || !Double.isFinite(valor) || valor < 0) continue;
            if (valor > 0) return decimal(valor);
            zeroInformado = BigDecimal.ZERO.setScale(2);
        }
        return zeroInformado;
    }

    private BigDecimal decimal(Double valor) {
        return valor == null || !Double.isFinite(valor) || valor < 0
                ? null : BigDecimal.valueOf(valor).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal zero(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor;
    }

    private String primeiro(String... valores) {
        if (valores != null) for (String valor : valores) if (!vazio(valor)) return valor;
        return null;
    }

    private String primeiraLetra(String valor) {
        return vazio(valor) ? null : valor.substring(0, 1);
    }

    private Integer inteiro(String valor) {
        if (vazio(valor)) return null;
        try {
            return Integer.valueOf(valor.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String normalizar(String valor) {
        return valor == null ? "" : java.text.Normalizer.normalize(valor, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").trim().toLowerCase(Locale.ROOT);
    }

    private boolean vazio(String valor) {
        return valor == null || valor.isBlank();
    }

    private String json(Object valor) {
        try {
            return valor == null ? null : mapper.writeValueAsString(valor);
        } catch (JsonProcessingException ex) {
            throw regra(500, "Nao foi possivel registrar os dados da simulacao.");
        }
    }

    private <T> T ler(String json, Class<T> tipo) {
        try {
            return mapper.readValue(json, tipo);
        } catch (JsonProcessingException ex) {
            throw regra(500, "Os dados salvos da simulacao estao invalidos.");
        }
    }

    private List<Trecho> lerOpcoes(String json) {
        if (vazio(json)) throw regra(409, "A pesquisa expirou ou nao possui opcoes.");
        try {
            return mapper.readValue(json, new TypeReference<List<Trecho>>() { });
        } catch (JsonProcessingException ex) {
            throw regra(500, "Nao foi possivel recuperar as opcoes pesquisadas.");
        }
    }

    private String tituloStatus(String status) {
        if (PREVIA_DISPONIVEL.equals(status)) return "Previa da alteracao";
        if (AGUARDANDO_OPCAO.equals(status)) return "Escolha um voo";
        if (AGUARDANDO_CRITERIOS.equals(status)) return "Quando deseja viajar?";
        if (AGUARDANDO_PASSAGEIROS.equals(status)) return "Quem deseja remarcar?";
        if (NAO_ELEGIVEL.equals(status)) return "Simulacao precisa de analise humana";
        if (ENCAMINHADO.equals(status)) return "Solicitacao encaminhada";
        return "Simulacao de alteracao";
    }

    private String mensagemStatus(SimulacaoRemarcacao simulacao) {
        if (!vazio(simulacao.getMotivoBloqueio())) return simulacao.getMotivoBloqueio();
        if (PREVIA_DISPONIVEL.equals(simulacao.getStatus())) return "Confira os valores estimados.";
        if (ENCAMINHADO.equals(simulacao.getStatus())) return "A equipe recebeu o contexto da simulacao.";
        return "Continue a simulacao pelo ultimo card enviado na conversa.";
    }

    private RegraDeNegocioException regra(int status, String mensagem) {
        return new RegraDeNegocioException(status, mensagem);
    }

    private enum ComponentePreco {
        TARIFA,
        TAXA_EMBARQUE,
        TAXA_COMBUSTIVEL,
        TAXA_ASSENTO,
        TAXA_BAGAGEM,
        TAXA_MENOR,
        TAXA_SERVICO
    }

    private static class NormalizacaoPreco {
        private final Map<String, Integer> ordensPorTipo = new HashMap<>();
        private int ordemTipo;
        private final boolean tarifaAgrupada;
        private final boolean taxaEmbarqueAgrupada;
        private final boolean taxaCombustivelAgrupada;
        private final boolean taxaAssentoAgrupada;
        private final boolean taxaBagagemAgrupada;
        private final boolean taxaMenorAgrupada;
        private final boolean taxaServicoAgrupada;

        private NormalizacaoPreco(
                boolean tarifaAgrupada,
                boolean taxaEmbarqueAgrupada,
                boolean taxaCombustivelAgrupada,
                boolean taxaAssentoAgrupada,
                boolean taxaBagagemAgrupada,
                boolean taxaMenorAgrupada,
                boolean taxaServicoAgrupada) {
            this.tarifaAgrupada = tarifaAgrupada;
            this.taxaEmbarqueAgrupada = taxaEmbarqueAgrupada;
            this.taxaCombustivelAgrupada = taxaCombustivelAgrupada;
            this.taxaAssentoAgrupada = taxaAssentoAgrupada;
            this.taxaBagagemAgrupada = taxaBagagemAgrupada;
            this.taxaMenorAgrupada = taxaMenorAgrupada;
            this.taxaServicoAgrupada = taxaServicoAgrupada;
        }

        private BigDecimal porPassageiro(
                BigDecimal valor,
                int quantidade,
                ComponentePreco componente) {
            if (valor == null || quantidade <= 1 || !agrupado(componente)) {
                return valor;
            }
            BigDecimal parcela = valor.divide(BigDecimal.valueOf(quantidade), 2, RoundingMode.DOWN);
            return ordemTipo == quantidade
                    ? valor.subtract(parcela.multiply(BigDecimal.valueOf(quantidade - 1))) : parcela;
        }

        private void proximoPassageiro(String tipo) {
            ordemTipo = ordensPorTipo.merge(tipo, 1, Integer::sum);
        }

        private boolean agrupado(ComponentePreco componente) {
            switch (componente) {
                case TARIFA:
                    return tarifaAgrupada;
                case TAXA_EMBARQUE:
                    return taxaEmbarqueAgrupada;
                case TAXA_COMBUSTIVEL:
                    return taxaCombustivelAgrupada;
                case TAXA_ASSENTO:
                    return taxaAssentoAgrupada;
                case TAXA_BAGAGEM:
                    return taxaBagagemAgrupada;
                case TAXA_MENOR:
                    return taxaMenorAgrupada;
                case TAXA_SERVICO:
                    return taxaServicoAgrupada;
                default:
                    return false;
            }
        }
    }

    @Data
    private static class SelecaoPersistida {
        private int falhasTarifacao;
        private boolean recuperacaoTarifacaoNecessaria;
        private RemarcacaoSimulacaoResponse.OpcaoVoo opcao;
        private RemarcacaoSimulacaoResponse.Familia familia;
        private List<SelecaoTrechoPersistida> trechos = new ArrayList<>();
    }

    @Data
    private static class SelecaoTrechoPersistida {
        private Integer trechoIndice;
        private Trecho opcao;
        private FamiliaPreco familia;
        private RemarcacaoSimulacaoResponse.OpcaoVoo opcaoView;
        private RemarcacaoSimulacaoResponse.Familia familiaView;
        private RemarcacaoRequest.Pesquisar criteriosPesquisa;
        private List<Trecho> resultadosPesquisa;
    }

    @Data
    private static class PassageirosPersistidos {
        private String escopo;
        private List<Integer> indices = new ArrayList<>();
        private List<RemarcacaoSimulacaoResponse.Passageiro> passageiros = new ArrayList<>();
    }

    @Data
    private static class ValoresPassageiro {
        private BigDecimal tarifa;
        private BigDecimal tarifaIntegral;
        private BigDecimal taxaEmbarque;
        private BigDecimal taxaEmbarqueIntegral;
        private BigDecimal taxaDu;
        private BigDecimal taxaRc;
        private BigDecimal rav;
        private BigDecimal total;
        private BigDecimal totalIntegral;
        private boolean rateado;
    }

    @Data
    private static class CalculoPassageiros {
        private boolean permitido;
        private String motivo;
        private Long regraId;
        private RemarcacaoSimulacaoResponse.Previa previa;
        private List<RegraAereaAlteracaoConsultaResponse> regras = new ArrayList<>();
    }

    private static class DadosTarifacaoException extends RuntimeException {
        private final String codigo;

        private DadosTarifacaoException(String codigo) {
            super(codigo);
            this.codigo = codigo;
        }
    }
}
