package com.confApi.mobile;

import com.confApi.hub.telegram.TelegramService;
import com.confApi.hub.telegram.dto.MensagemRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MobileLoginAlertFilterTest {
    private static final String DEVICE = "00000000-0000-4000-8000-000000000001";
    private final MobileSessions sessions = mock(MobileSessions.class);
    private final TelegramService telegram = mock(TelegramService.class);
    private MobileLoginAlertFilter filter;

    @AfterEach
    void closeFilter() {
        if (filter != null) filter.stop();
    }

    @Test
    void reportsAuthenticationFailureOnceWithoutLoginPasswordOrDeviceId() throws Exception {
        when(sessions.start(eq("private-login"), eq("private-password"), eq(DEVICE), anyString(), isNull()))
                .thenThrow(new MobileFailure(401, "ACESSO_INVALIDO"));
        MockMvc mvc = mvc(true);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/confApi3/api/mobile/entrar").contextPath("/confApi3")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"login\":\"private-login\",\"password\":\"private-password\",\"deviceId\":\"" + DEVICE + "\"}"))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("ACESSO_INVALIDO"));
        }

        MensagemRequest message = message();
        assertTrue(message.getMensagem().contains("Autenticação com senha"));
        assertTrue(message.getMensagem().contains("HTTP 401 ACESSO_INVALIDO"));
        assertTrue(message.getMensagem().contains("Login private-login"));
        assertFalse(message.getMensagem().contains("private-password"));
        assertFalse(message.getMensagem().contains(DEVICE));
        verify(telegram, after(100).times(1)).enviarLogDeErros(any());
    }

    @Test
    void keepsManagerProfileDetailsInTelegramAndReturnsGeneralPublicCauses() throws Exception {
        when(sessions.start(eq("private-login"), isNull(), eq(DEVICE), anyString(), isNull()))
                .thenThrow(MobileFailure.invalidManagerProfile(MobileFailure.ProfileIssue.PERFIL_AUSENTE));
        mvc(true).perform(post("/confApi3/api/mobile/identificar").contextPath("/confApi3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"private-login\",\"deviceId\":\"" + DEVICE + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACESSO_INVALIDO"))
                .andExpect(jsonPath("$.camposRejeitados[0].campo").value("login"))
                .andExpect(jsonPath("$.possiveisErros[0]").isString())
                .andExpect(jsonPath("$.profileIssue").doesNotExist());

        String diagnostic = message().getMensagem();
        assertTrue(diagnostic.contains("Etapa Identificação"));
        assertTrue(diagnostic.contains("Contexto /confApi3"));
        assertTrue(diagnostic.contains("Integração MANAGER"));
        assertTrue(diagnostic.contains("PERFIL_AUSENTE"));
        assertTrue(diagnostic.contains("Login private-login"));
        assertFalse(diagnostic.contains(DEVICE));
    }

    @Test
    void reportsInternalHttpStatusForDeviceLookupWithoutExposingRequest() throws Exception {
        MobileSessions.Session session = new MobileSessions.Session("private-login", DEVICE,
                MobileUpstream.JSON.createObjectNode(), true);
        when(sessions.require(eq("Bearer private-token"), isNull(), eq("GET"), isNull())).thenReturn(session);
        when(sessions.device(session)).thenThrow(
                new MobileFailure(502, "INTEGRACAO_INDISPONIVEL", 503).fromIntegration("manager"));
        mvc(true).perform(get("/api/mobile/services/manager/dispositivo/login/private-login?secret=private-query")
                        .header("Authorization", "Bearer private-token"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("INTEGRACAO_INDISPONIVEL"))
                .andExpect(jsonPath("$.integrationStatus").doesNotExist());

        MensagemRequest message = message();
        assertTrue(message.getMensagem().contains("Consulta do aparelho"));
        assertTrue(message.getMensagem().contains("ConfApi HTTP 502 INTEGRACAO_INDISPONIVEL"));
        assertTrue(message.getMensagem().contains("Integração MANAGER"));
        assertTrue(message.getMensagem().contains("Integração HTTP 503"));
        assertTrue(message.getMensagem().contains("Login private-login"));
        assertFalse(message.getMensagem().contains("private-token"));
        assertFalse(message.getMensagem().contains("private-query"));
    }

    @Test
    void reportsInputShapeAndOptionalAppMetadataWithoutRequestValues() throws Exception {
        when(sessions.start(eq("fixture"), isNull(), eq("private-legacy-id"), anyString(), any()))
                .thenThrow(new MobileFailure(400, "DADOS_INVALIDOS"));
        mvc(true).perform(post("/api/mobile/identificar").contentType(MediaType.APPLICATION_JSON)
                        .header("X-ConfApp-Model", "Fixture Phone")
                        .header("X-ConfApp-OS", "Android")
                        .header("X-ConfApp-Version", "3.3.8")
                        .header("X-ConfApp-Build", "202")
                        .header("X-ConfApp-OS-Version", "14")
                        .content("{\"login\":\"fixture\",\"deviceId\":\"private-legacy-id\",\"publicJwk\":{\"private-key\":\"fixture\"}}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DADOS_INVALIDOS"))
                .andExpect(jsonPath("$.camposRejeitados.length()").value(1))
                .andExpect(jsonPath("$.camposRejeitados[0].campo").value("deviceId"))
                .andExpect(jsonPath("$.camposRejeitados[0].motivo").value("FORMATO_INVALIDO"))
                .andExpect(jsonPath("$.camposRejeitados[0].esperado").isString())
                .andExpect(jsonPath("$.possiveisErros[0]").isString())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-legacy-id"))));

        String diagnostic = message().getMensagem();
        assertTrue(diagnostic.contains("Login fixture"));
        assertTrue(diagnostic.contains("Campo login formato esperado"));
        assertTrue(diagnostic.contains("Campo deviceId formato inválido"));
        assertTrue(diagnostic.contains("Chave pública no corpo presente"));
        assertTrue(diagnostic.contains("Modelo Fixture Phone"));
        assertTrue(diagnostic.contains("Sistema Android"));
        assertTrue(diagnostic.contains("Versão do sistema 14"));
        assertTrue(diagnostic.contains("Versão do app 3.3.8"));
        assertTrue(diagnostic.contains("Compilação do app 202"));
        assertFalse(diagnostic.contains("private-legacy-id"));
        assertFalse(diagnostic.contains("private-key"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "false,-121,mais de 120 segundos atrás",
            "false,-120,dentro da janela esperada",
            "false,120,dentro da janela esperada",
            "false,121,mais de 120 segundos adiantado",
            "true,-3601,mais de 3600 segundos atrás",
            "true,-3600,dentro da janela esperada",
            "true,3600,dentro da janela esperada",
            "true,3601,mais de 3600 segundos adiantado"
    })
    void comparesDeclaredProofTimeAndOmitsProofAndCredential(boolean afterTransition, long offset, String expected) throws Exception {
        var instant = MobileProofs.EXPANDED_WINDOW_FROM.plusSeconds(afterTransition ? 2 : -2)
                .truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var jwt = new com.nimbusds.jwt.SignedJWT(
                new com.nimbusds.jose.JWSHeader(com.nimbusds.jose.JWSAlgorithm.HS256),
                new com.nimbusds.jwt.JWTClaimsSet.Builder()
                        .issueTime(java.util.Date.from(instant.plusSeconds(offset)))
                        .claim("nonce", "private-fixture-nonce").build());
        jwt.sign(new com.nimbusds.jose.crypto.MACSigner(new byte[32]));
        var request = new org.springframework.mock.web.MockHttpServletRequest(
                "GET", "/api/mobile/services/manager/dispositivo/login/fixture");
        request.addHeader("Authorization", "Bearer private-fixture-token");
        request.addHeader("DPoP", jwt.serialize());

        String diagnostic = MobileLoginDiagnostics.describe(request, "PROVA_INVALIDA", instant);
        assertTrue(diagnostic.contains("Sessão no cabeçalho presente"));
        assertTrue(diagnostic.contains("Horário declarado na prova " + expected));
        assertFalse(diagnostic.contains("private-fixture"));
        assertFalse(diagnostic.contains(jwt.serialize()));
    }

    @Test
    void reportsRejectedInputWithTelegramDisabledAndWithoutEchoingSubmittedValues() throws Exception {
        when(sessions.start(eq("private invalid login"), isNull(), eq(""), anyString(), isNull()))
                .thenThrow(new MobileFailure(400, "DADOS_INVALIDOS"));
        mvc(false).perform(post("/api/mobile/identificar").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"private invalid login\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.camposRejeitados[0].campo").value("login"))
                .andExpect(jsonPath("$.camposRejeitados[0].motivo").value("FORMATO_INVALIDO"))
                .andExpect(jsonPath("$.camposRejeitados[1].campo").value("deviceId"))
                .andExpect(jsonPath("$.camposRejeitados[1].motivo").value("AUSENTE"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private invalid login"))));
        verify(telegram, after(100).never()).enviarLogDeErros(any());
    }

    @Test
    void returnsProofFieldAndGeneralCausesAndKeepsCredentialsPrivate() throws Exception {
        when(sessions.require(eq("Bearer private-fixture-token"), isNull(), eq("GET"), isNull()))
                .thenThrow(new MobileFailure(401, "PROVA_INVALIDA"));
        mvc(false).perform(get("/api/mobile/services/manager/dispositivo/login/fixture")
                        .header("Authorization", "Bearer private-fixture-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("PROVA_INVALIDA"))
                .andExpect(jsonPath("$.camposRejeitados[0].campo").value("DPoP"))
                .andExpect(jsonPath("$.camposRejeitados[0].motivo").value("AUSENTE"))
                .andExpect(jsonPath("$.possiveisErros.length()").value(3))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-fixture-token"))));
    }

    @Test
    void identifiesRejectedPublicKeyOnIdentification() throws Exception {
        when(sessions.start(eq("fixture"), isNull(), eq(DEVICE), anyString(), any()))
                .thenThrow(new MobileFailure(401, "PROVA_INVALIDA"));
        mvc(false).perform(post("/api/mobile/identificar").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"fixture\",\"deviceId\":\"" + DEVICE + "\",\"publicJwk\":{}}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("PROVA_INVALIDA"))
                .andExpect(jsonPath("$.camposRejeitados[0].campo").value("publicJwk"));
    }

    @Test
    void reportsDeliveryFailureWithChannelAndInternalStatusWithoutExposingCredentials() throws Exception {
        var session = new MobileSessions.Session("fixture", DEVICE, MobileUpstream.JSON.createObjectNode(), false);
        when(sessions.require(eq("Bearer private-fixture-token"), isNull(), eq("POST"), isNull())).thenReturn(session);
        when(sessions.sendCode(session, "whatsapp", false))
                .thenThrow(new MobileFailure(502, "INTEGRACAO_INDISPONIVEL", 400).fromIntegration("hub"));
        mvc(true).perform(post("/api/mobile/codigo/enviar").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer private-fixture-token")
                        .content("{\"channel\":\"whatsapp\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("INTEGRACAO_INDISPONIVEL"))
                .andExpect(jsonPath("$.camposRejeitados[0].campo").value("envio"));

        String diagnostic = message().getMensagem();
        assertTrue(diagnostic.contains("Etapa Envio do código de acesso"));
        assertTrue(diagnostic.contains("Canal de envio whatsapp"));
        assertTrue(diagnostic.contains("Integração HUB"));
        assertTrue(diagnostic.contains("Integração HTTP 400"));
        assertFalse(diagnostic.contains("private-fixture-token"));
    }

    @Test
    void skipsOtherMobileRoutes() throws Exception {
        when(sessions.require(isNull(), isNull(), eq("GET"), isNull()))
                .thenThrow(new MobileFailure(401, "SESSAO_INVALIDA"));
        mvc(true).perform(get("/api/mobile/perfil")).andExpect(status().isUnauthorized());
        verify(telegram, after(100).never()).enviarLogDeErros(any());
    }

    @Test
    void skipsAlertsWhenDisabled() throws Exception {
        when(sessions.start(anyString(), anyString(), anyString(), anyString(), isNull()))
                .thenThrow(new MobileFailure(503, "INTEGRACAO_INDISPONIVEL"));
        mvc(false).perform(post("/api/mobile/entrar").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable());
        verify(telegram, after(100).never()).enviarLogDeErros(any());
    }

    private MockMvc mvc(boolean enabled) {
        filter = new MobileLoginAlertFilter(telegram, enabled);
        return MockMvcBuilders.standaloneSetup(new MobileApi(sessions, mock(MobileUpstream.class), new MobileChatDelegations()))
                .setControllerAdvice(new MobileLoginDiagnostics(enabled), new MobileLoginErrorResponse())
                .addFilters(filter).build();
    }

    private MensagemRequest message() {
        ArgumentCaptor<MensagemRequest> sent = ArgumentCaptor.forClass(MensagemRequest.class);
        verify(telegram, timeout(2000)).enviarLogDeErros(sent.capture());
        return sent.getValue();
    }
}
