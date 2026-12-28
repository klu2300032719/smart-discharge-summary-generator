# Module 1 - Clinical Fact Ledger

Research prototype. **Synthetic data only.** Nothing here is clinically validated, and no
accuracy claim is made. AI confidence is stored but is never treated as verification.

## What it does

```
document (PDF/image) --> OCR per page --> extractor (LLM) proposes facts --> grounding check
      --> facts stored UNVERIFIED (or FLAGGED) --> clinician approves / rejects / corrects
      --> ApprovedFactsProvider (the only read path for downstream modules)
```

Every fact keeps: document id, page number, the exact OCR evidence text and offsets, OCR confidence,
the extractor's own confidence, the original extracted value (never overwritten), the current value,
and an append-only, hash-chained revision log.

## Architecture (`com.example.discharge.ledger`)

| Package | Role |
|---|---|
| `domain` | JPA entities and enums (`ClinicalFact`, `FactRevision`, ...) |
| `repository` | Spring Data repositories (only `ledger.service` may use the fact repositories - ArchUnit enforced) |
| `ocr` | PDFBox text layer / 300 DPI rendering + Tess4J OCR, line-level confidence |
| `extraction` | `FactExtractor` interface, `LlmClient`, Groq implementation, strict JSON-schema parser |
| `service` | cases, documents, extraction, grounding, facts, conflicts, revisions, approved-facts provider |
| `api` | `ApprovedFactsProvider` + `ApprovedFact` - the only ledger types code outside the ledger may use |
| `security` | dev actor guard, loopback-only filter |
| `web` | REST controllers, DTOs, error handler (`/api/v2/**`) |
| `config` | Flyway migration guard (refuses `discharge_db`) |

The existing `/generate` workflow and all legacy endpoints are unchanged.

### Safety rules and where they are enforced

| Rule | Enforcement |
|---|---|
| Every extracted fact starts UNVERIFIED | `FactLedgerWriter.add` (single write path) |
| Original value/evidence/grounding are permanent | `updatable=false` columns; `current_value` is the only value that changes |
| Evidence quote must exist in the OCR text, and contain the value | `GroundingVerifier`; failures -> FLAGGED, never dropped or "fixed" |
| Missing stays missing (incl. allergies) | schema allows null/empty; parser creates no fact; prompt forbids guessing |
| AI answers validated against schema `ledger-extraction/1.0` | `ExtractionResponseParser` (strict: no trailing text, no duplicate keys, no extra properties, page must match); one repair retry, then FAILED with no partial facts |
| External LLM only for synthetic data | `ALLOW_EXTERNAL_LLM` flag **and** document `declaredSynthetic=true` **and** `GROQ_API_KEY` |
| Append-only, no hard delete | `@Immutable` revisions, SHA-256 hash chain, no DELETE endpoint (405) |
| Optimistic locking | `expectedVersion` in every review request (409 `VERSION_CONFLICT`), `@Version` as backstop |
| Only CLINICIAN approves/rejects/corrects/reopens/adds | `ActorGuard` (401 unauthenticated, 403 wrong role; `SYSTEM` cannot be claimed) |
| Conflicts are flagged, never auto-resolved | `ConflictService`; approval blocked (`CONFLICT_OPEN`) until a human rejects/corrects the other side |
| Only approved, non-conflicting facts leave the ledger | `LedgerApprovedFactsProvider`; `LedgerArchitectureTest` |
| Localhost only | `server.address=127.0.0.1` + `LocalOnlyFilter` |

## Tables (Flyway `V1__ledger_baseline.sql`)

```
patient_case 1---* source_document 1---* document_page
      |                  |
      |                  +---* extraction_run 1---* clinical_fact 1---* fact_revision
      +--------------------------*clinical_fact (case_id)
patient_record  (legacy table, unchanged shape; created only if missing)
```

* `patient_case` - pseudonym (HMAC-SHA256, identifier never stored), language, status.
* `source_document` - sha256 (unique per case), storage uri, OCR engine/languages/status/error, `declared_synthetic`.
* `document_page` - immutable OCR text per page, mean confidence, per-line confidence spans.
* `extraction_run` - extractor, model, prompt version, schema version, raw response, status, counts, timings, requester, error.
* `clinical_fact` - see above; `status` in UNVERIFIED/FLAGGED/APPROVED/REJECTED; `conflict_group_id`; `version`.
* `fact_revision` - actor, role, reason, old/new value and status, timestamp, `prev_hash`, `hash`.

## APIs (all under `/api/v2`, headers `X-Actor-Id`, `X-Actor-Role` = CLINICIAN | OPERATOR | VIEWER)

| Method & path | Roles | Purpose |
|---|---|---|
| `POST /cases` | OPERATOR, CLINICIAN | create case (pseudonymised) |
| `GET /cases`, `GET /cases/{id}` | all | read |
| `POST /cases/{caseId}/documents` (multipart) | OPERATOR, CLINICIAN | register + OCR a document |
| `GET /cases/{caseId}/documents`, `GET /documents/{id}`, `GET /documents/{id}/pages/{n}`, `POST /documents/{id}/ocr` | see code | read pages / retry failed OCR |
| `POST /cases/{caseId}/documents/{docId}/extract` | OPERATOR, CLINICIAN | run the extractor (201 completed, 502 failed) |
| `GET /cases/{caseId}/extraction-runs` | all | run metadata |
| `GET /cases/{caseId}/facts?status=&factType=&documentId=` | all | list facts |
| `GET /facts/{id}` | all | fact + revisions + `revisionChainValid` |
| `POST /cases/{caseId}/facts` | CLINICIAN | add a fact the extractor missed (still grounded, starts UNVERIFIED) |
| `POST /facts/{id}/approve` `/reject` `/reopen` `/correct` | CLINICIAN | review |

### Examples (synthetic; ids, offsets and timings are illustrative)

```powershell
$h = @{ "X-Actor-Id" = "dr.test"; "X-Actor-Role" = "CLINICIAN" }
$b = "http://127.0.0.1:2819/api/v2"

# 1. case
Invoke-RestMethod -Method Post -Uri "$b/cases" -Headers $h -ContentType application/json `
  -Body '{"patientIdentifier":"SYNTH-0001","language":"en"}'
# -> { "caseId":"3f1c...", "pseudonymId":"9a7e...", "language":"en", "status":"OPEN", ... }

# 2. document (declaredSynthetic=true is required before any external LLM may see it)
curl.exe -X POST "$b/cases/<caseId>/documents" -H "X-Actor-Id: dr.test" -H "X-Actor-Role: CLINICIAN" `
  -F "file=@synthetic_rx.pdf" -F "documentType=PRESCRIPTION" -F "declaredSynthetic=true"
# -> { "documentId":"...", "ocrStatus":"COMPLETED", "pageCount":1, "ocrEngine":"pdfbox-text", ... }

# 3. extract
Invoke-RestMethod -Method Post -Uri "$b/cases/<caseId>/documents/<docId>/extract" -Headers $h
# -> { "id":"...", "status":"COMPLETED", "extractor":"groq-llm", "model":"llama-3.3-70b-versatile",
#      "promptVersion":"extract-v1", "schemaVersion":"ledger-extraction/1.0",
#      "factsCreated":4, "factsFlagged":1, "durationMs":2310, ... }

# 4. one fact
Invoke-RestMethod -Uri "$b/facts/<factId>" -Headers $h
# -> { "fact": { "factType":"DOSE", "extractedValue":"500 mg", "currentValue":"500 mg", "corrected":false,
#        "documentId":"...", "pageNo":1, "evidenceText":"Tab Paracetamol 500 mg",
#        "evidenceStart":17, "evidenceEnd":39, "ocrConfidence":null, "extractorConfidence":0.95,
#        "groundingStatus":"GROUNDED", "status":"UNVERIFIED", "conflictGroupId":null, "version":0, ... },
#      "revisions":[ {"revisionNo":1,"action":"EXTRACTED","newStatus":"UNVERIFIED","actorId":"system",...} ],
#      "revisionChainValid": true }

# 5. approve (expectedVersion = the version you last read)
Invoke-RestMethod -Method Post -Uri "$b/facts/<factId>/approve" -Headers $h -ContentType application/json `
  -Body '{"expectedVersion":0,"reason":"checked against the paper original"}'

# 6. correct (reason required; fact returns to UNVERIFIED; extractedValue is preserved)
Invoke-RestMethod -Method Post -Uri "$b/facts/<factId>/correct" -Headers $h -ContentType application/json `
  -Body '{"expectedVersion":1,"newValue":"250 mg","reason":"OCR misread the digit"}'
```

Errors are JSON `{ "error": "<CODE>", "message": "..." }`: `UNAUTHORIZED` (401), `FORBIDDEN` (403),
`NOT_FOUND`, `BAD_REQUEST`, `VERSION_CONFLICT` / `INVALID_TRANSITION` / `CONFLICT_OPEN` / `ALREADY_EXTRACTED` /
`OCR_NOT_COMPLETED` (409), `AUTH_NOT_CONFIGURED` (503).

## Commands

```powershell
# one-time: dev database (prompts for passwords itself; root password is never passed to this tooling)
.\scripts\db\create-dev-db.ps1

# environment for the dev database (your own PowerShell session)
$env:DB_URL  = "jdbc:mysql://localhost:3306/discharge_research_dev?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true"
$env:DB_USERNAME = "discharge_dev";  $env:DB_PASSWORD = "<dev password>"
$env:LEDGER_PSEUDONYM_SECRET = "<random 32+ chars>"
# only for extraction with Groq, and only with synthetic documents:
$env:ALLOW_EXTERNAL_LLM = "true";  $env:GROQ_API_KEY = "<key>"

cd discharge-backend\discharge-backend
mvn test                                  # whole suite on in-memory H2 (no MySQL, no network)
mvn test "-Dtest=MySqlLedgerTest"         # real Flyway migration + workflow on discharge_research_dev (needs DB_* above)
mvn spring-boot:run                       # migrates discharge_research_dev, listens on 127.0.0.1:2819
```

## Known limitations

* `X-Actor-*` headers are **not authentication**; they only make role rules testable until Module 6. Never expose the service.
* The same clinician can correct and approve a fact (no four-eyes rule yet).
* Evidence confidence is per OCR *line*, not per word; text-layer PDF pages have no OCR confidence (null).
* Evidence matching handles whitespace/case differences only; Unicode normalisation variants (NFC/NFD) of Indic text are not reconciled yet, so such facts are FLAGGED rather than matched.
* Grounding is mechanical (quote exists, value is in quote). It cannot tell whether the value is clinically right or whether the OCR was right.
* Conflict detection covers only single-valued medication fields (dose, frequency, duration, route) for the same normalised medication name. Other contradictions (e.g. a diagnosis vs. an instruction, or allergy vs. a prescribed drug) are not detected yet. A fact corrected into a conflict is FLAGGED, not UNVERIFIED.
* The `factsFlagged` count on a run counts grounding failures only; conflict flags are visible on the facts.
* Append-only revisions are enforced by the application and a hash chain (tampering is detectable, not prevented); there are no DB triggers.
* OCR text and file names are stored unencrypted; file names can contain personal data.
* One Groq request per page; extraction quality is unmeasured. Evaluation (Module 7) comes later.
* Pre-existing issues deliberately left for later phases: chatbot "latest record" privacy, Indic PDF shaping, `cleanMarkdown` stripping `+`, Google dependency for translation.
