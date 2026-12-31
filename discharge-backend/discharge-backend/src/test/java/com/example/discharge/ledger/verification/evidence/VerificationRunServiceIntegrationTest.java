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
import com.example.discharge.ledger.verification.rules.VerificationRuleSets;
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
        return newFact(caseId, docId, type, value, page, quote, null);
    }

    /** Number of persisted findings of the evidence rules (E01-E07) of a run. */
    long evidenceFindings(String runId) {
        return findings.findByRunId(runId).stream().filter(x -> x.getRuleId().startsWith("E")).count();
    }

    ClinicalFact newFact(String caseId, String docId, FactType type, String value, String page, String quote,
                         String groupId) {
        int s = page.indexOf(quote);
        ClinicalFact f = new ClinicalFact();
        f.setGroupId(groupId);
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
        ClinicalFact med = newFact(c, d, FactType.MEDICATION_NAME, "Paracetamol", PAGE, "Paracetamol", "g1");
        ClinicalFact dose = newFact(c, d, FactType.DOSE, "500 mg", PAGE, "1500 mg", "g1"); // 500 is a substring of 1500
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
        assertEquals(VerificationRuleSets.RULESET_VERSION, run.getRulesetVersion());
        assertEquals(2, run.getFactsAssessed());
        assertEquals(0, run.getFactsStale());
        assertEquals(1, run.getFindingsCreated());

        List<FactVerificationResultEntity> res = results.findByRunId(r.runId());
        assertEquals(2, res.size());
        res.forEach(x -> {
            assertEquals("NOT_ASSESSED", x.getClinicalValidationState());
            assertFalse(x.isStale());
            assertEquals(64, x.getInputHash().length());
            List<Map<String, String>> outcomes = VerificationJson.readOutcomes(x.getRuleOutcomes());
            assertEquals(15, outcomes.size()); // E01-E07 + M01-M07, M09
            assertEquals(7, outcomes.stream().filter(o -> o.get("ruleId").startsWith("E")).count());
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
        assertEquals(2, evidenceFindings(r.runId())); // plus one M07 group_id_missing review finding per fact
    }

    @Test
    void nonEnglishPageIsNotAssessedAndNeverSupported() {
        String c = newCase();
        String d = newDoc(c);
        newPage(d, 1, "Tab Paracetamol 1500 mg", "hin");
        ClinicalFact f = newFact(c, d, FactType.DOSE, "500 mg", "Tab Paracetamol 1500 mg", "1500 mg");
        RunSummary r = run(c);
        assertEquals(0, evidenceFindings(r.runId()));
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

    /** E01-E07 and M01-M09 (the production rule set) plus a test rule. */
    private VerificationRunService withAll(VerificationRule extra) {
        List<VerificationRule> all = new ArrayList<>(VerificationRuleSets.combined(CONFIG,
                com.example.discharge.ledger.verification.rules.medication.MedicationRuleConfig.defaults()).rules());
        all.add(extra);
        RuleSet rs = new RuleSet(VerificationRuleSets.RULESET_VERSION + "+test", all, CONFIG.toMap());
        return new VerificationRunService(recorder, loader, rs, CONFIG, clock, Duration.ofMinutes(15));
    }

    static final String MPAGE = "Tab Metformin 500 mg daily. Tab Metformin 850 mg daily.";

    String conflictingDoseCase(String[] doseIds) {
        String c = newCase();
        String d = newDoc(c);
        newPage(d, 1, MPAGE, "eng");
        newFact(c, d, FactType.MEDICATION_NAME, "Metformin", MPAGE, "Metformin", "g1");
        doseIds[0] = newFact(c, d, FactType.DOSE, "500 mg", MPAGE, "500 mg", "g1").getId();
        newFact(c, d, FactType.MEDICATION_NAME, "Metformin", MPAGE, "Metformin", "g2");
        doseIds[1] = newFact(c, d, FactType.DOSE, "850 mg", MPAGE, "850 mg", "g2").getId();
        return c;
    }

    @Test
    void medicationFindingPersistsBothFactsComparisonEvidenceAndSupportStatesInDetails() {
        String[] dose = new String[2];
        String c = conflictingDoseCase(dose);
        RunSummary r = run(c);
        List<VerificationFindingEntity> m = findings.findByRunId(r.runId()).stream()
                .filter(x -> x.getRuleId().equals("M02")).toList();
        assertEquals(1, m.size());
        VerificationFindingEntity f = m.get(0);
        assertEquals(dose[0], f.getPrimaryFactId());
        assertEquals(dose[1], f.getComparisonFactId());
        assertEquals("HIGH", f.getSeverity());
        assertTrue(f.isReviewRequired());
        assertEquals("500 mg", f.getEvidenceText());
        Map<String, String> d = VerificationJson.readMap(f.getDetails());
        assertEquals("850 mg", d.get("comparisonEvidence.text"));
        assertEquals(String.valueOf(MPAGE.indexOf("850 mg")), d.get("comparisonEvidence.start"));
        assertEquals(ContentHashes.sha256Hex(MPAGE), d.get("comparisonEvidence.pageHash"));
        assertEquals("TEXTUALLY_SUPPORTED", d.get("primary.supportState"));
        assertEquals("TEXTUALLY_SUPPORTED", d.get("comparison.supportState"));
        assertEquals("EXISTS", d.get("comparison.evidenceState"));
        assertEquals("500 mg", d.get("primary.value"));
        assertEquals("850 mg", d.get("comparison.value"));
        // consistency findings never change the clinical validation level
        results.findByRunId(r.runId()).forEach(x -> assertEquals("NOT_ASSESSED", x.getClinicalValidationState()));
    }

    @Test
    void aChangedComparisonFactMakesBothResultsStaleAndPersistsNoFindingBasedOnTheOutdatedComparison() {
        String[] dose = new String[2];
        String c = conflictingDoseCase(dose);
        VerificationRunService mutating = withAll(rule(ctx -> {
            ClinicalFact f = facts.findById(dose[1]).orElseThrow(); // the COMPARISON fact of the M02 finding
            f.setCurrentValue("500 mg");
            f.setUpdatedAt(Instant.now());
            facts.saveAndFlush(f);
        }));
        RunSummary r = mutating.run(c, VerificationTriggerType.MANUAL, "a");
        assertTrue(findings.findByRunId(r.runId()).stream().noneMatch(x -> x.getRuleId().startsWith("M0") && x.getRuleId().equals("M02")));
        assertTrue(results.findByFactId(dose[1]).get(0).isStale());
        assertTrue(results.findByFactId(dose[0]).get(0).isStale()); // its comparison is outdated too
        assertEquals(4, r.factsStale()); // both dose facts and the two name facts the pairing depended on
        // the next run sees the new value and finds equal doses: no dose mismatch
        RunSummary next = run(c);
        assertTrue(findings.findByRunId(next.runId()).stream().noneMatch(x -> x.getRuleId().equals("M02")));
    }

    // ---- dependency-aware stale handling (facts a finding depends on beyond its primary/comparison fact)

    static final String DPAGE = "Tab Metformin 500 mg once daily. Tab Metformin 850 mg once daily. "
            + "Tab Aspirin 75 mg once daily. Tab Aspirin 150 mg once daily.";

    ClinicalFact addMed(String c, String d, String group, FactType type, String value, String quote) {
        return newFact(c, d, type, value, DPAGE, quote, group);
    }

    String lastDoc;

    String dependencyCase() {
        String c = newCase();
        String d = newDoc(c);
        newPage(d, 1, DPAGE, "eng");
        lastDoc = d;
        return c;
    }

    ClinicalFact fact(String caseId, String group, FactType type) {
        return facts.findByCaseId(caseId).stream()
                .filter(f -> group.equals(f.getGroupId()) && f.getFactType() == type).findFirst().orElseThrow();
    }

    void change(String factId, String value) {
        ClinicalFact f = facts.findById(factId).orElseThrow();
        f.setCurrentValue(value);
        f.setUpdatedAt(Instant.now());
        facts.saveAndFlush(f);
    }

    boolean hasFinding(String runId, String rule, String primaryFactId) {
        return findings.findByRunId(runId).stream()
                .anyMatch(x -> x.getRuleId().equals(rule) && x.getPrimaryFactId().equals(primaryFactId));
    }

    boolean stale(String factId) {
        return results.findByFactId(factId).get(0).isStale();
    }

    @Test
    void aChangedNameFactUsedForPairingDropsTheDoseFindingAndMarksTheDependenciesStale() {
        String c = dependencyCase();
        String d = lastDoc;
        ClinicalFact n1 = addMed(c, d, "g1", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        ClinicalFact d1 = addMed(c, d, "g1", FactType.DOSE, "500 mg", "500 mg");
        ClinicalFact n2 = addMed(c, d, "g2", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        ClinicalFact d2 = addMed(c, d, "g2", FactType.DOSE, "850 mg", "850 mg");
        ClinicalFact n3 = addMed(c, d, "g3", FactType.MEDICATION_NAME, "Aspirin", "Aspirin");
        ClinicalFact d3 = addMed(c, d, "g3", FactType.DOSE, "75 mg", "75 mg");
        ClinicalFact n4 = addMed(c, d, "g4", FactType.MEDICATION_NAME, "Aspirin", "Aspirin");
        ClinicalFact d4 = addMed(c, d, "g4", FactType.DOSE, "150 mg", "150 mg");

        RunSummary r = withAll(rule(ctx -> change(n2.getId(), "Metformin XR"))).run(c, VerificationTriggerType.MANUAL, "a");

        assertFalse(hasFinding(r.runId(), "M02", d1.getId()), "outdated pairing must not be persisted");
        assertTrue(hasFinding(r.runId(), "M02", d3.getId()), "the unrelated Aspirin finding is still persisted");
        for (ClinicalFact x : List.of(n1, d1, n2, d2)) assertTrue(stale(x.getId()), x.getFactType() + " should be stale");
        for (ClinicalFact x : List.of(n3, d3, n4, d4)) assertFalse(stale(x.getId()), x.getFactType() + " must not be stale");

        // a normal run afterwards sees the changed name: the entries are no longer paired
        RunSummary next = run(c);
        assertFalse(hasFinding(next.runId(), "M02", d1.getId()));
        assertTrue(hasFinding(next.runId(), "M02", d3.getId()));
    }

    @Test
    void aChangedSiblingFactDropsTheIncompleteEntryFinding() {
        String c = dependencyCase();
        String d = lastDoc;
        // g1: name plus TWO doses (dose_duplicate); g2: name only (dose_missing), unaffected
        ClinicalFact n1 = addMed(c, d, "g1", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        ClinicalFact a = addMed(c, d, "g1", FactType.DOSE, "500 mg", "500 mg");
        ClinicalFact b = addMed(c, d, "g1", FactType.DOSE, "850 mg", "850 mg");
        ClinicalFact n2 = addMed(c, d, "g2", FactType.MEDICATION_NAME, "Aspirin", "Aspirin");

        RunSummary r = withAll(rule(ctx -> change(b.getId(), "500 mg"))).run(c, VerificationTriggerType.MANUAL, "a");

        assertFalse(hasFinding(r.runId(), "M07", n1.getId()), "outdated entry finding must not be persisted");
        assertTrue(hasFinding(r.runId(), "M07", n2.getId()), "the unchanged entry's finding is still persisted");
        for (ClinicalFact x : List.of(n1, a, b)) assertTrue(stale(x.getId()));
        assertFalse(stale(n2.getId()));
    }

    @Test
    void aChangedAttributeFactDropsTheDuplicateEntryFinding() {
        String c = dependencyCase();
        String d = lastDoc;
        ClinicalFact n1 = addMed(c, d, "g1", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        ClinicalFact d1 = addMed(c, d, "g1", FactType.DOSE, "500 mg", "500 mg");
        ClinicalFact f1 = addMed(c, d, "g1", FactType.FREQUENCY, "once daily", "once daily");
        ClinicalFact n2 = addMed(c, d, "g2", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        ClinicalFact d2 = addMed(c, d, "g2", FactType.DOSE, "500 mg", "500 mg");
        ClinicalFact f2 = addMed(c, d, "g2", FactType.FREQUENCY, "once daily", "once daily");
        ClinicalFact n3 = addMed(c, d, "g3", FactType.MEDICATION_NAME, "Aspirin", "Aspirin");
        ClinicalFact d3 = addMed(c, d, "g3", FactType.DOSE, "75 mg", "75 mg");
        ClinicalFact n4 = addMed(c, d, "g4", FactType.MEDICATION_NAME, "Aspirin", "Aspirin");
        ClinicalFact d4 = addMed(c, d, "g4", FactType.DOSE, "75 mg", "75 mg");

        RunSummary r = withAll(rule(ctx -> change(f2.getId(), "twice daily"))).run(c, VerificationTriggerType.MANUAL, "a");

        assertFalse(hasFinding(r.runId(), "M09", n1.getId()), "outdated duplicate candidate must not be persisted");
        assertTrue(hasFinding(r.runId(), "M09", n3.getId()), "the unchanged duplicate candidate is still persisted");
        for (ClinicalFact x : List.of(n1, d1, f1, n2, d2, f2)) assertTrue(stale(x.getId()));
        for (ClinicalFact x : List.of(n3, d3, n4, d4)) assertFalse(stale(x.getId()));
    }

    @Test
    void theStoredFindingNamesItsDependencyFactsAndKeepsEvidenceAndSupportDetails() {
        String c = dependencyCase();
        String d = lastDoc;
        addMed(c, d, "g1", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        ClinicalFact d1 = addMed(c, d, "g1", FactType.DOSE, "500 mg", "500 mg");
        addMed(c, d, "g2", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        addMed(c, d, "g2", FactType.DOSE, "850 mg", "850 mg");
        RunSummary r = run(c);
        VerificationFindingEntity f = findings.findByRunId(r.runId()).stream()
                .filter(x -> x.getRuleId().equals("M02")).findFirst().orElseThrow();
        Map<String, String> det = VerificationJson.readMap(f.getDetails());
        assertEquals(4, det.get("dependsOnFactIds").split(",").length); // two names + two doses
        assertTrue(det.get("dependsOnFactIds").contains(d1.getId()));
        assertNotNull(det.get("comparisonEvidence.text"));
        assertEquals("TEXTUALLY_SUPPORTED", det.get("primary.supportState"));
    }


    // ---- case-level fact-set guard (a fact added/removed during the run makes the whole snapshot outdated)

    @Test
    void aFactAddedDuringTheRunFailsTheRunAndPersistsNothing() {
        String c = dependencyCase();
        String d = lastDoc;
        addMed(c, d, "g1", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        addMed(c, d, "g1", FactType.DOSE, "500 mg", "500 mg");
        addMed(c, d, "g2", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        addMed(c, d, "g2", FactType.DOSE, "850 mg", "850 mg");

        VerificationFailedException e = assertThrows(VerificationFailedException.class,
                () -> withAll(rule(ctx -> addMed(c, d, "g3", FactType.MEDICATION_NAME, "Aspirin", "Aspirin")))
                        .run(c, VerificationTriggerType.MANUAL, "a"));
        assertInstanceOf(FactSetChangedException.class, e.getCause());
        assertFailedWithoutResults(c, e.runId());

        // a fresh run sees the new fact set and completes (the new medication entry is reported as incomplete)
        RunSummary next = run(c);
        assertEquals(5, next.factsAssessed());
        assertTrue(findings.findByRunId(next.runId()).stream().anyMatch(x -> x.getRuleId().equals("M02")));
    }

    @Test
    void aFactRemovedDuringTheRunFailsTheRunAndPersistsNothing() {
        String c = dependencyCase();
        String d = lastDoc;
        addMed(c, d, "g1", FactType.MEDICATION_NAME, "Metformin", "Metformin");
        ClinicalFact dose = addMed(c, d, "g1", FactType.DOSE, "500 mg", "500 mg");

        VerificationFailedException e = assertThrows(VerificationFailedException.class,
                () -> withAll(rule(ctx -> facts.deleteById(dose.getId()))).run(c, VerificationTriggerType.MANUAL, "a"));
        assertInstanceOf(FactSetChangedException.class, e.getCause());
        assertFailedWithoutResults(c, e.runId());
        assertEquals(1, run(c).factsAssessed());
    }

    @Test
    void anUnchangedFactSetStillCompletesAndTheGuardDoesNotAffectEvidenceFindings() {
        Seed s = seed();
        RunSummary r = run(s.caseId());
        assertEquals("COMPLETED", runs.findById(r.runId()).orElseThrow().getStatus());
        assertEquals(1, evidenceFindings(r.runId()));
    }

    private void assertFailedWithoutResults(String caseId, String runId) {
        VerificationRunEntity failed = runs.findById(runId).orElseThrow();
        assertEquals("FAILED", failed.getStatus());
        assertNull(failed.getActiveKey());
        assertNotNull(failed.getFinishedAt());
        assertTrue(failed.getErrorMessage().contains("FactSetChangedException"), failed.getErrorMessage());
        assertTrue(findings.findByRunId(runId).isEmpty());
        assertTrue(results.findByRunId(runId).isEmpty());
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

    private static String pair(String a, String b) {
        if (b == null) return String.valueOf(a);
        return a.compareTo(b) <= 0 ? a + "+" + b : b + "+" + a;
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
                cf.setGroupId(f.groupKey());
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
            findings.findByRunId(r.runId()).stream().filter(f -> f.getRuleId().startsWith("E")).forEach(f -> actual.add(f.getRuleId() + "|" + f.getSeverity() + "|" + f.getPrimaryFactId()));
            assertEquals(expected, actual, ec.scenario());

            // medication rules: compared as UNORDERED pairs (the oracle's primary/comparison orientation is not
            // significant), and the engine must report nothing the oracle does not expect.
            Set<String> expectedM = new TreeSet<>();
            ec.expected().findings().stream().filter(e -> e.ruleId().startsWith("M")).forEach(e -> expectedM.add(
                    e.ruleId() + "|" + e.severity() + "|" + pair(factIdByKey.get(e.primaryFactKey()), factIdByKey.get(e.comparisonFactKey()))));
            Set<String> actualM = new TreeSet<>();
            findings.findByRunId(r.runId()).stream().filter(f -> f.getRuleId().startsWith("M"))
                    .forEach(f -> actualM.add(f.getRuleId() + "|" + f.getSeverity() + "|" + pair(f.getPrimaryFactId(), f.getComparisonFactId())));
            assertEquals(expectedM, actualM, ec.scenario() + " (medication)");
            for (var st : ec.expected().factStates()) {
                FactVerificationResultEntity x = results.findByFactId(factIdByKey.get(st.factKey())).get(0);
                assertEquals(st.evidenceState(), x.getEvidenceState(), ec.scenario() + "/" + st.factKey());
                assertEquals(st.supportState(), x.getSupportState(), ec.scenario() + "/" + st.factKey());
            }
        }
    }
}
