package com.example.discharge.ledger.api;

import java.util.List;
import java.util.Optional;

/** CONTRACT ONLY (no implementation yet). Read-only access to stored source pages. */
public interface SourcePageReader {

    Optional<SourcePageSnapshot> page(String documentId, int pageNo);

    List<SourcePageSnapshot> pagesOfDocument(String documentId);

    List<SourcePageSnapshot> pagesOfCase(String caseId);
}