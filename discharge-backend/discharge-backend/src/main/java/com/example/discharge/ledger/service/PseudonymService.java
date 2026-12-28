package com.example.discharge.ledger.service;

import com.example.discharge.ledger.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Derives a stable pseudonymous patient identifier: HMAC-SHA256(secret, normalised identifier).
 * The real identifier is never stored, logged or returned. Without the secret the pseudonym
 * cannot be recomputed from a guessed identifier.
 */
@Service
public class PseudonymService {

    static final int MIN_SECRET_LENGTH = 16;

    private final byte[] secret;

    public PseudonymService(@Value("${app.ledger.pseudonym-secret:}") String secret) {
        this.secret = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
    }

    public boolean isConfigured() {
        return secret.length >= MIN_SECRET_LENGTH;
    }

    public String pseudonymize(String identifier) {
        if (!isConfigured()) {
            throw ApiException.unavailable("PSEUDONYM_SECRET_MISSING",
                    "Patient pseudonymisation is not configured (set LEDGER_PSEUDONYM_SECRET, at least "
                            + MIN_SECRET_LENGTH + " characters).");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(normalize(identifier).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }

    /** Case-, spacing- and Unicode-form-insensitive so that the same patient maps to the same pseudonym. */
    static String normalize(String identifier) {
        String n = Normalizer.normalize(identifier == null ? "" : identifier, Normalizer.Form.NFKC);
        return n.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
