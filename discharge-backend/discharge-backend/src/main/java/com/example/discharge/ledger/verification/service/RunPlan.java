package com.example.discharge.ledger.verification.service;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.verification.domain.FactVerificationResult;
import com.example.discharge.ledger.verification.domain.VerificationFinding;
import java.util.List;

/** Everything a run computed, ready to be stored in one transaction (computed purely, before any write). */
record RunPlan(String runId, String caseId, String rulesetVersion, String configHash, String inputHash,
               List<FactSnapshot> facts, List<FactVerificationResult> results, List<VerificationFinding> findings,
               String factSetFingerprint) {}
