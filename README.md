<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/media/en/hero_v141_dark_en.png" />
    <img src="docs/media/en/hero_v141_light_en.png" width="900" alt="Drawork v1.4.2 — On-device AI execution kernel for Android" />
  </picture>
</a>

<p><b>Run CPython 3.13, Node.js 26, and three official CLIs right inside an Android phone — no terminal, no cloud proxy.</b></p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/Release-v1.4.2-0f172a?style=for-the-badge&logo=android&logoColor=white&labelColor=020617" alt="Download Drawork v1.4.2" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="GitHub Stars" /></a>
  <a href="README_ZH.md"><img src="https://img.shields.io/badge/%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87-334155?style=for-the-badge" alt="简体中文" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="Downloads" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/Binaries-140_Audited-475569?style=flat-square" alt="140 Audited Binaries" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/License-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0-NC" /></a>
</p>

<p>
  <a href="#on-device-screenshots--demos"><b>Showcase</b></a> &nbsp;·&nbsp;
  <a href="#download"><b>Download</b></a> &nbsp;·&nbsp;
  <a href="#what-drawork-is"><b>Overview</b></a> &nbsp;·&nbsp;
  <a href="#four-engines--loopback-mcp"><b>Backends &amp; MCP</b></a> &nbsp;·&nbsp;
  <a href="#measured-numbers"><b>Benchmarks</b></a> &nbsp;·&nbsp;
  <a href="#architecture--security-scope"><b>Architecture</b></a>
</p>

</div>

---

## On-Device Screenshots & Demos

Every screenshot below was captured fresh in new sessions on a **OnePlus 15 (Android 17, PLK110)** for `v1.4.1` (status bar cropped).

> **[▶ Watch the English showcase video (`drawork_showcase_en.mp4`, ~14 s)](docs/media/en/drawork_showcase_en.mp4)**

### 1. Drule Proactive Assistant (Beta)

One default model picker with live auto-refreshing quotas across all three official backends, plus scheduled routines, public GitHub repo watches, random-interval check-ins, and shared Markdown brain docs (`SOUL.md`, `USER.md`, `MEMORY.md`, `GOALS.md`, `JOURNAL.md`).

<div align="center">
<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/en/v141_drule_en.png" width="240" alt="Drule default model and live quotas" /><br /><sub><b>Default Model &amp; Live Quotas</b><br /><code>Codex</code>, <code>Antigravity</code>, and <code>DeepSeek DSH</code> signed in</sub></td>
    <td align="center" width="50%"><img src="docs/media/en/v141_models_en.png" width="240" alt="Models and engines screen" /><br /><sub><b>Models &amp; Engines</b><br />Live account sync and effort tiers per backend</sub></td>
  </tr>
</table>
</div>

### 2. Multi-Model Group Chat (Beta)

Put `OpenAI Codex`, `DeepSeek DSH`, and `Antigravity` in one shared `#seq` timeline. They reply in parallel, read the same memory ledger, and keep independent models and access tiers.

<div align="center">
<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/en/v141_group_setup_en.png" width="240" alt="New 3-engine group chat setup" /><br /><sub><b>New Parallel Group Chat</b><br />Mix <code>Codex</code>, <code>DSH</code>, <code>Antigravity</code>, <code>API Key</code>, and <code>Drule</code></sub></td>
    <td align="center" width="50%"><img src="docs/media/en/v141_group_en.png" width="240" alt="3-engine parallel replies in Group Chat" /><br /><sub><b>Live Parallel Replies</b><br />Real <code>TTFT</code>, <code>tok/s</code>, and <code>#seq</code> snapshot tags</sub></td>
  </tr>
</table>
</div>

### 3. Chats Across Backends

Open a fresh chat on any backend from the same UI. Each CLI lives in its own isolated `HOME` directory so logins never collide.

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/en/v141_chat_codex_en.png" width="185" alt="OpenAI Codex chat" /><br /><sub><b>OpenAI Codex</b><br /><code>gpt-6-luna</code></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v141_chat_dsh_en.png" width="185" alt="DeepSeek DSH chat" /><br /><sub><b>DeepSeek DSH</b><br /><code>deepseek-flash</code></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v141_chat_agy_en.png" width="185" alt="Antigravity chat" /><br /><sub><b>Antigravity</b><br /><code>gemini-helium</code></sub></td>
    <td align="center" width="25%"><img src="docs/media/en/v141_chat_api_en.png" width="185" alt="BYOK API chat" /><br /><sub><b>BYOK API</b><br /><code>DeepSeek V4.1 Flash</code></sub></td>
  </tr>
</table>
</div>

### 4. On-Device Execution & Live GIFs

Drawork runs CPython 3.13 directly on-device and exposes it to official CLIs over an authenticated loopback MCP bridge. Below, `run_python` computes and verifies the sum of squares from 1 to 100 and renders a native `CSV`/`PNG`-exportable table card.

<div align="center">
<img src="docs/media/en/v141_local_exec_en.png" width="260" alt="On-device run_python execution and rendered table" />
</div>

<br />

<div align="center">
<table>
  <tr>
    <th width="25%">DSH Streaming</th>
    <th width="25%">Diff &amp; 1-Tap Rollback</th>
    <th width="25%">Node + Python Parallel</th>
    <th width="25%">Approval Hard-Gate</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/en/demo_dsh_streaming_en.gif" width="185" alt="DeepSeek DSH streaming demo" /></td>
    <td align="center"><img src="docs/media/en/demo_python_rollback_en.gif" width="185" alt="Unified Diff and rollback demo" /></td>
    <td align="center"><img src="docs/media/en/demo_subagents_en.gif" width="185" alt="Parallel Node and Python subagents demo" /></td>
    <td align="center"><img src="docs/media/en/demo_safety_gate_en.gif" width="185" alt="Irreversible action approval gate demo" /></td>
  </tr>
  <tr>
    <td>Warm <code>dsh --profile sdk</code> streams reasoning and text deltas live.</td>
    <td>Python writes an <code>.xlsx</code> sheet, shows Unified Diff, and reverts cleanly.</td>
    <td>Concurrent Node.js 26 and CPython 3.13 subagents finish in ~2 s.</td>
    <td>Deletes, sends, and payments always prompt for one-shot approval.</td>
  </tr>
</table>
</div>

---

## Download

The latest release is **`v1.4.2`**. Overwrite-installing keeps existing logins, chats, and memories intact.

> **Updating from Full to Lite**: Once you install the **Full** APK once (without uninstalling or clearing data), **later updates only need the Lite APK unless release notes say otherwise**. Your extracted Debian 12, Node.js, and official CLI runtimes stay on disk.

| Artifact | What's Inside | Best For | Link |
| :--- | :--- | :--- | :--- |
| `Drawork-1.4.2-lite-arm64-stable.apk` | Python + Node + JGit + PRoot (on-demand CLI install with mirror switch) | Everyday `arm64-v8a` phones | [**Download Lite**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.2/Drawork-1.4.2-lite-arm64-stable.apk) |
| `Drawork-1.4.2-full-arm64-stable.apk` | Lite + Debian 12 + Node `26.15.0` + Codex + DSH + Antigravity | First-time offline setup | [**Download Full**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.2/Drawork-1.4.2-full-arm64-stable.apk) |
| `Drawork-1.4.2-lite-x86_64-stable.apk` | Lite (`x86_64`) | Emulators / WSA | [Download x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.2/Drawork-1.4.2-lite-x86_64-stable.apk) |
| `Drawork-1.4.2-lite-universal-stable.apk` | Lite (`arm64` + `x86_64`) | Dual-ABI fallback | [Download Universal](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.2/Drawork-1.4.2-lite-universal-stable.apk) |

Verify [`SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.2/SHA256SUMS) and signing certificate SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24` via `apksigner verify --print-certs`.

---

## What Drawork Is

Drawork is a local-first AI execution kernel for 64-bit Android (`arm64-v8a` / `x86_64`, Android 8.0–17). Bring your own API keys or official accounts — there is no built-in proxy and no telemetry.

- **Bundled runtimes**: CPython 3.13.9 (JNI), Node.js 26.10.0 (Javet V8), Eclipse JGit, toybox 0.8.6, and Sherpa-ONNX offline speech.
- **Rootless Linux container**: Debian 12 ARM64 PRoot hosting isolated copies of OpenAI Codex, DeepSeek DSH, and Google Antigravity.
- **52 built-in tools + capability registry**: `KernelCapabilityRegistry` tracks 68 tool schemas across files, Git, Python/Node, Office export (`.xlsx`/`.docx`/`.pdf`), web/video analysis, BM25 memory, subagents, GitHub connector, and dual-track Shizuku-free `Phone-use`.
- **Checkpoints & portable memory**: `TurnCheckpointStore` records per-turn snapshots for Unified Diff rollbacks. Memory uses BM25 + `[[wikilink]]`, redacts secrets before writing, and exports/imports clean Markdown or JSON bundles.
- **Floating preview browser**: Tap `file:///workspace/...`, `%XX`-encoded paths, or `#L12` anchors in chat to preview HTML, SVG, images, or Office files over a tokenized loopback HTTP server.

<details>
<summary><strong>All 52 Built-in Local Tools</strong></summary>

| Domain | Count | Tools |
| :--- | :---: | :--- |
| Files &amp; Git | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` |
| Web &amp; Video | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot`, `download_job`, `video_analyze`, `video_fastlook` |
| Runtimes &amp; Frames | 6 | `run_python`, `run_js`, `shell`, `calc`, `now`, `video_extract_frames` |
| Docs &amp; Tables | 2 | `read_table`, `export_file` (CSV / XLSX / DOCX / PDF / MD) |
| Memory &amp; Input | 5 | `memory_save`, `memory_get`, `memory_list`, `memory_delete`, `ask_user` |
| Planning &amp; Analysis | 3 | `todo_write`, `score_options`, `expert_panel` |
| Subagents &amp; Tasks | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| UI, Browser &amp; MCP | 9 | `quick_app_action`, `computer_control`, `phone_use`, `browser_control`, `desktop_ground`, `desktop_recover`, `install_tool`, `remove_tool`, `mcp_call` |

</details>

---

## Four Engines & Loopback MCP

| Engine | Lockfile Version (`scripts/full-backends-lock.json`) | Isolated Home | Auth | Quota |
| :--- | :--- | :--- | :--- | :--- |
| API Key (BYOK) | Kotlin + Python 3.13 + Node 26 + JGit | App sandbox | DeepSeek / OpenAI / Gemini / Ollama / LM Studio | Balance probe &amp; budget caps |
| OpenAI Codex | `@openai/codex@0.178.0-linux-arm64` | `/var/drawork/backends/codex/home` | OAuth / device code or `OPENAI_API_KEY` | Monthly window |
| DeepSeek DSH | `@deepseek-ai/dsh@0.3.0-rc.4` | `/var/drawork/backends/dsh/home` | Mini-Browser login or `DEEPSEEK_API_KEY` | Account balance |
| Antigravity | `agy@1.6.0` | `/var/drawork/backends/agy/home` | Google OAuth + PKCE or `GEMINI_API_KEY` | 5h &amp; weekly windows |

`DraworkKernelMcpServer` binds `127.0.0.1:<ephemeral>/mcp` with a 128-bit random bearer token and sets `NO_PROXY=127.0.0.1,localhost,::1`. It attaches automatically to Codex (`config.toml`), Antigravity (`~/.gemini/config/mcp_config.json`), and DSH (`cordis.patch.yml` when `@deepseek-ai/dsh-mcp-client` is installed).

---

## Measured Numbers

| Metric | Device / Gate | Result |
| :--- | :--- | :--- |
| Cold start | OnePlus 15 (Android 17) / Xiaomi M2012K11AC (Android 13) | `372 ms` (`156.6 MB` PSS) / `292 ms` (`94.2 MB` PSS) |
| Warm `dsh --profile sdk` turn | Xiaomi M2012K11AC | `1.05 s` (vs `8.7–10.1 s` cold CLI) |
| Warm `codex app-server` / MCP | OnePlus 15 | `0.3 s` ready / `297 ms` (`initialize` + `tools/list`) |
| Warm `agy 1.6.0` turn | OnePlus 15 | `2.57 s` TTFT / `3.17 s` total (`7.11 s` cold first turn) |
| Targeted unit tests (`1.4.1`) | JVM | `13 / 13` (`V150*` `9/9` + `V160*` `4/4`) |
| Prior full suite / Lint (`feat/v1.5.0`) | JVM / Gradle | `266 / 266` (34 suites) / Lint `0` errors (`389` warnings) |
| Prebuilt binaries | SHA-256 exact set | `140 / 140` ([BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)) |

Logs and reproduction commands: [docs/evidence/README.md](docs/evidence/README.md) · [Device Matrix](docs/device-matrix/README.md) · [Known Limitations](docs/known-limitations/README.md).

---

## Architecture & Security Scope

```mermaid
flowchart TB
    UI["Jetpack Compose\nChat · Group Chat (Beta) · Drule (Beta) · Settings"]
    KERNEL["Dra Kernel\nAgentLoop · GroupChatEngine · DruleEngine · DruleMindEngine · TurnCheckpointStore"]
    GATE["Policy & Vault\nByokVaultCrypto (AES-256-GCM) · AccessTier · Taint Flags · Sentinel"]
    RT["On-Device 64-bit Runtimes\nCPython 3.13 · Node.js 26 · JGit · Sherpa-ONNX · Dual Phone-use"]
    MCP["DraworkKernelMcpServer\n127.0.0.1 Streamable HTTP · Bearer Token · NO_PROXY"]
    PROOT["Debian 12 ARM64 PRoot\n/var/drawork/backends/{codex, dsh, agy}"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> MCP
    MCP <--> PROOT
    RT -->|Direct SSE| API(("BYOK / Ollama\nLM Studio"))
    PROOT -->|stdio / stream-json| CLI(("Codex / DSH\nAntigravity"))
```

- Access tiers and Sentinel are **app-level approval policies**, not an OS/kernel sandbox; official CLIs execute inside PRoot.
- API keys, custom connector tokens, and optional session encryption use AndroidKeyStore `AES-256-GCM`.
- **License (`Apache-2.0-NC-1.0`)**: Published under [Apache-2.0](LICENSE) with [LICENSE-NO-CLAUDE](LICENSE-NO-CLAUDE) and [NOTICE](NOTICE). Anthropic/Claude official backends, presets, and branding are removed and excluded; the generic `anthropic-messages` HTTP/SSE parser remains solely for user-configured compatible endpoints.

---

## Docs & Source Build

- Start: [5-Minute Quickstart](docs/quickstart/README.md) · [Architecture](docs/ARCHITECTURE.md) · [Changelog](CHANGELOG.md) · [Support](SUPPORT.md)
- Governance: [Security](SECURITY.md) · [Dependencies](DEPENDENCIES.md) · [Third-Party Notices](THIRD_PARTY_NOTICES.md) · [Contributing](CONTRIBUTING.md) · [Roadmap](ROADMAP.md)

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
bash scripts/check-docs-consistency.sh

cd app
./gradlew :app:testLiteDebugUnitTest :app:lintLiteDebug :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
```
