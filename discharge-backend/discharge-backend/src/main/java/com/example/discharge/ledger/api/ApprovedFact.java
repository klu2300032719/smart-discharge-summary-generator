package com.example.discharge.ledger.api;

import com.example.discharge.ledger.domain.FactType;

/**
 * Read-only view of a clinician-approved fact. Deliberately contains no entity or repository types.
 *
 * @param value     the approved (possibly clinician-corrected) value
 * @param corrected true if value differs from what was originally extracted
 */
public record ApprovedFact(String factId, String caseId, FactType type, String groupId, String value,
                           boolean corrected, String documentId, int pageNo, String evidenceText) {}