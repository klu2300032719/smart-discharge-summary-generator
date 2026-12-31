package com.example.discharge.ledger.verification.rules.medication;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.domain.FactStatus;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The medication structure of one rule evaluation: REJECTED facts are left out (they stay in the ledger untouched,
 * but a rejected extraction is not active medication information), the rest is assembled into entries, entries are
 * bucketed by their normalised name key, and every two entries of a bucket form one pair (ordered by group id, which
 * says nothing about which is newer: no chronology is ever inferred).
 */
final class MedicationView {

    record Pair(MedicationEntry a, MedicationEntry b) {}

    final List<FactSnapshot> all;
    final MedicationEntryAssembler.Result assembled;
    final Map<String, MedicationEntry> entryOfFact = new HashMap<>();
    final Map<String, String> unassignedReason = new HashMap<>();
    final Map<String, String> invalidNameReason = new HashMap<>(); // groupId -> reason
    final List<Pair> pairs = new ArrayList<>();
    final Map<String, List<Pair>> pairsOfGroup = new HashMap<>();

    MedicationView(List<FactSnapshot> facts) {
        this.all = facts;
        List<FactSnapshot> active = facts.stream()
                .filter(f -> f.factType().isMedicationField() && f.status() != FactStatus.REJECTED).toList();
        this.assembled = MedicationEntryAssembler.assemble(active);
        assembled.unassigned().forEach(u -> unassignedReason.put(u.fact().factId(), u.reason()));

        Map<String, List<MedicationEntry>> buckets = new TreeMap<>();
        for (MedicationEntry e : assembled.entries()) {
            e.allFacts().forEach(f -> entryOfFact.put(f.factId(), e));
            Parsed<String> name = e.normalizedName();
            if (name.isOk()) buckets.computeIfAbsent(name.value(), k -> new ArrayList<>()).add(e);
            else invalidNameReason.put(e.groupId(), name.reason());
        }
        for (List<MedicationEntry> bucket : buckets.values()) {
            for (int i = 0; i < bucket.size(); i++) {
                for (int j = i + 1; j < bucket.size(); j++) {
                    Pair p = new Pair(bucket.get(i), bucket.get(j));
                    pairs.add(p);
                    pairsOfGroup.computeIfAbsent(p.a().groupId(), k -> new ArrayList<>()).add(p);
                    pairsOfGroup.computeIfAbsent(p.b().groupId(), k -> new ArrayList<>()).add(p);
                }
            }
        }
    }
}
