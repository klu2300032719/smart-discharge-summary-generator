package com.example.discharge.ledger.domain;

/** Kind of clinical fact. Medication fields share a group_id (one medication entry). */
public enum FactType {
    DIAGNOSIS, MEDICATION_NAME, DOSE, FREQUENCY, DURATION, ROUTE, ALLERGY, INSTRUCTION, FOLLOW_UP;

    /** Single-valued fields attached to a medication entry (candidates for conflict detection). */
    public boolean isMedicationField() {
        return this == MEDICATION_NAME || this == DOSE || this == FREQUENCY || this == DURATION || this == ROUTE;
    }
}
