package com.confApi.chatgpt.config;

import com.confApi.chatgpt.controller.RealtimeController;
import com.confApi.chatgpt.service.SpeechToTextService;
import com.confApi.chatgpt.service.TextToSpeechService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAIConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OpenAIClient.class, RealtimeController.class,
                    SpeechToTextService.class, TextToSpeechService.class);

    @Test
    void inicializaComponentesComUmaUnicaConfiguracaoOpenAI() {
        runner.run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(OpenAIProperties.class)
                    .hasSingleBean(RealtimeController.class)
                    .hasSingleBean(SpeechToTextService.class)
                    .hasSingleBean(TextToSpeechService.class);
            assertThat(context.getBean(RealtimeController.class).capabilities())
                    .containsEntry("model", "gpt-realtime");
        });
    }

    @Test
    void carregaCredenciaisDoAmbienteEPermiteSobrescreverConfiguracao() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues(
                        "spring.config.location=classpath:/application.properties",
                        "spring.profiles.active=local",
                        "OPENAI_API_KEY=test-api-key",
                        "OPENAI_ORGANIZATION=test-organization",
                        "OPENAI_PROJECT=test-project",
                        "confianca.openai.base-url=https://provider.invalid",
                        "confianca.openai.chat-model=test-model",
                        "confianca.openai.chat-reasoning-effort=medium",
                        "confianca.openai.chat-max-output-tokens=4096")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    OpenAIProperties properties = context.getBean(OpenAIProperties.class);
                    assertThat(properties.getApiKey()).isEqualTo("test-api-key");
                    assertThat(properties.getOrganization()).isEqualTo("test-organization");
                    assertThat(properties.getProject()).isEqualTo("test-project");
                    assertThat(properties.getBaseUrl()).isEqualTo("https://provider.invalid");
                    assertThat(properties.getChatModel()).isEqualTo("test-model");
                    assertThat(properties.getChatReasoningEffort()).isEqualTo("medium");
                    assertThat(properties.getChatMaxOutputTokens()).isEqualTo(4096);
                });
    }
}
