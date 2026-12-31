# Module 2A progress handoff

Written at the moment work was paused. It describes the real repository state; nothing here claims more than was verified.

## 1. Project objective and research contribution

Project: **Smart Discharge Summary Generator**, a research prototype (React 19 frontend, Spring Boot 4.0.2 / Java backend, MySQL).
Research framework: **Provenance-Aware Clinical Semantic Consistency Verification and Multilingual Patient Assistance**.

Seven planned modules: (1) Clinical Fact Ledger, (2) Medication Discrepancy / Fact Verification, (3) Multilingual Semantic Consistency, (4) Cross-Modal Consistency, (5) Source-Grounded Chatbot, (6) Clinician Dashboard, (7) Audit and Evaluation.

Module 2 research contribution (candidate novelty, needs prior-art review; not legal advice):
- A **read-only verification layer that structurally cannot mutate clinical facts** (enforced by ArchUnit).
- Explicit separation of three levels: **L1 evidence exists**, **L2 evidence textually supports the value**, **L3 clinical correctness independently established**. Automated text verification can never reach L3, so `ClinicalValidationState` has only `NOT_ASSESSED`.
- Token-boundary- and assertion(negation)-aware support checking against offset-anchored OCR spans (fixes Module 1 weaknesses F1/F2 *in Module 2 only*).
- Findings whose identity is a content fingerprint, so a dismissal never carries over to changed facts; hash-chained finding history; release hold for patient-facing output.
- Standing rules: never invent medical information; synthetic data only; no paid APIs; no credentials in code; never auto-resolve conflicts; never auto-approve facts; preserve Module 1 approval and revision rules; one module/phase at a time with tests; wait for approval before the next phase.

## 2. Module 1 (complete, merged)

Merged into `main` as PR #1 (merge commit `45f67e2`). Package `com.example.discharge.ledger`:
- Flyway `V1__ledger_baseline.sql`: `patient_case`, `source_document`, `document_page`, `extraction_run`, `clinical_fact`, `fact_revision` (+ legacy `patient_record`). Dev DB `discharge_research_dev`; legacy `discharge_db` is never touched (migration guard).
- Facts start UNVERIFIED; statuses UNVERIFIED/FLAGGED/APPROVED/REJECTED; append-only hash-chained `fact_revision`; optimistic locking (`expectedVersion` + `@Version`); only CLINICIAN may approve/reject/correct/reopen (dev `X-Actor-Id`/`X-Actor-Role` headers, localhost only).
- `GroundingVerifier`, `ConflictService` (sole owner of conflict-driven status changes), `ApprovedFactsProvider` (only APPROVED and no conflict).
- Tests: H2 suite plus env-gated `MySqlLedgerTest` (passed on the user's real MySQL). Last Module 1 state: 119 backend tests (2 skipped without `DB_URL`), 10 frontend tests, all green. Architecture tests in `LedgerArchitectureTest` (6).
- Known Module 1 weaknesses, deliberately **left unchanged** as baseline: F1 substring match without token boundaries (`500 mg` "supported" by `1500 mg`); F2 negation ignored; F3 corrected value not re-grounded; F4 first-occurrence offsets when evidence repeats; F5 conflicts compared as compact strings (`0.5 g` vs `500 mg`, `BD` vs `twice daily` flagged); F6 conflict flags reuse `FLAGGED` revision action.

## 3. Module 2A objectives and approved design

Approved design is the Module 2 technical design given earlier in the chat (rule catalogue E01-E07, M01-M09, S01-S05; finding lifecycle; V2 table design; phases 2A-2F, EVAL, optional 2G). **2A scope: contracts, test harness, architecture rules, synthetic fixtures, DB design draft only.** No rules, no migration, no APIs, no Module 1 behaviour change.

Decisions applied (from the user's 2A instructions):
1. Approval must eventually be blocked while active HIGH/CRITICAL findings exist (not implemented now).
2. Module 1 `ConflictService` remains sole owner of fact-status changes.
3. Non-English facts are `NOT_ASSESSED` until language-specific rules exist.
4. No external drug terminology or synonym database.
5. Severity is provisional until reviewed by a qualified clinician; it means review priority, not clinical danger.
6. Do not infer document chronology from upload order.
7. Leave weaknesses F1-F6 unchanged.
8. Medication differences are never automatically classified as clinically dangerous.
9. Finding dismissal needs reason, actor, timestamp.
10. Automated verification never modifies or approves facts.

## 4. Implementation progress (actual state)

Branch `module2-verification`, HEAD `45f67e2` (no Module 2 commit yet). **All Module 2A work is uncommitted and untracked** (nothing modified in existing files, `git diff` is empty).

Legend: DONE = written and test-verified; WRITTEN = file exists but not yet compiled/run; PENDING.

| Item | Status |
|---|---|
| Baseline before changes: branch ok, tree clean, merge `45f67e2` present, 119 tests passed | DONE |
| A. Domain contracts (enums + records) | DONE (compiles, 16 tests) |
| B. Rule engine contracts | DONE (compiles, 8 tests) |
| C. `ledger.api` contract interfaces | DONE |
| D. Package structure (only needed packages) | DONE: `domain`, `rules` created. `repository`, `service`, `web`, `rules.evidence/medication/semantic/parsing` deliberately not created (no classes yet) |
| E. ArchUnit restrictions | DONE (14 tests; mutation-checked, see below) |
| F. Synthetic evaluation harness: generator, IO, tests, schema, docs | WRITTEN, **never compiled or run** |
| F. Committed fixtures `tools/verification-eval/cases/seed-20260101/` | **PENDING** (directory does not exist yet) |
| G. DB design draft document | **PENDING** (not started) |
| Final full backend + frontend regression, git diff review, commit | **PENDING** |

## 5. Files created (all untracked; none modified)

Main code, `discharge-backend/discharge-backend/src/main/java/com/example/discharge/ledger/`:

`api/` (read contracts; snapshots live here so `verification` depends on `api`, never on Module 1 internals)
- `ContentHashes.java` deterministic SHA-256 helper
- `EvidenceSnapshot.java`, `FactSnapshot.java` (content hash excludes status/version), `SourcePageSnapshot.java` (hash integrity, `englishOnly()` is the only language gate; no date or order field)
- `FactSnapshotReader.java`, `SourcePageReader.java`, `ApprovalGate.java` (+`Decision`), `ReleaseHoldPolicy.java`: **contracts only, no implementations, not called anywhere**

`verification/domain/` (plain Java, no Spring/JPA; not entities, since no migration exists)
- Enums: `VerificationScope`, `VerificationRunStatus`, `VerificationTriggerType`, `FindingType`, `FindingSeverity` (`requiresReview` >= MEDIUM, `holdsRelease` >= HIGH), `FindingStatus` (transition table, `active()`), `FindingAction`, `EvidenceState`, `SupportState`, `ClinicalValidationState` (only `NOT_ASSESSED`), `RuleOutcomeStatus`
- Records: `RuleOutcome`, `VerificationRun`, `VerificationFinding`, `FindingEvent` (clinician-only human actions, reasons required, legal transitions, microsecond timestamps, hash verified), `FactVerificationResult`

`verification/rules/` (no Spring/DB/clock/random)
- `VerificationRule`, `RuleContext`, `RuleSet`, `RuleResult`, `RuleSetResult`, `RawFinding` (severity >= MEDIUM forces `reviewRequired`; `fingerprint()` independent of status/version), `RuleExecutionException`

Tests, `discharge-backend/discharge-backend/src/test/java/com/example/discharge/`:
- `architecture/VerificationArchitectureTest.java` (14 rules)
- `ledger/verification/VerificationFixtures.java`, `DomainContractsTest.java` (16), `RuleSetTest.java` (8)
- `ledger/verification/eval/EvalCase.java`, `SyntheticCaseGenerator.java`, `EvalCaseIO.java`, `Baselines.java`, `SyntheticCaseGeneratorTest.java` **(WRITTEN, never compiled)**

Repo-root tooling:
- `tools/verification-eval/README.md`, `docs/case-format.md`, `schema/verification-case.schema.json`

## 6. Tests

Executed and passing (run: `mvn -o test "-Dtest=VerificationArchitectureTest,DomainContractsTest,RuleSetTest,LedgerArchitectureTest"`):
- `LedgerArchitectureTest` 6, `VerificationArchitectureTest` 14, `DomainContractsTest` 16, `RuleSetTest` 8 = **44 run, 0 failures, 0 errors, 0 skipped**.
- Baseline before changes: full backend `119 run, 0 failures, 0 errors, 2 skipped` (the 2 are `MySqlLedgerTest`, skipped because `DB_URL` is not set in my shell).
- ArchUnit mutation check done: temporary violating classes (touching `ClinicalFactRepository`/`ConflictService`, `Instant.now()`, Spring in `rules`) made 5 rules fail as intended. They were deleted afterwards (verified no stale `TmpViolation*.class` in `target/classes`).

NOT yet run (remaining):
- `SyntheticCaseGeneratorTest` (about 12 tests: determinism, fixtures equal generator, index hashes, schema validation, synthetic-only safeguards, no dates, offsets, manifest consistency, baseline claims F1/F2/F5 recomputed from Module 1 classes). First run must use `"-Dverification.eval.write=true"` to create fixtures, then run again without it.
- Full backend suite, frontend suite (last known: 2 suites / 10 tests passing).

Interrupted operation: the last shell command (writing `SyntheticCaseGeneratorTest.java`, then running Maven with the write flag) reported "Aborted". The test file was written (verified present), but its Maven run did not complete and produced no fixtures. No Maven/Java process from this chat is running now.

Not changed: no migration created or executed, no DB connection made, no Module 1 file touched, nothing committed or pushed.

## 7. Git state at pause

- Branch `module2-verification`; latest commit `45f67e2` (Merge PR #1, Module 1 Ledger). Also existing: `main`, `module1-ledger`, `phase0-stabilization`, tag `phase0-baseline` (all preserved).
- Working tree: no modified tracked files, `git diff --stat` empty; only untracked Module 2A files listed above (directories `ledger/api` additions, `ledger/verification/`, `tools/verification-eval/`, new test files).
- This handoff file itself is also untracked.

## 8. Remaining Module 2A tasks, in order

1. Compile and run `mvn -o test "-Dtest=SyntheticCaseGeneratorTest" "-Dverification.eval.write=true"`; fix compile/test problems in the harness only (known risk areas: `EvalCaseIO` Jackson 3 API `SerializationFeature.INDENT_OUTPUT`, record serialization order, `index.json` structure; generator's `build()` expects `expected.module1Baseline()` non-null). Check the generated JSON visually.
2. Run it again **without** the write flag; confirm determinism and fixture equality. Confirm fixtures are LF-normalised and the `seed-20260101` directory holds 7 case files plus `index.json`. Confirm the baseline test really shows F1/F2/F5 (`GROUNDED` for the trap and negation-dropped cases).
3. Create `docs/module2-verification-v2-schema-draft.md`: design of `verification_run`, `verification_finding`, `finding_event`, `fact_verification_result` (columns, FKs to V1 tables, indexes, unique `fingerprint`/`active_key` single-flight trick for MySQL, hash chain, lifecycle). Documentation only: **no `V2__verification.sql`**.
4. Run the full backend suite (`mvn -o test`) and frontend (`$env:CI="true"; npm test -- --watchAll=false`); report exact counts (expected backend: 119 plus all new tests, 2 skipped).
5. Confirm no migration file exists under `src/main/resources/db/migration` other than `V1__ledger_baseline.sql`; confirm Module 1 files are unmodified (`git diff` empty for tracked files).
6. Review the complete diff, then commit on `module2-verification`: `Module 2A: add verification contracts and synthetic test harness`. Do not push or merge.
7. Final report (files, contracts, architecture rules, fixtures, test counts, commit hash, git status, confirmations, open decisions) and **stop**.

## 9. Mandatory restrictions and architectural decisions

- Implement **2A only**. Do not begin 2B (evidence rules). No detection rules, no APIs, no migrations, no Flyway run, no MySQL connection.
- Do not modify Module 1 behaviour: do not change `FactService`, `LedgerApprovedFactsProvider`, `ConflictService`, `GroundingVerifier`. The four `ledger.api` interfaces stay contracts with no implementation and no callers (an ArchUnit test, `phase2aContractsHaveNoImplementationsYet`, guards this and must be updated deliberately in a later phase).
- Verification code may read Module 1 only through `ledger.api`; it may not depend on `ClinicalFactRepository`, `FactRevisionRepository`, `FactService`, `FactLedgerWriter`, `ConflictService`, JPA entities, or ledger `service/web/repository/...` packages.
- Rules package: pure, no Spring/JPA/JDBC, no clock, random or UUID generation, no file/network access.
- Synthetic data only; every fixture page carries `SYNTHETIC TEST DOCUMENT - NOT A REAL PATIENT`; no dates or ordering in fixtures.
- Do not delete/reset/stash anything; do not push; do not merge; do not touch `main`, other branches or tags.
- Never request the MySQL root password; never touch the legacy `discharge_db`.
- Do not weaken or skip tests to make them pass.
- Open decisions still for the user (from the design): approval-gate policy details, who reviews the severity table, document chronology field in Module 1, whether to fix F1-F6 later, source of any drug synonym list.

## 10. Exact next action for the new chat

Run `mvn -o test "-Dtest=SyntheticCaseGeneratorTest" "-Dverification.eval.write=true"` from `discharge-backend/discharge-backend` (use `*>` redirection to a temp file and read the summary), fix any compile or test failure in the eval harness only, then continue with section 8 step 2.

---

## Ready-to-copy continuation prompt for a new Cursor chat

```
We are continuing **Module 2A - Contracts and Test Harness** of the Smart Discharge Summary Generator research project (Provenance-Aware Clinical Semantic Consistency Verification Framework). Branch: `module2-verification`. Repo: C:\Users\Test123\Desktop\CAPSTONE\smart-discharge-summary-generator (backend in discharge-backend\discharge-backend, Windows PowerShell, Java 21, Maven offline with `mvn -o`).

STEP 0 - Read `docs/module2a-progress-handoff.md` completely before doing anything. It is the source of truth for the plan, decisions and restrictions.

STEP 1 - Inspect the ACTUAL state; do not trust the document blindly:
- `git branch --show-current`, `git status`, `git diff --stat`, `git log -5 --oneline` (expect branch module2-verification, HEAD 45f67e2, no modified tracked files, many untracked Module 2A files).
- List untracked files and confirm they match the handoff. Confirm no V2 migration exists and Module 1 files are unmodified.

STEP 2 - Continue from the exact stopping point and avoid duplicating completed work. Completed and verified: domain contracts, rule engine contracts, ledger.api interfaces, ArchUnit rules (44 tests passing across LedgerArchitectureTest, VerificationArchitectureTest, DomainContractsTest, RuleSetTest). Written but never compiled or run: the synthetic eval harness (SyntheticCaseGenerator, EvalCase, EvalCaseIO, Baselines, SyntheticCaseGeneratorTest, tools/verification-eval/*). Pending: committed fixtures under tools/verification-eval/cases/seed-20260101/, the DB design draft document (docs only, NO V2__verification.sql), final full regression, diff review and commit.

Follow handoff section 8 in order:
1. Run `mvn -o test "-Dtest=SyntheticCaseGeneratorTest" "-Dverification.eval.write=true"`, fix harness problems only, inspect generated fixtures.
2. Re-run without the write flag; confirm determinism, fixture equality, schema validation and that the Module 1 baseline claims (F1, F2, F5) are verified.
3. Write docs/module2-verification-v2-schema-draft.md (documentation only).
4. Run the full backend suite and the frontend suite; report exact counts.
5. Confirm no migration was created/executed and no Module 1 behaviour changed.
6. Review the complete git diff, then commit on module2-verification with message "Module 2A: add verification contracts and synthetic test harness". Do NOT push, merge, or touch main.

Rules: implement Module 2A ONLY. No detection rules, no APIs, no migrations, no database connection, no Module 1 changes, no weakening of tests, no real patient data, no deleting/reset/stash of work. Apply the ten approved decisions listed in the handoff (approval gating deferred, ConflictService stays sole status owner, non-English = NOT_ASSESSED, no drug terminology, severity provisional, no chronology inference, F1-F6 untouched, differences not labelled dangerous, dismissal needs reason/actor/time, verification never modifies or approves facts).

Final report must include: files created/modified, domain contracts, architecture restrictions, fixtures, exact test counts, commit hash, git status, confirmations (Module 1 unchanged, no migration, no rules), and open decisions. Then STOP and wait for explicit approval before Module 2B.
```
