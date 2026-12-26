# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases: `v1.0.6`, `v1.0.5`, `v1.0.4`).

## [1.0.6] - 2026-12-26

### Fixed (Workspace Preview Server, External Browser & Accurate Usage/TTFT Telemetry)
- **On-Demand Loopback Static Preview Server (`LocalWorkspaceHttpServer.kt`, `NodesWorkspaces.kt`, `FloatingMiniBrowserBridge.kt`, `FloatingMiniBrowser.kt`)**:
  - Stripped PRoot guest `/workspace/` mount prefix inside `NodesWorkspaces.rootNode()` (only when no real host `workspace/` directory exists), eliminating `"File not found: /workspace/..."` when tapping inline output links in chat.
  - Added an on-demand `127.0.0.1:<ephemeral>/<128-bit-token>/...` HTTP/1.1 static server (workspace-jailed `canonicalPath` check, strict traversal rejection, full MIME types including `.mjs`/`.js`/`.css`/`.svg`/`.woff2`/`.pdf`, 10-min idle auto-shutdown) so MiniBrowser renders HTML/CSS/ES modules/SVGs/images/fonts completely instead of partial `loadDataWithBaseURL`.
- **Direct "Open in Browser" (`AppStateWorkspaceAndBrowserExtensions.kt`, `FloatingMiniBrowserComponents.kt`, `ThreadFileChangesCard.kt`)**:
  - Added `openInUserBrowser()` using `CATEGORY_BROWSABLE` over the loopback HTTP URL so users can pick Chrome, Via, Quark, Edge, or any browser directly (without `DocumentsContract` folder intents hijacking or broken `content://` HTML loading), while keeping `Open With` (`FileProvider`) for editors and file managers.
  - Added a `Browser` chip inside MiniBrowser's toolbar and a `Browser` action on web/SVG/image/PDF file output cards.
- **Session-Accurate Model Attribution, Real TTFT & Per-Model Usage Buckets (`OfficialBackendModels.kt`, `OfficialBackendWarmPool.kt`, `OfficialBackendEngine.kt`, `SessionStore.kt`, `AppStateSessionModelsExtensions.kt`, `AppStateChatExtensions.kt`, `ThreadUsageAndDialogs.kt`)**:
  - Fixed Usage dialog displaying only BYOK `activeByokProvider()` instead of the active official backend (`OpenAI Codex`, `DeepSeek DSH`, `Antigravity`) via `activeSessionModelDisplayLabel()`. Official backends now honestly display account/subscription quota instead of bogus BYOK cost estimates.
  - Wired `UsageAccumulator` (`markTurnStart`, `markFirstVisible`, `toLlmUsage`) across all 6 warm and cold official-backend turn paths to record real `ttftMs` (send → first visible text or reasoning delta) and pure decoding `genMs` (`tok/s`).
  - Added persisted `ModelUsageBucket` breakdown per model/backend inside `SessionStats` and displayed it in the Usage sheet.
- **Verification**: **`197 / 197`** unit tests passing (25 suites), **0-error** `lintLiteDebug`, and `check-docs-consistency.sh` green.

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
