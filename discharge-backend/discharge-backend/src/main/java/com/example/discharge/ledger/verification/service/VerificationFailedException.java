package com.example.discharge.ledger.verification.service;

/** The run could not be completed; it has been recorded as FAILED and nothing of it was persisted. */
public class VerificationFailedException extends RuntimeException {

    private final String runId;

    public VerificationFailedException(String runId, Throwable cause) {
        super("Verification run " + runId + " failed: " + cause.getClass().getSimpleName(), cause);
        this.runId = runId;
    }

    public String runId() {
        return runId;
    }
}