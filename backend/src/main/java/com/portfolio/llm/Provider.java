package com.portfolio.llm;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

interface LlmProvider {
    String model();
    String generate(String prompt);
}

@Service
public class Provider implements LlmProvider {
    private final String url, key, model;
    private final RestClient http;

    public Provider(@Value("${platform.provider-url}") String url,
                    @Value("${platform.provider-key}") String key,
                    @Value("${platform.provider-model}") String model) {
        this.url = url; this.key = key;
        if (!url.isBlank() && (key.isBlank() || model.isBlank()))
            throw new IllegalArgumentException("Provider key and model required");
        this.model = url.isBlank() ? "demo-deterministic" : model;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    public String model() { return model; }

    public String generate(String prompt) {
        if (url.isBlank()) {
            return "Demo mode (not an LLM response). Request received with " +
                prompt.trim().split("\\s+").length +
                " words. Configure an OpenAI-compatible provider to enable live inference.";
        }
        var response = http.post().uri(url).headers(h -> h.setBearerAuth(key))
            .body(Map.of("model", model, "messages", List.of(Map.of("role","user","content",prompt)),
                "max_tokens", 512))
            .retrieve().body(ChatResponse.class);
        if (response == null || response.choices() == null || response.choices().isEmpty() ||
            response.choices().getFirst().message() == null ||
            response.choices().getFirst().message().content() == null)
            throw new IllegalStateException("Invalid provider response");
        return response.choices().getFirst().message().content();
    }

    record ChatResponse(List<Choice> choices) {}
    record Choice(Message message) {}
    record Message(String content) {}
}
