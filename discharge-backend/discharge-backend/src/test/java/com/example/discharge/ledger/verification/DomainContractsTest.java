package com.example.discharge.ledger.verification;

import static com.example.discharge.ledger.verification.VerificationFixtures.fact;
import static com.example.discharge.ledger.verification.VerificationFixtures.page;
import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.api.ApprovalGate;
import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.ActorRole;
import com.example.discharge.ledger.domain.DocumentType;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.verification.domain.*;
import com.example.discharge.ledger.verification.rules.RawFinding;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DomainContractsTest {

    static final SourcePageSnapshot PAGE = page(1, "Tab Paracetamol 500 mg twice daily", "eng");

    // ---------------------------------------------------------------- the three levels

    @Test
    void clinicalValidationCanOnlyBeNotAssessed() {
        assertEquals(List.of(ClinicalValidationState.NOT_ASSESSED), List.of(ClinicalValidationState.values()));
    }

    @Test
    void aValueCannotBeSupportedByEvidenceThatDoesNotExist() {
        assertThrows(IllegalArgumentException.class, () -> new FactVerificationResult("r", "run", "f", 0,
                EvidenceState.NONE, SupportState.TEXTUALLY_SUPPORTED, ClinicalValidationState.NOT_ASSESSED, List.of(), "h"));
        var ok = new FactVerificationResult("r", "run", "f", 0, EvidenceState.EXISTS, SupportState.TEXTUALLY_SUPPORTED,
                ClinicalValidationState.NOT_ASSESSED, List.of(), "h");
        assertEquals(ClinicalValidationState.NOT_ASSESSED, ok.clinicalValidationState());
    }

    @Test
    void notAssessedAndNotApplicableOutcomesNeedAReason() {
        assertThrows(IllegalArgumentException.class, () -> new RuleOutcome("E03", "1", "f", RuleOutcomeStatus.NOT_ASSESSED, null));
        assertThrows(IllegalArgumentException.class, () -> new RuleOutcome("E03", "1", "f", RuleOutcomeStatus.NOT_APPLICABLE, " "));
        assertDoesNotThrow(() -> new RuleOutcome("E03", "1", "f", RuleOutcomeStatus.NOT_ASSESSED, "unsupported_language"));
        assertDoesNotThrow(() -> new RuleOutcome("E03", "1", "f", RuleOutcomeStatus.PASS, null));
    }

    // ---------------------------------------------------------------- severity and status

    @Test
    void severityReviewAndHoldThresholds() {
        assertEquals(EnumSet.of(FindingSeverity.MEDIUM, FindingSeverity.HIGH, FindingSeverity.CRITICAL),
                EnumSet.allOf(FindingSeverity.class).stream().filter(FindingSeverity::requiresReview)
                        .collect(java.util.stream.Collectors.toCollection(() -> EnumSet.noneOf(FindingSeverity.class))));
        assertTrue(FindingSeverity.HIGH.holdsRelease());
        assertTrue(FindingSeverity.CRITICAL.holdsRelease());
        assertFalse(FindingSeverity.MEDIUM.holdsRelease());
    }

    @Test
    void statusTransitionsFollowTheDesign() {
        assertTrue(FindingStatus.OPEN.canTransitionTo(FindingStatus.DISMISSED));
        assertTrue(FindingStatus.DISMISSED.canTransitionTo(FindingStatus.OPEN));
        assertFalse(FindingStatus.DISMISSED.canTransitionTo(FindingStatus.CONFIRMED_ISSUE));
        assertTrue(FindingStatus.NO_LONGER_DETECTED.allowedNext().isEmpty());
        assertTrue(FindingStatus.CONFIRMED_ISSUE.active());
        assertFalse(FindingStatus.DISMISSED.active());
        assertFalse(FindingStatus.NO_LONGER_DETECTED.active());
    }

    // ---------------------------------------------------------------- finding events

    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z").truncatedTo(ChronoUnit.MICROS);

    private static FindingEvent event(String prev, int seq, FindingAction a, FindingStatus from, String actor,
                                      ActorRole role, String reason) {
        String hash = FindingEvent.computeHash(prev, "fnd", seq, a, from, a.resultingStatus(), actor, role, reason, T);
        return new FindingEvent("e" + seq, "fnd", seq, a, from, a.resultingStatus(), actor, role, reason, T, prev, hash);
    }

    @Test
    void dismissalNeedsClinicianActorReasonAndTimestamp() {
        var detected = event(null, 1, FindingAction.DETECTED, null, "system", ActorRole.SYSTEM, null);

        assertThrows(IllegalArgumentException.class,
                () -> event(detected.hash(), 2, FindingAction.DISMISSED, FindingStatus.OPEN, "dr.x", ActorRole.CLINICIAN, " "));
        assertThrows(IllegalArgumentException.class,
                () -> event(detected.hash(), 2, FindingAction.DISMISSED, FindingStatus.OPEN, "op", ActorRole.OPERATOR, "checked"));
        assertThrows(IllegalArgumentException.class,
                () -> event(detected.hash(), 2, FindingAction.DISMISSED, FindingStatus.OPEN, "system", ActorRole.SYSTEM, "checked"));
        var ok = event(detected.hash(), 2, FindingAction.DISMISSED, FindingStatus.OPEN, "dr.x", ActorRole.CLINICIAN, "matches the source");
        assertEquals(FindingStatus.DISMISSED, ok.newStatus());
        assertEquals(T, ok.createdAt());
    }

    @Test
    void acknowledgementNeedsNoReasonButSystemCannotPerformHumanActions() {
        var detected = event(null, 1, FindingAction.DETECTED, null, "system", ActorRole.SYSTEM, null);
        assertDoesNotThrow(() -> event(detected.hash(), 2, FindingAction.ACKNOWLEDGED, FindingStatus.OPEN, "dr.x", ActorRole.CLINICIAN, null));
        assertThrows(IllegalArgumentException.class,
                () -> event(detected.hash(), 2, FindingAction.ACKNOWLEDGED, FindingStatus.OPEN, "system", ActorRole.SYSTEM, null));
    }

    @Test
    void humansCannotRecordSystemActions() {
        assertThrows(IllegalArgumentException.class,
                () -> event(null, 1, FindingAction.DETECTED, null, "dr.x", ActorRole.CLINICIAN, null));
    }

    @Test
    void illegalTransitionsAndTamperedHashesAreRejected() {
        var detected = event(null, 1, FindingAction.DETECTED, null, "system", ActorRole.SYSTEM, null);
        var dismissed = event(detected.hash(), 2, FindingAction.DISMISSED, FindingStatus.OPEN, "dr.x", ActorRole.CLINICIAN, "ok");
        // DISMISSED -> CONFIRMED_ISSUE is not allowed
        assertThrows(IllegalArgumentException.class,
                () -> event(dismissed.hash(), 3, FindingAction.CONFIRMED, FindingStatus.DISMISSED, "dr.x", ActorRole.CLINICIAN, "x"));
        // hash must match content
        assertThrows(IllegalArgumentException.class, () -> new FindingEvent("e2", "fnd", 2, FindingAction.DISMISSED,
                FindingStatus.OPEN, FindingStatus.DISMISSED, "someone-else", ActorRole.CLINICIAN, "ok", T,
                detected.hash(), dismissed.hash()));
        // a non-microsecond timestamp would not survive a database round trip
        assertThrows(IllegalArgumentException.class, () -> new FindingEvent("e1", "fnd", 1, FindingAction.DETECTED, null,
                FindingStatus.OPEN, "system", ActorRole.SYSTEM, null, Instant.parse("2026-01-01T00:00:00.123456789Z"), null, "x"));
    }

    // ---------------------------------------------------------------- snapshots

    @Test
    void pageSnapshotsCheckTheirContentHashAndOnlyEnglishIsAssessable() {
        assertThrows(IllegalArgumentException.class, () -> new SourcePageSnapshot("d", "c", 1, "text", "wrong-hash",
                null, "e", "eng", DocumentType.OTHER));
        assertTrue(page(1, "x", "eng").englishOnly());
        assertFalse(page(1, "x", "eng+tel").englishOnly());
        assertFalse(page(1, "x", "hin").englishOnly());
        assertFalse(page(1, "x", null).englishOnly(), "unknown language is not assessed");
    }

    @Test
    void factContentHashIgnoresStatusAndVersionButNotValueOrEvidence() {
        FactSnapshot a = fact("f1", FactType.DOSE, "500 mg", PAGE, "Tab Paracetamol 500 mg");
        FactSnapshot approved = new FactSnapshot(a.factId(), a.caseId(), a.factType(), a.groupId(), a.origin(),
                a.extractedValue(), a.currentValue(), FactStatus.APPROVED, a.evidence(), a.storedGroundingStatus(),
                a.ocrConfidence(), a.extractorConfidence(), "cg", 7);
        assertEquals(a.contentHash(), approved.contentHash());

        FactSnapshot corrected = new FactSnapshot(a.factId(), a.caseId(), a.factType(), a.groupId(), a.origin(),
                a.extractedValue(), "250 mg", a.status(), a.evidence(), a.storedGroundingStatus(), a.ocrConfidence(),
                a.extractorConfidence(), null, 1);
        assertNotEquals(a.contentHash(), corrected.contentHash());
        assertTrue(corrected.corrected());
        assertFalse(a.corrected());
    }

    // ---------------------------------------------------------------- findings

    private static RawFinding raw(FindingSeverity sev, boolean review, FactSnapshot primary, Map<String, String> details) {
        return new RawFinding("E03", "1", FindingType.VALUE_NOT_SUPPORTED, sev, primary, null, primary.evidence(),
                null, "Value {value} is not stated by the cited text.", Map.of("value", primary.currentValue()), details, review);
    }

    @Test
    void severityMediumOrAboveRequiresClinicianReview() {
        FactSnapshot f = fact("f1", FactType.DOSE, "500 mg", PAGE, "Tab Paracetamol 500 mg");
        assertThrows(IllegalArgumentException.class, () -> raw(FindingSeverity.HIGH, false, f, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> raw(FindingSeverity.MEDIUM, false, f, Map.of()));
        assertDoesNotThrow(() -> raw(FindingSeverity.LOW, false, f, Map.of()));
        assertDoesNotThrow(() -> raw(FindingSeverity.HIGH, true, f, Map.of()));
    }

    @Test
    void fingerprintIsStableAcrossStatusChangesButChangesWithContentAndDetails() {
        FactSnapshot f = fact("f1", FactType.DOSE, "500 mg", PAGE, "Tab Paracetamol 500 mg");
        FactSnapshot approved = new FactSnapshot(f.factId(), f.caseId(), f.factType(), f.groupId(), f.origin(),
                f.extractedValue(), f.currentValue(), FactStatus.APPROVED, f.evidence(), f.storedGroundingStatus(),
                f.ocrConfidence(), f.extractorConfidence(), null, 5);
        FactSnapshot corrected = new FactSnapshot(f.factId(), f.caseId(), f.factType(), f.groupId(), f.origin(),
                f.extractedValue(), "250 mg", f.status(), f.evidence(), f.storedGroundingStatus(), f.ocrConfidence(),
                f.extractorConfidence(), null, 1);

        String base = raw(FindingSeverity.HIGH, true, f, Map.of("k", "v")).fingerprint();
        assertEquals(base, raw(FindingSeverity.HIGH, true, approved, Map.of("k", "v")).fingerprint());
        assertNotEquals(base, raw(FindingSeverity.HIGH, true, corrected, Map.of("k", "v")).fingerprint());
        assertNotEquals(base, raw(FindingSeverity.HIGH, true, f, Map.of("k", "other")).fingerprint());
    }

    @Test
    void findingHoldsReleaseOnlyWhenHighAndActive() {
        FactSnapshot f = fact("f1", FactType.DOSE, "500 mg", PAGE, "Tab Paracetamol 500 mg");
        EvidenceSnapshot ev = f.evidence();
        java.util.function.BiFunction<FindingSeverity, FindingStatus, VerificationFinding> make = (sev, st) ->
                new VerificationFinding("id", "run", "case-1", "E03", "1", FindingType.VALUE_NOT_SUPPORTED, sev, st,
                        sev.requiresReview(), "f1", null, ev, null, "t", Map.of(), Map.of(), "fp", 0, T);
        assertTrue(make.apply(FindingSeverity.HIGH, FindingStatus.OPEN).holdsRelease());
        assertTrue(make.apply(FindingSeverity.CRITICAL, FindingStatus.CONFIRMED_ISSUE).holdsRelease());
        assertFalse(make.apply(FindingSeverity.HIGH, FindingStatus.DISMISSED).holdsRelease());
        assertFalse(make.apply(FindingSeverity.HIGH, FindingStatus.NO_LONGER_DETECTED).holdsRelease());
        assertFalse(make.apply(FindingSeverity.MEDIUM, FindingStatus.OPEN).holdsRelease());
    }

    // ---------------------------------------------------------------- runs and the gate contract

    @Test
    void runInvariants() {
        assertThrows(IllegalArgumentException.class, () -> new VerificationRun("r", "c", VerificationScope.DOCUMENT, null, null,
                VerificationTriggerType.MANUAL, "rs-1", "eng-1", "ch", "ih", VerificationRunStatus.RUNNING, 0, T, null, "u", null));
        assertThrows(IllegalArgumentException.class, () -> new VerificationRun("r", "c", VerificationScope.CASE, null, null,
                VerificationTriggerType.MANUAL, "rs-1", "eng-1", "ch", "ih", VerificationRunStatus.FAILED, 0, T, T, "u", null));
        assertThrows(IllegalArgumentException.class, () -> new VerificationRun("r", "c", VerificationScope.CASE, null, null,
                VerificationTriggerType.MANUAL, "rs-1", "eng-1", "ch", "ih", VerificationRunStatus.COMPLETED, 0, T, null, "u", null));
        assertDoesNotThrow(() -> new VerificationRun("r", "c", VerificationScope.CASE, null, null,
                VerificationTriggerType.MANUAL, "rs-1", "eng-1", "ch", "ih", VerificationRunStatus.RUNNING, 0, T, null, "u", null));
    }

    @Test
    void aDenialNeedsAReason() {
        assertTrue(ApprovalGate.Decision.allow().allowed());
        assertThrows(IllegalArgumentException.class, () -> new ApprovalGate.Decision(false, " "));
        assertFalse(ApprovalGate.Decision.deny("open HIGH finding").allowed());
    }
}