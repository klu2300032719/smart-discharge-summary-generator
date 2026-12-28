package com.example.discharge.ledger.extraction;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.domain.GroundingStatus;
import com.example.discharge.ledger.service.GroundingVerifier;
import org.junit.jupiter.api.Test;

/** Synthetic page text only. */
class GroundingVerifierTest {

    private final GroundingVerifier v = new GroundingVerifier();
    private static final String PAGE = "SYNTHETIC SAMPLE\nTab Paracetamol 500 mg\ntwice daily for 5 days\n";

    @Test
    void exactEvidenceWithValueIsGroundedWithOffsets() {
        var r = v.verify(PAGE, "500 mg", "Tab Paracetamol 500 mg");
        assertEquals(GroundingStatus.GROUNDED, r.status());
        assertEquals("Tab Paracetamol 500 mg", PAGE.substring(r.start(), r.end()));
    }

    @Test
    void whitespaceAndCaseDifferencesAreGroundedNormalizedWithOriginalOffsets() {
        var r = v.verify(PAGE, "twice daily", "paracetamol 500 mg TWICE   daily");
        assertEquals(GroundingStatus.GROUNDED_NORMALIZED, r.status());
        assertEquals("Paracetamol 500 mg\ntwice daily", PAGE.substring(r.start(), r.end()));
        assertEquals(r.evidenceText(), PAGE.substring(r.start(), r.end())); // stored text is the real OCR text
    }

    @Test
    void hallucinatedEvidenceIsNotFound() {
        var r = v.verify(PAGE, "1000 mg", "Tab Paracetamol 1000 mg");
        assertEquals(GroundingStatus.EVIDENCE_NOT_FOUND, r.status());
    }

    @Test
    void realEvidenceThatDoesNotSupportTheValueIsRejected() {
        var r = v.verify(PAGE, "250 mg", "Tab Paracetamol 500 mg");
        assertEquals(GroundingStatus.VALUE_NOT_IN_EVIDENCE, r.status());
    }

    @Test
    void overlongEvidenceIsRejected() {
        String page = "x".repeat(400);
        var r = v.verify(page, "x", page);
        assertEquals(GroundingStatus.EVIDENCE_TOO_BROAD, r.status());
    }

    @Test
    void missingPageAndBlankEvidence() {
        assertEquals(GroundingStatus.PAGE_NOT_FOUND, v.verify(null, "a", "a").status());
        assertEquals(GroundingStatus.EVIDENCE_NOT_FOUND, v.verify(PAGE, "a", "   ").status());
    }

    @Test
    void valueSpacingDifferencesStillMatchButDifferentDigitsDoNot() {
        assertTrue(v.verify(PAGE, "500mg", "Tab Paracetamol 500 mg").status().isGrounded());
        assertFalse(v.verify(PAGE, "5000 mg", "Tab Paracetamol 500 mg").status().isGrounded());
    }
}