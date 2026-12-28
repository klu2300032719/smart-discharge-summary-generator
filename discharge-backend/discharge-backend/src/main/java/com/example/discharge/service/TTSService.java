package com.example.discharge.service;

import com.example.discharge.util.LanguageSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.polly.PollyClient;
import software.amazon.awssdk.services.polly.model.OutputFormat;
import software.amazon.awssdk.services.polly.model.SynthesizeSpeechRequest;
import software.amazon.awssdk.services.polly.model.SynthesizeSpeechResponse;
import software.amazon.awssdk.services.polly.model.VoiceId;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Server-side speech. Engines, in order:
 *  1. AWS Polly (English/Hindi) - only if app.tts.polly-enabled=true
 *  2. Google Cloud TTS          - only if google.api.key is set
 * If neither is available this returns null; the controller then answers
 * 204 and the frontend falls back to the free browser speech engine.
 */
@Service
public class TTSService {

    private static final Logger log = LoggerFactory.getLogger(TTSService.class);

    private final RestTemplate restTemplate = new RestTemplate();

    private final String googleApiKey;
    private final boolean pollyEnabled;
    private final String pollyRegion;
    private PollyClient pollyClient; // created lazily, only when enabled

    public TTSService(
            @Value("${google.api.key:}") String googleApiKey,
            @Value("${app.tts.polly-enabled:false}") boolean pollyEnabled,
            @Value("${app.tts.polly-region:ap-south-1}") String pollyRegion) {
        this.googleApiKey = googleApiKey;
        this.pollyEnabled = pollyEnabled;
        this.pollyRegion = pollyRegion;
    }

    public byte[] generateSpeech(String text, String lang) {

        if (text == null || text.isBlank()) return null;

        if (text.length() > 500) {
            text = text.substring(0, 500);
        }

        LanguageSupport.Language language = LanguageSupport.resolveOrEnglish(lang);

        try {
            if (pollyEnabled && isPollySupported(language)) {
                return generateWithPolly(text);
            }
            if (googleApiKey != null && !googleApiKey.isBlank()) {
                return generateWithGoogle(text, language.ttsLocale());
            }
            log.info("No server-side TTS engine configured; client should use browser speech.");
            return null;
        } catch (Exception e) {
            log.error("TTS failed: {}", e.toString());
            return null;
        }
    }

    // ================= AWS POLLY (optional) =================
    private synchronized PollyClient polly() {
        if (pollyClient == null) {
            pollyClient = PollyClient.builder().region(Region.of(pollyRegion)).build();
        }
        return pollyClient;
    }

    private byte[] generateWithPolly(String text) throws Exception {
        SynthesizeSpeechRequest request = SynthesizeSpeechRequest.builder()
                .text(text)
                .voiceId(VoiceId.ADITI) // Indian English/Hindi voice
                .outputFormat(OutputFormat.MP3)
                .build();

        try (ResponseInputStream<SynthesizeSpeechResponse> response =
                     polly().synthesizeSpeech(request)) {
            return response.readAllBytes();
        }
    }

    // ================= GOOGLE TTS (optional) =================
    private byte[] generateWithGoogle(String text, String langCode) {

        String url = "https://texttospeech.googleapis.com/v1/text:synthesize?key=" + googleApiKey;

        Map<String, Object> body = new HashMap<>();
        body.put("input", Map.of("text", text));
        body.put("voice", Map.of("languageCode", langCode, "ssmlGender", "FEMALE"));
        body.put("audioConfig", Map.of("audioEncoding", "MP3", "speakingRate", 0.9));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        Map response = restTemplate.postForObject(url, new HttpEntity<>(body, headers), Map.class);

        if (response == null || !response.containsKey("audioContent")) {
            throw new RuntimeException("Google TTS failed");
        }
        return Base64.getDecoder().decode(response.get("audioContent").toString());
    }

    private boolean isPollySupported(LanguageSupport.Language language) {
        return "en".equals(language.code()) || "hi".equals(language.code());
    }
}
