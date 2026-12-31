# Drawork Public Roadmap

[English](ROADMAP.md) · [README](README.md) · [Changelog](CHANGELOG.md) · [Verified Evidence](docs/evidence/README.md) · [Known Limitations](docs/known-limitations/README.md)

Our core priority is **trust & verifiability** (reproducible benchmarks, transparent test coverage, clear security boundaries), **first-task retention** (fast BYOK onboarding without blockers), and **maintainable engineering**, before adding heavy new surfaces.

## Status Summary

| Track | Status | Scope |
| :--- | :--- | :--- |
| Signing, ABI Splits & Binary Provenance (`v0.2.2+`) | **Done** | Signed `arm64`/`x86_64`/`universal` APKs, `SHA256SUMS`, `140` exact-set verified binaries |
| Persistent `KernelTaskStore`, `SandboxPolicy` & Skill SDK (`v0.2.5`) | **Done** | Pause/Resume/Cold-Boot Recovery, 3-Tier Sandbox, `.zip` Skill SDK |
| Auto-Proxy, Token Telemetry, Bilingual Loops & Showcase (`v0.2.6`) | **Done** | System/Wi-Fi/VPN proxy cascade, EN 0-leak verification, `update.json` changelog fallback |
| Verifiable Evidence, JaCoCo Coverage & Cost/Health Controls (`v0.2.7`) | **Done** | Budget caps & auto-pause, 4-probe health checkup, Project Space goals, `20 / 20` benchmarks, `docs/evidence/` |
| Official Multi-Backend Clients & Dual `Lite`/`Full` Editions (`v0.3.2`–`v0.3.3`) | **Done (`v0.3.3`)** | Headless isolated Debian 12 + Node 26.15 runtime, inline chat auth card, `ByokVaultCrypto` `v1:`, monochrome `ic_stat_drawork.png`, per-session `LocalRunService` |
| `Apache-2.0-NC-1.0`, Genuine DSH CLI, PRoot/Reliability Remediation & Coverage/Lint Gates (`v0.3.4`) | **Done (`v0.3.4`)** | `NO CLAUDE` addendum (`LICENSE-NO-CLAUDE` / `NOTICE`) & Claude backend removal (4 engines: `Drawork / Codex / DSH / agy`), fail-closed PRoot atomic swap, real `dsh --profile headless --json`, `SessionStore` auto-rebuild, 3-tier memory, `UsageFact`, `MaterialTheme` bridge, `harness >= 60%` & `data/local >= 65%` JaCoCo gates, `0`-error Lint |
| `Drule Beta`, Multi-Model Group Chat `Beta` & Live Quota Windows (`v1.1.0`) | **Done (`v1.1.0`)** | True-alpha 3D Matte Ceramic Lantern-Bot, Atelier 5-tab Workbench, unified `#seq` Group Chat, Codex/Antigravity quota meters |
| Full Audit Closure, Drule `AgentHarness` & Android 16+ Live Updates (`v1.2.0`) | **Done (`v1.2.0`)** | P0/P1/P2 audit remediation, Drule on main `AgentHarness` + dedicated `Atelier -> Compute` model picker, `compileSdk = 36` native `ProgressStyle` Live Updates, fail-closed `SkillSdkEngine` / `ByokStore` / WebView sandboxing |
| Trust, Sentinel v2, Muse Drule Home, Notifications & Multi-Backend Speed (`v1.3.0`) | **Done (`feat/v1.4.0`)** | Tiered Sentinel v2 + undoable `ActionReceipt`s, per-session MCP + CSP/WebView/HTTPS hardening, static-first 3D Muse Drule home, 4 notification card styles, staggered warm backend prewarm & parallel Group Chat, P1 fixes, `ci.yml` JaCoCo gate |
| Memory v2, Spaces/Boards, Side Chats, Quiet Hours, Custom Connectors & Session Encryption (`v1.4.0`) | **In Review (`feat/v1.4.0`)** | BM25+decay Memory v2 + draft review/edit/import-export, linked `AgentSpaceStore` + Saved Boards + Side Chats, Quiet Hours + daily cap + `Retry-After` + opt-in LLM watcher summaries, HTTPS-only `CustomConnectorEngine`, `DruleCalendarWriter`, per-group Drule model override, optional AES-256-GCM session encryption (`255/255` tests; device smoke pending) |

> **Per-Version Known Limitations**: See [docs/known-limitations/README.md](docs/known-limitations/README.md) (e.g., 64-bit `arm64-v8a` / `x86_64` requirement, OEM background kills requiring battery whitelist for multi-minute turns, shared VPN `api.github.com` rate-limits handled via `update.json`).

## Completed in `v0.2.2`
- **Formally Signed ABI-Split Releases**: Separate `Drawork-0.2.2-arm64-stable.apk` (~64.8 MB) and `Drawork-0.2.2-x86_64-stable.apk` (~67.6 MB) plus `universal` fallback—all shipping full local runtimes (CPython 3.13 + Node.js v26 + JGit + Sherpa-ONNX) with published SHA-256 & signing certificate fingerprints.
- **Step-by-Step Permissions**: Removed unused `REQUEST_INSTALL_PACKAGES` and `QUERY_ALL_PACKAGES`; first launch requests **Notifications only** (`POST_NOTIFICATIONS`), while Accessibility, All-Files, Overlay, and Location display clear purpose/impact explanations before requesting.
- **Binary Provenance Manifest**: Full inventory of all **134** checked-in binaries (`BINARY_PROVENANCE.md`) with automated verification scripts (`scripts/verify-binaries.sh` / `.ps1`).
- **Irreversible Action & Prompt-Injection Hard Gate**: Hard confirmation in `Guarded` mode for payment/send/delete/uninstall UI actions and external untrusted-source (`web_fetch`, `video_analyze`, external docs) driven control/shell; `Full Access` keeps pre-action workspace snapshot backups, full audit logs, and an optional 4-second countdown warning.
- **First-Run Onboarding & Offline Demos**: Pre-filled December 2026 model presets (DeepSeek, OpenAI, Anthropic, Gemini, Kimi, GLM, Qwen, MiniMax, Grok, Ollama), 3 curated starter tasks, and lightweight keyless demo previews.
- **On-Disk Voice Cache Management & Feedback Loop**: Settings displays real disk MB usage for SenseVoice ASR & MeloTTS with one-tap deletion; built-in sanitized GitHub Issues feedback launcher and diagnostic redaction.
- **Modular Refactor & Dependency Governance**: Split `AppState.kt`, `Thread.kt`, `SettingsAndParity.kt`, and `HarnessUnitTest.kt` into focused modules (`< 800` lines each); removed `androidx.security:security-crypto` alpha in favor of native `AndroidKeyStore (AES-256-GCM)`.

## Completed in `v0.3.4`
- **License & 4-Engine Scope**: Adopted `Apache-2.0` + `LICENSE-NO-CLAUDE` / `NOTICE` addendum (`Apache-2.0-NC-1.0`) and removed Claude Code backend & Anthropic/Claude branding (retaining `Drawork`, `Codex`, `DSH`, and `agy`).
- **PRoot Hardening & Genuine DSH CLI**: Atomic staging swap, schema-v2 ready marker, 550 MB space guard, `/Download` unbind, `BackendPathMapper` `/workspace` mapping, genuine `dsh --profile headless --json` with per-turn provider/model overlay & real reported usage, and `OfficialBackendEngine` modular split.
- **Reliability, Security, UI & CI Gates**: Stop text preservation + process-tree termination, `SessionStore` auto-rebuild, 3-tier `MemoryStore` + redaction, `UsageFact`, opt-in LAN HTTP & Downloads mirror toggles, `WirelessAdbEngine` RSA overflow fix, `DraTheme -> MaterialTheme` bridge, WCAG AA contrast fixes, **`154 / 154`** unit tests, enforced JaCoCo gates (`harness >= 60%`, `data/local >= 65%`), zero-error Lint (`abortOnError = true`), and `check-docs-consistency` CI gate.

## Completed in `v0.3.3`
- **Unified Backend Credential Vault & `0600` Boot Auto-Scrub (`OfficialBackendEngine.kt`, `SandboxPolicy.kt`)**: Unified all backend secrets under `ByokVaultCrypto` (`AndroidKeyStore AES-256-GCM v1:`, fail-closed memory-only fallback), stopped persisting ephemeral `?token=...` URLs into `backends_state.json` (`0600` permissions + automatic cold-boot scrub), and blocked credential paths across sandbox & Shizuku guards.
- **Fail-Closed Install Self-Test & Online API Key Verification (`OfficialBackendEngine.kt`, `LinuxContainerEngine.kt`)**: Removed always-true `|| stagedPath.isNotBlank()` and `--version || true` branches; all 4 official backends strictly verify API keys online (distinguishing HTTP 401/403 vs network/proxy failures) before storing credentials or marking `signedIn = true`.
- **Zero Reasoning Duplication, Honest CLI Errors, Monochrome Status Icon & Multi-Session Isolation**: Added `emitReasoningIncrement()` and `finalizeCliTurnResult()`, extracted 5-density pure-white transparent-alpha `ic_stat_drawork.png` from `brand.png`, isolated `LocalRunService` notices per `sessionId`, guarded all live chat callbacks with `turnId + turnGen`, and expanded automated unit coverage to **`102 / 102`** passing across 12 suites (`138 / 138` exact-set binaries).

## Completed in `v0.3.2`
- **Zero-Terminal Headless Per-Backend Isolation (`LinuxContainerEngine.kt`, `OfficialBackendEngine.kt`)**: Completely removed interactive Linux terminal UI from Profile/Backends/Chat (retaining only a collapsible read-only isolated log inspector under `Me -> Environment Diagnostics`). Each official backend (`Codex`, `DSH`, `agy`, `Claude`) runs in its own isolated home (`/var/drawork/backends/{codex,dsh,agy,claude}/home`), dedicated env vars, localhost port (`17391` / `1455`), and 10-minute idle auto-sleep.
- **Live Chat Visual Auth Card (`InlineBackendAuthCard`) & Never Nag for API Key**: Sending a message on an unsigned official backend renders a live 3-step visual progress & auth card directly inside the Drawork chat stream with clickable official OAuth/Web login URL, smart browser routing (Floating Mini-Browser for `DSH` with ES2024 WebView polyfill; System Browser for `Codex`/`agy`/`Claude`, 1-tap toggle), inline PKCE code paste, and auto-sync of account models.
- **True 100% Offline `Full` Edition & Mirror-Selectable `Lite` Edition**: Upgraded embedded Linux Node.js to `v26.15.0` with Debian Bookworm ARM64 `libatomic.so.1`, `.tgz` archive bundling (defeating Android `aapt2` `.gz` stripping), and POSIX PAX long-path tar extraction. `Full` pre-bundles Debian 12 + Node 26.15 + official `@deepseek-ai/dsh@0.3.0-rc.3` (`linux-arm64-gnu`) + `Codex` + `agy` + `Claude` for zero-click offline initialization; `Lite` adds live install progress bars and `Auto / China / Global` mirror switching.
- **Authentic 5-Brand Logos & Native Drawork Chat Parity**: Real official logos for `Drawork`, `Codex`, `DSH`, `agy`, and `Claude` across Profile, Composer left capsule, Thread badge, Welcome card, and Assistant headers with frame-1 switching and per-session isolation.

## Completed in `v0.3.0`
- **Official Multi-Backend Agent Clients (`Codex CLI` + `DeepSeek DSH`)**: Unmodified official `@openai/codex@0.178.0-linux-arm64` via Shizuku + `@deepseek-ai/dsh-sdk-minimal@0.3.0-rc.3` inside Node.js 26 V8 (and Desktop DSH Host bridge), Device-Code OAuth / official key login, auto-fetched account models & balance, and instant `Drawork Kernel | Codex CLI | DSH` session hot-switching.
- **Zero-Block Full Access (`FULL_ACCESS`)**: Fixed `/files/workshop` false block; strict `isKeystoreTarget(...)` isolation so only private keys/databases stay protected while workspace/external/Shell/Python/JS/PhoneControl run unobstructed (`freeRiskPromptEnabled = false` by default).
- **Public `/sdcard/Download/Drawork/<workspace>/` Deliverable Mirror**: Automatic dual-write mirror (direct write or zero-permission `MediaStore.Downloads`) for workspace files, scripts, and Agent outputs, opening directly in the system file manager.
- **Phone-use v2 Complete Closure**: Shizuku `UserService` v2 Binder `ParcelFileDescriptor` `screencap -d` + `uiautomator dump` XML parsing, 4-role `rigorous` pipeline (`Planner -> Safety -> Executor -> Auditor`), `AppCapabilityRegistry` (14 apps), `exportTraceAsSkillDraft`, and `30 / 30` benchmarks (`86 / 86` unit tests).

## Completed in `v0.2.7`
- **Hard Cost Budget Guard & Pre-Round Pause**: Track per-task, monthly, and per-workspace USD estimates in `budget_ledger.json` (`$0.00` local Ollama), auto-pause before exceeding limits, and resume with `+$0.50` / `No Cap` / `Cancel` in-card.
- **Stateless 4-Probe Connection Checkup**: Zero-token checkup across phone transport, proxy tunnel detection, GitHub `update.json`, and active BYOK `/models`.
- **Scoped Project Space Overview, 4-Step Onboarding & 20 Standard Kernel Benchmarks**: Editable workspace goals + live counts (`Files / Memory / Tasks / Artifacts / Spend`), guided quickstart bar, and one-tap deterministic `20 / 20` kernel benchmarks (`81 / 81` unit tests, `16.08%` JaCoCo line / `31.5%` `harness/`).

## Completed in `v0.2.6`
- **Multi-Layer System-First Android Auto-Proxy**: Automatic HTTP/SOCKS/VPN detection across all overseas APIs, GitHub, HuggingFace, web search, and video extractors with live `NetworkCallback` invalidation.
- **Accurate Multi-Round & Subagent Telemetry**: Full token aggregation across main + `/multi` turns, isolated `TTFT` vs real decode `tok/s`, and token-weighted `TurnsLedger` 7-day trends.
- **Full English Parity + Real GitHub Release Changelog Loop**: AST regression guard + `173`-node live device English verification (`0` CJK leaks), CI automated `CHANGELOG*.md` extraction into `update.json`, proxy-aware `update.json` rate-limit fallback, and 1080p showcase media.

## Completed in `v0.2.5`
- **Persistent `KernelTaskStore` State Machine**: Round-boundary checkpoints (`PENDING` / `RUNNING` / `PAUSED` / `WAITING_APPROVAL` / `RETRYING` / `INTERRUPTED` / `COMPLETED`), pause/resume/retry/cancel, and cold-boot OS-kill recovery.
- **3-Tier `SandboxPolicy` & `ResultVerifier`**: `READ_ONLY` / `WORKSPACE_WRITE` / `FULL_ACCESS` isolation, subprocess secret env sanitization, live audit stream, and post-tool file/OOXML/PDF/traceback verification.
- **GUI Execution Control Center (`ControlCenterWidgets.kt`) & Full English Parity**: Interactive runtime control bar, live sandbox/audit sheet, and 100% English coverage across all 51 tools & marketplace skills (`74 / 74` unit tests green).
- **Workspace Artifact Registry & Declarative `.zip` Skill SDK**: SHA-256 tracked workspace artifacts auto-linked via `[[wikilink]]`, SAF file index, multi-step `app_flow` accessibility recipes, and permission-gated `SkillSdkEngine` plugins.
- **Git-Tracked Agent Progress Ledger (`docs/PROGRESS.md`)**: Persistent handoff & build/release checklist stored directly in the repository.

## Completed in `v0.2.3` & `v0.2.4`
- **In-App GitHub Release Updater & 3-Release History**: Added `AppUpdateEngine.kt` checking `api.github.com/repos/bilimamaqiu/Drawork/releases`, auto-matching device ABI APK + `SHA256SUMS`, rendering the latest 3 releases' changelogs in **Me -> Check for Updates** without requesting `REQUEST_INSTALL_PACKAGES`.
- **Automatic Bilingual Localization & Live On-Device Demos**: Added `Auto` / `中文` / `English` system-locale sync, localized `@Subagent` templates and runtime diagnostics, and published real recorded GIFs + UI showcases in both Chinese (`docs/media/`) and English (`docs/media/en/`) alongside [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
- **Embedded Node.js `run_js` Fix & Regression Coverage**: Enabled `V8Runtime.allowEval(true)` and verified `Node.js 26.10.0` (`BigInt`) + `CPython 3.13.9` concurrent subagents live on device (`JsAndByokRegressionTest.kt`).
- **Second-Pass Modularization & Clean Error Logging**: Split the remaining 5 `>1,500`-line files (`ModelByokGateway.kt`, `FloatingMiniBrowser.kt`, `PhoneControlEngine.kt`, `EngineNet.kt`, `EngineRuntimes.kt`) into clean focused modules (`<= 788` lines each) and replaced all 9 empty Kotlin `catch` blocks with `DraLog.w(...)`.
- **On-Device Instrumentation Smoke Suite (`androidTest`)**: Added `DraworkSmokeAndroidTest.kt` verifying cold startup, bilingual runtime switching, real `AndroidKeyStore` encryption roundtrips, and `AccessTier` risk gates; CI builds `:app:assembleDebugAndroidTest` on every push and PR.
- **GitHub Storefront & Apache-2.0 Recognition**: Fixed full standard `LICENSE` detection (`Apache-2.0`), set repository About Website & Topics (`android-app`, `coding-agent`, `llm`), uploaded a `1280×640` Social Preview banner, and trimmed GitHub Releases strictly to the latest 3 signed historical releases (`v0.2.4`, `v0.2.3`, `v0.2.2`).

## Upcoming Milestones (`v0.4.0+`)
- **Zero-Config Interactive Demo (`Q1`) & First-Launch Health Check (`Q6`)**: Instant runnable sandbox demo before adding any API key, paired with a quick first-launch runtime & connectivity checkup.
- **Rich HTML Export (`Q3`), mDNS LAN Model Discovery (`Q4`) & 4-Mode Workspace (`Explore / Plan / Build / Operate`)**: One-tap standalone HTML report exports, automatic Ollama/LM Studio discovery on LAN, and structured execution modes.
- **Modularize Remaining Medium-Large Files (`1,000–1,500` lines)**: Split `MarkdownView.kt`, `ComposerBar.kt`, `SkillMarketMcp.kt`, `AgentLoop.kt`, and `ModelsScreen.kt` down to `<= 800` lines each.
- **Expanded Android Emulator & OEM Matrix in CI**: Automated multi-API UI smoke runs across Android 10–15 (`arm64-v8a` / `x86_64`) plus automated dependency CVE checks on PRs.
- **Community Curated Local Skills & MCP Presets**: Verified community recipe directory for zero-backend mobile workflows.
