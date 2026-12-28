package com.example.discharge.ledger.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Immutable;

/** Append-only history entry for a fact. Rows are never updated or deleted; each links to the previous by hash. */
@Entity
@Immutable
@Table(name = "fact_revision")
@Getter
@Setter
@NoArgsConstructor
public class FactRevision {

    @Id
    @Column(name = "id", length = 36, updatable = false)
    private String id;

    @Column(name = "fact_id", length = 36, nullable = false, updatable = false)
    private String factId;

    @Column(name = "revision_no", nullable = false, updatable = false)
    private int revisionNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", length = 20, nullable = false, updatable = false)
    private RevisionAction action;

    @Column(name = "old_value", updatable = false)
    private String oldValue;

    @Column(name = "new_value", updatable = false)
    private String newValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "old_status", length = 20, updatable = false)
    private FactStatus oldStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status", length = 20, nullable = false, updatable = false)
    private FactStatus newStatus;

    @Column(name = "actor_id", length = 64, nullable = false, updatable = false)
    private String actorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_role", length = 20, nullable = false, updatable = false)
    private ActorRole actorRole;

    @Column(name = "reason", length = 2000, updatable = false)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "prev_hash", length = 64, updatable = false)
    private String prevHash;

    @Column(name = "hash", length = 64, nullable = false, updatable = false)
    private String hash;
}
