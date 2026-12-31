package com.example.discharge.ledger.verification.rules.medication;

import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.domain.FactType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;

/**
 * One medication as recorded in the ledger: the facts that share a group id (name, dose, frequency, duration,
 * route). It is a read-only view over {@link FactSnapshot}s: the original facts, their extracted values, their
 * evidence and their versions stay reachable and are never altered. Interpretation of the RECORDED (current) value
 * happens on demand and may fail with an explicit reason; nothing is guessed or corrected.
 *
 * An attribute that is missing or recorded more than once is reported, not resolved: its parsed accessor returns
 * NOT_ASSESSED ("dose_missing", "dose_duplicate", ...).
 */
public final class MedicationEntry {

    private final String groupId;
    private final Map<FactType, List<FactSnapshot>> facts;

    MedicationEntry(String groupId, Map<FactType, List<FactSnapshot>> facts) {
        this.groupId = Objects.requireNonNull(groupId, "groupId");
        Map<FactType, List<FactSnapshot>> copy = new EnumMap<>(FactType.class);
        for (FactType t : FactType.values()) {
            if (!t.isMedicationField()) continue;
            List<FactSnapshot> list = new ArrayList<>(facts.getOrDefault(t, List.of()));
            list.sort(Comparator.comparing(FactSnapshot::factId));
            copy.put(t, List.copyOf(list));
        }
        this.facts = copy;
    }

    public String groupId() {
        return groupId;
    }

    /** All facts of the given medication field type, ordered by fact id. */
    public List<FactSnapshot> factsOf(FactType type) {
        return facts.getOrDefault(type, List.of());
    }

    public int count(FactType type) {
        return factsOf(type).size();
    }

    public boolean isMissing(FactType type) {
        return count(type) == 0;
    }

    public boolean isDuplicated(FactType type) {
        return count(type) > 1;
    }

    /** The fact of this type, only if there is exactly one. */
    public Optional<FactSnapshot> single(FactType type) {
        return count(type) == 1 ? Optional.of(factsOf(type).get(0)) : Optional.empty();
    }

    /** Every fact of the entry, ordered by fact id. */
    public List<FactSnapshot> allFacts() {
        return facts.values().stream().flatMap(List::stream).sorted(Comparator.comparing(FactSnapshot::factId)).toList();
    }

    /** Documents holding the evidence of this entry's facts, sorted. */
    public List<String> documentIds() {
        TreeSet<String> ids = new TreeSet<>();
        allFacts().forEach(f -> ids.add(f.evidence().documentId()));
        return List.copyOf(ids);
    }

    /**
     * Structural issues, sorted: "name_missing", "dose_duplicate", ... for every medication field type. An empty
     * list means each of the five fields is recorded exactly once.
     */
    public List<String> issues() {
        List<String> out = new ArrayList<>();
        for (FactType t : FactType.values()) {
            if (!t.isMedicationField()) continue;
            String label = label(t);
            if (isMissing(t)) out.add(label + "_missing");
            if (isDuplicated(t)) out.add(label + "_duplicate");
        }
        out.sort(Comparator.naturalOrder());
        return List.copyOf(out);
    }

    // ---- interpretation of the recorded (current) values

    /**
     * Name normalised ONLY for case, whitespace and supported Unicode differences (NFKC, invisible characters).
     * This is a text key, not a statement that two names are the same or different drugs: brand/generic and spelling
     * variants are not resolved.
     */
    public Parsed<String> normalizedName() {
        Parsed<FactSnapshot> f = singleOrReason(FactType.MEDICATION_NAME);
        if (!f.isOk()) return f.failure();
        String key = MedicationText.clean(f.value().currentValue());
        return key.isEmpty() ? Parsed.notAssessed("name_empty") : Parsed.ok(key);
    }

    public Parsed<NormalizedQuantity> dose() {
        Parsed<FactSnapshot> f = singleOrReason(FactType.DOSE);
        return f.isOk() ? MedicationUnitNormalizer.normalizeQuantity(f.value().currentValue()) : f.failure();
    }

    public Parsed<MedicationFrequencyNormalizer.Frequency> frequency() {
        Parsed<FactSnapshot> f = singleOrReason(FactType.FREQUENCY);
        return f.isOk() ? MedicationFrequencyNormalizer.normalize(f.value().currentValue()) : f.failure();
    }

    public Parsed<MedicationDurationNormalizer.Duration> duration() {
        Parsed<FactSnapshot> f = singleOrReason(FactType.DURATION);
        return f.isOk() ? MedicationDurationNormalizer.normalize(f.value().currentValue()) : f.failure();
    }

    public Parsed<MedicationRouteNormalizer.Route> route() {
        Parsed<FactSnapshot> f = singleOrReason(FactType.ROUTE);
        return f.isOk() ? MedicationRouteNormalizer.normalize(f.value().currentValue()) : f.failure();
    }

    private Parsed<FactSnapshot> singleOrReason(FactType type) {
        if (isMissing(type)) return Parsed.notAssessed(label(type) + "_missing");
        if (isDuplicated(type)) return Parsed.notAssessed(label(type) + "_duplicate");
        return Parsed.ok(factsOf(type).get(0));
    }

    private static String label(FactType type) {
        return switch (type) {
            case MEDICATION_NAME -> "name";
            case DOSE -> "dose";
            case FREQUENCY -> "frequency";
            case DURATION -> "duration";
            case ROUTE -> "route";
            default -> throw new IllegalArgumentException("not a medication field: " + type);
        };
    }
}
