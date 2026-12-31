# Synthetic case format 1.0

One JSON file per case. Validated by `schema/verification-case.schema.json`.

```jsonc
{
  "formatVersion": "1.0",
  "caseId": "SYNTH-<seed>-<scenario>",
  "seed": 20260101,
  "synthetic": true,                      // always true
  "category": "CLEAN | CORRUPTED | NEGATIVE_CONTROL",
  "scenario": "substring-trap-dose",
  "description": "human readable",
  "documents": [ { "documentId": "d1", "documentType": "PRESCRIPTION",
                   "language": "eng",     // Tesseract code(s); anything but "eng" must be NOT_ASSESSED
                   "pages": [ { "pageNo": 1, "text": "SYNTHETIC TEST DOCUMENT - ...\n..." } ] } ],
  "facts":     [ { "key": "dose", "factType": "DOSE", "groupKey": "g1",
                   "extractedValue": "500 mg", "currentValue": "500 mg",
                   "status": "UNVERIFIED", "origin": "EXTRACTED",
                   "documentId": "d1", "pageNo": 1,
                   "evidenceText": "Tab Paracetamol 1500 mg",
                   "evidenceStart": 17, "evidenceEnd": 40 } ],   // offsets into the page text
  "expected":  { ...manifest... }
}
```

Documents carry no date and no upload order: chronology is unknown and must not be inferred.

## Manifest (`expected`)

| Field | Meaning |
|---|---|
| `severityProvisional` | always `true` until a qualified clinician reviews the severity table |
| `findings[]` | findings a correct engine must report: `ruleId` (design ids E/M/S), `findingType`, `severity`, `primaryFactKey`, `comparisonFactKey`, `reviewRequired` |
| `mustNotReport[]` | false-positive traps: a `findingType` that must not be reported for the listed fact keys, with the reason |
| `factStates[]` | expected `evidenceState` and `supportState` per fact (`clinicalValidationState` is always `NOT_ASSESSED`, so it is not listed) |
| `module1Baseline` | what unchanged Module 1 does with the case: the `GroundingVerifier` status per fact and whether `ConflictService` would flag the dose pair. A test recomputes these, so the baseline claims are checked, not asserted. |
| `notes` | context for reviewers |

How the engine will be scored (Phase EVAL): a reported finding matches an expected one when `findingType`
and the fact keys agree; anything reported that is in `mustNotReport` counts as a false positive; extra
findings on `CLEAN` and `NEGATIVE_CONTROL` cases count towards the false-positive rate.

## Initial scenarios (seed 20260101)

| Scenario | Category | What it exercises | Expected |
|---|---|---|---|
| `clean-medication` | CLEAN | fully supported medication entry | no findings |
| `substring-trap-dose` | CORRUPTED | `500 mg` extracted from evidence `1500 mg` (Module 1 weakness F1) | E03 `VALUE_NOT_SUPPORTED` |
| `equivalent-units` | NEGATIVE_CONTROL | `0.5 g` vs `500 mg` (Module 1 weakness F5) | no `DOSE_MISMATCH`; M05 `UNIT_ISSUE` INFO |
| `negation-dropped` | CORRUPTED | value `penicillin allergy`, evidence `No penicillin allergy` (weakness F2) | E04 `ASSERTION_MISMATCH` |
| `negation-conflict` | CORRUPTED | one document affirms, another denies the allergy | S01 `NEGATION_CONFLICT`; no `ASSERTION_MISMATCH` |
| `conflicting-doses` | CORRUPTED | same medication, two different doses on two pages | M02 `DOSE_MISMATCH` |
| `non-english-not-assessed` | NEGATIVE_CONTROL | Hindi-script text | `NOT_ASSESSED`, no findings |

The drug names, allergens and numbers are picked from small fixed lists by the seeded generator. They are
text fixtures only and carry no clinical meaning.