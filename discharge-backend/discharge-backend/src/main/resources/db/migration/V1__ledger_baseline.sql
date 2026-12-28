-- V1: Clinical Fact Ledger baseline (Module 1)
-- Portable SQL (MySQL 8 and H2 in MySQL mode). Character set comes from the database (utf8mb4).
-- The legacy table patient_record is created only if it does not exist (never altered).

CREATE TABLE IF NOT EXISTS patient_record (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    patient_name      VARCHAR(100),
    raw_text          LONGTEXT,
    generated_summary LONGTEXT,
    medicines         TEXT,
    language          VARCHAR(50)
);

CREATE TABLE patient_case (
    id           CHAR(36)     NOT NULL PRIMARY KEY,
    pseudonym_id CHAR(64)     NOT NULL,
    language     VARCHAR(10),
    status       VARCHAR(20)  NOT NULL,
    created_at   TIMESTAMP(6) NOT NULL,
    created_by   VARCHAR(64)  NOT NULL
);
CREATE INDEX ix_case_pseudonym ON patient_case (pseudonym_id);

CREATE TABLE source_document (
    id                 CHAR(36)      NOT NULL PRIMARY KEY,
    case_id            CHAR(36)      NOT NULL,
    original_file_name VARCHAR(255),
    media_type         VARCHAR(100)  NOT NULL,
    sha256             CHAR(64)      NOT NULL,
    size_bytes         BIGINT        NOT NULL,
    storage_uri        VARCHAR(1000) NOT NULL,
    document_type      VARCHAR(30)   NOT NULL,
    page_count         INT,
    ocr_engine         VARCHAR(100),
    ocr_languages      VARCHAR(50),
    ocr_status         VARCHAR(20)   NOT NULL,
    ocr_error          VARCHAR(2000),
    declared_synthetic BOOLEAN       NOT NULL,
    registered_at      TIMESTAMP(6)  NOT NULL,
    registered_by      VARCHAR(64)   NOT NULL,
    CONSTRAINT fk_doc_case FOREIGN KEY (case_id) REFERENCES patient_case (id),
    CONSTRAINT uq_doc_case_sha UNIQUE (case_id, sha256)
);

CREATE TABLE document_page (
    id                  CHAR(36)     NOT NULL PRIMARY KEY,
    document_id         CHAR(36)     NOT NULL,
    page_no             INT          NOT NULL,
    ocr_text            LONGTEXT     NOT NULL,
    ocr_mean_confidence DOUBLE,
    ocr_engine          VARCHAR(100) NOT NULL,
    ocr_languages       VARCHAR(50),
    line_spans          LONGTEXT,
    created_at          TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_page_doc FOREIGN KEY (document_id) REFERENCES source_document (id),
    CONSTRAINT uq_page_doc_no UNIQUE (document_id, page_no)
);

CREATE TABLE extraction_run (
    id             CHAR(36)     NOT NULL PRIMARY KEY,
    case_id        CHAR(36)     NOT NULL,
    document_id    CHAR(36)     NOT NULL,
    extractor      VARCHAR(50)  NOT NULL,
    model          VARCHAR(100),
    prompt_version VARCHAR(50),
    schema_version VARCHAR(50),
    status         VARCHAR(20)  NOT NULL,
    raw_response   LONGTEXT,
    error_message  VARCHAR(2000),
    facts_created  INT          NOT NULL,
    facts_flagged  INT          NOT NULL,
    started_at     TIMESTAMP(6) NOT NULL,
    finished_at    TIMESTAMP(6),
    duration_ms    BIGINT,
    requested_by   VARCHAR(64)  NOT NULL,
    CONSTRAINT fk_run_case FOREIGN KEY (case_id) REFERENCES patient_case (id),
    CONSTRAINT fk_run_doc FOREIGN KEY (document_id) REFERENCES source_document (id)
);

CREATE TABLE clinical_fact (
    id                   CHAR(36)     NOT NULL PRIMARY KEY,
    case_id              CHAR(36)     NOT NULL,
    fact_type            VARCHAR(30)  NOT NULL,
    group_id             CHAR(36),
    origin               VARCHAR(20)  NOT NULL,
    extracted_value      TEXT         NOT NULL,
    current_value        TEXT         NOT NULL,
    document_id          CHAR(36)     NOT NULL,
    page_no              INT          NOT NULL,
    evidence_text        TEXT         NOT NULL,
    evidence_start       INT,
    evidence_end         INT,
    ocr_confidence       DOUBLE,
    extractor_confidence DOUBLE,
    grounding_status     VARCHAR(30)  NOT NULL,
    grounding_detail     VARCHAR(500),
    status               VARCHAR(20)  NOT NULL,
    conflict_group_id    CHAR(36),
    extraction_run_id    CHAR(36),
    created_at           TIMESTAMP(6) NOT NULL,
    created_by           VARCHAR(64)  NOT NULL,
    updated_at           TIMESTAMP(6) NOT NULL,
    version              BIGINT       NOT NULL,
    CONSTRAINT fk_fact_case FOREIGN KEY (case_id) REFERENCES patient_case (id),
    CONSTRAINT fk_fact_doc FOREIGN KEY (document_id) REFERENCES source_document (id),
    CONSTRAINT fk_fact_run FOREIGN KEY (extraction_run_id) REFERENCES extraction_run (id)
);
CREATE INDEX ix_fact_case_status ON clinical_fact (case_id, status);
CREATE INDEX ix_fact_case_type ON clinical_fact (case_id, fact_type);
CREATE INDEX ix_fact_group ON clinical_fact (group_id);
CREATE INDEX ix_fact_conflict ON clinical_fact (conflict_group_id);

-- Append-only audit of every change to a fact (never updated or deleted by the application).
CREATE TABLE fact_revision (
    id          CHAR(36)     NOT NULL PRIMARY KEY,
    fact_id     CHAR(36)     NOT NULL,
    revision_no INT          NOT NULL,
    action      VARCHAR(20)  NOT NULL,
    old_value   TEXT,
    new_value   TEXT,
    old_status  VARCHAR(20),
    new_status  VARCHAR(20)  NOT NULL,
    actor_id    VARCHAR(64)  NOT NULL,
    actor_role  VARCHAR(20)  NOT NULL,
    reason      VARCHAR(2000),
    created_at  TIMESTAMP(6) NOT NULL,
    prev_hash   CHAR(64),
    hash        CHAR(64)     NOT NULL,
    CONSTRAINT fk_rev_fact FOREIGN KEY (fact_id) REFERENCES clinical_fact (id),
    CONSTRAINT uq_rev_fact_no UNIQUE (fact_id, revision_no)
);
