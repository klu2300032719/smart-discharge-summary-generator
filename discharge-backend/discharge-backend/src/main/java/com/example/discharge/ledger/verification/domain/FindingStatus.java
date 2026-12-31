package com.example.discharge.ledger.verification.domain;

import java.util.EnumSet;
import java.util.Set;

/** Lifecycle of a finding. Only the transition table lives here; enforcement arrives with the review API. */
public enum FindingStatus {
    OPEN, ACKNOWLEDGED, CONFIRMED_ISSUE, DISMISSED, NO_LONGER_DETECTED;

    public Set<FindingStatus> allowedNext() {
        return switch (this) {
            case OPEN -> EnumSet.of(ACKNOWLEDGED, CONFIRMED_ISSUE, DISMISSED, NO_LONGER_DETECTED);
            case ACKNOWLEDGED -> EnumSet.of(OPEN, CONFIRMED_ISSUE, DISMISSED, NO_LONGER_DETECTED);
            case CONFIRMED_ISSUE -> EnumSet.of(OPEN, NO_LONGER_DETECTED);
            case DISMISSED -> EnumSet.of(OPEN);
            case NO_LONGER_DETECTED -> EnumSet.noneOf(FindingStatus.class);
        };
    }

    public boolean canTransitionTo(FindingStatus next) {
        return allowedNext().contains(next);
    }

    /** true while a finding is unresolved from a review point of view. */
    public boolean active() {
        return this == OPEN || this == ACKNOWLEDGED || this == CONFIRMED_ISSUE;
    }
}