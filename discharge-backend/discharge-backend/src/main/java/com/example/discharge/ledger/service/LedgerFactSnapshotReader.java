package com.example.discharge.ledger.service;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.FactSnapshotReader;
import com.example.discharge.ledger.domain.ClinicalFact;
import com.example.discharge.ledger.repository.ClinicalFactRepository;
import com.example.discharge.ledger.repository.DocumentPageRepository;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * READ-ONLY adapter that gives the verification engine a snapshot view of the ledger. It only reads: it
 * never saves, deletes or changes anything, and never exposes entities or repositories. (ArchUnit checks
 * that it cannot use the fact write paths.)
 *
 * Stored offsets that cannot be represented as an EvidenceSnapshot (only one of start/end set, negative, or
 * end before start) are exposed as "not located" (null/null), which rule E01 reports as missing offsets.
 * A page number below 1 cannot be represented at all and is rejected loudly (IllegalStateException), because
 * Module 1 never writes such a value.
 */
@Service
public class LedgerFactSnapshotReader implements FactSnapshotReader {

    private final ClinicalFactRepository facts;
    private final DocumentPageRepository pages;

    public LedgerFactSnapshotReader(ClinicalFactRepository facts, DocumentPageRepository pages) {
        this.facts = facts;
        this.pages = pages;
    }

    @Override
    @Transactional(readOnly = true)
    public List<FactSnapshot> factsOfCase(String caseId) {
        List<ClinicalFact> rows = facts.findByCaseId(caseId);
        Map<String, String> pageHashes = new HashMap<>();
        return rows.stream().sorted(Comparator.comparing(ClinicalFact::getId))
                .map(f -> snapshot(f, pageHashes)).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FactSnapshot> fact(String factId) {
        return facts.findById(factId).map(f -> snapshot(f, new HashMap<>()));
    }

    private FactSnapshot snapshot(ClinicalFact f, Map<String, String> pageHashCache) {
        if (f.getPageNo() < 1) {
            throw new IllegalStateException("Fact " + f.getId() + " has an invalid page number " + f.getPageNo());
        }
        String key = f.getDocumentId() + "#" + f.getPageNo();
        String pageHash = pageHashCache.computeIfAbsent(key, k -> pages.findByDocumentIdAndPageNo(f.getDocumentId(), f.getPageNo())
                .map(p -> ContentHashes.sha256Hex(p.getOcrText())).orElse(""));
        Integer start = f.getEvidenceStart();
        Integer end = f.getEvidenceEnd();
        if (start == null || end == null || start < 0 || end < start) {
            start = null;
            end = null;
        }
        EvidenceSnapshot evidence = new EvidenceSnapshot(f.getDocumentId(), f.getPageNo(), f.getEvidenceText(), start, end,
                pageHash.isEmpty() ? null : pageHash);
        return new FactSnapshot(f.getId(), f.getCaseId(), f.getFactType(), f.getGroupId(), f.getOrigin(),
                f.getExtractedValue(), f.getCurrentValue(), f.getStatus(), evidence, f.getGroundingStatus(),
                f.getOcrConfidence(), f.getExtractorConfidence(), f.getConflictGroupId(), f.getVersion());
    }
}
