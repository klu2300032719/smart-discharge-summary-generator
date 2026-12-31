package com.example.discharge.ledger.verification.service;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.verification.domain.ClinicalValidationState;
import com.example.discharge.ledger.verification.domain.FactVerificationResult;
import com.example.discharge.ledger.verification.domain.FindingStatus;
import com.example.discharge.ledger.verification.domain.RuleOutcome;
import com.example.discharge.ledger.verification.domain.VerificationFinding;
import com.example.discharge.ledger.verification.domain.VerificationTriggerType;
import com.example.discharge.ledger.verification.rules.InputHashing;
import com.example.discharge.ledger.verification.rules.RawFinding;
import com.example.discharge.ledger.verification.rules.RuleSet;
import com.example.discharge.ledger.verification.rules.RuleSetResult;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceStateDeriver;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

/**
 * Runs the deterministic evidence verification of one case.
 *
 *  1. create a RUNNING run (single-flight per case)            -> recorder.start (own transaction)
 *  2. read facts and pages as one consistent snapshot          -> loader (ledger.api contracts only)
 *  3. evaluate the rules (pure, no database)                   -> RuleSet
 *  4. derive evidence/support states and build the results     -> pure
 *  5. re-check fact versions, persist, complete                -> recorder.persistAndComplete (one transaction)
 *  6. on any failure: mark the run FAILED (separate transaction) and report it
 *
 * This service never modifies, corrects, approves or rejects a fact, and never exposes anything to patients.
 * It is deliberately NOT @Transactional itself: each step owns its transaction.
 */
public class VerificationRunService {

    public static final String ENGINE_VERSION = "verification-engine-2B.1";

    private static final Logger log = LoggerFactory.getLogger(VerificationRunService.class);

    private final VerificationRunRecorder recorder;
    private final VerificationSnapshotLoader loader;
    private final RuleSet ruleSet;
    private final EvidenceRuleConfig evidenceConfig;
    private final Clock clock;
    private final Duration abandonedAfter;

    public VerificationRunService(VerificationRunRecorder recorder, VerificationSnapshotLoader loader, RuleSet ruleSet,
                                  EvidenceRuleConfig evidenceConfig, Clock clock, Duration abandonedAfter) {
        this.recorder = recorder;
        this.loader = loader;
        this.ruleSet = ruleSet;
        this.evidenceConfig = evidenceConfig;
        this.clock = clock;
        this.abandonedAfter = abandonedAfter;
    }

    /**
     * @throws VerificationAlreadyRunningException if another run of the same case is active
     * @throws VerificationFailedException         if the run failed (it is recorded as FAILED, nothing else is stored)
     */
    public RunSummary run(String caseId, VerificationTriggerType trigger, String requestedBy) {
        if (caseId == null || caseId.isBlank()) throw new IllegalArgumentException("caseId is required");
        if (requestedBy == null || requestedBy.isBlank()) throw new IllegalArgumentException("requestedBy is required");
        String configHash = ruleSet.configHash();

        String runId;
        try {
            runId = recorder.start(caseId, trigger, requestedBy, ruleSet.version(), ENGINE_VERSION, configHash, abandonedAfter);
        } catch (DataIntegrityViolationException e) {
            Optional<String> active = recorder.activeRunId(caseId);
            if (active.isPresent()) throw new VerificationAlreadyRunningException(caseId, active.get());
            throw new IllegalArgumentException("Cannot start a verification run for case " + caseId + " (unknown case?)", e);
        } catch (ObjectOptimisticLockingFailureException | PessimisticLockingFailureException e) {
            // Lost a race with another request that is creating the run or recovering the same abandoned run
            // (version-checked update of the old run, or a lock wait/deadlock on the single-flight index).
            // Nothing was created by this request. Only raised by recorder.start; later steps are not covered.
            throw new VerificationAlreadyRunningException(caseId, recorder.activeRunId(caseId).orElse(null));
        }

        try {
            VerificationSnapshotLoader.Snapshot snapshot = loader.load(caseId);
            RuleSetResult result = ruleSet.evaluate(caseId, snapshot.facts(), snapshot.pages());
            RunPlan plan = plan(runId, caseId, snapshot, result, configHash);
            return recorder.persistAndComplete(plan);
        } catch (RuntimeException e) {
            try {
                recorder.fail(runId, describe(e));
            } catch (RuntimeException failure) {
                e.addSuppressed(failure);
                log.error("Could not record failure of verification run {}", runId, failure);
            }
            throw new VerificationFailedException(runId, e);
        }
    }

    private RunPlan plan(String runId, String caseId, VerificationSnapshotLoader.Snapshot snapshot, RuleSetResult result,
                         String configHash) {
        Map<String, SourcePageSnapshot> pages = new HashMap<>();
        for (SourcePageSnapshot p : snapshot.pages()) pages.put(p.documentId() + "#" + p.pageNo(), p);

        List<FactSnapshot> facts = snapshot.facts().stream().sorted(Comparator.comparing(FactSnapshot::factId)).toList();
        List<FactVerificationResult> results = facts.stream().map(f -> {
            SourcePageSnapshot page = pages.get(f.evidence().documentId() + "#" + f.evidence().pageNo());
            List<RuleOutcome> outcomes = result.outcomes().stream().filter(o -> f.factId().equals(o.factId())).toList();
            EvidenceStateDeriver.Derived d = EvidenceStateDeriver.derive(f, page, evidenceConfig, outcomes);
            return new FactVerificationResult(UUID.randomUUID().toString(), runId, f.factId(), f.version(),
                    d.evidenceState(), d.supportState(), ClinicalValidationState.NOT_ASSESSED, outcomes,
                    InputHashing.factInputHash(f, page, ruleSet.version(), configHash));
        }).toList();

        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        List<VerificationFinding> findings = result.findings().stream().map(rf -> toFinding(rf, runId, caseId, now)).toList();
        String inputHash = InputHashing.runInputHash(caseId, facts, snapshot.pages(), ruleSet.version(), configHash);
        return new RunPlan(runId, caseId, ruleSet.version(), configHash, inputHash, facts, results, findings);
    }

    private static VerificationFinding toFinding(RawFinding rf, String runId, String caseId, java.time.Instant now) {
        return new VerificationFinding(UUID.randomUUID().toString(), runId, caseId, rf.ruleId(), rf.ruleVersion(),
                rf.type(), rf.severity(), FindingStatus.OPEN, rf.reviewRequired(), rf.primaryFact().factId(),
                rf.comparisonFact() == null ? null : rf.comparisonFact().factId(), rf.primaryEvidence(),
                rf.comparisonEvidence(), rf.explanationTemplate(), rf.explanationParams(), rf.details(),
                rf.fingerprint(), 0, now);
    }

    private static String describe(RuntimeException e) {
        String m = e.getMessage();
        String text = e.getClass().getSimpleName() + (m == null ? "" : ": " + m);
        Throwable c = e.getCause();
        if (c != null) text += " (caused by " + c.getClass().getSimpleName() + ")";
        return text.length() > 500 ? text.substring(0, 500) : text;
    }
}
