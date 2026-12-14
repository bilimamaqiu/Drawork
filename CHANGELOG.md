# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases).

## [0.2.5] - 2026-12-14

### Added
- **Persistent KernelTask State Machine (`KernelTaskStore.kt`, `AppStateKernelTasksExtensions.kt`)**: Atomically persists ReAct turn state under `<filesDir>/tasks/` with full lifecycle transitions (`PENDING`, `RUNNING`, `PAUSED`, `WAITING_APPROVAL`, `RETRYING`, `INTERRUPTED`, `FAILED`, `COMPLETED`, `CANCELLED`), supporting user Pause, zero-loss Resume, Retry, Cancel, and cold-boot OS-kill recovery (`markInterruptedOnColdBoot`).
- **3-Tier Execution Sandbox & Deterministic Result Verifier (`SandboxPolicy.kt`, `ResultVerifier.kt`)**: Enforces `READ_ONLY`, `WORKSPACE_WRITE`, and `FULL_ACCESS` modes against workspace escapes and private keystore/prefs paths, strips sensitive secrets (`API_KEY`/`TOKEN`/`PASSWORD`/`KEYSTORE`) from subprocess environments, logs live audit events, and deterministically validates written files, OOXML/PDF exports, and Python/JS tracebacks.
- **GUI Execution Control Center (`ControlCenterWidgets.kt`)**: Added `KernelControlBar`, interactive sandbox tier switcher, live sandbox audit drawer, and one-tap recoverable task cards.
- **Workspace Artifact Registry, Wikilink KB & `app_flow` Recipes (`WorkspaceArtifactEngine.kt`, `LocalAppScripts.kt`)**: Indexes generated spreadsheets/PDFs/HTML under `<filesDir>/artifacts/`, cross-links them into `MemoryStore` via `[[Task:<id>]]`, speeds up SAF `@file` lookups, and adds deterministic multi-step accessibility `app_flow` recipes (`click`/`type`/`scroll` + text assertions).
- **Declarative Skill SDK Engine (`SkillSdkEngine.kt`, `CapabilitiesScreens.kt`)**: Supports importing `.zip` / `drawork-skill.json` skill packages under `<filesDir>/skills_sdk/` binding Python/Node runtime tools (`skill__<id>__<tool>`) with mandatory permission pre-review before tool schemas activate.
- **Persistent Project Progress & Recovery Ledger (`docs/PROGRESS.md`)**: Tracks milestones, test baselines, and release workflow state directly in Git.

### Fixed & Verified
- **Full English Parity (`ToolsCatalog.kt`, `SkillMarketMcp.kt`)**: Verified clean English titles and descriptions across all **51** built-in tools, marketplace items, skill entries, and kernel prompts (`74 / 74` unit tests passing across 8 suites).

---

## [0.2.4] - 2026-12-12

### Added
- **On-Device Instrumentation & Compose UI Smoke Suite (`androidTest`)**: Added `DraworkSmokeAndroidTest.kt` verifying cold startup without upfront sensitive blockers, live English/Chinese runtime switching, real `AndroidKeyStore` AES-256-GCM BYOK encryption roundtrips, and `AccessTier` irreversible + untrusted-taint gating; updated `.github/workflows/ci.yml` to build `:app:assembleDebugAndroidTest` on every push and PR.
- **English Live On-Device Demos & Storefront Polish**: Added 12 real English screenshots and 3 recorded demo GIFs under `docs/media/en/`, fixed standard `Apache-2.0` `LICENSE` detection, added repository About Homepage + concise tagline + Social Preview banner.

### Fixed & Refactored
- **Modularized Remaining `>1,500`-Line Files (`<= 800` lines each)**: Split `FloatingMiniBrowser.kt`, `EngineRuntimes.kt`, `ModelByokGateway.kt`, `EngineNet.kt`, and `PhoneControlEngine.kt` cleanly into focused modules (`<= 788` lines each).
- **Eliminated All 9 Empty Kotlin `catch` Blocks**: Replaced silent catches with `DraLog.w(...)` diagnostic logging across `AccessTier`, `DocParserEngine`, `EngineFs`, `NodesWorkspaces`, `PhoneControlEngine`, `VoiceAndDoodleKit`, and `EnginePy`.
- **Full English Parity & Preset Reliability**: Localized built-in `@Subagent` templates (`@CodeReviewer`, `@MarketAnalyst`, `@PaperReader`, `@WebDesigner`, `@DataChecker`), runtime self-check device profile labels, and `close` dialog string; added missing `reasoningEfforts` options to the `deepseek-v4-pro` preset; tightened in-app changelog list to the latest **3** releases; verified `run_js` async result bridge regression test.

---

## [0.2.3] - 2026-12-12

### Added
- **In-App GitHub Release Updater & Changelog Viewer**: Queries `api.github.com/repos/bilimamaqiu/Drawork/releases` directly on device (`AppUpdateEngine.kt`), detects newer semantic versions with debounced background checks, selects the matching `arm64-v8a` / `x86_64` APK asset, reads `SHA256SUMS` for one-tap verification, renders multi-release changelogs inside **Me -> Check for Updates**, **About**, and **Settings**, and hands off downloads via system browser (`zero` `REQUEST_INSTALL_PACKAGES` permission).
- **Automatic Bilingual Localization (`Auto` / `中文` / `English`)**: Added system-locale auto-detection (`S.langMode = "auto"`) with manual override in **Settings**, live `ON_RESUME` locale sync, and full English/Chinese parity across BYOK onboarding, license & data-boundary dialogs, runtime diagnostics, file inspector, mini-browser controls, share cards, and error/toast prompts.
- **Dra Kernel Documentation & Live Demos**: Added [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) / [docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md), measured hardware benchmarks (`Xiaomi M2012K11AC`), real recorded demo GIFs, and UI gallery.

### Fixed
- **Embedded Node.js `run_js` Code Evaluation**: Enabled `V8Runtime.allowEval(true)` (`allowCodeGenerationFromStrings`) when initializing `NodeRuntime` isolates (`EngineRuntimes.kt`), cleared `globalThis.result` cleanly between runs, and added `result` fallback extraction alongside expression and `console.log` returns. Verified live on device running `Node.js 26.10.0` (`BigInt`) concurrently with `CPython 3.13.9`.
- **Unified Branding**: Standardized remaining in-app references cleanly to `Drawork`.
