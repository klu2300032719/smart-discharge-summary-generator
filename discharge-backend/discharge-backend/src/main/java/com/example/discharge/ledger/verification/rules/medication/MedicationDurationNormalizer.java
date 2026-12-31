package com.example.discharge.ledger.verification.rules.medication;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a recorded English duration ("7 days", "for 2 weeks", "one week", "48 hours") into an exact amount and unit.
 * Hours, days and weeks convert exactly (1 day = 24 h, 1 week = 168 h). Months and years are NOT converted to days
 * (their length varies): they are comparable only with the same calendar unit.
 *
 * NOT_ASSESSED reasons: value_empty, unsupported_language, ambiguous_decimal_separator, range_not_supported,
 * open_ended_duration (ongoing, until review, ...), ambiguous_unit_abbreviation (m, x7), zero_duration,
 * unsupported_duration.
 */
public final class MedicationDurationNormalizer {

    public enum Unit {
        HOUR(BigDecimal.ONE), DAY(BigDecimal.valueOf(24)), WEEK(BigDecimal.valueOf(168)), MONTH(null), YEAR(null);

        private final BigDecimal hours;

        Unit(BigDecimal hours) {
            this.hours = hours;
        }

        /** hours per unit, or null for calendar units of variable length */
        BigDecimal hoursPerUnit() {
            return hours;
        }
    }

    public record Duration(BigDecimal amount, Unit unit) {

        /** Exact length in hours; empty for months and years. */
        public Optional<BigDecimal> hours() {
            return unit.hoursPerUnit() == null ? Optional.empty() : Optional.of(amount.multiply(unit.hoursPerUnit()));
        }

        public String canonical() {
            return amount.toPlainString() + " " + unit.name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public enum Relation { SAME, DIFFERENT, NOT_COMPARABLE }

    public record Comparison(Relation relation, String reason) {}

    private static final Map<String, BigDecimal> WORDS = Map.ofEntries(
            Map.entry("one", BigDecimal.valueOf(1)), Map.entry("two", BigDecimal.valueOf(2)),
            Map.entry("three", BigDecimal.valueOf(3)), Map.entry("four", BigDecimal.valueOf(4)),
            Map.entry("five", BigDecimal.valueOf(5)), Map.entry("six", BigDecimal.valueOf(6)),
            Map.entry("seven", BigDecimal.valueOf(7)), Map.entry("eight", BigDecimal.valueOf(8)),
            Map.entry("nine", BigDecimal.valueOf(9)), Map.entry("ten", BigDecimal.valueOf(10)),
            Map.entry("fourteen", BigDecimal.valueOf(14)));

    private static final Set<String> OPEN_ENDED = Set.of("ongoing", "continuous", "continuing", "indefinitely",
            "long term", "long-term", "lifelong", "life long", "until review", "until further notice",
            "until follow up", "until follow-up");

    private static final Pattern DURATION = Pattern.compile(
            "^(?:for )?(\\d+(?:\\.\\d+)?|one|two|three|four|five|six|seven|eight|nine|ten|fourteen) ?"
                    + "(hours?|hrs?|h|days?|d|weeks?|wks?|w|months?|mos?|years?|yrs?)$");
    private static final Pattern AMBIGUOUS_UNIT = Pattern.compile("^(?:for )?(?:\\d+(?:\\.\\d+)?) ?(?:m|y)$");
    private static final Pattern TIMES_PREFIX = Pattern.compile("^x ?\\d.*$");

    private MedicationDurationNormalizer() {}

    public static Parsed<Duration> normalize(String raw) {
        String s = MedicationText.clean(raw);
        if (s.isEmpty()) return Parsed.notAssessed(MedicationText.VALUE_EMPTY);
        if (MedicationText.hasNonLatinLetter(s)) return Parsed.notAssessed(MedicationText.UNSUPPORTED_LANGUAGE);
        if (MedicationText.hasDecimalComma(s)) return Parsed.notAssessed(MedicationText.AMBIGUOUS_DECIMAL_SEPARATOR);
        s = MedicationText.stripAbbreviationDots(s).replaceAll("\\s+", " ").trim();

        if (OPEN_ENDED.contains(s)) return Parsed.notAssessed("open_ended_duration");
        if (MedicationText.hasNumericRange(s)) return Parsed.notAssessed(MedicationText.RANGE_NOT_SUPPORTED);
        if (TIMES_PREFIX.matcher(s).matches() || AMBIGUOUS_UNIT.matcher(s).matches()) {
            return Parsed.notAssessed("ambiguous_unit_abbreviation");
        }
        Matcher m = DURATION.matcher(s);
        if (!m.matches()) return Parsed.notAssessed("unsupported_duration");
        BigDecimal amount = WORDS.containsKey(m.group(1)) ? WORDS.get(m.group(1)) : new BigDecimal(m.group(1));
        if (amount.signum() == 0) return Parsed.notAssessed("zero_duration");
        return Parsed.ok(new Duration(amount, unitOf(m.group(2))));
    }

    private static Unit unitOf(String u) {
        if (u.startsWith("h")) return Unit.HOUR;
        if (u.startsWith("d")) return Unit.DAY;
        if (u.startsWith("w")) return Unit.WEEK;
        if (u.startsWith("m")) return Unit.MONTH;
        return Unit.YEAR;
    }

    public static Comparison compare(Duration a, Duration b) {
        Optional<BigDecimal> ha = a.hours();
        Optional<BigDecimal> hb = b.hours();
        if (ha.isPresent() && hb.isPresent()) {
            return new Comparison(ha.get().compareTo(hb.get()) == 0 ? Relation.SAME : Relation.DIFFERENT, null);
        }
        if (a.unit() == b.unit()) {
            return new Comparison(a.amount().compareTo(b.amount()) == 0 ? Relation.SAME : Relation.DIFFERENT, null);
        }
        return new Comparison(Relation.NOT_COMPARABLE, "calendar_unit_ambiguous");
    }
}
