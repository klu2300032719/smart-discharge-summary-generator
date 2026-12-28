package com.example.discharge.util;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Single place that maps the many spellings of a language ("te", "telugu",
 * "te-IN", "Telugu") to one canonical definition.
 *
 * The eight core project languages come first; Marathi, Bengali and Gujarati
 * are kept because the existing UI already offers them.
 */
public final class LanguageSupport {

    public record Language(String name, String code, String ttsLocale, String tesseractCode, boolean core) {}

    private static final Map<String, Language> BY_CODE = new LinkedHashMap<>();
    private static final Map<String, Language> LOOKUP = new LinkedHashMap<>();

    static {
        // ---- eight core languages ----
        register(new Language("english", "en", "en-IN", "eng", true));
        register(new Language("telugu", "te", "te-IN", "tel", true));
        register(new Language("hindi", "hi", "hi-IN", "hin", true));
        register(new Language("tamil", "ta", "ta-IN", "tam", true));
        register(new Language("kannada", "kn", "kn-IN", "kan", true));
        register(new Language("malayalam", "ml", "ml-IN", "mal", true));
        register(new Language("punjabi", "pa", "pa-IN", "pan", true));
        register(new Language("urdu", "ur", "ur-IN", "urd", true));
        // ---- legacy extras already present in the UI ----
        register(new Language("marathi", "mr", "mr-IN", "mar", false));
        register(new Language("bengali", "bn", "bn-IN", "ben", false));
        register(new Language("gujarati", "gu", "gu-IN", "guj", false));
    }

    private LanguageSupport() {}

    private static void register(Language l) {
        BY_CODE.put(l.code(), l);
        LOOKUP.put(l.name(), l);
        LOOKUP.put(l.code(), l);
        LOOKUP.put(l.ttsLocale().toLowerCase(Locale.ROOT), l);
    }

    /** Resolve any accepted spelling; empty if unknown. */
    public static Optional<Language> find(String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        String key = value.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        return Optional.ofNullable(LOOKUP.get(key));
    }

    /** Resolve, falling back to English for null/blank/unknown values (legacy behaviour). */
    public static Language resolveOrEnglish(String value) {
        return find(value).orElse(BY_CODE.get("en"));
    }

    /** Tesseract language codes of all supported languages (eng, tel, hin, ...). */
    public static java.util.Set<String> knownTesseractCodes() {
        java.util.Set<String> s = new java.util.LinkedHashSet<>();
        for (Language l : BY_CODE.values()) s.add(l.tesseractCode());
        return s;
    }

    public static boolean isEnglish(String value) {
        return "en".equals(resolveOrEnglish(value).code());
    }
}
