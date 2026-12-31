package com.example.discharge.ledger.verification.service;

import com.example.discharge.ledger.verification.rules.RuleSet;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.VerificationRuleSets;
import com.example.discharge.ledger.verification.rules.medication.MedicationRuleConfig;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Wires the evidence verification engine. The research thresholds come from application.yml
 * (app.verification.evidence.*); anything not set uses the documented default of EvidenceRuleConfig.
 * They are NOT clinical thresholds.
 */
@Configuration
public class VerificationConfig {

    static final String PREFIX = "app.verification.evidence.";

    private static final List<String> KEYS = List.of(EvidenceRuleConfig.EVIDENCE_MAX_LENGTH,
            EvidenceRuleConfig.NEAR_LENGTH_RATIO, EvidenceRuleConfig.MIN_OCR_CONFIDENCE,
            EvidenceRuleConfig.MIN_EVIDENCE_LENGTH, EvidenceRuleConfig.NEGATION_WINDOW,
            EvidenceRuleConfig.MAX_OCCURRENCES, EvidenceRuleConfig.SENTINELS);

    @Bean
    public EvidenceRuleConfig evidenceRuleConfig(Environment env) {
        Map<String, String> p = new HashMap<>();
        for (String key : KEYS) {
            String v = env.getProperty(PREFIX + key);
            if (v != null) p.put(key, v);
        }
        return EvidenceRuleConfig.from(p);
    }

    @Bean
    public MedicationRuleConfig medicationRuleConfig(Environment env) {
        Map<String, String> p = new HashMap<>();
        String required = env.getProperty("app.verification.medication." + MedicationRuleConfig.REQUIRED_FIELDS);
        if (required != null) p.put(MedicationRuleConfig.REQUIRED_FIELDS, required);
        return MedicationRuleConfig.from(p);
    }

    /** E01-E07 (Module 2B, unchanged) plus the medication rules (Module 2C): one rule set, one engine. */
    @Bean
    public RuleSet verificationRuleSet(EvidenceRuleConfig evidenceConfig, MedicationRuleConfig medicationConfig) {
        return VerificationRuleSets.combined(evidenceConfig, medicationConfig);
    }

    @Bean
    public Clock verificationClock() {
        return Clock.systemUTC();
    }

    @Bean
    public VerificationRunService verificationRunService(VerificationRunRecorder recorder,
                                                         VerificationSnapshotLoader loader, RuleSet verificationRuleSet,
                                                         EvidenceRuleConfig config, Clock verificationClock,
                                                         @Value("${app.verification.abandoned-run-minutes:15}") long abandonedMinutes) {
        return new VerificationRunService(recorder, loader, verificationRuleSet, config, verificationClock,
                Duration.ofMinutes(abandonedMinutes));
    }
}
