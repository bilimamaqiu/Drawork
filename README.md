<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner.png" width="880" alt="Drawork — On-Device Android AI Kernel + 4 Isolated Official Backends" />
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
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/Tests-102%2F102%20Passing-10b981?style=flat-square" alt="102/102 Passing Tests" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/Binaries-138%20Audited-8b5cf6?style=flat-square" alt="138 Audited Binaries" /></a>
  <a href="docs/quickstart/README.md"><img src="https://img.shields.io/badge/Quickstart-5%20min-3b82f6?style=flat-square" alt="5-Minute Quickstart" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/Security-Threat%20Model-64748b?style=flat-square" alt="Security Policy" /></a>
</p>

<h3>An on-device Android AI execution kernel + 4 isolated official agent backends in one native app.</h3>
<p><sub>Open-source Android workspace by <b>Drawork</b> (<code>Apache-2.0</code> · Pure BYOK &amp; Official Clients · Sole official releases at <code>bilimamaqiu/Drawork</code>).</sub></p>

<p>
  <a href="#download--signature-verification-v033"><b>Download Lite / Full APK</b></a> &nbsp;·&nbsp;
  <a href="#five-engines-one-native-workspace"><b>5-Engine Matrix</b></a> &nbsp;·&nbsp;
  <a href="#live-on-device-demos"><b>Live Demos</b></a> &nbsp;·&nbsp;
  <a href="#architecture--verified-evidence"><b>Architecture &amp; Evidence</b></a>
</p>

</div>

---

## What's Inside `v0.3.3` (Real On-Device UI)

> **Not a thin chat wrapper, and no scary terminal windows.** Drawork pairs a native Android execution kernel (**CPython 3.13 + Node.js 26 + JGit + 52 tools + Dual Phone-use**) with a rootless **Debian 12 ARM64** runtime that silently hosts **OpenAI Codex**, **DeepSeek DSH**, **Google Antigravity (`agy`)**, and **Claude Code** behind one native Jetpack Compose UI.

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/en/v033_profile_backends_en.png" width="205" alt="Me Center & 5 Official Backends" /><br /><sub><b>Me · 5 Official Backends</b><br />1-tap icons, BYOK keys &amp; mirrors</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v033_backend_picker_en.png" width="205" alt="Mid-Chat 5-Engine Hot-Switch" /><br /><sub><b>Mid-Chat Hot-Switch</b><br />Instant swap + live account models</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v033_codex_auth_sheet_en.png" width="205" alt="Zero-Terminal Official Sign-In" /><br /><sub><b>Zero-Terminal Sign-In</b><br />Browser OAuth, live-checked Key &amp; PC bridge</sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v033_capabilities_en.png" width="205" alt="52 Native Local Tools & MCP" /><br /><sub><b>Native Execution Kernel</b><br />52 tools · 9 MCP · 32 Skills</sub></td>
  </tr>
</table>
</div>

---

## Dual-Core Highlights

- **Native On-Device Execution Kernel**: Ships **CPython 3.13.9 (JNI)**, **Node.js 26.10 (Javet V8)**, **Eclipse JGit**, **Sherpa-ONNX offline ASR/TTS**, **52 local tools + MCP**, `/multi` parallel model races, `@Subagents`, and 1-tap `TurnCheckpointStore` rollback directly on Android.
- **Rootless 4-Backend Official Hub (Zero Root · Zero Termux · Zero Terminal UI)**: Runs unmodified official **Codex CLI**, **DeepSeek DSH (`@deepseek-ai/dsh`)**, **Antigravity (`agy`)**, and **Claude Code** inside per-backend isolated **Debian 12 ARM64 PRoot** slots (`/var/drawork/backends/{codex,dsh,agy,claude}`) with live in-chat visual auth cards, Floating Mini-Browser popup OAuth, and strict fail-closed install/key verification.
- **`Lite` vs `Full All-in-One` Editions + Mirror Switcher**: Choose **Lite** (`68.7 MB`, installs Debian/backends on demand with progress bars and `Auto / China / Global` mirrors) or **Full** (`679 MB`, 100% offline pre-bundled Debian 12 + Node 26.15 + all 4 official backends, auto-initializing on first launch).
- **Dual-Engine Phone-use & Discoverable Public Files**: Ships **42 zero-permission Android Intent / DeepLink actions + Stealth WebView** alongside built-in local Wireless ADB / Shizuku VirtualDisplay acceleration; workspace deliverables auto-mirror to `/sdcard/Download/Drawork/<workspace>/` (`MediaStore.Downloads` compatible across Android 10–17).
- **Fail-Closed Security & Hardware Vault**: Zero telemetry; all BYOK and backend credentials live inside `ByokVaultCrypto` (**AndroidKeyStore AES-256-GCM `v1:`**, fail-closed memory-only fallback, `0600` state files with boot auto-scrub), guarded by untrusted external-input tainting and single-shot irreversible action hard gates.

---

## Five Engines, One Native Workspace

Switch freely mid-conversation with per-session isolation, authentic brand icons, and automatic cross-backend context bridging:

| Engine | Official Runtime / Package (`full-backends-lock.json`) | Isolation Slot | Authentication | Best For |
| :--- | :--- | :--- | :--- | :--- |
| **Drawork Kernel** | Native Kotlin + CPython 3.13 + Node 26 + JGit + 52 Tools | Android App Sandbox | Pure BYOK (`OpenAI / DeepSeek / Anthropic / Gemini / Ollama`) | Full local tools, Excel/PDF synthesis, `/multi`, `@Subagents`, Phone-use, Rollback |
| **OpenAI Codex** | `@openai/codex@0.178.0` (official `aarch64` binary) | `/var/drawork/backends/codex/home` | Official Browser OAuth (`127.0.0.1:1455`) or live-verified `OPENAI_API_KEY` | Official OpenAI agentic coding & account-synced Codex models |
| **DeepSeek DSH** | `@deepseek-ai/dsh@0.3.0-rc.4` (`linux-arm64-gnu`) | `/var/drawork/backends/dsh/home` | Official Mini-Browser Popup Sign-In (`x-dsh-auth-token`) or live-verified `DEEPSEEK_API_KEY` | Official DeepSeek Harness account models (`deepseek-flash` / `deepseek-v4-pro`) |
| **Antigravity (`agy`)** | `@google/antigravity` / `agy@1.6.0` | `/var/drawork/backends/agy/home` | Official Browser OAuth + PKCE code or live-verified `GEMINI_API_KEY` | Official Google Antigravity CLI workflows on phone |
| **Claude Code** | `@anthropic-ai/claude-code@2.1.352` | `/var/drawork/backends/claude/home` | Official Browser OAuth or live-verified `ANTHROPIC_API_KEY` | Official Claude Code CLI workflows on phone |

---

## Live On-Device Demos

> **Compatibility Scope**: **Verified** on `Xiaomi M2012K11AC` (Android 13, `arm64-v8a`), **Partially Verified** on `OnePlus 15` (Android 17), **CI-Built** for `x86_64` emulators, **Theoretical Baseline** for `Android 8.0–17 (API 26+)`. See [Device Matrix](docs/device-matrix/README.md) & [Known Limitations](docs/known-limitations/README.md).

<div align="center">
<table>
  <tr>
    <th width="25%">1. 5-Engine Hot-Switch (<code>v0.3.3</code>)</th>
    <th width="25%">2. Diff Audit &amp; 1-Tap Rollback</th>
    <th width="25%">3. Parallel Node + Python Subagents</th>
    <th width="25%">4. Irreversible Action Hard Gate</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/en/demo_multi_backend_en.gif" width="190" alt="5-Engine Hot-Switch Demo" /></td>
    <td align="center"><img src="docs/media/en/demo_python_rollback_en.gif" width="190" alt="Diff Audit and Rollback Demo" /></td>
    <td align="center"><img src="docs/media/en/demo_subagents_en.gif" width="190" alt="Parallel Subagents Demo" /></td>
    <td align="center"><img src="docs/media/en/demo_safety_gate_en.gif" width="190" alt="Irreversible Hard Gate Demo" /></td>
  </tr>
  <tr>
    <td>Swap between <b>Drawork</b>, <b>DSH</b>, and <b>Codex</b> mid-chat with instant brand icons, live account models, and zero terminal UI.</td>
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

## Download & Signature Verification (`v0.3.3`)

> [!IMPORTANT]
> **Choose Your Edition (`Lite` vs `Full`)**:
> - **`Lite` (Recommended for most phones · `68.7 MB`)**: Bundles **CPython 3.13 + Node.js 26 + JGit + Sherpa-ONNX + Dual Phone-use + PRoot engine**; installs Debian 12 and official backends on demand with progress bars & 1-tap `Auto / China / Global` mirrors.
> - **`Full All-in-One` (`arm64-v8a` · `679 MB`)**: Pre-bundles **Debian 12 ARM64 + Node.js `v26.15.0` + official DSH + Codex + `agy` + Claude Code** completely offline inside the APK and auto-initializes on first launch.

Official signed builds are published solely on [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) (retaining the latest 3 signed releases: `v0.3.3`, `v0.3.2`, `v0.3.0`; in-app **Me → Check for Updates** auto-matches your installed `Lite` or `Full` edition):

| Artifact | Edition & Built-in Stack | Target Devices | Size | Direct Download |
| :--- | :--- | :--- | :---: | :--- |
| **`Drawork-0.3.3-lite-arm64-stable.apk`** | **Lite** — Python + Node + JGit + PRoot (on-demand backends) | Physical Android 8.0–17 phones (`arm64-v8a`) | **`68.7 MB`** | [**Download Lite (Recommended)**](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-lite-arm64-stable.apk) |
| **`Drawork-0.3.3-full-arm64-stable.apk`** | **Full Offline All-in-One** — Lite + **Debian 12 + Node 26 + DSH + Codex + `agy` + Claude** | Physical ARM64 phones wanting 100% offline zero-install | **`679 MB`** | [**Download Full All-in-One**](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-full-arm64-stable.apk) |
| **`Drawork-0.3.3-lite-x86_64-stable.apk`** | **Lite** (`x86_64`) | PC Android Emulators / WSA | **`71.3 MB`** | [Download x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-lite-x86_64-stable.apk) |
| **`Drawork-0.3.3-lite-universal-stable.apk`** | **Lite Universal** (`arm64` + `x86_64`) | Dual-ABI fallback | **`157 MB`** | [Download Universal](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-lite-universal-stable.apk) |

> [!NOTE]
> Verify [`v0.3.3 SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/SHA256SUMS) and signing cert SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24` via `apksigner verify --print-certs`. All 138 bundled binaries are audited in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md).

---

## Architecture & Verified Evidence

> Reproducible ADB commands, instrumentation logs & JaCoCo coverage: **[docs/evidence/README.md](docs/evidence/README.md)** · Deep architecture teardown: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**

```mermaid
flowchart TB
    UI["Jetpack Compose Native UI (Zero Terminal)\n5-Brand Hot-Switch · Inline Auth Cards · Floating Mini-Browser + Popup WebView · Unified Diff · Monochrome Status Icon"]
    KERNEL["Dra Kernel & Orchestration\nAgentLoop · /multi Parallel · @Subagents · KernelTaskStore · TurnCheckpointStore · /sdcard/Download/Drawork/ Mirror"]
    GATE["Fail-Closed Security & Vault\nByokVaultCrypto (AndroidKeyStore AES-256-GCM v1:) · 0600 State Scrub · AccessTier · External Taint · Irreversible Hard Gate"]
    RT["Embedded 64-bit Native Runtimes\nCPython 3.13.9 (JNI) · Node.js 26.10 (Javet) · Eclipse JGit · Sherpa-ONNX · Dual Phone-use (42 Intents + VirtualDisplay)"]
    PROOT["Rootless Debian 12 ARM64 PRoot Container\nNode v26.15.0 + Isolated Homes: /var/drawork/backends/{codex, dsh, agy, claude}"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> PROOT
    RT -->|Direct BYOK API| LLM(("DeepSeek / OpenAI / Anthropic\nGemini / Ollama / Custom"))
    PROOT -->|Unmodified Official CLI Auth & Streams| CLI(("Official Codex / DSH\nagy / Claude Accounts"))
```

| Verification Item (`Xiaomi M2012K11AC · Android 13`) | Directly Observed Result |
| :--- | :--- |
| **Unit Tests (`:app:testLiteDebugUnitTest`, `v0.3.3`)** | **`102 / 102` passing** across 12 suites (`zh-CN` & `en-US`, incl. `AuditSecurityAndStabilityTest`) |
| **Binary Audit (`verify-binaries`, `v0.3.3`)** | **`138 / 138` exact-set verified** against [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) |
| **Isolated 4-Backend Stack (`v0.3.3` on-device)** | **`Debian 12.15` + `Node v26.15.0` + `DSH 0.3.0-rc.4` + `Codex 0.178.0` + `agy 1.6.0` + `Claude 2.1.352`** (live DSH sign-in, `deepseek-flash` replies, `0600` boot auto-scrub & monochrome notification icon verified) |
| **Signed Release Cold Start & Memory (`am start -W` / `meminfo`)** | **`292 ms` cold start** · **`94,171 KB` (~`92.0 MB`) TOTAL PSS** (`v0.2.7` signed release baseline; `v0.2.6`: `265 ms`) |
| **On-Device Smoke (`androidTest`)** | **`DraworkSmokeAndroidTest` `3 / 3` passing** (`7.247s`) |
| **CI & Release Gate (`af46759`)** | **`Android CI #45` + `Release APK #14`** green with fail-closed `apksigner` cert verification |

<details>
<summary><strong>Compare Drawork vs. Cloud Chat Apps &amp; Termux DIY · Explore All 52 Built-in Local Tools</strong></summary>

### Drawork vs. Cloud Chat Wrappers vs. Termux DIY

| Capability | Drawork (`v0.3.3`) | Mobile Cloud Chat Apps | Manual Termux + CLI DIY |
| :--- | :--- | :--- | :--- |
| **Native Kernel + 4 Official Backends** | CPython 3.13 + Node 26 + JGit + **isolated Codex / DSH / `agy` / Claude** | Server-hosted chat only | Manual Linux/PRoot/Node setup & terminal-only UX |
| **Zero-Terminal Experience** | Native Compose chat, 5-brand switcher, inline auth cards, Diff & voice | Chat UI only | Raw terminal text, manual OAuth copy-paste |
| **Credential Security** | Hardware `AndroidKeyStore (AES-256-GCM v1:)` + `0600` state auto-scrub | Vendor cloud account | Plaintext dotfiles in `$HOME` |
| **Safety & Reversibility** | Pre-turn `TurnCheckpointStore` 1-tap rollback, external taint & hard gates | None / copy-paste | No built-in rollback or prompt-taint gate |
| **Dual Edition Delivery** | `Lite` (`68.7 MB`, China/Global mirrors) & `Full` (`679 MB`, 100% offline) | Cloud-dependent | Multi-step manual `pkg` / `npm` installs |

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
- **Trust & Architecture**: [Architecture Guide](docs/ARCHITECTURE.md) · [Verified Evidence](docs/evidence/README.md) · [Security & Threat Model](SECURITY.md) · [Dependencies](DEPENDENCIES.md) · [Third-Party Notices](THIRD_PARTY_NOTICES.md)
- **Community & Build**: [Support & FAQ](SUPPORT.md) · [Contributing](CONTRIBUTING.md) · [Code of Conduct](CODE_OF_CONDUCT.md) · [Roadmap](ROADMAP.md) · [Changelog](CHANGELOG.md)

<details>
<summary><strong>Build from Source Commands (<code>Lite</code> &amp; <code>Full</code> Flavors)</strong></summary>

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh

# Build & verify Lite edition (default lightweight APK)
cd app
./gradlew :app:testLiteDebugUnitTest :app:lintLiteDebug :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"

# Optional: stage pinned offline Debian 12 + 4 official backends and build Full edition (arm64-v8a)
cd ..
bash scripts/stage-full-backends.sh
cd app
./gradlew :app:assembleFullRelease --console=plain "-Dorg.gradle.jvmargs=-Xmx4096m"
```

</details>
