package com.example.discharge.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.polly.PollyClient;
import software.amazon.awssdk.services.polly.model.*;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

@Service
public class TTSService {

    // ✅ AWS Polly Client
    private final PollyClient pollyClient = PollyClient.builder()
            .region(Region.AP_SOUTH_1)
            .build();

    // ✅ Google fallback
    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${google.api.key}")
    private String googleApiKey;

    // ================= MAIN METHOD =================
    public byte[] generateSpeech(String text, String lang) {

        if (text == null || text.isBlank()) return null;

        // Limit text length
        if (text.length() > 500) {
            text = text.substring(0, 500);
        }

        try {
            // ✅ Decide engine
            if (isPollySupported(lang)) {
                return generateWithPolly(text);
            } else {
                return generateWithGoogle(text, mapLanguageCode(lang));
            }
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    // ================= AWS POLLY =================
    private byte[] generateWithPolly(String text) throws Exception {

        SynthesizeSpeechRequest request = SynthesizeSpeechRequest.builder()
                .text(text)
                .voiceId(VoiceId.ADITI) // Indian English/Hindi voice
                .outputFormat(OutputFormat.MP3)
                .build();

        try (ResponseInputStream<SynthesizeSpeechResponse> response =
                     pollyClient.synthesizeSpeech(request)) {

            return response.readAllBytes();
        }
    }

    // ================= GOOGLE TTS =================
    private byte[] generateWithGoogle(String text, String langCode) {

        String url = "https://texttospeech.googleapis.com/v1/text:synthesize?key=" + googleApiKey;

        Map<String, Object> body = new HashMap<>();

        body.put("input", Map.of("text", text));

        body.put("voice", Map.of(
                "languageCode", langCode,
                "ssmlGender", "FEMALE"
        ));

        body.put("audioConfig", Map.of(
                "audioEncoding", "MP3",
                "speakingRate", 0.9
        ));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);

        Map response = restTemplate.postForObject(url, request, Map.class);

        if (response == null || !response.containsKey("audioContent")) {
            throw new RuntimeException("Google TTS failed");
        }

        String audioContent = response.get("audioContent").toString();

        return Base64.getDecoder().decode(audioContent);
    }

    // ================= LANGUAGE CHECK =================
    private boolean isPollySupported(String lang) {
        return lang.equalsIgnoreCase("English") ||
               lang.equalsIgnoreCase("Hindi");
    }

    // ================= LANGUAGE MAPPING =================
    private String mapLanguageCode(String lang) {

        switch (lang.toLowerCase()) {

            case "english": return "en-IN";
            case "hindi": return "hi-IN";

            case "telugu": return "te-IN";
            case "tamil": return "ta-IN";
            case "kannada": return "kn-IN";
            case "malayalam": return "ml-IN";

            case "marathi": return "mr-IN";
            case "bengali": return "bn-IN";
            case "gujarati": return "gu-IN";
            case "punjabi": return "pa-IN";
            case "urdu": return "ur-IN";

            default: return "en-IN";
        }
    }
}