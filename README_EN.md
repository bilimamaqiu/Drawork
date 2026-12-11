<div align="center">
  <img src="app/app/src/main/res/drawable-xxxhdpi/brand.png" width="116" height="116" alt="Drawork Logo" />
  <h1>Drawork</h1>
  <p><strong>On-Device Mobile AI Agent & Execution Kernel in Your Pocket</strong></p>
  <p>
    <a href="README.md">简体中文</a> ·
    <a href="README_EN.md">English</a> ·
    <a href="https://github.com/bilimamaqiu/Drawork/releases/latest">Download Latest APK</a> ·
    <a href="THIRD_PARTY_NOTICES.md">Third-Party Notices</a>
  </p>
  <p>
    <code>Android 8.0+ (arm64-v8a + x86_64)</code> · <code>Apache-2.0</code> · <code>On-Device Kernel + BYOK</code> · <code>52 Local Tools</code> · <code>/multi Parallel Models</code>
  </p>
</div>

---

**Drawork** is an open-source Android AI workstation where **both the AI Agent and the full Execution Kernel run natively on your phone**.

Most mobile AI apps are just thin chat UIs talking to remote cloud agent servers—without an external backend, they cannot run code, touch files, or execute real multi-step workflows. **Drawork flips that model completely: the entire ReAct decision loop, parallel tool orchestrator, named subagents, risk-gated permission engine, per-turn rollback checkpoints, and native CPython 3.13 / Node.js v26 / JGit runtimes live and execute directly inside your Android device.** Connect your own LLM API keys (or your local Ollama instance) and turn your phone into a self-reliant autonomous workspace.

> **Try It Now**: Grab `*-universal-debug.apk` from [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) to install immediately on `arm64-v8a` phones or `x86_64` emulators—no account or sign-in required.

---

## Why Users Love Drawork

### 1. True On-Device Agent + On-Device Kernel — Not a Thin Cloud Wrapper
- **Full Mobile Agent Kernel (`AgentHarness` + `AgentLoop` + `GlobalKernelConfig`)**: Multi-turn reasoning, parallel tool calling, context compaction, automatic stream-stall recovery, and persistent global execution directives (`Magazine` / `Engineering` / `Report` presets + custom directives) execute purely on-device in Kotlin.
- **Safety Gates & One-Tap Undo (`TurnCheckpointStore` + `AccessTier`)**: File I/O, web fetching, shell commands, and UI automation are governed by explicit local approval tiers. Every AI turn snapshots modified workspace files before touching them—**if an edit goes wrong, roll back the entire turn in a single tap**.
- **Concurrent Named Subagents (`subagent_start`)**: For multi-angle research, multi-file audits, or parallel coding tasks, Drawork's mobile kernel spawns independent named subagents in parallel and streams their live steps before synthesizing the final answer.

### 2. Real Native Compute Runtimes Inside Your Phone
- **Embedded CPython 3.13 (`libpython3.13.so` + `stdlib.zip`)**: Stop trusting LLM mental math. When auditing spreadsheets, CSVs, financial totals, or complex JSON payloads, Drawork executes real Python 3.13 code locally (with bundled OpenSSL, SQLite3, zlib, lzma, bz2, and ctypes extensions).
- **Embedded Node.js v26 (`javet-node-android`)**: In-process V8 + libnode JavaScript execution paired with a sandboxed pure-JS npm package installer (`drawork-install.js`) featuring `SHA-512` integrity checks and strict lifecycle-script isolation.
- **Eclipse JGit**: Per-session Git repositories with live working-tree status, unified diffs, commits, branch creation, and log history right inside the app.
- **Dual 64-bit Architecture Support (`arm64-v8a` + `x86_64`)**: Ships full native libraries for both real ARM64 devices and x86_64 Android emulators / WSA.

### 3. `/multi` Side-by-Side Model Comparison
- Want to compare coding reliability, reasoning depth, or prose quality across providers? Type `/multi` or tap the composer's **`⚡多模型` (Multi)** pill and pick 2+ configured models (e.g., `DeepSeek` + `Claude` + `GPT` + local `Ollama`).
- Drawork's mobile kernel streams all selected models concurrently inside a single turn so you can compare results side-by-side in real time.

### 4. 100% Bring Your Own Key (BYOK) & Local Privacy
- **3 Native Protocols**: `OpenAI Chat Completions`, `OpenAI Responses`, and `Anthropic Messages`.
- **Presets & Custom Gateways**: Ready for OpenAI, Anthropic, DeepSeek, Google Gemini, Ollama, LM Studio, or any self-hosted proxy; includes `/models` auto-discovery plus redacted or full JSON import/export.
- **Hardware-Backed Local Key Storage**: API keys are encrypted locally via Android `EncryptedSharedPreferences (AES-256-GCM)`. Zero telemetry, zero middleman relays.

### 5. Beyond Code: Video Breakdown, Accessibility Automation, Floating Browser & Offline Voice
- **Multi-Platform Video Breakdown & Keyframe Extraction (`video_analyze` / `video_extract_frames`)**: Pull metadata/transcripts from major video URLs or local clips and sample timestamped storyboard contact sheets via native Android `MediaMetadataRetriever` for vision LLMs.
- **Accessibility Node-Tree Automation (`computer_control`) & Fast Scripts (`quick_app_action`)**: Inspects semantic UI nodes (text, `viewId`, `#index`) rather than guessing blind coordinates; launches target apps in Android Freeform small windows or runs instant zero-LLM shortcuts.
- **Floating DOM-Automated Mini-Browser (`browser_control`)**: Opens a live WebView overlay supporting DOM inspect, click, type, scroll, and JS eval even when minimized.
- **Offline ASR & TTS (`sherpa-onnx` + `ONNX Runtime`)**: Optional on-demand downloads for multilingual **SenseVoice-Small (int8)** speech recognition and bilingual **MeloTTS** voice synthesis.
- **Background Scheduled Tasks (`WorkManager`)**: Set up recurring briefings or webpage change watchers with native Android notifications.

---

## Real-World Workflows Out of the Box

| Use Case | How Drawork Solves It on Your Phone |
| :--- | :--- |
| **Audit spreadsheets on the go** | Attach `.xlsx` / `.csv` / `.docx` / `.pdf` -> Agent extracts tables via `DocParserEngine`, computes exact totals in **Python 3.13**, and exports a clean `.xlsx` / `.docx` / `.pdf` report |
| **Benchmark prompts across models** | Use `/multi` with `DeepSeek` + `Claude` + `GPT` -> Compare side-by-side streaming outputs in one turn |
| **Air-gapped / LAN private workspace** | Point BYOK to local **Ollama** + grant a folder via SAF -> Analyze local repos and build a **BM25 + `[[wikilink]]` knowledge graph** offline |
| **Video structure & shot analysis** | Drop a video link or local `.mp4` -> Extracts captions + timestamped keyframe storyboard grids for vision analysis |
| **Hands-free mobile automation** | Trigger `quick_app_action` / `computer_control` -> Opens Freeform small windows, maps navigation, or inspects live UI nodes |

---

## 52 Built-in On-Device Tools (8 Categories)

| Category | Count | Key Capabilities & Tools |
| :--- | :---: | :--- |
| **Files & Git** | 11 | `read_file` / `write_file` / `edit_file` / `delete_file` / `move_file` / `list_dir` / `search_text` / `diff` / `git_status` / `git_diff` / `git_log` (JGit) |
| **Web & Video Breakdown** | 7 | Direct device `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN & GitHub), `download_job`, `video_analyze`, `video_fastlook` |
| **Compute & Frame Extraction** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js v26), `shell`, `calc`, `now`, `video_extract_frames` (`MediaMetadataRetriever`) |
| **Docs & Spreadsheets** | 2 | `read_table` (CSV/TSV/XLSX) & `export_file` (`CSV` / `XLSX` / `DOCX` / `PDF` / `MD`) |
| **Memory & Clarification** | 5 | `memory_save` / `memory_get` (BM25 search) / `memory_list` (`[[wikilink]]` graph) / `memory_delete` / `ask_user` |
| **Planning & Decision Tools** | 3 | `todo_write` / `score_options` / `expert_panel` |
| **Subagents & Background Jobs** | 9 | `subagent_start` / `subagent_send` / `subagent_list` / `job_start` / `job_list` / `job_output` / `job_kill` / `schedule_task` / `list_scheduled_tasks` |
| **UI Control, Mini-Browser & MCP** | 9 | `computer_control` / `desktop_ground` / `desktop_recover` / `quick_app_action` / `browser_control` / `install_tool` / `remove_tool` / `mcp_call` |

---

## Architecture Overview

```mermaid
flowchart TB
    UI["Jetpack Compose UI (Warm Paper Theme)\nChat Thread · /multi Comparison · Capabilities · Git Manager"]
    KERNEL["On-Device Android Agent Kernel\nAgentLoop · GlobalKernelConfig · Parallel Subagents · Turn Checkpoints · CrashGuard"]
    GATE["Local Security & API Gateway\nAccessTier Approval Gates · AES-256-GCM Keystore · OpenAI & Anthropic Adapters"]
    RT["Dual 64-bit Embedded Runtimes (arm64-v8a + x86_64)\nCPython 3.13 · Javet Node.js v26 · Eclipse JGit · Sherpa-ONNX (ASR/TTS)"]
    SYS["Android Platform Integration\nAccessibilityService · Freeform Windows · Floating Mini-Browser · WorkManager · SAF"]

    UI --> KERNEL
    KERNEL --> GATE
    KERNEL --> RT
    KERNEL --> SYS
    GATE -->|Direct BYOK Requests| LLM(("OpenAI / Anthropic / DeepSeek\nGemini / Ollama / Custom Gateways"))
```

---

## Quick Start (3 Steps)

1. **Install APK**: Download `*-universal-debug.apk` from [Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) (works on Android 8.0+ across both `arm64-v8a` phones and `x86_64` emulators).
2. **Import Your API Key**: Open the onboarding card (or **Settings -> Models**), pick **DeepSeek / OpenAI / Anthropic / Gemini / Ollama** or any custom gateway, enter your URL & API key (or paste JSON config), and tap probe models.
3. **Run Real Workflows**:
   - Attach a spreadsheet and ask Drawork to analyze totals in **Python 3.13** and export an `.xlsx` summary;
   - Tap **`⚡Multi`** (`/multi`) to race multiple models side-by-side on complex questions;
   - Explore Accessibility automation, local MCP presets, `WorkManager` recurring briefings, and offline voice inside **Capabilities**.

---

## Open-Source Technologies & Attributions

Drawork builds upon outstanding open-source software and open research (full versions and licenses in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)):

- **CPython 3.13** (`PSF-2.0`) & **Chaquopy Android CPython native build deps** (`MIT`)
- **Caoccao Javet `javet-node-android:6.0.2`** — Node.js v26 & V8 on Android (`Apache-2.0`)
- **Eclipse JGit `5.13.5`** — Pure-Java Git engine (`EDL-1.0 / BSD`)
- **k2-fsa / sherpa-onnx `2.0.3`** (`Apache-2.0`) & **Microsoft ONNX Runtime** (`MIT`)
- **FunAudioLLM SenseVoice-Small** (`Apache-2.0`) & **MyShell MeloTTS** (`MIT`) *(user-triggered on-demand downloads, not bundled inside APK)*
- **AndroidX Jetpack** (Compose Material 3, Navigation, Security Crypto, WorkManager, CameraX), **Kotlin Coroutines**, **Google ML Kit Barcode Scanning**, **Core Library Desugaring**, **JUnit 4**, **`org.json`**, and **MCP / OpenAI / Anthropic API specifications**.

---

## Build from Source

```bash
cd app
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:assembleDebug --console=plain
```

GitHub Actions workflows ([`.github/workflows/ci.yml`](.github/workflows/ci.yml) & [`.github/workflows/release-apk.yml`](.github/workflows/release-apk.yml)) run unit tests and dual-ABI APK builds automatically.

---

## License & Contributing

Licensed under **[Apache License 2.0](LICENSE)**. If Drawork helps your workflow, give it a **Star** ⭐ on GitHub — Issues and Pull Requests are warmly welcome!
