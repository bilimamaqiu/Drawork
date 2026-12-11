<div align="center">
  <img src="app/app/src/main/res/drawable-xxxhdpi/brand.png" width="112" height="112" alt="Drawork Logo" />
  <h1>Drawork</h1>
  <p><strong>Open-Source, Pure On-Device Android AI Agent Studio</strong></p>
  <p>
    <a href="README.md">中文</a> ·
    <a href="README_EN.md">English</a> ·
    <a href="THIRD_PARTY_NOTICES.md">Third-Party Notices</a>
  </p>
  <p>
    <code>com.dra.app.open</code> · Apache-2.0 · Bring Your Own Key (BYOK) · <code>/multi</code> Parallel Comparison · 52 Local Tools · <code>arm64-v8a</code> + <code>x86_64</code>
  </p>
</div>

---

**Drawork** (Open-Source Edition, package ID `com.dra.app.open`) is a standalone, pure on-device Android AI Agent workstation. All official cloud authentication, server endpoints, 5-hour/weekly quota limits, top-up views, and desktop E2EE relay coupling have been completely stripped out. **Cold launch takes you directly into the local agent workspace using 100% your own API keys**, with full multi-model parallel comparison and the complete on-device tool & runtime stack unlocked.

---

## Why Drawork Open (Key Advantages)

1. **Zero Cloud Lock-in & Full Data Sovereignty**
   - No login wall, no telemetry/cloud gateway dependency, and no server-side rate-tier throttling. Sessions, files, checkpoints, and BM25/wikilink long-term memories stay strictly on your device.
   - Your personal API keys are stored locally using Android Jetpack Security `EncryptedSharedPreferences (AES-256-GCM)`. Network calls are sent directly from your phone to the model endpoints or public URLs you specify.
2. **Genuine Native Runtimes — Far Beyond a Chat Wrapper**
   - Instead of stopping at plain LLM text chat, Drawork Open embeds **CPython 3.13**, **Node.js v26 (Javet V8)**, **Eclipse JGit**, and controlled Android shell execution right inside the app, enabling real data computation, spreadsheet auditing, Git diffs, and background jobs on-device.
3. **Parallel Multi-Model Comparison (`/multi` & `⚡Multi`)**
   - Dispatch the same prompt across two or more configured BYOK providers concurrently (e.g., `DeepSeek` vs `Claude` vs `GPT` vs local `Ollama`) and compare streaming answers side-by-side within one session.
4. **Full Dual 64-bit Runtime & Tool Environment (`arm64-v8a` + `x86_64`)**
   - Unlike the slimmed official `arm64-v8a`-only distribution, Drawork Open ships native libraries for **both `arm64-v8a` and `x86_64`**, supporting physical phones as well as x86_64 Android emulators and cloud instances across all **52 built-in tools**.
5. **Permissive Apache-2.0 License & Desktop BYOK Parity**
   - Clean, auditable Kotlin + Compose codebase with one-click JSON import/export (redacted or with keys) including context windows, max output tokens, reasoning effort levels, and vision capabilities.

---

## Feature Highlights

### 1. Multi-Protocol BYOK & `/multi` Concurrency
- **3 Native Protocols**: `OpenAI Chat Completions`, `OpenAI Responses`, and `Anthropic Messages`.
- **Presets & Custom Gateways**: Built-in support for OpenAI, Anthropic, DeepSeek, Google Gemini, Ollama, LM Studio, and arbitrary self-hosted proxies, with `/models` auto-discovery and JSON batch import/export.
- **Concurrent Comparison**: Type `/multi` or tap the composer's `⚡多模型` / Multi pill to pick 2+ models and stream parallel responses side-by-side.

### 2. Embedded Dual-ABI Runtimes (`arm64-v8a` + `x86_64`)
- **CPython 3.13 (`libpython3.13.so` + JNI `libdraworkpy.so` + `stdlib.zip`)**: Full Python 3.13 runtime with bundled OpenSSL, SQLite3, zlib, lzma, bz2, and ctypes C extensions, plus direct workspace CSV/table binding.
- **Node.js v26 (`javet-node-android:6.0.2`)**: Embedded V8 + libnode JavaScript execution with a sandboxed pure-JS npm installer (`drawork-install.js`) enforcing SHA-512 verification while blocking lifecycle scripts and `child_process` spawning.
- **Eclipse JGit (`5.13.5`)**: Per-session Git workspace inspection, unified diffs, branching, committing, and log history.
- **Offline Speech (`sherpa-onnx` + `ONNX Runtime`)**:
  - **ASR**: On-demand quantized **SenseVoice-Small (int8)** (`zh/en/yue/ja/ko` + ITN & punctuation).
  - **TTS**: On-demand quantized bilingual **MeloTTS (`vits-melo-tts-zh_en`)**, with resumable Range downloads (`hf-mirror.com` + `huggingface.co` fallback).

### 3. Complete 52-Tool Agent Roster (8 Categories, Zero Cloud Locks)
All tools operate locally with `desktopOnly = false`:

| Category | Count | Capabilities & Tools |
| :--- | :---: | :--- |
| **Files & Git** | 11 | Read/write/snippet edit/delete/move/list/regex search/unified diff, `git_status` / `git_diff` / `git_log` (JGit) |
| **Web & Video Analysis** | 7 | Direct multi-engine `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN/GitHub), `download_job`, `video_analyze` / `video_fastlook` |
| **Data, Compute & Frames** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js v26), `shell`, `calc`, `now`, native `MediaMetadataRetriever` contact-sheet keyframe extraction (`video_extract_frames`) |
| **Docs & Spreadsheets** | 2 | Pure-Kotlin structured `DOCX` / `XLSX` / `PDF` parser (`read_table`), native export to `CSV` / `XLSX` / `DOCX` / `PDF` / `MD` (`export_file`) |
| **Memory & Clarification** | 5 | BM25 full-text search + `[[wikilink]]` local knowledge graph (`memory_save` / `get` / `list` / `delete`), `ask_user` |
| **Planning & Review** | 3 | Session task board (`todo_write`), weighted scoring (`score_options`), multi-angle synthesis (`expert_panel`) |
| **Agents & Automation** | 9 | Parallel named subagents (`subagent_start` / `send` / `list`), background jobs (`job_start` / `list` / `output` / `kill`), `WorkManager` recurring briefings & web watchers (`schedule_task` / `list_scheduled_tasks`) |
| **Device Control, Mini-Browser & MCP** | 9 | Accessibility node-tree UI control & Freeform small-window launcher (`computer_control` / `desktop_ground` / `desktop_recover`), deterministic app shortcuts (`quick_app_action`), floating DOM-automated WebView browser (`browser_control`), npm pure-JS installer (`install_tool` / `remove_tool`), HTTP MCP bridge (`mcp_call`) |

---

## Architecture Overview

```mermaid
flowchart TB
    UI["Jetpack Compose UI (Warm Paper Theme)\nThread · /multi Comparison · Capabilities · Workspace Git"]
    VM["AppState & Controllers\nSessions · Parallel /multi Scheduler · Checkpoints · WorkManager"]
    GW["ModelByokGateway\nAES-256-GCM EncryptedStore · OpenAI & Anthropic Adapters"]
    LOOP["AgentLoop & Harness\n52 Local Tools · Subagents · MCP & Skills · BM25 Memory"]
    RT["Dual 64-bit Runtimes (arm64-v8a + x86_64)\nCPython 3.13 · Javet Node.js v26 · JGit · Sherpa-ONNX"]
    SYS["Android Platform\nAccessibilityService · Freeform Window · MiniBrowser · SAF"]

    UI --> VM
    VM --> GW
    VM --> LOOP
    LOOP --> RT
    LOOP --> SYS
    GW -->|Direct BYOK Requests| LLM(("OpenAI / Anthropic / DeepSeek\nGemini / Ollama / Custom Gateways"))
```

---

## Open Edition vs Official Edition

| Dimension | Drawork Open (Open-Source) | Drawork Official |
| :--- | :--- | :--- |
| Application ID | `com.dra.app.open` (co-installable) | `com.dra.app` |
| Sign-In / Server Dependency | None (direct to workspace) | Official account & backend |
| 5-Hour / Weekly Quotas | Removed | Managed tiers & quotas |
| Model Routing | **100% BYOK (Your Own API Keys)** | Managed Cloud + BYOK |
| `/multi` Parallel Models | Unlocked | Policy-controlled |
| Desktop E2EE Relay | Stripped | Supported |
| Native ABIs | **Full `arm64-v8a` + `x86_64`** | Slimmed `arm64-v8a` |
| License | Apache License 2.0 | Proprietary |

---

## Open-Source Technologies & Attributions

Drawork Open builds directly upon these open-source libraries, engines, and models (full license notices and URLs in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)):

- **CPython 3.13** (PSF-2.0) & **Chaquopy Android CPython native build dependencies** (MIT)
- **Caoccao Javet `javet-node-android` 6.0.2** — Node.js v26 & V8 on Android (Apache-2.0)
- **Eclipse JGit 5.13.5** — Pure-Java Git engine (EDL-1.0 / BSD)
- **k2-fsa / sherpa-onnx 2.0.3** (Apache-2.0) & **Microsoft ONNX Runtime** (MIT)
- **FunAudioLLM SenseVoice-Small** (Apache-2.0) & **MyShell MeloTTS** (MIT) *(user-triggered on-demand downloads, not bundled inside the APK)*
- **AndroidX Jetpack** (Compose Material 3, Navigation, Security Crypto, WorkManager, CameraX), **Kotlin Coroutines**, **Core Library Desugaring**, **JUnit 4**, **org.json**
- **Protocol Compatibility**: Standard support for **Model Context Protocol (MCP)**, **OpenAI Chat/Responses**, and **Anthropic Messages** API specifications.

---

## Build & CI Release

### Requirements
- Android SDK (`compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`)
- JDK 17 & Gradle `8.14.3` (via wrapper in `app/`)

### Unit Tests & Debug APK
```bash
cd app
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:assembleDebug --console=plain
```

### Automated GitHub Actions Release
- `.github/workflows/ci.yml`: Runs `:app:testDebugUnitTest` automatically on pushes and pull requests targeting `main`.
- `.github/workflows/release-apk.yml`: Manual `workflow_dispatch` release builder supporting optional repository signing secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`), builds the dual-ABI release APK (`arm64-v8a` + `x86_64`), verifies signature certificates, generates `SHA256SUMS` and `update.json`, and publishes a bilingual GitHub Release.

---

## License

Licensed under the **[Apache License 2.0](LICENSE)**.
