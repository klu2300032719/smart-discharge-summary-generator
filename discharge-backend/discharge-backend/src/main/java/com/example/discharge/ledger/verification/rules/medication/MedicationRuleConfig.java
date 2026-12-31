package com.example.discharge.ledger.verification.rules.medication;

import com.example.discharge.ledger.domain.FactType;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Parameters of the medication rules. They travel in the rule set parameters, so they are part of the config hash.
 *
 * m07.requiredFields: medication fields whose ABSENCE makes M07 report an incomplete entry (a duplicated field is
 * always reported). Default: MEDICATION_NAME and DOSE. This is an uncalibrated research default, not a clinical
 * standard: many records legitimately omit frequency, duration or route.
 */
public record MedicationRuleConfig(Set<FactType> requiredFields) {

    public static final String REQUIRED_FIELDS = "m07.requiredFields";

    public MedicationRuleConfig {
        Set<FactType> copy = requiredFields.isEmpty() ? EnumSet.noneOf(FactType.class) : EnumSet.copyOf(requiredFields);
        for (FactType t : copy) {
            if (!t.isMedicationField()) throw new IllegalArgumentException(REQUIRED_FIELDS + ": not a medication field: " + t);
        }
        requiredFields = Collections.unmodifiableSet(copy);
    }

    public static MedicationRuleConfig defaults() {
        return new MedicationRuleConfig(EnumSet.of(FactType.MEDICATION_NAME, FactType.DOSE));
    }

    public static MedicationRuleConfig from(Map<String, String> parameters) {
        String v = parameters.get(REQUIRED_FIELDS);
        if (v == null) return defaults();
        Set<FactType> set = EnumSet.noneOf(FactType.class);
        Arrays.stream(v.split(",")).map(String::trim).filter(s -> !s.isEmpty()).forEach(s -> set.add(FactType.valueOf(s)));
        return new MedicationRuleConfig(set);
    }

    /** Sorted, so the config hash is stable. */
    public Map<String, String> toMap() {
        return Map.of(REQUIRED_FIELDS, requiredFields.stream().map(Enum::name).sorted().collect(Collectors.joining(",")));
    }
}
