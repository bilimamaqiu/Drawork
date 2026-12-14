# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases).

## [0.2.6] - 2026-12-14

### Added & Improved
- **System-First Multi-Layer Android Auto-Proxy (`PhoneHttp.kt`, `DraApp.kt`)**: Automatically resolves Android `ConnectivityManager` / Wi-Fi `ProxyInfo`, `JVM ProxySelector`, active VPN `TUN` routes, and local HTTP/SOCKS ports with direct auto-fallback and live `NetworkCallback` cache invalidation across GitHub, HuggingFace, BYOK model gateways, web search, and overseas video extractors.
- **Accurate Multi-Round & Subagent Telemetry (`ModelCapabilities.kt`, `ModelByokGateway.kt`, `AgentLoop.kt`, `AccessTier.kt`)**: Properly merges streaming usage chunks across retries and concurrent `/multi` subagent calls, separates real `TTFT` latency from single-burst decode rates (`computeGenTps`), and drives `TurnsLedger` 7-day activity trends with genuine token weights.
- **GitHub Release + In-App Changelog Loop (`.github/workflows/release-apk.yml`, `AppUpdateEngine.kt`, `ProfileAndAboutScreens.kt`)**: Release CI automatically extracts matching EN/ZH sections from `CHANGELOG.md` and `CHANGELOG_ZH.md` into `dist/update.json` and Release notes; in-app updater adds proxy-aware `update.json` fallback against GitHub API rate limits and renders localized changelog history even when offline.
- **1080p Showcase Media**: Added [docs/media/drawork_showcase_landscape.mp4](docs/media/drawork_showcase_landscape.mp4) (`1920×1080`, `5.88 MB`) to `README.md` / `README_ZH.md` alongside a synchronized vertical `1080×1920` promo cut.

### Fixed & Verified on Device
- **Complete English Mode Parity & AST Regression Guard**: Eliminated remaining untranslated Chinese strings across floating browser, local service, crash reporter, voice controls, and extensions (`S.isZh()`), enforced by `UiComponentsAndRoutesTest.uiAndVmFiles_haveNoUngatedChineseToastOrTitleLeaks`.
- **Live Physical Hardware Verification (`Xiaomi M2012K11AC · Android 13`)**: Ran `DraworkSmokeAndroidTest` (`3 / 3` passed), verified live cold startup (`414 ms`), verified live GitHub Release changelog extraction in both Chinese and English, and audited all 6 top-level screens/dialogs (`173` nodes, `0` CJK leaks in English mode).

---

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
