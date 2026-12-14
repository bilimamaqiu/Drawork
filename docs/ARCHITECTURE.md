# Drawork Architecture & Dra Kernel Internals

Drawork is a self-contained **On-Device Mobile AI Agent & Execution Kernel** built in Kotlin + Jetpack Compose + JNI for 64-bit Android (`arm64-v8a` and `x86_64`). Unlike cloud-wrapped chat clients where tool execution happens on remote servers, Drawork embeds the full agent orchestration loop (**Dra Kernel**), language runtimes (**CPython 3.13.9**, **Node.js 26.10.0**, **Eclipse JGit**), multi-layer permission & taint gating, filesystem checkpoints, and native OS accessibility automation directly on your phone.

> **Device Support**: Verified on **`Xiaomi M2012K11AC` (Android 13)** and **`OnePlus 15` (Android 17)**; **theoretically supports all Android 8.0+ devices** (`API 26+` · `arm64-v8a` & `x86_64`).
>
> 📖 **中文架构文档**：请见 [ARCHITECTURE_ZH.md](ARCHITECTURE_ZH.md)

---

## 1. End-to-End Architecture

```mermaid
flowchart TB
    subgraph UI["Jetpack Compose UI & Surfaces"]
        Chat["Thread / Composer / /multi / @Subagent"]
        DiffUI["TurnFileChangesCard (Unified Diff + 1-Tap Rollback)"]
        ApprUI["ApprovalScreen (Hard-Gate + Taint Badges)"]
        DiagUI["DiagScreen & Usage Telemetry"]
        Island["DynamicIslandBridge (Android 16+ ProgressStyle / OEM Focus)"]
    end

    subgraph Kernel["Dra Kernel (On-Device Agent Harness)"]
        Loop["AgentLoop (runTurn + Streaming + Steering + Compaction)"]
        Tier["AccessTier Gate + RiskEvaluator + Untrusted-Input Taint"]
        Ckpt["TurnCheckpointStore (<filesDir>/checkpoints)"]
        Mem["MemoryStore (BM25 + [[wikilink]] Graph) + MemoryAutoDistiller"]
        Sub["Parallel Executor (<=4 Tools / Adaptive Concurrency Subagents)"]
    end

    subgraph Runtimes["Embedded Native & JVM Execution Engines"]
        Py["CPython 3.13.9 (libdraworkpy.so + libpython3.13.so via Pyx JNI)"]
        Node["Node.js v26.10.0 (Javet V8Runtime + npm SHA-512 Installer)"]
        Git["Eclipse JGit + aarch64 toybox 0.8.6"]
        A11y["DraAccessibilityService (UiNodeSnap Tree) + MiniBrowser"]
        Sched["AutomationScheduler (AlarmManager + WorkManager)"]
    end

    subgraph Security["Zero-Telemetry BYOK & Provenance"]
        Vault["ByokStore (AndroidKeyStore AES-256-GCM)"]
        Prov["BINARY_PROVENANCE.md (134 Audited Binaries)"]
    end

    UI <--> Kernel
    Kernel <--> Runtimes
    Vault --> Loop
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
  * Supports OpenAI Chat Completions, OpenAI Responses, Anthropic Messages, and Gemini native formats directly over HTTP (`ModelByokGateway.kt`) — zero proxy servers.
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
* **Hardware KeyStore Vault (`ModelByokGateway.kt`)**: `ByokStore` encrypts API keys using Android's hardware-backed `AndroidKeyStore` (`dra_byok_aes256_v1`, `AES/GCM/NoPadding`). Keys are never transmitted to any telemetry or third-party analytics endpoint.
* **UI Automation & Background Delivery**:
  * `DraAccessibilityService` operates strictly on semantic Accessibility node snapshots (`UiNodeSnap`: `text`, `desc`, `viewId`, `bounds`, ancestor clickable traversal) rather than blind coordinate guessing.
  * `DynamicIslandBridge` renders live multi-step execution capsules on Android 16+ `Notification.ProgressStyle`, Xiaomi HyperOS (`miui.focus.param`), ColorOS FluidCloud, OriginOS Atomic Island, HarmonyOS/MagicOS Live Capsule, and OneUI Now Bar.
  * `AutomationScheduler` combines `AlarmManager` (`setExactAndAllowWhileIdle`) with expedited `WorkManager` workers for persistent background monitoring.

---

## 3. Measured Benchmarks on Real Hardware

All metrics below were directly measured on **`Xiaomi M2012K11AC` (Redmi, Snapdragon 870 class, `8 CPU cores`, `7609 MB RAM`, `Android 13 / SDK 33`, `aarch64`)** running signed **`v0.2.4`** (`arm64-v8a` release build):

| Metric / Capability | Measured Result on Phone (`83d7db0d`) |
| :--- | :--- |
| **Cold Start (`am start -W`)** | `271 ms – 406 ms` (`LaunchState: COLD`) |
| **Release APK Size (`arm64-v8a` split)** | `64.9 MiB` (`68,004,283 bytes`) vs `153.3 MiB` universal (`-58%`) |
| **Adaptive Hardware Profile** | `BALANCED` (`concurrency=3`, `shellTimeout=20s`, `scriptTimeout=35s`) |
| **Embedded CPython Runtime** | `Python 3.13.9` (`Clang 18.0.4`), **`15 / 15` core modules ready** |
| **Embedded Node.js Runtime** | `Node.js 26.10.0` (`Javet`), `run_js` BigInt task verified in `~2s` (`1 step`) |
| **Live LLM Streaming (`DeepSeek V4.1 Flash`)** | `TTFT: 435 – 532 ms`, generation speed **`234.6 – 346 tok/s`**, **`88% – 97%` prompt cache hit** |
| **Built-in Tool Surface** | **51 built-in tools** across **8 groups** (`file`: 11, `agent`: 9, `sys`: 8, `net`: 7, `data`: 6, `mem`: 5, `plan`: 3, `doc`: 2) + **MCP** + **`SKILL.md`** |
| **Audited Prebuilt Native Binaries** | **134** binaries cataloged in [`BINARY_PROVENANCE.md`](../BINARY_PROVENANCE.md) (`66` `arm64-v8a` `.so` libs) |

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
| `app/app/src/main/java/com/dra/app/harness/ToolsCatalog.kt` | 51 built-in OpenAI JSON-Schema tool definitions across 8 groups |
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
