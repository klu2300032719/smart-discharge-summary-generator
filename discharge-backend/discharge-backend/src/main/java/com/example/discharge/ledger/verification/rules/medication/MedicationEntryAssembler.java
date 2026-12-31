package com.example.discharge.ledger.verification.rules.medication;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.domain.FactType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Groups the medication facts of a case into {@link MedicationEntry}s by their group id. Pure and deterministic:
 * the same facts in any order give the same entries (sorted by group id) and the same unassigned list (sorted by
 * fact id).
 *
 * It does not repair the data: a medication fact without a group id is reported as unassigned
 * ("group_id_missing") and is never attached to an entry by guessing (for example by name or page). Facts of every
 * status are included; deciding what to do with REJECTED facts belongs to the rules, not to the assembler.
 * Non-medication facts (diagnosis, allergy, ...) are ignored.
 */
public final class MedicationEntryAssembler {

    public static final String GROUP_ID_MISSING = "group_id_missing";

    /** A medication fact that could not be attached to any entry, with the reason. */
    public record UnassignedFact(FactSnapshot fact, String reason) {}

    public record Result(List<MedicationEntry> entries, List<UnassignedFact> unassigned) {}

    private MedicationEntryAssembler() {}

    public static Result assemble(List<FactSnapshot> facts) {
        Map<String, Map<FactType, List<FactSnapshot>>> groups = new TreeMap<>();
        List<UnassignedFact> unassigned = new ArrayList<>();
        for (FactSnapshot f : facts) {
            if (!f.factType().isMedicationField()) continue;
            String gid = f.groupId();
            if (gid == null || gid.isBlank()) {
                unassigned.add(new UnassignedFact(f, GROUP_ID_MISSING));
                continue;
            }
            groups.computeIfAbsent(gid, k -> new EnumMap<>(FactType.class))
                    .computeIfAbsent(f.factType(), k -> new ArrayList<>()).add(f);
        }
        List<MedicationEntry> entries = groups.entrySet().stream()
                .map(e -> new MedicationEntry(e.getKey(), e.getValue())).toList();
        unassigned.sort(Comparator.comparing(u -> u.fact().factId()));
        return new Result(entries, List.copyOf(unassigned));
    }
}
