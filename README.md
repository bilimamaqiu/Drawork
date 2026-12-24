<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner.png" width="880" alt="Drawork — On-Device Android AI Kernel + 3 Isolated Official Backends" />
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/Official_Release-v1.0.2-059669?style=for-the-badge&logo=android&logoColor=white&labelColor=064e3b" alt="Download Drawork v1.0.2 Official APK" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="Star on GitHub" /></a>
  <a href="README_ZH.md"><img src="https://img.shields.io/badge/%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87-0284c7?style=for-the-badge" alt="切换到简体中文" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="Total Downloads" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/Tests-160%2F160%20Passing-10b981?style=flat-square" alt="160/160 Passing Tests" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/Binaries-140%20Audited-8b5cf6?style=flat-square" alt="140 Audited Binaries" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/License-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0 + NO CLAUDE" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/Security-Threat%20Model-64748b?style=flat-square" alt="Security Policy" /></a>
</p>

<h3>An on-device Android AI execution kernel + 3 isolated official CLI backends in one native app.</h3>
<p><sub>Source-available Android workspace by <b>Drawork</b> (<a href="LICENSE"><code>Apache-2.0</code></a> + <a href="LICENSE-NO-CLAUDE"><code>NO CLAUDE Addendum (Apache-2.0-NC-1.0)</code></a> · <a href="NOTICE"><code>NOTICE</code></a> · Pure BYOK &amp; Official Clients · Sole official releases at <code>bilimamaqiu/Drawork</code>).</sub></p>

<p>
  <a href="#download--signature-verification-v102-official-release"><b>Download v1.0.2 Lite / Full APK</b></a> &nbsp;·&nbsp;
  <a href="#four-engines-one-native-workspace"><b>4-Engine Matrix</b></a> &nbsp;·&nbsp;
  <a href="#live-on-device-demos"><b>Live Demos</b></a> &nbsp;·&nbsp;
  <a href="#architecture--verified-evidence"><b>Architecture &amp; Evidence</b></a>
</p>

</div>

---

> [!IMPORTANT]
> **Drawork `v1.0.2` Official Stable Release is Live!** Production-ready release combining the native Android execution kernel (**CPython 3.13 + Node.js 26 + JGit + 52 local tools + Dual Phone-use + Smart Circuit Breaker**) with **3 persistent-warm official CLI backends** (`OpenAI Codex app-server` + GPT-6 `codex-code-mode-host`, `DeepSeek DSH --profile sdk` ~8.5x faster, and `Google Antigravity agy stream-json` with live per-account models), automatic startup pre-warm + live warmup status card, hardware `AndroidKeyStore` vault, and signed `Lite` & `Full All-in-One` APKs.

## What's Inside `v1.0.2` Official Release (Real On-Device UI)

> **Not a thin chat wrapper, and no scary terminal windows.** Drawork pairs a native Android execution kernel (**CPython 3.13 + Node.js 26 + JGit + 52 tools + Dual Phone-use**) with a rootless **Debian 12 ARM64** userspace container that silently hosts persistent-warm **OpenAI Codex**, **DeepSeek DSH (`dsh --profile sdk`)**, and **Google Antigravity (`agy`)** behind one native Jetpack Compose UI.

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/en/v034_profile_backends_en.png" width="205" alt="Me Center & 4 Engines" /><br /><sub><b>Me · 4 Engines Hub</b><br />Drawork, Codex, DSH &amp; agy</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v034_backend_picker_en.png" width="205" alt="Mid-Chat 4-Engine Hot-Switch" /><br /><sub><b>Mid-Chat Hot-Switch</b><br />Instant swap + live account models</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v034_settings_en.png" width="205" alt="MaterialTheme Controls & Security Toggles" /><br /><sub><b>MaterialTheme &amp; Toggles</b><br />LAN HTTP, Downloads Mirror &amp; NO CLAUDE</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v034_capabilities_en.png" width="205" alt="52 Native Local Tools & MCP" /><br /><sub><b>Native Execution Kernel</b><br />52 tools · 9 MCP · 32 Extensions</sub></td>
  </tr>
</table>
</div>

---

## Dual-Core Highlights

- **Native On-Device Execution Kernel**: Ships **CPython 3.13.9 (JNI)**, **Node.js 26.10 (Javet V8)**, **Eclipse JGit**, **Sherpa-ONNX offline ASR/TTS**, **52 local tools + MCP**, `/multi` parallel model races, `@Subagents`, 3-tier isolated `MemoryStore` with secret redaction, `SessionStore` auto-rebuild, transparent `UsageFact` (`REPORTED`/`ESTIMATED`/`UNKNOWN`), and 1-tap `TurnCheckpointStore` rollback.
- **Rootless 3-Backend Official CLI Hub (Zero Root · Zero Termux · Zero Terminal UI)**: Runs unmodified official **Codex CLI (`0.178.0`)**, **DeepSeek DSH (`@deepseek-ai/dsh@0.3.0-rc.4` via `dsh --profile headless --json`)**, and **Antigravity (`agy 1.6.0`)** inside per-backend PRoot homes (`/var/drawork/backends/{codex,dsh,agy}`, host `/Download` unbound, `/workspace` path mapping, atomic staging swap, live in-chat visual auth cards, and fail-closed install/key checks).
- **`Lite` vs `Full All-in-One` Editions + Mirror Switcher**: Choose **Lite** (installs Debian/backends on demand with progress bars and `Auto / China / Global` mirrors) or **Full** (`arm64-v8a`, 100% offline pre-bundled Debian 12 + Node 26.15 + all 3 official CLI backends, auto-initializing on first launch).
- **Dual-Engine Phone-use & Opt-In Public Files Mirror**: Ships **42 zero-permission Android Intent / DeepLink actions + Stealth WebView (origin allowlist)** alongside built-in local Wireless ADB / Shizuku VirtualDisplay acceleration; optional Downloads mirror exports non-secret deliverables to `/sdcard/Download/Drawork/<workspace>/` with automatic secret-content scanning.
- **Fail-Closed Security, Hardware Vault & Verified Quality Gates**: Zero telemetry; all BYOK and backend credentials live inside `ByokVaultCrypto` (**AndroidKeyStore AES-256-GCM `v1:`**, fail-closed memory-only fallback, `0600` state files), backed by **`159 / 159`** passing unit tests, enforced JaCoCo thresholds (`harness 61.20% >= 60%`, `data/local 72.40% >= 65%`), **0-error** Android Lint (`abortOnError = true`), and **`140`** exact-set audited binaries.

---

## Four Engines, One Native Workspace

Switch freely mid-conversation with per-session isolation, authentic brand icons, and automatic cross-backend context bridging:

| Engine | Official Runtime / Package (`full-backends-lock.json`) | Isolation Slot | Authentication | Best For |
| :--- | :--- | :--- | :--- | :--- |
| **Drawork Kernel** | Native Kotlin + CPython 3.13 + Node 26 + JGit + 52 Tools | Android App Sandbox | Pure BYOK (`DeepSeek / OpenAI / Gemini / Ollama` + generic Messages API) | Full local tools, Excel/PDF synthesis, `/multi`, `@Subagents`, Phone-use, Rollback |
| **OpenAI Codex** | `@openai/codex@0.178.0-linux-arm64` (official `aarch64` binary) | `/var/drawork/backends/codex/home` | Official Browser OAuth (`127.0.0.1:1455`) or live-verified `OPENAI_API_KEY` | Official OpenAI agentic coding & account-synced Codex models |
| **DeepSeek DSH** | `@deepseek-ai/dsh@0.3.0-rc.4` (`dsh --profile headless --json`) | `/var/drawork/backends/dsh/home` | Official Mini-Browser Popup Sign-In (`deepseek-account`) or live-verified `DEEPSEEK_API_KEY` | Official DeepSeek Harness CLI & account models (`deepseek-flash` / `deepseek-v4-pro`) |
| **Antigravity (`agy`)** | `agy@1.6.0` (`linux_arm64`) | `/var/drawork/backends/agy/home` | Official Browser OAuth + PKCE code or live-verified `GEMINI_API_KEY` | Official Google Antigravity CLI workflows on phone |

> [!NOTE]
> **License Notice (`Apache-2.0-NC-1.0`)**: Drawork is licensed under [Apache License 2.0 with Section 10 NO CLAUDE Exclusion](LICENSE) (source-available). Anthropic/Claude models, APIs, SDKs, and agent workflows are excluded from license grants and removed from Drawork.

---

## Live On-Device Demos

> **Compatibility Scope**: **Verified** on `Xiaomi M2012K11AC` (Android 13, `arm64-v8a`), **Partially Verified** on `OnePlus 15` (Android 17), **CI-Built** for `x86_64` emulators, **Theoretical Baseline** for `Android 8.0–15 (API 26+, targetSdk 35)`. See [Device Matrix](docs/device-matrix/README.md) & [Known Limitations](docs/known-limitations/README.md).

<div align="center">
<table>
  <tr>
    <th width="25%">1. Live DSH CLI Tool Turn (<code>v0.3.4</code>)</th>
    <th width="25%">2. Diff Audit &amp; 1-Tap Rollback</th>
    <th width="25%">3. Parallel Node + Python Subagents</th>
    <th width="25%">4. Irreversible Action Hard Gate</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/en/v034_chat_dsh_en.png" width="190" alt="Live DeepSeek DSH CLI Tool Turn" /></td>
    <td align="center"><img src="docs/media/en/demo_python_rollback_en.gif" width="190" alt="Diff Audit and Rollback Demo" /></td>
    <td align="center"><img src="docs/media/en/demo_subagents_en.gif" width="190" alt="Parallel Subagents Demo" /></td>
    <td align="center"><img src="docs/media/en/demo_safety_gate_en.gif" width="190" alt="Irreversible Hard Gate Demo" /></td>
  </tr>
  <tr>
    <td>Official <b>DeepSeek DSH CLI</b> executes real <code>/workspace</code> checks inside PRoot, renders native Markdown tables, and reports exact tokens.</td>
    <td><b>CPython 3.13</b> builds a verified <code>.xlsx</code> workbook, renders Unified Diff, and reverts cleanly via <code>TurnCheckpointStore</code>.</td>
    <td>Dispatches concurrent <b>Node.js 26</b> (<code>BigInt</code>) and <b>CPython 3.13</b> subagents in ~2s with isolated drawers.</td>
    <td>Destructive actions (<code>delete_file</code> / pay / send / uninstall) strip auto-allow and force <b>Allow once</b> or <b>Deny</b>.</td>
  </tr>
</table>
</div>

<details>
<summary><strong>Explore More On-Device Screenshots (Phone-use v2, Dark Mode, Telemetry, Taint Guard, Offline Voice &amp; 60s Kernel Video)</strong></summary>

> **[▶ Watch 60s On-Device Kernel Showcase MP4 (`docs/media/drawork_showcase_landscape.mp4`, 5.88 MB, recorded on `v0.2.6`)](docs/media/drawork_showcase_landscape.mp4)** — Covers `CPython 3.13` Excel synthesis, `JGit` diff/rollback, `/multi` subagents, auto-proxy, and `SHA256SUMS` verification.

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/media/en/v033_phone_use_en.png" width="185" alt="Phone-use v2 & Permission Tiers" /><br /><sub><b>Phone-use v2 &amp; Permissions</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_dark_en.png" width="185" alt="OLED Dark Mode" /><br /><sub><b>OLED Dark Mode &amp; Subagents</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_usage_en.png" width="185" alt="Live Usage Telemetry" /><br /><sub><b>TTFT 435 ms · 234.6 tok/s</b></sub></td>
    <td align="center"><img src="docs/media/en/ui_subagent_drawer_en.png" width="185" alt="Subagent Drawer" /><br /><sub><b>Subagent Drawer (<code>run_js</code>)</b></sub></td>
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

## Download & Signature Verification (`v1.0.2` Official Release)

> [!IMPORTANT]
> **Choose Your Edition (`Lite` vs `Full`)**:
> - **`Lite` (Recommended for most phones)**: Bundles **CPython 3.13 + Node.js 26 + JGit + Sherpa-ONNX + Dual Phone-use + PRoot engine**; installs Debian 12 and official backends on demand with progress bars & 1-tap `Auto / China / Global` mirrors.
> - **`Full All-in-One` (`arm64-v8a`)**: Pre-bundles **Debian 12 ARM64 + Node.js `v26.15.0` + official DSH + Codex (+ GPT-6 `codex-code-mode-host` & `rg`) + `agy`** completely offline inside the APK and auto-initializes on first launch.

Official signed builds are published solely on [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) (retaining the latest 3 signed releases: `v1.0.2`, `v1.0.1`, `v1.0.0`; in-app **Me → Check for Updates** auto-matches your installed `Lite` or `Full` edition):

| Artifact | Edition & Built-in Stack | Target Devices | Direct Download |
| :--- | :--- | :--- | :--- |
| **`Drawork-1.0.2-lite-arm64-stable.apk`** | **Lite** — Python + Node + JGit + PRoot (on-demand backends) | Physical Android 8.0–15 phones (`arm64-v8a`) | [**Download Lite (Recommended)**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/Drawork-1.0.2-lite-arm64-stable.apk) |
| **`Drawork-1.0.2-full-arm64-stable.apk`** | **Full Offline All-in-One** — Lite + **Debian 12 + Node 26 + DSH + Codex (`code-mode-host`) + `agy`** | Physical ARM64 phones wanting 100% offline zero-install | [**Download Full All-in-One**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/Drawork-1.0.2-full-arm64-stable.apk) |
| **`Drawork-1.0.2-lite-x86_64-stable.apk`** | **Lite** (`x86_64`) | PC Android Emulators / WSA | [Download x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/Drawork-1.0.2-lite-x86_64-stable.apk) |
| **`Drawork-1.0.2-lite-universal-stable.apk`** | **Lite Universal** (`arm64` + `x86_64`) | Dual-ABI fallback | [Download Universal](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/Drawork-1.0.2-lite-universal-stable.apk) |

> [!NOTE]
> Verify [`v1.0.2 SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/SHA256SUMS) and signing cert SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24` via `apksigner verify --print-certs`. All **140** bundled binaries are audited in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md).

---

## Architecture & Verified Evidence

> Reproducible ADB commands, instrumentation logs & JaCoCo coverage: **[docs/evidence/README.md](docs/evidence/README.md)** · Deep architecture teardown: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**

```mermaid
flowchart TB
    UI["Jetpack Compose Native UI (MaterialTheme Bridged · Zero Terminal)\n4-Engine Hot-Switch · Inline Auth Cards · Floating Mini-Browser (Allowlist + Popup) · Unified Diff · Monochrome Status Icon"]
    KERNEL["Dra Kernel & Orchestration\nAgentLoop · /multi Parallel · @Subagents · SessionStore Auto-Rebuild · 3-Tier MemoryStore · UsageFact · TurnCheckpointStore"]
    GATE["Fail-Closed Security & Vault\nByokVaultCrypto (AndroidKeyStore AES-256-GCM v1:) · 0600 State Scrub · AccessTier · External Taint · Irreversible Hard Gate"]
    RT["Embedded 64-bit Native Runtimes\nCPython 3.13.9 (JNI) · Node.js 26.10 (Javet) · Eclipse JGit · Sherpa-ONNX · Dual Phone-use (42 Intents + VirtualDisplay)"]
    PROOT["Rootless Debian 12 ARM64 PRoot Container (Host /Download Unbound)\nNode v26.15.0 + Isolated Homes: /var/drawork/backends/{codex, dsh, agy} + /workspace PathMapper"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> PROOT
    RT -->|Direct BYOK API| LLM(("DeepSeek / OpenAI / Gemini\nOllama / Generic Messages API"))
    PROOT -->|Unmodified Official CLI Auth & Streams| CLI(("Official Codex / DSH\nagy Accounts"))
```

| Verification Item (`Xiaomi M2012K11AC · Android 13`) | Directly Observed Result |
| :--- | :--- |
| **Unit Tests (`:app:testLiteDebugUnitTest`, `v1.0.2`)** | **`160 / 160` passing** across 22 suites (`zh-CN` & `en-US`, incl. Codex `code-mode-host`, DSH `sdk` sandbox, `agy` `"event":"user"` warm pool, live per-account models & smart circuit breaker) |
| **Enforced JaCoCo & Zero-Error Lint (`v1.0.2`)** | **`com/dra/app/harness` `>= 60%`**, **`com/dra/app/data/local` `>= 65%`** (PR/manual CI gate), **`:app:lintLiteDebug` `0` errors** (`abortOnError = true`) |
| **Binary Audit & Consistency Gate (`v1.0.2`)** | **`140 / 140` exact-set verified** ([BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)) + `check-docs-consistency` green |
| **3-Backend Warm Pool (`v1.0.2` on-device)** | **Startup auto pre-warm + live warmup card; `codex app-server` + GPT-6 `codex-code-mode-host`, `dsh --profile sdk` (`sandbox-policy` + `600ms` startup wait + `1.05s` warm), & `agy` (`"event":"user"` + live TSV models)** |
| **On-Device Core Smoke (`DraworkSmokeAndroidTest`)** | **`3 / 3` core smoke passing** (UI cold launch + bilingual Settings switch, hardware KeyStore, & `AccessTier` hard-gates; opt-in `DraworkBenchmarkAndroidTest` separated) |
| **Signed Release Cold Start & Memory (`am start -W` / `meminfo`)** | **`292 ms` cold start** · **`94,171 KB` (~`92.0 MB`) TOTAL PSS** (`v0.2.7` signed release baseline) |

<details>
<summary><strong>Compare Drawork vs. Cloud Chat Apps &amp; Termux DIY · Explore All 52 Built-in Local Tools</strong></summary>

### Drawork vs. Cloud Chat Wrappers vs. Termux DIY

| Capability | Drawork (`v1.0.0`) | Mobile Cloud Chat Apps | Manual Termux + CLI DIY |
| :--- | :--- | :--- | :--- |
| **Native Kernel + 3 Official CLI Backends** | CPython 3.13 + Node 26 + JGit + **isolated Codex / DSH / `agy`** | Server-hosted chat only | Manual Linux/PRoot/Node setup & terminal-only UX |
| **Zero-Terminal Experience** | Native Compose chat, 4-engine switcher, inline auth cards, Diff & voice | Chat UI only | Raw terminal text, manual OAuth copy-paste |
| **Credential Security** | Hardware `AndroidKeyStore (AES-256-GCM v1:)` + `0600` state auto-scrub | Vendor cloud account | Plaintext dotfiles in `$HOME` |
| **Safety & Reversibility** | Pre-turn `TurnCheckpointStore` 1-tap rollback, external taint & hard gates | None / copy-paste | No built-in rollback or prompt-taint gate |
| **Dual Edition Delivery** | `Lite` (China/Global mirrors) & `Full` (100% offline pre-bundled) | Cloud-dependent | Multi-step manual `pkg` / `npm` installs |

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
./gradlew :app:testLiteDebugUnitTest :app:jacocoVerifyThresholds :app:lintLiteDebug :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"

# Optional: stage pinned offline Debian 12 + 3 official CLI backends and build Full edition (arm64-v8a)
cd ..
bash scripts/stage-full-backends.sh
cd app
./gradlew :app:assembleFullRelease --console=plain "-Dorg.gradle.jvmargs=-Xmx4096m"
```

</details>
