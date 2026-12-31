-- V2: Evidence verification (Module 2B)
-- Portable SQL (MySQL 8 and H2 in MySQL mode). Purely additive: no V1 table is altered.
--
-- Verification NEVER writes clinical_fact or fact_revision. These tables only reference facts by id.
-- Data introduced here is append-only at the application level: a run is inserted RUNNING and finished
-- exactly once; findings and per-fact results are inserted once and never updated.
-- (finding_event, the review workflow and database-level immutability triggers arrive with Module 2E.)

CREATE TABLE verification_run (
    id               CHAR(36)      NOT NULL PRIMARY KEY,
    case_id          CHAR(36)      NOT NULL,
    scope            VARCHAR(16)   NOT NULL,
    document_id      CHAR(36),
    fact_id          CHAR(36),
    trigger_type     VARCHAR(24)   NOT NULL,
    ruleset_version  VARCHAR(40)   NOT NULL,
    engine_version   VARCHAR(40)   NOT NULL,
    config_hash      CHAR(64)      NOT NULL,
    input_hash       CHAR(64),
    status           VARCHAR(16)   NOT NULL,
    findings_created INT           NOT NULL,
    facts_assessed   INT           NOT NULL,
    facts_stale      INT           NOT NULL,
    started_at       TIMESTAMP(6)  NOT NULL,
    finished_at      TIMESTAMP(6)  NULL,
    requested_by     VARCHAR(64)   NOT NULL,
    error_message    VARCHAR(2000),
    -- Single-flight guard: holds the case id while the run is RUNNING and is NULL afterwards. The UNIQUE
    -- index therefore allows at most one RUNNING run per case (several NULLs are allowed by MySQL and H2).
    active_key       CHAR(36),
    version          BIGINT        NOT NULL,
    CONSTRAINT fk_vrun_case FOREIGN KEY (case_id) REFERENCES patient_case (id),
    CONSTRAINT fk_vrun_doc  FOREIGN KEY (document_id) REFERENCES source_document (id),
    CONSTRAINT fk_vrun_fact FOREIGN KEY (fact_id) REFERENCES clinical_fact (id),
    CONSTRAINT uq_vrun_active UNIQUE (active_key),
    CONSTRAINT ck_vrun_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    CONSTRAINT ck_vrun_active CHECK ((status = 'RUNNING' AND active_key IS NOT NULL)
                                  OR (status <> 'RUNNING' AND active_key IS NULL))
);
CREATE INDEX ix_vrun_case_started ON verification_run (case_id, started_at);

-- One finding as produced by one run. Evidence is copied in (immutable snapshot), not referenced live.
CREATE TABLE verification_finding (
    id                   CHAR(36)     NOT NULL PRIMARY KEY,
    run_id               CHAR(36)     NOT NULL,
    case_id              CHAR(36)     NOT NULL,
    rule_id              VARCHAR(8)   NOT NULL,
    rule_version         VARCHAR(16)  NOT NULL,
    finding_type         VARCHAR(40)  NOT NULL,
    -- PROVISIONAL review priority, not a clinical risk assessment.
    severity             VARCHAR(16)  NOT NULL,
    status               VARCHAR(24)  NOT NULL,
    review_required      BOOLEAN      NOT NULL,
    primary_fact_id      CHAR(36)     NOT NULL,
    comparison_fact_id   CHAR(36),
    -- Identity of the finding across runs (rule, version, type, involved facts' content, key details).
    fingerprint          CHAR(64)     NOT NULL,
    -- Immutable evidence snapshot: what the fact cited, and the page it was checked against.
    evidence_document_id VARCHAR(64)  NOT NULL,
    evidence_page_no     INT          NOT NULL,
    evidence_text        TEXT         NOT NULL,
    evidence_start       INT,
    evidence_end         INT,
    evidence_page_hash   VARCHAR(64),
    explanation_template VARCHAR(100) NOT NULL,
    explanation_params   TEXT         NOT NULL,
    details              TEXT         NOT NULL,
    version              BIGINT       NOT NULL,
    created_at           TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_vfind_run   FOREIGN KEY (run_id) REFERENCES verification_run (id),
    CONSTRAINT fk_vfind_case  FOREIGN KEY (case_id) REFERENCES patient_case (id),
    CONSTRAINT fk_vfind_fact  FOREIGN KEY (primary_fact_id) REFERENCES clinical_fact (id),
    CONSTRAINT fk_vfind_fact2 FOREIGN KEY (comparison_fact_id) REFERENCES clinical_fact (id),
    CONSTRAINT uq_vfind_run_fact_fp UNIQUE (run_id, primary_fact_id, fingerprint),
    CONSTRAINT ck_vfind_review CHECK (severity NOT IN ('MEDIUM', 'HIGH', 'CRITICAL') OR review_required = TRUE)
);
CREATE INDEX ix_vfind_case_status ON verification_finding (case_id, status);
CREATE INDEX ix_vfind_fact ON verification_finding (primary_fact_id);
CREATE INDEX ix_vfind_fingerprint ON verification_finding (fingerprint);

-- What one run concluded about one fact, on all three epistemic levels, plus every rule's outcome.
CREATE TABLE fact_verification_result (
    id                        CHAR(36)     NOT NULL PRIMARY KEY,
    run_id                    CHAR(36)     NOT NULL,
    fact_id                   CHAR(36)     NOT NULL,
    -- The fact version the verification was computed from; stale = the fact changed during the run.
    fact_version              BIGINT       NOT NULL,
    fact_content_hash         CHAR(64)     NOT NULL,
    evidence_state            VARCHAR(16)  NOT NULL,
    support_state             VARCHAR(24)  NOT NULL,
    clinical_validation_state VARCHAR(16)  NOT NULL,
    -- JSON array of {ruleId, ruleVersion, status, reason}; PASS / FINDING / NOT_APPLICABLE / NOT_ASSESSED.
    rule_outcomes             LONGTEXT     NOT NULL,
    ruleset_version           VARCHAR(40)  NOT NULL,
    input_hash                CHAR(64)     NOT NULL,
    stale                     BOOLEAN      NOT NULL,
    created_at                TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_vres_run  FOREIGN KEY (run_id) REFERENCES verification_run (id),
    CONSTRAINT fk_vres_fact FOREIGN KEY (fact_id) REFERENCES clinical_fact (id),
    CONSTRAINT uq_vres_run_fact UNIQUE (run_id, fact_id),
    -- Text verification can never establish clinical correctness (level 3).
    CONSTRAINT ck_vres_clinical CHECK (clinical_validation_state = 'NOT_ASSESSED'),
    CONSTRAINT ck_vres_support CHECK (support_state <> 'TEXTUALLY_SUPPORTED' OR evidence_state = 'EXISTS')
);
CREATE INDEX ix_vres_fact ON fact_verification_result (fact_id);
