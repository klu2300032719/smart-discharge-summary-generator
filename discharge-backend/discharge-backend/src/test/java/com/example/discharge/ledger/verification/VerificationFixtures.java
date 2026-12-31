package com.example.discharge.ledger.verification;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.DocumentType;
import com.example.discharge.ledger.domain.FactOrigin;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.GroundingStatus;

/** Builders for synthetic snapshots used by the contract tests. */
final class VerificationFixtures {

    static final String CASE = "case-1";
    static final String DOC = "doc-1";

    private VerificationFixtures() {}

    static SourcePageSnapshot page(int pageNo, String text, String languages) {
        return SourcePageSnapshot.of(DOC, CASE, pageNo, text, null, "pdfbox-text", languages, DocumentType.PRESCRIPTION);
    }

    static FactSnapshot fact(String id, FactType type, String value, SourcePageSnapshot page, String evidence) {
        int start = page.text().indexOf(evidence);
        EvidenceSnapshot ev = new EvidenceSnapshot(page.documentId(), page.pageNo(), evidence,
                start < 0 ? null : start, start < 0 ? null : start + evidence.length(), page.contentHash());
        return new FactSnapshot(id, CASE, type, null, FactOrigin.EXTRACTED, value, value, FactStatus.UNVERIFIED, ev,
                GroundingStatus.GROUNDED, null, 0.9, null, 0);
    }

    static String hash(Object... parts) {
        return ContentHashes.sha256Hex(parts);
    }
}