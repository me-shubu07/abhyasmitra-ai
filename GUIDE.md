# AbhyasMitra AI — Simple Project Guide

## 1. What is inside this folder?

```text
abhyasmitra-ai/
├── README.md               ← full project overview, API reference and setup
├── GUIDE.md                ← this simple guide
├── SETUP-ON-NEW-PC.txt     ← step-by-step setup on a new Windows PC
├── START.bat               ← double-click to start the server + Android app together
├── android/                ← the Android app (open THIS folder in Android Studio)
└── backend/                ← the Python Flask AI server (optional)
```

### Inside `backend/` (only the important files)

| File / Folder | What it does |
|---|---|
| `start_backend.bat` | Double-click if you want to start **only** the server |
| `run.py` | Starts the Flask server on port `5000` (loads `backend/.env` automatically) |
| `.env.example` | Template for your settings — copy it to `.env` and add your key |
| `app/` | Server code (PDF/DOCX reading, Gemini AI, translation, audio) |
| `data/` | Saved jobs and generated MP3 audio (created automatically at runtime) |
| `.venv/` | Python environment with installed packages (created on first run) |

### Inside `android/` (only the important files)

| File / Folder | What it does |
|---|---|
| `app/src/main/java/com/abhyasmitra/ai/` | All Kotlin screens (`ui/`), local + remote data (`data/`), models (`domain/`), helpers (`util/`) |
| `app/src/test/` | JVM unit tests |
| `app/build.gradle.kts` | Android build config (on Windows, it can start the backend automatically when you click Run) |

---

## 2. How to run the project

The app works **without any server** in its default **On-Device (Offline)** mode. Choose whichever method you prefer:

### Option A — Android Studio (Recommended)
1. Open **Android Studio** → **File → Open** → select the **`android`** folder in this project.
2. Pick your emulator or plugged-in phone at the top.
3. Click **Run ▶**.
4. On Windows, before installing the app, Gradle runs `ensureBackendServer` and `setupAdbReverse`:
   - If the server is not already running, a minimized window titled **"AbhyasMitra Backend Server"** opens and starts Flask on `http://127.0.0.1:5000` (first run sets up `.venv` and asks you to add your `GEMINI_API_KEY`).
   - If the backend is not set up, the Android build still succeeds and the app runs offline in On-Device mode.
   - Then the Android app installs and opens on your device.

### Option B — One-Click Double-Click (`START.bat`, Windows)
1. Double-click **`START.bat`** in the project root.
2. It automatically:
   - Starts the Flask backend server in a separate window (if not already running).
   - Launches your Android emulator (if no phone/emulator is connected yet).
   - Builds, installs, and opens **AbhyasMitra AI** on the screen.

### Option C — Android app only (no backend)
1. Open the `android` folder in Android Studio and click **Run ▶** on any non-Windows machine, or skip the backend setup on Windows.
2. In the app, keep the processing mode as **On-Device (Offline)**.
3. Optionally open **Settings → On-Device AI** to download a LiteRT-LM model (Qwen 2.5 1.5B or Qwen 3 0.6B) for generative offline AI. Without a model, the built-in Study Analyzer still produces summaries, questions, MCQs and revision notes.

---

## 3. How to check if the server is ON

Open any browser on your laptop and go to:

```text
http://127.0.0.1:5000/api/v1/health
```

If you see `"status": "ok"`, your backend server is running and ready.

---

## 4. Using a real phone instead of the Emulator

- **On the Emulator:** Connects automatically via `http://10.0.2.2:5000/`.
- **On a Physical Phone (Wi‑Fi — works with or without the USB cable):**
  1. Connect the phone and laptop to the **same Wi‑Fi network** (or the phone's hotspot).
  2. Plug the phone in with **USB debugging** on and click **Run ▶** (or `START.bat`) **once**. The build bakes the laptop's current Wi‑Fi address (for example `http://192.168.1.25:5000/`) into the app, and the app uses that address on a real phone.
  3. You can now **unplug the USB cable** — the app keeps talking to the server over Wi‑Fi. If the Wi‑Fi address fails, the app automatically retries the USB tunnel (`127.0.0.1`) and emulator alias (`10.0.2.2`).
- **If the app cannot connect over Wi‑Fi:**
  1. On the laptop run `ipconfig` and find the **IPv4 Address** of the Wi‑Fi adapter.
  2. In the app go to **Settings → Optional cloud backend**, enter `http://<PC-IP>:5000/`, and tap **Save & test**.
  3. Make sure Windows Firewall allows `backend\.venv\Scripts\python.exe` on TCP port `5000`.
  4. If the laptop's Wi‑Fi IP changes (new network, router reboot), repeat step 2 or rebuild the app.
- **On a Physical Phone (USB cable only):** The startup script also maps port `5000` over USB (`adb reverse tcp:5000 tcp:5000`) as a backup, so the app still works if Wi‑Fi is unavailable.

---

## 5. Quick troubleshooting

| Problem | Fix |
|---|---|
| App says "Cannot connect to backend" | Check if the **"AbhyasMitra Backend Server"** window is open, or double-click `backend\start_backend.bat`. In On-Device mode, no backend is needed. |
| Gemini AI error / 401 | Open `backend\.env` and check that `GEMINI_API_KEY` is valid. Test it with `backend\.venv\Scripts\python.exe backend\scripts\check_gemini_key.py`. |
| Need to stop the server | Close the **"AbhyasMitra Backend Server"** window (or press `Ctrl + C` inside it). |
| On-device model download fails | Check Wi‑Fi, retry the download (it resumes), or use **Import .litertlm** in Settings after copying a model file to the phone. |
| More help | See `SETUP-ON-NEW-PC.txt` or the full `README.md`. |
