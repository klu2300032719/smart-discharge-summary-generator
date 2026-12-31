package com.example.discharge.ledger.verification.service;

import com.example.discharge.ledger.verification.domain.VerificationRunStatus;

/**
 * Outcome of a completed run.
 *
 * @param factsStale facts that changed while the run was in progress; their results are stored with stale=true
 *                   and no findings were stored for them
 */
public record RunSummary(String runId, String caseId, VerificationRunStatus status, String rulesetVersion,
                         String configHash, String inputHash, int factsAssessed, int factsStale, int findingsCreated) {}