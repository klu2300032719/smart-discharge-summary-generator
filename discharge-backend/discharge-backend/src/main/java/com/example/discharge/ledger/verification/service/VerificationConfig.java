package com.example.discharge.ledger.verification.service;

import com.example.discharge.ledger.verification.rules.RuleSet;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRuleConfig;
import com.example.discharge.ledger.verification.rules.evidence.EvidenceRules;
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
    public RuleSet evidenceRuleSet(EvidenceRuleConfig config) {
        return EvidenceRules.ruleSet(config);
    }

    @Bean
    public Clock verificationClock() {
        return Clock.systemUTC();
    }

    @Bean
    public VerificationRunService verificationRunService(VerificationRunRecorder recorder,
                                                         VerificationSnapshotLoader loader, RuleSet evidenceRuleSet,
                                                         EvidenceRuleConfig config, Clock verificationClock,
                                                         @Value("${app.verification.abandoned-run-minutes:15}") long abandonedMinutes) {
        return new VerificationRunService(recorder, loader, evidenceRuleSet, config, verificationClock,
                Duration.ofMinutes(abandonedMinutes));
    }
}
