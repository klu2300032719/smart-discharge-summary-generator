package com.example.discharge.ledger.verification.evidence;

import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.DocumentType;
import com.example.discharge.ledger.domain.FactOrigin;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.GroundingStatus;
import com.example.discharge.ledger.verification.domain.RuleOutcome;
import com.example.discharge.ledger.verification.rules.RawFinding;
import com.example.discharge.ledger.verification.rules.RuleSet;
import com.example.discharge.ledger.verification.rules.RuleSetResult;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRules;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceStateDeriver;
import java.util.List;

/** Builders and helpers for the evidence rule tests. All data is synthetic. */
final class EvidenceTestSupport {

    static final String CASE = "case-1";
    static final String DOC = "doc-1";

    private EvidenceTestSupport() {}

    static SourcePageSnapshot page(String text) {
        return page(1, text, "eng");
    }

    static SourcePageSnapshot page(int pageNo, String text, String languages) {
        return SourcePageSnapshot.of(DOC, CASE, pageNo, text, null, "test", languages, DocumentType.PRESCRIPTION);
    }

    /** A fact whose evidence is the first occurrence of {@code quote} on the page (offsets computed). */
    static FactSnapshot fact(String id, FactType type, String value, SourcePageSnapshot page, String quote) {
        int s = page.text().indexOf(quote);
        return raw(id, type, value, value, quote, s < 0 ? null : s, s < 0 ? null : s + quote.length(), page.pageNo(),
                page.contentHash(), null, 1);
    }

    static FactSnapshot corrected(String id, FactType type, String extracted, String current, SourcePageSnapshot page,
                                  String quote) {
        int s = page.text().indexOf(quote);
        return raw(id, type, extracted, current, quote, s, s + quote.length(), page.pageNo(), page.contentHash(), null, 1);
    }

    static FactSnapshot withOcr(FactSnapshot f, Double ocr) {
        return new FactSnapshot(f.factId(), f.caseId(), f.factType(), f.groupId(), f.origin(), f.extractedValue(),
                f.currentValue(), f.status(), f.evidence(), f.storedGroundingStatus(), ocr, f.extractorConfidence(),
                f.conflictGroupId(), f.version());
    }

    static FactSnapshot raw(String id, FactType type, String extracted, String current, String evidenceText,
                            Integer start, Integer end, int pageNo, String pageHash, Double ocr, long version) {
        EvidenceSnapshot ev = new EvidenceSnapshot(DOC, pageNo, evidenceText, start, end, pageHash);
        return new FactSnapshot(id, CASE, type, null, FactOrigin.EXTRACTED, extracted, current, FactStatus.UNVERIFIED, ev,
                GroundingStatus.GROUNDED, ocr, 0.9, null, version);
    }

    static RuleSet ruleSet() {
        return EvidenceRules.ruleSet(EvidenceRuleConfig.defaults());
    }

    static RuleSetResult run(List<FactSnapshot> facts, List<SourcePageSnapshot> pages) {
        return ruleSet().evaluate(CASE, facts, pages);
    }

    static RuleSetResult run(FactSnapshot fact, SourcePageSnapshot page) {
        return run(List.of(fact), List.of(page));
    }

    static RuleOutcome outcome(RuleSetResult r, String ruleId, String factId) {
        return r.outcomes().stream().filter(o -> o.ruleId().equals(ruleId) && factId.equals(o.factId())).findFirst()
                .orElseThrow(() -> new AssertionError("no outcome " + ruleId + " for " + factId));
    }

    static List<RawFinding> findings(RuleSetResult r, String ruleId) {
        return r.findings().stream().filter(f -> f.ruleId().equals(ruleId)).toList();
    }

    static EvidenceStateDeriver.Derived states(RuleSetResult r, FactSnapshot f, SourcePageSnapshot page) {
        return EvidenceStateDeriver.derive(f, page, EvidenceRuleConfig.defaults(),
                r.outcomes().stream().filter(o -> f.factId().equals(o.factId())).toList());
    }
}
