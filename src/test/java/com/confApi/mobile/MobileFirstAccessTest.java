package com.confApi.mobile;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MobileFirstAccessTest {
    private static final String CONTEXT = "/confApi3";
    private static final String ORIGIN = "https://fixture.invalid";
    private static final String PREFIX = CONTEXT + "/api/mobile/";
    private static final String RECOVERY = "services/cservice/api/token/gerartoken/fixture-portal/1";

    private MobileSessionPersistenceTest fixture;
    private MockMvc mvc;
    private ObjectNode managerAccount, identification;
    private JsonNode deviceByLogin, deviceByCandidate;

    @BeforeEach void setup() throws Exception {
        fixture = new MobileSessionPersistenceTest();
        fixture.setup();
        var settings = new MobileSettings(new MockEnvironment()
                .withProperty("confianca.mobile.services.confapi", ORIGIN + CONTEXT)
                .withProperty("confianca.mobile.cservice-login", "fixture-technical-login")
                .withProperty("confianca.mobile.cservice-password", "fixture-technical-password"));
        var upstream = spy(new MobileUpstream(settings));
        fixture.upstream = upstream;
        fixture.settings = settings;
        fixture.sessions = fixture.instance();
        mvc = MockMvcBuilders.standaloneSetup(new MobileApi(fixture.sessions, upstream, new MobileChatDelegations())).build();

        identification = json(Map.of("senhaTemporaria", 1, "celular", "(65) 99999-0000",
                "email", "fixture@example.invalid", "tokenIdentificacao", "fixture-portal"));
        managerAccount = json(Map.of("codgUsuario", 42, "loginUsuario", fixture.login,
                "status", 1, "celular", "+55 65 99999 0000"));
        deviceByLogin = json(Map.of("codgDispositivo", 0, "codigoDispositivo", "Vazio", "enviarEmail", 1));
        deviceByCandidate = json(Map.of("autorizado", false, "situacao", "NAO_CADASTRADO"));
        doAnswer(call -> identification).when(upstream).call("manager", "wooba/turUsuarios/" + fixture.login, "POST", null);
        doAnswer(call -> managerAccount).when(upstream).call("manager", "usuario/findByLogin/" + fixture.login, "GET", null);
        doAnswer(call -> deviceByLogin).when(upstream).call("manager", "dispositivo/login/" + fixture.login, "GET", null);
        doAnswer(call -> deviceByCandidate).when(upstream).call("manager",
                "dispositivo/login/" + fixture.login + "?codigoDispositivo=" + fixture.device, "GET", null);
        doNothing().when(upstream).deliver(any(), any(), any());
    }

    @Test void publishedAppCompletesFirstAccessAndSignsInWithThePreviouslyVerifiedDevice() throws Exception {
        var issued = identify(true, 1);
        var upstream = fixture.upstream;
        var profile = MobileUpstream.JSON.valueToTree(issued.get("profile"));
        assertEquals("0000", profile.path("celular").asText());
        assertFalse(profile.has("tokenAcesso"));

        String deviceLookup = "services/manager/dispositivo/login/" + fixture.login;
        String register = "services/manager/dispositivo/novo";
        mvc.perform(signed(issued, "GET", deviceLookup)).andExpect(status().isOk())
                .andExpect(jsonPath("$.autorizado").value(false)).andExpect(jsonPath("$.enviarEmail").value(0));
        mvc.perform(signed(issued, "POST", register)).andExpect(status().isForbidden());
        mvc.perform(signed(issued, "POST", RECOVERY)).andExpect(status().isForbidden());
        mvc.perform(post(PREFIX + "codigo/enviar").contextPath(CONTEXT).contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + issued.get("accessToken")).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(signed(issued, "POST", "codigo/enviar", Map.of("channel", "email")))
                .andExpect(status().isForbidden());

        String code = send(issued);
        mvc.perform(signed(issued, "POST", "codigo/enviar")).andExpect(status().isTooManyRequests());
        mvc.perform(signed(issued, "POST", "codigo/validar", Map.of("code", code.equals("000000") ? "000001" : "000000")))
                .andExpect(status().isUnauthorized());
        mvc.perform(signed(issued, "POST", "codigo/validar", Map.of("code", code)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tokenAcesso").value("fixture-portal"))
                .andExpect(jsonPath("$.email").value("cadastrado")).andExpect(jsonPath("$.id").doesNotExist());
        mvc.perform(signed(issued, "POST", "codigo/validar", Map.of("code", code))).andExpect(status().isUnauthorized());
        mvc.perform(signed(issued, "POST", RECOVERY)).andExpect(status().isForbidden());

        var approved = json(Map.of("autorizado", true, "situacao", "ATIVO", "codigoDispositivo",
                fixture.device, "codgDispositivo", 4, "versaoDispositivo", 4));
        doAnswer(call -> {
            assertEquals(fixture.login, ((JsonNode) call.getArgument(0)).path("login").asText());
            assertEquals(fixture.device, ((JsonNode) call.getArgument(0)).path("codigoDispositivo").asText());
            deviceByLogin = approved;
            deviceByCandidate = approved;
            fixture.f.jdbc.update("UPDATE ConfiancaManger.usuario SET versao_dispositivo=4 WHERE codg_usuario=42");
            return approved;
        }).when(upstream).registerDevice(any(), any());
        mvc.perform(signed(issued, "POST", register, Map.of("login", "outra-conta", "codigoDispositivo", "forjado")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.autorizado").value(true));
        assertEquals(0, fixture.f.count("autenticacao_sessao"));
        mvc.perform(signed(issued, "POST", "services/manager/dispositivo/reconhecer")).andExpect(status().isForbidden());
        mvc.perform(signed(issued, "GET", "services/manager/unidade")).andExpect(status().isForbidden());
        mvc.perform(signed(issued, "POST", RECOVERY.replace("fixture-portal", "outro-token"))).andExpect(status().isForbidden());
        mvc.perform(signed(issued, "POST", RECOVERY.replace("/1", "/2"))).andExpect(status().isForbidden());
        verify(upstream, never()).forward(any(), any(), any(), any(), any(), any());

        doReturn(new MobileUpstream.Response(200, "application/json",
                new ByteArrayInputStream("{\"valor\":\"1234\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8))))
                .when(upstream).forward(eq("cservice"), eq("api/token/gerartoken/fixture-portal/1"),
                        isNull(), eq("POST"), any(), any());
        mvc.perform(signed(issued, "POST", RECOVERY, Map.of("usuarioLoginAcesso", fixture.login)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valor").value("1234"));

        String createdPassword = "fixture-password-created-in-the-portal";
        doAnswer(call -> {
            JsonNode credentials = call.getArgument(3);
            assertEquals(fixture.login, credentials.path("loginUsuario").asText());
            if (identification.path("senhaTemporaria").asInt() == 0
                    && createdPassword.equals(credentials.path("senha").asText())) {
                return json(Map.of("id", 42, "login", fixture.login, "celular", "65999990000", "senhaTemporaria", 0));
            }
            return json(Map.of("mensagemDeErro", Map.of("idMensagem", 401)));
        }).when(upstream).call(eq("manager"), eq("usuario/auth"), eq("POST"), any());
        mvc.perform(login(createdPassword)).andExpect(status().isUnauthorized());

        // O fornecedor concluiu a criação da senha. O app consulta o perfil ao voltar à tela de login.
        identification.put("senhaTemporaria", 0);
        mvc.perform(signed(issued, "GET", "perfil")).andExpect(status().isOk())
                .andExpect(jsonPath("$.senhaTemporaria").value(0)).andExpect(jsonPath("$.tokenAcesso").doesNotExist());
        mvc.perform(signed(issued, "POST", RECOVERY)).andExpect(status().isForbidden());

        mvc = MockMvcBuilders.standaloneSetup(new MobileApi(fixture.instance(), upstream, new MobileChatDelegations())).build();
        mvc.perform(signed(issued, "GET", "perfil")).andExpect(status().isUnauthorized());
        identify(true, 0);
        mvc.perform(login("fixture-wrong-password")).andExpect(status().isUnauthorized());
        var signedIn = readSession(mvc.perform(login(createdPassword)).andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.id").value(42)).andReturn());
        assertNotEquals(issued.get("accessToken"), signedIn.get("accessToken"));

        mvc.perform(signed(signedIn, "GET", deviceLookup).queryParam("codigoDispositivo", fixture.device))
                .andExpect(status().isOk()).andExpect(jsonPath("$.autorizado").value(true))
                .andExpect(jsonPath("$.codigoDispositivo").value(fixture.device));
        assertEquals(1, fixture.f.count("autenticacao_sessao"));
        mvc.perform(signed(signedIn, "GET", "services/manager/usuario/findByLogin/" + fixture.login))
                .andExpect(status().isOk()).andExpect(jsonPath("$.codgUsuario").value(42));
        verify(upstream, times(1)).deliver(any(), eq("sms"), any());
        verify(upstream, times(1)).registerDevice(any(), any());
    }

    @Test void passwordIsRequiredWithoutADeviceKeyOrWhenTheAccountIsIneligible() throws Exception {
        mvc.perform(signed(identify(false, 0), "POST", "codigo/enviar")).andExpect(status().isForbidden());
        identification.put("senhaTemporaria", 0);
        mvc.perform(signed(identify(true, 0), "POST", "codigo/enviar")).andExpect(status().isForbidden());
        identification.put("senhaTemporaria", 1);
        managerAccount.put("status", 0);
        mvc.perform(signed(identify(true, 0), "POST", "codigo/enviar")).andExpect(status().isForbidden());
        managerAccount.put("status", 1);
        managerAccount.put("celular", "65999990001");
        mvc.perform(signed(identify(true, 0), "POST", "codigo/enviar")).andExpect(status().isForbidden());
        verify(fixture.upstream, never()).deliver(any(), any(), any());
    }

    @Test void firstAccessStillUsesSmsWhenAnotherDeviceIsRegisteredAndPreservesApproval() throws Exception {
        String otherDevice = "00000000-0000-4000-8000-000000000002";
        deviceByLogin = json(Map.of("codgDispositivo", 4, "codigoDispositivo", otherDevice));
        deviceByCandidate = json(Map.of("autorizado", false, "situacao", "NAO_CADASTRADO", "codigoDispositivo", otherDevice));
        var issued = identify(true, 1);
        var upstream = fixture.upstream;
        String code = send(issued);
        mvc.perform(signed(issued, "POST", "codigo/validar", Map.of("code", code))).andExpect(status().isOk());

        mvc.perform(signed(issued, "GET", "services/manager/dispositivo/login/" + fixture.login))
                .andExpect(status().isOk()).andExpect(jsonPath("$.autorizado").value(false))
                .andExpect(jsonPath("$.codigoDispositivo").doesNotExist());
        var pending = json(Map.of("autorizado", false, "situacao", "EM_VALIDACAO"));
        doAnswer(call -> {
            deviceByCandidate = pending;
            return pending;
        }).when(upstream).registerDevice(any(), any());
        mvc.perform(signed(issued, "POST", "services/manager/dispositivo/novo"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.situacao").value("EM_VALIDACAO"));
        mvc.perform(signed(issued, "POST", RECOVERY)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DISPOSITIVO_NAO_AUTORIZADO"));
        mvc.perform(signed(issued, "GET", "services/manager/unidade")).andExpect(status().isForbidden());
        verify(upstream, never()).forward(any(), any(), any(), any(), any(), any());
        assertEquals(0, fixture.f.count("autenticacao_sessao"));
    }

    @Test void deviceResetAfterSmsRequiresNewValidationBeforeRegistration() throws Exception {
        deviceByCandidate = json(Map.of("autorizado", false, "situacao", "NAO_CADASTRADO", "resetValidacaoId", "reset-1"));
        var issued = identify(true, 1);
        String code = send(issued);
        mvc.perform(signed(issued, "POST", "codigo/validar", Map.of("code", code))).andExpect(status().isOk());
        deviceByCandidate = json(Map.of("autorizado", false, "situacao", "NAO_CADASTRADO", "resetValidacaoId", "reset-2"));
        mvc.perform(signed(issued, "POST", "services/manager/dispositivo/novo"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("VALIDACAO_SMS_NECESSARIA"));
        verify(fixture.upstream, never()).registerDevice(any(), any());
    }

    @Test void newContactCannotUseACodeSentToThePreviousContact() throws Exception {
        var issued = identify(true, 1);
        String code = send(issued);
        managerAccount.put("celular", "65999990001");
        identification.put("celular", "65999990001");
        mvc.perform(signed(issued, "POST", "codigo/validar", Map.of("code", code))).andExpect(status().isForbidden());
        mvc.perform(signed(issued, "POST", "services/manager/dispositivo/novo")).andExpect(status().isForbidden());
        verify(fixture.upstream, never()).registerDevice(any(), any());
    }

    private Map<String,Object> identify(boolean proof, int temporary) throws Exception {
        var body = json(Map.of("login", fixture.login, "deviceId", fixture.device));
        if (proof) body.set("publicJwk", fixture.publicKey);
        var response = mvc.perform(startSession("identificar", body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.profile.senhaTemporaria").value(temporary)).andReturn();
        return readSession(response);
    }

    private MockHttpServletRequestBuilder login(String password) {
        return startSession("entrar", json(Map.of("login", fixture.login, "deviceId", fixture.device,
                "publicJwk", fixture.publicKey, "password", password)));
    }

    private MockHttpServletRequestBuilder startSession(String path, ObjectNode body) {
        return post(PREFIX + path).contextPath(CONTEXT).contentType(MediaType.APPLICATION_JSON).content(body.toString());
    }

    private Map<String,Object> readSession(MvcResult response) throws Exception {
        return MobileUpstream.JSON.readValue(response.getResponse().getContentAsString(), new TypeReference<>() {});
    }

    private String send(Map<String,Object> issued) throws Exception {
        mvc.perform(signed(issued, "POST", "codigo/enviar", Map.of("channel", "sms", "copyEmail", true, "to", "ignored")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.retryAfter").value(60));
        var code = ArgumentCaptor.forClass(String.class);
        var destination = ArgumentCaptor.forClass(JsonNode.class);
        verify(fixture.upstream).deliver(destination.capture(), eq("sms"), code.capture());
        assertEquals("5565999990000", destination.getValue().path("celular").asText());
        verify(fixture.upstream, never()).deliverLoginCode(any(), any());
        return code.getValue();
    }

    private MockHttpServletRequestBuilder signed(Map<String,Object> issued, String method, String path) {
        return signed(issued, method, path, Map.of());
    }

    private MockHttpServletRequestBuilder signed(Map<String,Object> issued, String method, String path, Map<String,?> body) {
        String token = issued.get("accessToken").toString(), uri = PREFIX + path;
        var request = ("GET".equals(method) ? get(uri) : post(uri).contentType(MediaType.APPLICATION_JSON).content(json(body).toString()))
                .contextPath(CONTEXT).header("Authorization", "Bearer " + token);
        if (issued.containsKey("nonce")) request.header("DPoP", fixture.proof(issued, token, method, ORIGIN + uri));
        return request;
    }

    private static ObjectNode json(Map<String,?> fields) {
        return MobileUpstream.JSON.valueToTree(fields);
    }
}
