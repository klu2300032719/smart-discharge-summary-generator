package com.example.discharge.ledger.verification.service;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.FactSnapshotReader;
import com.example.discharge.ledger.api.SourcePageReader;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads facts and pages in ONE read-only transaction, so that on MySQL (REPEATABLE READ) both come from the
 * same consistent snapshot. Module 1 is reached only through the ledger.api contracts.
 */
@Component
public class VerificationSnapshotLoader {

    public record Snapshot(List<FactSnapshot> facts, List<SourcePageSnapshot> pages) {}

    private final FactSnapshotReader facts;
    private final SourcePageReader pages;

    public VerificationSnapshotLoader(FactSnapshotReader facts, SourcePageReader pages) {
        this.facts = facts;
        this.pages = pages;
    }

    @Transactional(readOnly = true)
    public Snapshot load(String caseId) {
        return new Snapshot(facts.factsOfCase(caseId), pages.pagesOfCase(caseId));
    }
}