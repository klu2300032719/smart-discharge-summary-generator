package com.example.discharge.ledger.api;

import java.util.Objects;

/**
 * An immutable copy of a piece of source evidence, as it was when a finding was produced.
 *
 * @param start/end offsets into the page text (null if the evidence was never located)
 * @param pageContentHash SHA-256 of the full page text the offsets refer to
 */
public record EvidenceSnapshot(String documentId, int pageNo, String text, Integer start, Integer end,
                               String pageContentHash) {

    public EvidenceSnapshot {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(text, "text");
        if (pageNo < 1) throw new IllegalArgumentException("pageNo must be >= 1");
        if ((start == null) != (end == null)) throw new IllegalArgumentException("start and end go together");
        if (start != null && (start < 0 || end < start)) throw new IllegalArgumentException("invalid offsets");
    }

    public boolean located() {
        return start != null;
    }
}