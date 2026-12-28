package com.example.discharge.ledger.extraction;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

/**
 * Groq (free tier) chat-completions client. EXTERNAL service: only synthetic data may be sent.
 * The API key comes from configuration and is never logged or included in error messages.
 */
@Component
public class GroqLlmClient implements LlmClient {

    private static final String URL = "https://api.groq.com/openai/v1/chat/completions";

    private final String apiKey;
    private final String model;
    private final RestTemplate http;

    public GroqLlmClient(@Value("${groq.api.key:}") String apiKey,
                         @Value("${app.extraction.groq-model:llama-3.3-70b-versatile}") String model) {
        this.apiKey = apiKey;
        this.model = model;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(10_000);
        f.setReadTimeout(60_000);
        this.http = new RestTemplate(f);
    }

    public String model() {
        return model;
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    @SuppressWarnings("rawtypes")
    public String complete(String systemPrompt, String userPrompt) {
        if (!isConfigured()) {
            throw new ExtractionException("The Groq API key is not configured (GROQ_API_KEY).", null);
        }
        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("temperature", 0);
        body.put("response_format", Map.of("type", "json_object"));
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        try {
            Map response = http.postForObject(URL, new HttpEntity<>(body, headers), Map.class);
            List choices = (List) response.get("choices");
            Map message = (Map) ((Map) choices.get(0)).get("message");
            return message.get("content").toString();
        } catch (Exception e) {
            // class name only: the exception text may contain request details
            throw new ExtractionException("The language-model request failed (" + e.getClass().getSimpleName() + ").", null, e);
        }
    }
}
