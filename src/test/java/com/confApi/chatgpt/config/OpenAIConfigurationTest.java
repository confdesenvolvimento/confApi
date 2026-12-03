package com.confApi.chatgpt.config;

import com.confApi.chatgpt.controller.RealtimeController;
import com.confApi.chatgpt.service.SpeechToTextService;
import com.confApi.chatgpt.service.TextToSpeechService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
import static org.springframework.core.env.StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME;

class OpenAIConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OpenAIClient.class, RealtimeController.class,
                    SpeechToTextService.class, TextToSpeechService.class)
            .withInitializer(context -> {
                var propertySources = context.getEnvironment().getPropertySources();
                propertySources.remove(SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                propertySources.remove(SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            });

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
    void carregaCredenciaisDoArquivoEPermiteSobrescreverConfiguracao() {
        runner.withPropertyValues(
                        "spring.config.location=classpath:/openai-test.properties",
                        "confianca.openai.base-url=https://provider.invalid",
                        "confianca.openai.chat-model=test-model",
                        "confianca.openai.chat-reasoning-effort=medium",
                        "confianca.openai.chat-max-output-tokens=4096")
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    OpenAIProperties properties = context.getBean(OpenAIProperties.class);
                    assertThat("test-api-key".equals(properties.getApiKey()))
                            .as("A chave da OpenAI deve vir do arquivo de teste")
                            .isTrue();
                    assertThat(properties.getOrganization()).isEqualTo("test-organization");
                    assertThat(properties.getProject()).isEqualTo("test-project");
                    assertThat(properties.getBaseUrl()).isEqualTo("https://provider.invalid");
                    assertThat(properties.getChatModel()).isEqualTo("test-model");
                    assertThat(properties.getChatReasoningEffort()).isEqualTo("medium");
                    assertThat(properties.getChatMaxOutputTokens()).isEqualTo(4096);
                });
    }
}
