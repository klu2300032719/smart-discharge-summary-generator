# Module 2B – Deterministic Evidence Verification

Status: implemented on branch `module2-verification` (on top of Module 2A, commit `6816682`).
Scope: rules E01–E07, the verification run service, the V2 database migration. Nothing else.
Not in scope (not implemented): medication rules (2C), semantic rules (2D), review workflow and approval gates (2E),
any REST endpoint or UI, multilingual verification, any LLM.

## 1. What 2B does, and what it does not claim

For every fact of a case it checks, with plain deterministic Java, whether the **text quoted as evidence really exists in
the stored source page and textually supports the fact's value**. The result has three separate levels:

| Level | Name | Values | Meaning |
|---|---|---|---|
| L1 | EvidenceState | NONE, EXISTS | Is there a usable quote that is found in the stored source page? |
| L2 | SupportState | UNSUPPORTED, AMBIGUOUS, TEXTUALLY_SUPPORTED, NOT_ASSESSED | Does the quote textually support the value? |
| L3 | ClinicalValidationState | NOT_ASSESSED (always) | Clinical correctness. Never assessed by 2B. Enforced by a DB CHECK. |

`TEXTUALLY_SUPPORTED` means only "no discrepancy found by these text rules". It is not clinical validation, and 2B does
not approve, reject, correct or hide anything. Severities are provisional. Nothing here is an accuracy claim.

## 2. Architecture

```
ledger.api (2A contracts)          FactSnapshotReader, SourcePageReader (read only)
   ^ implemented by
ledger.service                      LedgerFactSnapshotReader, LedgerSourcePageReader (@Transactional(readOnly))
   ^ used only through the contracts
verification.service                VerificationRunService -> VerificationSnapshotLoader (one read-only tx)
                                                           -> RuleSet (pure Java, no DB)
                                                           -> VerificationRunRecorder (all writes)
verification.rules(.evidence)       E01..E07, ValueMatcher, NegationScope, EvidenceLocation, EvidenceStateDeriver, InputHashing
verification.repository             own entities/repositories (verification_run, verification_finding, fact_verification_result)
```

Guaranteed by ArchUnit tests (`VerificationArchitectureTest`, `LedgerArchitectureTest`): verification reads Module 1 only
through `ledger.api`; it depends on no ledger repository and no Module 1 entity; the read adapters cannot call any write
method or write service; only the two read contracts have implementations; `ApprovalGate` / `ReleaseHoldPolicy` still have
no implementation or user; verification has no web layer; rules are free of clock, randomness, IO, Spring and database.

Module 1 is unchanged (no file of Module 1 modified; `V1` migration untouched). The only modified tracked files are
`application.yml` (verification settings) and `VerificationArchitectureTest.java`.

## 3. Rules

Each rule yields exactly one outcome per fact: PASS, FINDING, NOT_APPLICABLE or NOT_ASSESSED, each with a reason code.
Every rule produces at most one finding per fact. Module 1's stored grounding status is never trusted.

| Rule | Finding type | Severity (provisional) | Summary |
|---|---|---|---|
| E01 | EVIDENCE_MISSING | HIGH | Empty evidence, sentinel (`(none)`, `n/a`, `-`, ...), missing page reference, missing/invalid offsets. |
| E02 | EVIDENCE_NOT_IN_SOURCE | HIGH | Re-checks page identity, page content hash, offsets and the exact substring against the stored page. |
| E03 | VALUE_NOT_SUPPORTED | HIGH | Value not found in the evidence at token boundaries (uncorrected facts only). |
| E04 | ASSERTION_MISMATCH | CRITICAL for ALLERGY, else HIGH | Negation polarity of value vs. evidence differs (English only). |
| E05 | CORRECTION_UNSUPPORTED | MEDIUM | A corrected value is re-checked against the original evidence. The correction is never auto-rejected. |
| E06 | EVIDENCE_AMBIGUOUS | MEDIUM | The exact quote occurs more than once on the page; all locations are preserved in `details.occurrences`. |
| E07 | WEAK_GROUNDING | LOW | Configurable indicators (see section 6). Never changes SupportState. |

E01 codes: `evidence_text_missing`, `page_reference_missing`, `offsets_missing`, `offsets_invalid`.
E02 codes: `page_not_found`, `page_hash_mismatch`, `offsets_out_of_range`, `offsets_do_not_match_text`, `text_not_on_page`.

Prerequisites shared by E03/E04/E05: evidence must exist and be located (otherwise NOT_ASSESSED with the reason) and the
page must be English-only (`ocrLanguages == "eng"`), otherwise NOT_ASSESSED `unsupported_language`.

### SupportState precedence
1. evidence NONE -> UNSUPPORTED
2. any E03/E04/E05 FINDING -> UNSUPPORTED
3. any E03/E04/E05 NOT_ASSESSED/missing, or no value check passed -> NOT_ASSESSED
4. E06 FINDING -> AMBIGUOUS
5. otherwise TEXTUALLY_SUPPORTED. (E07 never changes support.)

## 4. Matching and negation algorithms

### ValueMatcher (E03/E05)
Canonical form: NFKC, lower case, a space between digit and letter/`%`, `.` and `,` kept only between digits, `-` only
before a digit, `/` only between letters or digits, all other punctuation and whitespace runs collapsed to one space.
A match must start and end on a token boundary, so `500 mg` is **not** supported by `1500 mg`; `5 mg` not by `25 mg`;
`125 mg` not by `1250 mg`; `5` not by `0.5`. Fallback for quantities only: numeric `BigDecimal` equality with an
identical unit string (`0.50 mg` equals `0.5 mg`); units are never converted.
NOT_ASSESSED reasons: `value_empty`, `value_not_parseable`, `ambiguous_decimal_separator` (`1,5`), `unsupported_language`.

### NegationScope (E04), English only, NegEx-style
Pre-cues (`no, not, denies, without, never, negative for, free of, absence of, ...`) and post-cues (`negative, absent,
ruled out, not present`) negate the content tokens within a configurable window (default 6 tokens). Pseudo-negations
(`no change`, `not only`, ...) are ignored. Hard boundaries end scope: `. ; : ? !`, newline and the words `but, however,
although, though, except, yet, whereas`. A soft separator (comma, `and`, `or`) between cue and target makes the result
NOT_ASSESSED (`ambiguous_negation_scope`). The value's own polarity is compared with the evidence polarity:
`penicillin allergy` vs `No penicillin allergy` -> `polarity_mismatch`. Other NOT_ASSESSED reasons: `target_not_located`,
`no_content_tokens`, `mixed_polarity_occurrences`.

## 5. Run service

`VerificationRunService.run(caseId, trigger, requestedBy)`:
1. `recorder.start` (REQUIRES_NEW): insert a RUNNING run. `active_key` holds the case id while RUNNING and is NULL
   afterwards; a UNIQUE index on it is the single-flight guard (portable across MySQL and H2 because both allow many NULLs).
   A RUNNING run older than `app.verification.abandoned-run-minutes` (15) is marked FAILED ("abandoned") by the next start.
   If several requests race to recover the same abandoned run, the losers hit the version-checked update or a lock wait;
   `ObjectOptimisticLockingFailureException` / `PessimisticLockingFailureException` from this start step (only) is reported as
   `VerificationAlreadyRunningException`. Other database errors are not mapped.
2. `loader.load` reads facts and pages in one read-only transaction.
3. The rule set is evaluated (pure). States are derived.
4. `recorder.persistAndComplete` (one transaction): re-reads fact versions; any fact whose version changed is stored with
   `stale = true` and produces **no** finding; then results and findings are saved and the run becomes COMPLETED.
5. On any failure `recorder.fail` (REQUIRES_NEW) marks the run FAILED and a `VerificationFailedException(runId)` is thrown.
   Nothing else is stored for a failed run.

Reproducibility: `input_hash = sha256(caseId, fact ids + versions, page content hashes, rulesetVersion, configHash)`;
independent of list order. `config_hash` covers rule ids/versions and every threshold. The per-fact `input_hash` adds the
fact content hash.

The service writes only its own three tables. It never touches `clinical_fact`, `fact_revision` or any status.

## 6. Configuration (`app.verification.*`)

These are **uncalibrated research defaults, not clinical thresholds**. They are part of the config hash.

| Key | Default | Use |
|---|---|---|
| `abandoned-run-minutes` | 15 | recovery of dead RUNNING runs |
| `evidence.maxEvidenceLength` | 300 | Module 1 evidence length limit mirrored for E07 |
| `evidence.e07.nearLengthRatio` | 0.8 | `near_length_limit` indicator |
| `evidence.e07.minOcrConfidence` | 60.0 | `low_ocr_confidence` (null OCR -> `ocr_confidence_unknown`, never PASS) |
| `evidence.e07.minEvidenceLength` | 3 | `very_short_evidence` |
| `evidence.e04.negationWindowTokens` | 6 | negation scope window |
| `evidence.e06.maxReportedOccurrences` | 20 | cap on stored locations |
| sentinels | `(none),(null),(empty),(missing),null,n/a,-,--,---` | E01 |

E07 indicators: `low_ocr_confidence`, `normalized_grounding`, `near_length_limit`, `very_short_evidence`.

## 7. Database (`V2__verification_evidence.sql`, V1 untouched)

- `verification_run`: status CHECK, `active_key` UNIQUE + CHECK tying it to RUNNING, FKs to `patient_case`,
  `source_document`, `clinical_fact`, `version` (optimistic locking), ruleset/engine/config/input hashes.
- `verification_finding`: append-only per run, status OPEN, severity MEDIUM/HIGH/CRITICAL requires `review_required`
  (CHECK), immutable evidence snapshot (`evidence_document_id`, `evidence_page_no`, `evidence_text`, `evidence_start`,
  `evidence_end`, `evidence_page_hash`), JSON `explanation_params` / `details`,
  UNIQUE `(run_id, primary_fact_id, fingerprint)`, indexes on case/status, fact, fingerprint.
- `fact_verification_result`: UNIQUE `(run_id, fact_id)`, `fact_version`, `fact_content_hash`, `evidence_state`,
  `support_state`, `clinical_validation_state` CHECK = `NOT_ASSESSED`, `rule_outcomes`, `ruleset_version`, `input_hash`,
  `stale`, CHECK that TEXTUALLY_SUPPORTED requires EXISTS.

Deviations from the schema draft: no cross-run finding de-duplication and no finding-event table yet (deferred to 2E);
the unique key includes the run id.

## 8. API contracts

None. 2B is a service only: there is no controller, no endpoint and nothing patient-facing. The internal contracts are the
2A `ledger.api` read interfaces and `VerificationRunService.run`.

## 9. Security and privacy limitations

- Synthetic data only. Evidence text is stored in findings (an immutable snapshot) and is therefore as sensitive as the
  source documents; apply the same access controls when an API is added.
- No authentication or authorization yet (no endpoint). `requestedBy` is a caller-supplied label, not an identity.
- Verification results must not be shown to patients; nothing in 2B exposes them. Unverified facts remain subject to the
  Module 1 release rules.

## 10. Tests and results

New tests (all synthetic): `ValueMatcherTest`, `NegationScopeTest`, `EvidenceRulesTest` (substring traps, token boundaries,
negation, ambiguity, corrections, null/low OCR, non-English, unparseable values, determinism, Module 1 regression showing
`GroundingVerifier` GROUNDED for 500 mg vs 1500 mg, 250 vs 1250, 5 vs 25, and `No penicillin allergy`),
`InputHashingTest`, `EvidenceFixtureEvaluationTest` (2A fixtures vs oracles, B0 vs B2 tally),
`VerificationRunServiceIntegrationTest` (end-to-end persistence, single-flight with a concurrent request, failed-run
recovery, abandoned-run recovery, stale fact versions, duplicate-content facts, DB CHECKs, Module 1 data unchanged,
the fixtures read through the database) and the extended `VerificationArchitectureTest`.

Results: with `DB_URL` unset (H2 only) the backend suite ran 307 tests, 0 failures, 0 errors, 20 skipped (the MySQL classes), and the frontend 10 tests passed. Real-MySQL validation (MySQL 8.0.44, database `discharge_research_dev`, Flyway at V2) was run by the project owner: `MySqlLedgerTest` 2/2 and `MySqlVerificationRunServiceTest` 18/18 passed (reported to the assistant, not re-run by it). The MySQL classes are skipped unless `DB_URL` is set; credentials come only from `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`.

Research evaluation: `EvidenceFixtureEvaluationTest.compare` counts, per fact, TP/FP/FN/TN for B0 (Module 1 grounding
only) and B2 (2B). On the 7 hand-built cases B0 flags none of the 2 faulty facts and B2 flags both with no false alarm.
This is a regression/demonstration set, **not** an accuracy evaluation; no precision or recall may be quoted from it.
Rule-level outcomes are stored per fact so that later evaluation can compute rule-level rates.

## 11. Known limitations

- English only; any other `ocrLanguages` gives `NOT_ASSESSED(unsupported_language)`.
- No unit conversion (`0.5 g` is not `500 mg`); spaced ranges and a hyphen before a digit are canonicalised simply.
- `1,5` is ambiguous (decimal comma or list) and is NOT_ASSESSED.
- Negation: no double negation, no uncertainty/hedging, no scope beyond the documented cues and window.
- The page-hash check (E02) is meaningful only for evidence whose hash was captured when the fact was grounded.
- A page with `pageNo < 1` makes the run fail rather than be silently skipped.
- A short window exists between the version recheck and commit (and MySQL REPEATABLE READ takes its snapshot at the first read of that transaction); the stale flag narrows but cannot fully close it. Consumers must decide freshness by comparing a result's act_version with the live fact version and treat stale as informational.
- Findings are not de-duplicated across runs and have no lifecycle yet (2E).
- Severities and thresholds are provisional and uncalibrated.
- Only MySQL 8.0.44 (development database) was exercised; other MySQL versions and production configuration are untested.
