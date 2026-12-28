package com.example.discharge.service;

import com.example.discharge.exception.ProcessingException;
import com.example.discharge.util.LanguageSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Service
public class AIService {

    private static final Logger log = LoggerFactory.getLogger(AIService.class);

    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${groq.api.key:}")
    private String groqApiKey;

    @Value("${google.api.key:}")
    private String googleApiKey;

    // ================= SUMMARY =================
    public String generateSummary(String rawText) {
        if (rawText == null || rawText.trim().isEmpty()) return "No content found.";

        Map<String, Object> message = new HashMap<>();
        message.put("role", "user");
        message.put("content",
                "Extract ONLY clinical details from this medical OCR text. " +
                "Include Patient Info, Diagnosis, Medications, Follow-up. Raw Text: " + rawText);

        Map<String, Object> body = new HashMap<>();
        body.put("model", "llama-3.3-70b-versatile");
        body.put("messages", List.of(message));

        return callGroqAPI(body);
    }

    // ================= TRANSLATION =================
    /**
     * @param languageCode a language code or name (te, telugu, te-IN ...)
     * @throws ProcessingException (503) if translation is unavailable; a failure
     *         is never returned as if it were translated text.
     */
    public String translateSummary(String text, String languageCode) {

        if (languageCode == null || languageCode.isBlank()) return text;

        LanguageSupport.Language target = LanguageSupport.find(languageCode)
                .orElseThrow(() -> new ProcessingException(HttpStatus.BAD_REQUEST,
                        "Unsupported language: " + languageCode));

        if ("en".equals(target.code())) return text;

        if (googleApiKey == null || googleApiKey.isBlank()) {
            throw new ProcessingException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Translation is not configured (set GOOGLE_API_KEY). Choose English or configure a translation service.");
        }

        try {
            String url = "https://translation.googleapis.com/language/translate/v2?key=" + googleApiKey;

            Map<String, String> body = new HashMap<>();
            body.put("q", text);
            body.put("target", target.code());
            body.put("format", "text");

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            Map response = restTemplate.postForObject(url, new HttpEntity<>(body, headers), Map.class);

            Map data = (Map) response.get("data");
            List translations = (List) data.get("translations");
            Map first = (Map) translations.get(0);

            return first.get("translatedText").toString();

        } catch (Exception e) {
            log.error("Translation failed: {}", e.toString());
            throw new ProcessingException(HttpStatus.BAD_GATEWAY, "Translation service failed.", e);
        }
    }

    // ================= MEDICINES =================
    public String extractMedicines(String rawText) {
        Map<String, Object> message = new HashMap<>();
        message.put("role", "user");
        message.put("content", "List ONLY medicines with dosage and frequency: " + rawText);

        Map<String, Object> body = new HashMap<>();
        body.put("model", "llama-3.3-70b-versatile");
        body.put("messages", List.of(message));

        return callGroqAPI(body);
    }

    // ================= CHAT =================
    public String chatWithGroq(String summary, String question) {
        Map<String, Object> message = new HashMap<>();
        message.put("role", "user");
        message.put("content", "Context: " + summary + "\nQuestion: " + question);

        Map<String, Object> body = new HashMap<>();
        body.put("model", "llama-3.3-70b-versatile");
        body.put("messages", List.of(message));

        return callGroqAPI(body);
    }

    // ================= REMINDER (unchanged; not wired to an endpoint) =================
    public String generateReminder(String summary) {

        if (summary == null || summary.isBlank()) {
            return "No summary available.";
        }

        summary = summary.toLowerCase();

        if (summary.contains("follow")) {
            return "Reminder: Visit hospital for follow-up.";
        }

        if (summary.contains("7 days")) {
            return "Reminder: Visit hospital after 7 days.";
        }

        if (summary.contains("3 days")) {
            return "Reminder: Visit hospital after 3 days.";
        }

        return "No follow-up mentioned.";
    }

    // ================= GROQ HELPER =================
    private String callGroqAPI(Map<String, Object> body) {

        if (groqApiKey == null || groqApiKey.isBlank()) {
            throw new ProcessingException(HttpStatus.SERVICE_UNAVAILABLE,
                    "AI service is not configured (set GROQ_API_KEY).");
        }

        try {
            String url = "https://api.groq.com/openai/v1/chat/completions";

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", "Bearer " + groqApiKey);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);

            Map response = restTemplate.postForObject(url, request, Map.class);

            List choices = (List) response.get("choices");
            Map first = (Map) choices.get(0);
            Map message = (Map) first.get("message");

            return message.get("content").toString();

        } catch (Exception e) {
            log.error("Groq call failed: {}", e.toString());
            throw new ProcessingException(HttpStatus.BAD_GATEWAY, "AI service request failed.", e);
        }
    }
}
