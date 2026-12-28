package com.example.discharge.ledger.api;

import java.util.Set;

/**
 * CONTRACT ONLY. Not used by ApprovedFactsProvider yet and no release holds exist. In a later phase,
 * facts returned here would be withheld from patient-facing output without changing their status.
 */
public interface ReleaseHoldPolicy {

    Set<String> heldFactIds(String caseId);
}