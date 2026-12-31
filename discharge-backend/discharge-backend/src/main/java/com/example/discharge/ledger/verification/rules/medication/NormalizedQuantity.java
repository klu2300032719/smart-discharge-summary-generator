package com.example.discharge.ledger.verification.rules.medication;

import java.math.BigDecimal;
import java.util.Objects;

/** An exact amount with a supported unit. Comparison is exact decimal arithmetic; no rounding, no floating point. */
public record NormalizedQuantity(BigDecimal amount, MedicationUnitNormalizer.Unit unit) {

    public enum Relation {
        /** same unit and numerically equal (1.0 mg and 1 mg) */
        IDENTICAL,
        /** same dimension, written in different units, exactly equal after conversion (1 g and 1000 mg) */
        EQUIVALENT_AFTER_CONVERSION,
        /** same dimension and exactly unequal */
        DIFFERENT,
        /** different dimensions: no conversion exists (mg vs mL, tablet vs capsule, IU vs unit) */
        NOT_COMPARABLE
    }

    public record Comparison(Relation relation, String reason) {}

    public NormalizedQuantity {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(unit, "unit");
    }

    /** The amount expressed in the base unit of its dimension (mass: mg, volume: mL), exactly. */
    public BigDecimal baseAmount() {
        return amount.multiply(unit.toBase());
    }

    public static Comparison compare(NormalizedQuantity a, NormalizedQuantity b) {
        if (a.unit().dimension() != b.unit().dimension()) {
            return new Comparison(Relation.NOT_COMPARABLE, "unsupported_conversion");
        }
        boolean equal = a.baseAmount().compareTo(b.baseAmount()) == 0;
        if (!equal) return new Comparison(Relation.DIFFERENT, null);
        boolean sameUnit = a.unit().canonical().equals(b.unit().canonical());
        return new Comparison(sameUnit ? Relation.IDENTICAL : Relation.EQUIVALENT_AFTER_CONVERSION, null);
    }

    /** Canonical text for finding details, e.g. "500 mg". */
    public String canonical() {
        return amount.toPlainString() + " " + unit.canonical();
    }
}
