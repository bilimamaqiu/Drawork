<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/media/en/hero_v120_dark_en.png" />
    <img src="docs/media/en/hero_v120_light_en.png" width="880" alt="Drawork v1.2.0 — Local AI execution kernel for Android" />
  </picture>
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/Release-v1.4.0-0f172a?style=for-the-badge&logo=android&logoColor=white&labelColor=020617" alt="Download Drawork v1.4.0" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="GitHub Stars" /></a>
  <a href="README_ZH.md"><img src="https://img.shields.io/badge/%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87-334155?style=for-the-badge" alt="简体中文" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="Downloads" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/Unit_Tests-257%2F257-0f172a?style=flat-square" alt="257/257 Unit Tests" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/Binaries-140_Audited-475569?style=flat-square" alt="140 Audited Binaries" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/License-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0-NC" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/Security-Threat_Model-64748b?style=flat-square" alt="Security Policy" /></a>
</p>

<p>
  <a href="#download--verification-v120"><b>Download</b></a> &nbsp;·&nbsp;
  <a href="#why-drawork"><b>Why Drawork</b></a> &nbsp;·&nbsp;
  <a href="#kernel--runtimes"><b>Kernel &amp; Runtimes</b></a> &nbsp;·&nbsp;
  <a href="#four-engines--loopback-mcp-bridge"><b>Multi-Backend &amp; MCP</b></a> &nbsp;·&nbsp;
  <a href="#performance--evidence"><b>Performance</b></a> &nbsp;·&nbsp;
  <a href="#drule--multi-model-group-chat"><b>Drule &amp; Group Chat</b></a> &nbsp;·&nbsp;
  <a href="#architecture"><b>Architecture</b></a>
</p>

</div>

---

## What Is Drawork?

**Drawork** is an Android-native, local-first **AI execution kernel and multi-backend hub** for 64-bit devices (`arm64-v8a` / `x86_64`, `Android 8.0–17`).

Most mobile AI apps wrap a cloud chat box. Drawork runs real execution engines directly inside the phone: **CPython 3.13 (JNI)**, **Node.js 26 (Javet V8)**, **Eclipse JGit**, **Sherpa-ONNX offline speech**, **52 built-in tools**, and a **rootless Debian 12 ARM64 PRoot container** hosting isolated official CLI backends (**OpenAI Codex**, **DeepSeek DSH**, **Google Antigravity**). A loopback **Streamable HTTP MCP bridge** (`DraworkKernelMcpServer`) lets those official CLI backends call Drawork's own tools, GitHub connector, BM25 memory, and skills directly under app-level policy & Sentinel approval guardrails (note: **not** an OS/kernel sandbox; official CLIs run with full access inside PRoot). Drawork is source-available under `Apache-2.0` plus additional terms in `LICENSE-NO-CLAUDE` / `NOTICE`.

No terminal window required. No built-in cloud proxy or telemetry. Bring your own API keys or official accounts.

---

## Why Drawork

| Capability | Typical Cloud Chat App | Raw Termux + CLI Scripts | **Drawork (`v1.2.0`)** |
| :--- | :--- | :--- | :--- |
| **On-device code execution** | Cloud sandbox or none | Manual pkg setup | Bundled **CPython 3.13**, **Node.js 26**, **JGit**, **toybox** — works offline |
| **Multi-backend isolation** | Locked to one vendor | Manual config & conflicts | **4 engines** (`BYOK`, `Codex`, `DSH`, `Antigravity`) with separated `HOME` slots |
| **CLI access to mobile tools** | None | None | Authenticated **`127.0.0.1` MCP bridge** exposing GitHub, memory, Office export, Python/Node & Skill SDK |
| **Safety & reversibility** | Blind execution or chat-only | Manual `git` / no gate | **3 access tiers**, irreversible hard-gates, taint flags, **Unified Diff + 1-tap rollback** |
| **Setup & everyday UX** | Easy, shallow | Terminal-heavy | Zero terminal UI, live progress bars, floating preview browser, **Android 16+ Live Updates** |
| **Multi-agent collaboration** | Single thread | Manual panes | Shared-memory **Group Chat**, `/multi`, `@Subagents`, and proactive **Drule** assistant |
| **Supply-chain transparency** | Closed binary | Ad-hoc downloads | **`140 / 140` SHA-256 audited binaries**, `257 / 257` unit tests, `0`-error Lint, pinned lockfile |

---

## Live Proof (On-Device Recordings)

> **Device scope**: Verified on `OnePlus 15` (`Android 17`, `arm64-v8a`) and `Xiaomi M2012K11AC` (`Android 13`, `arm64-v8a`); CI-built for `x86_64`. Full table: [Device Matrix](docs/device-matrix/README.md) · [Known Limitations](docs/known-limitations/README.md).

<div align="center">
<table>
  <tr>
    <th width="25%">Live DSH Streaming</th>
    <th width="25%">Diff &amp; 1-Tap Rollback</th>
    <th width="25%">Parallel Subagents</th>
    <th width="25%">Irreversible Hard-Gate</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/en/demo_dsh_streaming_en.gif" width="190" alt="Live DeepSeek DSH streaming" /></td>
    <td align="center"><img src="docs/media/en/demo_python_rollback_en.gif" width="190" alt="Unified Diff and rollback" /></td>
    <td align="center"><img src="docs/media/en/demo_subagents_en.gif" width="190" alt="Parallel Node and Python subagents" /></td>
    <td align="center"><img src="docs/media/en/demo_safety_gate_en.gif" width="190" alt="Irreversible action approval gate" /></td>
  </tr>
  <tr>
    <td>Warm <code>dsh --profile sdk</code> streams reasoning &amp; text deltas with deduplicated final output.</td>
    <td><b>CPython 3.13</b> writes an <code>.xlsx</code> sheet, shows Unified Diff, and reverts cleanly via <code>TurnCheckpointStore</code>.</td>
    <td>Concurrent <b>Node.js 26</b> (<code>BigInt</code>) and <b>CPython 3.13</b> subagents finish in ~2 s.</td>
    <td><code>delete_file</code>, payment, send, or uninstall strip auto-allow and require single-shot approval.</td>
  </tr>
</table>
</div>

---

## Kernel & Runtimes

Drawork's native kernel (`com.dra.app.harness`) runs on-device without root:

- **Embedded 64-bit Runtimes**: **CPython 3.13.9** (JNI, GIL-pinned single thread, on-demand pure-Python wheels in `pylibs/`), **Node.js 26.10.0** (Javet V8 with `await()` microtask loop and SHA-512 verified `npm` installs), **Eclipse JGit** (`git_status` / `git_diff` / `git_log`), **toybox 0.8.6**, and **Sherpa-ONNX** offline ASR/TTS.
- **Orchestration & Memory**: Streaming multi-round `AgentLoop` with mid-turn steering, `ContextCompactor` (up to `1.5M` char window aligned to user boundaries), concurrent tool pool (`<= 4`), `TurnCheckpointStore` per-turn snapshots, and three-tier **BM25 + `[[wikilink]]`** memory with automatic secret redaction.
- **Documents, Media & Device Control**: Native `.xlsx` / `.docx` / `.pdf` parsing and export (`DocParserEngine`), structured video breakdown + keyframe extraction, 42 zero-permission Intent/DeepLink shortcuts, optional Accessibility/Shizuku `VirtualDisplay` execution, and a floating preview browser resolving `file:///workspace/...`, `%XX` paths, `#L12` fragments, HTML/SVG/images, and Office files over a tokenized loopback server.
- **Security & Storage**: `ByokVaultCrypto` (**AndroidKeyStore AES-256-GCM `v1:`**, fail-closed on decrypt error), `0600` atomic stores with `.bak` recovery, `SandboxPolicy` canonical path normalization, `untrustedSourceTag` taint tracking, `NO_PROXY=127.0.0.1,localhost,::1` isolation, and zero telemetry.
- **Android 16+ Native Live Updates**: Uses `Notification.ProgressStyle`, `android.requestPromotedOngoing`, `shortCriticalText`, and system promotion permission checks on `compileSdk = 36` (no fabricated OEM Bundle keys).

<details>
<summary><strong>All 52 Built-in Local Tools (8 Domains + Dynamic MCP &amp; Skill SDK)</strong></summary>

| Domain | Count | Tools |
| :--- | :---: | :--- |
| **Files &amp; Git** | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` (`JGit`) |
| **Web &amp; Video** | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN / GitHub), `download_job`, `video_analyze`, `video_fastlook` |
| **Runtimes &amp; Frames** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js 26), `shell`, `calc`, `now`, `video_extract_frames` |
| **Docs &amp; Tables** | 2 | `read_table` (CSV/TSV/XLSX), `export_file` (`CSV`, `XLSX`, `DOCX`, `PDF`, `MD`) |
| **Memory &amp; Input** | 5 | `memory_save`, `memory_get` (BM25), `memory_list` (`[[wikilink]]`), `memory_delete`, `ask_user` |
| **Planning &amp; Analysis** | 3 | `todo_write`, `score_options`, `expert_panel` |
| **Subagents &amp; Tasks** | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| **UI, Browser &amp; MCP** | 9 | `quick_app_action`, `computer_control`, `phone_use`, `browser_control`, `desktop_ground`, `desktop_recover`, `install_tool`, `remove_tool`, `mcp_call` |

</details>

---

## Four Engines & Loopback MCP Bridge

Switch mid-conversation between four engines with per-session isolation, real account model sync, and live quota tracking:

| Engine | Runtime / Pinned Lock (`full-backends-lock.json`) | Isolated Home | Auth Method | Quota Tracking |
| :--- | :--- | :--- | :--- | :--- |
| **API Key (BYOK)** | Native Kotlin + CPython 3.13 + Node 26 + JGit + 52 tools | Android app sandbox | Own key (`DeepSeek / OpenAI / Gemini / Ollama / LM Studio`) | Provider balance probe & spend caps |
| **OpenAI Codex** | `@openai/codex@0.178.0-linux-arm64` (`codex app-server`) | `/var/drawork/backends/codex/home` | OAuth browser / device code or `OPENAI_API_KEY` | Live monthly window |
| **DeepSeek DSH** | `@deepseek-ai/dsh@0.3.0-rc.4` (`dsh --profile sdk` stream patch) | `/var/drawork/backends/dsh/home` | Mini-Browser sign-in or `DEEPSEEK_API_KEY` | Account balance |
| **Antigravity** | `agy@1.6.0` (`linux_arm64`, warm `stream-json`) | `/var/drawork/backends/agy/home` | Google OAuth + PKCE code or `GEMINI_API_KEY` | Live 5h &amp; weekly windows |

**`DraworkKernelMcpServer` (Loopback MCP Bridge)**

Official CLI backends previously saw only `/workspace` and text history. In `v1.2.0`, Drawork starts a **`127.0.0.1:<ephemeral>/mcp`** Streamable HTTP server protected by a 128-bit random bearer token (constant-time `MessageDigest.isEqual`) and automatically attaches it to:

- **Codex** (`config.toml` + `DRAWORK_MCP_TOKEN` env var, `enabled = true`, `NO_PROXY=127.0.0.1,localhost,::1`)
- **Antigravity** (`0600` `~/.gemini/config/mcp_config.json`)
- **DeepSeek DSH** (`cordis.patch.yml` when `@deepseek-ai/dsh-mcp-client` is present)

Exposed tools (**29 built-in + enabled Skill SDK tools**): GitHub connector (`github_*`), BM25 memory, `read_table` / `export_file`, `web_search` / `web_fetch` / `tech_hot` / `video_analyze`, `run_python` / `run_js`, `phone_use` / `browser_control`, `drule_*` inbox/quotas/watchers, and external `mcp_call`. All calls obey the caller's `SandboxMode` (`READ_ONLY` blocks mutations; `phone_use` and `memory_delete` require interactive approval outside `FULL_ACCESS`).

<div align="center">
<table>
  <tr>
    <td align="center" width="33%"><img src="docs/media/en/v3_models_en.png" width="220" alt="Models and Engines" /><br /><sub><b>Models &amp; Engines</b><br />4 backends, live sync &amp; effort tiers</sub></td>
    <td align="center" width="33%"><img src="docs/media/en/v110_home_en.png" width="220" alt="Single chat Codex turn" /><br /><sub><b>Single Chat &amp; Hot-Switch</b><br />Warm Codex turn &amp; session isolation</sub></td>
    <td align="center" width="33%"><img src="docs/media/en/v3_home_night_en.png" width="220" alt="Dark mode workspace" /><br /><sub><b>Light &amp; Dark Modes</b><br />Full-screen focus, zero terminal chrome</sub></td>
  </tr>
</table>
<br />
<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/en/v120_quotas_en.png" width="300" alt="Live multi-backend quota windows" /><br /><sub><b>Live Quota Windows</b><br /><code>Codex</code> monthly · <code>Antigravity</code> 5h &amp; weekly · <code>DSH</code> · <code>API Key</code></sub></td>
    <td align="center" width="50%"><img src="docs/media/en/v120_github_connector_en.png" width="300" alt="GitHub Connector card" /><br /><sub><b>GitHub Connector</b><br />Zero-config public API + KeyStore-encrypted PAT</sub></td>
  </tr>
</table>
</div>

> [!NOTE]
> **License (`Apache-2.0-NC-1.0`)**: Distributed under [Apache License 2.0](LICENSE) + [NO CLAUDE Addendum](LICENSE-NO-CLAUDE) + [NOTICE](NOTICE) (source-available). Anthropic/Claude official backends, presets, and branding are removed and excluded from license grants; the generic `anthropic-messages` HTTP/SSE parser remains solely for user-configured compatible third-party endpoints.

---

## Performance & Evidence

All numbers below are directly measured on real hardware or verified CI gates (no estimates):

| Metric | Device / Gate | Measured Result |
| :--- | :--- | :--- |
| **Cold launch (`LaunchState: COLD`)** | `OnePlus 15` (`PLK110`, Android 17) / `Xiaomi M2012K11AC` (Android 13) | **`372 ms`** (`v1.4.0`; `156.6 MB` PSS) / **`292 ms`** (`v0.2.7`; `94.2 MB` PSS) |
| **Warm `dsh --profile sdk` turn** | `Xiaomi M2012K11AC` | **`1.05 s`** (down from `8.7–10.1 s` cold CLI) |
| **Warm `codex app-server` boot** | `OnePlus 15` (Android 17) | **`0.3 s`** warm ready; **`297 ms`** MCP `sync -> initialize -> tools/list` |
| **Warm `agy 1.6.0` turn (`gemini-4-hydrogen`)** | `OnePlus 15` (Android 17) | **`2.57 s` TTFT / `3.17 s` total** (`7.11 s` cold first turn; CLI emits `34–370 B` `text_delta` chunks) |
| **Unit tests (`:app:testLiteDebugUnitTest`)** | JVM (33 suites) | **`257 / 257` passing** (`0` failures; `harness` `60.18%`, `data/local` `70.55%`) |
| **Android Lint (`:app:lintLiteDebug`)** | Gradle (`abortOnError = true`) | **`0` errors** (`387` warnings) |
| **Binary provenance (`verify-binaries`)** | SHA-256 exact set | **`140 / 140` verified** ([BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)) |
| **Instrumentation tests (`androidTest`)** | On-device smoke &amp; gates | **`5` tests** (cold start, `zh`/`en` toggle, KeyStore, `AccessTier` gates) |

Full logs and commands: **[docs/evidence/README.md](docs/evidence/README.md)**.

---

## Drule & Multi-Model Group Chat

Alongside single-agent execution, Drawork ships two optional workspace modules (both marked **`Beta`**):

### Drule (Proactive Assistant + GitHub Connector)
- Full **52-tool + MCP** access in BYOK mode (guarded by Sentinel confirmation for destructive/mutating ops) and **8-round** tool-action execution on `Codex / DSH / Antigravity` with live step status in the header pill.
- **Built-in `GitHubConnectorEngine`**: Zero-config public repo inspection (`stars`, `forks`, `issues`, `PRs`, `releases` with `.atom` fallback, `Actions` CI runs, file reads, search) plus an optional **KeyStore-encrypted PAT** inside `Atelier → Compute` unlocking private repos, code search, unread notifications, and `5,000 req/hr`.
- **Proactive Rhythm & Watchers**: Exact timers, 15 s foreground catch-up, quiet notification inbox sync, and `github://owner/repo/{releases,ci,issues,prs}` or HTTPS watchers that diff before waking the model.
- **3D Interactive Companion**: Offline Three.js bot rendered via offscreen WebGL → transparent WebP bridge directly into Compose (360° drag-to-orbit, 8 poses, full-screen stage).

### Multi-Model Group Chat
- Put **`Codex`**, **`DSH`**, **`Antigravity`**, **`BYOK`**, and **`Drule`** in one shared `#seq` timeline with unified memory, `@mentions`, parallel or relay rounds, and per-member models/access tiers.
- **True Concurrent Parallel Mode**: Pre-warms cold backends in parallel, raises LRU warm limit to `3` (so all 3 official CLIs stay warm together), and skips the write mutex for non-mutating Q&amp;A/review prompts.
- **Reliable Workspace Links**: Clicking `file:///workspace/...`, `%20`-encoded paths, `#L12` anchors, or `.xlsx`/`.docx`/`.html`/`.svg` artifacts opens them directly in the tokenized loopback preview browser across workspaces.

<div align="center">
<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/en/v120_group_setup_en.png" width="250" alt="3-engine Group Chat setup" /><br /><sub><b>3-Engine Group Chat Setup</b><br /><code>Codex</code> · <code>Antigravity</code> · <code>API Key</code> (Parallel / @Mention / Relay)</sub></td>
    <td align="center" width="50%"><img src="docs/media/en/v120_group_en.png" width="250" alt="Live 3-engine parallel Group Chat replies" /><br /><sub><b>Live 3-Engine Parallel Replies</b><br />Shared <code>#seq</code> memory, live <code>TTFT</code> &amp; <code>tok/s</code></sub></td>
  </tr>
</table>
</div>

---

## Architecture

```mermaid
flowchart TB
    UI["Jetpack Compose UI\nSingle Chat · Multi-Model Group Chat (Beta) · Drule (Beta) · Settings"]
    KERNEL["Dra Kernel\nAgentLoop · GroupChatEngine · DruleEngine · ContextCompactor (1.5M) · TurnCheckpointStore"]
    GATE["Security & Control Layer\nByokVaultCrypto (AES-256-GCM) · AccessTier Hard-Gates · Taint Flags · Sentinel"]
    RT["Embedded 64-bit Runtimes\nCPython 3.13 · Node.js 26 · JGit · Sherpa-ONNX · DocParser · Dual Phone-use"]
    MCP["DraworkKernelMcpServer\n127.0.0.1 Streamable HTTP · 128-bit Bearer Token · NO_PROXY"]
    PROOT["Rootless Debian 12 ARM64 PRoot\nIsolated Homes: /var/drawork/backends/{codex, dsh, agy}"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> MCP
    MCP <--> PROOT
    RT -->|Direct SSE| API(("BYOK / Ollama\nLM Studio"))
    PROOT -->|Warm stdio / stream-json| CLI(("Codex / DSH\nAntigravity"))
```

Deep dive: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** (English) · **[docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md)** (Chinese).

---

## Download & Verification (`v1.2.0`)

Official signed APKs are published solely on [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) (latest 3 releases retained: `v1.2.0`, `v1.1.0`, `v1.0.6`). Overwrite-install to keep existing logins, chats, and memories.

> [!TIP]
> **Updating after installing Full (`Full → Lite`)**: Once you have installed the **Full** edition once (without uninstalling or clearing app data), **subsequent updates only require installing the Lite APK unless release notes state otherwise**—your extracted Debian 12 / Node.js / official CLI runtimes and logins stay intact without re-downloading the large Full package.

| Artifact | Edition | Target Devices | Link |
| :--- | :--- | :--- | :--- |
| **`Drawork-1.2.0-lite-arm64-stable.apk`** | **Lite** — Python + Node + JGit + PRoot (on-demand CLI install with mirror switch) | Physical `arm64-v8a` phones (recommended) | [**Download Lite**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-arm64-stable.apk) |
| **`Drawork-1.2.0-full-arm64-stable.apk`** | **Full Offline** — Lite + Debian 12 + Node `26.15.0` + Codex + DSH + Antigravity | Physical `arm64-v8a` phones, zero download | [**Download Full**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-full-arm64-stable.apk) |
| **`Drawork-1.2.0-lite-x86_64-stable.apk`** | **Lite** (`x86_64`) | PC emulators / WSA | [Download x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-x86_64-stable.apk) |
| **`Drawork-1.2.0-lite-universal-stable.apk`** | **Lite Universal** (`arm64` + `x86_64`) | Dual-ABI fallback | [Download Universal](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-universal-stable.apk) |

Verify [`SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/SHA256SUMS) and signing certificate SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24` via `apksigner verify --print-certs`.

---

## Repository Layout & Documentation

```text
Drawork/
├── app/app/src/main/java/com/dra/app/
│   ├── harness/   # AgentLoop, runtimes, PRoot, official backends, DraworkKernelMcpServer, GitHubConnectorEngine
│   ├── data/      # Local stores, checkpoints, encrypted vault, schemas
│   ├── vm/        # AppState extensions for chat, backends, Drule, Group Chat & preview browser
│   └── ui/        # Jetpack Compose screens, MarkdownView, FloatingMiniBrowser, icons
├── scripts/       # verify-binaries, check-docs-consistency, stage-full-backends, lockfile
└── docs/          # ARCHITECTURE*.md, quickstart/, evidence/, device-matrix/, known-limitations/, media/
```

- **Start & Support**: [5-Minute Quickstart](docs/quickstart/README.md) · [Device Matrix](docs/device-matrix/README.md) · [Known Limitations](docs/known-limitations/README.md) · [Support](SUPPORT.md)
- **Trust & Governance**: [Security Policy](SECURITY.md) · [Binary Provenance](BINARY_PROVENANCE.md) · [Dependencies](DEPENDENCIES.md) · [Third-Party Notices](THIRD_PARTY_NOTICES.md) · [License (`Apache-2.0`)](LICENSE) · [NO CLAUDE Addendum](LICENSE-NO-CLAUDE)
- **Project**: [Changelog](CHANGELOG.md) · [Roadmap](ROADMAP.md) · [Contributing](CONTRIBUTING.md) · [Code of Conduct](CODE_OF_CONDUCT.md)

<details>
<summary><strong>Build from Source</strong></summary>

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
bash scripts/check-docs-consistency.sh

# Lite edition (tests + lint + debug APK)
cd app
./gradlew :app:testLiteDebugUnitTest :app:lintLiteDebug :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"

# Full offline edition (arm64-v8a)
cd ..
bash scripts/stage-full-backends.sh
cd app
./gradlew :app:assembleFullRelease --console=plain "-Dorg.gradle.jvmargs=-Xmx4096m"
```

</details>
