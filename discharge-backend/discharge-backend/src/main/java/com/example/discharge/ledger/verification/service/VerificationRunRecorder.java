package com.example.discharge.ledger.verification.service;

import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.verification.domain.FactVerificationResult;
import com.example.discharge.ledger.verification.domain.VerificationFinding;
import com.example.discharge.ledger.verification.domain.VerificationRunStatus;
import com.example.discharge.ledger.verification.domain.VerificationScope;
import com.example.discharge.ledger.verification.domain.VerificationTriggerType;
import com.example.discharge.ledger.verification.repository.FactVerificationResultEntity;
import com.example.discharge.ledger.verification.repository.FactVerificationResultRepository;
import com.example.discharge.ledger.verification.repository.VerificationFindingEntity;
import com.example.discharge.ledger.verification.repository.VerificationFindingRepository;
import com.example.discharge.ledger.verification.repository.VerificationJson;
import com.example.discharge.ledger.verification.repository.VerificationRunEntity;
import com.example.discharge.ledger.verification.repository.VerificationRunRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * All writes of the verification engine, each in a well-defined transaction. It writes ONLY the verification
 * tables. Module 1 data is reached exclusively through the ledger.api read contracts.
 *
 *  - start():               REQUIRES_NEW. Inserts the RUNNING row (single-flight via the unique active_key).
 *  - persistAndComplete():  one transaction: re-checks fact versions, stores results and findings (append-only)
 *                           and only then marks the run COMPLETED. If anything fails, nothing is stored.
 *  - fail():                REQUIRES_NEW, so the FAILED status survives the rollback of the work transaction.
 */
@Service
public class VerificationRunRecorder {

    private static final Logger log = LoggerFactory.getLogger(VerificationRunRecorder.class);

    private final VerificationRunRepository runs;
    private final VerificationFindingRepository findings;
    private final FactVerificationResultRepository results;
    private final VerificationSnapshotLoader loader;
    private final Clock clock;

    public VerificationRunRecorder(VerificationRunRepository runs, VerificationFindingRepository findings,
                                   FactVerificationResultRepository results, VerificationSnapshotLoader loader, Clock clock) {
        this.runs = runs;
        this.findings = findings;
        this.results = results;
        this.loader = loader;
        this.clock = clock;
    }

    /**
     * @return the id of the new RUNNING run
     * @throws VerificationAlreadyRunningException if a non-abandoned run is active for the case
     * @throws org.springframework.dao.DataIntegrityViolationException on a lost race or an unknown case
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String start(String caseId, VerificationTriggerType trigger, String requestedBy, String rulesetVersion,
                        String engineVersion, String configHash, Duration abandonedAfter) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Optional<VerificationRunEntity> active = runs.findByActiveKey(caseId);
        if (active.isPresent()) {
            VerificationRunEntity old = active.get();
            if (old.getStartedAt().isAfter(now.minus(abandonedAfter))) {
                throw new VerificationAlreadyRunningException(caseId, old.getId());
            }
            // The process that owned this run evidently died; release the case.
            log.warn("Marking abandoned verification run {} of case {} as FAILED", old.getId(), caseId);
            finish(old, VerificationRunStatus.FAILED, now, "abandoned: no completion after " + abandonedAfter);
            runs.saveAndFlush(old);
        }
        VerificationRunEntity run = new VerificationRunEntity();
        run.setId(UUID.randomUUID().toString());
        run.setCaseId(caseId);
        run.setScope(VerificationScope.CASE.name());
        run.setTriggerType(trigger.name());
        run.setRulesetVersion(rulesetVersion);
        run.setEngineVersion(engineVersion);
        run.setConfigHash(configHash);
        run.setStatus(VerificationRunStatus.RUNNING.name());
        run.setStartedAt(now);
        run.setRequestedBy(requestedBy);
        run.setActiveKey(caseId);
        runs.saveAndFlush(run);
        return run.getId();
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public Optional<String> activeRunId(String caseId) {
        return runs.findByActiveKey(caseId).map(VerificationRunEntity::getId);
    }

    @Transactional
    public RunSummary persistAndComplete(RunPlan plan) {
        VerificationRunEntity run = runs.findById(plan.runId())
                .orElseThrow(() -> new IllegalStateException("run vanished: " + plan.runId()));
        if (!VerificationRunStatus.RUNNING.name().equals(run.getStatus())) {
            throw new IllegalStateException("run " + plan.runId() + " is not RUNNING");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        // Re-check the fact versions immediately before persisting: a fact edited during the run makes its
        // result stale. Stale results are kept (flagged) but produce no findings.
        // The current facts are read in a NEW transaction (fresh snapshot, see the loader), never from this
        // transaction's possibly older REPEATABLE READ snapshot.
        List<FactSnapshot> currentFacts = loader.currentFacts(plan.caseId());

        // Case-level guard: a fact ADDED or REMOVED since the snapshot was loaded makes the whole snapshot outdated
        // (pairings, duplicate/missing-attribute judgements ...). Nothing is persisted; the run FAILS (see service).
        if (!FactSetFingerprint.of(currentFacts).equals(plan.factSetFingerprint())) {
            Set<String> before = plan.facts().stream().map(FactSnapshot::factId).collect(Collectors.toCollection(TreeSet::new));
            Set<String> after = currentFacts.stream().map(FactSnapshot::factId).collect(Collectors.toCollection(TreeSet::new));
            Set<String> added = new TreeSet<>(after);
            added.removeAll(before);
            Set<String> removed = new TreeSet<>(before);
            removed.removeAll(after);
            throw new FactSetChangedException("fact set of case " + plan.caseId() + " changed during the run (added="
                    + added.size() + ", removed=" + removed.size() + "); the snapshot is outdated, run again");
        }

        Map<String, Long> currentVersions = currentFacts.stream()
                .collect(Collectors.toMap(FactSnapshot::factId, FactSnapshot::version));
        Set<String> stale = new HashSet<>();
        for (FactSnapshot f : plan.facts()) {
            Long currentVersion = currentVersions.get(f.factId());
            if (currentVersion == null || currentVersion != f.version()) stale.add(f.factId());
        }

        // A finding depends on its primary fact, its comparison fact AND every declared dependency fact (name facts
        // used for pairing, sibling facts of an entry, ...). If ANY of them changed during the run, the finding is
        // outdated: it is not persisted, and the results of every fact it depends on are marked stale.
        Set<String> staleResults = new HashSet<>(stale);
        Set<String> outdated = new HashSet<>();
        for (VerificationFinding f : plan.findings()) {
            Set<String> deps = f.allDependencyFactIds();
            if (deps.stream().anyMatch(stale::contains)) {
                outdated.add(f.id());
                staleResults.addAll(deps);
            }
        }

        for (FactVerificationResult r : plan.results()) {
            results.save(resultEntity(r, plan, staleResults.contains(r.factId()), now));
        }
        int created = 0;
        for (VerificationFinding f : plan.findings()) {
            if (outdated.contains(f.id())) continue;
            findings.save(findingEntity(f));
            created++;
        }
        results.flush();
        findings.flush();

        run.setInputHash(plan.inputHash());
        run.setFactsAssessed(plan.results().size());
        run.setFactsStale(staleResults.size());
        run.setFindingsCreated(created);
        finish(run, VerificationRunStatus.COMPLETED, now, null);
        runs.saveAndFlush(run);
        return new RunSummary(run.getId(), plan.caseId(), VerificationRunStatus.COMPLETED, plan.rulesetVersion(),
                plan.configHash(), plan.inputHash(), plan.results().size(), staleResults.size(), created);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void fail(String runId, String message) {
        runs.findById(runId).ifPresent(run -> {
            if (VerificationRunStatus.RUNNING.name().equals(run.getStatus())) {
                finish(run, VerificationRunStatus.FAILED, clock.instant().truncatedTo(ChronoUnit.MICROS), message);
                runs.saveAndFlush(run);
            }
        });
    }

    private static void finish(VerificationRunEntity run, VerificationRunStatus status, Instant at, String error) {
        run.setStatus(status.name());
        run.setFinishedAt(at);
        run.setActiveKey(null);
        if (error != null) run.setErrorMessage(error.length() > 1900 ? error.substring(0, 1900) : error);
    }

    private static FactVerificationResultEntity resultEntity(FactVerificationResult r, RunPlan plan, boolean stale,
                                                             Instant now) {
        FactVerificationResultEntity e = new FactVerificationResultEntity();
        e.setId(r.id());
        e.setRunId(plan.runId());
        e.setFactId(r.factId());
        e.setFactVersion(r.factVersion());
        e.setFactContentHash(plan.facts().stream().filter(f -> f.factId().equals(r.factId())).findFirst()
                .orElseThrow().contentHash());
        e.setEvidenceState(r.evidenceState().name());
        e.setSupportState(r.supportState().name());
        e.setClinicalValidationState(r.clinicalValidationState().name());
        e.setRuleOutcomes(VerificationJson.outcomes(r.ruleOutcomes()));
        e.setRulesetVersion(plan.rulesetVersion());
        e.setInputHash(r.inputHash());
        e.setStale(stale);
        e.setCreatedAt(now);
        return e;
    }

    /**
     * The finding table snapshots only the primary evidence in columns. The comparison evidence is frozen into the
     * details JSON (comparisonEvidence.*), so the finding stays explainable even if the compared fact changes later.
     */
    static Map<String, String> withComparisonEvidence(VerificationFinding f) {
        EvidenceSnapshot ev = f.comparisonEvidence();
        if (ev == null) return f.details();
        Map<String, String> d = new TreeMap<>(f.details());
        d.put("comparisonEvidence.documentId", ev.documentId());
        d.put("comparisonEvidence.pageNo", String.valueOf(ev.pageNo()));
        d.put("comparisonEvidence.text", ev.text());
        if (ev.start() != null) d.put("comparisonEvidence.start", String.valueOf(ev.start()));
        if (ev.end() != null) d.put("comparisonEvidence.end", String.valueOf(ev.end()));
        if (ev.pageContentHash() != null) d.put("comparisonEvidence.pageHash", ev.pageContentHash());
        return d;
    }

    private static VerificationFindingEntity findingEntity(VerificationFinding f) {
        VerificationFindingEntity e = new VerificationFindingEntity();
        e.setId(f.id());
        e.setRunId(f.runId());
        e.setCaseId(f.caseId());
        e.setRuleId(f.ruleId());
        e.setRuleVersion(f.ruleVersion());
        e.setFindingType(f.findingType().name());
        e.setSeverity(f.severity().name());
        e.setStatus(f.status().name());
        e.setReviewRequired(f.reviewRequired());
        e.setPrimaryFactId(f.primaryFactId());
        e.setComparisonFactId(f.comparisonFactId());
        e.setFingerprint(f.fingerprint());
        e.setEvidenceDocumentId(f.primaryEvidence().documentId());
        e.setEvidencePageNo(f.primaryEvidence().pageNo());
        e.setEvidenceText(f.primaryEvidence().text());
        e.setEvidenceStart(f.primaryEvidence().start());
        e.setEvidenceEnd(f.primaryEvidence().end());
        e.setEvidencePageHash(f.primaryEvidence().pageContentHash());
        e.setExplanationTemplate(f.explanationTemplate());
        e.setExplanationParams(VerificationJson.map(f.explanationParams()));
        e.setDetails(VerificationJson.map(withComparisonEvidence(f)));
        e.setCreatedAt(f.createdAt());
        return e;
    }
}
