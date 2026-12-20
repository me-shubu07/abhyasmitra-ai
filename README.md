# AbhyasMitra AI

**An AI study companion for Android that turns PDFs, DOCX files and photos of notes into structured study material — on-device or with an optional Flask + Gemini backend.**

![Kotlin](https://img.shields.io/badge/Kotlin-2.2.20-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![LiteRT-LM](https://img.shields.io/badge/LiteRT--LM-on--device%20LLM-34A853)
![Flask](https://img.shields.io/badge/Flask-3.1-000000?logo=flask&logoColor=white)
![Gemini API](https://img.shields.io/badge/Gemini-optional%20cloud%20AI-8E75B2?logo=googlegemini&logoColor=white)

---

## Overview

AbhyasMitra AI ("Study Companion") helps students revise faster. Pick a study document and the app generates:

- a **point-wise summary** (short, medium or detailed)
- **exam questions** with answers — important, 2-mark and 5-mark
- **multiple-choice questions** with explanations
- **revision material** — definitions, key points, short notes and quick-revision lines

Output can be generated in **English, Hindi or Marathi**, read aloud with Android Text-to-Speech, exported as a **PDF** and shared.

The app is **offline-first**. In the default **On-Device** mode, documents are processed entirely on the phone with a built-in deterministic Study Analyzer, and optionally with a downloaded quantized **LiteRT-LM** model for richer generative output. An optional **Flask backend** adds cloud **Gemini** AI (or local Hugging Face models), Tesseract OCR, translation and MP3 audio.

---

## Features

| Area | What it does |
| --- | --- |
| **Input formats** | PDF, DOCX, JPG, JPEG, PNG — up to 25 MB |
| **Processing modes** | **On-Device (Offline)** (default), **Auto (On-Device + Cloud)** and **Cloud Gemini (Backend)** |
| **On-device extraction** | PDFBox-Android for PDFs, a DOCX zip/XML parser, and ML Kit Text Recognition (Latin + Devanagari) for images and scanned pages |
| **Built-in Study Analyzer** | A deterministic, zero-network extractive generator (keyword/bigram scoring, sentence ranking, definition patterns, cloze answer spans). Works offline with **no model download** |
| **Optional on-device LLM** | LiteRT-LM `.litertlm` models downloaded in-app (resumable) or imported from storage, with GPU → CPU fallback and a single-session mutex |
| **On-device model tiers** | Qwen 2.5 1.5B Instruct Q8 (~1.6 GB, min 5.5 GB RAM, arm64-v8a) and Qwen 3 0.6B Compact (~614 MB, min 3.5 GB RAM, arm64-v8a). Device RAM, ABI and free storage are checked before download |
| **Result screen** | Tabs for Summary, Questions, MCQs and Revision; Listen / Stop (Text-to-Speech), copy, share, PDF export and (in backend mode) MP3 audio download |
| **Languages** | English, हिन्दी and मराठी for summaries, questions and revision material |
| **Library** | Local Room database for documents, results and job history; search in Documents; server history sync in backend modes |
| **Settings** | Processing mode, model management, capability report, optional backend URL with "Save & test", language, summary length, theme, local history clearing |
| **Optional backend** | Flask REST API with a job queue, Gemini or Hugging Face providers, Tesseract OCR, translation, gTTS audio, local JSON storage and an optional Firebase Firestore mirror |

---

## How it works

### Processing modes

1. **On-Device (Offline)** — default. The file is copied into app storage, text is extracted locally, and the study pack is generated on the phone.
   - If a compatible LiteRT-LM model is downloaded, the app runs multi-pass JSON-prompt generation over chunked text. If the model cannot run or returns unusable output, it falls back to the built-in Study Analyzer and records a warning.
   - If no model is downloaded (or the device is not arm64-v8a / lacks RAM), the built-in Study Analyzer produces the study pack offline.
   - The built-in analyzer keeps English text in English when Hindi/Marathi is requested; it adds a warning telling you to download an on-device model for translation.
2. **Auto (On-Device + Cloud)** — uses the on-device LLM if a compatible model is downloaded; otherwise tries the configured cloud backend, and falls back to offline on-device processing if the backend is unreachable.
3. **Cloud Gemini (Backend)** — uploads the document to your Flask server and polls the job until it completes. Supports OCR, Gemini or local Hugging Face models, translation, audio and history sync.

### Architecture

```text
┌──────────────────────────── Android app (Kotlin · Jetpack Compose · Material 3) ────────────────────────────┐
│                                                                                                             │
│  UI screens: Splash · Home · Upload · Processing · Result (Summary/Questions/MCQs/Revision)                 │
│              Documents · History · Settings                                                                 │
│                                                                                                             │
│  ViewModels ──► DefaultDocumentRepository ──► Room (documents + cached result JSON)                         │
│                        │                    └► DataStore (base URL, language, theme, mode, model tier, id) │
│                        │                                                                                    │
│        ┌───────────────┴────────────────┐                              ┌──────────────────────────────────┐ │
│        ▼                                ▼                              ▼                                  │ │
│  On-device pipeline              Retrofit / OkHttp ──────────►  Flask backend (optional, /api/v1)          │ │
│  LocalDocumentExtractor          local-host failover            routes → JobManager (ThreadPoolExecutor)   │ │
│   ├─ PDFBox-Android                                             Pipeline: Extractor → ModelRegistry →      │ │
│   ├─ DOCX zip/XML parser                                           text analysis → Translator → JobStore     │ │
│   └─ ML Kit OCR                                                 Storage: local JSON jobs + optional Firebase│ │
│  Study generation                                               AI: Gemini REST API or local Hugging Face   │ │
│   ├─ OnDeviceLlmEngine (LiteRT-LM, GPU→CPU)                     OCR: optional Tesseract · Audio: gTTS       │ │
│   ├─ OnDeviceStudyGenerator (JSON passes + extractive fallback)                                             │ │
│   └─ OnDeviceExtractiveStudyGenerator (fully offline)                                                       │ │
│                                                                                                             │ │
│  Output: TTS (Android TextToSpeech) · PDF export (Devanagari fonts) · share sheet · MP3 (backend only)      │ │
└─────────────────────────────────────────────────────────────────────────────────────────────────────────────┘
```

### On-device study generation

- **Chunking:** text is split into up to **5 sections** of about 2,000 characters. When a document is longer, a warning says the first sections were processed.
- **Passes:** chunk digests → structured Markdown summary + key concepts → exam questions → MCQs → revision notes, each requested as strict JSON and parsed defensively. If a small model fails to format questions, MCQs or revision notes, grounded extractive fallbacks are used and the result carries a warning.
- **Model runtime:** `OnDeviceLlmEngine` initializes LiteRT-LM on the GPU first and falls back to CPU, serializes sessions with a mutex, supports cancellation and uses a 2,048-token context with 750–850-token generation budgets per pass.
- **Translation on-device:** the downloaded model translates the summary, key points and quick-revision lines (Marathi quality from a small quantized model may be lower than cloud translation).

### Backend pipeline

1. **Extraction** — PyMuPDF first with a pypdf fallback for PDFs, python-docx for DOCX, optional Tesseract (`eng+hin+mar`, 200 DPI by default) for images and scanned PDF pages.
2. **Generation** — `ABHYAS_AI_PROVIDER=gemini` uses the Gemini `generateContent` REST API with `x-goog-api-key`, retries, a primary + fallback model chain, an in-process response cache and structured 5-section summary validation (with one repair attempt). `ABHYAS_AI_PROVIDER=local` uses Hugging Face `distilbart-cnn-12-6` for summaries and `t5-small-qg-hl` for questions on CPU.
3. **Grounded text analysis** — key concepts, definitions, key points, short notes, quick revision and MCQs are extractive and built from the document's own sentences by deterministic code.
4. **Translation** — Gemini first (when configured), then `deep-translator` (Google with MyMemory fallback) with retry/backoff. If translation fails, the English material is kept and an explicit warning is returned — nothing is presented as translated when it is not.
5. **Audio** — gTTS MP3 of the summary (Indian English accent for `en`), chunked and cached on disk by SHA-256 of the text.
6. **Storage** — a thread-safe local JSON job store (`backend/data/jobs`) is the source of truth. Uploads are deleted after processing unless `ABHYAS_KEEP_UPLOADS=true`. An optional Firebase Firestore mirror syncs job metadata across devices using your own service account; failures fall back to local storage with a warning.

---

## Tech stack

**Android app**

| Component | Version |
| --- | --- |
| Language / build | Kotlin 2.2.20, AGP 9.5.3, Gradle 9.6.0, KSP 2.3.6, JDK 17 |
| SDK | compileSdk / targetSdk 36, minSdk 26 (Android 8.0+) |
| UI | Jetpack Compose BOM 2025.09.00, Material 3, Navigation Compose 2.9.8, Splashscreen 1.2.0 |
| Local data | Room 2.8.5, DataStore Preferences 1.3.0 |
| Networking | Retrofit 3.0.0, OkHttp 4.12.0, Gson 2.11.0 |
| On-device AI | LiteRT-LM Android 0.16.1, ML Kit text-recognition + text-recognition-devanagari 16.0.1, PDFBox-Android 2.0.27.0 |
| Async | Kotlin Coroutines 1.10.2 |
| Tests | JUnit 4.13.2, kotlinx-coroutines-test 1.10.2 |

**Backend**

| Component | Version |
| --- | --- |
| Web | Flask 3.1.2, flask-cors 6.0.2, gunicorn 23.0.0 |
| Documents | PyMuPDF 1.28.2, pypdf 6.21.4, python-docx 1.2.0, Pillow 12.0.0, pytesseract 0.3.13 |
| AI / services | Gemini REST API (`requests`), optional Hugging Face (`torch 2.14.1`, `transformers 4.57.6`, `sentencepiece 0.2.3`), deep-translator 1.11.4, gTTS 2.5.4 |
| Storage | JSON job store, optional firebase-admin 7.8.0 |
| Config / tests | python-dotenv 1.1.1, pytest 7.1.2 |

---

## Project structure

```text
abhyasmitra-ai/
├── README.md                  ← this file
├── GUIDE.md                   ← simple guide to running the project
├── SETUP-ON-NEW-PC.txt        ← step-by-step Windows setup
├── START.bat                  ← Windows: start backend + build/install/launch app
├── .gitignore
├── android/                   ← open THIS folder in Android Studio
│   ├── app/src/main/java/com/abhyasmitra/ai/
│   │   ├── data/              ← local (Room, extract, LLM), remote (Retrofit), prefs, repository
│   │   ├── domain/            ← models, validators, JSON parser, capability evaluator
│   │   ├── ui/                ← screens, navigation, theme, components
│   │   └── util/              ← PDF export, TTS, sharing, formatting
│   ├── app/src/test/          ← JVM unit tests
│   └── app/build.gradle.kts   ← dependencies, LAN IP detection, backend start task
└── backend/
    ├── app/                   ← Flask app factory, routes, config, errors
    │   ├── services/          ← extractor, model_registry, pipeline, text_analysis, translator, audio, job_manager
    │   └── storage/           ← JobStore, FirebaseMirror
    ├── tests/                 ← pytest suite (54 tests, offline fakes)
    ├── scripts/               ← check_gemini_key.py, smoke_ai.py
    ├── .env.example           ← configuration template (no real keys)
    ├── requirements.txt       ← core backend dependencies
    ├── requirements-ml.txt    ← optional local Hugging Face runtime
    ├── run.py / wsgi.py       ← dev server / gunicorn entry points
    ├── start_backend.bat      ← Windows one-click backend setup
    ├── ensure_backend.ps1     ← health check, adb reverse, LAN URL helper
    └── render.yaml            ← Render blueprint (optional deployment)
```

---

## Getting started

### Option A — Android app only (On-Device mode, no backend)

1. Install [Android Studio](https://developer.android.com/studio) (latest stable; includes JDK 17 and the Android SDK).
2. Open the **`android/`** folder in Android Studio and let Gradle sync (it downloads SDK Platform 36, Gradle 9.6 and dependencies).
3. Run ▶ on an emulator or a physical phone (Android 8.0+).
4. Pick a PDF, DOCX or image, choose language/summary length, and tap **Process On Device**.

The app works immediately with the built-in Study Analyzer. To enable generative on-device AI, open **Settings → On-Device AI**, review the capability report, download a compatible LiteRT-LM model over Wi-Fi (or import a `.litertlm` file) and keep it in app-private storage.

> On Windows, the `assembleDebug` / `installDebug` Gradle tasks also try to start the backend automatically via `backend/ensure_backend.ps1` (and set up `adb reverse` for USB phones). If the backend is not set up, the build still succeeds and the app simply runs in On-Device mode.

### Option B — Optional Flask backend (Cloud Gemini or local ML)

Prerequisites: **Python 3.10 or 3.11 (64-bit)**. For OCR on images/scanned PDFs, install [Tesseract OCR](https://github.com/UB-Mannheim/tesseract/wiki) with `eng`, `hin` and `mar` language data.

```powershell
cd backend
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt

# create your local config (never commit backend/.env)
Copy-Item .env.example .env
```

Choose an AI provider in `backend/.env`:

- **Gemini (default in `.env.example`)**: set `ABHYAS_AI_PROVIDER=gemini` and paste a key from [Google AI Studio](https://aistudio.google.com) into `GEMINI_API_KEY`. Optionally run `python scripts/check_gemini_key.py` to verify the key and model access.
- **Local Hugging Face models**: set `ABHYAS_AI_PROVIDER=local`, install the heavier runtime with `pip install -r requirements-ml.txt`, and keep `ABHYAS_SUMMARIZATION_MODEL` / `ABHYAS_QUESTION_MODEL` as configured. Models download on first use into `backend/models`. `python scripts/smoke_ai.py` runs a real-model smoke test.

Start the server:

```powershell
python run.py
# or on Windows: double-click backend\start_backend.bat
```

Check `http://127.0.0.1:5000/api/v1/health` — a healthy response contains `"status": "ok"`.

Then in the app: **Settings → Processing mode → Cloud Gemini (Backend)**, and under **Optional cloud backend** enter the server address:

| Where the app runs | Server address |
| --- | --- |
| Android Emulator | `http://10.0.2.2:5000/` (default) |
| USB phone (`adb reverse tcp:5000 tcp:5000`) | `http://127.0.0.1:5000/` |
| Phone on the same Wi-Fi | `http://<PC-LAN-IP>:5000/` |

Tap **Save & test** to call `/api/v1/health`. At build time you can override the default backend URL with `-PabhyasBaseUrl=https://your-service.onrender.com/` (for example `gradlew.bat :app:assembleDebug -PabhyasBaseUrl=https://your-service.onrender.com/`). Debug builds permit cleartext `http://` for local development via `android/app/src/debug/res/xml/network_security_config.xml`; use HTTPS for a deployed backend.

### Option C — Windows one-click (`START.bat`)

`START.bat` starts the backend through `backend/ensure_backend.ps1`, launches the first available Android emulator if no device is connected, builds the debug APK, installs it and opens the app. See [`GUIDE.md`](GUIDE.md) and [`SETUP-ON-NEW-PC.txt`](SETUP-ON-NEW-PC.txt) for details and troubleshooting.

### Deploying the backend (optional)

`backend/render.yaml` is a [Render](https://render.com) blueprint: Python 3.10, `pip install -r requirements.txt`, gunicorn with one worker and a 180 s timeout, health check at `/api/v1/health`, and `GEMINI_API_KEY` / Firebase credentials marked `sync: false` so you enter them in the Render dashboard. Local JSON storage is ephemeral on free instances — configure Firebase or a persistent disk if you need history to survive restarts.

---

## Configuration reference (`backend/.env`)

Every setting has a default in `backend/app/config.py`; `.env.example` documents the common ones.

| Variable | Default | Purpose |
| --- | --- | --- |
| `ABHYAS_HOST` / `ABHYAS_PORT` | `0.0.0.0` / `5000` | Dev server bind address (used by `run.py`) |
| `ABHYAS_AI_PROVIDER` | `local` in code, `gemini` in `.env.example` | `gemini` or `local` |
| `GEMINI_API_KEY` | empty | Gemini API key — server-side only, never shipped in the app |
| `ABHYAS_GEMINI_MODEL` | `gemini-3-flash-preview` | Primary Gemini model |
| `ABHYAS_GEMINI_FALLBACK_MODELS` | comma-separated chain | Models tried when the primary is retired, overloaded or out of quota |
| `ABHYAS_SUMMARIZATION_MODEL` / `ABHYAS_QUESTION_MODEL` | `sshleifer/distilbart-cnn-12-6` / `valhalla/t5-small-qg-hl` | Local Hugging Face checkpoints |
| `ABHYAS_MAX_UPLOAD_MB` | `25` | Upload size limit |
| `ABHYAS_DATA_DIR` | `./data` | Jobs, uploads and audio cache directory |
| `ABHYAS_KEEP_UPLOADS` | `false` | Keep uploaded files after processing |
| `ABHYAS_JOB_WORKERS` | `2` | Background worker threads |
| `ABHYAS_OCR_LANGUAGES` / `ABHYAS_OCR_DPI` | `eng+hin+mar` / `200` | Tesseract OCR settings |
| `ABHYAS_TESSERACT_CMD` / `ABHYAS_TESSDATA_DIR` | empty | Optional explicit Tesseract binary / tessdata paths |
| `ABHYAS_TRANSLATION_ENABLED` / `ABHYAS_AUDIO_ENABLED` | `true` | Toggle translation and gTTS audio |
| `ABHYAS_FIREBASE_CREDENTIALS` / `ABHYAS_FIREBASE_PROJECT_ID` / `ABHYAS_FIREBASE_COLLECTION` | empty / empty / `abhyas_jobs` | Optional Firestore mirror (path to service-account JSON) |
| `ABHYAS_CORS_ORIGINS` | `*` | Allowed origins for `/api/*` |
| `ABHYAS_SECRET_KEY` | dev placeholder | Replace in production |
| `ABHYAS_DEBUG` / `ABHYAS_LOG_LEVEL` | `false` / `INFO` | Dev server debug flag / logging level |

---

## Backend API

Base path: `/api/v1`. Errors use the envelope `{"error": {"code": "...", "message": "..."}}`.

| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/health` | Status, AI provider/model info, OCR, translation, audio, storage mode and warnings |
| `GET` | `/` | API name, version and endpoint list |
| `POST` | `/jobs` | Multipart upload (`file`, `language`, `summary_length`, `generate_questions`, `generate_mcqs`, `client_id`). Returns `202` with `job_id` |
| `GET` | `/jobs/<job_id>` | Job status payload (progress, stage, warnings, error) |
| `GET` | `/jobs/<job_id>/result` | Completed study pack; `409` while not ready / failed / cancelled |
| `POST` | `/jobs/<job_id>/cancel` | Request cancellation of a job |
| `POST` | `/jobs/<job_id>/translate` | Re-translate a completed result; JSON body `{"language": "hi"}` |
| `GET` | `/history?client_id=...` | Device-scoped job history (also accepts the `X-Client-Id` header) |
| `DELETE` | `/history/<job_id>?client_id=...` | Delete a history record owned by that `client_id` |
| `POST` | `/audio` | MP3 for `{"text": "..."}` or a completed job (`{"job_id": "...", "language": "hi"}`) |

Example:

```bash
curl -X POST http://127.0.0.1:5000/api/v1/jobs \
  -F "file=@notes.pdf" -F "language=en" -F "summary_length=medium" \
  -F "generate_questions=true" -F "generate_mcqs=true" -F "client_id=demo-device"

curl http://127.0.0.1:5000/api/v1/jobs/<job_id>
curl http://127.0.0.1:5000/api/v1/jobs/<job_id>/result
```

The Android client generates one anonymous UUID per install and sends it as `client_id`; the backend uses it only to scope history and delete requests.

---

## Tests

**Backend** (no models are downloaded; `tests/conftest.py` provides deterministic fakes):

```powershell
cd backend
python -m pip install -r requirements.txt
python -m pytest
```

54 test functions across `test_health.py`, `test_jobs.py`, `test_extraction_and_analysis.py`, `test_gemini_provider.py`, `test_gemini_translation.py` and `test_translation_audio.py` cover the HTTP API, job lifecycle and cancellation, PDF/DOCX extraction, text analysis, Gemini request/fallback handling, translation fallbacks and audio.

**Android** (JVM unit tests — no device needed):

```powershell
cd android
.\gradlew.bat testDebugUnitTest
```

36 tests across 8 test classes cover DOCX extraction, the offline extractive generator, URL normalization/validation, DTO mapping, device capability rules, file validation, text processing and summary Markdown parsing.

---

## Privacy and limitations

- **No accounts or analytics.** The app does not create an account or send analytics. On-Device mode keeps documents and generated study packs on the phone.
- **Cloud mode sends your document to the server you configure.** With `ABHYAS_AI_PROVIDER=gemini`, the backend forwards document text to the Google Gemini API. Translation (Gemini or Google/MyMemory via `deep-translator`) and gTTS audio also use internet services. Gemini keys live only in the backend environment, never in the Android app.
- **The backend has no user authentication.** History is scoped only by the anonymous `client_id`; the default CORS policy is `*` and the default `ABHYAS_SECRET_KEY` is a development placeholder. Put it behind HTTPS and authentication before exposing it publicly.
- **Cleartext HTTP is debug-only** in the Android manifest/network security config. The release build type is not configured for distribution (unsigned, no shrinking).
- **AI output can be wrong.** Summaries, questions and MCQs are generated or extracted automatically — always verify with your textbook.
- **OCR depends on available engines.** On-device OCR uses ML Kit; backend OCR requires the Tesseract binary with the needed language data. Without them, images and scanned PDFs cannot be read.
- **On-device LLM limits.** LiteRT-LM models require arm64-v8a and sufficient RAM/free storage; long documents are processed from their first 5 sections; small quantized models can be less accurate, especially for Marathi translation. The built-in extractive analyzer is deterministic and grounded in the document but produces simpler material than a large language model.
- **Screenshots:** none are included yet — add real device captures before using this README in a portfolio.

---

## Possible next steps

- Add backend authentication and per-user rate limiting for public deployments.
- Add instrumented UI tests and screenshot tests.
- Stream on-device generation tokens to the UI and support more on-device model tiers.
- Expand export options (DOCX / Anki flashcards) and spaced-repetition revision.

---

## Author

**Shubham R. Jadhav** — AI & ML student · Python & Android developer

- GitHub: [@me-shubu07](https://github.com/me-shubu07)
- LinkedIn: [Shubham Jadhav](https://www.linkedin.com/in/shubham-jadhav-a82088356)

## License

No license file has been added yet. Until one is chosen, the source is shared for viewing and evaluation; please open an issue if you would like to use it.
