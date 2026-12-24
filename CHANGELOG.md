# Changelog ([简体中文](CHANGELOG_ZH.md))

All notable changes to Drawork are documented in this file. Keeping the latest **3** historical releases here (and in GitHub Releases: `v1.0.2`, `v1.0.1`, `v1.0.0`).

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
