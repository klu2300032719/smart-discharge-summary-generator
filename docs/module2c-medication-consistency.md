# Module 2C - Medication consistency rules (M01-M07, M09)

Status: implemented, uncommitted. M08 (UNEXTRACTED_CANDIDATE) is deferred entirely. Ruleset version `verification-2C.1`
(E01-E07 from Module 2B are unchanged and run in the same engine).

A medication finding means "two recorded values differ or need review". It never means a value is clinically right or
wrong. `ClinicalValidationState` stays `NOT_ASSESSED`. A PASS means "this rule found no discrepancy", nothing more.

## Architecture

- `rules/medication/` - pure, deterministic rules (no Spring, clock, randomness, I/O; enforced by `VerificationArchitectureTest`).
  - Normalizers: `MedicationQuantityParser`, `MedicationUnitNormalizer`, `NormalizedQuantity`, `MedicationFrequencyNormalizer`,
    `MedicationDurationNormalizer`, `MedicationRouteNormalizer`. Anything not understood is `NOT_ASSESSED` with a reason.
  - `MedicationEntry` / `MedicationEntryAssembler`: one entry = facts sharing a `groupId`.
  - `MedicationView` + `MedicationRules`: the rules. `MedicationRuleConfig`: M07 required fields.
- `rules/VerificationRuleSets.combined(...)`: E01-E07 + M rules, one `RuleSet`, one config hash.
- Persistence: no migration. The comparison fact id is in `verification_finding.comparison_fact_id`; the comparison
  evidence snapshot and both facts' E support states are stored in the existing `details` JSON.

## Rules

| Rule | FindingType | Severity | Review | Meaning |
|---|---|---|---|---|
| M01 | MEDICATION_NAME_VARIANT | INFO | no | Same normalized name (NFKC, case, whitespace), written differently. No brand/generic or spelling equivalence. |
| M02 | DOSE_MISMATCH | HIGH | yes | Same medication, exactly comparable doses that differ. |
| M03 | FREQUENCY_MISMATCH | MEDIUM | yes | Different administrations per period. Timing is not compared (q8h vs tid may differ in timing). |
| M04 | DURATION_MISMATCH | MEDIUM | yes | Different exact durations (hours/days/weeks). Months/years are never compared with fixed days. |
| M05 | UNIT_ISSUE | INFO | no | Exactly equal doses written in different units (e.g. 500 mg and 0.5 g). |
| M06 | ROUTE_MISMATCH | HIGH | yes | Different recognized routes. |
| M07 | INCOMPLETE_MEDICATION_ENTRY | LOW | yes | Required attribute missing, or any attribute duplicated; also medication facts with no group id. Nothing is corrected. |
| M09 | DUPLICATE_ENTRY | LOW | yes | Entries with equal attributes. A review candidate only; repetition may be intentional. |

Severities are provisional research values, not clinical judgments.

## Semantics

- REJECTED facts are excluded from all comparisons (outcome `NOT_APPLICABLE / fact_rejected`); they are not changed.
- Medication rules compare the recorded (`currentValue`) values independent of E-rule support. Both facts' evidence and
  support states are written to finding details (`primary.supportState`, `comparison.supportState`, ...). A value that is
  not `TEXTUALLY_SUPPORTED` is never presented as verified evidence.
- Entries are compared only within the same normalized name; each unordered pair once. The primary fact belongs to the lower
  `groupId`, which says nothing about chronology (`chronology=not_inferred`).
- Every rule yields exactly one outcome per fact. Per entry, pair outcomes aggregate as FINDING > NOT_ASSESSED > PASS > NOT_APPLICABLE.
- NOT_ASSESSED reasons include `unsupported_conversion`, `calendar_unit_ambiguous`, `prn_vs_scheduled`, `rate_unspecified`,
  `group_id_missing`, `name_missing/duplicate/empty`, and the normalizer reasons (ranges, fractions, unknown units/routes, ...).
- Facts with no `groupId` cannot be placed in an entry; they are never matched by guessing (M07 reports each one).
- M07 default required fields: MEDICATION_NAME, DOSE (`app.verification.medication.m07.requiredFields`). Uncalibrated;
  chosen because several synthetic fixtures contain only name and dose. Changing it changes the config hash.

## Staleness (dependency-aware)

Every finding declares ALL facts it was computed from (`RawFinding.dependencyFactIds`, plus its primary and comparison fact).
The recorder checks each of them against its current version when the run is saved:

| Finding | Dependency facts |
|---|---|
| M01-M06 | the name facts of both entries (they decide the pairing) and the compared attribute facts of both entries |
| M09 | every fact of both entries (the decision rests on all of their attributes) |
| M07 (incomplete entry) | every fact of the entry (missing/duplicate attributes are judged from all of them) |
| M07 (no group id) | the fact itself |
| E01-E07 | the primary fact only (unchanged) |

If ANY dependency changed during the run, the finding is not persisted and the results of every fact it depends on are marked
stale (`fact_verification_result.stale`, counted in the run's `facts_stale`). Unrelated findings of the same run are still
persisted. The stored finding lists its dependencies in `details.dependsOnFactIds`. The dependency set does not change a
finding's fingerprint. No migration is involved.

**Stale results must be re-run before they are treated as current.** A stale flag means "computed from outdated input".

### Case-level fact-set guard

The snapshot records a fingerprint of the case's fact set (hash of the sorted fact ids, all statuses). Before saving, the recorder re-reads the case's facts in a NEW transaction (`VerificationSnapshotLoader.currentFacts`, REQUIRES_NEW) so that on MySQL REPEATABLE READ it gets a fresh snapshot rather than the work transaction's older one. If a fact was added or removed, nothing is persisted: `FactSetChangedException` is thrown, the run is marked FAILED with that message (the existing failure lifecycle, active key released) and the caller receives `VerificationFailedException`. The run must simply be repeated. The same fresh read feeds the per-finding dependency check. No migration.

Remaining limitations:
- The guard is a check immediately before the write, not a lock: a fact committed in the instant between that read and the commit is not detected, and the next run will see it.
- PASS and NOT_ASSESSED outcomes are snapshot-time statements. They are not individually marked stale when a fact they compared
  changes (only findings and the facts they depend on are). A PASS means "no discrepancy found in this run's snapshot".
- Dependencies are deliberately broad for M07 and M09, so an unrelated edit inside the same entry can discard a finding. That is
  the conservative direction: the next run recomputes it.

## Tests

### Default / H2 run (executed in this development session)

Java 21, Maven offline, no `DB_URL` configured:
- Backend full suite: 692 tests, 0 failures, 0 errors, 29 skipped. The 29 skipped tests belong to the MySQL test classes, which are
  skipped when `DB_URL` is not configured.
- `VerificationRunServiceIntegrationTest` (H2): 25 tests, all passing. This includes the added-fact, removed-fact and
  unchanged-fact-set regression tests, the medication persistence and comparison-evidence tests, and the comparison-fact,
  name-fact, sibling-fact and attribute-fact staleness tests.
- Module 2C unit tests, in `com.example.discharge.ledger.verification.medication`:
  `MedicationQuantityAndUnitTest` (109), `MedicationFrequencyNormalizerTest` (116),
  `MedicationDurationAndRouteNormalizerTest` (104), `MedicationEntryAssemblerTest` (13), `MedicationRulesTest` (25).

### Frontend

Previous result: 10 tests passed. No frontend files were changed in Module 2C, so the frontend tests were not re-run during this phase.

### Real MySQL (results supplied by the project owner from the actual Maven output; not independently re-run by the session that edited this document)

- Command: `mvn -o test "-Dtest=MySql*"`; run date 2026-12-31.
- Environment: MySQL 8.0.44, Java 21.0.9, isolation level REPEATABLE_READ.
- `MySqlLedgerTest`: 2 passed. `MySqlVerificationRunServiceTest`: 27 passed (the 25 inherited integration tests plus 2 MySQL-only tests).
  Total: 29 tests, 0 failures, 0 errors, 0 skipped.
- Flyway validated the existing two migrations; the schema remained at V2 (no new migration).
- `MySqlVerificationRunServiceTest` extends `VerificationRunServiceIntegrationTest`, so each of its 25 tests runs against both H2 and MySQL.

### Coverage: MySQL versus H2-only versus untested

| Scenario | H2 | MySQL |
|---|---|---|
| Medication finding persistence (M02, M05 through the synthetic fixtures) | yes | yes (inherited) |
| Comparison evidence frozen in `details`; primary / comparison support states | yes | yes (inherited) |
| Stale comparison fact; outdated finding not persisted | yes | yes (inherited) |
| Stale name fact (M02), sibling fact (M07), attribute fact (M09); `dependsOnFactIds` | yes | yes (inherited) |
| Fact added / removed during a run fails the run, nothing persisted; unchanged fact set completes | yes | yes (inherited) |
| M07 and M09 findings persisted (in the dependency tests, for the unaffected entries) | yes | yes (inherited) |
| M01, M03, M04, M06 findings persisted to a database | no | no (covered in memory by `MedicationRulesTest` only) |
| Concurrent stale races, and a fact committed between the final fresh read and the commit | no | no |

"Inherited" means the MySQL class re-runs the H2 test body unchanged against MySQL. Passing these tests shows that the
implemented behaviour held in those synthetic scenarios; it does not show clinical accuracy or clinical safety.
## Research contribution and boundaries

2C adds deterministic, explainable, text-level consistency screening of medication entries on top of an evidence ledger: each
finding names the compared recorded values, both source evidence snapshots, the textual support state of each value, and every
fact it depends on, and findings based on outdated input are never stored. It does NOT establish clinical accuracy, clinical
safety or clinical validation: a PASS means "no discrepancy found by this rule", a finding means "review this", severities
are provisional and uncalibrated, and `ClinicalValidationState` stays NOT_ASSESSED. It does not know drugs, brands, strengths or
chronology, and it never corrects or approves a fact.

## Other limitations

- Free-text values only; no drug identity, strength/unit split, or synonyms. Forms like "1 tab" or "5 mg/5 mL" are NOT_ASSESSED.
- M07 default required fields (name, dose) are an uncalibrated research choice. M07 reports each medication fact that has no group id.
- No chronology, no clinical reasoning, no external knowledge. M08 is not implemented.