<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner.png" width="880" alt="Drawork v1.1.0 — 3D Lantern-Bot Drule Beta, Multi-Model Group Chat Beta & 4 Engines" />
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/Official_Release-v1.2.0-12161C?style=for-the-badge&logo=android&logoColor=white&labelColor=0C0E12" alt="Download Drawork v1.2.0 Official APK" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="Star on GitHub" /></a>
  <a href="README_ZH.md"><img src="https://img.shields.io/badge/%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87-334155?style=for-the-badge" alt="切换到简体中文" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="Total Downloads" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/Tests-214%2F214%20Passing-12161C?style=flat-square" alt="214/214 Passing Tests" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/Binaries-140%20Audited-475569?style=flat-square" alt="140 Audited Binaries" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/License-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0 + NO CLAUDE" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/Security-Threat%20Model-64748b?style=flat-square" alt="Security Policy" /></a>
</p>

<h3>True-alpha 3D Lantern-Bot <b>Drule</b> (Beta) · Multi-Model Group Chat (Beta) · 4 Engines &amp; Live Quotas.</h3>
<p><sub>Source-available Android workspace by <b>Drawork</b> (<a href="LICENSE"><code>Apache-2.0</code></a> + <a href="LICENSE-NO-CLAUDE"><code>NO CLAUDE Addendum (Apache-2.0-NC-1.0)</code></a> · <a href="NOTICE"><code>NOTICE</code></a> · Bring your own API Key or official accounts · Sole official releases at <code>bilimamaqiu/Drawork</code>).</sub></p>

<p>
  <a href="#download--signature-verification-v120-official-release"><b>Download v1.2.0 Lite / Full APK</b></a> &nbsp;·&nbsp;
  <a href="#v110-promo-showcase-inline--zero-download"><b>Watch Promo Inline</b></a> &nbsp;·&nbsp;
  <a href="#drule-beta--group-chat-beta-on-device-zero-status-bar"><b>On-Device Screens</b></a> &nbsp;·&nbsp;
  <a href="#four-engines-one-native-workspace"><b>4-Engine Matrix</b></a> &nbsp;·&nbsp;
  <a href="#architecture--verified-evidence"><b>Architecture &amp; Evidence</b></a>
</p>

</div>

---

> [!IMPORTANT]
> **Drawork `v1.2.0` Official Release is Live!** Full **P0 / P1 / P2 security, privacy & reliability audit closure**: **`Drule` refactored onto `AgentHarness`** with a dedicated **Backend & Model switcher inside `Atelier -> Compute`**, native **Android 16+ Live Updates** (`compileSdk = 36`, `ProgressStyle`, `android.requestPromotedOngoing`, `shortCriticalText`, opt-in promoted notification check), fail-closed `SkillSdkEngine` / `ByokStore` / `Drule` / `WebView` sandboxing, and refreshed status-bar-free `v1.2.0` `zh`/`en` captures from `OnePlus 15` (`Android 17`).

## `v1.1.0` Promo Showcase (Inline · Zero Download)

<div align="center">
  <img src="docs/media/en/drawork_promo_v110_en.gif" width="760" alt="Drawork v1.1.0 Promo Showcase: 3D Lantern-Bot Drule Beta, Multi-Model Group Chat Beta, Live Quotas & Status-Bar-Free On-Device Captures" />
  <br />
  <sub>Real status-bar-free captures from <code>OnePlus 15</code> (<code>Android 17</code>) · Plays automatically inline on GitHub, no download required</sub>
</div>

---

## `Drule Beta` & `Group Chat Beta` On-Device (Zero Status Bar)

> **Zero clutter, zero terminal windows, zero fake self-hosted models.** Drawork pairs a native Android execution kernel (**CPython 3.13 + Node.js 26 + JGit + 52 tools + Dual Phone-use**) with a rootless **Debian 12 ARM64** container inside one calm **Porcelain & Obsidian Liquid Glass v3** interface.

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/en/v110_drule_en.png" width="205" alt="Drule Beta Centered 3D Lantern-Bot" /><br /><sub><b>Drule <code>Beta</code> Home</b><br />Centered 3D bot, renaming &amp; frosted scrim</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v110_stage_en.png" width="205" alt="Full-Screen 3D Stage Front" /><br /><sub><b>3D Stage (Front)</b><br />360° drag-to-orbit, pinch-zoom &amp; 8 poses</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v110_group_en.png" width="205" alt="Multi-Backend Group Chat Beta" /><br /><sub><b>Group Chat <code>Beta</code></b><br />Unified <code>#seq</code> memory &amp; diff-only cards</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v110_compute_en.png" width="205" alt="Live 5h Weekly Monthly Quota Windows" /><br /><sub><b>Live Quota Windows</b><br />Codex monthly · Antigravity 5h / weekly</sub></td>
  </tr>
</table>
<p><sub>Note: All <code>v110_*_en.png</code> captures are real English UI screenshots from <code>OnePlus 15</code> (zero status bar; existing sample chat turns remain in the maintainer's original language).</sub></p>
</div>

<details>
<summary><strong>Explore More Real On-Device Screens (3D Back View, Atelier Workbench, Beta Drawer, Launch Screen &amp; Core EN Views)</strong></summary>

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/en/v110_stage_back_en.png" width="200" alt="3D Lantern-Bot Back View" /><br /><sub><b>3D Stage (Back Glow &amp; Laptop)</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v110_workbench_en.png" width="200" alt="Atelier Workbench 5 Tabs" /><br /><sub><b>Atelier Workbench (5 Tabs)</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v110_drawer_en.png" width="200" alt="Floating Drawer with Beta Badges" /><br /><sub><b>Drawer with Beta Badges</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v110_settings_en.png" width="200" alt="Settings Launch Screen Toggle" /><br /><sub><b>Launch Screen &amp; Island</b></sub></td>
  </tr>
  <tr>
    <td align="center" width="25%"><img src="docs/media/en/v110_home_en.png" width="200" alt="English Chat Home with Rollback" /><br /><sub><b>Chat &amp; Warm Engine (EN)</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_onboarding_en.png" width="200" alt="Connect your AI Setup Wizard" /><br /><sub><b>Connect your AI (EN)</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_home_night_en.png" width="200" alt="Obsidian Night Home EN" /><br /><sub><b>Obsidian Night Home (EN)</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v3_model_picker_en.png" width="200" alt="Model & Thinking Picker Sheet EN" /><br /><sub><b>Model &amp; Effort Sheet (EN)</b></sub></td>
  </tr>
</table>
</div>

</details>

---

## `v1.1.0` Core Highlights

- **True-Alpha 3D Matte Ceramic Lantern-Bot `Drule` (`Beta`)**:
  - Offline Three.js `lantern_bot_3d.html` renders via an **offscreen WebGL → 2D transparent WebP frame bridge** directly into native Compose `Image`, eliminating WebView/AdrenoVK compositor drops and white boxes.
  - **Centered Frameless Header**: Left `Menu`, centered `3D Lantern-Bot + Drule [Beta]` pill (rename freely in chat; tap to open the 5-tab `Journal / Guard / Compute / Rhythm / Memory` Atelier Workbench), right `Settings`. Strengthened top gradient scrim keeps scrolled messages clean behind the pill; left reply bubbles use the porcelain bot avatar and airy glass chrome.
  - **Interactive & Real Background Execution**: 360° drag-to-orbit with inertia, gravity eye-tracking parallax, 8 poses/props (wave, think, code, mail, browse, guard, happy, rest), tap-to-open full-screen 3D Stage & AI Avatar Studio; quiet notification inbox sync (zero whitelist/toast spam), auto-sizing Liquid-Glass `drule-view` HTML/SVG cards, 3-tier Sentinel approvals with Dynamic Island actions, exact in-process `Handler` timers + 15s foreground catch-up + `oneShot` reminders, ProGuard keeps, and zero raw `[tool] -> OK:` debug leaks.
- **Multi-Backend Group Chat (`Beta`)**:
  - Bring **OpenAI Codex, DeepSeek DSH, Antigravity, and Drule** into one shared `#seq` timeline with unified memory, add/remove members, per-member models & access tiers, `@mentions`, parallel/relay turns, attachments, and true live streaming.
  - Strictly uses real workspace snapshot diffs for `Turn outputs` (eliminating false mentioned-file lists), collapsed by default to one summary bar; fixed recursive inline parsing inside `**bold**` spans so nested backticks never leak verbatim.
- **Live Quota Windows & Global UX Polish**:
  - Fixed **Antigravity** login detection and surfaced live **OpenAI Codex (monthly)** and **Antigravity (5h / weekly)** quota meters with reset countdowns.
  - Unified `bottom_anchor`, keyboard-open auto-scroll, send-to-bottom, and anti-yank history reading (pure-SVG `↓ Latest` pill) across `Thread`, `GroupChatScreen`, and `DruleScreen`; inline `WebView` cards pass vertical drags through to `LazyColumn`, with root-stack `BackHandler` fixes and SVG `Lu` icons app-wide.
- **True Streaming, Native Kernel & Fail-Closed Security**:
  - **True token-by-token streaming across ALL backends** (`dsh --profile sdk` `agent/assistant-stream` patch, Codex / Antigravity warm pools, OpenAI Chat/Responses & Anthropic Messages SSE), **Default thinking effort**, and **Context window size** (up to `1.5M` chars).
  - Bundles **CPython 3.13.9 (JNI)**, **Node.js 26.10 (Javet V8)**, **Eclipse JGit**, **Sherpa-ONNX offline ASR/TTS**, **52 local tools + MCP**, `/multi`, `@Subagents`, and 1-tap `TurnCheckpointStore` rollback.
  - Zero telemetry and zero fake self-hosted models. Secrets stay in `ByokVaultCrypto` (**AndroidKeyStore AES-256-GCM `v1:`**, `0600` state files), verified by **`214 / 214`** unit tests, **0-error** Android Lint, and **`140`** audited binaries.

---

## Four Engines, One Native Workspace

Switch freely mid-conversation with per-session isolation, authentic brand icons, and automatic cross-backend context bridging:

| Engine | Official Runtime / Package (`full-backends-lock.json`) | Isolation Slot | Authentication | Best For |
| :--- | :--- | :--- | :--- | :--- |
| **API Key (BYOK)** | Native Kotlin + CPython 3.13 + Node 26 + JGit + 52 Tools | Android App Sandbox | Configure your own API Key (`DeepSeek / OpenAI / Gemini / Ollama / LM Studio`) | Full local tools, Excel/PDF synthesis, `/multi`, `@Subagents`, Phone-use, Rollback |
| **OpenAI Codex** | `@openai/codex@0.178.0-linux-arm64` (official `aarch64` binary) | `/var/drawork/backends/codex/home` | Official Browser OAuth or live-verified `OPENAI_API_KEY` | Official OpenAI agentic coding & live monthly quota tracking |
| **DeepSeek DSH** | `@deepseek-ai/dsh@0.3.0-rc.4` (warm `dsh --profile sdk` + live stream patch) | `/var/drawork/backends/dsh/home` | Official Mini-Browser Sign-In (`deepseek-account`) or live-verified `DEEPSEEK_API_KEY` | Fast warm DeepSeek Harness CLI & live-streaming account models |
| **Antigravity** | `agy@1.6.0` (`linux_arm64`) | `/var/drawork/backends/agy/home` | Official Browser OAuth + PKCE code or live-verified `GEMINI_API_KEY` | Official Antigravity CLI, live 5h / weekly quotas & auto-folded effort variants |

> [!NOTE]
> **License Notice (`Apache-2.0-NC-1.0`)**: Drawork is distributed under standard [Apache License 2.0](LICENSE) together with the [NO CLAUDE Addendum](LICENSE-NO-CLAUDE) and [NOTICE](NOTICE) (source-available). Anthropic/Claude official backends, presets, and branding are removed and excluded from license grants; the generic `anthropic-messages` HTTP/SSE protocol parser remains solely for user-configured compatible third-party endpoints.

---

## Live Core Demos

> **Compatibility Scope**: **Verified** on `Xiaomi M2012K11AC` (Android 13, `arm64-v8a`) and `OnePlus 15` (Android 17, full `v1.1.0` run), **CI-Built** for `x86_64` emulators, **Theoretical Baseline** for `Android 8.0–15 (API 26+, targetSdk 35)`. See [Device Matrix](docs/device-matrix/README.md) & [Known Limitations](docs/known-limitations/README.md).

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

---

## Download & Signature Verification (`v1.2.0` Official Release)

> [!IMPORTANT]
> **Choose Your Edition (`Lite` vs `Full`)**:
> - **`Lite` (Recommended for most phones)**: Bundles **CPython 3.13 + Node.js 26 + JGit + Sherpa-ONNX + Dual Phone-use + PRoot engine + offline Three.js 3D Lantern-Bot**; installs Debian 12 and official backends on demand with progress bars & 1-tap `Auto / Mirror / Official` line selection.
> - **`Full All-in-One` (`arm64-v8a`)**: Pre-bundles **Debian 12 ARM64 + Node.js `v26.15.0` + official DSH + Codex (+ GPT-6 `codex-code-mode-host` & `rg`) + Antigravity** completely offline inside the APK and auto-initializes on first launch.

Official signed builds are published solely on [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) (retaining the latest 3 signed releases: `v1.2.0`, `v1.1.0`, `v1.0.6`; in-app **Settings → Check for Updates** auto-matches your installed `Lite` or `Full` edition; install directly over existing builds to keep logins and memory):

| Artifact | Edition & Built-in Stack | Target Devices | Direct Download |
| :--- | :--- | :--- | :--- |
| **`Drawork-1.2.0-lite-arm64-stable.apk`** | **Lite** — Python + Node + JGit + PRoot (on-demand backends) | Physical Android 8.0–17 phones (`arm64-v8a`) | [**Download Lite (Recommended)**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-arm64-stable.apk) |
| **`Drawork-1.2.0-full-arm64-stable.apk`** | **Full Offline All-in-One** — Lite + **Debian 12 + Node 26 + DSH + Codex (`code-mode-host`) + Antigravity** | Physical ARM64 phones wanting 100% offline zero-install | [**Download Full All-in-One**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-full-arm64-stable.apk) |
| **`Drawork-1.2.0-lite-x86_64-stable.apk`** | **Lite** (`x86_64`) | PC Android Emulators / WSA | [Download x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-x86_64-stable.apk) |
| **`Drawork-1.2.0-lite-universal-stable.apk`** | **Lite Universal** (`arm64` + `x86_64`) | Dual-ABI fallback | [Download Universal](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-universal-stable.apk) |

> [!NOTE]
> Verify [`v1.2.0 SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/SHA256SUMS) and signing cert SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24` via `apksigner verify --print-certs`. All **140** bundled binaries are audited in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md).

---

## Architecture & Verified Evidence

> Reproducible ADB commands, instrumentation logs & JaCoCo coverage: **[docs/evidence/README.md](docs/evidence/README.md)** · Deep architecture teardown: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**

```mermaid
flowchart TB
    UI["Jetpack Compose Native UI (Porcelain & Obsidian Liquid Glass v3)\nDrule Beta (True-Alpha 3D Lantern-Bot + Workbench) · Group Chat Beta (#seq Memory) · 4-Group Settings"]
    KERNEL["Dra Kernel & Orchestration\nAgentLoop · GroupChatEngine · DruleEngine · DruleProactiveScheduler · ContextCompactor (1.5M) · TurnCheckpointStore"]
    GATE["Fail-Closed Security & Vault\nByokVaultCrypto (AndroidKeyStore AES-256-GCM v1:) · Sentinel Approvals · External Taint · Hard Gates · 5h/Weekly Quotas"]
    RT["Embedded 64-bit Native Runtimes\nCPython 3.13.9 (JNI) · Node.js 26.10 (Javet) · Eclipse JGit · Sherpa-ONNX · Offline Three.js · Dual Phone-use"]
    PROOT["Rootless Debian 12 ARM64 PRoot Container (Host /Download Unbound)\nNode v26.15.0 + Isolated Homes: /var/drawork/backends/{codex, dsh, agy} + live session.stream"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> PROOT
    RT -->|Direct SSE BYOK API| LLM(("DeepSeek / OpenAI / Gemini\nOllama / LM Studio / Custom"))
    PROOT -->|Warm JSON-RPC & Live Streaming| CLI(("Official Codex / DSH\nAntigravity Accounts"))
```

| Verification Item (`OnePlus 15 · Android 17` & `Xiaomi M2012K11AC · Android 13`) | Directly Observed Result |
| :--- | :--- |
| **Unit Tests (`:app:testLiteDebugUnitTest`)** | **`214 / 214` passing** across 28 suites (including `V120AuditRegressionTest`: Drule Sentinel stripping & privacy filters, `AgentHarness`/gateway SSE streaming & truncated tool-call rejection, `SandboxPolicy` path normalization, `MemoryStore` title/tag secret redaction, `VideoDeconEngine` EN parity, XLSX self-closing cells, and `SkillSdkEngine` fail-closed state) |
| **Android Lint (`:app:lintLiteDebug`)** | **`0` errors** (`abortOnError = true`) |
| **Binary Audit & Consistency Gate** | **`140 / 140` exact-set verified** ([BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)) + `check-docs-consistency` green |
| **On-Device `v1.1.0` Validation (`OnePlus 15`)** | **Verified live**: true-alpha 24 FPS 3D Lantern-Bot & 360° orbit, exact `17:20` one-shot reminder delivery, quiet notification inbox, live `Codex 99% monthly` / `Antigravity 5h 99% · weekly 92%` quotas, `Beta` badges & global IME auto-scroll |
| **Android Instrumentation (`androidTest`)** | **`5` instrumentation tests** covering cold launch, live `zh`/`en` Settings toggle, hardware KeyStore, & `AccessTier` hard gates |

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
