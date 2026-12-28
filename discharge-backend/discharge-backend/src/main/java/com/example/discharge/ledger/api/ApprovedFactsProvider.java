package com.example.discharge.ledger.api;

import java.util.List;

/**
 * The ONLY way code outside the ledger (summary generation, translation, chatbot, ...) may read facts.
 * It returns facts that a clinician approved and that are not part of an open conflict - nothing else.
 * Unverified, flagged, rejected and conflicting facts are never returned (enforced by an ArchUnit test).
 */
public interface ApprovedFactsProvider {

    List<ApprovedFact> approvedFacts(String caseId);
}