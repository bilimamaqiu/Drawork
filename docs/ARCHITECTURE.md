# Drawork Architecture & Dra Kernel Internals (`v0.3.4`)

Drawork is a self-contained **On-Device Mobile AI Agent Execution Kernel + Rootless 3-Backend Official CLI Hub** built in Kotlin + Jetpack Compose + JNI for 64-bit Android (`arm64-v8a` and `x86_64`), licensed under `Apache-2.0 + Section 10 NO CLAUDE Exclusion (Apache-2.0-NC-1.0)`. Unlike cloud-wrapped chat clients where tool execution happens on remote servers, Drawork embeds the full agent orchestration loop (**Dra Kernel**), native language runtimes (**CPython 3.13.9**, **Node.js 26.10.0**, **Eclipse JGit**, **Sherpa-ONNX**), a rootless **Debian 12 ARM64 PRoot** runtime hosting 3 isolated official CLIs (**OpenAI Codex**, **DeepSeek DSH**, **Google Antigravity `agy`**), fail-closed hardware cryptography, filesystem checkpoints, and dual-engine OS automation directly on your phone.

> **Device Support**: Verified on **`Xiaomi M2012K11AC` (Android 13)** and partially verified on **`OnePlus 15` (Android 17)**; **supports Android 8.0–15 (`minSdk = 26`, `targetSdk = 35`, `arm64-v8a` & `x86_64`)**.
>
> 📖 **中文架构文档**：请见 [ARCHITECTURE_ZH.md](ARCHITECTURE_ZH.md)

---

## 1. End-to-End Architecture

```mermaid
flowchart TB
    subgraph UI["Jetpack Compose Native UI (Zero Terminal)"]
        Chat["Thread / Composer / 4-Engine Hot-Switch / /multi / @Subagent"]
        AuthUI["InlineBackendAuthCard + FloatingMiniBrowser (Origin Allowlist + Popup WebView)"]
        DiffUI["TurnFileChangesCard (Unified Diff + 1-Tap Rollback)"]
        ApprUI["ApprovalScreen (Hard-Gate + Taint Badges)"]
        Island["DynamicIslandBridge (Monochrome ic_stat_drawork + OEM Live Capsule)"]
    end

    subgraph Kernel["Dra Kernel (On-Device Agent Harness)"]
        Loop["AgentLoop (Streaming + Steering + Compaction + UsageFact + turnId/turnGen Guards)"]
        Tier["SandboxPolicy + AccessTier + RiskEvaluator + Untrusted-Input Taint"]
        Ckpt["TurnCheckpointStore (turn_cp / pre_action) & SessionStore (Auto-Rebuild)"]
        Mem["MemoryStore (3-Tier Global/Workspace/Session + Redaction + BM25)"]
        Sub["Parallel Executor (<=4 Tools / Adaptive Concurrency Subagents)"]
    end

    subgraph Runtimes["Embedded 64-bit Native & JVM Runtimes"]
        Py["CPython 3.13.9 (libdraworkpy.so + libpython3.13.so via Pyx JNI)"]
        Node["Node.js v26.10.0 (Javet V8Runtime + npm SHA-512 Installer)"]
        Git["Eclipse JGit + aarch64 toybox 0.8.6 + Sherpa-ONNX ASR/TTS"]
        PhoneUse["Dual Phone-use (42 Zero-Perm Intents + Stealth Web + Wireless ADB / Shizuku VirtualDisplay)"]
        Sched["AutomationScheduler (inFlight Dedup + AlarmManager + WorkManager) + LocalRunService"]
    end

    subgraph Backends["Rootless Debian 12 ARM64 PRoot Multi-Backend Hub"]
        PRoot["LinuxContainerEngine + Archives (Atomic Staging Swap + /proc Tree Cleanup + /workspace Mapper)"]
        Slots["Isolated Homes: /var/drawork/backends/{codex, dsh, agy} (Host /Download Unbound)"]
    end

    subgraph Security["Zero-Telemetry Vault & Supply-Chain Provenance"]
        Vault["ByokVaultCrypto (AndroidKeyStore AES-256-GCM v1:) + 0600 State Auto-Scrub"]
        Prov["BINARY_PROVENANCE.md (140 Exact-Set Binaries) + full-backends-lock.json"]
    end

    UI <--> Kernel
    Kernel <--> Runtimes
    Kernel <--> Backends
    Vault --> Loop
    Vault --> Backends
    Loop --> Island
    DiffUI <--> Ckpt
    ApprUI <--> Tier
```

---

## 2. Core Subsystem Breakdown

### 2.1 Dra Kernel Loop (`AgentLoop.kt` & `GlobalKernelConfig.kt`)
* **Scoped Workspace Lock & Preflight**: Every `runTurn` acquires a workspace-scoped lock, recalls long-term facts via `MemoryAutoDistiller` + BM25 `MemoryStore`, and injects runtime environment telemetry tailored to the active device.
* **Context Compaction (`ContextCompactor`)**: Before dispatching messages to the model API, `compactHistoryMessages` shrinks older turns cleanly while aligning `tailStart` to a `"user"` boundary so tool-call / tool-result pairs are never orphaned and consecutive assistant messages never break strict providers. `pruneStaleToolMessagesInPlace` trims stale bloated tool outputs inside long multi-step loops.
* **Resilient Multi-Step Streaming**:
  * Supports OpenAI Chat Completions, OpenAI Responses, generic Messages API, and Gemini native formats directly over HTTP (`ModelByokGateway.kt`) — zero proxy servers, with opt-in LAN private-IP HTTP support for local Ollama/vLLM servers.
  * Transient stream failure recovery (`2s * round`, up to 2 retries), empty-output nudge recovery (`emptyRecoveryCount < 2`), and mid-turn user steering injection (`lateSteers`).
  * Concurrent batch tool execution up to `minOf(4, toolCalls.size)` workers when no blocking interactive `ask_user` call is queued.

### 2.2 Embedded Native Runtimes (`EngineRuntimes.kt` & `EnginePy.kt`)
* **Embedded CPython `3.13.9` (`libdraworkpy.so` + `libpython3.13.so`)**:
  * Unpacks `stdlib.zip` safely (with path-traversal guards in `EnginePy.kt`).
  * Pins all `Pyx` JNI evaluations (`nativeLoad`, `nativeInit`, `nativeEval`, `nativeExec`) onto a dedicated single OS thread (`pyPool`) so CPython's GIL invariant is strictly satisfied on Android.
  * Automatically injects `_dra_ns` (`rows`, `text`, `ws_dir`) and supports dynamic pure-Python wheel installation directly into the workspace `pylibs/` folder (e.g., dynamically loading `openpyxl` to build multi-sheet `.xlsx` workbooks with Excel formulas on-device).
* **Embedded Node.js `26.10.0` (`Javet` `NodeRuntime`)**:
  * Runs inside a dedicated `drawork-node` single-thread executor with a `4 MB` JVM/native stack.
  * Unlocks dynamic code evaluation (`V8Runtime.allowEval(true)` / `allowCodeGenerationFromStrings`) and pumps Node.js microtasks, timers, and `Promise` chains via `NodeRuntime.await()` with automatic isolate termination and recycling (`resetNodeExecutor`) on timeout.
  * Supports `return ...`, `result = ...`, expressions, and `console.log(...)` capture cleanly in `buildWrappedJsScript`, alongside transitive BFS `npm` package installation (`install_tool`, `maxDeps = 48`) with strict `SHA-512` integrity verification.
* **Eclipse JGit & Android Terminal**:
  * Pure-JVM `git_status`, `git_diff`, and `git_log` confined to the active workspace, transparently synchronized with Android SAF mirrors (`pullSafToMirrorIfNeeded` / `syncMirrorToSafSince`).
  * Pairs with system `aarch64 toybox 0.8.6-android` (`sh`, `curl`, `tar`) and Android `MediaMetadataRetriever` (`video_extract_frames`) for zero-server media keyframe analysis.
* **Adaptive Hardware Profiling (`AdaptiveEnvProfile`)**:
  * Classifies the device by RAM & CPU core count into `HIGH` (`>= 9500 MB` & `>= 8 cores`: concurrency `5`), `BALANCED` (concurrency `3`, `20s` shell / `35s` script timeout), or `COMPACT` (`<= 3600 MB` or `<= 4 cores`: concurrency `2`).

### 2.3 Safety Architecture: Tiers, Irreversible Hard-Gates, Taint & Rollback
* **Two-Tier Gate (`AccessTier.kt`)**:
  * **`GUARDED` (Default)**: Read-only tools (`fs.read`, `net`, internal state tools in `ASK_EXEMPT`, and read-only UI inspection actions) run automatically; all mutating `fs.write`, `shell`, and `system` calls require explicit approval via `ApprovalScreen`. Unknown action classes fail closed.
  * **`FREE`**: Requires an explicit multi-second countdown confirmation + disclaimer dialog to enable, creates pre-action workspace backups, and still writes a full local audit ledger (`files/turns/`).
* **Irreversible Action Hard-Gate (`RiskClass.IRREVERSIBLE`)**:
  * `evaluateRisk` intercepts destructive operations (`delete_file`, `remove_tool`, `memory_delete`, `job_kill`), destructive CLI/script calls (`rm -rf`, `shutil.rmtree`, `fs.rm`, `pm uninstall`, `POST`/`DELETE`/`PUT` network mutations), payment/installer app targets (Alipay, WeChat, OEM PackageInstallers), and send/pay UI actions.
  * Forces single-shot confirmation and removes batch `"Allow this turn"` (`本轮全部放行`) in `GUARDED` mode.
* **Untrusted Input Taint (`untrustedSourceTag`)**:
  * Data ingested from web searches/fetches, video metadata/transcripts, `mcp__*` servers, or external `/sdcard` / `/download` documents (`.pdf`, `.docx`, `.csv`, `.html`, etc.) tags the turn as tainted.
  * If untrusted content co-occurs with `shell`, `system`, `delete_file`, or `remove_tool`, Drawork downgrades execution to single-call confirmation with a visible **`External untrusted source active`** badge.
* **Pre-Turn Snapshots & One-Tap Rollback (`TurnCheckpointStore.kt`)**:
  * Captures pre-turn file contents under `<filesDir>/checkpoints/` (`<= 512 KB` per tracked file; up to 60 workspace files in `FREE` mode) so users can inspect Unified Diffs and restore pre-turn disk state in one tap.

### 2.4 Cryptographic BYOK Vault & OS Integration
* **Hardware KeyStore Vault (`ModelByokGateway.kt` & `OfficialBackendEngine.kt`)**: Both `ByokStore` and `OfficialBackendEngine` route secrets through `ByokVaultCrypto` (`AndroidKeyStore AES/GCM/NoPadding`, `v1:` envelope, fail-closed memory-only fallback if KeyStore fails). Ephemeral OAuth URLs (`?token=...`) are never persisted into `backends_state.json` (`0600` permissions + cold-boot auto-scrub of legacy entries).
* **Dual-Engine Phone-use & Background Delivery**:
  * **42 zero-permission Android Intent / DeepLink actions** + Stealth Floating Mini-Browser (with stacked Popup WebView & ES2024 compat layer) work out of the box, escalating seamlessly to `DraAccessibilityService` semantic `UiNodeSnap` control and Wireless ADB / Shizuku `VirtualDisplay` (`Phone-use v2`).
  * `DynamicIslandBridge` uses a monochrome white transparent-alpha status icon (`ic_stat_drawork.png` extracted from `brand.png`) and renders live multi-step capsules across Android 16+ `Notification.ProgressStyle`, Xiaomi HyperOS, ColorOS, OriginOS, HarmonyOS/MagicOS, and OneUI.
  * `LocalRunService` isolates concurrent active sessions via per-`sessionId` `ConcurrentHashMap<String, SessionNoticeState>` (`stopSession`) and pairs with `AutomationScheduler` (`AlarmManager` + expedited `WorkManager`).

### 2.5 Rootless Debian 12 ARM64 Multi-Backend Hub (`LinuxContainerEngine.kt`, `LinuxContainerArchives.kt`, `OfficialBackend*.kt`)
* **Zero-Terminal Per-Backend Userspace Separation**: Runs unmodified official **Codex CLI (`0.178.0`)**, **DeepSeek DSH (`0.3.0-rc.4` via `dsh --profile headless --json`)**, and **Google Antigravity (`agy 1.6.0`)** inside separate PRoot homes (`/var/drawork/backends/{codex,dsh,agy}/home`) with atomic staging installation (`.debian_ready_v2` + 550 MB free-space guard), host `/Download` unbound, `BackendPathMapper` translating workspace paths to guest `/workspace`, `/proc` process-tree cancellation, and strict fail-closed `--version` (`rc == 0`) & live online `/models` API key verification. Note: PRoot provides unprivileged userspace/filesystem separation inside the Android app UID, not a kernel VM hypervisor.
* **Incremental Streaming, Real DSH Usage & Honest CLI Errors**: Uses `emitReasoningIncrement()` to emit pure incremental reasoning deltas (zero $O(N^2)$ duplication), extracts real provider-reported token usage (`status.step_end.usage`) from DSH into `UsageFact`, unwraps nested `reason.error.message` / `turn.failed` diagnostics, and runs `finalizeCliTurnResult()` so non-zero CLI `stderr` never masquerades as assistant content.
* **Dual Edition Delivery (`Lite` vs `Full`)**: `Lite` installs Debian/backends on demand with live progress bars and `Auto / China / Global` mirror switching; `Full` (`arm64-v8a`) pre-bundles pinned assets from `scripts/full-backends-lock.json` (`Codex + DSH + agy + Node v26.15.0`) for 100% offline first-boot extraction.

---

## 3. Measured Benchmarks on Real Hardware

All metrics below were directly measured on **`Xiaomi M2012K11AC` (Snapdragon 870 class, `8 CPU cores`, `7609 MB RAM`, `Android 13 / SDK 33`, `aarch64`)**:

| Metric / Capability | Measured Result on Phone (`83d7db0d`) |
| :--- | :--- |
| **Signed Release Cold Start & Memory (`v0.2.7` baseline)** | **`292 ms`** (`LaunchState: COLD`; `265 ms` on `v0.2.6`), **`94,171 KB` (~`92.0 MB`) TOTAL PSS** |
| **Unit Test Suite (`:app:testLiteDebugUnitTest`, `v0.3.4`)** | **`154 / 154` passing** across **21 suites** (`zh-CN` & `en-US`) |
| **Enforced JaCoCo Coverage (`:app:jacocoVerifyThresholds`)** | **`com/dra/app/harness >= 60%`** · **`com/dra/app/data/local >= 65%`** · **0-error Android Lint** (`abortOnError = true`) |
| **Embedded CPython & Node.js Runtimes** | `Python 3.13.9` (`15 / 15` core modules) + `Node.js 26.10.0` (`Javet`, `BigInt` verified in `~2s`) |
| **Isolated 3-Backend CLI Stack (`v0.3.4` live)** | `Debian 12.15` + `Node v26.15.0` + genuine `dsh --profile headless --json` (`deepseek-account` live turn `RC=0` with real usage tokens) |
| **Live LLM Streaming (`DeepSeek`)** | `TTFT: 435 – 532 ms`, generation speed **`234.6 – 346 tok/s`**, **`88% – 97%` prompt cache hit** |
| **Built-in Tool Surface** | **52 built-in tools** across **8 groups** + **Dynamic MCP** + **Declarative `.zip` Skills** |
| **Audited Prebuilt Native Binaries** | **`140`** exact-set binaries cataloged in [`BINARY_PROVENANCE.md`](../BINARY_PROVENANCE.md) |

---

## 4. Source Code Directory Map

| Path | Responsibility |
| :--- | :--- |
| `app/app/src/main/java/com/dra/app/harness/AgentLoop.kt` | Streaming loop, context compaction injection, tool parallelization & retries |
| `app/app/src/main/java/com/dra/app/harness/KernelTaskStore.kt` | Persistent task state machine (`PAUSED`/`INTERRUPTED`/`RETRYING`) & cold-boot recovery |
| `app/app/src/main/java/com/dra/app/harness/SandboxPolicy.kt` | 3-tier execution sandbox (`READ_ONLY`/`WORKSPACE_WRITE`/`FULL_ACCESS`), secret env sanitization & audit ring |
| `app/app/src/main/java/com/dra/app/harness/ResultVerifier.kt` | Deterministic post-execution file, OOXML/PDF, and Python/JS traceback verification |
| `app/app/src/main/java/com/dra/app/harness/WorkspaceArtifactEngine.kt` | Task-linked Artifact Registry, `[[wikilink]]` KB graph cross-linking & SAF index |
| `app/app/src/main/java/com/dra/app/harness/SkillSdkEngine.kt` | Declarative `.zip` / `drawork-skill.json` plugin SDK with mandatory permission pre-review |
| `app/app/src/main/java/com/dra/app/ui/screens/ControlCenterWidgets.kt` | GUI Execution Control Center bar, sandbox policy selector, audit log & task recovery cards |
| `app/app/src/main/java/com/dra/app/harness/GlobalKernelConfig.kt` | Kernel prompt builder, `ContextCompactor`, tool output pruning |
| `app/app/src/main/java/com/dra/app/harness/EngineRuntimes.kt` (+ `EngineGitAndShell.kt`, `EngineNodeNpm.kt`) | Embedded CPython 3.13, Javet Node.js v26, npm SHA-512 installer, JGit, Toybox, `DiagReport` |
| `app/app/src/main/java/com/dra/app/harness/EngineNet.kt` (+ `PhoneHttp.kt`, `VideoExtractors.kt`, `VideoDeconEngine.kt`) | HTTP transport, multi-platform video breakdown & timeline deconstruction |
| `app/app/src/main/java/com/dra/app/harness/ToolsCatalog.kt` | 52 built-in OpenAI JSON-Schema tool definitions across 8 groups |
| `app/app/src/main/java/com/dra/app/harness/OfficialBackendEngine.kt` (+ `OfficialBackendModels.kt`, `OfficialBackendInstallers.kt`, `OfficialBackendAuth.kt`) | 3-backend official CLI runner (`Codex`, `DSH`, `agy`), `BackendPathMapper`, & fail-closed OAuth/API key verification |
| `app/app/src/main/java/com/dra/app/harness/LinuxContainerEngine.kt` (+ `LinuxContainerArchives.kt`) | Rootless Debian 12 ARM64 PRoot staging swap, streaming hash checks, & `/proc` process-tree cleanup |
| `app/app/src/main/java/com/dra/app/harness/AccessTier.kt` | `GUARDED`/`FREE` gates, `IRREVERSIBLE` hard-gate, untrusted taint evaluator, `DraLog` |
| `app/app/src/main/java/com/dra/app/harness/TurnCheckpointStore.kt` | Pre-turn & pre-action workspace backups + one-tap rollback |
| `app/app/src/main/java/com/dra/app/harness/ModelByokGateway.kt` (+ `ByokStore.kt`, `ModelCapabilities.kt`) | Multi-protocol LLM client & `AndroidKeyStore` (`AES-256-GCM`) vault |
| `app/app/src/main/java/com/dra/app/harness/PhoneControlEngine.kt` (+ `PhoneControlAppActions.kt`, `PhoneControlCatalog.kt`, `DraAccessibilityService.kt`) | Multi-window semantic Accessibility node engine, deep links, & UI actions |
| `app/app/src/main/java/com/dra/app/harness/AppUpdateEngine.kt` | In-app GitHub Releases updater & `SHA256SUMS` verifier |
| `app/app/src/main/java/com/dra/app/ui/kit/FloatingMiniBrowser.kt` (+ `FloatingMiniBrowserBridge.kt`, `FloatingMiniBrowserComponents.kt`) | Draggable DOM inspector & live AI hot-reload mini-browser |
| `app/app/src/main/java/com/dra/app/harness/DynamicIslandBridge.kt` | Android 16+ ProgressStyle & cross-OEM Focus Notification / Live Capsule bridge |
| `app/app/src/main/java/com/dra/app/harness/AutomationScheduler.kt` | Dual `AlarmManager` + `WorkManager` recurring automation engine |
| `app/app/src/main/java/com/dra/app/harness/MemoryStore.kt` | Local BM25 search index & `[[wikilink]]` knowledge graph |
| `app/app/src/androidTest/java/com/dra/app/DraworkSmokeAndroidTest.kt` | On-device Compose UI, bilingual toggle, KeyStore, & AccessTier instrumentation smoke tests |
