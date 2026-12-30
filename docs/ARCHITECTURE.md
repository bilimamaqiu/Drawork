# Drawork Architecture (`v1.2.0`)

Drawork is an Android-native, local-first AI execution kernel and multi-backend hub for 64-bit devices (`arm64-v8a` / `x86_64`, `minSdk = 26`, `targetSdk = 35`, `compileSdk = 36`), distributed under `Apache-2.0` together with `LICENSE-NO-CLAUDE` and `NOTICE` (`Apache-2.0-NC-1.0`).

> **Chinese Documentation**: See [ARCHITECTURE_ZH.md](ARCHITECTURE_ZH.md).

---

## 1. System Overview

```mermaid
flowchart TB
    UI["Jetpack Compose UI\nSingle Chat · Group Chat (Beta) · Drule (Beta) · Settings · FloatingMiniBrowser"]
    KERNEL["Dra Kernel (com.dra.app.harness)\nAgentLoop · GroupChatEngine · DruleEngine · DruleProactiveScheduler · ContextCompactor · TurnCheckpointStore"]
    SEC["Fail-Closed Security & Vault\nByokVaultCrypto (AES-256-GCM) · AccessTier Hard-Gates · Taint Tracking · Sentinel"]
    RT["Embedded 64-bit Native Runtimes\nCPython 3.13.9 (JNI) · Node.js 26.10.0 (Javet) · Eclipse JGit · Sherpa-ONNX · DocParser · Dual Phone-use"]
    MCP["DraworkKernelMcpServer\n127.0.0.1 Streamable HTTP · 128-bit Bearer Token · NO_PROXY"]
    GH["GitHubConnectorEngine\nPublic Zero-Config + Encrypted PAT · .atom Fallback"]
    PROOT["Rootless Debian 12 ARM64 PRoot\nIsolated Homes: /var/drawork/backends/{codex, dsh, agy}"]
    UI <--> KERNEL
    KERNEL <--> SEC
    SEC <--> RT
    SEC <--> GH
    SEC <--> MCP
    MCP <--> PROOT
    RT -->|Direct SSE| API(("BYOK / Ollama\nLM Studio"))
    PROOT -->|Warm stdio / stream-json| CLI(("Codex / DSH\nAntigravity"))
```

---

## 2. Core Subsystems

### 2.1 Orchestration Kernel (`AgentLoop.kt`)
- Per-workspace execution lock, BM25 + `[[wikilink]]` `MemoryStore` recall with pre-write secret redaction (`title`, `content`, `tags`), and `ContextCompactor` (up to `1.5M` char window aligned to `"user"` turn boundaries so `tool_calls` and `tool_result` stay paired).
- Direct streaming across OpenAI Chat Completions, OpenAI Responses, and generic `anthropic-messages` SSE endpoints (kept solely for user-configured compatible third-party endpoints; official Anthropic/Claude presets and branding are removed).
- Transient disconnect retries, mid-turn steering (`lateSteers`), concurrent tool pool (`<= 4` when `ask_user` is absent), and `TurnCheckpointStore` per-turn snapshots with Unified Diff and 1-tap rollback.

### 2.2 Embedded Native Runtimes (`EngineRuntimes.kt`, `EnginePy.kt`, `DocParserEngine.kt`)
- **CPython 3.13.9** (`libdraworkpy.so` + `libpython3.13.so`): single-thread `pyPool` honoring CPython GIL affinity, zip-safe `stdlib.zip` extraction, and on-demand pure-Python wheels under `pylibs/`.
- **Node.js 26.10.0** (Javet `NodeRuntime`): dedicated 4 MB stack thread with `await()` microtask loop, timeout isolate rebuild, and SHA-512 verified `npm` installs.
- **Eclipse JGit**, `aarch64 toybox 0.8.6`, **Sherpa-ONNX** offline ASR/TTS, `MediaMetadataRetriever` frame extraction, and pure-Kotlin `.xlsx` / `.docx` / `.pdf` parsing/export (including self-closing XLSX `<c .../>` cells).

### 2.3 Security, Approvals & Native Live Updates
- **Access Tiers (`AccessTier.kt`)**: `READ_ONLY`, `WORKSPACE_WRITE` (default, asks before mutating), and `FULL_ACCESS` (foreground lifecycle-gated countdown). Unknown actions fail closed.
- **Irreversible Hard-Gate (`RiskClass.IRREVERSIBLE`)**: `delete_file`, `remove_tool`, `memory_delete`, `job_kill`, destructive shell/Python/JS calls, payments, messaging, and uninstalls strip auto-allow and require single-shot approval.
- **Taint Tracking**: Web fetches, video transcripts, external MCP outputs, and `/sdcard` documents mark context tainted so downstream mutating/system actions drop to manual confirmation.
- **Vault & Atomic Storage**: `ByokVaultCrypto` (`AndroidKeyStore AES-256-GCM v1:`) protects BYOK keys, official backend secrets, MCP env values, and optional GitHub PAT; state files use `0600` atomic writes with `.bak` recovery.
- **Android 16+ Live Updates (`DynamicIslandBridge.kt`)**: Migrated to `dra_local_run_v2` using platform `Notification.ProgressStyle`, `android.requestPromotedOngoing`, `shortCriticalText`, and `canPostPromotedNotifications()`. Fabricated OEM Bundle keys were removed.

### 2.4 Official Multi-Backend Hub & `DraworkKernelMcpServer`
- Runs **OpenAI Codex** (`0.178.0`, `codex app-server`), **DeepSeek DSH** (`0.3.0-rc.4`, warm `dsh --profile sdk` with live stream patch), and **Google Antigravity** (`agy 1.6.0`, warm `stream-json`) inside separated PRoot homes (`/var/drawork/backends/{codex,dsh,agy}/home`, host `/Download` unbound). PRoot separates userspace paths inside the app UID; it is not a VM hypervisor.
- **Loopback MCP Bridge (`DraworkKernelMcpServer.kt`)**: Binds strictly to `127.0.0.1:<ephemeral>/mcp` with a 128-bit random Bearer token (constant-time `MessageDigest.isEqual`), supports `Content-Length` and `Transfer-Encoding: chunked`, returns `Mcp-Session-Id`, handles `initialize`, `ping`, `resources/list`, `resources/templates/list`, `prompts/list`, `tools/list`, and `tools/call`. Warm worker `configKey` includes the MCP endpoint and token prefix so workers restart once if the port/token changes.
- **Proxy Isolation (`PhoneHttp.resolveProxyEnvMap`)**: Always injects `NO_PROXY=127.0.0.1,localhost,::1` and `no_proxy=127.0.0.1,localhost,::1` so local loopback MCP and DSH auth traffic bypass system HTTP/SOCKS proxies.
- **Auth Stability (`OfficialBackendAuth.kt`)**: `agy login --status` timeout raised to `30s`, `DBUS_SESSION_BUS_ADDRESS=""` avoids headless keyring probes, passive refresh throttles to `120s`, and active account sessions are never cleared unless explicit negative auth wording is returned. Auth overlays use opaque `skin.surfaceSolid` with immediate startup loading feedback, `<queries>` `http`/`https` `BROWSABLE` visibility, and `direct -> chooser -> Mini-Browser` launch fallback.

### 2.5 Drule, `GitHubConnectorEngine` & Group Chat
- **Drule (`AppStateGroupAndDruleExtensions.kt`, `AppStateDruleAgentExtensions.kt`, `DruleProactiveScheduler.kt`)**: BYOK Drule runs directly on `AgentHarness` with all 52 built-in tools, MCP, 8 `drule_github_*` tools, and 3 watcher tools (risky ops gated by Sentinel). Official CLI-backed Drule runs up to 8 action rounds with live step status labels. Background routines attach live GitHub snapshots when relevant.
- **`GitHubConnectorEngine.kt`**: Restricts requests to `https://api.github.com` and `https://github.com`, supports public zero-config lookups with `.atom` release fallback on HTTP 403, and encrypts optional PATs in `AndroidKeyStore` (`dra_github_aes256_v1`).
- **Group Chat (`GroupChatEngine.kt`)**: Shared `#seq` timeline, parallel pre-warming of cold official backends, `maxActiveWarm = 3`, and write-mutex bypass for non-mutating `PARALLEL` prompts via `promptLikelyMutatesFiles`.

### 2.6 Local Workspace Preview (`FloatingMiniBrowserBridge.kt`)
- `resolveLocalWorkspacePreviewPath` strips `file://`, `file://localhost/`, `sandbox://`, decodes `%XX`, trims `#fragment`/`?query`, strips host workspace roots and `/workspace/`, and blocks `..`.
- Searches preferred session workspace, active workspace, then read-only fallback inside the workspace container. Renders HTML/SVG/images/PDF via tokenized `LocalWorkspaceHttpServer` and `.xlsx`/`.docx` via `DocParserEngine`.

---

## 3. Measured Baseline & Verification

| Metric | Device / Gate | Observed Result |
| :--- | :--- | :--- |
| Cold launch (`LaunchState: COLD`) | `Xiaomi M2012K11AC` (Android 13) | `292 ms` (`94.2 MB` TOTAL PSS) |
| Warm `dsh --profile sdk` turn | `Xiaomi M2012K11AC` | `1.05 s` (vs `8.7–10.1 s` cold CLI) |
| Warm `codex app-server` boot & MCP | `OnePlus 15` (Android 17) | `0.3 s` ready; `297 ms` MCP `sync -> initialize -> tools/list` |
| Warm `agy 1.6.0` (`gemini-4-hydrogen`) | `OnePlus 15` (Android 17) | `2.57 s` TTFT / `3.17 s` total (`7.11 s` cold first turn) |
| Unit tests | `:app:testLiteDebugUnitTest` | `215 / 215` passing (`0` failures) |
| Android Lint | `:app:lintLiteDebug` | `0` errors |
| Bundled binary audit | `scripts/verify-binaries.sh` | `140 / 140` exact SHA-256 set |
