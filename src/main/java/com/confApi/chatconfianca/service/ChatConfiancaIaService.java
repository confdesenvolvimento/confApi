package com.confApi.chatconfianca.service;

import com.confApi.chatconfianca.dto.enums.PrioridadeConversa;
import com.confApi.chatconfianca.dto.enums.RemetenteTipo;
import com.confApi.chatconfianca.dto.enums.StatusConversa;
import com.confApi.chatconfianca.dto.model.Conversa;
import com.confApi.chatconfianca.dto.model.DepartamentoUnidade;
import com.confApi.chatconfianca.dto.model.Mensagem;
import com.confApi.chatconfianca.dto.request.PerguntarConfiaRequest;
import com.confApi.chatconfianca.dto.response.ChatConfiancaIaResponse;
import com.confApi.chatconfianca.dto.response.SessaoChatResponse;
import com.confApi.chatconfianca.intencao.ChatIntencaoClassificacao;
import com.confApi.chatconfianca.intencao.ChatConfiancaDecisaoIa;
import com.confApi.chatconfianca.intencao.ChatConfiancaDecisaoIaService;
import com.confApi.chatconfianca.intencao.ChatIaDecisaoAuditService;
import com.confApi.chatconfianca.intencao.ChatIntencaoRuntimeDto;
import com.confApi.chatconfianca.intencao.ChatMemoriaRecuperacaoShadowAuditService;
import com.confApi.chatconfianca.intencao.ChatIntencaoShadowService;
import com.confApi.chatgpt.dto.ChatMessageDTO;
import com.confApi.chatgpt.dto.ChatRequestDTO;
import com.confApi.chatgpt.dto.ChatResponseDTO;
import com.confApi.chatgpt.dto.ChatActionDTO;
import com.confApi.chatgpt.dto.ConversationRequestDTO;
import com.confApi.chatgpt.profile.ProfilePromptRegistry;
import com.confApi.chatgpt.service.ChatService;
import com.confApi.chatgpt.tools.ToolDefinition;
import com.confApi.chatgpt.tools.ToolSchemas;
import com.confApi.exception.RegraDeNegocioException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import com.confApi.chatconfianca.v2.ChatV2Planner;
import com.confApi.chatconfianca.v2.ChatV2Executor;
import com.confApi.chatconfianca.v2.ChatV2Plan;
import com.confApi.chatconfianca.configuracao.ti.ChatIaTiRespostaService;

import java.io.IOException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ChatConfiancaIaService {
    private final ChatConfiancaService chatConfiancaService;
    private final ChatService chatService;
    private final ProfilePromptRegistry profiles;
    private final ObjectMapper objectMapper;
    private final ChatIntencaoShadowService chatIntencaoShadowService;
    private final ChatConfiancaDecisaoIaService decisaoIaService;
    private final ChatMemoriaRecuperacaoShadowAuditService chatMemoriaRecuperacaoAuditService;
    private final ChatIaDecisaoAuditService chatIaDecisaoAuditService;
    private ChatV2Planner v2Planner;
    private ChatV2Executor v2Executor;
    private com.confApi.chatconfianca.configuracao.ChatIaConfiguracaoShadowService configuracaoShadow;
    private ChatIaTiRespostaService respostaTi;
    private com.confApi.chatconfianca.reservas.ChatReservaConsultaService consultaReservas;
    private com.confApi.chatconfianca.contexto.ChatAjudaContextualService ajudaContextual;
    private com.confApi.chatconfianca.contexto.ChatReservaCopilotoConsultaService copilotoConsulta;
    private com.confApi.chatconfianca.contexto.ChatCopilotoRegrasService copilotoRegras;
    private com.confApi.chatconfianca.indicadores.ChatVendaAereaChatService indicadoresVendas;
    private com.confApi.chatconfianca.operacional.ChatResumoOperacionalService resumoOperacional;
    @Autowired(required=false)
    public void setResumoOperacional(com.confApi.chatconfianca.operacional.ChatResumoOperacionalService service) {
        this.resumoOperacional=service;
    }
    @Autowired(required=false)
    public void setIndicadoresVendas(com.confApi.chatconfianca.indicadores.ChatVendaAereaChatService service) {
        this.indicadoresVendas=service;
    }
    @Autowired(required=false)
    public void setCopilotoConsulta(com.confApi.chatconfianca.contexto.ChatReservaCopilotoConsultaService service) {
        this.copilotoConsulta=service;
    }
    @Autowired(required=false)
    public void setCopilotoRegras(com.confApi.chatconfianca.contexto.ChatCopilotoRegrasService service) {
        this.copilotoRegras=service;
    }
    @Autowired(required = false)
    public void setAjudaContextual(com.confApi.chatconfianca.contexto.ChatAjudaContextualService service) {
        this.ajudaContextual=service;
    }
    @Autowired(required = false)
    public void setConsultaReservas(com.confApi.chatconfianca.reservas.ChatReservaConsultaService service) {
        this.consultaReservas = service;
    }
    @org.springframework.beans.factory.annotation.Value("${chat-confianca.observabilidade.build:}")
    private String observabilidadeBuild;
    private String buildEmpacotado;
    @org.springframework.beans.factory.annotation.Value("${chat-confianca.observabilidade.ambiente:}")
    private String observabilidadeAmbiente;
    @org.springframework.beans.factory.annotation.Value("${chat-confianca.observabilidade.teste:false}")
    private boolean observabilidadeTeste;

    @Autowired(required = false)
    void setBuildProperties(BuildProperties build) {
        if (build.getVersion() != null && build.getTime() != null) {
            buildEmpacotado = build.getVersion() + "-" + build.getTime().toString().replace(":", "");
        }
    }

    private String buildObservabilidade() {
        return isBlank(observabilidadeBuild) ? buildEmpacotado : observabilidadeBuild;
    }

    @Autowired(required = false)
    public void setRespostaTi(ChatIaTiRespostaService service) { this.respostaTi = service; }

    @Autowired(required = false)
    public void setConfiguracaoShadow(com.confApi.chatconfianca.configuracao.ChatIaConfiguracaoShadowService shadow) {
        this.configuracaoShadow = shadow;
    }

    private record SugestaoRoteamento(DepartamentoUnidade departamento,
                                      int confianca,
                                      String intencao,
                                      List<String> topicos,
                                      String motivo) {
    }

    public ChatConfiancaIaService(ChatConfiancaService chatConfiancaService,
                                  ChatService chatService,
                                  ProfilePromptRegistry profiles,
                                  ObjectMapper objectMapper,
                                  ChatIntencaoShadowService chatIntencaoShadowService,
                                  ChatConfiancaDecisaoIaService decisaoIaService,
                                  ChatMemoriaRecuperacaoShadowAuditService chatMemoriaRecuperacaoAuditService,
                                  ChatIaDecisaoAuditService chatIaDecisaoAuditService) {
        this.chatConfiancaService = chatConfiancaService;
        this.chatService = chatService;
        this.profiles = profiles;
        this.objectMapper = objectMapper;
        this.chatIntencaoShadowService = chatIntencaoShadowService;
        this.decisaoIaService = decisaoIaService;
        this.chatMemoriaRecuperacaoAuditService = chatMemoriaRecuperacaoAuditService;
        this.chatIaDecisaoAuditService = chatIaDecisaoAuditService;
    }

    @Autowired
    public ChatConfiancaIaService(ChatConfiancaService service, ChatService chat, ProfilePromptRegistry profiles,
            ObjectMapper mapper, ChatIntencaoShadowService shadow, ChatConfiancaDecisaoIaService decision,
            ChatMemoriaRecuperacaoShadowAuditService recoveryAudit, ChatIaDecisaoAuditService decisionAudit,
            ChatV2Planner v2Planner, ChatV2Executor v2Executor) {
        this(service, chat, profiles, mapper, shadow, decision, recoveryAudit, decisionAudit);
        this.v2Planner = v2Planner; this.v2Executor = v2Executor;
    }

    public ChatConfiancaIaResponse perguntar(PerguntarConfiaRequest request) {
        long inicioTurno = System.nanoTime();
        validarPergunta(request);
        request.setContextoCliente(com.confApi.chatconfianca.contexto.ChatContextoClienteContrato.validar(request.getContextoCliente()));
        SessaoChatResponse sessao = chatConfiancaService.montarSessao(request.getCodgUsuario(), request.getCodgAgenciaSessao());
        Conversa conversa = request.getConversaId() == null
                ? null
                : chatConfiancaService.buscarConversaNaSessao(
                        request.getConversaId(), request.getCodgUsuario(), sessao);
        List<DepartamentoUnidade> departamentosRoteamento =
                chatConfiancaService.listarDepartamentosRoteamentoPorUsuario(
                        request.getCodgUsuario(), request.getCodgAgenciaSessao());
        List<Mensagem> historico = conversa == null
                ? new ArrayList<>()
                : chatConfiancaService.listarMensagens(conversa.getId(), request.getCodgUsuario(), false, false);
        Integer agenciaV2 = sessao.getAgencia() == null ? null : sessao.getAgencia().getCodgAgencia();
        com.confApi.chatconfianca.contexto.ChatContextoContinuidade.completar(request,sessao,historico,objectMapper);
        boolean operacionalSolicitado=resumoOperacional!=null&&resumoOperacional.podeAtender(request,sessao,historico);
        if (operacionalSolicitado && Boolean.TRUE.equals(request.getEncaminharAtendente()))
            throw regra("Peça o resumo separadamente do encaminhamento ao atendimento humano.");
        boolean vendasSolicitadas=!operacionalSolicitado&&indicadoresVendas!=null&&indicadoresVendas.podeAtender(request,sessao,historico);
        boolean ajudaSolicitada=!operacionalSolicitado&&!vendasSolicitadas&&ajudaContextual!=null&&ajudaContextual.podeAtender(request,sessao,historico);
        boolean regrasCopilotoSolicitadas=copilotoRegras!=null&&copilotoRegras.podeAtender(request);
        if ((operacionalSolicitado || vendasSolicitadas || ajudaSolicitada || regrasCopilotoSolicitadas
                || com.confApi.chatconfianca.contexto.ChatContextoClienteContrato.suportaCopiloto(request.getContextoCliente()))
                && conversa != null) validarConversaAjudaContextual(conversa);
        var contextoCliente = request.getContextoCliente();
        boolean suportaAlertaTarifa = contextoCliente != null && "WEB".equals(contextoCliente.getCanal())
                && com.confApi.chatconfianca.contexto.ChatContextoClienteContrato.suporta(contextoCliente,
                        com.confApi.chatconfianca.contexto.ChatContextoClienteContrato.PREPARAR_ALERTA_TARIFA_IDA_VOLTA);
        ChatV2Plan planoV2 = null;
        if (v2Planner != null && !ChatResultadoTurno.perguntaOrigem(request.getMensagem()) && !operacionalSolicitado
                && !vendasSolicitadas && !ajudaSolicitada && !regrasCopilotoSolicitadas) {
            planoV2 = suportaAlertaTarifa
                    ? v2Planner.planejar(request.getMensagem(), conversa, historico, agenciaV2, request.getCodgUsuario(), true)
                    : v2Planner.planejar(request.getMensagem(), conversa, historico, agenciaV2, request.getCodgUsuario());
        }
        ChatConfiancaDecisaoIa decisao = planoV2 != null ? decisaoIaService.decidirV2(
                planoV2, request.getMensagem(), request.getDepartamentoUnidadeId(), departamentosRoteamento,
                codgUnidadeMemoria(sessao, conversa), baseMemoria(sessao)) : decisaoIaService.decidir(
                request.getMensagem(),
                request.getDepartamentoUnidadeId(),
                departamentosRoteamento,
                codgUnidadeMemoria(sessao, conversa),
                baseMemoria(sessao));
        ChatIntencaoClassificacao classificacaoSombra = decisao.getClassificacaoCatalogo();
        SugestaoRoteamento roteamento = roteamentoDaDecisao(decisao);
        if (conversa == null) {
            conversa = chatConfiancaService.iniciarConversaAssistida(
                    request.getCodgUsuario(),
                    null,
                    assuntoOuPadrao(request),
                    request.getMensagem(),
                    request.getPrioridade(),
                    metadadosInicioConfia(request, roteamento),
                    request.getCodgAgenciaSessao()
            );
        }

        Mensagem mensagemUsuario = chatConfiancaService.registrarMensagemUsuarioAssistida(
                conversa.getId(),
                request.getCodgUsuario(),
                request.getMensagem()
        );

        ChatConfiancaIaResponse response = new ChatConfiancaIaResponse();
        response.setConversa(conversa);
        response.setMensagemUsuario(mensagemUsuario);
        response.setDepartamentoSugerido(roteamento.departamento());
        response.setDepartamentoSugeridoConfianca(
                roteamento.departamento() == null ? null : roteamento.confianca());
        response.setIntencao(roteamento.intencao());
        response.getTopicos().addAll(roteamento.topicos());

        ChatIaTiRespostaService.Resultado pilotoTi = respostaTi == null || operacionalSolicitado || vendasSolicitadas || ajudaSolicitada || regrasCopilotoSolicitadas ? null : respostaTi.tentar(
                conversa, mensagemUsuario == null ? null : mensagemUsuario.getId(), request, sessao, decisao, planoV2,
                1L + historico.stream().filter(m -> m != null && m.getRemetenteTipo() == RemetenteTipo.USUARIO
                        && Objects.equals(m.getRemetenteCodgUsuario(), request.getCodgUsuario())).count());
        boolean tiAplicada = pilotoTi != null && pilotoTi.aplicada();
        ChatResponseDTO respostaConfia = tiAplicada ? pilotoTi.resposta()
                : chamarConfia(request, sessao, historico, decisao, planoV2, conversa.getId(),
                        mensagemUsuario == null ? null : mensagemUsuario.getId());
        if (operacionalSolicitado) {
            Conversa atual=chatConfiancaService.buscarConversaNaSessao(conversa.getId(),request.getCodgUsuario(),sessao);
            if(atual==null) throw new RegraDeNegocioException(409,"A conversa nao esta mais disponivel para este resumo.");
            validarConversaAjudaContextual(atual);
        }
        if(copilotoConsulta!=null && ("CONSULTA_RESERVAS".equals(decisao.getFonte()) || "VENDAS_CONSULTA".equals(decisao.getFonte()))) {
            respostaConfia=copilotoConsulta.enriquecer(request,sessao,conversa,respostaConfia);
            JsonNode dado=com.confApi.chatconfianca.reservas.ChatReservaConsultaContexto.payload(respostaConfia,objectMapper);
            JsonNode resultadoVendas="VENDAS_CONSULTA".equals(decisao.getFonte())
                    ?com.confApi.chatconfianca.indicadores.ChatVendaAereaIndicadoresContexto.payload(respostaConfia,objectMapper):null;
            // O resumo de vendas invalida selecoes antigas sem representar uma falha do proprio resumo.
            if(dado!=null&&"CONSULTA_BLOQUEADA".equals(dado.path("statusConsulta").asText())
                    &&(!"VENDAS_CONSULTA".equals(decisao.getFonte())||resultadoVendas==null)) {
                decisao.setStatusResultado("FALLBACK");decisao.setErroCodigo("COPILOTO_REFERENCIA_BLOQUEADA");
            }
        }
        if (respostaConfia != null) {
            String conclusao = ChatContinuidadeOperacional.concluirSemPromessa(respostaConfia.content());
            if (!Objects.equals(conclusao, respostaConfia.content())) {
                respostaConfia = new ChatResponseDTO(respostaConfia.id(), conclusao,
                        respostaConfia.toolCalls(), respostaConfia.audio(), respostaConfia.keywords(),
                        respostaConfia.history(), respostaConfia.actions());
                decisao.setStatusResultado("FALLBACK");
                if (planoV2 != null) planoV2.setResultado("RESPOSTA_INCONCLUSIVA");
            }
        }
        if (tiAplicada || "REMARCACAO_ESTADO".equals(decisao.getFonte()) || "FATURAS_CONSULTA".equals(decisao.getFonte())
                || "GUARDA_OPERACIONAL".equals(decisao.getFonte()) || "RESERVA_SELECIONADA".equals(decisao.getFonte())
                || "CONSULTA_RESERVAS".equals(decisao.getFonte()) || "AJUDA_CONTEXTUAL".equals(decisao.getFonte())
                || "COPILOTO_REGRAS".equals(decisao.getFonte()) || "VENDAS_CONSULTA".equals(decisao.getFonte())
                || "RESUMO_OPERACIONAL".equals(decisao.getFonte()) || "ORIGEM_CONSULTA".equals(decisao.getFonte())) {
            roteamento = roteamentoDaDecisao(decisao);
            response.setDepartamentoSugerido(null);
            response.setDepartamentoSugeridoConfianca(null);
        }
        if (!tiAplicada && planoV2 != null && planoV2.isLegado()) planoV2.setResultado("FALLBACK_LEGADO");
        List<String> topicosAtualizados = mesclarTopicos(
                roteamento.topicos(),
                respostaConfia == null ? null : respostaConfia.keywords());
        String intencaoAtualizada = decisao.isAplicada()
                ? decisao.getIntencao()
                : (topicosAtualizados.isEmpty()
                ? roteamento.intencao()
                : topicosAtualizados.get(0));
        String metadadosAtualizados = metadadosContextoConfia(
                conversa.getMetadadosJson(),
                request,
                roteamento,
                intencaoAtualizada,
                topicosAtualizados);
        metadadosAtualizados = metadadosClassificacaoSombra(
                metadadosAtualizados, intencaoAtualizada, classificacaoSombra);
        metadadosAtualizados = metadadosDecisaoIa(metadadosAtualizados, decisao);
        metadadosAtualizados = metadadosV2(metadadosAtualizados, planoV2);
        metadadosAtualizados = metadadosPilotoTi(metadadosAtualizados, pilotoTi);
        Conversa conversaAtualizada = chatConfiancaService.atualizarMetadadosConversaAssistida(
                conversa.getId(), metadadosAtualizados);
        if (conversaAtualizada != null) {
            conversa = conversaAtualizada;
        } else {
            conversa.setMetadadosJson(metadadosAtualizados);
        }
        response.setConversa(conversa);
        response.setIntencao(intencaoAtualizada);
        response.getTopicos().clear();
        response.getTopicos().addAll(topicosAtualizados);
        chatIntencaoShadowService.registrarComparacao(
                conversa.getId(),
                mensagemUsuario == null ? null : mensagemUsuario.getId(),
                decisao.isAplicada() ? decisao.getIntencaoLegada() : intencaoAtualizada,
                classificacaoSombra);
        chatMemoriaRecuperacaoAuditService.registrar(
                conversa.getId(),
                mensagemUsuario == null ? null : mensagemUsuario.getId(),
                baseMemoria(sessao),
                classificacaoSombra);
        JsonNode payloadReservasRecentes = extrairPayloadReservasRecentes(respostaConfia);
        Map<String, Object> payloadMelhoresTarifasAereas =
                extrairPayloadMelhoresTarifasAereas(respostaConfia);
        String resposta = payloadReservasRecentes != null
                ? respostaReservasRecentesOuFallback(payloadReservasRecentes)
                : (respostaConfia == null || isBlank(respostaConfia.content())
                ? fallbackConfia()
                : respostaConfia.content());

        String jsonPesquisaAereo = tiAplicada ? null : extrairJsonPesquisaViagem(resposta);
        if (jsonPesquisaAereo != null) {
            response.setResposta(jsonPesquisaAereo);
            response.setSugerirAtendente(false);
                ObjectNode payloadPesquisa = objectMapper.createObjectNode();
                payloadPesquisa.put("schema", "chat.pesquisa-viagem.v2");
                if (planoV2 != null) payloadPesquisa.set("confiaV2", objectMapper.valueToTree(planoV2));
                try { payloadPesquisa.set("pesquisa", objectMapper.readTree(jsonPesquisaAereo)); }
                catch (JsonProcessingException ex) { throw new IllegalStateException("Pesquisa V2 invalida", ex); }
                response.setMensagemBot(chatConfiancaService.registrarMensagemBot(
                        conversa.getId(), "Pesquisa preparada para abertura no portal. Nenhuma reserva foi efetuada.",
                        ChatResultadoTurno.anexar(payloadPesquisa.toString(), objectMapper, conversa.getId(),
                                mensagemUsuario == null ? null : mensagemUsuario.getId(), decisao, planoV2,
                                respostaConfia, "PESQUISA_PREPARADA", buildObservabilidade(), observabilidadeAmbiente, observabilidadeTeste)));
            conversa=aplicarEncaminhamentoConfirmado(request,response,conversa);
            if (respostaTi != null) respostaTi.registrar(pilotoTi);
            compararConfiguracao(conversa, mensagemUsuario, sessao, decisao, planoV2, request, departamentosRoteamento);
            registrarAuditoriaDecisao(
                    conversa, mensagemUsuario, sessao, decisao,
                    request, response, inicioTurno);
            return response;
        }

        response.setResposta(resposta);
        if (respostaConfia != null && respostaConfia.actions() != null) {
            response.getActions().addAll(respostaConfia.actions());
        }
        String acaoSolicitada = chatService.identificarAcaoSolicitadaDeterministica(
                request.getMensagem());
        if (!isBlank(acaoSolicitada) && response.getActions().stream()
                .filter(Objects::nonNull)
                .anyMatch(action -> action.destino()==null && action.alertaTarifaIdaVolta() == null
                        && acaoSolicitada.equals(action.code()))) {
            response.setAcaoSolicitada(acaoSolicitada);
        }
        boolean possuiAcaoHumana = response.getActions().stream().filter(Objects::nonNull)
                .anyMatch(action -> action.destino()==null && "FALAR_ATENDENTE".equals(action.code()));
        boolean possuiOpcaoHumanaCopiloto=response.getActions().stream().filter(Objects::nonNull)
                .anyMatch(action -> action.destino()!=null && "FALAR_ATENDENTE".equals(action.code()));
        if (possuiAcaoHumana && ChatPedidoOperacional.pedidoHumano(request.getMensagem()))
            response.setAcaoSolicitada("FALAR_ATENDENTE");
        response.setSugerirAtendente((tiAplicada && pilotoTi.sugerirAtendente())
                || possuiAcaoHumana || (!possuiOpcaoHumanaCopiloto && deveSugerirAtendente(request.getMensagem(), resposta)));

        String metadadosResposta=metadadosPilotoTi(metadadosV2(metadadosRespostaConfia(response,
                payloadReservasRecentes,payloadMelhoresTarifasAereas),planoV2),pilotoTi);
        metadadosResposta=com.confApi.chatconfianca.financeiro.ChatFaturasContexto.anexar(metadadosResposta,respostaConfia,conversa.getId(),objectMapper);
        metadadosResposta=com.confApi.chatconfianca.reservas.ChatReservaConsultaContexto.anexar(metadadosResposta,respostaConfia,conversa.getId(),objectMapper);
        if ("RESUMO_OPERACIONAL".equals(decisao.getFonte()))
            metadadosResposta=com.confApi.chatconfianca.operacional.ChatResumoOperacionalContexto.anexar(metadadosResposta,respostaConfia,objectMapper);
        if ("VENDAS_CONSULTA".equals(decisao.getFonte()))
            metadadosResposta=com.confApi.chatconfianca.indicadores.ChatVendaAereaIndicadoresContexto.anexar(metadadosResposta,respostaConfia,conversa.getId(),objectMapper);
        if ("AJUDA_CONTEXTUAL".equals(decisao.getFonte()))
            metadadosResposta=com.confApi.chatconfianca.contexto.ChatAjudaContextualHistorico.anexar(metadadosResposta,respostaConfia,objectMapper);
        if("COPILOTO_REGRAS".equals(decisao.getFonte()))
            metadadosResposta=com.confApi.chatconfianca.contexto.ChatReservaCopilotoConsultaService.anexarRegras(metadadosResposta,respostaConfia,objectMapper);
        Mensagem mensagemBot = chatConfiancaService.registrarMensagemBot(
                conversa.getId(),
                resposta,
                ChatResultadoTurno.anexar(metadadosResposta,
                        objectMapper, conversa.getId(), mensagemUsuario == null ? null : mensagemUsuario.getId(),
                        decisao, planoV2, respostaConfia, null, buildObservabilidade(), observabilidadeAmbiente, observabilidadeTeste)
        );
        response.setMensagemBot(mensagemBot);

        conversa=aplicarEncaminhamentoConfirmado(request,response,conversa);

        if (respostaTi != null) respostaTi.registrar(pilotoTi);
        compararConfiguracao(conversa, mensagemUsuario, sessao, decisao, planoV2, request, departamentosRoteamento);
        registrarAuditoriaDecisao(
                conversa, mensagemUsuario, sessao, decisao,
                request, response, inicioTurno);
        return response;
    }

    private void validarConversaAjudaContextual(Conversa conversa) {
        boolean confia=false;
        try { confia="CONFIA".equalsIgnoreCase(objectMapper.readTree(conversa.getMetadadosJson()).path("origem").asText()); }
        catch (Exception ignored) { }
        StatusConversa status=conversa.getStatus();
        if (!confia || status==null || status==StatusConversa.ENCERRADA || status==StatusConversa.CANCELADA
                || status==StatusConversa.RESOLVIDA || conversa.getEncerradoEm()!=null
                || status==StatusConversa.AGUARDANDO_ATENDENTE || status==StatusConversa.EM_ATENDIMENTO
                || status==StatusConversa.TRANSFERIDA || conversa.getAtendenteResponsavelCodgUsuario()!=null)
            throw new RegraDeNegocioException(409,"Abra uma conversa ativa com a ConfIA para usar a ajuda contextual. O atendimento humano atual nao foi alterado.");
    }

    public ChatConfiancaIaResponse encaminharAtendente(PerguntarConfiaRequest request) {
        if (request == null || request.getConversaId() == null || request.getCodgUsuario() == null) {
            throw regra("Informe a conversa e o usuario.");
        }
        if(request.getDepartamentoUnidadeId()==null)throw regra("Confirme a equipe sugerida ou selecione o departamento desejado antes de encaminhar.");
        Conversa conversa = chatConfiancaService.encaminharConversaParaAtendente(
                request.getConversaId(),
                request.getCodgUsuario(),
                request.getDepartamentoUnidadeId(),
                isBlank(request.getMensagem())
                        ? "Cliente solicitou atendimento humano."
                        : request.getMensagem()
        );
        ChatConfiancaIaResponse response = new ChatConfiancaIaResponse();
        response.setConversa(conversa);
        response.setAtendenteSolicitado(true);
        response.setSugerirAtendente(false);
        response.setMensagemAtendente(mensagemEncaminhamento(conversa));
        chatIaDecisaoAuditService.registrarEncaminhamento(
                conversa.getId(), request.getDepartamentoUnidadeId());
        return response;
    }

    private Conversa aplicarEncaminhamentoConfirmado(PerguntarConfiaRequest request,ChatConfiancaIaResponse response,Conversa conversa) {
        if(!Boolean.TRUE.equals(request.getEncaminharAtendente()))return conversa;
        Conversa encaminhada=chatConfiancaService.encaminharConversaParaAtendente(conversa.getId(),request.getCodgUsuario(),
                request.getDepartamentoUnidadeId(),"Cliente solicitou atendimento humano durante conversa com a ConfIA.");
        response.setConversa(encaminhada);response.setAtendenteSolicitado(true);response.setSugerirAtendente(false);
        response.setMensagemAtendente(mensagemEncaminhamento(encaminhada));return encaminhada;
    }

    private String mensagemEncaminhamento(Conversa conversa) {
        if(conversa!=null&&conversa.getStatus()==StatusConversa.EM_ATENDIMENTO
                &&conversa.getAtendenteResponsavelCodgUsuario()!=null) {
            return "Sua solicitação foi atribuída a um atendente da equipe escolhida. Acompanhe a resposta nesta conversa.";
        }
        return "Sua solicitação está na fila da equipe escolhida, aguardando um atendente disponível. Acompanhe por esta conversa.";
    }

    private SugestaoRoteamento roteamentoDaDecisao(ChatConfiancaDecisaoIa decisao) {
        return new SugestaoRoteamento(
                decisao.getDepartamento(),
                decisao.getDepartamentoConfianca() == null
                        ? 0 : decisao.getDepartamentoConfianca(),
                decisao.getIntencao(),
                decisao.getTopicos() == null ? List.of() : decisao.getTopicos(),
                decisao.getMotivo());
    }

    private String baseMemoria(SessaoChatResponse sessao) {
        return sessao == null || sessao.getUnidade() == null
                ? "Confianca"
                : sessao.getUnidade().getNomeUnidade();
    }

    private Integer codgUnidadeMemoria(SessaoChatResponse sessao, Conversa conversa) {
        if (conversa != null && conversa.getCodgUnidade() != null) {
            return conversa.getCodgUnidade();
        }
        if (sessao != null && sessao.getUnidade() != null
                && sessao.getUnidade().getCodgUnidade() != null) {
            return sessao.getUnidade().getCodgUnidade();
        }
        return sessao == null || sessao.getAgencia() == null
                ? null
                : sessao.getAgencia().getCodgUnidade();
    }

    private ChatResponseDTO chamarConfia(PerguntarConfiaRequest request,
                                         SessaoChatResponse sessao,
                                         List<Mensagem> historico,
                                         ChatConfiancaDecisaoIa decisao, ChatV2Plan planoV2, Long conversaId,
                                         Long perguntaId) {
        List<ChatMessageDTO> messages = new ArrayList<>();
        String etapa = "CONSULTA";
        try {
            ChatResponseDTO origem = ChatResultadoTurno.explicarOrigem(
                    request.getMensagem(), conversaId, historico, objectMapper);
            if (origem != null) {
                decisao.setAplicada(true); decisao.setFonte("ORIGEM_CONSULTA");
                decisao.setIntencao("origem_consulta"); decisao.setTopicos(List.of("origem_consulta"));
                decisao.setAcao("explicar_origem_consulta"); decisao.setFerramenta(null);
                decisao.setMemorias(List.of()); decisao.setDepartamento(null); decisao.setDepartamentoConfianca(0);
                decisao.setMotivo("Origem explicada pelos metadados das respostas da conversa autorizada.");
                decisao.setStatusResultado("SUCESSO"); decisao.setErroCodigo(null);
                return origem;
            }
            Long codgAgencia = sessao.getAgencia() == null || sessao.getAgencia().getCodgAgencia() == null
                    ? 0L
                    : sessao.getAgencia().getCodgAgencia().longValue();
            if (resumoOperacional != null) {
                ChatResponseDTO resumo=resumoOperacional.tentar(request,sessao,conversaId,historico);
                if(resumo!=null) {
                    JsonNode dado=com.confApi.chatconfianca.operacional.ChatResumoOperacionalContexto.payload(resumo,objectMapper);
                    String status=dado==null?"ERRO_INTEGRACAO":dado.path("statusConsulta").asText("ERRO_INTEGRACAO");
                    decisao.setAplicada(true);decisao.setFonte("RESUMO_OPERACIONAL");decisao.setIntencao("agencia.resumo_operacional");
                    decisao.setTopicos(List.of("agencia.resumo_operacional"));decisao.setAcao("consultar_resumo_operacional");
                    decisao.setFerramenta(null);decisao.setMemorias(List.of());decisao.setDepartamento(null);decisao.setDepartamentoConfianca(0);
                    decisao.setMotivo("Resumo factual por fonte e periodo, agencia revalidada; cobertura parcial explicita e nenhuma operacao comercial.");
                    decisao.setStatusResultado("ERRO_INTEGRACAO".equals(status)?"ERRO":"DADOS_CONSULTADOS".equals(status)?"SUCESSO":"FALLBACK");
                    decisao.setErroCodigo("ERRO_INTEGRACAO".equals(status)?"RESUMO_FONTES_INDISPONIVEIS":null);
                    return resumo;
                }
            }
            if (indicadoresVendas != null) {
                ChatResponseDTO vendas=indicadoresVendas.tentar(request,sessao,conversaId,historico);
                if (vendas != null) {
                    JsonNode dado=com.confApi.chatconfianca.indicadores.ChatVendaAereaIndicadoresContexto.payload(vendas,objectMapper);
                    String status=dado==null?"ERRO_INTEGRACAO":dado.path("statusConsulta").asText("ERRO_INTEGRACAO");
                    decisao.setAplicada(true);decisao.setFonte("VENDAS_CONSULTA");decisao.setIntencao("aereo.vendas_indicadores");
                    decisao.setTopicos(List.of("aereo.vendas_indicadores"));decisao.setAcao("consultar_vendas_aereas");
                    decisao.setFerramenta(null);decisao.setMemorias(List.of());decisao.setDepartamento(null);decisao.setDepartamentoConfianca(0);
                    decisao.setMotivo("Indicadores agregados na origem pela data de emissão e agência autorizada; situação atual e moedas separadas, sem somar páginas nem executar operação comercial.");
                    decisao.setStatusResultado("ERRO_INTEGRACAO".equals(status)?"ERRO":
                            Set.of("CONSULTA_BLOQUEADA","CAPACIDADE_INDISPONIVEL","SEM_RESULTADO").contains(status)
                            ||dado!=null&&Set.of("VALOR_NAO_DISPONIVEL","DADOS_PARCIAIS").contains(dado.path("resultadoTarefa").asText())?"FALLBACK":"SUCESSO");
                    decisao.setErroCodigo("ERRO_INTEGRACAO".equals(status)?"INDICADORES_VENDAS_INDISPONIVEIS":null);
                    return vendas;
                }
            }
            if(copilotoRegras!=null && copilotoRegras.podeAtender(request)) {
                ChatResponseDTO regras=copilotoRegras.tentar(request,sessao,conversaId);
                if(regras!=null) {
                    JsonNode dado=com.confApi.chatconfianca.contexto.ChatReservaCopilotoConsultaService.payloadRegras(regras,objectMapper);
                    String status=dado==null?"ERRO_INTEGRACAO":dado.path("statusConsulta").asText("ERRO_INTEGRACAO");
                    decisao.setAplicada(true);decisao.setFonte("COPILOTO_REGRAS");decisao.setIntencao("aereo.regra_tarifaria");
                    decisao.setTopicos(List.of("aereo.regra_tarifaria"));decisao.setAcao("consultar_regras");
                    decisao.setFerramenta(null);decisao.setMemorias(List.of());decisao.setDepartamento(null);decisao.setDepartamentoConfianca(0);
                    decisao.setMotivo("Consulta de regras pelo ID autorizado, PNR e companhia confirmados; nenhuma operacao comercial executada.");
                    decisao.setStatusResultado("ERRO_INTEGRACAO".equals(status)?"ERRO":"DADOS_CONSULTADOS".equals(status)?"SUCESSO":"FALLBACK");
                    decisao.setErroCodigo("ERRO_INTEGRACAO".equals(status)?"COPILOTO_REGRAS_INDISPONIVEL":null);
                    return regras;
                }
            }
            if(ajudaContextual!=null) {
                ChatResponseDTO ajuda=ajudaContextual.tentar(request,sessao,conversaId,historico);
                if(ajuda!=null) {
                    JsonNode dado=com.confApi.chatconfianca.contexto.ChatAjudaContextualHistorico.payload(ajuda,objectMapper);
                    String status=dado==null?"ERRO_INTEGRACAO":dado.path("resultadoTarefa").asText("ERRO_INTEGRACAO");
                    String intencao=dado==null?"orientacao_geral":dado.path("intencao").asText("orientacao_geral");
                    decisao.setAplicada(true);decisao.setIntencao(intencao);decisao.setTopicos(List.of(intencao));
                    decisao.setFonte("AJUDA_CONTEXTUAL");decisao.setAcao("ajuda_contextual");decisao.setFerramenta(null);
                    decisao.setMemorias(List.of());decisao.setDepartamento(null);decisao.setDepartamentoConfianca(0);
                    decisao.setMotivo("Ajuda factual com referencia reconsultada e permissoes de servidor; documentos somente por clique autenticado.");
                    decisao.setStatusResultado("ERRO_INTEGRACAO".equals(status)?"ERRO":Set.of("CONSULTA_BLOQUEADA","SEM_RESULTADO").contains(status)?"FALLBACK":"SUCESSO");
                    decisao.setErroCodigo("ERRO_INTEGRACAO".equals(status)?"AJUDA_CONTEXTUAL_INDISPONIVEL":null);
                    if(planoV2!=null){planoV2.setResultado(status);planoV2.setParametros(new LinkedHashMap<>());planoV2.setPergunta(null);}
                    return ajuda;
                }
            }
            // O mesmo executor factual atende V1/V2 antes de guardas de indicador ou lookup por PNR.
            boolean contextoHotel = planoV2 != null && planoV2.getIntencao() != null
                    && planoV2.getIntencao().startsWith("hotel.");
            if (consultaReservas != null && !contextoHotel
                    && !ChatV2Planner.preservarOperacaoPorLocalizador(request.getMensagem(), planoV2)) {
                ChatResponseDTO consulta = consultaReservas.tentar(request.getMensagem(), conversaId,
                        codgAgencia, request.getCodgUsuario().longValue(), historico);
                if (consulta != null) {
                    JsonNode dado = com.confApi.chatconfianca.reservas.ChatReservaConsultaContexto.payload(consulta, objectMapper);
                    String status = dado == null ? "ERRO_INTEGRACAO" : dado.path("statusConsulta").asText("ERRO_INTEGRACAO");
                    decisao.setAplicada(true);decisao.setIntencao("aereo.reservas_recentes");
                    decisao.setTopicos(List.of("aereo.reservas_recentes"));decisao.setFonte("CONSULTA_RESERVAS");
                    decisao.setAcao("consulta_reservas_aereas");decisao.setFerramenta(null);decisao.setMemorias(List.of());
                    decisao.setDepartamento(null);decisao.setDepartamentoConfianca(0);
                    decisao.setMotivo("Consulta factual de reservas com filtros validados e agencia da sessao; sem emissao ou cobranca.");
                    decisao.setStatusResultado("ERRO_INTEGRACAO".equals(status)?"ERRO":
                            Set.of("SEM_RESULTADO","CONSULTA_BLOQUEADA").contains(status)?"FALLBACK":"SUCESSO");
                    decisao.setErroCodigo("ERRO_INTEGRACAO".equals(status)?"CONSULTA_RESERVAS_INDISPONIVEL":null);
                    if(planoV2!=null){planoV2.setIntencao("aereo.reservas_recentes");planoV2.setParametros(new LinkedHashMap<>());
                        planoV2.setResultado(status);planoV2.setErro(null);planoV2.setPergunta("AGUARDANDO_DADOS".equals(status)?consulta.content():null);}
                    return consulta;
                }
            }
            ChatPedidoOperacional.Orientacao pedido = ChatPedidoOperacional.avaliar(request.getMensagem());
            if (planoV2 != null && planoV2.isAlertaTarifaSolicitado() && pedido != null
                    && "institucional.alerta_tarifas".equals(pedido.intencao())) {
                pedido = null;
            }
            if (pedido == null && ChatPedidoOperacional.pedidoCondicaoComercial(request.getMensagem())) {
                String conteudo = ChatConhecimentoComercial.vigente(request.getMensagem(), baseMemoria(sessao),
                        decisao.getMemorias(), LocalDate.now(), objectMapper);
                if (conteudo == null) conteudo = ChatConhecimentoComercial.vigenteCadastro(request.getMensagem(),
                        baseMemoria(sessao), chatService.listarCondicoesComerciais(baseMemoria(sessao)), LocalDate.now(), objectMapper);
                pedido = conteudo == null ? ChatPedidoOperacional.condicaoSemFonte()
                        : new ChatPedidoOperacional.Orientacao("financeiro.condicoes_comerciais", "ORIENTACAO_COM_FONTE", conteudo, false);
            }
            if (pedido == null && (planoV2 == null || planoV2.isLegado()) && ChatPedidoOperacional.pedidoHumano(request.getMensagem()))
                pedido = new ChatPedidoOperacional.Orientacao("atendimento.humano", "HANDOFF_SUGERIDO",
                        "Posso encaminhar sua solicitação com o histórico. Confirme a equipe sugerida ou escolha o departamento desejado antes de iniciar o atendimento humano.", true);
            if (pedido != null) {
                decisao.setIntencao(pedido.intencao());
                decisao.setTopicos(List.of(pedido.intencao()));
                decisao.setFonte("GUARDA_OPERACIONAL");
                decisao.setMotivo("Pedido validado contra as capacidades disponíveis; nenhuma operação comercial executada.");
                decisao.setAcao(pedido.humano() ? "FALAR_ATENDENTE" : null);
                decisao.setFerramenta(null); decisao.setMemorias(List.of());
                decisao.setDepartamento(null); decisao.setDepartamentoConfianca(0);
                decisao.setStatusResultado(Set.of("CAPACIDADE_INDISPONIVEL", "SEM_CONHECIMENTO").contains(pedido.resultado()) ? "FALLBACK" : "SUCESSO");
                decisao.setErroCodigo(null);
                if (planoV2 != null) {
                    planoV2.setAssuntoHandoff(pedido.intencao());
                    planoV2.setIntencao(pedido.humano() ? "conversa.atendimento_humano" : "orientacao_geral");
                    planoV2.setParametros(new LinkedHashMap<>()); planoV2.setPergunta(null);
                    planoV2.setResultado(pedido.resultado()); planoV2.setLegado(false);
                }
                return pedido.resposta();
            }
            String orientacaoEtapa = ChatContinuidadeOperacional.orientarEtapa(
                    request.getMensagem(), request.getConversaId(), historico, objectMapper);
            if (orientacaoEtapa != null) {
                decisao.setIntencao("aereo.simular_remarcacao");
                decisao.setTopicos(List.of("aereo.simular_remarcacao"));
                decisao.setFonte("REMARCACAO_ESTADO");
                decisao.setMotivo("Orientacao da etapa do card de remarcacao vigente; nenhuma operacao executada.");
                decisao.setDepartamento(null);
                decisao.setDepartamentoConfianca(0);
                decisao.setAcao(null);
                decisao.setFerramenta(null);
                decisao.setMemorias(List.of());
                if (planoV2 != null) {
                    planoV2.setIntencao("aereo.simular_remarcacao");
                    planoV2.setParametros(new LinkedHashMap<>());
                    planoV2.setResultado("AGUARDANDO_DADOS");
                    planoV2.setPergunta(orientacaoEtapa);
                    planoV2.setLegado(false);
                }
                ChatResponseDTO orientacao = new ChatResponseDTO(null, orientacaoEtapa, List.of(), null,
                        List.of("simular_remarcacao"), List.of(), List.of());
                marcarResultadoIa(decisao, orientacao);
                return orientacao;
            }
            String mensagemOperacional = ChatContinuidadeOperacional.completarLocalizador(
                    request.getMensagem(), historico, objectMapper);
            var selecaoReserva = ChatSelecaoReserva.identificar(request.getMensagem(), request.getConversaId(), historico, objectMapper);
            if (selecaoReserva != null && selecaoReserva.ambigua()) {
                if (planoV2 != null) planoV2.setResultado("AGUARDANDO_DADOS");
                decisao.setStatusResultado("SUCESSO");
                return new ChatResponseDTO(null, "Mais de uma reserva da lista corresponde a esse nome. Informe o localizador da reserva desejada ou use a ação da própria lista.", List.of(), null, List.of(), List.of());
            }
            if (selecaoReserva != null) {
                mensagemOperacional = "Consultar os dados da reserva " + selecaoReserva.localizador();
                decisao.setIntencao("aereo.reserva_detalhes"); decisao.setAcao("reserva_aerea_detalhes");
                decisao.setAplicada(true); decisao.setFonte("RESERVA_SELECIONADA");
                decisao.setMemorias(List.of()); decisao.setDepartamento(null); decisao.setDepartamentoConfianca(0);
                if (planoV2 != null) {
                    planoV2.setIntencao("aereo.reserva_detalhes");
                    planoV2.setParametros(new LinkedHashMap<>(Map.of("localizador", selecaoReserva.localizador())));
                    planoV2.setPergunta(null); planoV2.setLegado(false);
                }
            }
            ConversationRequestDTO conversation = new ConversationRequestDTO(
                    "confia",
                    baseMemoria(sessao),
                    idErp(sessao),
                    codgAgencia,
                    request.getCodgUsuario().longValue(),
                    mensagemOperacional,
                    messages,
                    null,
                    false,
                    new ArrayList<>()
            );

            if ((decisao.isAplicada()
                    && planoV2 != null && !planoV2.isLegado())) {
                return v2Executor.executar(planoV2, conversation, decisao);
            }

            var contextoFaturas=com.confApi.chatconfianca.financeiro.ChatFaturasContexto.recuperar(
                    historico,request.getConversaId(),codgAgencia,request.getCodgUsuario().longValue(),objectMapper);
            boolean continuaFaturas=contextoFaturas!=null
                    &&com.confApi.chatconfianca.financeiro.ChatFaturasFiltros.continuacao(request.getMensagem());
            if(com.confApi.chatconfianca.financeiro.ChatFaturasFiltros.pedidoExplicito(request.getMensagem())||continuaFaturas) {
                Map<String,String> filtros=com.confApi.chatconfianca.financeiro.ChatFaturasFiltros.extrair(
                        request.getMensagem(),continuaFaturas?contextoFaturas.parametros():Map.of(),java.time.LocalDate.now());
                boolean boletos="BOLETO".equals(filtros.get("faturaDocumento"));
                ChatResponseDTO faturas=chatService.responderFaturas(conversation,filtros,boletos);
                decisao.setIntencao(boletos?"financeiro.boletos":"financeiro.faturas");
                decisao.setTopicos(List.of(boletos?"financeiro.boletos":"financeiro.faturas"));
                decisao.setFonte("FATURAS_CONSULTA");
                decisao.setMotivo("Consulta financeira com filtros validados e identidade da sessao; sem operacao de pagamento.");
                decisao.setDepartamento(null);decisao.setDepartamentoConfianca(0);
                decisao.setAcao(boletos?"boletos":"faturas");decisao.setFerramenta(null);decisao.setMemorias(List.of());
                marcarResultadoIa(decisao,faturas);
                JsonNode payload=com.confApi.chatconfianca.financeiro.ChatFaturasContexto.payload(faturas,objectMapper);
                String status=payload==null?"ERRO_INTEGRACAO":payload.path("statusConsulta").asText("ERRO_INTEGRACAO");
                decisao.setStatusResultado("ERRO_INTEGRACAO".equals(status)?"ERRO":
                        Set.of("SEM_RESULTADO","CONSULTA_BLOQUEADA").contains(status)?"FALLBACK":"SUCESSO");
                if("ERRO_INTEGRACAO".equals(status))decisao.setErroCodigo("FATURAS_INDISPONIVEIS");
                if(planoV2!=null) {
                    planoV2.setIntencao(decisao.getIntencao());
                    planoV2.setParametros(payload==null?filtros:com.confApi.chatconfianca.financeiro.ChatFaturasContexto.parametros(payload.path("filtros")));
                    planoV2.setResultado(status);
                    planoV2.setPergunta("AGUARDANDO_DADOS".equals(status)&&faturas!=null?faturas.content():null);
                }
                return faturas;
            }

            if ("checkin".equals(chatService.identificarKeywordOperacionalDeterministica(mensagemOperacional))) {
                ChatResponseDTO checkins = chatService.responderCheckinsProximos(conversation);
                marcarResultadoIa(decisao, checkins);
                if (checkins != null && checkins.history() != null && !checkins.history().isEmpty()) {
                    String dado = checkins.history().get(0).content();
                    String status = objectMapper.readTree(dado.substring(dado.indexOf('{')))
                            .path("statusConsulta").asText();
                    if ("ERRO_INTEGRACAO".equals(status)) {
                        decisao.setStatusResultado("ERRO");
                        decisao.setErroCodigo("CHECKIN_INDISPONIVEL");
                    } else if ("CONSULTA_BLOQUEADA".equals(status)) decisao.setStatusResultado("FALLBACK");
                }
                return checkins;
            }

            if ((decisao.isAplicada()
                    && "ultimas_reservas_aereas".equals(decisao.getAcao()))
                    || (!decisao.isAplicada()
                    && chatService.isListagemReservasRecentesDeterministica(request.getMensagem()))) {
                ChatResponseDTO respostaDeterministica =
                        chatService.responderListagemReservasRecentes(conversation);
                marcarResultadoIa(decisao, respostaDeterministica);
                return respostaDeterministica;
            }

            etapa = "CONTEXTO";
            messages.add(new ChatMessageDTO("system", profiles.systemPrompt(
                    "confia",
                    codgAgencia,
                    request.getCodgUsuario().longValue()
            )));
            messages.addAll(converterHistorico(historico, request.getCodgUsuario()));
            adicionarMemoriasDecisao(messages, decisao);

            etapa = "ACOES";
            int firstActionMessageIndex = messages.size();
            List<String> keywords;
            if (decisao.isAplicada()) {
                keywords = decisao.possuiAcao()
                        ? chatService.actionApis(messages, conversation, decisao.getAcao())
                        : new ArrayList<>();
            } else {
                keywords = chatService.actionApis(messages, conversation);
            }
            List<ChatMessageDTO> dadosDoTurno = messages.subList(firstActionMessageIndex, messages.size());
            ChatResponseDTO bloqueioRemarcacao = chatService.respostaBloqueioRemarcacao(dadosDoTurno, keywords);
            if (bloqueioRemarcacao != null) {
                boolean erroConsulta = bloqueioRemarcacao.history().stream()
                        .anyMatch(dado -> dado.content().contains("\"statusConsulta\":\"ERRO_CONSULTA\""));
                decisao.setStatusResultado(erroConsulta ? "ERRO" : "FALLBACK");
                if (erroConsulta) decisao.setErroCodigo("CONSULTA_FALHOU");
                return bloqueioRemarcacao;
            }
            // Opening an authorized selector is deterministic, not a text-generation operation.
            // Keep this legacy path independent of provider/model failures, as in the V2 executor.
            ChatResponseDTO seletorRemarcacao = chatService.respostaSeletorRemarcacao(dadosDoTurno, keywords);
            if (seletorRemarcacao != null) {
                marcarResultadoIa(decisao, seletorRemarcacao);
                return seletorRemarcacao;
            }
            var actions = chatService.extrairAcoesDisponiveis(dadosDoTurno);
            messages.add(new ChatMessageDTO("user", request.getMensagem()));

            Map<String, Object> metadata = new HashMap<>();
            metadata.put("codgAgencia", codgAgencia);
            metadata.put("codgUsuario", request.getCodgUsuario());
            metadata.put("origem", "chat-confianca");
            metadata.put("decisaoIaModo", decisao.getModo());
            metadata.put("decisaoIaIntencao", decisao.getIntencao());
            Map<String, Object> contextoLocalTarifas =
                    extrairContextoLocalMelhoresTarifas(historico);
            if (!contextoLocalTarifas.isEmpty()) {
                // Metadado consumido apenas pelo ChatService; nao integra o payload OpenAI.
                metadata.put("contextoLocalMelhoresTarifasAereas", contextoLocalTarifas);
            }

            List<ToolDefinition> ferramentas = tools(request.getMensagem(), messages,
                    !contextoLocalTarifas.isEmpty(), Objects.toString(contextoLocalTarifas.get("tipoViagem"), null), decisao);
            etapa = "GERACAO";
            ChatResponseDTO resposta = chatService.chat(
                    new ChatRequestDTO(messages, null, false, ferramentas, metadata), keywords, null);
            etapa = "RESPOSTA";
            if (resposta == null) {
                marcarResultadoIa(decisao, null);
                return null;
            }
            boolean pediuCotacao = ChatPedidoOperacional.normalizar(request.getMensagem())
                    .matches(".*\\b(cotacao|cotar|menor tarifa|melhores tarifas|pesquise voos|pesquisar voos)\\b.*");
            boolean temPreco = resposta.content() != null && resposta.content().matches("(?s).*R\\$\\s*[0-9].*");
            Map<String, Object> fonteCotacao = pediuCotacao && temPreco ? extrairPayloadMelhoresTarifasAereas(resposta) : null;
            boolean temFonte = fonteCotacao != null && "OK".equalsIgnoreCase(Objects.toString(fonteCotacao.get("status"), ""));
            if (!temFonte && resposta.toolCalls() != null) temFonte = resposta.toolCalls().stream()
                    .filter(Objects::nonNull).anyMatch(t -> "search_cheapest_packages".equals(t.name())
                        && t.arguments() != null
                        && "chat.melhor-oferta-pacote.v1".equals(t.arguments().get("schema"))
                        && "OK".equals(t.arguments().get("status")));
            if (pediuCotacao && temPreco && !temFonte) {
                decisao.setStatusResultado("FALLBACK"); decisao.setErroCodigo("COTACAO_SEM_FONTE");
                if (planoV2 != null) planoV2.setResultado("SEM_RESULTADO");
                return new ChatResponseDTO(null, "Não obtive uma cotação rastreável para confirmar esses valores. Posso preparar uma pesquisa ou encaminhar ao atendimento com os critérios informados; não há uma pesquisa em andamento em segundo plano.", List.of(), null, List.of(), List.of(), List.of(ChatPedidoOperacional.acaoHumana()));
            }
            List<ChatActionDTO> todasAcoes = mesclarAcoes(actions, resposta.actions());
            ChatResponseDTO respostaFinal = new ChatResponseDTO(
                    resposta.id(),
                    resposta.content(),
                    resposta.toolCalls(),
                    resposta.audio(),
                    resposta.keywords(),
                    resposta.history(),
                    todasAcoes
            );
            marcarResultadoIa(decisao, respostaFinal);
            return respostaFinal;
        } catch (Exception ex) {
            ChatFalhaTurno falha = ChatFalhaTurno.de(etapa, ex);
            decisao.setStatusResultado("ERRO");
            decisao.setErroCodigo(falha.codigo());
            java.util.logging.Logger.getLogger(ChatConfiancaIaService.class.getName()).warning(
                    "CONFIA_TURNO_ERRO conversa=" + conversaId + " pergunta=" + perguntaId
                    + " codigo=" + falha.codigo() + " tipo=" + falha.tipo() + " pilha=" + falha.pontosDoCodigo());
            var resultado = new ChatMessageDTO("system", "{\"resultadoTarefa\":\"" + falha.resultado() + "\"}");
            return new ChatResponseDTO(null,
                    "Não consegui concluir sua solicitação agora. Tente novamente ou escolha Falar com atendente para continuar nesta conversa.",
                    List.of(), null, List.of(), List.of(resultado), List.of(ChatPedidoOperacional.acaoHumana()));
        }
    }

    private List<ToolDefinition> tools(String mensagem,
                                       List<ChatMessageDTO> contexto,
                                       boolean possuiContextoEstruturadoTarifas,
                                       String tipoViagemContexto,
                                       ChatConfiancaDecisaoIa decisao) throws IOException {
        if (decisao != null && decisao.isAplicada() && decisao.possuiFerramenta()) {
            return switch (decisao.getFerramenta()) {
                case ChatConfiancaDecisaoIaService.TOOL_MELHORES_TARIFAS_IDA_VOLTA ->
                        List.of(ToolSchemas.searchCheapestRoundtripAirfares());
                case ChatConfiancaDecisaoIaService.TOOL_MELHORES_TARIFAS_IDA ->
                        List.of(ToolSchemas.searchCheapestAirfares());
                case ChatConfiancaDecisaoIaService.TOOL_PESQUISAR_VOOS ->
                        List.of(ToolSchemas.searchFlights());
                case ChatConfiancaDecisaoIaService.TOOL_PESQUISAR_HOTEIS ->
                        List.of(ToolSchemas.searchHotels());
                case ChatConfiancaDecisaoIaService.TOOL_MELHOR_OFERTA_PACOTE ->
                        List.of(ToolSchemas.searchCheapestPackages());
                default -> List.of();
            };
        }
        if (chatService.isConsultaMelhorPacote(mensagem)) {
            return List.of(ToolSchemas.searchCheapestPackages());
        }
        if (chatService.isConsultaMelhorTarifaAereaIdaVolta(
                mensagem, contexto, possuiContextoEstruturadoTarifas,
                tipoViagemContexto)) {
            return List.of(ToolSchemas.searchCheapestRoundtripAirfares());
        }
        if (chatService.isConsultaMelhorTarifaAerea(
                mensagem, contexto, possuiContextoEstruturadoTarifas)) {
            return List.of(ToolSchemas.searchCheapestAirfares());
        }
        String tipoConsulta = chatService.identificarTipoConsultaViagem(mensagem);
        if ("aereo".equals(tipoConsulta)) {
            return List.of(ToolSchemas.searchFlights());
        }
        if ("hotel".equals(tipoConsulta)) {
            return List.of(ToolSchemas.searchHotels());
        }
        return List.of();
    }

    private void adicionarMemoriasDecisao(List<ChatMessageDTO> messages,
                                           ChatConfiancaDecisaoIa decisao) {
        if (decisao == null || !decisao.isAplicada() || decisao.getMemorias() == null) {
            return;
        }
        Set<Integer> adicionadas = new LinkedHashSet<>();
        for (ChatIntencaoRuntimeDto.Memoria memoria : decisao.getMemorias()) {
            if (memoria == null || memoria.getCodgMemoria() == null
                    || isBlank(memoria.getTexto())
                    || !adicionadas.add(memoria.getCodgMemoria())) {
                continue;
            }
            messages.add(new ChatMessageDTO(
                    "system",
                    "Conhecimento autorizado para a intencao "
                            + decisao.getIntencao() + ": " + memoria.getTexto().trim()));
        }
    }

    private void marcarResultadoIa(ChatConfiancaDecisaoIa decisao,
                                   ChatResponseDTO resposta) {
        boolean possuiResultado = resposta != null && (
                !isBlank(resposta.content())
                        || (resposta.toolCalls() != null && !resposta.toolCalls().isEmpty())
                        || (resposta.actions() != null && !resposta.actions().isEmpty())
                        || (resposta.keywords() != null && !resposta.keywords().isEmpty()));
        decisao.setStatusResultado(possuiResultado ? "SUCESSO" : "FALLBACK");
        decisao.setErroCodigo(null);
    }

    private void compararConfiguracao(Conversa conversa, Mensagem mensagem, SessaoChatResponse sessao,
            ChatConfiancaDecisaoIa decisao, ChatV2Plan plano, PerguntarConfiaRequest request,
            List<DepartamentoUnidade> departamentos) {
        if (configuracaoShadow == null) return;
        try {
            configuracaoShadow.observar(conversa == null ? null : conversa.getId(),
                    mensagem == null ? null : mensagem.getId(), baseMemoria(sessao),
                    codgUnidadeMemoria(sessao, conversa), decisao, plano,
                    Boolean.TRUE.equals(request.getEncaminharAtendente()), departamentos,
                    request.getCodgUsuario(),
                    sessao.getAgencia() == null ? null : sessao.getAgencia().getCodgAgencia(),
                    // ConfIA Geral is a persistence linkage, not evidence of a human handoff.
                    request.getMensagem(), conversa != null && conversa.getAtendenteResponsavelCodgUsuario() == null
                            && (conversa.getStatus() == StatusConversa.NOVA
                            || conversa.getStatus() == StatusConversa.AGUARDANDO_SOLICITANTE));
        } catch (RuntimeException ex) {
            java.util.logging.Logger.getLogger(ChatConfiancaIaService.class.getName())
                    .warning("IA_CONFIG_SHADOW_DESCARTADO: resposta atual preservada.");
        }
    }

    private void registrarAuditoriaDecisao(
            Conversa conversa,
            Mensagem mensagemUsuario,
            SessaoChatResponse sessao,
            ChatConfiancaDecisaoIa decisao,
            PerguntarConfiaRequest request,
            ChatConfiancaIaResponse response,
            long inicioTurno) {
        long duracaoTotalMs = Math.max(0L,
                (System.nanoTime() - inicioTurno) / 1_000_000L);
        if (response == null || response.getMensagemBot() == null) {
            decisao.setStatusResultado("ERRO");
            // Preservar a causa operacional ja conhecida; persistencia e verificada pelo monitor.
            if (isBlank(decisao.getErroCodigo())) decisao.setErroCodigo("RESPOSTA_NAO_PERSISTIDA");
        }
        chatIaDecisaoAuditService.registrar(
                conversa == null ? null : conversa.getId(),
                mensagemUsuario == null ? null : mensagemUsuario.getId(),
                codgUnidadeMemoria(sessao, conversa),
                baseMemoria(sessao),
                decisao,
                response != null && response.isSugerirAtendente(),
                response != null && response.isAtendenteSolicitado(),
                response != null && response.isAtendenteSolicitado()
                        && request != null ? request.getDepartamentoUnidadeId() : null,
                duracaoTotalMs);
    }

    private List<ChatActionDTO> mesclarAcoes(List<ChatActionDTO> primeiras,
                                             List<ChatActionDTO> adicionais) {
        List<ChatActionDTO> resultado = new ArrayList<>();
        if (primeiras != null) {
            resultado.addAll(primeiras);
        }
        if (adicionais == null) {
            return resultado;
        }
        for (ChatActionDTO action : adicionais) {
            if (action == null) {
                continue;
            }
            boolean duplicada = resultado.stream()
                    .filter(Objects::nonNull)
                    .anyMatch(item -> Objects.equals(item.code(), action.code())
                            && Objects.equals(item.localizador(), action.localizador()));
            if (!duplicada) {
                resultado.add(action);
            }
        }
        return resultado;
    }

    private List<ChatMessageDTO> converterHistorico(List<Mensagem> historico, Integer codgUsuario) {
        if (historico == null || historico.isEmpty()) {
            return new ArrayList<>();
        }
        return historico.stream()
                .filter(Objects::nonNull)
                .filter(item -> !isBlank(item.getConteudo()))
                .map(item -> new ChatMessageDTO(roleHistorico(item, codgUsuario), item.getConteudo()))
                .collect(Collectors.toList());
    }

    private Map<String, Object> extrairContextoLocalMelhoresTarifas(
            List<Mensagem> historico) {
        if (historico == null || historico.isEmpty()) {
            return Map.of();
        }
        for (int i = historico.size() - 1; i >= 0; i--) {
            Mensagem mensagem = historico.get(i);
            if (mensagem == null || mensagem.getRemetenteTipo() != RemetenteTipo.BOT) {
                continue;
            }
            if (isBlank(mensagem.getConteudoJson())) {
                return Map.of();
            }
            try {
                JsonNode raiz = objectMapper.readTree(mensagem.getConteudoJson());
                JsonNode payloadIdaVolta = raiz.path("melhoresTarifasAereasIdaVolta");
                if (payloadIdaVolta.isObject()
                        && "chat.melhores-tarifas-aereas-ida-volta.v1".equals(
                                payloadIdaVolta.path("schema").asText())) {
                    Map<String, Object> contexto = contextoIdaVolta(payloadIdaVolta);
                    return contexto.containsKey("origem") && contexto.containsKey("destino")
                            ? contexto
                            : Map.of();
                }
                JsonNode payload = raiz.path("melhoresTarifasAereas");
                if (!payload.isObject() || !"chat.melhores-tarifas-aereas.v1".equals(
                        payload.path("schema").asText())) {
                    return Map.of();
                }
                Map<String, Object> contexto = new LinkedHashMap<>();
                contexto.put("tipoViagem", "somente_ida");
                copiarIataContexto(payload, contexto, "origem");
                copiarIataContexto(payload, contexto, "destino");
                copiarCabineContexto(payload, contexto);
                copiarDataContexto(payload, contexto, "periodoInicio");
                copiarDataContexto(payload, contexto, "periodoFim");
                copiarModoContexto(payload, contexto);
                int quantidade = payload.path("quantidadeAplicada").asInt(0);
                if (quantidade >= 1 && quantidade <= 10) {
                    contexto.put("limiteAlternativas", quantidade);
                }
                if (contexto.containsKey("origem") && contexto.containsKey("destino")) {
                    return contexto;
                }
            } catch (Exception ignored) {
                // Historico legado ou malformado nao deve bloquear a conversa.
            }
            return Map.of();
        }
        return Map.of();
    }

    private Map<String, Object> contextoIdaVolta(JsonNode payload) {
        Map<String, Object> contexto = new LinkedHashMap<>();
        contexto.put("tipoViagem", "ida_volta");
        copiarIataContexto(payload, contexto, "origem");
        copiarIataContexto(payload, contexto, "destino");
        copiarCabineContexto(payload, contexto);
        copiarDataContexto(payload, contexto, "dataIdaInicio");
        copiarDataContexto(payload, contexto, "dataIdaFim");
        copiarDataContexto(payload, contexto, "dataVoltaInicio");
        copiarDataContexto(payload, contexto, "dataVoltaFim");
        if (contexto.containsKey("dataIdaInicio")) {
            contexto.put("periodoInicio", contexto.get("dataIdaInicio"));
        }
        if (contexto.containsKey("dataIdaFim")) {
            contexto.put("periodoFim", contexto.get("dataIdaFim"));
        }
        copiarInteiroContexto(payload, contexto, "duracaoMinimaDias", 1, 365);
        copiarInteiroContexto(payload, contexto, "duracaoMaximaDias", 1, 365);
        copiarInteiroContexto(payload, contexto, "quantidadeAplicada", 1, 10,
                "limiteAlternativas");
        String politica = payload.path("politicaCompanhia").asText("")
                .toLowerCase(Locale.ROOT);
        if (List.of("comparar", "mesma", "diferentes").contains(politica)) {
            contexto.put("politicaCompanhia", politica);
        }
        String modo = payload.path("modoResposta").asText("").toLowerCase(Locale.ROOT);
        if (List.of("resumo", "alternativas", "companhias").contains(modo)) {
            contexto.put("modoResposta", modo);
        }
        return contexto;
    }

    private void copiarInteiroContexto(JsonNode payload,
                                       Map<String, Object> contexto,
                                       String campo,
                                       int minimo,
                                       int maximo) {
        copiarInteiroContexto(payload, contexto, campo, minimo, maximo, campo);
    }

    private void copiarInteiroContexto(JsonNode payload,
                                       Map<String, Object> contexto,
                                       String campo,
                                       int minimo,
                                       int maximo,
                                       String destino) {
        if (!payload.path(campo).canConvertToInt()) {
            return;
        }
        int valor = payload.path(campo).asInt();
        if (valor >= minimo && valor <= maximo) {
            contexto.put(destino, valor);
        }
    }

    private void copiarIataContexto(JsonNode payload,
                                    Map<String, Object> contexto,
                                    String campo) {
        String iata = payload.path(campo).asText("").trim().toUpperCase(Locale.ROOT);
        if (iata.matches("[A-Z]{3}")) {
            contexto.put(campo, iata);
        }
    }

    private void copiarCabineContexto(JsonNode payload,
                                      Map<String, Object> contexto) {
        String cabine = payload.path("cabine").asText("").trim().toUpperCase(Locale.ROOT);
        if (cabine.matches("[YWCF]")) {
            contexto.put("cabine", cabine);
        }
    }

    private void copiarDataContexto(JsonNode payload,
                                    Map<String, Object> contexto,
                                    String campo) {
        String valor = payload.path(campo).asText(null);
        if (valor == null) {
            return;
        }
        try {
            contexto.put(campo, LocalDate.parse(valor).toString());
        } catch (RuntimeException ignored) {
            // Ignora datas legadas invalidas.
        }
    }

    private void copiarModoContexto(JsonNode payload,
                                    Map<String, Object> contexto) {
        String modo = payload.path("modoResposta").asText("").toLowerCase(Locale.ROOT);
        if (List.of("resumo", "alternativas", "cabines", "mensal").contains(modo)) {
            contexto.put("modoResposta", modo);
        }
    }

    private String roleHistorico(Mensagem mensagem, Integer codgUsuario) {
        if (mensagem.getRemetenteTipo() == RemetenteTipo.BOT) {
            return "assistant";
        }
        if (mensagem.getRemetenteTipo() == RemetenteTipo.SISTEMA) {
            return "system";
        }
        return Objects.equals(mensagem.getRemetenteCodgUsuario(), codgUsuario) ? "user" : "assistant";
    }

    private boolean deveSugerirAtendente(String pergunta, String resposta) {
        String texto = normalizar((pergunta == null ? "" : pergunta) + " " + (resposta == null ? "" : resposta));
        return texto.contains("falar com atendente")
                || texto.contains("atendente humano")
                || texto.contains("nao consegui")
                || texto.contains("nao posso")
                || texto.contains("encaminhar")
                || texto.contains("reembolso")
                || texto.contains("cancelamento")
                || texto.contains("estorno");
    }

    private String assuntoOuPadrao(PerguntarConfiaRequest request) {
        if (!isBlank(request.getAssunto())) {
            return request.getAssunto().trim();
        }
        if (!isBlank(request.getMensagem())) {
            return request.getMensagem().trim().length() > 80
                    ? request.getMensagem().trim().substring(0, 80)
                    : request.getMensagem().trim();
        }
        return "Atendimento ConfIA";
    }

    private String metadadosInicioConfia(PerguntarConfiaRequest request,
                                         SugestaoRoteamento roteamento) {
        return metadadosContextoConfia(
                null,
                request,
                roteamento,
                roteamento.intencao(),
                roteamento.topicos());
    }

    private String metadadosContextoConfia(String metadadosAtuais,
                                           PerguntarConfiaRequest request,
                                           SugestaoRoteamento roteamento,
                                           String intencao,
                                           List<String> topicos) {
        try {
            ObjectNode dados = objectMapper.createObjectNode();
            if (!isBlank(metadadosAtuais)) {
                JsonNode existente = objectMapper.readTree(metadadosAtuais);
                if (existente != null && existente.isObject()) {
                    dados.setAll((ObjectNode) existente);
                }
            }
            dados.put("origem", "CONFIA");
            dados.put("prioridade", Objects.toString(
                    request.getPrioridade() == null
                            ? PrioridadeConversa.NORMAL
                            : request.getPrioridade()));
            dados.put("intencaoAtual", isBlank(intencao) ? "orientacao_geral" : intencao);
            var topicosNode = dados.putArray("topicos");
            mesclarTopicos(topicos, null).forEach(topicosNode::add);
            dados.put("roteamentoUltimoMotivo", roteamento.motivo());
            if (roteamento.departamento() != null) {
                dados.put("departamentoSugeridoId", roteamento.departamento().getId());
                dados.put("departamentoSugerido", roteamento.departamento().getNomeExibicao());
                dados.put("departamentoSugeridoConfianca", roteamento.confianca());
            }
            return objectMapper.writeValueAsString(dados);
        } catch (Exception e) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("origem", "CONFIA");
            fallback.put("intencaoAtual", isBlank(intencao) ? "orientacao_geral" : intencao);
            fallback.put("topicos", topicos == null ? List.of() : topicos);
            try {
                return objectMapper.writeValueAsString(fallback);
            } catch (JsonProcessingException ignored) {
                return "{\"origem\":\"CONFIA\"}";
            }
        }
    }

    private String metadadosPilotoTi(String existente, ChatIaTiRespostaService.Resultado resultado) {
        // Replace the previous turn's state even outside the pilot, avoiding stale applied=true.
        if (resultado == null && (existente == null || !existente.contains("confiaTiResposta"))) return existente;
        try {
            JsonNode parsed = isBlank(existente) ? objectMapper.createObjectNode() : objectMapper.readTree(existente);
            ObjectNode dados = parsed.isObject() ? (ObjectNode) parsed : objectMapper.createObjectNode();
            if (resultado == null) dados.remove("confiaTiResposta");
            else dados.set("confiaTiResposta", objectMapper.valueToTree(resultado.auditoria()));
            return objectMapper.writeValueAsString(dados);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Nao foi possivel registrar o estado do piloto TI", ex);
        }
    }

    private String metadadosV2(String existente, ChatV2Plan plano) {
        if (plano == null) return existente;
        try {
            JsonNode parsed = isBlank(existente) ? objectMapper.createObjectNode() : objectMapper.readTree(existente);
            ObjectNode dados = parsed.isObject() ? (ObjectNode) parsed : objectMapper.createObjectNode();
            dados.set("confiaV2", objectMapper.valueToTree(plano));
            return objectMapper.writeValueAsString(dados);
        } catch (JsonProcessingException ex) { throw new IllegalStateException("Nao foi possivel persistir o contexto V2", ex); }
    }

    private String metadadosClassificacaoSombra(String metadadosAtuais,
                                                String intencaoAtual,
                                                ChatIntencaoClassificacao sombra) {
        if (sombra == null || !sombra.possuiResultadoObservavel()) {
            return metadadosAtuais;
        }
        try {
            ObjectNode dados = objectMapper.createObjectNode();
            if (!isBlank(metadadosAtuais)) {
                JsonNode existente = objectMapper.readTree(metadadosAtuais);
                if (existente != null && existente.isObject()) {
                    dados.setAll((ObjectNode) existente);
                }
            }
            ObjectNode classificacao = dados.putObject("classificacaoIntencaoShadow");
            classificacao.put("modo", "SHADOW");
            classificacao.put("fonte", sombra.getFonte());
            classificacao.put("status", sombra.getStatus());
            if (sombra.getIntencaoId() == null) {
                classificacao.putNull("intencaoId");
            } else {
                classificacao.put("intencaoId", sombra.getIntencaoId());
            }
            if (sombra.getCodigo() == null) {
                classificacao.putNull("intencao");
            } else {
                classificacao.put("intencao", sombra.getCodigo());
            }
            classificacao.put("nome", sombra.getNome());
            classificacao.put("score", sombra.getScore());
            classificacao.put("segundoScore", sombra.getSegundoScore());
            classificacao.put("confianca", sombra.getConfianca());
            classificacao.put("intencaoAtual", intencaoAtual);
            classificacao.put("coincideComAtual",
                    sombra.getCodigo() != null
                            && sombra.getCodigo().equalsIgnoreCase(
                            Objects.toString(intencaoAtual, "")));
            var positivos = classificacao.putArray("termosPositivos");
            sombra.getTermosPositivos().forEach(positivos::add);
            var negativos = classificacao.putArray("termosNegativos");
            sombra.getTermosNegativos().forEach(negativos::add);
            ObjectNode recuperacao = classificacao.putObject("recuperacaoMemoriaShadow");
            recuperacao.put("status", sombra.getStatusRecuperacaoMemoria());
            List<Integer> memoriasRecuperadas = sombra.getMemoriasRecuperadas() == null
                    ? List.of() : sombra.getMemoriasRecuperadas();
            recuperacao.put("quantidade", memoriasRecuperadas.size());
            var memoriaIds = recuperacao.putArray("memoriaIds");
            memoriasRecuperadas.forEach(memoriaIds::add);
            return objectMapper.writeValueAsString(dados);
        } catch (Exception ex) {
            return metadadosAtuais;
        }
    }

    private String metadadosDecisaoIa(String metadadosAtuais,
                                      ChatConfiancaDecisaoIa decisao) {
        if (decisao == null) {
            return metadadosAtuais;
        }
        try {
            ObjectNode dados = objectMapper.createObjectNode();
            if (!isBlank(metadadosAtuais)) {
                JsonNode existente = objectMapper.readTree(metadadosAtuais);
                if (existente != null && existente.isObject()) {
                    dados.setAll((ObjectNode) existente);
                }
            }
            ObjectNode node = dados.putObject("decisaoIa");
            node.put("unificadaHabilitada", decisao.isUnificadaHabilitada());
            node.put("canarioHabilitado", decisao.isCanarioHabilitado());
            node.put("canarioElegivel", decisao.isCanarioElegivel());
            var escopoCanario = node.putArray("escopoCanario");
            if (decisao.getEscopoCanario() != null) {
                decisao.getEscopoCanario().forEach(escopoCanario::add);
            }
            node.put("aplicada", decisao.isAplicada());
            node.put("modo", decisao.getModo());
            node.put("status", decisao.getStatus());
            node.put("fonte", decisao.getFonte());
            if(decisao.getVersao()!=null)node.put("versao",decisao.getVersao());
            node.put("intencao", decisao.getIntencao());
            node.put("intencaoLegada", decisao.getIntencaoLegada());
            if (decisao.getAcao() == null) {
                node.putNull("acao");
            } else {
                node.put("acao", decisao.getAcao());
            }
            if (decisao.getFerramenta() == null) {
                node.putNull("ferramenta");
            } else {
                node.put("ferramenta", decisao.getFerramenta());
            }
            node.put("motivo", decisao.getMotivo());
            if (decisao.getDepartamento() != null) {
                node.put("departamentoSugeridoId", decisao.getDepartamento().getId());
                node.put("departamentoSugeridoConfianca", decisao.getDepartamentoConfianca());
            }
            var topicos = node.putArray("topicos");
            if (decisao.getTopicos() != null) {
                decisao.getTopicos().forEach(topicos::add);
            }
            var memorias = node.putArray("memoriaIds");
            if (decisao.getMemorias() != null) {
                decisao.getMemorias().stream()
                        .map(ChatIntencaoRuntimeDto.Memoria::getCodgMemoria)
                        .filter(Objects::nonNull)
                        .distinct()
                        .forEach(memorias::add);
            }
            return objectMapper.writeValueAsString(dados);
        } catch (Exception ex) {
            return metadadosAtuais;
        }
    }

    private List<String> mesclarTopicos(List<String> topicos, List<String> keywords) {
        Set<String> resultado = new LinkedHashSet<>();
        adicionarTopicosNormalizados(resultado, topicos);
        adicionarTopicosNormalizados(resultado, keywords);
        return new ArrayList<>(resultado);
    }

    private void adicionarTopicosNormalizados(Set<String> destino, List<String> valores) {
        if (valores == null) {
            return;
        }
        for (String valor : valores) {
            String normalizado = normalizar(valor).trim()
                    .replaceAll("[^a-z0-9]+", "_")
                    .replaceAll("^_+|_+$", "");
            if (!normalizado.isEmpty()) {
                destino.add(normalizado.length() <= 60
                        ? normalizado
                        : normalizado.substring(0, 60));
            }
        }
    }


    private String extrairJsonPesquisaViagem(String conteudo) {
        JsonNode json = lerJsonRespostaConfia(conteudo);
        if (!isRespostaAereo(json) && !isRespostaHotel(json)) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(json);
        } catch (JsonProcessingException e) {
            return json.toString();
        }
    }

    private JsonNode lerJsonRespostaConfia(String conteudo) {
        if (isBlank(conteudo)) {
            return null;
        }
        try {
            String jsonLimpo = conteudo
                    .replace("<br/>", "")
                    .replace("<br>", "")
                    .replace("Segue Json Completo.", "")
                    .trim();
            int inicio = jsonLimpo.indexOf('{');
            int fim = jsonLimpo.lastIndexOf('}');
            if (inicio >= 0 && fim > inicio) {
                jsonLimpo = jsonLimpo.substring(inicio, fim + 1);
            }
            return objectMapper.readTree(jsonLimpo);
        } catch (Exception ex) {
            return null;
        }
    }

    private boolean isRespostaAereo(JsonNode json) {
        if (json == null || json.isMissingNode() || !json.isObject()) {
            return false;
        }
        String tipo = textoJson(json, "tipo");
        if ("hotel".equalsIgnoreCase(tipo)) {
            return false;
        }
        if ("aereo".equalsIgnoreCase(tipo) || "voo".equalsIgnoreCase(tipo)) {
            return true;
        }
        return "OK".equalsIgnoreCase(textoJson(json, "status"))
                && isTextoJson(json, "origem")
                && isTextoJson(json, "destino")
                && (isTextoJson(json, "dataIda") || isTextoJson(json, "mesIda"));
    }

    private boolean isRespostaHotel(JsonNode json) {
        if (json == null || json.isMissingNode() || !json.isObject()) {
            return false;
        }
        String tipo = textoJson(json, "tipo");
        if ("hotel".equalsIgnoreCase(tipo)) {
            return true;
        }
        if ("OK".equalsIgnoreCase(textoJson(json, "statusHotel"))) {
            return true;
        }
        return isTextoJson(json, "dataEntrada")
                && isTextoJson(json, "dataSaida")
                && isTextoJson(json, "nomeCidade");
    }

    private boolean isTextoJson(JsonNode json, String campo) {
        String valor = textoJson(json, campo);
        return valor != null && !valor.trim().isEmpty();
    }

    private String textoJson(JsonNode json, String campo) {
        if (json == null || !json.has(campo) || json.path(campo).isNull()) {
            return null;
        }
        return json.path(campo).asText(null);
    }
    private JsonNode extrairPayloadReservasRecentes(ChatResponseDTO response) {
        if (response == null || response.history() == null) {
            return null;
        }
        List<ChatMessageDTO> history = response.history();
        for (int i = history.size() - 1; i >= 0; i--) {
            ChatMessageDTO message = history.get(i);
            if (message == null || !"system".equals(message.role())) {
                continue;
            }
            JsonNode json = lerJsonRespostaConfia(message.content());
            if (json != null
                    && "chat.reservas-recentes.v1".equals(json.path("schema").asText())
                    && json.path("reservasRecentes").isObject()) {
                return json;
            }
        }
        return null;
    }

    private Map<String, Object> extrairPayloadMelhoresTarifasAereas(
            ChatResponseDTO response) {
        if (response == null || response.toolCalls() == null) {
            return null;
        }
        for (int i = response.toolCalls().size() - 1; i >= 0; i--) {
            var toolCall = response.toolCalls().get(i);
            if (toolCall == null
                    || !("search_cheapest_airfares".equals(toolCall.name())
                    || "search_cheapest_roundtrip_airfares".equals(toolCall.name()))
                    || toolCall.arguments() == null) {
                continue;
            }
            Object schema = toolCall.arguments().get("schema");
            if ("chat.melhores-tarifas-aereas.v1".equals(schema)
                    || "chat.melhores-tarifas-aereas-ida-volta.v1".equals(schema)) {
                return new LinkedHashMap<>(toolCall.arguments());
            }
        }
        return null;
    }

    private String respostaReservasRecentesOuFallback(JsonNode payload) {
        if (payload == null) {
            return fallbackConfia();
        }
        JsonNode recentes = payload.path("reservasRecentes");
        String status = recentes.path("status").asText("OK");
        String mensagem = recentes.path("mensagem").asText(null);
        if (!"OK".equalsIgnoreCase(status)) {
            return isBlank(mensagem)
                    ? "Nao foi possivel consultar as reservas recentes agora. Tente novamente."
                    : mensagem;
        }
        int quantidade = recentes.path("quantidade").asInt(0);
        if (quantidade == 0) {
            return isBlank(mensagem)
                    ? "Nao encontrei reservas aereas recentes para sua agencia."
                    : mensagem;
        }
        return quantidade == 1
                ? "Encontrei 1 reserva recente da sua agencia."
                : "Encontrei " + quantidade + " reservas recentes da sua agencia.";
    }

    private String metadadosRespostaConfia(
            ChatConfiancaIaResponse response,
            JsonNode payloadReservasRecentes,
            Map<String, Object> payloadMelhoresTarifasAereas) {
        Map<String, Object> dados = new HashMap<>();
        dados.put("origem", "CONFIA");
        dados.put("sugerirAtendente", response.isSugerirAtendente());
        dados.put("acaoSolicitada", response.getAcaoSolicitada());
        dados.put("actions", response.getActions());
        if (payloadReservasRecentes != null) {
            dados.put("schema", payloadReservasRecentes.path("schema").asText());
            dados.put("reservasRecentes", objectMapper.convertValue(
                    payloadReservasRecentes.path("reservasRecentes"), Object.class));
        }
        if (payloadMelhoresTarifasAereas != null) {
            Object schema = payloadMelhoresTarifasAereas.get("schema");
            if ("chat.melhores-tarifas-aereas-ida-volta.v1".equals(schema)) {
                dados.put("melhoresTarifasAereasIdaVolta", payloadMelhoresTarifasAereas);
            } else {
                dados.put("melhoresTarifasAereas", payloadMelhoresTarifasAereas);
            }
        }
        try {
            return objectMapper.writeValueAsString(dados);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private String fallbackConfia() {
        return "Nao consegui responder isso com seguranca agora. Posso encaminhar para um atendente humano.";
    }

    private String idErp(SessaoChatResponse sessao) {
        if (sessao.getAgencia() != null && !isBlank(sessao.getAgencia().getCodgSistemaBackoffice())) {
            return sessao.getAgencia().getCodgSistemaBackoffice();
        }
        return null;
    }

    private void validarPergunta(PerguntarConfiaRequest request) {
        if (request == null || request.getCodgUsuario() == null) {
            throw regra("Informe o usuario.");
        }
        if (isBlank(request.getMensagem())) {
            throw regra("Informe a mensagem.");
        }
        if(Boolean.TRUE.equals(request.getEncaminharAtendente())&&request.getDepartamentoUnidadeId()==null) {
            throw regra("Confirme a equipe sugerida ou selecione o departamento desejado antes de encaminhar.");
        }
    }

    private RegraDeNegocioException regra(String mensagem) {
        return new RegraDeNegocioException(400, mensagem);
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private String normalizar(String value) {
        if (value == null) {
            return "";
        }
        String semAcento = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return semAcento.toLowerCase(Locale.ROOT);
    }
}
