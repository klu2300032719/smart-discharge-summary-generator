package com.example.discharge.ledger.verification.rules.medication;

import java.util.Objects;

/**
 * Result of normalising one recorded text value: either a value, or an explicit reason why it cannot be
 * assessed. Normalisers never guess: anything unsupported, ambiguous or malformed is a NOT_ASSESSED reason.
 */
public record Parsed<T>(T value, String reason) {

    public Parsed {
        if ((value == null) == (reason == null)) {
            throw new IllegalArgumentException("exactly one of value and reason must be set");
        }
    }

    public static <T> Parsed<T> ok(T value) {
        return new Parsed<>(Objects.requireNonNull(value, "value"), null);
    }

    public static <T> Parsed<T> notAssessed(String reason) {
        return new Parsed<>(null, Objects.requireNonNull(reason, "reason"));
    }

    public boolean isOk() {
        return value != null;
    }

    /** Re-labels a failure of another type, keeping its reason. */
    public <U> Parsed<U> failure() {
        if (isOk()) throw new IllegalStateException("not a failure");
        return notAssessed(reason);
    }
}
