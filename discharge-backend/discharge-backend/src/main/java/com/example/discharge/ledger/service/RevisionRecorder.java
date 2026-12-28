package com.example.discharge.ledger.service;

import com.example.discharge.ledger.domain.ClinicalFact;
import com.example.discharge.ledger.domain.FactRevision;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.RevisionAction;
import com.example.discharge.ledger.repository.FactRevisionRepository;
import com.example.discharge.ledger.security.Actor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Appends rows to the fact revision log. Rows are only ever inserted, and each carries a SHA-256
 * hash over its content and the previous row's hash, so after-the-fact edits are detectable.
 */
@Service
public class RevisionRecorder {

    private final FactRevisionRepository revisions;

    public RevisionRecorder(FactRevisionRepository revisions) {
        this.revisions = revisions;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public FactRevision record(ClinicalFact fact, RevisionAction action, String oldValue, String newValue,
                               FactStatus oldStatus, FactStatus newStatus, Actor actor, String reason) {
        FactRevision prev = revisions.findTopByFactIdOrderByRevisionNoDesc(fact.getId()).orElse(null);
        FactRevision r = new FactRevision();
        r.setId(UUID.randomUUID().toString());
        r.setFactId(fact.getId());
        r.setRevisionNo(prev == null ? 1 : prev.getRevisionNo() + 1);
        r.setAction(action);
        r.setOldValue(oldValue);
        r.setNewValue(newValue);
        r.setOldStatus(oldStatus);
        r.setNewStatus(newStatus);
        r.setActorId(actor.id());
        r.setActorRole(actor.role());
        r.setReason(reason);
        r.setCreatedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        r.setPrevHash(prev == null ? null : prev.getHash());
        r.setHash(computeHash(r));
        return revisions.save(r);
    }

    /** Recomputes the hash of a revision from its stored fields (used to verify the chain). */
    public static String computeHash(FactRevision r) {
        String[] parts = {
            r.getPrevHash(), r.getFactId(), String.valueOf(r.getRevisionNo()), String.valueOf(r.getAction()),
            r.getOldValue(), r.getNewValue(), String.valueOf(r.getOldStatus()), String.valueOf(r.getNewStatus()),
            r.getActorId(), String.valueOf(r.getActorRole()), r.getReason(), String.valueOf(r.getCreatedAt())
        };
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            sb.append(p == null ? "\u0000" : p).append('\u001f');
        }
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}