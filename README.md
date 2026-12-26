<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner.png" width="880" alt="Drawork — On-Device Android AI Kernel + 3 Isolated Official Backends" />
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/Official_Release-v1.0.6-12161C?style=for-the-badge&logo=android&logoColor=white&labelColor=0C0E12" alt="Download Drawork v1.0.6 Official APK" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="Star on GitHub" /></a>
  <a href="README_ZH.md"><img src="https://img.shields.io/badge/%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87-334155?style=for-the-badge" alt="切换到简体中文" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="Total Downloads" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/Tests-197%2F197%20Passing-12161C?style=flat-square" alt="197/197 Passing Tests" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/Binaries-140%20Audited-475569?style=flat-square" alt="140 Audited Binaries" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/License-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0 + NO CLAUDE" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/Security-Threat%20Model-64748b?style=flat-square" alt="Security Policy" /></a>
</p>

<h3>An on-device Android AI execution kernel + 3 isolated official CLI backends in one monochrome Liquid Glass UI.</h3>
<p><sub>Source-available Android workspace by <b>Drawork</b> (<a href="LICENSE"><code>Apache-2.0</code></a> + <a href="LICENSE-NO-CLAUDE"><code>NO CLAUDE Addendum (Apache-2.0-NC-1.0)</code></a> · <a href="NOTICE"><code>NOTICE</code></a> · Bring your own API Key or official accounts · Sole official releases at <code>bilimamaqiu/Drawork</code>).</sub></p>

<p>
  <a href="#download--signature-verification-v106-official-release"><b>Download v1.0.6 Lite / Full APK</b></a> &nbsp;·&nbsp;
  <a href="#four-engines-one-native-workspace"><b>4-Engine Matrix</b></a> &nbsp;·&nbsp;
  <a href="#live-on-device-demos"><b>Live Demos</b></a> &nbsp;·&nbsp;
  <a href="#architecture--verified-evidence"><b>Architecture &amp; Evidence</b></a>
</p>

</div>

---

> [!IMPORTANT]
> **Drawork `v1.0.6` Official Release is Live!** Complete **Porcelain & Obsidian Liquid Glass v3** redesign (zero splash animation, zero bottom tab bar, floating rounded drawer, hand-drawn greeting faces, **Configure your API Key** setup wizard), **true token-by-token live streaming across ALL backends** (including patched `dsh --profile sdk` `agent/assistant-stream` forwarding, OpenAI Responses SSE & Anthropic Messages SSE), and **Settings controls for Default Thinking Effort & Context Window Size**.

## Liquid Glass v3 On-Device Interface (Zero Status Bar)

> **Zero clutter, zero terminal windows, zero fake self-hosted models.** Drawork pairs a native Android execution kernel (**CPython 3.13 + Node.js 26 + JGit + 52 tools + Dual Phone-use**) with a rootless **Debian 12 ARM64** container hosting warm **OpenAI Codex**, **DeepSeek DSH (`dsh --profile sdk`)**, and **Antigravity** behind one calm native Jetpack Compose interface.

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/en/v3_onboarding_en.png" width="205" alt="Connect your AI Setup Wizard" /><br /><sub><b>Connect your AI</b><br />API Key, DSH, Codex, Antigravity &amp; Local</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_home_day_en.png" width="205" alt="Day Mode Home Screen" /><br /><sub><b>Porcelain Day Home</b><br />Hand-drawn faces &amp; 2 composer pills</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_model_picker_en.png" width="205" alt="Model & Thinking Picker Sheet" /><br /><sub><b>Model &amp; Thinking Sheet</b><br />4 full tabs + gliding effort bar</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_settings_en.png" width="205" alt="4-Group Settings Screen" /><br /><sub><b>4-Group Settings</b><br />Effort, Context Window &amp; Dev toggle</sub></td>
  </tr>
</table>
</div>

<details>
<summary><strong>Explore More Real On-Device Screens (Obsidian Night, Floating Drawer, Models &amp; Permission Sheet)</strong></summary>

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/en/v3_home_night_en.png" width="200" alt="Obsidian Night Home" /><br /><sub><b>Obsidian Night Home</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_drawer_en.png" width="200" alt="Floating Glass Drawer" /><br /><sub><b>Floating Drawer Island</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_models_en.png" width="200" alt="Models & Engines Screen" /><br /><sub><b>Models &amp; Effort Chips</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_access_sheet_en.png" width="200" alt="Execution Permission Sheet" /><br /><sub><b>Execution Access Sheet</b></sub></td>
  </tr>
  <tr>
    <td align="center" width="25%"><img src="docs/media/en/v3_settings_night_en.png" width="200" alt="Obsidian Night Settings" /><br /><sub><b>Obsidian Night Settings</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_chat_dsh_en.png" width="200" alt="Live DeepSeek DSH Streaming Chat" /><br /><sub><b>Live DSH Streaming Turn</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_effort_dialog.png" width="200" alt="Default Thinking Effort Dialog" /><br /><sub><b>Thinking Effort Control</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_context_dialog.png" width="200" alt="Context Window Size Dialog" /><br /><sub><b>Context Window Presets</b></sub></td>
  </tr>
</table>
</div>

</details>

---

## Core Highlights

- **Monochrome Liquid Glass v3 & Zero-Learning-Curve UX**: Instant launch (no splash animation), no bottom navigation bar, floating rounded session drawer, `☰ | Title | ⚙` top bar, hand-drawn greeting faces, **only 2 composer pills** (`[Engine · Model]` + `[Permission Shield]`), merged 4-group Settings, and a default-OFF **Developer details** toggle.
- **True Token-by-Token Streaming Across ALL Backends**:
  - **DeepSeek DSH (`dsh --profile sdk`)**: Idempotent patch forwarding `agent/assistant-stream` `text-delta` & `reasoning-delta` frames live as `session.stream` notifications (zero duplication when `assistant/message` settles), verified live mid-generation on physical hardware.
  - **OpenAI Codex (`codex app-server`) & Antigravity**: Persistent warm JSON-RPC / `stream-json` workers with automatic `session/resume`, conflict alias retry, and transparent one-shot CLI fallback.
  - **API Key / Local Endpoints (`ModelByokGateway`)**: Real SSE streaming across OpenAI Chat Completions, OpenAI Responses (`/responses`), and Anthropic-compatible Messages (`/messages`) with idle watchdogs and seamless `24ms` UI flush coalescing.
- **Configurable Thinking Effort & Context Window**: Directly tune **Default thinking effort** (`Auto / Low / Medium / High` or model-reported tiers) and **Context window size** (`Auto / 32K / 64K / 128K / 256K / 512K / 1M` + custom token cap & optional max output cap) in **Settings → AI & Models**, synced live with the composer model sheet and `ContextCompactor` budget (up to `1.5M` chars).
- **Native On-Device Execution Kernel**: Ships **CPython 3.13.9 (JNI)**, **Node.js 26.10 (Javet V8)**, **Eclipse JGit**, **Sherpa-ONNX offline ASR/TTS**, **52 local tools + MCP**, `AskUserQuestion` interactive cards, `/multi` parallel model races, `@Subagents`, 3-tier isolated `MemoryStore` with secret redaction, and 1-tap `TurnCheckpointStore` rollback.
- **Fail-Closed Security & Hardware Vault**: Zero telemetry and zero self-hosted model claims. All API Keys and official CLI credentials stay inside `ByokVaultCrypto` (**AndroidKeyStore AES-256-GCM `v1:`**, fail-closed memory-only fallback, `0600` state files), backed by **`197 / 197`** passing unit tests, **0-error** Android Lint (`abortOnError = true`), and **`140`** exact-set audited binaries.

---

## Four Engines, One Native Workspace

Switch freely mid-conversation with per-session isolation, authentic brand icons, and automatic cross-backend context bridging:

| Engine | Official Runtime / Package (`full-backends-lock.json`) | Isolation Slot | Authentication | Best For |
| :--- | :--- | :--- | :--- | :--- |
| **API Key (BYOK)** | Native Kotlin + CPython 3.13 + Node 26 + JGit + 52 Tools | Android App Sandbox | Configure your own API Key (`DeepSeek / OpenAI / Gemini / Ollama / LM Studio`) | Full local tools, Excel/PDF synthesis, `/multi`, `@Subagents`, Phone-use, Rollback |
| **OpenAI Codex** | `@openai/codex@0.178.0-linux-arm64` (official `aarch64` binary) | `/var/drawork/backends/codex/home` | Official Browser OAuth or live-verified `OPENAI_API_KEY` | Official OpenAI agentic coding & account-synced Codex models |
| **DeepSeek DSH** | `@deepseek-ai/dsh@0.3.0-rc.4` (warm `dsh --profile sdk` + live stream patch) | `/var/drawork/backends/dsh/home` | Official Mini-Browser Sign-In (`deepseek-account`) or live-verified `DEEPSEEK_API_KEY` | Fast warm DeepSeek Harness CLI & live-streaming account models |
| **Antigravity** | `agy@1.6.0` (`linux_arm64`) | `/var/drawork/backends/agy/home` | Official Browser OAuth + PKCE code or live-verified `GEMINI_API_KEY` | Official Antigravity CLI workflows with auto-folded effort variants |

> [!NOTE]
> **License Notice (`Apache-2.0-NC-1.0`)**: Drawork is distributed under standard [Apache License 2.0](LICENSE) together with the [NO CLAUDE Addendum](LICENSE-NO-CLAUDE) and [NOTICE](NOTICE) (source-available). Anthropic/Claude models, APIs, SDKs, and agent workflows are excluded from license grants and removed from Drawork.

---

## Live On-Device Demos

> **Compatibility Scope**: **Verified** on `Xiaomi M2012K11AC` (Android 13, `arm64-v8a`), **Partially Verified** on `OnePlus 15` (Android 17), **CI-Built** for `x86_64` emulators, **Theoretical Baseline** for `Android 8.0–15 (API 26+, targetSdk 35)`. See [Device Matrix](docs/device-matrix/README.md) & [Known Limitations](docs/known-limitations/README.md).

<div align="center">
<table>
  <tr>
    <th width="25%">1. Live DSH Streaming Turn</th>
    <th width="25%">2. Diff Audit &amp; 1-Tap Rollback</th>
    <th width="25%">3. Parallel Node + Python Subagents</th>
    <th width="25%">4. Irreversible Action Hard Gate</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/en/demo_dsh_streaming_en.gif" width="190" alt="Live DeepSeek DSH Streaming Turn" /></td>
    <td align="center"><img src="docs/media/en/demo_python_rollback_en.gif" width="190" alt="Diff Audit and Rollback Demo" /></td>
    <td align="center"><img src="docs/media/en/demo_subagents_en.gif" width="190" alt="Parallel Subagents Demo" /></td>
    <td align="center"><img src="docs/media/en/demo_safety_gate_en.gif" width="190" alt="Irreversible Hard Gate Demo" /></td>
  </tr>
  <tr>
    <td>Warm <b>DeepSeek DSH</b> streams live reasoning &amp; code tokens with zero duplication and exact step tracking.</td>
    <td><b>CPython 3.13</b> builds a verified <code>.xlsx</code> workbook, renders Unified Diff, and reverts cleanly via <code>TurnCheckpointStore</code>.</td>
    <td>Dispatches concurrent <b>Node.js 26</b> (<code>BigInt</code>) and <b>CPython 3.13</b> subagents in ~2s with isolated drawers.</td>
    <td>Destructive actions (<code>delete_file</code> / pay / send / uninstall) strip auto-allow and force <b>Allow once</b> or <b>Deny</b>.</td>
  </tr>
</table>
</div>

> **[▶ Watch 42s On-Device `v1.0.6` Liquid Glass v3 Showcase MP4 (`docs/media/drawork_showcase_landscape.mp4`, 1.2 MB)](docs/media/drawork_showcase_landscape.mp4)** — Real status-bar-free recordings covering live **DeepSeek DSH** streaming, **CPython 3.13** Diff & Rollback, parallel **Node.js 26 + CPython 3.13** subagents, and the irreversible `delete_file` hard gate.

---

## Download & Signature Verification (`v1.0.6` Official Release)

> [!IMPORTANT]
> **Choose Your Edition (`Lite` vs `Full`)**:
> - **`Lite` (Recommended for most phones)**: Bundles **CPython 3.13 + Node.js 26 + JGit + Sherpa-ONNX + Dual Phone-use + PRoot engine**; installs Debian 12 and official backends on demand with progress bars & 1-tap `Auto / Mirror / Official` download line selection.
> - **`Full All-in-One` (`arm64-v8a`)**: Pre-bundles **Debian 12 ARM64 + Node.js `v26.15.0` + official DSH + Codex (+ GPT-6 `codex-code-mode-host` & `rg`) + Antigravity** completely offline inside the APK and auto-initializes on first launch.

Official signed builds are published solely on [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) (retaining the latest 3 signed releases: `v1.0.6`, `v1.0.5`, `v1.0.4`; in-app **Settings → Check for Updates** auto-matches your installed `Lite` or `Full` edition):

| Artifact | Edition & Built-in Stack | Target Devices | Direct Download |
| :--- | :--- | :--- | :--- |
| **`Drawork-1.0.6-lite-arm64-stable.apk`** | **Lite** — Python + Node + JGit + PRoot (on-demand backends) | Physical Android 8.0–15 phones (`arm64-v8a`) | [**Download Lite (Recommended)**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/Drawork-1.0.6-lite-arm64-stable.apk) |
| **`Drawork-1.0.6-full-arm64-stable.apk`** | **Full Offline All-in-One** — Lite + **Debian 12 + Node 26 + DSH + Codex (`code-mode-host`) + Antigravity** | Physical ARM64 phones wanting 100% offline zero-install | [**Download Full All-in-One**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/Drawork-1.0.6-full-arm64-stable.apk) |
| **`Drawork-1.0.6-lite-x86_64-stable.apk`** | **Lite** (`x86_64`) | PC Android Emulators / WSA | [Download x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/Drawork-1.0.6-lite-x86_64-stable.apk) |
| **`Drawork-1.0.6-lite-universal-stable.apk`** | **Lite Universal** (`arm64` + `x86_64`) | Dual-ABI fallback | [Download Universal](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/Drawork-1.0.6-lite-universal-stable.apk) |

> [!NOTE]
> Verify [`v1.0.6 SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/SHA256SUMS) and signing cert SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24` via `apksigner verify --print-certs`. All **140** bundled binaries are audited in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md).

---

## Architecture & Verified Evidence

> Reproducible ADB commands, instrumentation logs & JaCoCo coverage: **[docs/evidence/README.md](docs/evidence/README.md)** · Deep architecture teardown: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**

```mermaid
flowchart TB
    UI["Jetpack Compose Native UI (Porcelain & Obsidian Liquid Glass v3 · Zero Terminal)\nConnect AI Wizard · Floating Drawer · Model & Effort Sheet · Hand-Drawn Faces · 4-Group Settings"]
    KERNEL["Dra Kernel & Orchestration\nAgentLoop · ContextCompactor (up to 1.5M chars) · /multi Parallel · @Subagents · MemoryStore · TurnCheckpointStore"]
    GATE["Fail-Closed Security & Vault\nByokVaultCrypto (AndroidKeyStore AES-256-GCM v1:) · 0600 State Scrub · AccessTier · External Taint · Irreversible Hard Gate"]
    RT["Embedded 64-bit Native Runtimes\nCPython 3.13.9 (JNI) · Node.js 26.10 (Javet) · Eclipse JGit · Sherpa-ONNX · Dual Phone-use (42 Intents + VirtualDisplay)"]
    PROOT["Rootless Debian 12 ARM64 PRoot Container (Host /Download Unbound)\nNode v26.15.0 + Isolated Homes: /var/drawork/backends/{codex, dsh, agy} + live session.stream"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> PROOT
    RT -->|Direct SSE BYOK API| LLM(("DeepSeek / OpenAI / Gemini\nOllama / LM Studio / Custom"))
    PROOT -->|Warm JSON-RPC & Live Streaming| CLI(("Official Codex / DSH\nAntigravity Accounts"))
```

| Verification Item (`Xiaomi M2012K11AC · Android 13`) | Directly Observed Result |
| :--- | :--- |
| **Unit Tests (`:app:testLiteDebugUnitTest`)** | **`197 / 197` passing** across 25 suites (`zh-CN` & `en-US`, incl. DSH `session.stream` live patch & non-duplication, `AskUserQuestion`, warm-pool recovery, effort variant folding, and 115-item audit guards) |
| **Android Lint (`:app:lintLiteDebug`)** | **`0` errors** (`abortOnError = true`) |
| **Binary Audit & Consistency Gate** | **`140 / 140` exact-set verified** ([BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)) + `check-docs-consistency` green |
| **Live Streaming On-Device (`M2012K11AC`)** | **Verified incremental frame-by-frame streaming** from warm `dsh --profile sdk` (`思考过程 923 → 1824` → live prose → `CODE 12 行` mid-stream → settled `CODE 16 行` with zero duplication) |
| **On-Device Core Smoke (`DraworkSmokeAndroidTest`)** | **`3 / 3` core smoke passing** in `2.206s` (instant cold launch, live `zh`/`en` Settings toggle, hardware KeyStore, & `AccessTier` hard-gates) |

<details>
<summary><strong>Explore All 52 Built-in Local Tools Across 8 Domains (+ Dynamic MCP)</strong></summary>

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
- **Trust & Architecture**: [Architecture Guide](docs/ARCHITECTURE.md) · [Verified Evidence](docs/evidence/README.md) · [License (`Apache-2.0`)](LICENSE) · [NO CLAUDE Addendum (`Apache-2.0-NC-1.0`)](LICENSE-NO-CLAUDE) · [NOTICE](NOTICE) · [Security & Threat Model](SECURITY.md) · [Dependencies](DEPENDENCIES.md) · [Third-Party Notices](THIRD_PARTY_NOTICES.md)
- **Community & Build**: [Support & FAQ](SUPPORT.md) · [Contributing](CONTRIBUTING.md) · [Code of Conduct](CODE_OF_CONDUCT.md) · [Roadmap](ROADMAP.md) · [Changelog](CHANGELOG.md)

<details>
<summary><strong>Build from Source Commands (<code>Lite</code> &amp; <code>Full</code> Flavors)</strong></summary>

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
bash scripts/check-docs-consistency.sh

# Build & verify Lite edition (default lightweight APK)
cd app
./gradlew :app:testLiteDebugUnitTest :app:lintLiteDebug :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"

# Optional: stage pinned offline Debian 12 + 3 official CLI backends and build Full edition (arm64-v8a)
cd ..
bash scripts/stage-full-backends.sh
cd app
./gradlew :app:assembleFullRelease --console=plain "-Dorg.gradle.jvmargs=-Xmx4096m"
```

</details>
