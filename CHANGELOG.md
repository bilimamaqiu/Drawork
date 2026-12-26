# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases: `v1.0.5`, `v1.0.4`, `v1.0.3`).

## [1.0.5] - 2026-12-26

### Fixed (Security, Multi-Backend Correctness & Fail-Closed Release Gates)
- **Strict Login Status Parsing (`OfficialBackendAuth.kt`)**: Replaced loose substring checks (`contains("Logged in")` matching `"Not logged in"`, and `contains("signed in"/"@")` false positives on errors) with negative-first regex parsers (`isCodexLoginStatusSignedIn`, `isAgyLoginStatusSignedIn`).
- **Slash Backend Model Attribution (`AppStateChatExtensions.kt`)**: Fixed `/codex`, `/dsh`, and `/agy` one-shot backend overrides displaying the session's previous pinned model label instead of the overridden backend's own `selectedModelId`.
- **True `WORKSPACE_WRITE` Approval Gating (`OfficialBackendWarmPool.kt`, `OfficialBackendEngine.kt`)**: Intercepted `approval/request` (DSH) and approval RPCs (Codex) under `WORKSPACE_WRITE` via Drawork's native `PendingApproval` card instead of blind `allowed-once`/`accept`, and blocked silent headless/one-shot escalation to `danger-full-access` when the warm approval worker is unavailable.
- **Secret Redaction & 5-Minute Wait Timeouts (`UserQuestionModels.kt`, `AgentLoop.kt`, `AppStatePermsAndSafetyExtensions.kt`)**: Added `UserQuestionCodec.formatRedactedSummary()` so `isSecret = true` replies are masked as `[REDACTED]` in tool outputs, model context, and session transcripts; added a 5-minute `withTimeoutOrNull(300_000L)` cap to both question and approval waits so background sessions never pin warm workers indefinitely.
- **Codex Turn Correlation, Fail-Closed Breaker & Effort/Context Guards (`OfficialBackendWarmPool.kt`, `OfficialBackendModels.kt`, `AgentLoop.kt`, `AppStateSessionModelsExtensions.kt`, `SettingsScreen.kt`)**:
  - Tracked active `turn/start` ID and ignored late `turn/completed` notifications from earlier turns on the same Codex thread.
  - Hardened `finalizeCliTurnResult()` and `AgentLoop`'s circuit breaker wrap-up to always return `ok = false` / `KernelTaskState.FAILED` on errors or non-zero exit codes even when partial/stale text is present.
  - Added `resolveSupportedEffort()` capability filtering plus one-time automatic effort-stripped retry on unsupported-effort errors in Codex and DSH.
  - Clamped `effectiveContextWindow()` to `minOf(maxContextOverride, modelContextWindow)` with clear Settings subtitle/Toast notices when an override exceeds the active model's real window.
- **Fail-Closed Release Pipeline (`.github/workflows/release-apk.yml`)**: Switched `run_tests` default to `true` and added a mandatory GitHub API check verifying the target commit SHA's `Android CI` workflow run is `success` before packaging/publishing.
- **Verification**: **`192 / 192`** unit tests passing (24 suites), **0-error** `lintLiteDebug`, and `check-docs-consistency.sh` green.

## [1.0.4] - 2026-12-26

### Added & Changed
- **Monochrome Porcelain & Obsidian Liquid Glass v3 Redesign (`Theme.kt`, `DraLiquidGlass.kt`, `OnboardingWizard.kt`, `ComposerBar.kt`, `Sessions.kt`, `ModelsScreen.kt`, `SettingsScreen.kt`, `Thread*.kt`)**:
  - Instant launch (no splash animation), removed bottom navigation bar and redundant Panel/Caps tabs (merged into 4-group Settings with default-OFF `Developer details`), floating rounded drawer island, `☰ | Title | ⚙` top bar (no duplicate top model chip or right `+`), 4-variant hand-drawn greeting faces (no logo bubble), honest **Configure your API Key** setup wizard with new OpenAI Codex icon and full `Antigravity` naming, opaque sheets/dialogs (`sheetBg`), and shadow-safe opaque cards/pills (`surfaceSolid`).
- **Settings Controls for Thinking Effort & Context Window Size (`SettingsScreen.kt`, `AppStateChatExtensions.kt`, `AppStateSessionModelsExtensions.kt`, `ModelsScreen.kt`)**:
  - Added **Default thinking effort** and **Context window size** (`Auto / 32K / 64K / 128K / 256K / 512K / 1M` + custom token cap + optional max output tokens) directly inside **Settings → AI & Models**, synced live with composer model sheet and clickable effort chips on `ModelsScreen`. Widened `ContextCompactor` budget from `140K` to up to `1.5M` chars and fixed `effectiveContextWindow()` for official CLI backends.
- **True Token-by-Token Streaming Across ALL Backends (`LinuxContainerEngine.kt`, `OfficialBackendWarmPool.kt`, `ModelByokGateway.kt`, `AppStateChatExtensions.kt`)**:
  - Added idempotent `ensureDshSdkLiveStreamPatch()` forwarding `@deepseek-ai/dsh` `agent/assistant-stream` `text-delta` & `reasoning-delta` frames as `session.stream` notifications, paired with `DshStreamState` deduplication against settled `assistant/message` events.
  - Upgraded `ModelByokGateway` OpenAI Responses (`/responses`) and Anthropic Messages (`/messages`) paths to real SSE streaming with watchdogs and non-SSE fallback; tightened live UI stream flush interval (`64ms` → `24ms`).
- **Multi-Backend Reliability & Visual Polish (`OfficialBackendWarmPool.kt`, `OfficialBackendEngine.kt`, `ModelCapabilities.kt`, `ComposerBar.kt`, `DraworkSmokeAndroidTest.kt`)**:
  - Proactive `session/resume` + `dshSessionAliases` conflict retry + headless fallback for DSH, stale `codexThreads` eviction & TOML effort quoting for Codex, widened `agy` stream-input error detection & `--effort` fallback, `capPretty(128_000) == "128K"` decimal rounding fix, full unclipped 4-backend tabs & clean account header in model picker, duplicate Settings row removal, and `FlowRow` context presets.
  - Replaced all legacy `docs/media/*.png` screenshots and hero banners with fresh status-bar-cropped `zh` & `en` Liquid Glass v3 captures from `Xiaomi M2012K11AC`.
- **Verification**: **`188 / 188`** unit tests passing (24 suites), **0-error** `lintLiteDebug`, `DraworkSmokeAndroidTest` **`3 / 3` passing** (`2.206s`), and live incremental DSH streaming verified frame-by-frame on device.

## [1.0.3] - 2026-12-26

### Added
- **Interactive AI-to-User Question Module (`AskUserQuestionCard.kt`, `UserQuestionModels.kt`, `ToolsCatalog.kt`, `AgentLoop.kt`, `OfficialBackendWarmPool.kt`)**:
  - Added a sleek, collapsible native Compose question card docked above the chat composer (and mirrored in the Task Panel) supporting **single-select**, **multi-select**, **option descriptions**, **Recommended badges**, **custom & secret (`PasswordVisualTransformation`) text replies**, and **multi-question wizard navigation**.
  - Bridged end-to-end across Drawork's native `ask_user` tool and all 3 official CLI backends (`codex app-server` `item/tool/requestUserInput`, DeepSeek DSH `question/request`, and Antigravity `ask_user_question`) with warm-pool turn deadline pause while awaiting human input.

### Fixed (Full 115-Item Stability, Security & Lifecycle Audit: 28 P0 + 52 P1 + 35 P2)
- **Multi-Backend & PRoot Container**:
  - Fixed Stop permanently cancelling future turns in the same session (`clearExactAbort` + active warm-pool cancel key tracking), added `prootSetupLock` + atomic symlink/wrapper writes (`Os.rename`), fixed DSH `session.status=idle` premature turn completion, replaced non-blocking warm-pool `offer()` with blocking `put()` + 60s idle reaper, eliminated >64 KB stdin pipe deadlocks, fixed `agy` `event:error` termination and legacy `is_error:true` handling, and hardened tar PAX byte-offset & premature-EOF checks.
- **Android Services, Phone-use & Lifecycle**:
  - Removed `android:directBootAware="true"` from `DraAccessibilityService` (fixes Direct-Boot crash after reboot), declared `rikka.shizuku.ShizukuProvider` in `AndroidManifest.xml`, fixed `LocalRunService` FGS failure `stopSelf` + broadcast-based notification Stop + synchronized WakeLock/WifiLock, fixed `SessionStore.flushNow()` concurrent stale-snapshot overwrite, fixed Shizuku `ServiceConnection`/`TX_DESTROY` & VirtualScreen overlay pause/stop/mutating-batch confirmation, isolated pending attachments per session, and implemented `onRenderProcessGone` across all 4 `WebView` instances.
- **Native Kernel, Tools & Security**:
  - Added single-GIL-safe CPython timeout protection (no concurrent `nativeInit`), blocked `.env` leakage in `trySelfHealToolError` and `walkFiles`, encrypted MCP `headers` via `ByokVaultCrypto`, preserved binary files (`<= 256 KB`) as Base64 in `TurnCheckpointStore`, fixed FUSE self-move & case-only rename in `FileNode.moveTo`, tightened `SandboxPolicy` token/path checks and `git clone` SSRF protection, added nesting depth caps to `JsonCodec`/`evalCalc` (and fixed `-2^2 == -4`), and bounded PDF/directory snapshot memory.
- **Compose UI, Packaging & Compliance**:
  - Fixed 4 duplicate `LazyColumn` key crashes, bounded `RGB_565` long-image/table share exports, fixed `BuiltinWavRecorder` thread-safety & cancel-zone auto-send, fixed UI safety gate bypasses (`allowSessionBypass` + `FullAccessRiskDialog`), upgraded **CameraX `1.3.4 -> 1.4.1`** (16KB page-aligned `libimage_processing_util_jni.so`), excluded unused 32-bit `.so` ABIs (`-17.9 MB` universal APK), removed unused `dsh_minimal.zip` (`-3.42 MB`), completed `THIRD_PARTY_NOTICES.md`, and fixed `AppUpdateEngine` `### Verification` stripping & SemVer prerelease comparison.
- **Verification**: **`180 / 180`** unit & regression tests green across 23 suites (`V103StabilityAndQuestionTest` + 22 core suites), `compileFullDebugKotlin` + `compileLiteDebugAndroidTestKotlin` + `jacocoVerifyThresholds` (`harness 61.21% >= 60%`, `data/local 71.21% >= 65%`) + `0`-error `lintLiteDebug` + `140 / 140` `verify-binaries` + `check-docs-consistency` passing, 38-item independent second-pass full-diff regression audit completed, and physical `Xiaomi M2012K11AC` smoke verified.
