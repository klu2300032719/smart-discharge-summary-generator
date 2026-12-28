# Environment & configuration

No secrets live in the repository. The backend reads everything from environment
variables (defaults are in `discharge-backend/discharge-backend/src/main/resources/application.yml`).
A local, git-ignored `application.properties` may also override any value.

## Backend variables

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/discharge_research_dev?...` | MySQL JDBC URL. The ledger uses `discharge_research_dev`; the app refuses to run migrations against `discharge_db`. |
| `DB_USERNAME` | `discharge_dev` | MySQL user (restricted; never root) |
| `DB_PASSWORD` | *(empty)* | MySQL password |
| `GROQ_API_KEY` | *(empty)* | Groq (free tier) key for summary/medicines/chat. Without it, those calls return HTTP 503. |
| `GOOGLE_API_KEY` | *(empty)* | Optional. Google Translate + server TTS. Without it, non-English summaries return HTTP 503 and the UI falls back to browser speech. |
| `SERVER_PORT` | `2819` | Backend port (the frontend expects 2819) |
| `TESSDATA_PATH` | `C:/Program Files/Tesseract-OCR/tessdata` | Tesseract language data folder |
| `OCR_LANGUAGES` | `eng` | Tesseract languages, e.g. `eng+tel+hin`. Installed: eng tel hin tam kan mal pan urd. |
| `OCR_CLOUD` | `none` | `none` (local Tesseract) or `textract` (AWS) |
| `STORAGE_TYPE` | `local` | `local` or `s3` (AWS) |
| `STORAGE_LOCAL_DIR` | `./uploads` | Local upload folder |
| `S3_BUCKET` | *(empty)* | Required only if `STORAGE_TYPE=s3` |
| `TTS_POLLY_ENABLED` | `false` | Enable AWS Polly (English/Hindi) |
| `AWS_REGION` | `ap-south-1` | Polly region |
| `PDF_DIR` | *(working dir)* | Where generated PDFs are written |
| `DDL_AUTO` | `none` | Hibernate schema mode. The schema is managed only by Flyway migrations. |
| `LEDGER_PSEUDONYM_SECRET` | *(none, required, 16+ chars)* | Key for the HMAC that pseudonymises patient identifiers. The ledger API answers 503 without it. Keep it stable: changing it changes every pseudonym. |
| `ALLOW_EXTERNAL_LLM` | `false` | Master switch for sending page text to an external LLM (Groq). Even when true, only documents uploaded with `declaredSynthetic=true` are sent. **Synthetic data only.** |
| `GROQ_EXTRACTION_MODEL` | `llama-3.3-70b-versatile` | Groq model used for fact extraction (recorded on every run) |
| `SERVER_ADDRESS` | `127.0.0.1` | Bind address. Keep it on loopback. |
| `LOCAL_ONLY` | `true` | `/api/v2` rejects non-loopback callers |
| `DEV_ACTOR_HEADERS` | `true` | Accept `X-Actor-Id` / `X-Actor-Role` headers as a **development-only** stand-in for login (until Module 6). When false the ledger API is disabled (503). |

AWS credentials (only if you re-enable AWS) use the standard AWS provider chain
(`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, or a profile) - never put them in code.

## Frontend

`REACT_APP_API_BASE_URL` (default `http://localhost:2819`). See `discharge-frontend/discharge-ui/.env.example`.

## Run (PowerShell)

```powershell
# Backend
cd discharge-backend\discharge-backend
$env:DB_PASSWORD = "<your mysql password>"
$env:GROQ_API_KEY = "<your groq key>"      # optional but needed for AI features
.\mvnw.cmd spring-boot:run                  # or: mvn spring-boot:run

# Frontend (second terminal)
cd discharge-frontend\discharge-ui
npm install
npm start                                   # http://localhost:3000
```

## Tests

```powershell
cd discharge-backend\discharge-backend ; mvn test         # uses in-memory H2, no MySQL/AWS needed
cd discharge-frontend\discharge-ui     ; $env:CI="true"; npm test -- --watchAll=false
```
