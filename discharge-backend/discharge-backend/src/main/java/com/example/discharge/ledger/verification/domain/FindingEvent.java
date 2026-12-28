package com.example.discharge.ledger.verification.domain;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.domain.ActorRole;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * One append-only, hash-chained entry in a finding's history. Contract (enforced here):
 * human actions need a CLINICIAN actor and a timestamp; confirm, dismiss, reopen and system closure need
 * a reason; the status change must be a legal transition; the hash must match the content.
 */
public record FindingEvent(String id, String findingId, int seq, FindingAction action, FindingStatus oldStatus,
                           FindingStatus newStatus, String actorId, ActorRole actorRole, String reason,
                           Instant createdAt, String prevHash, String hash) {

    public FindingEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(findingId, "findingId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(newStatus, "newStatus");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(actorRole, "actorRole");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(hash, "hash");
        if (seq < 1) throw new IllegalArgumentException("seq must be >= 1");
        if (actorId.isBlank()) throw new IllegalArgumentException("actor is required");
        if (!createdAt.equals(createdAt.truncatedTo(ChronoUnit.MICROS))) {
            throw new IllegalArgumentException("createdAt must be truncated to microseconds");
        }
        if (newStatus != action.resultingStatus()) throw new IllegalArgumentException("status does not match action");
        if (action.systemAction() != (actorRole == ActorRole.SYSTEM)) {
            throw new IllegalArgumentException(action.systemAction()
                    ? action + " is a system action" : action + " is a human action");
        }
        if (!action.systemAction() && actorRole != ActorRole.CLINICIAN) {
            throw new IllegalArgumentException("only a CLINICIAN may " + action);
        }
        if (action.reasonRequired() && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException(action + " requires a reason");
        }
        if (action == FindingAction.DETECTED) {
            if (oldStatus != null || seq != 1 || prevHash != null) throw new IllegalArgumentException("invalid DETECTED event");
        } else if (oldStatus == null || !oldStatus.canTransitionTo(newStatus) || prevHash == null) {
            throw new IllegalArgumentException("illegal transition " + oldStatus + " -> " + newStatus);
        }
        if (!hash.equals(computeHash(prevHash, findingId, seq, action, oldStatus, newStatus, actorId, actorRole,
                reason, createdAt))) {
            throw new IllegalArgumentException("hash does not match event content");
        }
    }

    public static String computeHash(String prevHash, String findingId, int seq, FindingAction action,
                                     FindingStatus oldStatus, FindingStatus newStatus, String actorId,
                                     ActorRole actorRole, String reason, Instant createdAt) {
        return ContentHashes.sha256Hex(prevHash, findingId, seq, action, oldStatus, newStatus, actorId, actorRole,
                reason, createdAt);
    }
}