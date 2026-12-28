# Module 2 - V2 database design (DRAFT, documentation only)

Status: **design draft for review. No `V2__verification.sql` exists, no Flyway run, no database touched.** The migration is written in Phase 2B after approval. All ids are `CHAR(36)` UUIDs like Module 1 (`patient_case.id`, `clinical_fact.id`, `source_document.id`, `document_page`). Domain types are the plain records in `ledger.verification.domain`.

Principles
- Verification tables are **additive**. V2 does not alter any V1 table.
- Verification never writes `clinical_fact` or `fact_revision` (ArchUnit-enforced); it only references facts by id.
- Findings are identified by a content **fingerprint**, so a dismissal cannot silently carry over to changed facts.
- Severity is provisional review priority, never a clinical danger statement. L3 clinical correctness is always `NOT_ASSESSED`.
- Event history is append-only and hash-chained; no UPDATE or DELETE of events.

## 1. `verification_run`
One execution of a rule set over a scope.

| Column | Type | Notes |
|---|---|---|
| id | CHAR(36) PK | |
| case_id | CHAR(36) NOT NULL | FK `patient_case(id)` |
| scope | VARCHAR(16) | CASE / DOCUMENT / FACT |
| scope_ref | CHAR(36) NULL | document or fact id; required unless scope = CASE (CHECK) |
| trigger_type | VARCHAR(24) | MANUAL / AFTER_EXTRACTION / AFTER_REVIEW |
| status | VARCHAR(16) | RUNNING / COMPLETED / FAILED |
| ruleset_version | VARCHAR(32) | |
| engine_version | VARCHAR(32) | |
| config_hash | CHAR(64) | `RuleSet.configHash()` |
| input_hash | CHAR(64) NULL | `RuleContext.inputHash()`; set on completion |
| requested_by | VARCHAR(64) | actor id |
| started_at / finished_at | DATETIME(6) | finished_at NULL while RUNNING |
| error_message | VARCHAR(1000) NULL | only when FAILED (CHECK) |
| active_key | VARCHAR(80) NULL | `case_id` while RUNNING else NULL; **UNIQUE** gives single-flight per case (MySQL allows many NULLs) |

Indexes: `(case_id, started_at)`, unique `active_key`. Same `input_hash` + `config_hash` must reproduce identical findings (reproducibility check).

## 2. `verification_finding`

| Column | Type | Notes |
|---|---|---|
| id | CHAR(36) PK | |
| case_id | CHAR(36) | FK `patient_case` |
| run_id | CHAR(36) | FK `verification_run`; run that last detected it |
| rule_id / rule_version | VARCHAR | e.g. E03 / 1 |
| finding_type | VARCHAR(48) | enum `FindingType` |
| severity | VARCHAR(16) | provisional |
| review_required | BOOLEAN | CHECK: true when severity >= MEDIUM |
| status | VARCHAR(24) | OPEN / ACKNOWLEDGED / CONFIRMED_ISSUE / DISMISSED / NO_LONGER_DETECTED |
| fingerprint | CHAR(64) | `RawFinding.fingerprint()` (rule, version, type, facts' content hashes, sorted details) |
| primary_fact_id / comparison_fact_id | CHAR(36) NULL | references only, **no FK cascade**; facts are never deleted |
| evidence_snapshot | JSON | text and offsets as seen at detection (self-contained audit) |
| details | JSON | rule-specific, sorted keys |
| first_detected_at / last_detected_at | DATETIME(6) | |
| version | BIGINT | optimistic locking |

Indexes: `(case_id, status)`, `(primary_fact_id)`, **UNIQUE `(case_id, fingerprint)`** so re-running the same rules updates `last_detected_at` rather than duplicating. A changed fact value changes the content hash, hence a new fingerprint and a new finding; the old one becomes NO_LONGER_DETECTED.

Active = OPEN, ACKNOWLEDGED, CONFIRMED_ISSUE. Release/approval holds (later phases, behind the `ApprovalGate` and `ReleaseHoldPolicy` contracts) consider active findings with severity HIGH or above.

## 3. `finding_event` (append-only, hash chained)

| Column | Type | Notes |
|---|---|---|
| id | CHAR(36) PK | |
| finding_id | CHAR(36) | FK |
| seq | INT | 1,2,3...; **UNIQUE `(finding_id, seq)`** |
| action | VARCHAR(24) | DETECTED / ACKNOWLEDGED / CONFIRMED / DISMISSED / REOPENED / NO_LONGER_DETECTED |
| from_status / to_status | VARCHAR(24) | to_status must be a legal transition from `FindingStatus` |
| actor_id | VARCHAR(64) | |
| actor_role | VARCHAR(16) | CLINICIAN for human actions; SYSTEM only for DETECTED and NO_LONGER_DETECTED |
| reason | VARCHAR(1000) NULL | **required** for CONFIRMED, DISMISSED, REOPENED, NO_LONGER_DETECTED |
| occurred_at | DATETIME(6) | truncated to microseconds before hashing |
| prev_hash | CHAR(64) NULL | NULL for seq 1 |
| event_hash | CHAR(64) | `FindingEvent.computeHash` |

A dismissal therefore always carries reason, actor and timestamp. UPDATE/DELETE blocked by application contract (and optionally DB triggers, to be decided).

## 4. `fact_verification_result`
Per fact per run, so "no finding" is distinguishable from "not checked".

| Column | Type | Notes |
|---|---|---|
| id | CHAR(36) PK | |
| run_id | CHAR(36) | FK |
| fact_id | CHAR(36) | reference only |
| fact_content_hash | CHAR(64) | `FactSnapshot.contentHash()` |
| evidence_state | VARCHAR(16) | NONE / EXISTS / NOT_ASSESSED |
| support_state | VARCHAR(24) | UNSUPPORTED / AMBIGUOUS / TEXTUALLY_SUPPORTED / NOT_ASSESSED |
| clinical_validation_state | VARCHAR(16) | **CHECK = 'NOT_ASSESSED'** always |
| rule_outcomes | JSON | per rule PASS / FINDING / NOT_APPLICABLE / NOT_ASSESSED, with reasons |

Constraints: UNIQUE `(run_id, fact_id)`; CHECK `support_state <> 'TEXTUALLY_SUPPORTED' OR evidence_state = 'EXISTS'`. Non-English pages produce NOT_ASSESSED until language-specific rules exist.

## 5. Lifecycle
1. A run starts (RUNNING, `active_key` set). A second run for the case is rejected while one is active.
2. The rule set evaluates pure snapshots obtained through `FactSnapshotReader` and `SourcePageReader`.
3. New fingerprints create findings with a DETECTED event. Known fingerprints get `last_detected_at` updated. Missing previously-active fingerprints get NO_LONGER_DETECTED (SYSTEM, with reason).
4. Results are stored, the run is COMPLETED (`active_key` cleared) or FAILED with an error message.
5. Clinicians act on findings through events; automated verification never alters or approves facts, and fact-status changes remain exclusively `ConflictService`'s and the review APIs'.

## 6. Open decisions for review
- DB-level triggers for event immutability vs. application-level only.
- Retention of evidence snapshots vs. regenerating from pages.
- Whether `ApprovalGate` should block approval at HIGH or only CRITICAL (default per design: HIGH and above), pending clinician review of the severity table.
- Chronology: pages carry no date; any date-based rule requires a future explicit document-date field, never upload order.
