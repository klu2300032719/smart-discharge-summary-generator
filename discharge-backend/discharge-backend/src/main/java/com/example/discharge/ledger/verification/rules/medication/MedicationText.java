package com.example.discharge.ledger.verification.rules.medication;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Shared, deterministic text clean-up for the medication normalisers. English/Latin text only. */
final class MedicationText {

    /** Reason used by every normaliser when the text contains letters of a non-Latin script. */
    static final String UNSUPPORTED_LANGUAGE = "unsupported_language";
    static final String VALUE_EMPTY = "value_empty";
    static final String AMBIGUOUS_DECIMAL_SEPARATOR = "ambiguous_decimal_separator";
    static final String RANGE_NOT_SUPPORTED = "range_not_supported";

    private static final Pattern FORMAT_CHARS = Pattern.compile("\\p{Cf}");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00A0]+");
    private static final Pattern DECIMAL_COMMA = Pattern.compile("\\d,\\d");
    private static final Pattern ABBREVIATION_DOTS = Pattern.compile("(?<!\\d)\\.|\\.(?!\\d)");
    private static final Pattern RANGE = Pattern.compile("\\d(?:\\.\\d+)?\\s*(?:-|\\u2013|\\u2014|to)\\s*\\d");

    private MedicationText() {}

    /** NFKC, invisible format characters removed, lower case (ROOT locale), whitespace collapsed and trimmed. */
    static String clean(String raw) {
        if (raw == null) return "";
        String s = Normalizer.normalize(raw, Normalizer.Form.NFKC);
        s = FORMAT_CHARS.matcher(s).replaceAll("");
        s = s.toLowerCase(Locale.ROOT);
        return WHITESPACE.matcher(s).replaceAll(" ").trim();
    }

    /**
     * True if the text has a letter that is not Latin. The micro sign (NFKC turns U+00B5 into Greek mu U+03BC)
     * is the one tolerated exception because it is part of the unit "mcg"/"microgram" spelling.
     */
    static boolean hasNonLatinLetter(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetter(cp) && cp != 0x03BC && cp != 0x00B5
                    && Character.UnicodeScript.of(cp) != Character.UnicodeScript.LATIN) {
                return true;
            }
        }
        return false;
    }

    /** "digit,digit": a decimal comma or a thousands separator; cannot be told apart, so never interpreted. */
    static boolean hasDecimalComma(String s) {
        return DECIMAL_COMMA.matcher(s).find();
    }

    /** Removes the dots of abbreviations ("b.i.d." to "bid") but keeps decimal points. */
    static String stripAbbreviationDots(String s) {
        return ABBREVIATION_DOTS.matcher(s).replaceAll("");
    }

    /** "5-7", "5 to 7", "0.5 - 1": a range of numbers. */
    static boolean hasNumericRange(String s) {
        return RANGE.matcher(s).find();
    }
}
