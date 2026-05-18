package com.example.discharge.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Service
public class AIService {

    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${groq.api.key}")
    private String groqApiKey;

    @Value("${google.api.key}")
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
    public String translateSummary(String text, String languageCode) {

        if (languageCode == null || languageCode.isBlank()) return text;

        try {
            String url = "https://translation.googleapis.com/language/translate/v2?key=" + googleApiKey;

            Map<String, String> body = new HashMap<>();
            body.put("q", text);
            body.put("target", languageCode);
            body.put("format", "text");

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            HttpEntity<Map<String, String>> request = new HttpEntity<>(body, headers);

            Map response = restTemplate.postForObject(url, request, Map.class);

            Map data = (Map) response.get("data");
            List translations = (List) data.get("translations");
            Map first = (Map) translations.get(0);

            return first.get("translatedText").toString();

        } catch (Exception e) {
            return "Translation failed.";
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

    // ================= REMINDER (FIXED) =================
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
            return "AI failed.";
        }
    }
}