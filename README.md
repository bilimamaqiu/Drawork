<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner.png" width="880" alt="Drawork — Local-First AI Workspace for Android" />
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/Download_APK-v0.3.3-059669?style=for-the-badge&logo=android&logoColor=white&labelColor=064e3b" alt="Download v0.3.3 APK" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="Star on GitHub" /></a>
  <a href="README_ZH.md"><img src="https://img.shields.io/badge/%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87-0284c7?style=for-the-badge" alt="切换到简体中文" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="Total Downloads" /></a>
  <a href="docs/quickstart/README.md"><img src="https://img.shields.io/badge/Quickstart-5%20min-10b981?style=flat-square" alt="5-Minute Quickstart" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/Evidence-Verified-3b82f6?style=flat-square" alt="Verified Evidence" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/138%20Binaries-8b5cf6?style=flat-square" alt="138 Binary Provenance" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/Security-Threat%20Model-64748b?style=flat-square" alt="Security Policy" /></a>
</p>

<h3>Drawork is a local-first AI workspace for Android, combining multi-model agents with a native on-device execution kernel.</h3>
<p><sub>Open-source Android workspace by <b>Darwork</b> (<code>Apache-2.0</code> · Official signed releases hosted solely on <code>bilimamaqiu/Drawork</code>).</sub></p>

<p>
  <a href="#download--signature-verification-v033"><b>Download APK (Lite / Full)</b></a> &nbsp;·&nbsp;
  <a href="docs/media/drawork_showcase_landscape.mp4"><b>Watch 60s Showcase (MP4)</b></a> &nbsp;·&nbsp;
  <a href="docs/evidence/README.md"><b>Verified Evidence &amp; Tests</b></a> &nbsp;·&nbsp;
  <a href="docs/ARCHITECTURE.md"><b>Dra Kernel Architecture</b></a>
</p>

</div>

---

- **Headless Isolated Multi-Backend Engine (Zero Terminal UI!)**: Runs unmodified official **OpenAI Codex CLI**, **DeepSeek DSH (`@deepseek-ai/dsh`)**, **Google Antigravity (`agy`)**, and **Claude Code CLI** inside per-backend isolated rootless **Debian 12 (ARM64 PRoot)** slots (`/var/drawork/backends/{codex,dsh,agy,claude}`) — zero root, zero Termux, zero Shizuku, with live inline visual auth cards inside chat, smart Floating Mini-Browser / System Browser OAuth, and automatic account model sync.
- **100% Native Drawork Chat UI & Authentic Brand Icons**: Switch between **Drawork**, **Codex**, **DSH**, **agy**, and **Claude** mid-chat with zero lag; Composer capsule, top status pill, and reply headers automatically update to each backend's official brand icon and account models while keeping per-session isolation.
- **Dual Edition Packages (`Lite` vs `Full All-in-One`) + Dual Mirrors**: Pick **Lite** (`~70 MB`, on-demand progress-bar setup with 1-tap **Auto / China / Global** mirrors) or **Full All-in-One** (`arm64-v8a`, pre-bundling **Debian 12 + Node.js 26.15 + official DSH + Codex + `agy` + Claude** completely offline with automatic first-boot initialization).
- **Zero-PC Wireless ADB + Dual-Engine Phone-use**: Ships **42 zero-permission Android Intent / DeepLink actions + Stealth WebView** out of the box alongside built-in local Wireless ADB / Shizuku VirtualDisplay acceleration.
- **Public `/sdcard/Download/Drawork/` Mirror & Zero-Block Full Access**: Deliverables written by Drawork or official backends auto-mirror to `/sdcard/Download/Drawork/<workspace>/` (`MediaStore.Downloads` compatible across Android 10–17), while **Full Access** strictly protects only private keystore/db files.
- **Pure BYOK Cryptographic Vault & Rollback**: Zero vendor telemetry; credentials isolated in **AndroidKeyStore (`AES/GCM/NoPadding`)**, resumable `KernelTaskStore`, and one-tap `TurnCheckpointStore` rollbacks.

---

## Live On-Device Demos & 60s Showcase

> [!TIP]
> **[▶ Watch Drawork 1080p Showcase (`docs/media/drawork_showcase_landscape.mp4`, 5.88 MB)](docs/media/drawork_showcase_landscape.mp4)** — End-to-end walkthrough of `CPython 3.13` Excel synthesis, `JGit` diff/rollback, `/multi` subagents, auto-proxy, and verified `SHA256SUMS` updates.

> **Compatibility Scope**: **Verified** on `Xiaomi M2012K11AC` (Android 13, `arm64-v8a`), **Partially Verified** on `OnePlus 15` (Android 17), **CI-Built** for `x86_64` emulators, **Theoretical Baseline** for `Android 8.0–17 (API 26+)`. See [Device Matrix](docs/device-matrix/README.md) and [Known Limitations](docs/known-limitations/README.md).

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
    <td><b>CPython 3.13</b> exports a verified <code>.xlsx</code> workbook, renders Unified Diff, and reverts cleanly via <code>TurnCheckpointStore</code>.</td>
    <td>Dispatches 2 parallel subagents concurrently using <b>Node.js 26.10.0</b> (<code>BigInt</code>) and <b>CPython 3.13.9</b> in ~2s.</td>
    <td>Destructive actions (<code>delete_file</code> / pay / send / uninstall) strip auto-allow and lock down to <b>Allow once</b> or <b>Deny</b>.</td>
  </tr>
</table>
</div>

<details>
<summary><strong>Explore All 8 On-Device UI &amp; Runtime Screenshots</strong></summary>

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

</details>

---

## Download & Signature Verification (`v0.3.3`)

> [!IMPORTANT]
> **Two Package Editions Released on `v0.3.3` (Choose the Right APK)**:
> - **Recommended for most phones — `Lite`**: Lightweight APK with full **CPython 3.13 + Node.js 26 + JGit + Sherpa-ONNX + Dual Phone-use + PRoot runtime**; installs Debian 12 + official backends on demand with progress bar & China/Global mirror switcher.
> - **All-in-One Offline — `Full` (`arm64-v8a`)**: Pre-bundles **Debian 12 ARM64 + Node.js `v26.15.0` + official `@deepseek-ai/dsh` + `Codex` + `Antigravity (agy)` + `Claude Code`** completely offline inside the APK and auto-initializes on first boot with zero manual steps.

Official signed builds are published solely on [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) (retaining latest 3 signed releases: `v0.3.3`, `v0.3.2`, `v0.3.0`; also browsable inside **Me -> Check for Updates**):

| Artifact | Edition & Built-in Stack | Target Devices | Size | Direct Download |
| :--- | :--- | :--- | :---: | :--- |
| **`Drawork-0.3.3-lite-arm64-stable.apk`** | **Lite** — Python + Node + JGit + PRoot (on-demand backends) | Physical Android 8.0–17 phones (`arm64-v8a`) | **`~68.7 MB`** | [**Download Lite (Recommended)**](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-lite-arm64-stable.apk) |
| **`Drawork-0.3.3-full-arm64-stable.apk`** | **Full Offline All-in-One** — Lite + **Debian 12 + Node 26 + DSH + Codex + `agy` + Claude** | Physical ARM64 phones wanting 100% offline zero-install | **`~679 MB`** | [**Download Full All-in-One**](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-full-arm64-stable.apk) |
| **`Drawork-0.3.3-lite-x86_64-stable.apk`** | **Lite** (`x86_64`) | PC Android Emulators / WSA | **`~71.3 MB`** | [Download x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-lite-x86_64-stable.apk) |
| **`Drawork-0.3.3-lite-universal-stable.apk`** | **Lite Universal** (`arm64` + `x86_64`) | Dual-ABI fallback | **`~157 MB`** | [Download Universal](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-lite-universal-stable.apk) |

> [!NOTE]
> Verify `SHA256SUMS` ([`v0.3.3 SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/SHA256SUMS)) and signing cert SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`. All 138 bundled binaries are audited in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md).

---

## Verified Evidence, Benchmarks & Architecture

> Reproducible ADB commands, instrumentation logs & JaCoCo coverage report: **[docs/evidence/README.md](docs/evidence/README.md)** · Architecture teardown: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**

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

| Verification Item (`Xiaomi M2012K11AC · Android 13 · v0.2.7+`) | Directly Observed Result |
| :--- | :--- |
| **Cold Start (`am start -W`, `v0.2.7` release)** | **`292 ms`** (`LaunchState: COLD`; `265 ms` on `v0.2.6`) |
| **Rendered Memory (`dumpsys meminfo`, `v0.2.7`)** | **`94,171 KB` (~`92.0 MB`) TOTAL PSS** (`88,548 KB` RSS) |
| **Unit Tests (`:app:testLiteDebugUnitTest`, `v0.3.3`)** | **`102 / 102` passing** across 12 suites (`zh-CN` & `en-US` locales, including `AuditSecurityAndStabilityTest`) |
| **Isolated Official Multi-Backends (`Xiaomi M2012K11AC`)** | **`Debian 12.15` + `Node v26.15.0` + `DSH` + `Codex 0.178.0` + `agy 1.6.0` + `Claude 2.1.352`** pinned in `scripts/full-backends-lock.json` & live-verified on device (real DSH account login + `deepseek-flash` reply) |
| **On-Device Smoke (`androidTest`, `v0.2.6`)** | **`3 / 3` passing** in `7.247s` (`DraworkSmokeAndroidTest`) |
| **Binary Audit (`verify-binaries`)** | **`138 / 138` exact-set verified** against [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) |

<details>
<summary><strong>Compare Drawork vs. Cloud Chat Apps &amp; Explore All 52 Built-in Tools</strong></summary>

### Drawork vs. Cloud Mobile Chat Apps

| Capability | Drawork (`Local-First`) | Typical Mobile Cloud Chat Apps |
| :--- | :--- | :--- |
| **Execution Kernel** | Runs natively on Android (Kotlin + CPython 3.13 + Node.js 26 + JGit) | Server-hosted or chat-only |
| **API Key Vault** | Hardware-backed `AndroidKeyStore (AES-256-GCM)` on device | Account-bound / server-side |
| **Launch Permissions** | Notifications only; sensitive permissions explain why before asking | Upfront or opaque prompts |
| **Irreversible / Injection Guard** | Single-shot hard confirmation &amp; external web/doc taint badges | Rare or missing |
| **Turn Undo** | Pre-turn workspace snapshots (`1-tap rollback`) | Manual copy-paste |
| **`/multi` Model Race** | Streams 2+ BYOK models concurrently side-by-side in one turn | Single model per chat |
| **Telemetry** | Zero telemetry; sanitized offline crash bundle only | Analytics / account tracking |

### All 52 Built-in Local Tools Across 8 Domains (+ Dynamic MCP)

| Domain | Count | Tools |
| :--- | :---: | :--- |
| **Files &amp; Git** | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` (`JGit`) |
| **Web &amp; Video Breakdown** | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN &amp; GitHub), `download_job`, `video_analyze`, `video_fastlook` |
| **Native Runtimes &amp; Frames** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js v26), `shell`, `calc`, `now`, `video_extract_frames` |
| **Docs &amp; Spreadsheets** | 2 | `read_table` (CSV/TSV/XLSX) &amp; `export_file` (`CSV`, `XLSX`, `DOCX`, `PDF`, `MD`) |
| **Memory &amp; Clarification** | 5 | `memory_save`, `memory_get` (BM25), `memory_list` (`[[wikilink]]` graph), `memory_delete`, `ask_user` |
| **Planning &amp; Decision** | 3 | `todo_write`, `score_options`, `expert_panel` |
| **Subagents &amp; Schedules** | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| **UI Control, Browser &amp; MCP** | 9 | `quick_app_action`, `computer_control`, `phone_use`, `browser_control`, `desktop_ground`, `desktop_recover`, `install_tool`, `remove_tool`, `mcp_call` |

</details>

---

## Documentation, Security & Community

- **Getting Started**: [5-Minute Quickstart](docs/quickstart/README.md) · [Device Matrix](docs/device-matrix/README.md) · [Known Limitations](docs/known-limitations/README.md)
- **Trust & Verification**: [Verified Evidence](docs/evidence/README.md) · [Security & Threat Model](SECURITY.md) · [Dependencies](DEPENDENCIES.md) · [Third-Party Notices](THIRD_PARTY_NOTICES.md)
- **Community & Build**: [Support & FAQ](SUPPORT.md) · [Contributing](CONTRIBUTING.md) · [Code of Conduct](CODE_OF_CONDUCT.md) · [Roadmap](ROADMAP.md) · [Changelog](CHANGELOG.md)

<details>
<summary><strong>Build from Source Commands</strong></summary>

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
cd app
./gradlew :app:testDebugUnitTest :app:jacocoUnitTestReport :app:lintDebug :app:assembleDebugAndroidTest --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
```

</details>
