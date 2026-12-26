# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases: `v1.0.3`, `v1.0.2`, `v1.0.1`).

## [Unreleased] - Liquid Glass v3, True Multi-Backend Streaming & Effort/Context Settings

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

---

## [1.0.2] - 2026-12-24

### Fixed
- **Codex GPT-6 Code Execution Environment Failure (`LinuxContainerEngine.kt`, `OfficialBackendWarmPool.kt`, `OfficialBackendInstallers.kt`, `stage-full-backends.*`)**:
  - Packaged and extracted `@openai/codex`'s complete official directory layout — **`bin/codex-code-mode-host`** (V8 Code Mode host required by all GPT-6 `code_mode_only` models such as `gpt-6-luna` and `gpt-6.3-astra`), `codex-path/rg`, and `codex-package.json` — in both **Full** (zero-copy PRoot bind-mount at `/usr/local/lib/codex/`) and **Lite** editions, plus automatic self-healing for existing Lite upgrades.
  - Added live step parsing for Codex `dynamicToolCall`, `webSearch`, `collabAgentToolCall`, `subAgentActivity`, and `imageGeneration` items, exported `SHELL=/bin/bash` in PRoot, and prevented PRoot `bubblewrap` failures in `READ_ONLY` mode via `approvalPolicy="untrusted"` + auto-decline.
- **DeepSeek DSH & Antigravity (`agy`) Multi-Backend Tool Execution (`LinuxContainerEngine.kt`, `OfficialBackendWarmPool.kt`, `OfficialBackendEngine.kt`)**:
  - Patched DSH's `profiles/sdk/cordis.patch.yml` to configure `sandbox-policy` (`DSH_PERMISSION_MODE ?? 'danger-full-access'`) so bash/file tools execute cleanly inside Android PRoot, lowered `sdk-jsonrpc-server` `startupWaitMs` (`5000ms` → `600ms`), forwarded `reasoningEffort` into `initialize`, and raised cold-boot handshake timeouts (`Codex 25s`, `DSH 35s`) to prevent false-timeout double cold starts.
  - Fixed `agy` under default Guarded (`WORKSPACE_WRITE`) mode inside PRoot by passing `--dangerously-skip-permissions` alongside `--mode accept-edits` (filesystem confined to `/workspace`) and injecting `[Drawork Workspace: /workspace]` on the first warm turn.

### Added & Improved
- **Automatic Startup Pre-Warm & Polished Runtime Warmup Status Card (`AppState.kt`, `AppStateBackendsExtensions.kt`, `ThreadLiveTurnCards.kt`, `Thread.kt`)**:
  - Automatically pre-warms the landing session's active signed-in official backend right at app launch (and right after Full Edition's first-boot Debian extraction) as well as on session switches, removing the ~20–30s cold-boot wait from the user's first message.
  - Added an animated gradient-bordered **Runtime Warmup / Debian Linux Init Card** featuring brand logo + spinning ring, 3-step stage rail (`1. Linux -> 2. Engine -> 3. Ready`), live elapsed timer, retry pill, and smooth 2.6s auto-collapse once ready, alongside cold-start phase indicators inside active streaming turn cards.
- **Verification**: Full & targeted unit suites passing (**`160 / 160`** across 22 suites), **`140 / 140`** exact-set binary provenance & `check-docs-consistency` green, and real-device PRoot + core smoke `DraworkSmokeAndroidTest` (`3 / 3`) verified on `Xiaomi M2012K11AC`.

---

## [1.0.1] - 2026-12-24

### Fixed
- **Antigravity (`agy`) Warm-Pool Send Failure (#12, `OfficialBackendWarmPool.kt`, `OfficialBackendModels.kt`, `V034LinuxAndBackendsTest.kt`)**:
  - Fixed `buildAgyStreamInputLine()` emitting `"type": "user"` instead of `agy 1.6.0`'s required **`"event": "user"`** (`{"event":"user","message":{"role":"user","content":"..."}}`), resolving `Antigravity failed (rc=1): stream input message is missing the "event" field` while preserving persistent warm multi-turn reuse.
  - Added automatic one-shot CLI fallback (`agy -p -`) whenever the warm `agy` worker reports a `stream input` protocol error or exits before emitting reply text.
  - Updated `parseUnifiedStreamJsonLine` `step_update` handling to recognize `"state": "DONE"`, live `thinking_delta`, and step-level `usage`, and hardened unit-test mocks to strictly reject payloads missing `"event": "user"`.
- **Live Per-Account Model Listing Across All 3 Official Backends (`OfficialBackendAuth.kt`, `OfficialBackendWarmPool.kt`, `OfficialBackendModels.kt`, `AppStateBackendsExtensions.kt`, `ComposerBar.kt`)**:
  - **Antigravity (`agy`)**: Raised `agy models` timeout (`15s` → `45s`) for Android PRoot and rewrote `parseAntigravityModelsOutput()` to parse official tab-separated `<model_id>\t<Display Name>` rows verbatim for every model available to the signed-in account.
  - **OpenAI Codex**: Added live `codex app-server` **`model/list`** JSON-RPC synchronization (falling back to `$CODEX_HOME/models_cache.json` and `/v1/models`) so accounts immediately receive their exact unlocked models.
  - **DeepSeek DSH & Model Picker UX**: Removed hardcoded `official_catalog` fake fallback catalogs across all 3 official backends (preserving previously synced real account models when offline), added a one-tap **Refresh** pill in the in-chat model picker, and auto-triggers a background account sync whenever the list is empty or still holds a legacy hardcoded catalog.
- **Verification**: Targeted & warm-pool regression tests passing (**`159 / 159`** across 22 suites), **`140 / 140`** exact-set binary provenance & `check-docs-consistency` green, and real-device core smoke `DraworkSmokeAndroidTest` (`3 / 3`) passing on `Xiaomi M2012K11AC`.
