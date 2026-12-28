package com.example.discharge.ledger.verification.rules;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import com.example.discharge.ledger.domain.FactType;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Immutable input of a rule evaluation: all facts of a case (any status), the source pages, and the
 * ruleset parameters. Lists are sorted so the same data always yields the same evaluation order.
 */
public final class RuleContext {

    private final String caseId;
    private final List<FactSnapshot> facts;
    private final Map<String, SourcePageSnapshot> pages;
    private final Map<String, String> parameters;

    public RuleContext(String caseId, List<FactSnapshot> facts, List<SourcePageSnapshot> pages,
                       Map<String, String> parameters) {
        this.caseId = Objects.requireNonNull(caseId, "caseId");
        this.facts = facts.stream().sorted(Comparator.comparing(FactSnapshot::factId)).toList();
        this.pages = pages.stream().collect(Collectors.toUnmodifiableMap(p -> key(p.documentId(), p.pageNo()), p -> p));
        this.parameters = Map.copyOf(parameters == null ? Map.of() : parameters);
        for (FactSnapshot f : this.facts) {
            if (!f.caseId().equals(caseId)) throw new IllegalArgumentException("fact of another case: " + f.factId());
        }
    }

    private static String key(String documentId, int pageNo) {
        return documentId + "#" + pageNo;
    }

    public String caseId() { return caseId; }

    public List<FactSnapshot> facts() { return facts; }

    public List<FactSnapshot> factsOfType(FactType type) {
        return facts.stream().filter(f -> f.factType() == type).toList();
    }

    public Optional<SourcePageSnapshot> page(String documentId, int pageNo) {
        return Optional.ofNullable(pages.get(key(documentId, pageNo)));
    }

    /** The page a fact's evidence points to, if it exists. */
    public Optional<SourcePageSnapshot> pageOf(FactSnapshot fact) {
        return page(fact.evidence().documentId(), fact.evidence().pageNo());
    }

    public Map<String, String> parameters() { return parameters; }

    public Optional<String> parameter(String name) { return Optional.ofNullable(parameters.get(name)); }

    /** Hash of everything the evaluation depends on (fact content, page content). Equal inputs, equal hash. */
    public String inputHash() {
        String factPart = facts.stream().map(FactSnapshot::factId).collect(Collectors.joining(","))
                + "|" + facts.stream().map(FactSnapshot::contentHash).collect(Collectors.joining(","));
        String pagePart = new TreeMap<>(pages).entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue().contentHash()).collect(Collectors.joining(","));
        return ContentHashes.sha256Hex(caseId, factPart, pagePart);
    }
}