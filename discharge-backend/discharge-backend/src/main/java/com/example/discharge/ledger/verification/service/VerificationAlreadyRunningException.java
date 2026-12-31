package com.example.discharge.ledger.verification.service;

/** A verification run is already active for the case (single-flight guard). */
public class VerificationAlreadyRunningException extends RuntimeException {

    private final String activeRunId;

    public VerificationAlreadyRunningException(String caseId, String activeRunId) {
        super("A verification run is already active for case " + caseId + " (run " + activeRunId + ")");
        this.activeRunId = activeRunId;
    }

    public String activeRunId() {
        return activeRunId;
    }
}