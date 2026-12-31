package com.example.discharge.ledger.verification.evidence;

import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.DocumentType;
import com.example.discharge.ledger.domain.FactOrigin;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.GroundingStatus;
import com.example.discharge.ledger.verification.eval.EvalCase;
import com.example.discharge.ledger.verification.eval.EvalCase.EvalFact;
import java.util.ArrayList;
import java.util.List;

/** Converts a synthetic Module 2A evaluation case into the in-memory snapshots the rules consume. */
final class FixtureSnapshots {

    record Converted(List<FactSnapshot> facts, List<SourcePageSnapshot> pages) {}

    private FixtureSnapshots() {}

    static Converted convert(EvalCase c) {
        List<SourcePageSnapshot> pages = new ArrayList<>();
        for (EvalCase.EvalDocument d : c.documents()) {
            for (EvalCase.EvalPage p : d.pages()) {
                pages.add(SourcePageSnapshot.of(d.documentId(), c.caseId(), p.pageNo(), p.text(), null, "synthetic",
                        d.language(), DocumentType.valueOf(d.documentType())));
            }
        }
        List<FactSnapshot> facts = new ArrayList<>();
        for (EvalFact f : c.facts()) {
            SourcePageSnapshot page = pages.stream().filter(p -> p.documentId().equals(f.documentId()) && p.pageNo() == f.pageNo())
                    .findFirst().orElseThrow();
            EvidenceSnapshot ev = new EvidenceSnapshot(f.documentId(), f.pageNo(), f.evidenceText(), f.evidenceStart(),
                    f.evidenceEnd(), page.contentHash());
            facts.add(new FactSnapshot(f.key(), c.caseId(), FactType.valueOf(f.factType()), f.groupKey(),
                    FactOrigin.valueOf(f.origin()), f.extractedValue(), f.currentValue(), FactStatus.valueOf(f.status()),
                    ev, GroundingStatus.GROUNDED, null, null, null, 1));
        }
        return new Converted(facts, pages);
    }
}
