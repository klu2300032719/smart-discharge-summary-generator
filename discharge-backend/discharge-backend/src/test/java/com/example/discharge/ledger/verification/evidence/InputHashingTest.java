package com.example.discharge.ledger.verification.evidence;

import static com.example.discharge.ledger.verification.evidence.EvidenceTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.verification.rules.InputHashing;
import com.example.discharge.ledger.verification.rules.RuleSet;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRules;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InputHashingTest {

    private final SourcePageSnapshot page = page("Tab Paracetamol 500 mg twice daily");
    private final FactSnapshot a = fact("a", FactType.DOSE, "500 mg", page, "500 mg");
    private final FactSnapshot b = fact("b", FactType.MEDICATION_NAME, "Paracetamol", page, "Paracetamol");

    private String hash(List<FactSnapshot> facts, List<SourcePageSnapshot> pages, String ruleset, String config) {
        return InputHashing.runInputHash("case-1", facts, pages, ruleset, config);
    }

    @Test
    void sameInputSameHashIndependentOfOrder() {
        String h = hash(List.of(a, b), List.of(page), "r1", "c1");
        assertEquals(h, hash(List.of(b, a), List.of(page), "r1", "c1"));
        assertEquals(64, h.length());
    }

    @Test
    void changesWithFactVersion() {
        FactSnapshot newer = raw("a", FactType.DOSE, "500 mg", "500 mg", "500 mg", a.evidence().start(), a.evidence().end(),
                1, page.contentHash(), null, 2);
        assertNotEquals(hash(List.of(a, b), List.of(page), "r1", "c1"), hash(List.of(newer, b), List.of(page), "r1", "c1"));
    }

    @Test
    void changesWithPageTextRulesetAndConfig() {
        String base = hash(List.of(a, b), List.of(page), "r1", "c1");
        SourcePageSnapshot other = page("Tab Paracetamol 1500 mg twice daily");
        assertNotEquals(base, hash(List.of(a, b), List.of(other), "r1", "c1"));
        assertNotEquals(base, hash(List.of(a, b), List.of(page), "r2", "c1"));
        assertNotEquals(base, hash(List.of(a, b), List.of(page), "r1", "c2"));
    }

    @Test
    void configHashChangesWhenAThresholdChanges() {
        RuleSet defaults = EvidenceRules.ruleSet(EvidenceRuleConfig.defaults());
        Map<String, String> changed = new java.util.HashMap<>(EvidenceRuleConfig.defaults().toMap());
        changed.put(EvidenceRuleConfig.MIN_OCR_CONFIDENCE, "75.0");
        RuleSet other = EvidenceRules.ruleSet(EvidenceRuleConfig.from(changed));
        assertEquals(defaults.configHash(), EvidenceRules.ruleSet(EvidenceRuleConfig.defaults()).configHash());
        assertNotEquals(defaults.configHash(), other.configHash());
    }

    @Test
    void factInputHashDependsOnFactAndPage() {
        String h = InputHashing.factInputHash(a, page, "r1", "c1");
        assertEquals(h, InputHashing.factInputHash(a, page, "r1", "c1"));
        assertNotEquals(h, InputHashing.factInputHash(a, null, "r1", "c1"));
        assertNotEquals(h, InputHashing.factInputHash(b, page, "r1", "c1"));
    }
}
