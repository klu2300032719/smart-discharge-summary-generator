package com.example.discharge.ledger.verification.rules.evidence;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic check "does this evidence text state this value?" (English / Latin script only).
 *
 * Both strings are first brought to a canonical form (see {@link #canonical}). The value is then supported if
 *  (a) it occurs in the evidence as a whole sequence of TOKENS (a token is a maximal run of characters
 *      without a space; the match must start and end on token boundaries), or
 *  (b) it is a single quantity ("500 mg", "0.5 g", "2") and the evidence contains a quantity with the same
 *      number (compared numerically, so 0.50 equals 0.5) and the same unit string.
 *
 * Consequences: "500 mg" is NOT supported by "1500 mg", "5 mg" not by "25 mg" or "0.5 mg", "1" not by "1.5"
 * or "1,500", and "500mg", "500 MG" and "500  mg" are all supported by each other. Units are never converted
 * ("0.5 g" is not found in "500 mg"): unit equivalence belongs to the medication rules of Module 2C.
 *
 * Whenever the value cannot be handled safely the answer is NOT_ASSESSED, never a guess.
 */
public final class ValueMatcher {

    private ValueMatcher() {}

    public enum Status { SUPPORTED, NOT_SUPPORTED, NOT_ASSESSED }

    /** @param reason machine-readable code for NOT_ASSESSED, or the match mode for SUPPORTED/NOT_SUPPORTED */
    public record Match(Status status, String reason) {}

    /** A single quantity: optional sign, number, optional unit. */
    private static final Pattern QUANTITY = Pattern.compile("^(-?\\d+(?:\\.\\d+)?)(?: ([a-z\u03bc%]+(?:/[a-z\u03bc]+)?))?$");
    private static final Pattern QUANTITY_SCAN = Pattern.compile(
            "(?<![\\d.,/-])(-?\\d+(?:\\.\\d+)?)(?: ([a-z\u03bc%]+(?:/[a-z\u03bc]+)?))?(?=$| )");
    private static final Pattern COMMA_NUMBER = Pattern.compile("\\d,\\d");

    public static Match supports(String value, String evidence) {
        if (value == null || value.isBlank()) return new Match(Status.NOT_ASSESSED, "value_empty");
        if (hasNonLatinLetter(value)) return new Match(Status.NOT_ASSESSED, "unsupported_language");
        String cv = canonical(value);
        if (cv.isEmpty()) return new Match(Status.NOT_ASSESSED, "value_not_parseable");
        if (COMMA_NUMBER.matcher(cv).find()) return new Match(Status.NOT_ASSESSED, "ambiguous_decimal_separator");
        String ce = canonical(evidence);

        if (containsAsTokens(ce, cv)) return new Match(Status.SUPPORTED, "token_match");

        Matcher q = QUANTITY.matcher(cv);
        if (q.matches()) {
            BigDecimal number = new BigDecimal(q.group(1));
            String unit = q.group(2);
            Matcher scan = QUANTITY_SCAN.matcher(ce);
            while (scan.find()) {
                if (new BigDecimal(scan.group(1)).compareTo(number) != 0) continue;
                if (unit == null || unit.equals(scan.group(2))) return new Match(Status.SUPPORTED, "typed_quantity");
            }
            return new Match(Status.NOT_SUPPORTED, "quantity_not_found");
        }
        return new Match(Status.NOT_SUPPORTED, "value_not_in_evidence");
    }

    /** true if the text contains a letter of a script other than Latin (the micro sign is tolerated). */
    public static boolean hasNonLatinLetter(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFKC);
        for (int i = 0; i < n.length(); ) {
            int cp = n.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetter(cp) && cp != 0x03bc && Character.UnicodeScript.of(cp) != Character.UnicodeScript.LATIN) {
                return true;
            }
        }
        return false;
    }

    static boolean containsAsTokens(String text, String needle) {
        if (needle.isEmpty()) return false;
        int from = 0;
        int i;
        while ((i = text.indexOf(needle, from)) >= 0) {
            int e = i + needle.length();
            boolean left = i == 0 || text.charAt(i - 1) == ' ';
            boolean right = e == text.length() || text.charAt(e) == ' ';
            if (left && right) return true;
            from = i + 1;
        }
        return false;
    }

    /**
     * Canonical comparison form: NFKC, lower case; letters and digits kept; a space is inserted between a
     * digit and a following letter or percent sign (and vice versa), so "500mg" equals "500 mg";
     * '.' and ',' are kept only between two digits (decimal marks, thousands marks), '-' only before a digit
     * (sign or range), '/' only between two letters/digits (mg/ml, 120/80); everything else becomes one space.
     */
    static String canonical(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(n.length() + 8);
        char last = 0; // 'D' digit, 'L' letter or %, 'P' kept punctuation, 0 = start/space
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            char next = i + 1 < n.length() ? n.charAt(i + 1) : 0;
            if (Character.isDigit(c)) {
                if (last == 'L') sb.append(' ');
                sb.append(c);
                last = 'D';
            } else if (Character.isLetter(c) || c == '%') {
                if (last == 'D') sb.append(' ');
                sb.append(c);
                last = 'L';
            } else if ((c == '.' || c == ',') && last == 'D' && Character.isDigit(next)) {
                sb.append(c);
                last = 'P';
            } else if (c == '-' && Character.isDigit(next)) {
                sb.append(c);
                last = 'P';
            } else if (c == '/' && (last == 'D' || last == 'L') && (Character.isLetterOrDigit(next))) {
                sb.append(c);
                last = 'P';
            } else {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
                last = 0;
            }
        }
        int end = sb.length();
        while (end > 0 && sb.charAt(end - 1) == ' ') end--;
        return sb.substring(0, end);
    }
}
