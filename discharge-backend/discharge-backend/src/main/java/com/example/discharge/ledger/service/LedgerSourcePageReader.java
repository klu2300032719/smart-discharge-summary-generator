package com.example.discharge.ledger.service;

import com.example.discharge.ledger.api.SourcePageReader;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.DocumentPage;
import com.example.discharge.ledger.domain.SourceDocument;
import com.example.discharge.ledger.repository.DocumentPageRepository;
import com.example.discharge.ledger.repository.SourceDocumentRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * READ-ONLY adapter exposing stored source pages to the verification engine. Pages are immutable in the
 * ledger; the snapshot carries their SHA-256. It never writes, and it exposes neither dates nor upload
 * order (document chronology is unknown and must not be inferred).
 */
@Service
public class LedgerSourcePageReader implements SourcePageReader {

    private final DocumentPageRepository pages;
    private final SourceDocumentRepository documents;

    public LedgerSourcePageReader(DocumentPageRepository pages, SourceDocumentRepository documents) {
        this.pages = pages;
        this.documents = documents;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SourcePageSnapshot> page(String documentId, int pageNo) {
        return documents.findById(documentId)
                .flatMap(d -> pages.findByDocumentIdAndPageNo(documentId, pageNo).map(p -> snapshot(d, p)));
    }

    @Override
    @Transactional(readOnly = true)
    public List<SourcePageSnapshot> pagesOfDocument(String documentId) {
        return documents.findById(documentId).map(this::pagesOf).orElse(List.of());
    }

    @Override
    @Transactional(readOnly = true)
    public List<SourcePageSnapshot> pagesOfCase(String caseId) {
        List<SourcePageSnapshot> all = new ArrayList<>();
        for (SourceDocument d : documents.findByCaseIdOrderByRegisteredAtAsc(caseId)) all.addAll(pagesOf(d));
        return all;
    }

    private List<SourcePageSnapshot> pagesOf(SourceDocument d) {
        return pages.findByDocumentIdOrderByPageNoAsc(d.getId()).stream().map(p -> snapshot(d, p)).toList();
    }

    private static SourcePageSnapshot snapshot(SourceDocument d, DocumentPage p) {
        String languages = p.getOcrLanguages() != null ? p.getOcrLanguages() : d.getOcrLanguages();
        return SourcePageSnapshot.of(d.getId(), d.getCaseId(), p.getPageNo(), p.getOcrText(), p.getOcrMeanConfidence(),
                p.getOcrEngine(), languages, d.getDocumentType());
    }
}
