# Verification evaluation harness (Module 2)

Synthetic, seeded, reproducible test material for the Clinical Fact Verification Engine.

**Everything here is synthetic.** Every page carries the banner `SYNTHETIC TEST DOCUMENT - NOT A REAL PATIENT`.
Never add real patient documents, names, identifiers or any text copied from real records. The expected
findings are the research oracle for future detection rules; they are not clinical statements, and the
severities are provisional until a qualified clinician has reviewed them.

Status: Phase 2A. The cases exist, but **no detection rule is implemented yet**, so nothing here measures
the engine. The generator and its tests only guarantee that the fixtures are reproducible, well formed and
consistent with what Module 1 does today (the baseline).

## Layout

| Path | Content |
|---|---|
| `docs/case-format.md` | Case and manifest format, scenario catalogue |
| `schema/verification-case.schema.json` | JSON Schema (draft 2020-12) every case must satisfy |
| `cases/seed-20260101/*.json` | Committed fixtures generated with seed `20260101` |
| `cases/seed-20260101/index.json` | Index with a SHA-256 per case file |

The generator lives with the backend tests so it can use the Module 1 baseline classes:
`discharge-backend/discharge-backend/src/test/java/com/example/discharge/ledger/verification/eval/`.

## Commands

```powershell
cd discharge-backend\discharge-backend

# verify generator determinism, schema, consistency and that committed fixtures equal the generator output
mvn test "-Dtest=SyntheticCaseGeneratorTest"

# regenerate the committed fixtures (only when the generator or format intentionally changes)
mvn test "-Dtest=SyntheticCaseGeneratorTest" "-Dverification.eval.write=true"
```

Changing the generator without regenerating the fixtures makes the test fail on purpose: fixtures are part
of the research record and a change must be visible in review.