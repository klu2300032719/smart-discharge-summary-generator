package com.example.discharge.ledger.verification.service;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.FactSnapshotReader;
import com.example.discharge.ledger.api.SourcePageReader;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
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

    /**
     * The facts of the case as they are committed NOW, read in a NEW transaction. On MySQL REPEATABLE READ a read
     * inside an already open transaction keeps seeing that transaction's snapshot and would miss a fact committed by
     * someone else in the meantime; a fresh transaction (and so a fresh snapshot) does not.
     */
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public List<FactSnapshot> currentFacts(String caseId) {
        return facts.factsOfCase(caseId);
    }
}