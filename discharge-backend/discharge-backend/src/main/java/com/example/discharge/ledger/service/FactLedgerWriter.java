package com.example.discharge.ledger.service;

import com.example.discharge.ledger.domain.ClinicalFact;
import com.example.discharge.ledger.domain.DocumentPage;
import com.example.discharge.ledger.domain.FactOrigin;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.RevisionAction;
import com.example.discharge.ledger.repository.ClinicalFactRepository;
import com.example.discharge.ledger.repository.DocumentPageRepository;
import com.example.discharge.ledger.security.Actor;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The single place where new facts are written. Every fact:
 *  - starts UNVERIFIED (revision 1), whatever its origin or confidence,
 *  - is grounded against the stored OCR text, and
 *  - if grounding fails, is immediately FLAGGED (revision 2, actor SYSTEM) - never silently dropped or fixed.
 */
@Service
public class FactLedgerWriter {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record NewFact(String caseId, String documentId, FactType type, String groupId, String value,
                          int pageNo, String evidence, Double extractorConfidence, FactOrigin origin,
                          String extractionRunId) {}

    private final ClinicalFactRepository facts;
    private final DocumentPageRepository pages;
    private final GroundingVerifier verifier;
    private final RevisionRecorder revisions;

    public FactLedgerWriter(ClinicalFactRepository facts, DocumentPageRepository pages,
                            GroundingVerifier verifier, RevisionRecorder revisions) {
        this.facts = facts;
        this.pages = pages;
        this.verifier = verifier;
        this.revisions = revisions;
    }

    /** @param creator who is responsible for the fact's creation (SYSTEM for automatic extraction) */
    @Transactional(propagation = Propagation.MANDATORY)
    public ClinicalFact add(NewFact nf, Actor creator) {
        DocumentPage page = pages.findByDocumentIdAndPageNo(nf.documentId(), nf.pageNo()).orElse(null);
        GroundingVerifier.Result g = verifier.verify(page == null ? null : page.getOcrText(), nf.value(), nf.evidence());

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        ClinicalFact f = new ClinicalFact();
        f.setId(UUID.randomUUID().toString());
        f.setCaseId(nf.caseId());
        f.setFactType(nf.type());
        f.setGroupId(nf.groupId());
        f.setOrigin(nf.origin());
        f.setExtractedValue(nf.value());
        f.setCurrentValue(nf.value());
        f.setDocumentId(nf.documentId());
        f.setPageNo(nf.pageNo());
        f.setEvidenceText(g.evidenceText() == null || g.evidenceText().isEmpty() ? "(none)" : g.evidenceText());
        f.setEvidenceStart(g.start());
        f.setEvidenceEnd(g.end());
        f.setOcrConfidence(g.status().isGrounded() ? ocrConfidence(page, g.start(), g.end()) : null);
        f.setExtractorConfidence(nf.extractorConfidence());
        f.setGroundingStatus(g.status());
        f.setGroundingDetail(g.detail());
        f.setStatus(FactStatus.UNVERIFIED);
        f.setExtractionRunId(nf.extractionRunId());
        f.setCreatedAt(now);
        f.setCreatedBy(creator.id());
        f.setUpdatedAt(now);
        f = facts.saveAndFlush(f);

        RevisionAction first = nf.origin() == FactOrigin.MANUAL ? RevisionAction.MANUAL_ENTRY : RevisionAction.EXTRACTED;
        revisions.record(f, first, null, nf.value(), null, FactStatus.UNVERIFIED, creator, null);

        if (!g.status().isGrounded()) {
            f.setStatus(FactStatus.FLAGGED);
            f.setUpdatedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
            f = facts.saveAndFlush(f);
            revisions.record(f, RevisionAction.FLAGGED, nf.value(), nf.value(), FactStatus.UNVERIFIED, FactStatus.FLAGGED,
                    Actor.SYSTEM, "Grounding failed: " + g.status());
        }
        return f;
    }

    /** Mean confidence of the OCR lines overlapping the evidence; page mean if line data is unavailable. */
    static Double ocrConfidence(DocumentPage page, Integer start, Integer end) {
        if (page == null) return null;
        if (page.getLineSpans() != null && start != null && end != null) {
            try {
                double sum = 0;
                int n = 0;
                JsonNode spans = JSON.readTree(page.getLineSpans());
                for (JsonNode s : spans) {
                    int ls = s.get("start").asInt();
                    int le = s.get("end").asInt();
                    if (ls < end && le > start) {
                        sum += s.get("confidence").asDouble();
                        n++;
                    }
                }
                if (n > 0) return sum / n;
            } catch (RuntimeException ignored) {
                // fall through to page mean
            }
        }
        return page.getOcrMeanConfidence();
    }
}
