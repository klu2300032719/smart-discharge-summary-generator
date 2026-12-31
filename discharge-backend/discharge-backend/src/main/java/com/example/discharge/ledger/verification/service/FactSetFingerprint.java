package com.example.discharge.ledger.verification.service;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.FactSnapshot;
import java.util.Collection;
import java.util.TreeSet;

/**
 * Deterministic identity of the SET of facts of a case (all statuses): the hash of the sorted fact ids. A fact that
 * is added or removed changes it; a fact whose value or version changes does not (that is covered by the per-fact
 * version check).
 */
final class FactSetFingerprint {

    private FactSetFingerprint() {}

    static String of(Collection<FactSnapshot> facts) {
        TreeSet<String> ids = new TreeSet<>();
        facts.forEach(f -> ids.add(f.factId()));
        return ContentHashes.sha256Hex(String.join("\n", ids), String.valueOf(ids.size()));
    }
}