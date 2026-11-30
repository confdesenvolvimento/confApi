package com.confApi.chatgpt.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "confianca.openai")
public class OpenAIProperties {
    private String apiKey = "";
    private String baseUrl = "https://api.openai.com";
    private String chatModel = "gpt-6.1-sol";
    private String chatReasoningEffort = "low";
    private int chatMaxOutputTokens = 8192;
    private String sttModel = "gpt-4o-transcribe";
    private String ttsModel = "gpt-4o-mini-tts";
    private String realtimeModel = "gpt-realtime";
    private String organization = "";
    private String project = "";
}
