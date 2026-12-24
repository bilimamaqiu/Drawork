# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases: `v1.0.1`, `v1.0.0`, `v0.3.5`).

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

---

## [1.0.0] - 2026-12-23

### Official `1.0.0` Major Release Milestone
- **Production-Ready Dual-Core Mobile AI Workspace**: Drawork **`v1.0.0`** graduates to its first official stable major release, uniting the native on-device execution kernel (**CPython 3.13 + Node.js 26 + JGit + Sherpa-ONNX + 52 local tools + Dual Phone-use + TurnCheckpointStore rollback**) with **3 isolated persistent-warm official CLI backends** (`OpenAI Codex`, `DeepSeek DSH`, and `Google Antigravity agy`, up to **8.5x faster** warm responses), hardware `AndroidKeyStore (AES-256-GCM v1:)` vault, zero-terminal Compose UI, and **`Lite` / `Full All-in-One`** signed editions under `Apache-2.0` + `LICENSE-NO-CLAUDE (Apache-2.0-NC-1.0)`.

### Fixed & Improved
- **Smart Round-Aware Circuit Breaker & Graceful Tool-less Wrap-Up (`AgentLoop.kt`, `AppState.kt`, `V034HarnessWave5Test.kt`)**:
  - Replaced the rigid per-tool-call `consecutiveErrors >= 5` hard abort (which prematurely killed turns whenever 5 parallel exploration probes failed in a single round) with round-aware stall detection: trips only on **5 consecutive all-failed rounds** or **3 consecutive rounds repeating the same normalized `(tool, error)` signature**, resetting immediately whenever any tool succeeds.
  - When tripped, injects a localized summary prompt and executes one **tool-less wrap-up turn** so the assistant delivers a clear explanation of completed progress, the exact failing tool/reason, and actionable next steps instead of dumping a raw English `Circuit breaker triggered after 5 consecutive tool failures.` error; if wrap-up itself fails, returns a concrete localized failure summary naming the failing tool.
  - Fixed `AppState.buildFinalReplyText` so non-network failures (such as tool/circuit-breaker errors) never misreport `"网络波动"`.
- **Faster Verification & CI / Release Pipelines (`DraworkSmokeAndroidTest.kt`, `DraworkBenchmarkAndroidTest.kt`, `.github/workflows/ci.yml`, `.github/workflows/release-apk.yml`)**:
  - Split opt-in `20 / 30` on-device benchmark suites into `DraworkBenchmarkAndroidTest` so routine `DraworkSmokeAndroidTest` focuses on fast core real-device smoke (Compose UI launch + bilingual switch, hardware `AndroidKeyStore`, and `AccessTier` gates) without re-running benchmarks on every iteration; in-app manual self-check benchmark buttons remain intact.
  - Added `run_tests` input (default `false`) to `Release APK` to avoid repeating `testLiteDebugUnitTest` / `lintLiteDebug` already verified by `Android CI`, and scoped `Android CI`'s JaCoCo coverage gate to PRs and manual dispatches.
- **Verification**: Targeted & full regression tests passing (**`159 / 159`** across 22 suites), **`140 / 140`** exact-set binary provenance & `check-docs-consistency` green, and real-device core smoke `DraworkSmokeAndroidTest` passing on `Xiaomi M2012K11AC`.

---

## [0.3.5] - 2026-12-23

### Performance & Persistent Warm Official Backends (~8.5x Faster)
- **Persistent Warm Stdio Pool Across All 3 Official Backends (`OfficialBackendWarmPool.kt`, `OfficialBackendEngine.kt`, `LinuxContainerEngine.kt`)**:
  - **DeepSeek DSH (`dsh --profile sdk`)**: Replaced per-turn cold `dsh --profile headless` Node/Cordis boots (`5.02s` pure startup, `8.7–10.1s` total on Xiaomi `M2012K11AC`) with the official persistent stdio JSON-RPC 2.0 SDK server (`initialize` → `session/prompt` → live `session.event` + auto `approval/request` → `turn/end`), cutting real-device warm end-to-end turn latency to **`1.05s`** (~8.5x faster).
  - **OpenAI Codex (`codex app-server`)**: Replaced non-streaming buffered `codex exec --json` with the official persistent stdio JSON-RPC 2.0 `app-server` (`395ms` handshake), delivering **live token-by-token `item/agentMessage/delta` and `item/reasoning/summaryTextDelta` streaming**, persistent `threadId` reuse per session, and exact `thread/tokenUsage/updated` reporting.
  - **Google Antigravity (`agy --input-format stream-json --output-format stream-json`)**: Keeps `agy`'s embedded 268 MB Go Language Server resident across turns (`0ms` warm boot on subsequent turns) with `--disable-slash-commands`, automatic `5`-minute idle reaping, isolated stderr log draining, and seamless one-shot CLI fallback.
- **Background Pre-Warming, Reasoning Effort Pass-Through & Fast Pre-Turn I/O (`AppStateBackendsExtensions.kt`, `AppStateSessionModelsExtensions.kt`, `AppStateChatExtensions.kt`)**:
  - Automatically pre-warms the selected signed-in external backend in the background when switching engines or opening a session so the worker is already ready while you type.
  - Propagates the composer's reasoning effort selector (`low` / `medium` / `high` / `none`) to both **Codex** (`turn/start` `effort` & fallback `-c model_reasoning_effort=...`) and **Antigravity** (`--effort ...`).
  - Caches resolved CLI binary paths and caps pre-turn workspace snapshotting (`<= 128 KB/file`, `<= 1 MB` total) to remove synchronous pre-send lag.

### Fixed
- **Per-Message Frozen Backend Icons & Model Labels (`SessionStore.kt`, `ThreadMessageCards.kt`, `ThreadLiveTurnCards.kt`, `OfficialBackendModels.kt`)**:
  - Persists `backendId` and `modelLabel` on every `ChatMessage` (and locks active turn metadata in `SessionLiveState` during streaming) so switching the active backend only affects future messages and never rewrites earlier bubbles' icons; legacy messages saved prior to `v0.3.5` automatically infer and freeze their original backend/model from persisted turn steps.
- **Antigravity `v1.6.0` Stream-JSON Protocol & Android `EPERM` Warning Elimination (`OfficialBackendModels.kt`, `OfficialBackendEngine.kt`)**:
  - Added full `agy 1.6.0` `"event"` NDJSON support (`init`, `text_delta`, `thinking_delta`, deduplicated `step_update`, nested `result` with `conversation_id`, `status`, `finished_reason`, and real `usage` tokens) plus `sanitizeFallbackRawCliOutput` so raw JSON frames and startup notices never leak into chat bubbles.
  - Replaced Android-incompatible `--mode auto` / `--sandbox` (`EPERM` user namespace failure) with `--mode plan` (`READ_ONLY`) and `--mode accept-edits --dangerously-skip-permissions` (`FULL_ACCESS`).
- **Stale `KernelTask` Failure Banner & Codex Transient Reconnect Errors (`KernelTaskStore.kt`, `AppStateKernelTasksExtensions.kt`, `Thread.kt`, `OfficialBackendModels.kt`)**:
  - Fixed older `FAILED` tasks lingering forever as a red `Task failed · Step 0` banner after newer turns succeeded (`latestRecoverable` now checks only the session's latest task, `supersedePriorRecoverable` clears prior failed/paused tasks on new turns/completions, `Step 0` is omitted when `currentRound == 0`, and failure subtitles display the real `lastError`).
  - Codex ignores transient `Reconnecting...` / WebSocket fallback notices and clears transient errors on `turn.completed` while capturing real token usage.
- **License Recognition (`LICENSE`, `LICENSE-NO-CLAUDE`, `NOTICE`)**:
  - Restored verbatim standard `Apache-2.0` root `LICENSE` for GitHub license badge recognition while preserving the binding `NO CLAUDE Exclusion (Apache-2.0-NC-1.0)` in `LICENSE-NO-CLAUDE` and `NOTICE`.
- **Verification**: **`159 / 159`** passing unit tests across **22 suites**, enforced JaCoCo coverage (**`com/dra/app/harness = 61.20%`**, **`com/dra/app/data/local = 72.40%`**), **`0`-error** Android Lint, **`140 / 140`** binary provenance audit, and real-device `DraworkSmokeAndroidTest` **`5 / 5`** (`3.32s`, `20/20` benchmarks in `94ms`) on `Xiaomi M2012K11AC`.
