package com.example.discharge.ledger.verification.repository;

import com.example.discharge.ledger.verification.domain.RuleOutcome;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Small, deterministic JSON helpers for the text columns of the verification tables (sorted keys). */
public final class VerificationJson {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private VerificationJson() {}

    public static String map(Map<String, String> values) {
        return MAPPER.writeValueAsString(new TreeMap<>(values));
    }

    public static Map<String, String> readMap(String json) {
        return MAPPER.readValue(json, new TypeReference<TreeMap<String, String>>() {});
    }

    public static String outcomes(List<RuleOutcome> outcomes) {
        List<Map<String, String>> rows = new ArrayList<>();
        for (RuleOutcome o : outcomes) {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("ruleId", o.ruleId());
            row.put("ruleVersion", o.ruleVersion());
            row.put("status", o.status().name());
            if (o.reason() != null) row.put("reason", o.reason());
            rows.add(row);
        }
        return MAPPER.writeValueAsString(rows);
    }

    public static List<Map<String, String>> readOutcomes(String json) {
        return MAPPER.readValue(json, new TypeReference<List<Map<String, String>>>() {});
    }
}
