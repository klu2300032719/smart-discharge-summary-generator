package com.example.discharge.ledger.verification.rules;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Reproducibility hashes of a verification run. Same facts (ids and versions), same source pages (content),
 * same rule set version and same configuration always give the same hash, independent of list order.
 */
public final class InputHashing {

    private InputHashing() {}

    /** Hash over fact ids + fact versions, the source page hashes, the rule set version and its configuration hash. */
    public static String runInputHash(String caseId, List<FactSnapshot> facts, List<SourcePageSnapshot> pages,
                                      String rulesetVersion, String configHash) {
        String factPart = facts.stream().sorted(Comparator.comparing(FactSnapshot::factId))
                .map(f -> f.factId() + ":" + f.version()).collect(Collectors.joining(","));
        String pagePart = pages.stream().sorted(Comparator.comparing(SourcePageSnapshot::documentId)
                        .thenComparingInt(SourcePageSnapshot::pageNo))
                .map(p -> p.documentId() + "#" + p.pageNo() + "=" + p.contentHash()).collect(Collectors.joining(","));
        return ContentHashes.sha256Hex(caseId, factPart, pagePart, rulesetVersion, configHash);
    }

    /** Hash of everything one fact's result depends on: its content, its version, its source page, the ruleset. */
    public static String factInputHash(FactSnapshot fact, SourcePageSnapshot pageOrNull, String rulesetVersion,
                                       String configHash) {
        return ContentHashes.sha256Hex(fact.factId(), fact.version(), fact.contentHash(),
                pageOrNull == null ? null : pageOrNull.contentHash(), rulesetVersion, configHash);
    }
}
