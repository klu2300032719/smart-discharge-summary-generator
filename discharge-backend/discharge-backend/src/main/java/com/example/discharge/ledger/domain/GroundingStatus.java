package com.example.discharge.ledger.domain;

/** Result of checking the extractor's evidence against the stored OCR text. */
public enum GroundingStatus {
    /** Evidence found verbatim and the value is contained in it. */
    GROUNDED,
    /** Evidence found after whitespace/case normalisation and the value is contained in it. */
    GROUNDED_NORMALIZED,
    /** The quoted evidence does not occur in the page text. */
    EVIDENCE_NOT_FOUND,
    /** Evidence exists, but the extracted value is not supported by it. */
    VALUE_NOT_IN_EVIDENCE,
    /** The quote is implausibly long (it could 'support' almost any value). */
    EVIDENCE_TOO_BROAD,
    /** The referenced page does not exist in the document. */
    PAGE_NOT_FOUND;

    public boolean isGrounded() { return this == GROUNDED || this == GROUNDED_NORMALIZED; }
}
