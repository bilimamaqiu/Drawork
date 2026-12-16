# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases).

## [0.3.1] - 2026-12-16

### Added & Improved
- **Dual Edition Packages (`Lite` vs `Full All-in-One`)**:
  - **`Drawork-0.3.1-lite-arm64-stable.apk` (`Lite`)**: Lightweight (~68 MB) APK with built-in CPython 3.13, Node.js 26, JGit, Sherpa-ONNX, **DeepSeek DSH (`assets/node/dsh_minimal.zip`)**, and Dual-Engine Phone-use; installs `Codex`, `Antigravity (agy)`, and `Claude Code` on demand cleanly.
  - **`Drawork-0.3.1-full-arm64-stable.apk` (`Full All-in-One`)**: Dedicated `arm64-v8a` all-inclusive build staging official unmodified `OpenAI Codex CLI`, `Google Antigravity CLI (android_arm64)`, and `Claude Code CLI (linux-arm64-musl)` directly inside `jniLibs` + `assets/node/dsh_minimal.zip` for immediate offline availability.
  - **`Lite x86_64` & `Lite Universal`**: Maintained for PC Android Emulators / WSA and legacy fallback.
- **Profile (`Me`) Redesign, Official Brand Logo Matrix & Minimal Opening Home (`ProfileAndAboutScreens.kt`, `BackendBrandLogos.kt`, `BackendsScreen.kt`, `ThreadUsageAndDialogs.kt`)**:
  - Exposed **Models & API Keys** (quick one-tap DeepSeek/OpenAI/Claude/Gemini/Ollama key dialog + live active model switcher) directly on the top card of `Me` without Settings detours.
  - Exposed zero-prose **5-Brand Vector Logo Matrix** (`Drawork`, `Codex`, `DSH`, `agy`, `Claude`) with tap-to-open `BackendActionSheet` (OAuth Web / Device-Code / API Key / PC Companion Bridge / Model Selection).
  - Replaced bloated opening Home onboarding/demo cards with an airy minimal logo + tagline + 3 compact quick-start pills.
- **Full `Antigravity (agy 1.5.32)` + `Claude Code CLI` + Bundled `DSH` (`OfficialBackendEngine.kt`)**:
  - Added native Android Bionic ARM64 `agy` (`agy login --no-browser`, `agy models`, `agy usage`, `--output-format stream-json`), `claude-code-linux-arm64-musl`, auto-extracted `dsh_minimal.zip`, `nativeLibraryDir` runner + Desktop Official Software Bridge.
- **Built-in Wireless ADB & Dual-Engine Phone-use (`WirelessAdbEngine.kt`, `IntentActionHub`, `PhoneUseScreen.kt`)**:
  - Added pure-Kotlin ADB loopback + `NsdManager` Wireless Debugging discovery, removed the 0/5 lock, and shipped **42 zero-permission Android Intent / DeepLink shortcuts** + Stealth WebView operating independently of Accessibility/Shizuku.

---

## [0.3.0] - 2026-12-16

### Added & Improved
- **Official Multi-Backend Client Architecture (`OfficialBackendEngine.kt`, `BackendsScreen.kt`, `ComposerBar.kt`, `SessionStore.kt`)**: Zero-ban-risk pluggable execution backends running unmodified official agent clients while Drawork continues owning workspace files, sandbox policies, checkpoints, and exports:
  - **OpenAI Codex CLI (`@openai/codex@0.178.0-linux-arm64`)**: One-tap verified npm installation of the official static `musl` ARM64 binary via Shizuku (`shell` UID), official OpenAI Device-Code web auth (`codex login --device-auth`) or `OPENAI_API_KEY` login, automatic discovery of account-unlocked models (`models_cache.json` / `/v1/models`), real-time `codex exec --json` JSONL streaming, and isolated `$CODEX_HOME`.
  - **DeepSeek Harness (`@deepseek-ai/dsh-sdk-minimal@0.3.0-rc.3`)**: Pure-JS official DSH kernel running natively inside Drawork's embedded Node.js 26 V8 isolate (plus optional Official Desktop DSH Host bridge), automatic DeepSeek account model listing & live balance checks (`https://api.deepseek.com`), and full 52-tool Drawork kernel orchestration.
  - **Hot-Switchable Per-Session Backend Selector & Extensible Client Slots**: Switch between `Drawork Kernel`, `Codex CLI`, and `DSH` mid-conversation right from the composer pill or via `/codex` / `/dsh` with automatic conversation-context bridging; includes preview slots for `Claude Code CLI` & `Gemini CLI`.
- **Public Download Mirror & File Discoverability (`NodesWorkspaces.kt`, `EngineFs.kt`, `EngineRuntimes.kt`, `ThreadFileChangesCard.kt`, `AppStateWorkspaceAndBrowserExtensions.kt`)**: Automatically mirrors user-created documents, spreadsheets, web files, code, and images (`write_file`, `edit_file`, `export_file`, `run_python`, `run_js`, `shell`, Codex output) to public **`/sdcard/Download/Drawork/<workspace>/`** (using direct external write when permitted or Android 10–17 Scoped `MediaStore.Downloads` with zero extra storage prompts), surfaces public paths directly on reply file cards, and routes **"Open With / Folder"** straight to the browsable system Download folder.
- **Phone-use v2 P0 Fixes & P1 Completion (`PhoneUseVirtualDisplay.kt`, `PhoneUseProtocol.kt`, `PhoneUseEngine.kt`, `PhoneUseScreen.kt`)**: Replaces stubbed screencap fallback with real Binder `ParcelFileDescriptor` streaming (`screencap -d <displayId>` + scoped `uiautomator dump` XML UI tree parsing), adds **4-role `rigorous` verification (`Planner -> Safety -> Executor -> Auditor`)**, **`AppCapabilityRegistry`** across 14+ Android ecosystems, trace-to-Skill recording (`exportTraceAsSkillDraft`), and expands Phone-use benchmarks from 10 to **30** deterministic cases across all 5 app categories.

### Fixed & Verified
- **True Zero-Block Full Access (`SandboxPolicy.kt`, `EngineGitAndShell.kt`, `EngineRuntimes.kt`, `PhoneControlCatalog.kt`, `PhoneControlEngine.kt`, `AgentLoop.kt`, `AppState.kt`)**: Fixed false sandbox blocks when **Full Access (`全权`)** was active — `PRIVATE_APP_PATTERNS` / `BLOCKED_SHELL_FRAGMENTS` no longer misclassify Drawork's own `/data/user/0/com.dra.app.open/files/workshop` workspace as private keystore storage, `checkShellSandbox` and `PhoneControlGuard` respect Full Access pass-through, `freeRiskPromptEnabled` defaults off, and `WorkspaceManager` resolves real `/sdcard/` / `/storage/` external paths in Full Access while continuing to guard private keystore files (`dra_byok.xml`, `shared_prefs`, `databases`).
- **Expanded Automated Verification (`OfficialBackendsAndFullAccessTest`, `PhoneUseV2Test`)**: **`86 / 86`** unit tests across `11` suites passing cleanly (`0` failures, `0` skipped) and verified on `Xiaomi M2012K11AC` (Android 13, `arm64-v8a`).

---

## [0.2.7] - 2026-12-15

### Added & Improved
- **Hard Cost Budget Guard & Pre-Round Pause (`BudgetEngine.kt`, `AgentLoop.kt`, `KernelTaskStore.kt`, `SettingsScreen.kt`)**: Tracks per-task, monthly, and per-workspace estimated USD spend (automatically `$0.00` for local Ollama / LM Studio endpoints) in atomic `<filesDir>/budget_ledger.json`, persists per-task `spentUsd` inside `KernelTaskStore`, automatically transitions tasks to `PAUSED` (`TASK_CAP` / `MONTHLY_CAP`) before calling a model when caps are reached, and offers one-tap `+$0.50 & Resume`, `No Cap Once`, and `Cancel` actions inside task cards and Usage diagnostics.
- **Stateless 4-Probe Connection Health Checkup (`ConnectionHealthEngine.kt`, `SettingsScreen.kt`)**: Zero-token checkup across device network transport (`Wi-Fi` / `Cellular` / `VPN`), multi-layer proxy detection (`PhoneHttp`), GitHub `update.json` reachability, and active BYOK `/models` health.
- **Scoped Project Space Overview & Goal (`NodesWorkspaces.kt`, `WorkspaceScreens.kt`)**: Adds an editable persistent **Project Goal** and scoped **Files / Memory / Tasks / Artifacts / Spend ($)** counters inside each workspace.
- **4-Step First-Run Onboarding & 20 Standard Kernel Benchmarks (`StandardBenchmarks.kt`, `DiagAndGitScreens.kt`, `ThreadUsageAndDialogs.kt`)**: Adds a 4-step quickstart strip (`Kernel ✓ -> Net Check -> BYOK Key -> First Task`) to the keyless welcome card and a built-in deterministic **20-task benchmark suite** (`Files/Rollback`, `Docs/Verify`, `Sandbox`, `Security`, `Lifecycle/Cost`) runnable locally or directly from **Diagnostics -> Run 20 Benchmarks**.

### Fixed & Verified
- **Automated Test & Coverage Expansion**: Added `BudgetAndBenchmarksTest` and `DraworkSmokeAndroidTest.standardBenchmarks_runAllPassOnRealDevice`; verified **`81 / 81`** unit tests across `9` suites in both `zh-CN` and `en-US` locales (`16.08%` overall bytecode line coverage / `31.5%` `harness/` line coverage via JaCoCo `0.8.12`) and **`134 / 134`** verified prebuilt binaries.
