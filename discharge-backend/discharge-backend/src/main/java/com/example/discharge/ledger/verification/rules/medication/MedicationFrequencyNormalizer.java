package com.example.discharge.ledger.verification.rules.medication;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a recorded English frequency into an exact administration rate: {@code count} administrations per
 * {@code periodHours}, plus an "as needed" flag. Only a closed set of forms is understood; the whole text must match
 * (no substring guessing).
 *
 * Supported: once/twice/thrice daily|weekly, "N times a day|week", daily, weekly, "every N hours|days|weeks",
 * "every other day|week", qNh, bid/bd, tid/tds, qid/qds, and the as-needed qualifiers (prn, as needed, as required,
 * when needed/required, if needed/required) alone or combined with a rate.
 *
 * Never interpreted (NOT_ASSESSED): ambiguous_abbreviation (od, qd, qod, hs, qhs, qam, qpm), range_not_supported
 * (1-2 times daily, q4-6h), timing_qualifier_unsupported (at night, with meals, ...), ambiguous_period (monthly,
 * yearly), zero_frequency, ambiguous_decimal_separator, unsupported_language, value_empty, unsupported_frequency.
 *
 * Two different schedules with the same rate (q8h and tid) have the SAME RATE. That is a statement about the
 * number of administrations per period only, not about identical dosing times.
 */
public final class MedicationFrequencyNormalizer {

    /** count is null only for a bare "as needed" without a rate (then asNeeded is true and periodHours is null). */
    public record Frequency(BigDecimal count, BigDecimal periodHours, boolean asNeeded) {
        public Frequency {
            if (count == null) {
                if (!asNeeded || periodHours != null) throw new IllegalArgumentException("only a bare as-needed has no rate");
            } else if (periodHours == null || count.signum() <= 0 || periodHours.signum() <= 0) {
                throw new IllegalArgumentException("count and period must be positive");
            }
        }

        public boolean hasRate() {
            return count != null;
        }

        /** Stable text for details, e.g. "1/8h" or "prn" or "3/24h prn". */
        public String canonical() {
            String rate = hasRate() ? count.stripTrailingZeros().toPlainString() + "/"
                    + periodHours.stripTrailingZeros().toPlainString() + "h" : "";
            return (rate + (asNeeded ? (rate.isEmpty() ? "prn" : " prn") : "")).trim();
        }
    }

    public enum Relation { SAME_RATE, DIFFERENT_RATE, NOT_COMPARABLE }

    public record Comparison(Relation relation, String reason) {}

    private static final BigDecimal DAY = BigDecimal.valueOf(24);
    private static final BigDecimal WEEK = BigDecimal.valueOf(168);

    private static final Map<String, BigDecimal> WORDS = Map.of("once", BigDecimal.ONE, "one", BigDecimal.ONE,
            "twice", BigDecimal.valueOf(2), "two", BigDecimal.valueOf(2), "thrice", BigDecimal.valueOf(3),
            "three", BigDecimal.valueOf(3), "four", BigDecimal.valueOf(4), "five", BigDecimal.valueOf(5),
            "six", BigDecimal.valueOf(6));

    private static final Map<String, BigDecimal> ABBREVIATIONS = Map.of("bid", BigDecimal.valueOf(2),
            "bd", BigDecimal.valueOf(2), "tid", BigDecimal.valueOf(3), "tds", BigDecimal.valueOf(3),
            "qid", BigDecimal.valueOf(4), "qds", BigDecimal.valueOf(4));

    private static final Set<String> AMBIGUOUS_TOKENS = Set.of("od", "qd", "qod", "hs", "qhs", "qam", "qpm");

    private static final Pattern AS_NEEDED = Pattern.compile(
            "\\b(?:prn|as needed|as required|when needed|when required|if needed|if required)\\b");
    private static final Pattern TIMING = Pattern.compile(
            "\\b(?:morning|evening|night|bedtime|noon|midday|meals?|food|breakfast|lunch|dinner|before|after|with)\\b");
    private static final Pattern MONTH_YEAR = Pattern.compile(
            "\\b(?:monthly|yearly|annually|month|months|year|years)\\b");

    private static final String PERIOD = "(daily|a day|per day|each day|weekly|a week|per week|each week)";
    private static final Pattern WORD_PERIOD = Pattern.compile("^(once|twice|thrice) " + PERIOD + "$");
    private static final Pattern N_TIMES = Pattern.compile("^(\\d+|one|two|three|four|five|six) times? " + PERIOD + "$");
    private static final Pattern PLAIN = Pattern.compile("^(daily|weekly|every day|every week|each day|each week)$");
    private static final Pattern EVERY_N = Pattern.compile(
            "^every (\\d+(?:\\.\\d+)?|one|two|three|four|six|eight|twelve) (hours?|hrs?|h|days?|weeks?)$");
    private static final Pattern EVERY_OTHER = Pattern.compile("^every other (day|week)$");
    private static final Pattern Q_HOURS = Pattern.compile("^q ?(\\d+(?:\\.\\d+)?) ?(?:h|hr|hrs|hours?)$");

    private MedicationFrequencyNormalizer() {}

    public static Parsed<Frequency> normalize(String raw) {
        String s = MedicationText.clean(raw);
        if (s.isEmpty()) return Parsed.notAssessed(MedicationText.VALUE_EMPTY);
        if (MedicationText.hasNonLatinLetter(s)) return Parsed.notAssessed(MedicationText.UNSUPPORTED_LANGUAGE);
        if (MedicationText.hasDecimalComma(s)) return Parsed.notAssessed(MedicationText.AMBIGUOUS_DECIMAL_SEPARATOR);
        s = MedicationText.stripAbbreviationDots(s).replace(",", " ").replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return Parsed.notAssessed(MedicationText.VALUE_EMPTY);

        for (String token : s.split(" ")) {
            if (AMBIGUOUS_TOKENS.contains(token)) return Parsed.notAssessed("ambiguous_abbreviation");
        }
        if (MedicationText.hasNumericRange(s)) return Parsed.notAssessed(MedicationText.RANGE_NOT_SUPPORTED);
        if (MONTH_YEAR.matcher(s).find()) return Parsed.notAssessed("ambiguous_period");

        boolean asNeeded = AS_NEEDED.matcher(s).find();
        String rest = AS_NEEDED.matcher(s).replaceAll(" ").replaceAll("\\s+", " ").trim();
        if (rest.isEmpty()) {
            return asNeeded ? Parsed.ok(new Frequency(null, null, true)) : Parsed.notAssessed(MedicationText.VALUE_EMPTY);
        }

        Parsed<Frequency> rate = rate(rest, asNeeded);
        if (rate != null) return rate;
        if (TIMING.matcher(rest).find()) return Parsed.notAssessed("timing_qualifier_unsupported");
        return Parsed.notAssessed("unsupported_frequency");
    }

    /** null if the text is not a recognised rate form. */
    private static Parsed<Frequency> rate(String s, boolean asNeeded) {
        BigDecimal count;
        BigDecimal period;
        Matcher m;
        if ((m = WORD_PERIOD.matcher(s)).matches()) {
            count = WORDS.get(m.group(1));
            period = periodOf(m.group(2));
        } else if ((m = N_TIMES.matcher(s)).matches()) {
            count = WORDS.containsKey(m.group(1)) ? WORDS.get(m.group(1)) : new BigDecimal(m.group(1));
            period = periodOf(m.group(2));
        } else if ((m = PLAIN.matcher(s)).matches()) {
            count = BigDecimal.ONE;
            period = s.contains("week") ? WEEK : DAY;
        } else if ((m = EVERY_N.matcher(s)).matches()) {
            BigDecimal n = WORDS.containsKey(m.group(1)) ? WORDS.get(m.group(1)) : numberWord(m.group(1));
            if (n.signum() == 0) return Parsed.notAssessed("zero_frequency");
            count = BigDecimal.ONE;
            period = n.multiply(unitHours(m.group(2)));
        } else if ((m = EVERY_OTHER.matcher(s)).matches()) {
            count = BigDecimal.ONE;
            period = BigDecimal.valueOf(2).multiply(m.group(1).equals("day") ? DAY : WEEK);
        } else if ((m = Q_HOURS.matcher(s)).matches()) {
            BigDecimal n = new BigDecimal(m.group(1));
            if (n.signum() == 0) return Parsed.notAssessed("zero_frequency");
            count = BigDecimal.ONE;
            period = n;
        } else if (ABBREVIATIONS.containsKey(s)) {
            count = ABBREVIATIONS.get(s);
            period = DAY;
        } else {
            return null;
        }
        if (count.signum() == 0) return Parsed.notAssessed("zero_frequency");
        return Parsed.ok(new Frequency(count, period, asNeeded));
    }

    private static BigDecimal numberWord(String s) {
        return switch (s) {
            case "eight" -> BigDecimal.valueOf(8);
            case "twelve" -> BigDecimal.valueOf(12);
            default -> new BigDecimal(s);
        };
    }

    private static BigDecimal periodOf(String text) {
        return text.contains("week") ? WEEK : DAY;
    }

    private static BigDecimal unitHours(String unit) {
        if (unit.startsWith("week")) return WEEK;
        if (unit.startsWith("day")) return DAY;
        return BigDecimal.ONE;
    }

    /** Compares two normalised frequencies. As-needed versus scheduled is never judged (NOT_COMPARABLE). */
    public static Comparison compare(Frequency a, Frequency b) {
        if (a.asNeeded() != b.asNeeded()) return new Comparison(Relation.NOT_COMPARABLE, "prn_vs_scheduled");
        if (!a.hasRate() && !b.hasRate()) return new Comparison(Relation.SAME_RATE, null);
        if (!a.hasRate() || !b.hasRate()) return new Comparison(Relation.NOT_COMPARABLE, "rate_unspecified");
        // count1/period1 == count2/period2  <=>  count1*period2 == count2*period1 (exact)
        boolean same = a.count().multiply(b.periodHours()).compareTo(b.count().multiply(a.periodHours())) == 0;
        return new Comparison(same ? Relation.SAME_RATE : Relation.DIFFERENT_RATE, null);
    }
}
