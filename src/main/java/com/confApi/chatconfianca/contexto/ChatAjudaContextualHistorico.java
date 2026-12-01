package com.confApi.chatconfianca.contexto;

import com.confApi.chatconfianca.dto.enums.RemetenteTipo;
import com.confApi.chatconfianca.dto.enums.StatusMensagem;
import com.confApi.chatconfianca.dto.model.Mensagem;
import com.confApi.chatconfianca.reservas.ChatReservaConsultaContexto;
import com.confApi.chatgpt.dto.ChatResponseDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Objects;

/** Referencia minima de tarefa: nenhum documento, URL, credencial ou dado da tela e fonte de verdade. */
public final class ChatAjudaContextualHistorico {
    public static final String SCHEMA="chat.ajuda-contextual.v1";
    private static final long TTL=30*60_000L;
    private ChatAjudaContextualHistorico() { }

    public static JsonNode payload(ChatResponseDTO resposta,ObjectMapper mapper) {
        if(resposta==null||resposta.history()==null)return null;
        for(var h:resposta.history())if(h!=null&&"system".equals(h.role())&&h.content()!=null&&h.content().length()<131072)try {
            JsonNode j=mapper.readTree(h.content());
            if(SCHEMA.equals(j.path("schema").asText()))return j;
        }catch(Exception ignored){ }
        return null;
    }

    public static String anexar(String original,ChatResponseDTO resposta,ObjectMapper mapper) {
        JsonNode payload=payload(resposta,mapper);
        if(payload==null)return original;
        try {
            JsonNode parsed=original==null||original.isBlank()?null:mapper.readTree(original);
            ObjectNode root=parsed instanceof ObjectNode?(ObjectNode)parsed:mapper.createObjectNode();
            root.set("ajudaContextual",payload);return mapper.writeValueAsString(root);
        }catch(Exception ex){throw new IllegalStateException("Falha ao registrar referencia da ajuda contextual.",ex);}
    }

    public static ChatRecursoReferenciaDTO recuperar(List<Mensagem> historico,Long conversa,Integer agencia,Integer usuario,ObjectMapper mapper) {
        if(historico==null||conversa==null||agencia==null||usuario==null)return null;
        for(int i=historico.size()-1,limite=Math.max(0,historico.size()-80);i>=limite;i--) {
            Mensagem m=historico.get(i);if(m==null)continue;
            if(!Objects.equals(conversa,m.getConversaId()) || excluida(m))return null;
            if(m.getRemetenteTipo()==RemetenteTipo.USUARIO) {
                if(!Objects.equals(usuario,m.getRemetenteCodgUsuario()))return null;
                if(neutra(m.getConteudo()))continue;
                return null; // Nao ressuscitar contexto antes de um turno sem resposta.
            }
            if(m.getRemetenteTipo()!=RemetenteTipo.BOT)return null;
            try {
                String json=m.getConteudoJson();
                if(json==null||json.length()>131072)return null;
                JsonNode n=mapper.readTree(json).path("ajudaContextual");
                if(n.isMissingNode()){if(neutra(m.getConteudo()))continue;return null;}
                long idade=System.currentTimeMillis()-n.path("atualizadoEm").asLong(0);
                if(!SCHEMA.equals(n.path("schema").asText())||!preservaReferencia(n)
                        ||n.path("conversa").asLong()!=conversa||n.path("agencia").asInt()!=agencia
                        ||n.path("usuario").asInt()!=usuario||idade<0||idade>TTL||!n.path("recurso").isObject())return null;
                ChatRecursoReferenciaDTO ref=mapper.treeToValue(n.path("recurso"),ChatRecursoReferenciaDTO.class);
                ChatContextoClienteDTO ctx=new ChatContextoClienteDTO();ctx.setCanal("WEB");
                ctx.setTela("FATURA".equals(ref.getTipo())?"FATURA_DETALHE":"RESERVA_AEREA");ctx.setRecurso(ref);
                return ChatContextoClienteContrato.validar(ctx).getRecurso();
            }catch(Exception ex){return null;}
        }
        return null;
    }

    static ChatRecursoReferenciaDTO recuperarComConsultaReserva(List<Mensagem> historico, Long conversa,
            Integer agencia, Integer usuario, ObjectMapper mapper) {
        var referencia = recuperar(historico, conversa, agencia, usuario, mapper);
        if (referencia != null) return referencia;
        if (historico == null || conversa == null || agencia == null || usuario == null) return null;

        for (int i = historico.size() - 1, limite = Math.max(0, historico.size() - 80); i >= limite; i--) {
            Mensagem mensagem = historico.get(i);
            if (mensagem == null) continue;
            if (!Objects.equals(conversa, mensagem.getConversaId()) || excluida(mensagem)) return null;
            if (mensagem.getRemetenteTipo() == RemetenteTipo.USUARIO
                    && Objects.equals(usuario, mensagem.getRemetenteCodgUsuario()) && neutra(mensagem.getConteudo()))
                continue;
            if (mensagem.getRemetenteTipo() != RemetenteTipo.BOT) return null;
            try {
                String json = mensagem.getConteudoJson();
                if (json == null || json.length() > 1_000_000) return null;
                JsonNode raiz = mapper.readTree(json);
                if (raiz.has("ajudaContextual")) return null;
                JsonNode consulta = raiz.path("consultaReservas");
                if (consulta.isMissingNode() && neutra(mensagem.getConteudo())) continue;
                if (!"DADOS_CONSULTADOS".equals(consulta.path("statusConsulta").asText())) return null;

                var estado = ChatReservaConsultaContexto.recuperar(
                        historico, conversa, agencia.longValue(), usuario.longValue(), mapper);
                Integer id = estado == null ? null : estado.getSelecionadaId();
                if (id == null || id <= 0) return null;
                var reserva = new ChatRecursoReferenciaDTO();
                reserva.setTipo("RESERVA_AEREA");
                reserva.setId(Integer.toString(id));
                return reserva;
            } catch (Exception ex) {
                return null;
            }
        }
        return null;
    }

    private static boolean preservaReferencia(JsonNode contexto) {
        String resultado = contexto.path("resultadoTarefa").asText();
        return "DADOS_CONSULTADOS".equals(resultado)
                || "RESERVA_AEREA".equals(contexto.path("recurso").path("tipo").asText())
                && "aereo.regra_tarifaria".equals(contexto.path("intencao").asText())
                && ("ERRO_INTEGRACAO".equals(resultado) || "SEM_REGRAS".equals(resultado));
    }

    private static boolean excluida(Mensagem mensagem) {
        return mensagem.getExcluidaEm() != null || mensagem.getStatus() == StatusMensagem.EXCLUIDA;
    }

    private static boolean neutra(String texto) {
        String t=com.confApi.chatconfianca.reservas.ChatReservaConsultaParser.normalizar(texto);
        return t.matches("(?:obrigad[oa]|muito obrigad[oa]|de nada|disponha|ok|certo|por nada)[.! ]*");
    }
}
