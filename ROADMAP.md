# Drawork Public Roadmap

[English](ROADMAP.md) · [README](README.md) · [Changelog](CHANGELOG.md) · [Verified Evidence](docs/evidence/README.md) · [Known Limitations](docs/known-limitations/README.md)

Our core priority is **trust & verifiability** (reproducible benchmarks, transparent test coverage, clear security boundaries), **first-task retention** (fast BYOK onboarding without blockers), and **maintainable engineering**, before adding heavy new surfaces.

## Status Summary

| Track | Status | Scope |
| :--- | :--- | :--- |
| Signing, ABI Splits & Binary Provenance (`v0.2.2+`) | **Done** | Signed `arm64`/`x86_64`/`universal` APKs, `SHA256SUMS`, `134` verified binaries |
| Persistent `KernelTaskStore`, `SandboxPolicy` & Skill SDK (`v0.2.5`) | **Done** | Pause/Resume/Cold-Boot Recovery, 3-Tier Sandbox, `.zip` Skill SDK |
| Auto-Proxy, Token Telemetry, Bilingual Loops & Showcase (`v0.2.6`) | **Done** | System/Wi-Fi/VPN proxy cascade, EN 0-leak verification, `update.json` changelog fallback |
| Verifiable Evidence, JaCoCo Coverage & Cost/Health Controls (`v0.2.7`) | **Done** | Budget caps & auto-pause, 4-probe health checkup, Project Space goals, `20 / 20` benchmarks, `docs/evidence/` |
| Official Multi-Backend Clients (`Codex` + `DSH` + `agy` + `Claude`) & Dual `Lite`/`Full` Editions (`v0.3.1`) | **Done (`v0.3.1`)** | Redesigned `Me` profile with exposed 5-brand vector icons & inline BYOK keys, minimal Home, `Lite` (~68MB + DSH) vs `Full` (Codex+`agy`+Claude+DSH), built-in Wireless ADB, & 42-Intent Dual Phone-use |
| Medium-Large File Split (`<= 800` lines) & CI Emulator Matrix | **Planned** | Split 5 remaining `1,000–1,500`-line files; Android 10–17 CI emulator UI runs |

> **Per-Version Known Limitations**: See [docs/known-limitations/README.md](docs/known-limitations/README.md) (e.g., 64-bit `arm64-v8a` / `x86_64` requirement, OEM background kills requiring battery whitelist for multi-minute turns, shared VPN `api.github.com` rate-limits handled via `update.json`).

## Completed in `v0.2.2`
- **Formally Signed ABI-Split Releases**: Separate `Drawork-0.2.2-arm64-stable.apk` (~64.8 MB) and `Drawork-0.2.2-x86_64-stable.apk` (~67.6 MB) plus `universal` fallback—all shipping full local runtimes (CPython 3.13 + Node.js v26 + JGit + Sherpa-ONNX) with published SHA-256 & signing certificate fingerprints.
- **Step-by-Step Permissions**: Removed unused `REQUEST_INSTALL_PACKAGES` and `QUERY_ALL_PACKAGES`; first launch requests **Notifications only** (`POST_NOTIFICATIONS`), while Accessibility, All-Files, Overlay, and Location display clear purpose/impact explanations before requesting.
- **Binary Provenance Manifest**: Full inventory of all **134** checked-in binaries (`BINARY_PROVENANCE.md`) with automated verification scripts (`scripts/verify-binaries.sh` / `.ps1`).
- **Irreversible Action & Prompt-Injection Hard Gate**: Hard confirmation in `Guarded` mode for payment/send/delete/uninstall UI actions and external untrusted-source (`web_fetch`, `video_analyze`, external docs) driven control/shell; `Full Access` keeps pre-action workspace snapshot backups, full audit logs, and an optional 4-second countdown warning.
- **First-Run Onboarding & Offline Demos**: Pre-filled December 2026 model presets (DeepSeek, OpenAI, Anthropic, Gemini, Kimi, GLM, Qwen, MiniMax, Grok, Ollama), 3 curated starter tasks, and lightweight keyless demo previews.
- **On-Disk Voice Cache Management & Feedback Loop**: Settings displays real disk MB usage for SenseVoice ASR & MeloTTS with one-tap deletion; built-in sanitized GitHub Issues feedback launcher and diagnostic redaction.
- **Modular Refactor & Dependency Governance**: Split `AppState.kt`, `Thread.kt`, `SettingsAndParity.kt`, and `HarnessUnitTest.kt` into focused modules (`< 800` lines each); removed `androidx.security:security-crypto` alpha in favor of native `AndroidKeyStore (AES-256-GCM)`.

## Completed in `v0.3.1`
- **Dual Edition APKs (`Lite` vs `Full All-in-One`)**: `Lite` (~68 MB with built-in CPython 3.13 + Node 26 + JGit + DeepSeek DSH `assets/node/dsh_minimal.zip`) alongside `Full` (`arm64-v8a`, staging official `Codex CLI`, `Antigravity agy`, and `Claude Code CLI` into `jniLibs` during CI).
- **Redesigned `Me` Profile & Brand Logo Matrix**: Inline BYOK API key & model switching right on `Me`, zero-prose 5-brand official logo strip (`Drawork | Codex | DSH | agy | Claude`) opening compact action sheets, plus minimal opening Home welcome.
- **Built-in Wireless ADB & Dual-Engine Phone-use**: Pure-Kotlin local ADB loopback + `NsdManager` discovery, removed the 0/5 onboarding lock, and added 42 zero-permission Android Intent / DeepLink actions + Stealth WebView.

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

## Upcoming Milestones
- **Modularize Remaining Medium-Large Files (`1,000–1,500` lines)**: Split `MarkdownView.kt`, `ComposerBar.kt`, `SkillMarketMcp.kt`, `AgentLoop.kt`, and `ModelsScreen.kt` down to `<= 800` lines each.
- **Expanded Android Emulator & OEM Matrix in CI**: Automated multi-API UI smoke runs across Android 10–17 (`arm64-v8a` / `x86_64`) plus automated dependency CVE checks on PRs.
- **Community Curated Local Skills & MCP Presets**: Verified community recipe directory for zero-backend mobile workflows.
