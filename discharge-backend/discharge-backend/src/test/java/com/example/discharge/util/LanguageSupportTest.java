package com.example.discharge.util;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LanguageSupportTest {

    @ParameterizedTest
    @CsvSource({
            "en,english,en-IN,eng", "te,telugu,te-IN,tel", "hi,hindi,hi-IN,hin", "ta,tamil,ta-IN,tam",
            "kn,kannada,kn-IN,kan", "ml,malayalam,ml-IN,mal", "pa,punjabi,pa-IN,pan", "ur,urdu,ur-IN,urd"
    })
    void allEightCoreLanguagesResolveFromEverySpelling(String code, String name, String locale, String tess) {
        for (String spelling : new String[]{code, name, name.toUpperCase(), locale, locale.toLowerCase(), " " + code + " "}) {
            LanguageSupport.Language l = LanguageSupport.find(spelling).orElseThrow(
                    () -> new AssertionError("not resolved: " + spelling));
            assertEquals(code, l.code());
            assertEquals(name, l.name());
            assertEquals(locale, l.ttsLocale());
            assertEquals(tess, l.tesseractCode());
            assertTrue(l.core());
        }
    }

    @Test
    void legacyExtrasStillSupported() {
        assertEquals("mr", LanguageSupport.find("marathi").orElseThrow().code());
        assertEquals("bn", LanguageSupport.find("bn").orElseThrow().code());
        assertEquals("gu", LanguageSupport.find("gu-IN").orElseThrow().code());
    }

    @Test
    void unknownAndBlankDefaultToEnglishWhenResolvedLeniently() {
        assertTrue(LanguageSupport.find("klingon").isEmpty());
        assertTrue(LanguageSupport.find(null).isEmpty());
        assertEquals("en", LanguageSupport.resolveOrEnglish("").code());
        assertTrue(LanguageSupport.isEnglish("english"));
        assertFalse(LanguageSupport.isEnglish("te"));
    }
}
