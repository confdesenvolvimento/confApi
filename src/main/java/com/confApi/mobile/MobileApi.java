package com.confApi.mobile;

import com.confApi.recebimento.PagamentoRedeEmConferencia;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.core.io.InputStreamResource;
import javax.servlet.http.HttpServletRequest;
import java.io.*;
import java.util.*;

@RestController
@RequestMapping("/api/mobile")
public class MobileApi {
    private final MobileSessions sessions;private final MobileUpstream upstream;
    private final MobileChatDelegations delegations;
    @org.springframework.beans.factory.annotation.Autowired
    private MobileClientIp clientIp = new MobileClientIp("");
    @org.springframework.beans.factory.annotation.Autowired
    private MobileCarroPlano carroPlano;
    @org.springframework.beans.factory.annotation.Autowired
    private MobileHotelPlano hotelPlano;
    @org.springframework.beans.factory.annotation.Autowired
    private MobileSeguroPlano seguroPlano;
    @org.springframework.beans.factory.annotation.Autowired
    private MobileRodoviario rodoviario;
    public MobileApi(MobileSessions sessions,MobileUpstream upstream,MobileChatDelegations delegations){this.sessions=sessions;this.upstream=upstream;this.delegations=delegations;}

    private static ObjectNode conferenciaPagamento(MobileUpstream.Response response, byte[] bytes) {
        if (bytes.length > 8192 || !response.contentType().toLowerCase(Locale.ROOT).contains("application/json")) return null;
        try {
            JsonNode original = MobileUpstream.JSON.readTree(bytes);
            if (original == null || !PagamentoRedeEmConferencia.CODIGO.equals(original.path("codigo").asText())) return null;
            ObjectNode resultado = MobileUpstream.JSON.createObjectNode();
            resultado.put("codigo", PagamentoRedeEmConferencia.CODIGO);
            resultado.put("mensagem", PagamentoRedeEmConferencia.MENSAGEM);
            JsonNode id = original.path("codgRecebimento");
            if (id.isIntegralNumber() && id.canConvertToInt() && id.intValue() > 0) resultado.put("codgRecebimento", id.intValue());
            String tid = original.path("tid").textValue();
            if (tid != null && tid.matches("[A-Za-z0-9_-]{1,80}")) resultado.put("tid", tid);
            String operacao = response.headers().get("X-Reserva-Operacao-Id");
            if (operacao != null && operacao.matches("[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}")) {
                resultado.put("operacaoId", operacao);
            }
            return resultado;
        } catch (IOException e) {
            return null;
        }
    }

    @GetMapping("/config") public JsonNode config(HttpServletRequest request){sessions.limit("config:"+request.getRemoteAddr(),120,60);return upstream.publicProperties();}
    @PostMapping("/identificar") public Object identify(@RequestBody JsonNode body,HttpServletRequest request){return sessions.start(body.path("login").asText(),null,body.path("deviceId").asText(),request.getRemoteAddr(),body.get("publicJwk"));}
    @PostMapping("/entrar") public Object login(@RequestBody JsonNode body,HttpServletRequest request){return sessions.start(body.path("login").asText(),body.path("password").asText(),body.path("deviceId").asText(),request.getRemoteAddr(),body.get("publicJwk"));}
    @PostMapping("/renovar") public Object renew(@RequestBody JsonNode body,HttpServletRequest request){sessions.limit("renew:"+request.getRemoteAddr(),120,60);return sessions.renew(body.path("refreshToken").asText(),request.getHeader("DPoP"),request.getMethod(),publicUri(request),body.path("renewalId").asText(null));}
    private MobileSessions.Session session(HttpServletRequest request){return sessions.require(request.getHeader("Authorization"),request.getHeader("DPoP"),request.getMethod(),publicUri(request));}
    private String publicUri(HttpServletRequest request) {
        if(request.getHeader("DPoP")==null)return null;
        String path=request.getRequestURI().substring(request.getContextPath().length());
        if(!path.startsWith("/api/mobile/"))throw new MobileFailure(400,"ROTA_INVALIDA");
        // Origin is configured inside the application; client Host/Forwarded headers are not trusted.
        return upstream.settings.initial("confapi")+path.substring(1);
    }
    @PostMapping("/sair") public ResponseEntity<?> close(HttpServletRequest request){sessions.close(session(request));return ResponseEntity.noContent().build();}
    @GetMapping("/perfil") public JsonNode profile(HttpServletRequest request){return sessions.currentProfile(session(request));}
    @PostMapping("/codigo/enviar") public Object send(@RequestBody JsonNode body,HttpServletRequest request){return sessions.sendCode(session(request),body.path("channel").asText("sms"),body.path("copyEmail").asBoolean(false));}
    @PostMapping("/codigo/validar") public Object validate(@RequestBody JsonNode body,HttpServletRequest request){return sessions.validateCode(session(request),body.path("code").asText());}

    @RequestMapping("/services/{service}/**") public ResponseEntity<?> service(@PathVariable String service,HttpServletRequest request)throws IOException {
        var session=session(request);
        String prefix=request.getContextPath()+"/api/mobile/services/"+service+"/";
        String path=request.getRequestURI().substring(prefix.length());String method=request.getMethod();
        // Contratos próprios do login atual. Nunca permitir consulta de outro usuário.
        if("manager".equals(service)&&"GET".equals(method)&&ownLogin(path,"dispositivo/login/",session.login))return ResponseEntity.ok(sessions.device(session));
        byte[] body=request.getInputStream().readNBytes(20_000_001);
        if(body.length>20_000_000)throw new MobileFailure(413,"CORPO_EXCEDIDO");
        if("manager".equals(service)&&"POST".equals(method)&&path.equals("dispositivo/reconhecer")) {
            return ResponseEntity.ok(sessions.recognize(session,MobileUpstream.JSON.readTree(body)));
        }
        if("manager".equals(service)&&"POST".equals(method)&&path.equals("dispositivo/novo")) {
            JsonNode result=sessions.register(session,clientIp.resolve(request),MobileUpstream.JSON.readTree(body));return ResponseEntity.status(result.path("autorizado").asBoolean()?200:202).body(result);
        }
        if("manager".equals(service)&&"GET".equals(method)&&ownLogin(path,"usuario/findByLogin/",session.login)) {
            sessions.requireActive(session);
            return ResponseEntity.ok(MobileUpstream.sanitized(upstream.call("manager","usuario/findByLogin/"+session.login,"GET",null)));
        }
        MobileRoutes.require(service,method,path,request.getQueryString());
        if (!session.primary && "cservice".equals(service) && "POST".equals(method)
                && path.matches("api/token/gerartoken/[^/]+/1") && request.getQueryString() == null) {
            sessions.requirePortalRecovery(session);
        } else sessions.requireActive(session);
        MobileRoutes.ownPath(service,path,request.getQueryString(),session);
        sessions.limit("operation:"+session.login,180,60);
        if("manager".equals(service)&&(path.startsWith("token/")||path.startsWith("tokenNumber/"))) {
            String key=session.profile.path("tokenAcesso").asText("");
            if(key.isBlank())throw new MobileFailure(403,"TOKEN_INDISPONIVEL");
            if(path.startsWith("token/")&&!path.equals("token/"+key))throw new MobileFailure(403,"TOKEN_DE_OUTRO_USUARIO");
            if(path.startsWith("tokenNumber/")) {
                JsonNode owner=upstream.call("manager","token/"+key,"GET",null);
                String id=path.substring(path.lastIndexOf('/')+1);
                if(!owner.path("codgToken").asText().equals(id))throw new MobileFailure(403,"TOKEN_DE_OUTRO_USUARIO");
            }
        }
        String contentType=request.getContentType();
        if(body.length>0&&(contentType==null||!contentType.toLowerCase(Locale.ROOT).startsWith("application/json"))
            &&!("confapi".equals(service)&&Set.of("v1/ai/stt","v1/ai/sttrequest").contains(path)&&contentType!=null&&contentType.startsWith("multipart/form-data")))throw new MobileFailure(415,"FORMATO_INVALIDO");
        JsonNode consultaAerea = null;
        MobileCarroTaxa.Taxa taxaCarro = null;
        String tokenPesquisaCarro = null;
        if(body.length>0&&contentType!=null&&contentType.toLowerCase(Locale.ROOT).startsWith("application/json")) {
            JsonNode input=MobileUpstream.JSON.readTree(body);MobileRoutes.identity(service,method,path,input,session);
            if ("confapi".equals(service) && "POST".equals(method) && "v1/aereo/carregarReserva".equals(path)) {
                consultaAerea = input;
            }
            if ("confapi".equals(service) && "POST".equals(method) && "v1/carro/selecionarCarro".equals(path)
                    && input instanceof ObjectNode selecao && selecao.hasNonNull("taxaExtra")) {
                taxaCarro = MobileCarroTaxa.ler(selecao.remove("taxaExtra"));
                tokenPesquisaCarro = selecao.path("token").asText();
                body = MobileUpstream.JSON.writeValueAsBytes(selecao);
            }
            if("confapi".equals(service)&&"POST".equals(method)&&"v1/carro/reservar".equals(path)
                    &&input!=null&&input.path("reservaCarro").isObject()) {
                // Captura a origem antes do encaminhamento interno, sem confiar em IP enviado pelo app.
                MobileCarroTaxa.validar(input, session);
                ((ObjectNode)input.path("reservaCarro")).put("ipEmissao",request.getRemoteAddr());
                body=MobileUpstream.JSON.writeValueAsBytes(input);
            }
            if("confapi".equals(service)&&"POST".equals(method)&&"v1/carro/cancelarReserva".equals(path)
                    &&input!=null&&input.path("cancelarReservaCarroRequestDTO").isObject()) {
                ((ObjectNode)input.path("cancelarReservaCarroRequestDTO")).put("ip",request.getRemoteAddr());
                body=MobileUpstream.JSON.writeValueAsBytes(input);
            }
            if("hub".equals(service)&&path.equals("api/plantao/senha")&&!session.login.equalsIgnoreCase(input.path("login").asText()))throw new MobileFailure(403,"USUARIO_DIVERGENTE");
            if("cservice".equals(service)&&path.contains("gerartoken/")) {
                var fixed=MobileUpstream.JSON.createObjectNode();fixed.put("usuarioLogin",upstream.settings.secret("cservice-login"));fixed.put("usuarioSenha",upstream.settings.secret("cservice-password"));fixed.put("usuarioLoginAcesso",session.login);body=MobileUpstream.JSON.writeValueAsBytes(fixed);
            }
        }
        if ("confapi".equals(service) && "POST".equals(method)
                && path.matches("v1/(?:hoteis|seguro)/[1-9][0-9]{0,9}/plano")) {
            String id = path.split("/")[2];
            if (request.getQueryString() != null || !MobileUpstream.codigoPositivo(id) || body.length == 0) {
                throw new MobileFailure(400, "DADOS_INVALIDOS");
            }
            var pedido = MobileUpstream.JSON.readTree(body);
            if (pedido == null || !pedido.isObject()) throw new MobileFailure(400, "DADOS_INVALIDOS");
            if (path.startsWith("v1/hoteis/")) hotelPlano.enviar(Integer.parseInt(id), pedido, session);
            else seguroPlano.enviar(Integer.parseInt(id), pedido, session);
            return ResponseEntity.noContent().build();
        }
        if ("confapi".equals(service) && "POST".equals(method) && path.matches("v1/carro/[1-9][0-9]{0,9}/plano")) {
            String agencia = request.getHeader("X-Agencia-Id");
            if (request.getQueryString() != null || !MobileUpstream.codigoPositivo(agencia)
                    || !MobileUpstream.codigoPositivo(path.split("/")[2]) || body.length == 0) {
                throw new MobileFailure(400, "DADOS_INVALIDOS");
            }
            var plano = MobileUpstream.JSON.readTree(body);
            if (plano == null || !plano.isObject()) throw new MobileFailure(400, "DADOS_INVALIDOS");
            carroPlano.enviar(Integer.parseInt(path.split("/")[2]), Integer.parseInt(agencia), plano, session);
            return ResponseEntity.noContent().build();
        }
        if ("confapi".equals(service) && path.startsWith("v1/rodoviario/")
                && !Set.of("v1/rodoviario/pesquisar", "v1/rodoviario/mapadeassentos").contains(path)) {
            String agencia = request.getHeader("X-Agencia-Id");
            if (request.getQueryString() != null || !MobileUpstream.codigoPositivo(agencia))
                throw new MobileFailure(400, "ESCOPO_OPERACAO_INVALIDO");
            try {
                return rodoviario.operar(path.substring("v1/rodoviario/".length()), Integer.parseInt(agencia), session,
                        body.length == 0 ? null : MobileUpstream.JSON.readTree(body));
            } catch (com.confApi.rodoviario.RodoviarioIntegracaoException ex) {
                return MobileRodoviario.falha(ex);
            }
        }
        MobileUpstream.Response response;
        if ("confapi".equals(service) && path.startsWith("v1/chat-confianca/")) {
            String grant=delegations.issue(session,method,path,request.getQueryString(),body);
            try { response=upstream.forwardWithIdentity(path,request.getQueryString(),method,body,contentType,grant); }
            finally { delegations.discard(grant); }
        } else if ("confapi".equals(service) && "POST".equals(method) && "v1/seguro/cancelarReserva".equals(path)) {
            if (request.getQueryString() != null) throw new MobileFailure(400, "CONSULTA_INVALIDA");
            response = upstream.cancelarSeguro(body, contentType, session);
        } else if ("confapi".equals(service) && "POST".equals(method) && "v1/carro/cancelarReserva".equals(path)) {
            if (request.getQueryString() != null) throw new MobileFailure(400, "CONSULTA_INVALIDA");
            response = upstream.cancelarCarro(body, contentType, session);
        } else if (MobileRoutes.alertasProprios(service, method, path)) {
            if (request.getQueryString() != null) throw new MobileFailure(400, "CONSULTA_INVALIDA");
            response=upstream.forwardAlertaTarifa(path,method,body,contentType,session,
                    request.getHeader("X-Agencia-Id"),request.getHeader("X-Unidade-Id"));
        } else if (MobileRoutes.orcamentoIndividual(service, method, path)) {
            if (request.getQueryString() != null) throw new MobileFailure(400, "CONSULTA_INVALIDA");
            int exportacao = path.indexOf("/exportacao/");
            String destino = exportacao < 0 ? path : path.substring(0, exportacao);
            response = upstream.forwardOrcamentoIndividual(destino, method, body, contentType, session,
                    request.getHeader("X-Agencia-Id"), request.getHeader("X-Unidade-Id"));
            if (exportacao >= 0 && response.status() == 200) {
                byte[] material;
                try (var stream = response.body()) { material = stream.readNBytes(5_000_001); }
                if (material.length > 5_000_000) throw new MobileFailure(502, "RESPOSTA_EXCEDIDA");
                JsonNode revisao = MobileUpstream.JSON.readTree(material);
                String[] partes = destino.split("/");
                if (revisao == null || !partes[2].equals(revisao.path("orcamentoId").asText())
                        || !partes[4].equals(revisao.path("revisao").asText())) {
                    throw new MobileFailure(502, "MATERIAL_INDISPONIVEL");
                }
                return MobileOrcamentoArquivo.gerar(revisao, path.substring(exportacao + "/exportacao/".length()));
            }
        } else response=upstream.forward(service,path,request.getQueryString(),method,body,contentType);
        if(response.status()<200||response.status()>=300) {
            int status=response.status();if(!Set.of(400,401,403,404,405,409,422,429,503).contains(status))status=502;
            byte[] error;try(var stream=response.body()){error=stream.readNBytes(65_537);}
            if (status == 409 && MobileRoutes.pagamentoReserva(service, method, path)) {
                ObjectNode conferencia = conferenciaPagamento(response, error);
                if (conferencia != null) {
                    return ResponseEntity.status(status).body(conferencia);
                }
            }
            return ResponseEntity.status(status).body(upstream.publicError(status,response.contentType(),error));
        }
        var outgoing=ResponseEntity.status(response.status());
        response.headers().forEach((name,value)->{if(!name.equalsIgnoreCase("Content-Length")||!response.contentType().toLowerCase(Locale.ROOT).contains("json"))outgoing.header(name,value);});
        if(response.contentType().toLowerCase(Locale.ROOT).contains("json")) {
            byte[] bytes;try(var stream=response.body()){bytes=stream.readNBytes(20_000_001);}
            if(bytes.length>20_000_000)throw new MobileFailure(502,"RESPOSTA_EXCEDIDA");
            if(bytes.length==0)return outgoing.build();
            JsonNode result=MobileUpstream.JSON.readTree(bytes);
            if (taxaCarro != null) MobileCarroTaxa.anotar(result, taxaCarro, tokenPesquisaCarro, session);
            if (consultaAerea != null) {
                result = MobileReservaAerea.comLocalizadorDaReserva(consultaAerea, result, session, upstream);
            }
            if("cservice".equals(service)&&"POST".equals(method)&&path.matches("api/token/(?:mobile/)?gerartoken/[^/]+/[0-9]+")) {
                result=MobileTokenResponse.decode(result,upstream.settings);
                outgoing.cacheControl(CacheControl.noStore());
            }
            return outgoing.body(MobileUpstream.sanitized(result));
        }
        InputStream input=response.body();
        int first=input.read();
        if(first==-1){input.close();return outgoing.build();}
        // ResponseEntity<?> usa conversores de mensagens; o recurso preserva o streaming e fecha a entrada.
        InputStream content=new SequenceInputStream(new ByteArrayInputStream(new byte[]{(byte)first}),input);
        return outgoing.header("Content-Type",response.contentType()).body(new InputStreamResource(content));
    }
    private static boolean ownLogin(String path,String prefix,String login) {
        return path.startsWith(prefix)&&path.substring(prefix.length()).equalsIgnoreCase(login);
    }
    @ExceptionHandler(MobileFailure.class)
    public ResponseEntity<?> failure(MobileFailure failure, HttpServletRequest request) {
        request.setAttribute(MobileLoginAlertFilter.FAILURE_ATTRIBUTE, failure);
        return ResponseEntity.status(failure.status).body(Map.of("code", failure.code));
    }
    @ExceptionHandler({com.fasterxml.jackson.core.JsonProcessingException.class,IllegalArgumentException.class}) public ResponseEntity<?> invalid(){return ResponseEntity.badRequest().body(Map.of("code","DADOS_INVALIDOS"));}
}
