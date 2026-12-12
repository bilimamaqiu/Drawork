<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner.png" width="880" alt="Drawork — On-Device Mobile AI Agent &amp; Execution Kernel" />
</a>

<br /><br />

<p>
  <a href="README_ZH.md"><img src="https://img.shields.io/badge/Language-%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87-10b981?style=flat-square&labelColor=0f172a" alt="切换到简体中文" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/APK-Download%20v0.2.4-059669?style=flat-square&labelColor=0f172a&logo=android&logoColor=white" alt="Download v0.2.4 APK" /></a>
  <a href="docs/ARCHITECTURE.md"><img src="https://img.shields.io/badge/Docs-Architecture-3b82f6?style=flat-square&labelColor=0f172a" alt="Dra Kernel Architecture" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/Audit-134%20Binaries-8b5cf6?style=flat-square&labelColor=0f172a" alt="134 Binary Provenance" /></a>
  <a href="ROADMAP.md"><img src="https://img.shields.io/badge/Plan-Roadmap-f59e0b?style=flat-square&labelColor=0f172a" alt="Roadmap" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/github/v/release/bilimamaqiu/Drawork?style=flat-square&label=Release&color=10b981&labelColor=1e293b&logo=github" alt="Latest Release" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=Android%20CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/bilimamaqiu/Drawork?style=flat-square&label=License&color=6366f1&labelColor=1e293b" alt="License Apache-2.0" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="Total Downloads" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=flat-square&label=Stars&color=eab308&labelColor=1e293b&logo=github" alt="GitHub Stars" /></a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3ddc84?style=flat-square&labelColor=1e293b&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/CPython-3.13.9-3b82f6?style=flat-square&labelColor=1e293b&logo=python&logoColor=white" alt="CPython 3.13.9" />
  <img src="https://img.shields.io/badge/Node.js-26.10%20V8-22c55e?style=flat-square&labelColor=1e293b&logo=nodedotjs&logoColor=white" alt="Node.js 26.10.0" />
  <img src="https://img.shields.io/badge/Git-Eclipse%20JGit-f59e0b?style=flat-square&labelColor=1e293b&logo=git&logoColor=white" alt="Eclipse JGit" />
  <img src="https://img.shields.io/badge/Tools-51%20Local%20%2B%20MCP-ec4899?style=flat-square&labelColor=1e293b" alt="51 Local Tools + MCP" />
</p>

</div>

---

> [!IMPORTANT]
> **Not a thin chat wrapper glued to a cloud server.**
> **Drawork** compiles the entire autonomous AI Agent and its execution engine (**`Dra Kernel`**) directly into an Android APK — bring your own API key (or local Ollama) and let your phone write & execute real Python/Node.js code, audit Excel/PDFs, track Git diffs, roll back mistakes in one tap, and run multi-model `/multi` races offline-capable.

<table>
  <tr>
    <td width="50%" valign="top">
      <strong>Embedded 64-bit Multi-Language Kernel</strong><br />
      Ships real <b>CPython 3.13.9</b> (dynamic <code>pylibs/</code> wheels), <b>Node.js 26.10.0</b> (Javet V8 + SHA-512 npm installer), <b>Eclipse JGit</b>, and <code>aarch64</code> toybox — executing directly on device.
    </td>
    <td width="50%" valign="top">
      <strong>Fail-Closed Safety &amp; 1-Tap Rollback</strong><br />
      Irreversible actions (<code>delete_file</code> / pay / send / uninstall) &amp; external untrusted taint strip batch auto-allow; <code>TurnCheckpointStore</code> snapshots workspaces before every turn.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <strong>Pure BYOK Vault + Zero Telemetry</strong><br />
      Keys live exclusively inside hardware-backed <b>AndroidKeyStore</b> (<code>AES/GCM/NoPadding</code>). Zero login walls, zero analytics SDKs, zero backend relays.
    </td>
    <td width="50%" valign="top">
      <strong>Parallel <code>@Subagents</code> &amp; <code>/multi</code></strong><br />
      Dispatch Python + Node.js subagents side-by-side or race DeepSeek, OpenAI, Claude, Gemini &amp; Ollama in parallel inside one turn.
    </td>
  </tr>
</table>

---

## Live On-Device Demos (`Xiaomi M2012K11AC · Android 13` & `OnePlus 15 · Android 17`)

> **Device Compatibility**: Verified on physical **`Xiaomi M2012K11AC` (Android 13)** and **`OnePlus 15` (Android 17)** — **theoretically supports all Android 8.0+ devices** (`API 26+` · `arm64-v8a` & `x86_64`). Recordings below were captured directly on signed **Drawork `v0.2.4`** (`DeepSeek V4.1 Flash`, zero post-editing):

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
    <td><b>CPython 3.13</b> computes metrics locally, exports a verified <code>.xlsx</code> workbook, renders Unified Diff, and reverts cleanly via <code>TurnCheckpointStore</code>.</td>
    <td>Dispatches 2 parallel subagents concurrently using embedded <b>Node.js 26.10.0</b> (<code>BigInt</code>) and <b>CPython 3.13.9</b> in ~2s tool execution.</td>
    <td>Destructive actions (<code>delete_file</code> / pay / send / uninstall) strip batch auto-allow and lock down to single-shot <b>Allow once</b> or <b>Deny</b>.</td>
  </tr>
</table>
</div>

---

## UI & Runtime Showcase

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/media/en/ui_welcome_byok_en.png" width="185" alt="BYOK First-Run Welcome" /><br /><sub><b>Zero-Key Welcome &amp; Demos</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_dark_en.png" width="185" alt="OLED Dark Mode" /><br /><sub><b>OLED Dark Mode &amp; Subagents</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_usage_en.png" width="185" alt="Live Usage Telemetry" /><br /><sub><b>TTFT 435 ms · 234.6 tok/s</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_subagent_drawer_en.png" width="185" alt="Node.js Subagent Execution Drawer" /><br /><sub><b>Subagent Drawer (<code>run_js</code> BigInt)</b></sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/en/ui_diag_bench_en.png" width="185" alt="On-Device Runtime Self-Check" /><br /><sub><b>CPython 3.13 + Node 26 Check</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_taint_gate_en.png" width="185" alt="Untrusted Input Taint Guard" /><br /><sub><b>External Taint Prompt Guard</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_at_picker_en.png" width="185" alt="Quick Subagent Picker" /><br /><sub><b>Instant <code>@</code> Specialist Picker</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_melotts_en.png" width="185" alt="On-Demand Offline MeloTTS" /><br /><sub><b>On-Demand 71 MB Voice</b></sub></td>
  </tr>
</table>
</div>

---

## Download & Signature Verification (`v0.2.4`)

Official signed builds are published solely on [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) (keeping the latest 3 signed historical releases, also browsable directly inside **Me -> Check for Updates**):

| Artifact | Target Devices | Size | Direct Download |
| :--- | :--- | ---: | :--- |
| **`Drawork-0.2.4-arm64-stable.apk`** | All modern Android 8.0+ phones &amp; tablets (`arm64-v8a` · verified on Xiaomi Android 13 &amp; OnePlus 15 Android 17) | 64.9 MB | [**Download Recommended**](https://github.com/bilimamaqiu/Drawork/releases/download/v0.2.4/Drawork-0.2.4-arm64-stable.apk) |
| **`Drawork-0.2.4-x86_64-stable.apk`** | Android Emulators / WSA (`x86_64`) | 67.6 MB | [Download x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v0.2.4/Drawork-0.2.4-x86_64-stable.apk) |
| **`Drawork-0.2.4-universal-stable.apk`** | Dual-ABI fallback (`arm64` + `x86_64`) | 153.3 MB | [Download Universal](https://github.com/bilimamaqiu/Drawork/releases/download/v0.2.4/Drawork-0.2.4-universal-stable.apk) |

> [!NOTE]
> All ABI splits include the **100% full kernel** (CPython 3.13.9, Node.js 26.10.0, JGit, Sherpa-ONNX, 51 tools). Verify checksums via [`SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v0.2.4/SHA256SUMS) and confirm signing certificate SHA-256 matches `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`. All 134 bundled prebuilt binaries are audited in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md).

---

## Dra Kernel Architecture & Measured Benchmarks

> Full technical teardown, state machine & defense layers: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** ([中文版](docs/ARCHITECTURE_ZH.md))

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

| Benchmark (`Xiaomi M2012K11AC · Android 13 · aarch64`) | Measured Result |
| :--- | :--- |
| **Cold Start (`am start -W`)** | **`271 – 406 ms`** (`LaunchState: COLD`) |
| **Release APK Size (`arm64-v8a`)** | **`64.9 MiB`** (`68,004,283 bytes`), **58% smaller** than universal (`153.3 MiB`) |
| **Embedded CPython &amp; Node.js** | **`Python 3.13.9`** (`15 / 15` core modules) + **`Node.js 26.10.0`** (`Javet`), parallel subagents **~2s** |
| **Live Streaming (`DeepSeek V4.1 Flash`)** | **`TTFT: 435 – 532 ms`**, **`234.6 – 346 tok/s`**, **`88% – 97%`** prompt cache hit |
| **Adaptive Hardware Profile** | Auto-tuned **`BALANCED`** (`concurrency=3`, `shell=20s`, `script=35s`) |

> Verified running end-to-end on **`Xiaomi M2012K11AC` (Android 13)** and **`OnePlus 15` (Android 17)**; theoretically supports **all Android 8.0+ devices** (`API 26+` · `arm64-v8a` & `x86_64`).

---

## Why Drawork vs. Cloud AI Apps

| Capability | Drawork (`On-Device`) | Typical Mobile Cloud Chat Apps |
| :--- | :--- | :--- |
| **Execution Kernel** | Runs natively on Android (Kotlin + CPython 3.13 + Node.js 26 + JGit) | Server-hosted or chat-only |
| **API Key Vault** | Hardware-backed `AndroidKeyStore (AES-256-GCM)` on device | Account-bound / server-side |
| **Launch Permissions** | Notifications only; sensitive permissions explain why before asking | Upfront or opaque prompts |
| **Irreversible / Injection Guard** | Single-shot hard confirmation &amp; external web/doc taint badges | Rare or missing |
| **Turn Undo** | Pre-turn workspace snapshots (`1-tap rollback`) | Manual copy-paste |
| **`/multi` Model Race** | Streams 2+ BYOK models concurrently side-by-side in one turn | Single model per chat |
| **Telemetry** | Zero telemetry; sanitized offline crash bundle only | Analytics / account tracking |

---

## First-Run Onboarding (3 Steps, Zero Sign-Up)

1. **Install `Drawork-0.2.4-arm64-stable.apk`**: Only system **Notifications** permission is asked on launch. Preview built-in **keyless demos** (`Excel`, `/multi`, `Video Breakdown`) immediately.
2. **Import Your Key (`BYOK`)**: Tap **Add Key ->** with presets for **DeepSeek**, **OpenAI**, **Anthropic**, **Google Gemini**, **Kimi**, **GLM**, **Qwen**, **MiniMax**, **Grok**, **OpenRouter**, or local **Ollama / LM Studio**.
3. **Run Real On-Device Workflows**: Audit `.xlsx`/`.pdf`/`.docx` locally with Python 3.13, dispatch parallel `@CodeReviewer`/`@DataChecker` subagents, dissect videos with native frame grids, or automate apps via Accessibility &amp; floating DOM mini-browser.

<details>
<summary><strong>Explore All 51 Built-in Local Tools Across 8 Domains (+ Dynamic MCP)</strong></summary>

| Domain | Count | Tools |
| :--- | :---: | :--- |
| **Files &amp; Git** | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` (`JGit`) |
| **Web &amp; Video Breakdown** | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN &amp; GitHub), `download_job`, `video_analyze`, `video_fastlook` |
| **Native Runtimes &amp; Frames** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js v26), `shell`, `calc`, `now`, `video_extract_frames` |
| **Docs &amp; Spreadsheets** | 2 | `read_table` (CSV/TSV/XLSX) &amp; `export_file` (`CSV`, `XLSX`, `DOCX`, `PDF`, `MD`) |
| **Memory &amp; Clarification** | 5 | `memory_save`, `memory_get` (BM25), `memory_list` (`[[wikilink]]` graph), `memory_delete`, `ask_user` |
| **Planning &amp; Decision** | 3 | `todo_write`, `score_options`, `expert_panel` |
| **Subagents &amp; Schedules** | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| **UI Control, Browser &amp; MCP** | 8 | `quick_app_action`, `computer_control`, `browser_control`, `desktop_ground`, `desktop_recover`, `install_tool`, `remove_tool`, `mcp_call` |

</details>

---

## FAQ

<details>
<summary><strong>Does Drawork collect my API keys or chat history?</strong></summary>

No. Drawork contains zero backend telemetry, tracking SDKs, or cloud relays. API keys are encrypted locally via `AndroidKeyStore` (`AES/GCM/NoPadding`) and sent solely to the endpoints you configure.
</details>

<details>
<summary><strong>Why aren't Accessibility or All-Files permissions requested at startup?</strong></summary>

Only **Notifications** permission is asked at startup. Sensitive capabilities explain why they are needed and what continues working without them before opening Android settings.
</details>

<details>
<summary><strong>How do I verify an APK before installing?</strong></summary>

Compare `sha256sum` against `SHA256SUMS` and run `apksigner verify --print-certs Drawork-0.2.4-arm64-stable.apk` to verify certificate SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`.
</details>

---

## Build from Source &amp; Contribute

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
cd app
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
```

- **Architecture &amp; Benchmarks**: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) · [中文解析](docs/ARCHITECTURE_ZH.md)
- **Governance &amp; Releases**: [CONTRIBUTING.md](CONTRIBUTING.md) · [DEPENDENCIES.md](DEPENDENCIES.md) · [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) · [CHANGELOG.md](CHANGELOG.md)

> [!TIP]
> Licensed under **[Apache License 2.0](LICENSE)**. If having a real autonomous AI kernel in your pocket helps you, consider giving **Drawork** a **Star**!
