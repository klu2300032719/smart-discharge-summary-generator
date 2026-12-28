package com.example.discharge.ledger.service;

import com.example.discharge.ledger.domain.ClinicalFact;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.RevisionAction;
import com.example.discharge.ledger.repository.ClinicalFactRepository;
import com.example.discharge.ledger.security.Actor;
import java.text.Normalizer;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Detects (never resolves) contradictory medication facts.
 *
 * A conflict exists when, among non-rejected facts of one case, medications with the same normalised
 * name carry different values for the same single-valued field (dose, frequency, duration, route).
 * All sides of a conflict are kept, share a conflict_group_id and are FLAGGED, including ones that were
 * already approved (so they leave patient-facing output until a clinician decides again).
 *
 * The conflict marker is lifted only after a human action (reject / correct / reopen) leaves a single
 * live value; the remaining fact then stays FLAGGED until a clinician approves it.
 */
@Service
public class ConflictService {

    private static final Set<FactType> FIELDS = EnumSet.of(FactType.DOSE, FactType.FREQUENCY, FactType.DURATION, FactType.ROUTE);

    private final ClinicalFactRepository facts;
    private final RevisionRecorder recorder;

    public ConflictService(ClinicalFactRepository facts, RevisionRecorder recorder) {
        this.facts = facts;
        this.recorder = recorder;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void refresh(String caseId) {
        List<ClinicalFact> all = facts.findByCaseId(caseId);
        all.sort(Comparator.comparing(ClinicalFact::getCreatedAt).thenComparing(ClinicalFact::getId));

        Map<String, ClinicalFact> nameByGroup = new HashMap<>();
        for (ClinicalFact f : all) {
            if (isLive(f) && f.getFactType() == FactType.MEDICATION_NAME && f.getGroupId() != null) {
                nameByGroup.putIfAbsent(f.getGroupId(), f);
            }
        }

        Map<String, List<ClinicalFact>> buckets = new LinkedHashMap<>();
        for (ClinicalFact f : all) {
            if (!isLive(f) || !FIELDS.contains(f.getFactType()) || f.getGroupId() == null) continue;
            ClinicalFact name = nameByGroup.get(f.getGroupId());
            if (name == null) continue;
            buckets.computeIfAbsent(normalizeName(name.getCurrentValue()) + "|" + f.getFactType(), k -> new ArrayList<>()).add(f);
        }

        Set<String> inConflict = new HashSet<>();
        for (List<ClinicalFact> bucket : buckets.values()) {
            long distinct = bucket.stream().map(f -> GroundingVerifier.compact(f.getCurrentValue())).distinct().count();
            if (distinct < 2) continue;
            String groupId = bucket.stream().map(ClinicalFact::getConflictGroupId).filter(java.util.Objects::nonNull)
                    .sorted().findFirst().orElse(UUID.randomUUID().toString());
            String summary = bucket.stream().map(f -> "'" + f.getCurrentValue() + "'").distinct().collect(Collectors.joining(", "));
            for (ClinicalFact f : bucket) {
                inConflict.add(f.getId());
                boolean changed = !groupId.equals(f.getConflictGroupId());
                f.setConflictGroupId(groupId);
                if (f.getStatus() == FactStatus.UNVERIFIED || f.getStatus() == FactStatus.APPROVED) {
                    FactStatus from = f.getStatus();
                    f.setStatus(FactStatus.FLAGGED);
                    f.setUpdatedAt(now());
                    f = facts.saveAndFlush(f);
                    recorder.record(f, RevisionAction.FLAGGED, f.getCurrentValue(), f.getCurrentValue(), from,
                            FactStatus.FLAGGED, Actor.SYSTEM, "Conflicting " + f.getFactType() + " values for the same medication: " + summary);
                } else if (changed) {
                    f.setUpdatedAt(now());
                    facts.saveAndFlush(f);
                }
            }
        }

        for (ClinicalFact f : all) {
            if (f.getConflictGroupId() != null && !inConflict.contains(f.getId())) {
                f.setConflictGroupId(null);
                f.setUpdatedAt(now());
                facts.saveAndFlush(f);
            }
        }
    }

    private static boolean isLive(ClinicalFact f) {
        return f.getStatus() != FactStatus.REJECTED;
    }

    static String normalizeName(String s) {
        return GroundingVerifier.compact(Normalizer.normalize(s, Normalizer.Form.NFKC));
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }
}