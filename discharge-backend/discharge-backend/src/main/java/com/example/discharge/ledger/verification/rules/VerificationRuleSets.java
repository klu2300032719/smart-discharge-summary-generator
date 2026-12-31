package com.example.discharge.ledger.verification.rules;

import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRules;
import com.example.discharge.ledger.verification.rules.medication.MedicationRuleConfig;
import com.example.discharge.ledger.verification.rules.medication.MedicationRules;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The production rule set: the unchanged evidence rules E01-E07 (Module 2B) together with the medication rules
 * (Module 2C). One RuleSet, one engine: the run service, recorder and persistence are shared.
 */
public final class VerificationRuleSets {

    public static final String RULESET_VERSION = "verification-2C.1";

    private VerificationRuleSets() {}

    public static RuleSet combined(EvidenceRuleConfig evidence, MedicationRuleConfig medication) {
        List<VerificationRule> rules = new ArrayList<>(EvidenceRules.ruleSet(evidence).rules());
        rules.addAll(MedicationRules.rules());
        Map<String, String> parameters = new TreeMap<>(evidence.toMap());
        parameters.putAll(medication.toMap());
        return new RuleSet(RULESET_VERSION, rules, parameters);
    }
}
