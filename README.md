<div align="center">
  <img src="app/app/src/main/res/drawable-xxxhdpi/brand.png" width="116" height="116" alt="Drawork Logo" />
  <h1>Drawork</h1>
  <p><strong>Full On-Device AI Agent &amp; Execution Kernel in Your Pocket</strong></p>
  <p>
    <a href="README.md">English</a> ·
    <a href="README_ZH.md">简体中文</a> ·
    <a href="docs/ARCHITECTURE.md">Dra Kernel Architecture</a> ·
    <a href="https://github.com/bilimamaqiu/Drawork/releases/latest">Download APK (v0.2.4)</a> ·
    <a href="BINARY_PROVENANCE.md">Binary Provenance</a> ·
    <a href="ROADMAP.md">Roadmap</a>
  </p>
  <p>
    <code>Android 8.0+ (arm64-v8a &amp; x86_64)</code> · <code>Apache-2.0</code> · <code>100% On-Device Kernel + BYOK</code> · <code>51 Local Tools + MCP</code> · <code>/multi Compare</code>
  </p>
</div>

---

**Drawork** is an open-source Android AI workstation where **the entire AI Agent and its full Execution Kernel (`Dra Kernel`) run natively inside your phone**—not a thin chat wrapper glued to a remote server.

Without a backend relay, typical mobile AI apps cannot touch local files, run verified scripts, inspect repositories, or execute multi-step workflows. **Drawork ships a complete streaming ReAct loop, context compaction, named parallel subagents, fail-closed safety & taint gates, pre-turn rollback checkpoints, CPython 3.13.9, Node.js 26.10.0, and Eclipse JGit right on your Android device.** Bring your own API key (or point directly to local Ollama) and turn your phone into a self-reliant workstation.

---

## Live On-Device Demos (`Xiaomi M2012K11AC · Android 13`)

Recorded directly on a physical `arm64-v8a` phone running signed Drawork (`BYOK`):

<div align="center">
<table>
  <tr>
    <th width="33%">1. Diff Audit &amp; 1-Tap Rollback</th>
    <th width="33%">2. Parallel Node.js + Python Subagents</th>
    <th width="33%">3. Irreversible Action Hard Gate</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/en/demo_python_rollback_en.gif" width="230" alt="Unified Diff and 1-Tap Rollback Demo" /></td>
    <td align="center"><img src="docs/media/en/demo_subagents_en.gif" width="230" alt="Parallel Subagents Node.js and Python Demo" /></td>
    <td align="center"><img src="docs/media/en/demo_safety_gate_en.gif" width="230" alt="Irreversible Hard Gate Demo" /></td>
  </tr>
  <tr>
    <td>CPython 3.13 computes numbers locally, exports an Excel workbook, shows the file diff, and reverts cleanly via <code>TurnCheckpointStore</code>.</td>
    <td>Dispatches 2 parallel subagents concurrently using embedded <b>Node.js 26.10.0</b> (<code>BigInt</code>) and <b>CPython 3.13.9</b> in ~2s tool execution.</td>
    <td>Destructive actions (<code>delete_file</code> / pay / send / uninstall) strip batch auto-allow and lock down to single-shot approval or reject.</td>
  </tr>
</table>
</div>

---

## UI Showcase

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/media/en/ui_welcome_byok_en.png" width="185" alt="BYOK First-Run Welcome" /><br /><sub><b>Zero-Key Welcome &amp; Quick Presets</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_dark_en.png" width="185" alt="OLED Dark Mode" /><br /><sub><b>OLED Dark Mode &amp; Subagents</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_usage_en.png" width="185" alt="Live Usage Telemetry" /><br /><sub><b>TTFT (435 ms) &amp; 234.6 tok/s Metrics</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_subagent_drawer_en.png" width="185" alt="Node.js Subagent Execution Drawer" /><br /><sub><b>Subagent Drawer (<code>run_js</code> BigInt)</b></sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/en/ui_diag_bench_en.png" width="185" alt="On-Device Runtime Self-Check" /><br /><sub><b>CPython 3.13 + Node 26 Self-Check</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_taint_gate_en.png" width="185" alt="Untrusted Input Taint Guard" /><br /><sub><b>External Taint Prompt-Injection Gate</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_at_picker_en.png" width="185" alt="Quick Subagent Picker" /><br /><sub><b>Instant <code>@</code> Specialist Dispatch</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_melotts_en.png" width="185" alt="On-Demand Offline MeloTTS" /><br /><sub><b>On-Demand 71 MB Offline Voice</b></sub></td>
  </tr>
</table>
</div>

---

## Dra Kernel Architecture & Measured Benchmarks

> Read the full technical teardown: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** ([中文解析](docs/ARCHITECTURE_ZH.md))

```mermaid
flowchart TB
    UI["Jetpack Compose UI\nThread · /multi · @Subagents · Unified Diff & Rollback · OEM Dynamic Island"]
    KERNEL["Dra Kernel (AgentLoop + GlobalKernelConfig)\nContext Compaction · Mid-Turn Steering · Parallel Tool Pool · BM25 + [[wikilink]] Memory"]
    GATE["Fail-Closed Safety & Cryptography\nAccessTier · Untrusted Source Taint · Irreversible Hard-Gate · TurnCheckpointStore · AndroidKeyStore AES-256-GCM"]
    RT["Embedded 64-bit Runtimes\nCPython 3.13.9 (JNI) · Node.js 26.10.0 (Javet) · Eclipse JGit · aarch64 toybox · Accessibility & MiniBrowser"]
    UI <--> KERNEL
    KERNEL <--> GATE
    KERNEL <--> RT
    GATE -->|Direct User-Owned BYOK Requests| LLM(("DeepSeek / OpenAI / Anthropic\nGemini / Ollama / Custom"))
```

### Real Hardware Measurements (`Xiaomi M2012K11AC`, `aarch64`, Android 13)

| Benchmark | Measured Result |
| :--- | :--- |
| **Cold Start (`am start -W`)** | **`293 – 406 ms`** (`LaunchState: COLD`) |
| **Release Binary Footprint (`arm64-v8a`)** | **`64.8 MiB`** (`67,980,403 bytes`), **58% smaller** than universal (`153.3 MiB`) |
| **Embedded CPython Runtime** | **`Python 3.13.9`** (`Clang 18.0.4`), **`15 / 15`** core stdlib modules ready, dynamic `pylibs/` wheels |
| **Embedded Node.js Runtime** | **`Node.js 26.10.0`** (`Javet`), `run_js` + `BigInt` subagent task finished in **`~2s` (1 step)** |
| **Adaptive Device Profiling** | Auto-tuned **`BALANCED`** (`concurrency=3`, `shellTimeout=20s`, `scriptTimeout=35s`) |
| **Live BYOK Streaming** | **`TTFT: 435 – 532 ms`**, **`234.6 – 346 tok/s`**, **`88% – 97%`** prompt cache hit (`DeepSeek V4.1 Flash`) |

---

## Download & Signature Verification (`v0.2.4`)

All official builds are distributed exclusively through [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) (also accessible in-app via **Me -> Check for Updates**, which keeps the latest 3 releases), formally signed and accompanied by `SHA256SUMS`.

| Artifact | Target Devices | Size | Notes |
| :--- | :--- | ---: | :--- |
| **`Drawork-0.2.4-arm64-stable.apk`** | Modern Android phones & tablets (`arm64-v8a`) | ~64.9 MB | **Recommended** · Full runtimes included |
| **`Drawork-0.2.4-x86_64-stable.apk`** | Android Emulators / WSA (`x86_64`) | ~67.6 MB | Full runtimes included |
| **`Drawork-0.2.4-universal-stable.apk`** | Combined dual-ABI fallback | ~153.3 MB | Contains both architectures |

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
| **Execution Kernel** | Runs natively on Android (Kotlin + CPython 3.13 + Node.js 26 + JGit) | Server-hosted or chat-only |
| **API Key Storage** | Hardware-backed `AndroidKeyStore (AES-256-GCM)` on device | Account-bound / server-side |
| **Permissions on Launch** | Notifications only; sensitive permissions explain why before asking | Upfront or opaque prompts |
| **Irreversible / Injection Guard** | Hard confirmation on payments/deletes & untrusted web/doc taint | Rare or missing |
| **Turn Undo** | Pre-edit workspace snapshot checkpoints (`1-tap rollback`) | Manual copy-paste |
| **`/multi` Model Race** | Streams 2+ BYOK models concurrently side-by-side in one turn | Single model per chat |
| **Telemetry** | Zero background telemetry; sanitized offline crash bundle only | Analytics / account tracking |

---

## First-Run Onboarding (3 Steps, Zero Sign-Up)

1. **Install `Drawork-0.2.4-arm64-stable.apk`**: Only system **Notifications** permission is requested on startup. Explore built-in **keyless demo previews** (`Excel`, `/multi`, `Video Breakdown`) right on the home card.
2. **Import Your API Key (`BYOK`)**: Tap **Add Key ->** to use pre-configured templates for **DeepSeek**, **OpenAI**, **Anthropic**, **Google Gemini**, **Kimi**, **GLM**, **Qwen**, **MiniMax**, **Grok**, **OpenRouter**, or local **Ollama / LM Studio**, or paste JSON configs and auto-probe `/models`.
3. **Run Real Workflows**:
   - Audit `.xlsx` / `.csv` / `.docx` / `.pdf` files with real local **Python 3.13** (`openpyxl` math instead of LLM guessing);
   - Run **Node.js 26** scripts and parallel `@Subagents` (`run_python` + `run_js` working concurrently);
   - Break down video links or clips (`video_analyze` + native `MediaMetadataRetriever` frame grids);
   - Automate device workflows via Accessibility semantics (`computer_control`), floating DOM mini-browser (`browser_control`), local MCP servers, and `WorkManager` recurring briefings.

---

## 51 Built-in Local Tools Across 8 Domains (+ Dynamic MCP)

| Domain | Count | Tools |
| :--- | :---: | :--- |
| **Files & Git** | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` (`JGit`) |
| **Web & Video Breakdown** | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN & GitHub), `download_job`, `video_analyze`, `video_fastlook` |
| **Native Runtimes & Frames** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js v26), `shell`, `calc`, `now`, `video_extract_frames` |
| **Docs & Spreadsheets** | 2 | `read_table` (CSV/TSV/XLSX) & `export_file` (`CSV`, `XLSX`, `DOCX`, `PDF`, `MD`) |
| **Memory & Clarification** | 5 | `memory_save`, `memory_get` (BM25), `memory_list` (`[[wikilink]]` graph), `memory_delete`, `ask_user` |
| **Planning & Decision** | 3 | `todo_write`, `score_options`, `expert_panel` |
| **Subagents & Schedules** | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| **UI Control, Browser & MCP** | 8 | `quick_app_action`, `computer_control`, `browser_control`, `desktop_ground`, `desktop_recover`, `install_tool`, `remove_tool`, `mcp_call` |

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

Choose `Drawork-0.2.4-arm64-stable.apk` (~64.9 MB) for almost every physical Android phone/tablet. Use `Drawork-0.2.4-x86_64-stable.apk` only on x86_64 emulators or Windows Subsystem for Android. Both include all native tool runtimes with zero stripped features. (The latest 3 historical releases are kept in GitHub Releases and displayed inside the in-app updater.)
</details>

<details>
<summary><strong>How do I verify an APK before installing?</strong></summary>

Compare its `sha256sum` against `SHA256SUMS` from the same Release and run `apksigner verify --print-certs Drawork-0.2.4-arm64-stable.apk` to confirm the certificate SHA-256 matches `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`.
</details>

---

## Build from Source & Contribute

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
cd app
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
```

- Kernel architecture & benchmarks: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- Contribution workflow & code standards: [CONTRIBUTING.md](CONTRIBUTING.md)
- Stable dependency policy: [DEPENDENCIES.md](DEPENDENCIES.md)
- Upstream open-source attributions: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
- Release history & changelogs: [CHANGELOG.md](CHANGELOG.md) | [CHANGELOG_ZH.md](CHANGELOG_ZH.md)

Licensed under **[Apache License 2.0](LICENSE)**. If Drawork helps your workflow, consider starring the repository!
