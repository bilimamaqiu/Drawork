# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases).

## [0.3.2] - 2026-12-18

### Added & Improved
- **Headless Isolated Multi-Backend Engine (Zero Terminal UI!) (`LinuxContainerEngine.kt`, `OfficialBackendEngine.kt`, `AppStateBackendsExtensions.kt`, `BackendsScreen.kt`)**:
  - **Built-in Rootless Debian 12 (ARM64 PRoot) + `musl` + `libatomic` + Node.js `v26.15.0`**: Runs official unmodified **OpenAI Codex (`0.178.0`)**, **DeepSeek DSH (`@deepseek-ai/dsh@0.3.0-rc.3`)**, **Google Antigravity (`agy 1.5.32 linux_arm64`)**, and **Claude Code (`2.1.351`)** natively inside Android App UID without root, Shizuku, or external Termux.
  - **Strict Per-Backend Directory & Process Isolation**: Each backend runs inside its own dedicated `/var/drawork/backends/{codex,dsh,agy,claude}/home` (`CODEX_HOME`, `DSH_HOME`, `AGY_HOME`, `CLAUDE_CONFIG_DIR`, dedicated `TMPDIR`, independent background slot & port `17391` for DSH) with automatic 10-minute idle sleep.
  - **Zero Terminal Screen + Live Inline Visual Auth Card (`InlineBackendAuthCard`) + Smart Browser Routing**: Completely hid raw Linux terminals from the main UI (read-only isolated logs available under **Diagnostics**). Sending a message on an unsigned official backend directly renders a live 3-step visual progress card inside chat, posts the real official OAuth / local DSH login URL (never nagging for BYOK API Keys!), auto-opens Drawork's Floating Mini-Browser (`DSH`, complete with same-origin ES2024 compatibility layer for Android 8–13 WebViews) or System Browser (`Codex` / `agy` / `Claude`), and auto-syncs your account's models on completion.
- **100% Native Drawork Chat Styling with Authentic Official Brand Logos (`BackendBrandLogos.kt`, `ComposerBar.kt`, `Thread.kt`, `ThreadMessageCards.kt`)**:
  - Restored Drawork's authentic feather-`D` logo and bundled genuine brand icons for **OpenAI Codex**, **DeepSeek DSH**, **Google Antigravity (`agy`)**, and **Anthropic Claude**.
  - Switching backends inside any chat session updates frame-1 synchronously (zero freeze/refresh!) and reflects the active backend's official icon + account model across the Composer engine capsule, top session badge, welcome card, and assistant reply headers while keeping per-session backend isolation.
- **Dual Edition Packages (`Lite` vs `Full All-in-One`) + Dual China/Global Mirrors (`stage-full-backends.sh`)**:
  - **`Lite` (`arm64-v8a` / `x86_64` / `universal`)**: Lightweight install with on-demand progress-bar installation, auto-advancing setup, and 1-tap **Auto / China (`TUNA` + `npmmirror` + `Aliyun`) / Global (`LXC` + `deb.debian.org` + `npmjs`)** mirror switching.
  - **`Full All-in-One` (`arm64-v8a`)**: Pre-bundles **Debian 12 ARM64 + Node.js `v26.15.0` + official `@deepseek-ai/dsh` (`linux-arm64-gnu`) + `Codex` + `agy` + `Claude Code`** completely offline inside the APK and auto-initializes on first launch with zero manual steps.

### Fixed & Verified
- Fixed UI freeze / stale state when switching backends or bottom tabs (`sessionBackendOverrides` `SnapshotStateMap` + off-UI-thread persistence + `Route.Home` stable `contentKey`).
- Fixed Android `aapt2` `.gz` asset stripping by using `.tgz`, fixed POSIX PAX long-path tar unpacking for `node_modules/@deepseek-ai/dsh`, fixed `libatomic.so.1` dependency for Node 26, and fixed ES2024 (`Promise.withResolvers` / `AbortSignal.any`) compatibility on Android 13 WebViews.
- Verified **`89 / 89`** unit tests across 11 suites, **`138 / 138`** binary provenance checks (`BINARY_PROVENANCE.md`), and end-to-end live execution on `Xiaomi M2012K11AC` (Android 13, `arm64-v8a`) — all 6 components (`Debian 12.15`, `Node v26.15.0`, `DSH 0.3.0-rc.3`, `Codex 0.178.0`, `agy 1.5.32`, `Claude 2.1.351`) verified offline with all 4 backends' live `InlineBackendAuthCard` OAuth flows (`DSH` official Web UI rendered in Mini-Browser, `Codex` `auth.openai.com` PKCE, `agy` `accounts.google.com` PKCE, `Claude` `claude.ai` OAuth), read-only isolated diagnostics logs, and zero crashes.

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
