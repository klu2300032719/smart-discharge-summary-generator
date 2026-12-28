package com.example.discharge.ledger.domain;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A patient episode. Holds only a pseudonymous identifier, never the real identifier or name. */
@Entity
@Table(name = "patient_case")
@Getter
@Setter
@NoArgsConstructor
public class PatientCase {

    @Id
    @Column(name = "id", length = 36, updatable = false)
    private String id;

    @Column(name = "pseudonym_id", length = 64, nullable = false, updatable = false)
    private String pseudonymId;

    @Column(name = "language", length = 10)
    private String language;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private CaseStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", length = 64, nullable = false, updatable = false)
    private String createdBy;
}
