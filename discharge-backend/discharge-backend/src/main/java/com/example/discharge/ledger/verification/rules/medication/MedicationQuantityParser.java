package com.example.discharge.ledger.verification.rules.medication;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits a recorded dose/strength text such as "500 mg" or "0.5 g" into an exact {@link BigDecimal} and the unit
 * text that follows it. It does not interpret the unit (see {@link MedicationUnitNormalizer}).
 *
 * Supported: exactly one plain decimal number (digits with an optional "." fraction), optionally followed by unit
 * text. Everything else is NOT_ASSESSED with a reason, never guessed:
 *  value_empty, unsupported_language, no_number, ambiguous_decimal_separator (1,5 or 1,000), missing_leading_zero (.5),
 *  negative_or_signed, range_not_supported (5-10, 5 to 10), combination_or_fraction_not_supported (5/325, 1/2, 5+5),
 *  multiple_quantities, text_before_quantity, malformed_number (1.2.3, 5.), zero_quantity.
 */
public final class MedicationQuantityParser {

    /** @param unitText the remaining text after the number, cleaned and lower-cased; may be empty */
    public record ParsedQuantity(BigDecimal amount, String unitText) {}

    private static final Pattern NUMBER = Pattern.compile("\\d[\\d.,]*");
    private static final Set<String> RANGE_JOINERS = Set.of("-", "\u2013", "\u2014", "to");
    private static final Set<String> COMBINATION_JOINERS = Set.of("/", "+", "and", "&");

    private MedicationQuantityParser() {}

    public static Parsed<ParsedQuantity> parse(String raw) {
        String s = MedicationText.clean(raw);
        if (s.isEmpty()) return Parsed.notAssessed(MedicationText.VALUE_EMPTY);
        if (MedicationText.hasNonLatinLetter(s)) return Parsed.notAssessed(MedicationText.UNSUPPORTED_LANGUAGE);

        List<int[]> tokens = new ArrayList<>();
        Matcher m = NUMBER.matcher(s);
        while (m.find()) tokens.add(new int[] {m.start(), m.end()});
        if (tokens.isEmpty()) return Parsed.notAssessed("no_number");

        if (tokens.size() > 1) {
            String between = s.substring(tokens.get(0)[1], tokens.get(1)[0]).trim();
            if (RANGE_JOINERS.contains(between)) return Parsed.notAssessed(MedicationText.RANGE_NOT_SUPPORTED);
            if (COMBINATION_JOINERS.contains(between)) return Parsed.notAssessed("combination_or_fraction_not_supported");
            return Parsed.notAssessed("multiple_quantities");
        }

        int start = tokens.get(0)[0];
        int end = tokens.get(0)[1];
        String token = s.substring(start, end);
        String prefix = s.substring(0, start).trim();

        if (start > 0 && s.charAt(start - 1) == '.') return Parsed.notAssessed("missing_leading_zero");
        if (prefix.equals("-") || prefix.equals("\u2212") || prefix.equals("+")) return Parsed.notAssessed("negative_or_signed");
        if (!prefix.isEmpty()) return Parsed.notAssessed("text_before_quantity");
        if (token.indexOf(',') >= 0) return Parsed.notAssessed(MedicationText.AMBIGUOUS_DECIMAL_SEPARATOR);
        if (token.endsWith(".") || token.indexOf('.') != token.lastIndexOf('.')) return Parsed.notAssessed("malformed_number");

        BigDecimal amount = new BigDecimal(token);
        if (amount.signum() == 0) return Parsed.notAssessed("zero_quantity");

        String unit = s.substring(end).trim().replaceAll("[.,;]+$", "").trim();
        return Parsed.ok(new ParsedQuantity(amount, unit));
    }
}
