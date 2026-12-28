package com.example.discharge.ledger.verification.domain;

import java.util.Objects;

/**
 * @param factId null for case-level rules
 * @param reason required for NOT_APPLICABLE and NOT_ASSESSED (e.g. "unsupported_language")
 */
public record RuleOutcome(String ruleId, String ruleVersion, String factId, RuleOutcomeStatus status, String reason) {

    public RuleOutcome {
        Objects.requireNonNull(ruleId, "ruleId");
        Objects.requireNonNull(ruleVersion, "ruleVersion");
        Objects.requireNonNull(status, "status");
        if ((status == RuleOutcomeStatus.NOT_APPLICABLE || status == RuleOutcomeStatus.NOT_ASSESSED)
                && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException(status + " needs a reason");
        }
    }
}