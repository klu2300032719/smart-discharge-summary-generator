package com.example.discharge.ledger.verification.domain;

/**
 * PROVISIONAL review priority, pending review by a qualified clinician. It expresses how urgently a
 * human should look at a finding, NOT that a medication difference or anything else is clinically
 * dangerous or wrong.
 */
public enum FindingSeverity {
    INFO, LOW, MEDIUM, HIGH, CRITICAL;

    /** Findings of this severity must be looked at by a clinician (MEDIUM and above). */
    public boolean requiresReview() {
        return compareTo(MEDIUM) >= 0;
    }

    /** Findings of this severity are meant to hold approval/release while active (HIGH and above). */
    public boolean holdsRelease() {
        return compareTo(HIGH) >= 0;
    }
}