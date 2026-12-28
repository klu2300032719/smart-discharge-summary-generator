package com.example.discharge.ledger.service;

import com.example.discharge.ledger.domain.ClinicalFact;
import com.example.discharge.ledger.domain.FactOrigin;
import com.example.discharge.ledger.domain.FactRevision;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.RevisionAction;
import com.example.discharge.ledger.domain.SourceDocument;
import com.example.discharge.ledger.repository.ClinicalFactRepository;
import com.example.discharge.ledger.repository.FactRevisionRepository;
import com.example.discharge.ledger.security.Actor;
import com.example.discharge.ledger.web.ApiException;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Clinician review of facts. Rules enforced here (not in the controller):
 *  - only the actor/role checks done by the controller admit a caller; the service never changes
 *    extracted_value, evidence or grounding (they are immutable),
 *  - every change appends a revision (no update or delete of history), and facts are never deleted,
 *  - a stale expectedVersion is rejected (optimistic locking, plus @Version as a backstop),
 *  - a correction needs a reason and returns the fact to UNVERIFIED,
 *  - a fact with an open conflict cannot be approved, and nothing resolves a conflict automatically.
 */
@Service
public class FactService {

    static final int MAX_VALUE_LENGTH = 500;

    private final ClinicalFactRepository facts;
    private final FactRevisionRepository revisions;
    private final RevisionRecorder recorder;
    private final FactLedgerWriter writer;
    private final DocumentService documents;
    private final ConflictService conflicts;

    public FactService(ClinicalFactRepository facts, FactRevisionRepository revisions, RevisionRecorder recorder,
                       FactLedgerWriter writer, DocumentService documents, ConflictService conflicts) {
        this.facts = facts;
        this.revisions = revisions;
        this.recorder = recorder;
        this.writer = writer;
        this.documents = documents;
        this.conflicts = conflicts;
    }

    // ------------------------------------------------------------------ reads

    @Transactional(readOnly = true)
    public List<ClinicalFact> list(String caseId, FactStatus status, FactType type, String documentId) {
        Specification<ClinicalFact> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("caseId"), caseId));
            if (status != null) p.add(cb.equal(root.get("status"), status));
            if (type != null) p.add(cb.equal(root.get("factType"), type));
            if (documentId != null) p.add(cb.equal(root.get("documentId"), documentId));
            return cb.and(p.toArray(new Predicate[0]));
        };
        return facts.findAll(spec, org.springframework.data.domain.Sort.by("createdAt", "id"));
    }

    @Transactional(readOnly = true)
    public ClinicalFact get(String factId) {
        return facts.findById(factId).orElseThrow(() -> ApiException.notFound("Fact"));
    }

    @Transactional(readOnly = true)
    public List<FactRevision> history(String factId) {
        get(factId);
        return revisions.findByFactIdOrderByRevisionNoAsc(factId);
    }

    /** true if every revision's hash is correct and links to the previous one. */
    public static boolean chainIsValid(List<FactRevision> history) {
        String prev = null;
        int expectedNo = 1;
        for (FactRevision r : history) {
            if (r.getRevisionNo() != expectedNo++) return false;
            if (!java.util.Objects.equals(prev, r.getPrevHash())) return false;
            if (!RevisionRecorder.computeHash(r).equals(r.getHash())) return false;
            prev = r.getHash();
        }
        return true;
    }

    // ------------------------------------------------------------------ writes

    /** A clinician adds a fact that extraction missed. It is grounded like any other and starts UNVERIFIED. */
    @Transactional
    public ClinicalFact addManual(String caseId, String documentId, int pageNo, FactType type, String groupId,
                                  String value, String evidence, Actor actor) {
        SourceDocument doc = documents.get(documentId);
        if (!doc.getCaseId().equals(caseId)) throw ApiException.notFound("Document");
        String v = requireValue(value);
        if (evidence == null || evidence.isBlank()) throw ApiException.badRequest("evidence is required.");
        String group = groupId;
        if (type.isMedicationField()) {
            if (group == null || group.isBlank()) {
                if (type != FactType.MEDICATION_NAME) {
                    throw ApiException.badRequest("groupId of the medication entry is required for " + type + ".");
                }
                group = java.util.UUID.randomUUID().toString();
            } else if (facts.findByGroupId(group).stream().noneMatch(o -> o.getCaseId().equals(caseId))) {
                if (type != FactType.MEDICATION_NAME) throw ApiException.badRequest("Unknown groupId for this case.");
            }
        } else if (group != null && !group.isBlank()) {
            throw ApiException.badRequest("groupId is only valid for medication fields.");
        } else {
            group = null;
        }
        ClinicalFact f = writer.add(new FactLedgerWriter.NewFact(caseId, documentId, type, group, v, pageNo,
                evidence, null, FactOrigin.MANUAL, null), actor);
        conflicts.refresh(caseId);
        return facts.findById(f.getId()).orElseThrow();
    }

    @Transactional
    public ClinicalFact approve(String factId, Long expectedVersion, String reason, Actor actor) {
        ClinicalFact f = load(factId, expectedVersion);
        requireOneOf(f, "approve", FactStatus.UNVERIFIED, FactStatus.FLAGGED);
        if (!f.getGroundingStatus().isGrounded() && isBlank(reason)) {
            throw ApiException.badRequest("This fact's evidence could not be verified against the source text ("
                    + f.getGroundingStatus() + "). A reason is required to approve it.");
        }
        if (f.getConflictGroupId() != null) {
            boolean open = facts.findByConflictGroupId(f.getConflictGroupId()).stream()
                    .anyMatch(o -> !o.getId().equals(f.getId()) && o.getStatus() != FactStatus.REJECTED);
            if (open) {
                throw ApiException.conflict("CONFLICT_OPEN", "This fact conflicts with other facts that are not yet "
                        + "rejected. A clinician must reject or correct the conflicting facts first.");
            }
        }
        return transition(f, RevisionAction.APPROVED, FactStatus.APPROVED, reason, actor);
    }

    @Transactional
    public ClinicalFact reject(String factId, Long expectedVersion, String reason, Actor actor) {
        ClinicalFact f = load(factId, expectedVersion);
        requireOneOf(f, "reject", FactStatus.UNVERIFIED, FactStatus.FLAGGED);
        if (isBlank(reason)) throw ApiException.badRequest("A reason is required to reject a fact.");
        ClinicalFact saved = transition(f, RevisionAction.REJECTED, FactStatus.REJECTED, reason, actor);
        conflicts.refresh(saved.getCaseId());
        return facts.findById(factId).orElseThrow();
    }

    @Transactional
    public ClinicalFact reopen(String factId, Long expectedVersion, String reason, Actor actor) {
        ClinicalFact f = load(factId, expectedVersion);
        requireOneOf(f, "reopen", FactStatus.APPROVED, FactStatus.REJECTED);
        if (isBlank(reason)) throw ApiException.badRequest("A reason is required to reopen a fact.");
        ClinicalFact saved = transition(f, RevisionAction.REOPENED, FactStatus.UNVERIFIED, reason, actor);
        conflicts.refresh(saved.getCaseId());
        return facts.findById(factId).orElseThrow();
    }

    /** Changes current_value only; extracted_value, evidence and grounding stay as extracted. */
    @Transactional
    public ClinicalFact correct(String factId, Long expectedVersion, String newValue, String reason, Actor actor) {
        ClinicalFact f = load(factId, expectedVersion);
        String v = requireValue(newValue);
        if (isBlank(reason)) throw ApiException.badRequest("A reason is required to correct a fact.");
        if (v.equals(f.getCurrentValue())) throw ApiException.badRequest("The new value equals the current value.");
        String oldValue = f.getCurrentValue();
        FactStatus oldStatus = f.getStatus();
        f.setCurrentValue(v);
        f.setStatus(FactStatus.UNVERIFIED);
        f.setUpdatedAt(now());
        f = facts.saveAndFlush(f);
        recorder.record(f, RevisionAction.CORRECTED, oldValue, v, oldStatus, FactStatus.UNVERIFIED, actor, reason.strip());
        conflicts.refresh(f.getCaseId());
        return facts.findById(factId).orElseThrow();
    }

    // ------------------------------------------------------------------ helpers

    private ClinicalFact load(String factId, Long expectedVersion) {
        if (expectedVersion == null) throw ApiException.badRequest("expectedVersion is required.");
        ClinicalFact f = facts.findById(factId).orElseThrow(() -> ApiException.notFound("Fact"));
        if (f.getVersion() != expectedVersion) {
            throw ApiException.conflict("VERSION_CONFLICT",
                    "The fact was modified (current version " + f.getVersion() + "). Reload it and retry.");
        }
        return f;
    }

    private ClinicalFact transition(ClinicalFact f, RevisionAction action, FactStatus to, String reason, Actor actor) {
        FactStatus from = f.getStatus();
        f.setStatus(to);
        f.setUpdatedAt(now());
        ClinicalFact saved = facts.saveAndFlush(f);
        recorder.record(saved, action, saved.getCurrentValue(), saved.getCurrentValue(), from, to, actor,
                isBlank(reason) ? null : reason.strip());
        return saved;
    }

    private static void requireOneOf(ClinicalFact f, String verb, FactStatus... allowed) {
        for (FactStatus s : allowed) if (f.getStatus() == s) return;
        throw ApiException.conflict("INVALID_TRANSITION", "Cannot " + verb + " a fact whose status is " + f.getStatus() + ".");
    }

    private static String requireValue(String value) {
        if (value == null || value.isBlank()) throw ApiException.badRequest("value must not be blank.");
        String v = value.strip();
        if (v.length() > MAX_VALUE_LENGTH) throw ApiException.badRequest("value is too long.");
        return v;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }
}