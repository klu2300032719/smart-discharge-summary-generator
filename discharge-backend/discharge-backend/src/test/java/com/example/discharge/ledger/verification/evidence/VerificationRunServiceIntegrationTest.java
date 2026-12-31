package com.example.discharge.ledger.verification.evidence;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.domain.*;
import com.example.discharge.ledger.repository.*;
import com.example.discharge.ledger.verification.domain.VerificationTriggerType;
import com.example.discharge.ledger.verification.eval.EvalCase;
import com.example.discharge.ledger.verification.eval.SyntheticCaseGenerator;
import com.example.discharge.ledger.verification.repository.*;
import com.example.discharge.ledger.verification.rules.RuleContext;
import com.example.discharge.ledger.verification.rules.RuleResult;
import com.example.discharge.ledger.verification.rules.RuleSet;
import com.example.discharge.ledger.verification.rules.VerificationRule;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRules;
import com.example.discharge.ledger.verification.service.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** End-to-end tests of the run service against the Flyway-created schema (H2 in MySQL mode). Synthetic data only. */
@SpringBootTest
class VerificationRunServiceIntegrationTest {

    @Autowired VerificationRunService service;
    @Autowired VerificationRunRecorder recorder;
    @Autowired VerificationSnapshotLoader loader;
    @Autowired Clock clock;
    @Autowired PatientCaseRepository cases;
    @Autowired SourceDocumentRepository docs;
    @Autowired DocumentPageRepository pages;
    @Autowired ClinicalFactRepository facts;
    @Autowired VerificationRunRepository runs;
    @Autowired VerificationFindingRepository findings;
    @Autowired FactVerificationResultRepository results;
    @Autowired JdbcTemplate jdbc;

    private static final EvidenceRuleConfig CONFIG = EvidenceRuleConfig.defaults();

    static String id() { return UUID.randomUUID().toString(); }

    // ------------------------------------------------------------------ seeding

    String newCase() {
        PatientCase c = new PatientCase();
        c.setId(id());
        c.setPseudonymId("a".repeat(64));
        c.setLanguage("en");
        c.setStatus(CaseStatus.OPEN);
        c.setCreatedAt(Instant.now());
        c.setCreatedBy("test");
        return cases.save(c).getId();
    }

    String newDoc(String caseId) {
        SourceDocument d = new SourceDocument();
        d.setId(id());
        d.setCaseId(caseId);
        d.setOriginalFileName("synthetic.png");
        d.setMediaType("image/png");
        d.setSha256(ContentHashes.sha256Hex(d.getId()));
        d.setSizeBytes(10);
        d.setStorageUri("file:///x");
        d.setDocumentType(DocumentType.PRESCRIPTION);
        d.setOcrStatus(OcrStatus.PENDING);
        d.setDeclaredSynthetic(true);
        d.setRegisteredAt(Instant.now());
        d.setRegisteredBy("test");
        return docs.save(d).getId();
    }

    void newPage(String docId, int pageNo, String text, String languages) {
        DocumentPage p = new DocumentPage();
        p.setId(id());
        p.setDocumentId(docId);
        p.setPageNo(pageNo);
        p.setOcrText(text);
        p.setOcrEngine("test");
        p.setOcrLanguages(languages);
        p.setCreatedAt(Instant.now());
        pages.save(p);
    }

    ClinicalFact newFact(String caseId, String docId, FactType type, String value, String page, String quote) {
        int s = page.indexOf(quote);
        ClinicalFact f = new ClinicalFact();
        f.setId(id());
        f.setCaseId(caseId);
        f.setFactType(type);
        f.setOrigin(FactOrigin.EXTRACTED);
        f.setExtractedValue(value);
        f.setCurrentValue(value);
        f.setDocumentId(docId);
        f.setPageNo(1);
        f.setEvidenceText(quote);
        f.setEvidenceStart(s < 0 ? null : s);
        f.setEvidenceEnd(s < 0 ? null : s + quote.length());
        f.setGroundingStatus(GroundingStatus.GROUNDED);
        f.setStatus(FactStatus.UNVERIFIED);
        f.setCreatedAt(Instant.now());
        f.setCreatedBy("test");
        f.setUpdatedAt(Instant.now());
        return facts.saveAndFlush(f);
    }

    record Seed(String caseId, String docId, ClinicalFact goodMed, ClinicalFact badDose) {}

    static final String PAGE = "Tab Paracetamol 1500 mg twice daily";

    Seed seed() {
        String c = newCase();
        String d = newDoc(c);
        newPage(d, 1, PAGE, "eng");
        ClinicalFact med = newFact(c, d, FactType.MEDICATION_NAME, "Paracetamol", PAGE, "Paracetamol");
        ClinicalFact dose = newFact(c, d, FactType.DOSE, "500 mg", PAGE, "1500 mg"); // 500 is a substring of 1500
        return new Seed(c, d, med, dose);
    }

    RunSummary run(String caseId) {
        return service.run(caseId, VerificationTriggerType.MANUAL, "tester");
    }

    String ledgerFingerprint(String caseId) {
        return facts.findByCaseId(caseId).stream().sorted(Comparator.comparing(ClinicalFact::getId))
                .map(f -> String.join("|", f.getId(), String.valueOf(f.getStatus()), f.getExtractedValue(), f.getCurrentValue(),
                        f.getEvidenceText(), String.valueOf(f.getEvidenceStart()), String.valueOf(f.getEvidenceEnd()),
                        String.valueOf(f.getGroundingStatus()), String.valueOf(f.getVersion()), String.valueOf(f.getUpdatedAt())))
                .collect(Collectors.joining("\n"))
                + "\nrevisions=" + jdbc.queryForObject("SELECT COUNT(*) FROM fact_revision", Integer.class);
    }

    // ------------------------------------------------------------------ tests

    @Test
    void v2MigrationCreatedTheVerificationTables() {
        for (String t : new String[] {"verification_run", "verification_finding", "fact_verification_result"}) {
            assertNotNull(jdbc.queryForObject("SELECT COUNT(*) FROM " + t, Integer.class), t);
        }
        Integer v2 = jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '2' AND success = TRUE", Integer.class);
        assertEquals(1, v2);
    }

    @Test
    void endToEndRunPersistsStatesFindingsAndSnapshots() {
        Seed s = seed();
        RunSummary r = run(s.caseId());

        VerificationRunEntity run = runs.findById(r.runId()).orElseThrow();
        assertEquals("COMPLETED", run.getStatus());
        assertNull(run.getActiveKey());
        assertNotNull(run.getFinishedAt());
        assertEquals(64, run.getInputHash().length());
        assertEquals(EvidenceRules.RULESET_VERSION, run.getRulesetVersion());
        assertEquals(2, run.getFactsAssessed());
        assertEquals(0, run.getFactsStale());
        assertEquals(1, run.getFindingsCreated());

        List<FactVerificationResultEntity> res = results.findByRunId(r.runId());
        assertEquals(2, res.size());
        res.forEach(x -> {
            assertEquals("NOT_ASSESSED", x.getClinicalValidationState());
            assertFalse(x.isStale());
            assertEquals(64, x.getInputHash().length());
            assertEquals(7, VerificationJson.readOutcomes(x.getRuleOutcomes()).size());
        });
        FactVerificationResultEntity med = res.stream().filter(x -> x.getFactId().equals(s.goodMed().getId())).findFirst().orElseThrow();
        FactVerificationResultEntity dose = res.stream().filter(x -> x.getFactId().equals(s.badDose().getId())).findFirst().orElseThrow();
        assertEquals("TEXTUALLY_SUPPORTED", med.getSupportState());
        assertEquals("EXISTS", med.getEvidenceState());
        assertEquals("UNSUPPORTED", dose.getSupportState());
        assertEquals(s.badDose().getVersion(), dose.getFactVersion());

        List<VerificationFindingEntity> fs = findings.findByRunId(r.runId());
        assertEquals(1, fs.size());
        VerificationFindingEntity f = fs.get(0);
        assertEquals("E03", f.getRuleId());
        assertEquals("OPEN", f.getStatus());
        assertEquals("HIGH", f.getSeverity());
        assertTrue(f.isReviewRequired());
        assertEquals(s.badDose().getId(), f.getPrimaryFactId());
        // immutable evidence snapshot
        assertEquals(s.docId(), f.getEvidenceDocumentId());
        assertEquals(1, f.getEvidencePageNo());
        assertEquals("1500 mg", f.getEvidenceText());
        assertEquals(PAGE.indexOf("1500 mg"), f.getEvidenceStart());
        assertEquals(PAGE.indexOf("1500 mg") + 7, f.getEvidenceEnd());
        assertEquals(ContentHashes.sha256Hex(PAGE), f.getEvidencePageHash());
    }

    @Test
    void module1GroundingWouldHavePassedWhatTheRunRejects() {
        // the stored Module 1 status of the incorrect dose is GROUNDED; the verification run still reports it
        Seed s = seed();
        assertEquals(GroundingStatus.GROUNDED, facts.findById(s.badDose().getId()).orElseThrow().getGroundingStatus());
        RunSummary r = run(s.caseId());
        assertEquals(1, r.findingsCreated());
    }

    @Test
    void aRunNeverModifiesModule1Data() {
        Seed s = seed();
        String before = ledgerFingerprint(s.caseId());
        int factRows = facts.findByCaseId(s.caseId()).size();
        run(s.caseId());
        run(s.caseId());
        assertEquals(before, ledgerFingerprint(s.caseId()));
        assertEquals(factRows, facts.findByCaseId(s.caseId()).size());
        assertEquals(FactStatus.UNVERIFIED, facts.findById(s.badDose().getId()).orElseThrow().getStatus());
    }

    @Test
    void sameInputGivesSameHashesAndFingerprints_changedFactChangesRunHashOnly() {
        Seed s = seed();
        RunSummary a = run(s.caseId());
        RunSummary b = run(s.caseId());
        assertNotEquals(a.runId(), b.runId());
        assertEquals(a.inputHash(), b.inputHash());
        assertEquals(a.configHash(), b.configHash());
        assertEquals(findings.findByRunId(a.runId()).get(0).getFingerprint(), findings.findByRunId(b.runId()).get(0).getFingerprint());

        ClinicalFact good = facts.findById(s.goodMed().getId()).orElseThrow();
        good.setStatus(FactStatus.APPROVED);
        good.setUpdatedAt(Instant.now());
        facts.saveAndFlush(good); // version bump (test-only manipulation)
        RunSummary c = run(s.caseId());
        assertNotEquals(a.inputHash(), c.inputHash());
    }

    @Test
    void duplicateContentFactsEachGetTheirOwnResultAndFinding() {
        String c = newCase();
        String d = newDoc(c);
        newPage(d, 1, PAGE, "eng");
        newFact(c, d, FactType.DOSE, "500 mg", PAGE, "1500 mg");
        newFact(c, d, FactType.DOSE, "500 mg", PAGE, "1500 mg");
        RunSummary r = run(c);
        assertEquals(2, r.factsAssessed());
        assertEquals(2, r.findingsCreated());
    }

    @Test
    void nonEnglishPageIsNotAssessedAndNeverSupported() {
        String c = newCase();
        String d = newDoc(c);
        newPage(d, 1, "Tab Paracetamol 1500 mg", "hin");
        ClinicalFact f = newFact(c, d, FactType.DOSE, "500 mg", "Tab Paracetamol 1500 mg", "1500 mg");
        RunSummary r = run(c);
        assertEquals(0, r.findingsCreated());
        FactVerificationResultEntity x = results.findByFactId(f.getId()).get(0);
        assertEquals("NOT_ASSESSED", x.getSupportState());
        assertEquals("EXISTS", x.getEvidenceState());
    }

    @Test
    void emptyCaseCompletes() {
        RunSummary r = run(newCase());
        assertEquals(0, r.factsAssessed());
        assertEquals(0, r.findingsCreated());
    }

    @Test
    void unknownCaseIsRejectedAndLeavesNoRunningRow() {
        String ghost = id();
        assertThrows(IllegalArgumentException.class, () -> run(ghost));
        assertTrue(runs.findByActiveKey(ghost).isEmpty());
        assertTrue(runs.findByCaseIdOrderByStartedAtAsc(ghost).isEmpty());
    }

    // ------------------------------------------------------------------ concurrency and recovery

    private VerificationRunService with(VerificationRule extra) {
        List<VerificationRule> all = new ArrayList<>(EvidenceRules.ruleSet(CONFIG).rules());
        all.add(extra);
        RuleSet rs = new RuleSet(EvidenceRules.RULESET_VERSION + "+test", all, CONFIG.toMap());
        return new VerificationRunService(recorder, loader, rs, CONFIG, clock, Duration.ofMinutes(15));
    }

    private static VerificationRule rule(java.util.function.Consumer<RuleContext> action) {
        return new VerificationRule() {
            public String id() { return "T99"; }
            public String version() { return "1"; }
            public String description() { return "test rule"; }
            public RuleResult evaluate(RuleContext context) {
                action.accept(context);
                return RuleResult.none();
            }
        };
    }

    @Test
    void secondRequestWhileRunningIsRejected_andTheFirstStillCompletes() throws Exception {
        Seed s = seed();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        VerificationRunService blocking = with(rule(ctx -> {
            entered.countDown();
            try {
                if (!release.await(30, TimeUnit.SECONDS)) throw new IllegalStateException("not released");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<RunSummary> first = pool.submit(() -> blocking.run(s.caseId(), VerificationTriggerType.MANUAL, "a"));
            assertTrue(entered.await(30, TimeUnit.SECONDS));
            assertThrows(VerificationAlreadyRunningException.class, () -> run(s.caseId()));
            assertEquals(1, runs.findByCaseIdOrderByStartedAtAsc(s.caseId()).size());
            release.countDown();
            RunSummary done = first.get(30, TimeUnit.SECONDS);
            assertEquals("COMPLETED", runs.findById(done.runId()).orElseThrow().getStatus());
            assertEquals(1, run(s.caseId()).findingsCreated()); // case is free again
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void aFailedRunIsRecordedAsFailedStoresNothingAndTheCaseRecovers() {
        Seed s = seed();
        VerificationRunService failing = with(rule(ctx -> { throw new IllegalStateException("boom"); }));
        VerificationFailedException e = assertThrows(VerificationFailedException.class,
                () -> failing.run(s.caseId(), VerificationTriggerType.MANUAL, "a"));
        VerificationRunEntity failed = runs.findById(e.runId()).orElseThrow();
        assertEquals("FAILED", failed.getStatus());
        assertNull(failed.getActiveKey());
        assertNotNull(failed.getErrorMessage());
        assertNotNull(failed.getFinishedAt());
        assertTrue(results.findByRunId(e.runId()).isEmpty());
        assertTrue(findings.findByRunId(e.runId()).isEmpty());

        RunSummary ok = run(s.caseId());
        assertEquals("COMPLETED", runs.findById(ok.runId()).orElseThrow().getStatus());
    }

    @Test
    void anAbandonedRunningRunIsMarkedFailedByTheNextStart() {
        Seed s = seed();
        VerificationRunEntity old = new VerificationRunEntity();
        old.setId(id());
        old.setCaseId(s.caseId());
        old.setScope("CASE");
        old.setTriggerType("MANUAL");
        old.setRulesetVersion("x");
        old.setEngineVersion("x");
        old.setConfigHash("0".repeat(64));
        old.setStatus("RUNNING");
        old.setStartedAt(Instant.now().minus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MICROS));
        old.setRequestedBy("ghost");
        old.setActiveKey(s.caseId());
        runs.saveAndFlush(old);

        RunSummary r = run(s.caseId());
        VerificationRunEntity reloaded = runs.findById(old.getId()).orElseThrow();
        assertEquals("FAILED", reloaded.getStatus());
        assertTrue(reloaded.getErrorMessage().startsWith("abandoned"));
        assertNull(reloaded.getActiveKey());
        assertEquals("COMPLETED", runs.findById(r.runId()).orElseThrow().getStatus());
    }

    @Test
    void aFactChangedDuringTheRunMakesItsResultStaleAndProducesNoFinding() {
        Seed s = seed();
        VerificationRunService mutating = with(rule(ctx -> {
            ClinicalFact f = facts.findById(s.badDose().getId()).orElseThrow();
            f.setCurrentValue("250 mg");
            f.setUpdatedAt(Instant.now());
            facts.saveAndFlush(f);
        }));
        RunSummary r = mutating.run(s.caseId(), VerificationTriggerType.MANUAL, "a");
        assertEquals(1, r.factsStale());
        assertEquals(0, r.findingsCreated());
        assertTrue(findings.findByRunId(r.runId()).isEmpty());
        FactVerificationResultEntity dose = results.findByFactId(s.badDose().getId()).get(0);
        assertTrue(dose.isStale());
        assertEquals(s.badDose().getVersion(), dose.getFactVersion()); // records the version that WAS verified
        FactVerificationResultEntity med = results.findByFactId(s.goodMed().getId()).get(0);
        assertFalse(med.isStale());
        // the next run sees the new value and a new fact version
        RunSummary next = run(s.caseId());
        assertEquals(0, next.factsStale());
    }

    @Test
    void simultaneousRequestsOnAnAbandonedRunNeverCreateTwoActiveRuns() throws Exception {
        Seed s = seed();
        VerificationRunEntity old = new VerificationRunEntity();
        old.setId(id());
        old.setCaseId(s.caseId());
        old.setScope("CASE");
        old.setTriggerType("MANUAL");
        old.setRulesetVersion("x");
        old.setEngineVersion("x");
        old.setConfigHash("0".repeat(64));
        old.setStatus("RUNNING");
        old.setStartedAt(Instant.now().minus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MICROS));
        old.setRequestedBy("ghost");
        old.setActiveKey(s.caseId());
        runs.saveAndFlush(old);

        int n = 6;
        CyclicBarrier barrier = new CyclicBarrier(n);
        ExecutorService pool = Executors.newFixedThreadPool(n);
        List<Future<Object>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            futures.add(pool.submit(() -> {
                barrier.await(30, TimeUnit.SECONDS);
                try {
                    return service.run(s.caseId(), VerificationTriggerType.MANUAL, "racer");
                } catch (Throwable t) {
                    return t;
                }
            }));
        }
        int completed = 0;
        List<String> others = new ArrayList<>();
        for (Future<Object> f : futures) {
            Object o = f.get(60, TimeUnit.SECONDS);
            if (o instanceof RunSummary) completed++;
            else if (!(o instanceof com.example.discharge.ledger.verification.service.VerificationAlreadyRunningException)) {
                others.add(o.getClass().getName());
            }
        }
        pool.shutdownNow();

        // safety invariants (must always hold)
        assertEquals("FAILED", runs.findById(old.getId()).orElseThrow().getStatus());
        assertTrue(runs.findByActiveKey(s.caseId()).isEmpty(), "no run may stay RUNNING");
        long running = runs.findByCaseIdOrderByStartedAtAsc(s.caseId()).stream().filter(r -> "RUNNING".equals(r.getStatus())).count();
        assertEquals(0, running);
        assertTrue(completed >= 1, "at least one request must win");
        // contract: every loser must see VerificationAlreadyRunningException, nothing raw
        assertEquals(List.of(), others, "unexpected exception types from losing requests");
    }

    // ------------------------------------------------------------------ database-level guards

    @Test
    void theDatabaseItselfEnforcesSingleFlightAndTheNotAssessedClinicalState() {
        String c = newCase();
        insertRunning(c);
        assertThrows(DataIntegrityViolationException.class, () -> insertRunning(c));

        Seed s = seed();
        RunSummary r = run(s.caseId());
        String resultId = results.findByRunId(r.runId()).get(0).getId();
        RuntimeException rejected = assertThrows(RuntimeException.class, () -> jdbc.update(
                "UPDATE fact_verification_result SET clinical_validation_state = 'APPROVED' WHERE id = ?", resultId));
        assertCheckConstraintViolation(rejected, "ck_vres_clinical");
        assertEquals("NOT_ASSESSED", jdbc.queryForObject(
                "SELECT clinical_validation_state FROM fact_verification_result WHERE id = ?", String.class, resultId));
    }

    /**
     * Spring translates a CHECK violation differently per database (H2: DataIntegrityViolationException; MySQL 8:
     * UncategorizedSQLException, error 3819 / SQLState HY000). So the translated type is not asserted; the underlying
     * SQLException must be a rejection by the named constraint, so an unrelated failure can never satisfy this test.
     */
    private static void assertCheckConstraintViolation(RuntimeException e, String constraint) {
        assertTrue(e instanceof DataIntegrityViolationException
                        || e instanceof org.springframework.jdbc.UncategorizedSQLException,
                "unexpected translation: " + e.getClass().getName());
        java.sql.SQLException sql = null;
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.sql.SQLException se) { sql = se; break; }
        }
        assertNotNull(sql, "no SQLException in the cause chain");
        boolean mysqlCheck = sql.getErrorCode() == 3819; // ER_CHECK_CONSTRAINT_VIOLATED
        boolean h2Check = sql.getErrorCode() == 23513;   // CHECK_CONSTRAINT_VIOLATED_1
        assertTrue(mysqlCheck || h2Check, "not a CHECK violation: code " + sql.getErrorCode() + " " + sql.getMessage());
        assertTrue(String.valueOf(sql.getMessage()).toLowerCase(java.util.Locale.ROOT).contains(constraint),
                "wrong constraint: " + sql.getMessage());
    }

    private void insertRunning(String caseId) {
        jdbc.update("INSERT INTO verification_run (id, case_id, scope, trigger_type, ruleset_version, engine_version, config_hash,"
                        + " status, findings_created, facts_assessed, facts_stale, started_at, requested_by, active_key, version)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id(), caseId, "CASE", "MANUAL", "x", "x", "0".repeat(64), "RUNNING", 0, 0, 0,
                java.sql.Timestamp.from(Instant.now()), "t", caseId, 0);
    }

    // ------------------------------------------------------------------ Module 2A fixtures through the database

    @Test
    void syntheticFixturesGiveTheOracleFindingsWhenReadThroughTheDatabase() {
        for (EvalCase ec : new SyntheticCaseGenerator(20260101L).generate()) {
            String caseId = newCase();
            Map<String, String> factIdByKey = new HashMap<>();
            Map<String, String> docIdByKey = new HashMap<>();
            for (EvalCase.EvalDocument d : ec.documents()) {
                String docId = newDoc(caseId);
                docIdByKey.put(d.documentId(), docId);
                for (EvalCase.EvalPage p : d.pages()) newPage(docId, p.pageNo(), p.text(), d.language());
            }
            for (EvalCase.EvalFact f : ec.facts()) {
                ClinicalFact cf = new ClinicalFact();
                cf.setId(id());
                cf.setCaseId(caseId);
                cf.setFactType(FactType.valueOf(f.factType()));
                cf.setOrigin(FactOrigin.valueOf(f.origin()));
                cf.setExtractedValue(f.extractedValue());
                cf.setCurrentValue(f.currentValue());
                cf.setDocumentId(docIdByKey.get(f.documentId()));
                cf.setPageNo(f.pageNo());
                cf.setEvidenceText(f.evidenceText());
                cf.setEvidenceStart(f.evidenceStart());
                cf.setEvidenceEnd(f.evidenceEnd());
                cf.setGroundingStatus(GroundingStatus.GROUNDED);
                cf.setStatus(FactStatus.valueOf(f.status()));
                cf.setCreatedAt(Instant.now());
                cf.setCreatedBy("test");
                cf.setUpdatedAt(Instant.now());
                factIdByKey.put(f.key(), facts.saveAndFlush(cf).getId());
            }
            RunSummary r = run(caseId);
            Set<String> expected = new TreeSet<>();
            ec.expected().findings().stream().filter(e -> e.ruleId().startsWith("E"))
                    .forEach(e -> expected.add(e.ruleId() + "|" + e.severity() + "|" + factIdByKey.get(e.primaryFactKey())));
            Set<String> actual = new TreeSet<>();
            findings.findByRunId(r.runId()).forEach(f -> actual.add(f.getRuleId() + "|" + f.getSeverity() + "|" + f.getPrimaryFactId()));
            assertEquals(expected, actual, ec.scenario());
            for (var st : ec.expected().factStates()) {
                FactVerificationResultEntity x = results.findByFactId(factIdByKey.get(st.factKey())).get(0);
                assertEquals(st.evidenceState(), x.getEvidenceState(), ec.scenario() + "/" + st.factKey());
                assertEquals(st.supportState(), x.getSupportState(), ec.scenario() + "/" + st.factKey());
            }
        }
    }
}
