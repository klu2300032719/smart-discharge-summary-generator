package com.example.discharge.ledger.verification.service;

/**
 * A fact was added to or removed from the case while a verification run was in progress, so the run's snapshot
 * (and every finding computed from it) is outdated. Nothing is persisted; the run is marked FAILED and must be repeated.
 */
public class FactSetChangedException extends RuntimeException {
    public FactSetChangedException(String message) {
        super(message);
    }
}