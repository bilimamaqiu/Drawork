# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases).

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

---

## [0.2.2] - 2026-12-12

### Security & Trust
- **Formally Signed Releases**: Dedicated release keystore signing (`SHA-256: 83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`) with `SHA256SUMS` verification.
- **Android Keystore Vault (`AES-256-GCM`)**: Replaced `androidx.security:security-crypto:1.1.0-alpha06` with hardware-backed `AndroidKeyStore` (`AES/GCM/NoPadding`) and automatic legacy vault migration. Zero `alpha`/`beta` production dependencies remain.
- **Step-by-Step Permissions**: Removed `REQUEST_INSTALL_PACKAGES` and `QUERY_ALL_PACKAGES` from `AndroidManifest.xml`; first launch requests `POST_NOTIFICATIONS` only. Sensitive permissions (Accessibility, All-Files, Overlay, Location) present clear rationale dialogs before requesting.
- **Irreversible & Prompt-Injection Risk Gates**: `AccessTier.evaluateRisk` guards irreversible actions (`delete_file`, payment/send/delete/uninstall UI actions, destructive shell/Python/JS) and external untrusted-source taint (`web_search`, `web_fetch`, `video_analyze`, external docs) with hard confirmation in `Guarded` mode and mandatory pre-action workspace snapshot backups + optional 4s countdown warning in `Full Access`.
- **Binary Provenance Manifest**: Added [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) tracking all 134 bundled binaries (`132` `.so` files, `sherpa-onnx-2.0.3.aar`, `gradle-wrapper.jar`) plus `scripts/verify-binaries.sh` / `.ps1`.

### Size, Onboarding & Diagnostics
- **ABI-Split Release APKs (Full Features Preserved)**: Separate `arm64-v8a` (~64.8 MB) and `x86_64` (~67.6 MB) APKs alongside `universal` (~153.3 MB), each retaining the full CPython 3.13 + Node.js v26 + JGit + Sherpa-ONNX kernel.
- **Updated BYOK Presets & Welcome Experience**: Updated preset model catalogs (DeepSeek, OpenAI, Anthropic, Gemini, Kimi, GLM, Qwen, MiniMax, Grok, Doubao, OpenRouter, Ollama), keyless demo preview toggles, and 3 starter task templates.
- **Voice Cache Readout & GitHub Feedback**: Shows real SenseVoice / MeloTTS cache MB usage with one-tap delete; redacts API keys & private paths before copying/sharing crash diagnostics or opening pre-filled GitHub Issues.

### Engineering
- Split monolithic `AppState.kt` (4,357 lines), `Thread.kt` (2,728 lines), `SettingsAndParity.kt` (2,076 lines), and `HarnessUnitTest.kt` (1,938 lines) into clean focused modules under `<= 800` lines each.
