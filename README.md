<div align="center">
  <img src="app/app/src/main/res/drawable-xxxhdpi/brand.png" width="116" height="116" alt="Drawork Logo" />
  <h1>Drawork</h1>
  <p><strong>Full On-Device AI Agent &amp; Execution Kernel in Your Pocket</strong></p>
  <p>
    <a href="README.md">English</a> ·
    <a href="README_ZH.md">简体中文</a> ·
    <a href="https://github.com/bilimamaqiu/Drawork/releases/latest">Download APK (v0.2.2)</a> ·
    <a href="BINARY_PROVENANCE.md">Binary Provenance</a> ·
    <a href="ROADMAP.md">Roadmap</a> ·
    <a href="THIRD_PARTY_NOTICES.md">Notices</a>
  </p>
  <p>
    <code>Android 8.0+ (arm64-v8a &amp; x86_64)</code> · <code>Apache-2.0</code> · <code>100% On-Device Kernel + BYOK</code> · <code>52 Local Tools</code> · <code>/multi Compare</code>
  </p>
</div>

---

**Drawork** is an open-source Android AI workstation where **the entire AI Agent and its full Execution Kernel run natively inside your phone**—not a thin chat wrapper glued to a remote server.

Without a backend relay, typical mobile AI apps cannot touch local files, run verified scripts, inspect repositories, or execute multi-step workflows. **Drawork ships the full ReAct execution loop, parallel tool orchestrator, named subagents, fail-closed safety gates, pre-turn rollback checkpoints, CPython 3.13, Node.js v26, and Eclipse JGit right on your Android device.** Bring your own API key (or point directly to local Ollama) and turn your phone into a self-reliant workstation.

---

## Download & Signature Verification (`v0.2.2`)

All official builds are distributed exclusively through [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest), formally signed and accompanied by `SHA256SUMS`.

| Artifact | Target Devices | Size | Notes |
| :--- | :--- | ---: | :--- |
| **`Drawork-0.2.2-arm64-stable.apk`** | Modern Android phones & tablets (`arm64-v8a`) | ~64.8 MB | **Recommended** · Full runtimes included |
| **`Drawork-0.2.2-x86_64-stable.apk`** | Android Emulators / WSA (`x86_64`) | ~67.6 MB | Full runtimes included |
| **`Drawork-0.2.2-universal-stable.apk`** | Combined dual-ABI fallback | ~153.3 MB | Contains both architectures |

**Signing Certificate Fingerprint** (`apksigner verify --print-certs`, `CN=Drawork, OU=OpenSource, O=Drawork, C=US`):
```text
SHA-256: 83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24
SHA-1:   09:73:D4:51:F1:9F:AF:3E:49:5E:A8:9C:03:CB:54:F3:29:1C:F6:68
```

> All 134 bundled prebuilt native libraries and archives are audited with upstream URLs and SHA-256 checksums in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) (verifiable via `bash scripts/verify-binaries.sh`).

---

## Why Drawork vs. Cloud AI Apps

| Capability | Drawork (`On-Device`) | Typical Mobile Cloud Chat Apps |
| :--- | :--- | :--- |
| **Execution Kernel** | Runs natively on Android (Kotlin + CPython 3.13 + Node.js v26 + JGit) | Server-hosted or chat-only |
| **API Key Storage** | Hardware-backed `AndroidKeyStore (AES-256-GCM)` on device | Account-bound / server-side |
| **Permissions on Launch** | Notifications only; sensitive permissions explain why before asking | Upfront or opaque prompts |
| **Irreversible / Injection Guard** | Hard confirmation on payments/deletes & untrusted web/doc taint | Rare or missing |
| **Turn Undo** | Pre-edit workspace snapshot checkpoints (`1-tap rollback`) | Manual copy-paste |
| **`/multi` Model Race** | Streams 2+ BYOK models concurrently side-by-side in one turn | Single model per chat |
| **Telemetry** | Zero background telemetry; sanitized offline crash bundle only | Analytics / account tracking |

---

## First-Run Onboarding (3 Steps, Zero Sign-Up)

1. **Install `Drawork-0.2.2-arm64-stable.apk`**: Only system **Notifications** permission is requested on startup. Explore built-in **keyless demo previews** (`Excel + Python`, `/multi`, `Video Breakdown`) right on the home card.
2. **Import Your API Key (`BYOK`)**: Tap **Add Key ->** to use pre-configured templates for **DeepSeek**, **OpenAI**, **Anthropic**, **Google Gemini**, **Kimi**, **GLM**, **Qwen**, **MiniMax**, **Grok**, **OpenRouter**, or local **Ollama / LM Studio**, or paste JSON configs and auto-probe `/models`.
3. **Run Real Workflows**:
   - Audit `.xlsx` / `.csv` / `.docx` / `.pdf` files with real local **Python 3.13** (`openpyxl` math instead of LLM guessing);
   - Compare models side-by-side with `/multi`;
   - Break down video links or clips (`video_analyze` + native `MediaMetadataRetriever` frame grids);
   - Automate device workflows via Accessibility semantics (`computer_control`), floating DOM mini-browser (`browser_control`), local MCP servers, and `WorkManager` recurring briefings.

---

## 52 Built-in Local Tools (8 Domains)

| Domain | Count | Tools |
| :--- | :---: | :--- |
| **Files & Git** | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` (`JGit`) |
| **Web & Video Breakdown** | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN & GitHub), `download_job`, `video_analyze`, `video_fastlook` |
| **Native Runtimes & Frames** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js v26), `shell`, `calc`, `now`, `video_extract_frames` |
| **Docs & Spreadsheets** | 2 | `read_table` (CSV/TSV/XLSX) & `export_file` (`CSV`, `XLSX`, `DOCX`, `PDF`, `MD`) |
| **Memory & Clarification** | 5 | `memory_save`, `memory_get` (BM25), `memory_list` (`[[wikilink]]` graph), `memory_delete`, `ask_user` |
| **Planning & Decision** | 3 | `todo_write`, `score_options`, `expert_panel` |
| **Subagents & Schedules** | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| **UI Control, Browser & MCP** | 9 | `computer_control`, `desktop_ground`, `desktop_recover`, `quick_app_action`, `browser_control`, `install_tool`, `remove_tool`, `mcp_call` |

---

## Security & Trust Architecture

```mermaid
flowchart TB
    UI["Jetpack Compose UI\nChat · /multi · Permission Rationale · Pre-Turn Rollback"]
    KERNEL["On-Device Agent Kernel\nAgentLoop · Named Subagents · TurnCheckpointStore · CrashGuard"]
    GATE["Fail-Closed Safety & Taint Gate\nAccessTier · Untrusted Source Taint Tracking · Irreversible Hard Gate · AndroidKeyStore AES-256-GCM"]
    RT["Full 64-bit Embedded Runtimes\nCPython 3.13 · Javet Node.js v26 · Eclipse JGit · Sherpa-ONNX (On-Demand Voice)"]
    UI --> KERNEL
    KERNEL --> GATE
    KERNEL --> RT
    GATE -->|Direct User-Owned BYOK Calls| LLM(("DeepSeek / OpenAI / Anthropic\nGemini / Ollama / Custom"))
```

- **Prompt-Injection Defense**: External content ingested from `web_search`, `web_fetch`, `page_recipes`, `video_analyze`, MCP servers, or external documents is marked as untrusted source taint. In **Guarded Mode**, tainted shell commands, scripts, or device UI taps always require explicit interactive confirmation and cannot be silently bypassed by session-wide allowlists.
- **Irreversible Action Hard Gate**: Deleting files, uninstalling tools, or UI clicks targeting payments, transfers, message sending, checkout, or deletion trigger hard confirmation in **Guarded Mode**—and in **Full Access Mode** automatically snapshot your workspace via `TurnCheckpointStore` plus display an optional 4-second countdown alert.
- **No Unnecessary Permissions**: `REQUEST_INSTALL_PACKAGES` and `QUERY_ALL_PACKAGES` are not present. SenseVoice ASR (~226 MB) and MeloTTS (~71 MB) download only if requested and can be deleted anytime from **Settings** (showing exact disk MB).

---

## FAQ

<details>
<summary><strong>Does Drawork collect my API keys or chat history?</strong></summary>

No. Drawork has no backend telemetry, tracking SDKs, or cloud relays. API keys are encrypted locally with hardware-backed `AndroidKeyStore` (`AES/GCM/NoPadding`) and only sent directly to the endpoints you configure.
</details>

<details>
<summary><strong>Why are permissions not requested all at once on first launch?</strong></summary>

Only **Notifications** permission is asked at startup. Sensitive capabilities such as Accessibility Service, All-Files Storage (`MANAGE_EXTERNAL_STORAGE`), Overlay, or Location explain why they are needed and what continues working without them before opening Android system settings.
</details>

<details>
<summary><strong>Which APK should I install?</strong></summary>

Choose `Drawork-0.2.2-arm64-stable.apk` (~64.8 MB) for almost every physical Android phone/tablet. Use `Drawork-0.2.2-x86_64-stable.apk` only on x86_64 emulators or Windows Subsystem for Android. Both include all native tool runtimes with zero stripped features.
</details>

<details>
<summary><strong>How do I verify an APK before installing?</strong></summary>

Compare its `sha256sum` against `SHA256SUMS` from the same Release and run `apksigner verify --print-certs Drawork-0.2.2-arm64-stable.apk` to confirm the certificate SHA-256 matches `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`.
</details>

---

## Build from Source & Contribute

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
cd app
./gradlew :app:testDebugUnitTest :app:lintDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
```

- Contribution workflow & code standards: [CONTRIBUTING.md](CONTRIBUTING.md)
- Stable dependency policy: [DEPENDENCIES.md](DEPENDENCIES.md)
- Upstream open-source attributions: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
- Release history: [CHANGELOG.md](CHANGELOG.md)

Licensed under **[Apache License 2.0](LICENSE)**. If Drawork helps your workflow, consider starring the repository!
