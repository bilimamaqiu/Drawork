# Drawork Project Progress & Engineering Ledger

> **Git-Persisted State**: This file is intentionally committed to `main` so engineering milestones, verification baselines, and release checklists survive any local workspace or session resets.

- **Current Version**: `1.4.0` (`feat/v1.4.0` uncommitted pre-release; latest published GitHub Release: `v1.2.0`, `applicationId = com.dra.app.open`, Flavors: `lite` & `full`, License: `Apache-2.0` + `LICENSE-NO-CLAUDE` / `NOTICE`)
- **Last Updated**: `2026-12-31`
- **Maintained Release Window**: Latest **3** signed GitHub Releases (`v0.3.4`, `v0.3.3`, `v0.3.2`)

---

## 1. Completed Milestones

### `v1.4.0` (`feat/v1.4.0`, 2026-12-31 — pre-release, pending device smoke & review)
- **Memory v2 & Draft Review (`DruleV140Core.kt`, `DruleV140Widgets.kt`)**: Extended `DruleMemoryItem`, semantic conflict detection (`findConflict`), BM25 + recency decay + pinned/workspace recall (`<= 2000` chars), draft review queue, Memory Edit dialog, redacted memories-only vs full backup export, and deduplicated JSON import.
- **Spaces, Trackers, Saved Boards & Side Chats**: Connected `AgentSpaceStore` (`activeSpaceId` context + tracker creation/check-off), **Save board** pinning, and isolated **Side chats** with post-back to main feed.
- **Proactive Reliability & Connectors**: Quiet Hours (midnight-wrap), daily cap, `localOnlyNoCloudNotif`, HTTP `403/429` `Retry-After` backoff, opt-in LLM watcher diff summaries, `DruleCalendarWriter`, and HTTPS/SSRF-guarded `CustomConnectorEngine` (KeyStore-encrypted tokens, Sentinel confirm on writes).
- **Group Drule Override & Optional Session Encryption**: Per-group `druleBackendId`/`druleModelId` override chips; opt-in `AES-256-GCM` `SessionStore` encryption with lossless live migration and fail-closed decrypt handling.
- **Verification**: **`257 / 257`** unit tests (`33` suites); **`harness` `60.18%` >= `60%`** & **`data/local` `70.55%` >= `65%`**; **`:app:lintLiteDebug` `0` errors** (`387` warnings); signed `arm64-v8a` Lite release verified on `OnePlus 15` (`PLK110`, Android 17: `372 ms` cold start, `156,583 KB` PSS, live MCP `drule_rename_self` + Undo, centered Drule UI restored); `140 / 140` binaries; `check-docs-consistency` green.

### `v1.3.0` (`feat/v1.3.0`, 2026-12-31 — pre-release, pending device smoke & review)
- **Trust, Sentinel v2 & Security Hardening**: Tiered Sentinel v2 hard-gates across all tiers for irreversible deletes and external forwards; `DraworkKernelMcpServer` per-session `turnContexts`, `Host`/`Origin` checks, `EmergencyStopOverlay`, and `SandboxPolicy` gating; `FloatingMiniBrowser` trusted-origin + sensitive-field redaction; Markdown HTML offline CSP + JS off by default with per-card toggle; `network_security_config.xml` HTTPS-by-default (loopback cleartext only); fail-closed `safeUrl`/`isBlockedHost`; `clearAllLocalData()` & `SessionStore` `.bak`/`.corrupt.*` physical wipe; `DruleStore` rollback + `.bak` protection + redacted export.
- **Muse Drule Home, Static-First 3D & Notification Beautification**: Porcelain & Obsidian 3-primitive Drule home (L1/L2/L3 status, pure-local Ideas bar, expandable/undoable `ActionReceipt` chips, dynamic 5-capsule bar); static WebP hero default (`live3dEnabled` opt-in at ~12fps); default-OFF privacy switches + one-time v1.3.0 notice card for existing users; 4 distinct porcelain/obsidian notification card styles with disjoint IDs and `VISIBILITY_PRIVATE` + generic lockscreen `publicVersion`.
- **Multi-Backend Speed & P1 Reliability**: Staggered auto-prewarm of signed-in official CLI backends on launch/resume/sign-in (15 min foreground warm TTL + Settings toggle); removed Group Chat `prewarm.awaitAll()` barrier and whole-turn `writeMutex` (short `EngineFs` lock + per-session MCP context); fixed `PRICE_RX`, keyword initial baseline, one-shot routine retry preservation, Codex device-login lifetime, atomic DSH `cordis.patch.yml` merge, `ModelByokGateway` EOF frame checks, `job_kill` process-tree kill, and `DruleInboxHelper` English OTP / urgent travel handling.
- **Quality Gates, Docs & Licenses**: **`250 / 250`** unit tests passing (`32` suites); **`harness` `60.08%` >= `60%`** & **`data/local` `70.71%` >= `65%`** JaCoCo gates enforced on `push main`, PR, and manual dispatch in `ci.yml` (`permissions: contents: read`, `persist-credentials: false`); **`:app:lintLiteDebug` `0` errors** (`382` warnings); `:app:assembleLiteDebug` green; `140 / 140` exact-set binaries; `check-docs-consistency` green; updated `SECURITY.md` & `THIRD_PARTY_NOTICES.md` (Three.js r160 + GPL/LGPL offers). *(Physical-device smoke & screenshots pending connected ADB device.)*

### `v0.3.4` (2026-12-22) — `Apache-2.0-NC-1.0` License, Claude Removal, Genuine DSH CLI, PRoot/Reliability/UI Remediation & Enforced Coverage/Lint Gates
- **License & 4-Engine Scope**: Upgraded `LICENSE` to `Apache-2.0 + Section 10 NO CLAUDE Exclusion (Apache-2.0-NC-1.0)` and removed Claude Code backend, `ic_brand_claude.xml`, and Anthropic/Claude presets across Kotlin, lockfile (`scripts/full-backends-lock.json`), staging scripts, workflows, banners, and docs (retaining 4 engines: `Drawork / Codex / DSH / agy` + generic de-branded `Messages API`).
- **PRoot Hardening & Genuine DSH CLI (`LinuxContainerEngine.kt`, `LinuxContainerArchives.kt`, `OfficialBackend*.kt`)**: Split `OfficialBackendEngine.kt` into 4 modules; added atomic staging swap + `.debian_ready_v2` + 550 MB free-space guard + streaming hash verification; unbound host `/Download`; added `BackendPathMapper` (`/workspace`); switched DSH to genuine `dsh --profile headless --json` with per-turn `agent-default-model` overlay (`deepseek-account` vs `deepseek-official` + model), Android PRoot `danger-full-access` + `--approval-policy never`, nested error unwrapping, real `status.step_end.usage` token capture, and dangling `/dra_libs/lib*_cli.so` + legacy `/usr/local/bin/claude` cleanup.
- **Reliability, Security & UI Fixes**: Stop text preservation + process-tree kill; `SessionStore` `index.json` auto-rebuild; split `TurnCheckpointStore` (`turn_cp/` + `pre_action/`); 3-tier `MemoryStore` + redaction; `UsageFact` (`REPORTED`/`ESTIMATED`/`UNKNOWN`); opt-in LAN HTTP & Downloads mirror secret-scan toggles; `WirelessAdbEngine` RSA `intValueExact()` overflow fix; `DraTheme -> MaterialTheme` bridge, WCAG AA contrast fixes, 48dp targets, dead-string cleanup.
- **Enforced Quality Gates & Real-Device Verification (`Xiaomi M2012K11AC`)**: **`154 / 154`** unit tests green; enforced JaCoCo thresholds (**`com/dra/app/harness` `60.19% >= 60%`**, **`com/dra/app/data/local` `72.26% >= 65%`**); **`:app:lintLiteDebug` `0` errors** (`abortOnError = true`, `lint-baseline.xml` removed); **`140 / 140`** exact-set binaries; `check-docs-consistency` green; **`5 / 5`** `DraworkSmokeAndroidTest` (`2.951s`, `20/20` standard benchmarks `98ms`, `30/30` Phone-use benchmarks); live `dsh --profile headless --json` PRoot tool turn & `SessionStore` auto-rebuild verified on hardware.

### `v0.3.3` (2026-12-19) — Fail-Closed Backend Auth/Install, Zero Reasoning Duplication, Monochrome Own-Logo Notification Icon & Multi-Session Isolation
- **Backend Credential Vault & Ephemeral Token Hardening (`OfficialBackendEngine.kt`, `SandboxPolicy.kt`, `PhoneUseVirtualDisplay.kt`)**: Unified backend secrets onto `ByokVaultCrypto` (`AndroidKeyStore` AES-256-GCM `v1:` + fail-closed memory-only), stopped persisting ephemeral `deviceAuthUrl` (`?token=...`) / `deviceAuthCode` into `backends_state.json` (`0600`), and blocked `dra_backends_sec` / `backends_state.json` / `.credentials.yaml` in `SandboxPolicy`.
- **Install Self-Test & API Key Fail-Closed Verification (`OfficialBackendEngine.kt`, `LinuxContainerEngine.kt`)**: Removed always-true `|| stagedPath.isNotBlank()` on `agy`/`Claude`, enforced `--version` `rc == 0` in Linux installs, and required online verification across all 4 backends before saving keys or marking `signedIn = true` (distinguishing HTTP 401/403 vs network/proxy failures).
- **Zero-Duplication Streaming Reasoning, Honest CLI Errors & Zero Cross-Talk (`OfficialBackendEngine.kt`, `LocalRunService.kt`, `DynamicIslandBridge.kt`, `AppStateChatExtensions.kt`, `AppStateBackendsExtensions.kt`)**: Replaced cumulative `reasonSb` replay with `emitReasoningIncrement`, prevented non-zero CLI `stderr` from masquerading as reply content (`finalizeCliTurnResult`), transitioned external CLI `KernelTaskStore` states cleanly, extracted authentic monochrome `ic_stat_drawork.png` (`mdpi`–`xxxhdpi`) from `brand.png`, isolated `LocalRunService` notices per `sessionId`, guarded all callbacks with `turnId + turnGen`, and filtered transient notices from `buildBackendConversationBridge` (`102 / 102` unit tests green across 12 suites).

### `v0.3.2` (2026-12-18) — Headless Isolated Multi-Backend Engine, Live Chat Visual Auth Card & True Offline `Full` Edition
- **Zero-Terminal Headless Per-Backend Isolation (`LinuxContainerEngine.kt`, `OfficialBackendEngine.kt`, `DiagAndGitScreens.kt`)**:
  - Removed all terminal buttons and interactive terminal screens from `Me`, `Backends`, and `Chat`; kept a collapsible read-only isolated backend logs inspector inside `Me -> Environment Diagnostics`.
  - Assigned isolated PRoot homes (`/var/drawork/backends/{codex,dsh,agy,claude}/home`), dedicated env vars (`CODEX_HOME`, `DSH_HOME`, `AGY_HOME`, `CLAUDE_CONFIG_DIR`, `TMPDIR`), independent localhost ports (`17391` DSH, `1455` Codex), and 10-minute idle auto-sleep.
- **Live Inline Chat Visual Auth Card (`InlineBackendAuthCard`) & Smart Browser Routing (`BackendsScreen.kt`, `Thread.kt`, `AppStateBackendsExtensions.kt`, `AppStateChatExtensions.kt`)**:
  - Sending a message in Chat on an unsigned official backend (`Codex` / `DSH` / `agy` / `Claude`) never prompts for an API Key; it renders a live 3-step visual progress & auth card directly in the chat stream with clickable official login URL, Floating Mini-Browser (default for `DSH`) vs System Browser (default for `Codex`/`agy`/`Claude`) 1-tap toggle, inline PKCE code paste, and auto-polling model sync.
  - Added `ensureDshWebEs2024Compat()` injecting same-origin `./es2024-compat.js` (`Promise.withResolvers`, `AbortSignal.any`) so official `@deepseek-ai/dsh@0.3.0-rc.3` Web UI renders cleanly even on older Android 13 WebViews.
  - Switched `Codex` auth to instant local PKCE OAuth (`codex login` on `127.0.0.1:1455`) avoiding `--device-auth` 403 blocks.
- **True 100% Offline `Full` Edition & Mirror-Selectable `Lite` Edition (`stage-full-backends.sh/.ps1`, `release-apk.yml`)**:
  - Upgraded embedded Linux Node.js to `v26.15.0` with Debian Bookworm ARM64 `assets/linux/libatomic.so.1`, `.tgz` archive extensions (avoiding Android `aapt2` `.gz` stripping), and POSIX PAX long-path tar parsing.
  - `Full` (`arm64-v8a`) pre-bundles Debian 12 + Node 26.15 + official `@deepseek-ai/dsh@0.3.0-rc.3` (`linux-arm64-gnu`) + `Codex 0.178.0` + `agy 1.5.32` + `Claude Code 2.1.351`, auto-extracting 6/6 offline components on cold boot; `Lite` provides live install progress bars and `Auto / China / Global` mirror switching.
- **Authentic 5-Brand Logos, Real-Device Multi-Backend Fixes & Comprehensive Audit Hardening (`C-02`–`C-28`)**: Real official logos across `Drawork`, `Codex`, `DSH`, `agy`, and `Claude`; stacked Mini-Browser Popup WebView + Android 13 IME caret fix; fail-closed `ByokStore`, `SkillSdkEngine` path/review/ZIP caps, atomic `.bak` writes, XLSX/redirect/SSRF/Bitmap/Share/FGS/stream-parser hardening, pinned `scripts/full-backends-lock.json`, Gradle wrapper SHA-256, exact-set `verify-binaries` (`138 / 138`), fail-closed Release workflow (`C-09`), and **`98 / 98`** passing unit tests across **12 suites**.

### `v0.3.0` (2026-12-16) — Official Multi-Backend Clients, Zero-Block Full Access, Public Download Mirror & Phone-use v2
- **Official Multi-Backend Agent Clients (`OfficialBackendEngine.kt`, `BackendsScreen.kt`, `ComposerBar.kt`, `AppStateBackendsExtensions.kt`)**:
  - **OpenAI Codex CLI (`@openai/codex@0.178.0`)**: Unmodified official static `aarch64-linux-musl` binary deployed via Shizuku UID 2000 (`/data/local/tmp/drawork_backends/codex/bin/codex`), official web Device-Code OAuth (`codex login --device-auth`) or `OPENAI_API_KEY`, automatic account model discovery (`$CODEX_HOME/models_cache.json` + `/v1/models`), and `codex exec --json` streaming mapped to `ProcessStep` with matching sandbox tier.
  - **DeepSeek Harness (`@deepseek-ai/dsh-sdk-minimal@0.3.0-rc.3`)**: Official DeepSeek DSH backend running directly inside Drawork's embedded Node.js 26 V8 (works with or without Shizuku; also supports Official Desktop DSH Host bridge), `DEEPSEEK_API_KEY` login, automatic account model & balance discovery (`/models`, `/user/balance`), and full 52-tool Drawork kernel orchestration.
  - **Settings & Composer Hot-Switch**: Dedicated `Settings -> Official Multi-Backend Clients` management center, isolated `AndroidKeyStore` (`dra_backends_sec`) encryption, and instant `Drawork Kernel | Codex CLI | DSH` tabs inside `MobileModelEffortSheet` (plus `/codex` & `/dsh` slash commands) with automatic 6-turn cross-backend context bridging.
- **Bug #1 — True Zero-Block Full Access (`SandboxPolicy.kt`, `EngineGitAndShell.kt`, `EngineRuntimes.kt`, `PhoneControlCatalog.kt`, `PhoneControlEngine.kt`, `AgentLoop.kt`)**:
  - Fixed `/data/user/0/com.dra.app` false substring block on `/files/workshop` and `/files/workspaces`.
  - Replaced blanket `FULL_ACCESS` intercepts with `isKeystoreTarget(...)` isolation (`shared_prefs`, `databases/`, `dra_byok`, `dra_auth_sec`, `dra_e2ee_pair`, `mcp_servers.json`), thread-local `withSandboxMode` propagation across Shell/Python/JS/`PhoneControlGuard`, and defaulted `freeRiskPromptEnabled = false`.
- **Bug #2 — Public Discoverable Deliverables (`NodesWorkspaces.kt`, `EngineFs.kt`, `EngineNodeNpm.kt`, `AppStateWorkspaceAndBrowserExtensions.kt`)**:
  - Enabled `/sdcard/`, `/storage/emulated/0/`, `/data/local/tmp/` resolution in `rootNode` under `FULL_ACCESS`.
  - Added dual-write mirror (`mirrorBytesToPublicDownloads`, `mirrorNodeToPublicDownloads`, `MediaStore.Downloads` fallback for Android 10–17) writing deliverables automatically to `/sdcard/Download/Drawork/<workspace>/` and pointing `openFolderInSystem` directly there.
- **Phone-use v2 Complete Closure (`PhoneUseVirtualDisplay.kt`, `PhoneUseProtocol.kt`, `PhoneUseEngine.kt`, `PhoneUseScreen.kt`, `PhoneUseV2Test.kt`)**:
  - Shizuku `UserService` v2 with Binder `ParcelFileDescriptor` `TX_CAPTURE_DISPLAY` (`screencap -d`), `TX_DUMP_UI_XML` (`uiautomator dump`), and backend execution transactions (`TX_RUN_BACKEND`, `TX_STAGE_BACKEND_BIN`, `TX_READ_BACKEND_FILE`).
  - Added 4-role `rigorous` trace pipeline (`Planner -> Safety -> Executor -> Auditor`), `AppCapabilityRegistry` (14 apps), `exportTraceAsSkillDraft`, and **30 benchmarks** (`30 / 30 PASS`).
- **Verification**:
  - Unit tests (`:app:testDebugUnitTest --offline`): **`86 / 86` passed, `0` failed, `0` skipped** across `11` suites (including `OfficialBackendsAndFullAccessTest` and `PhoneUseV2Test`).
  - AndroidTest compile (`:app:compileDebugAndroidTestKotlin`) + local release build (`:app:assembleRelease`): **`BUILD SUCCESSFUL`** (`arm64-v8a`, `x86_64`, `universal`).

### `main` (Post-`v0.2.7` — Milestone 2: `Phone-use v2 P0`)
- **Shizuku `UserService` + `VirtualDisplay` Engine (`PhoneUseVirtualDisplay.kt`, `VirtualScreenOverlay.kt`)**: Pure Kotlin `Binder` daemon running in `shell` UID via `dev.rikka.shizuku:api/provider:13.1.5` (with R8 keep rules), `DisplayManager` `720x1280` background virtual display lifecycle, `ImageReader` capture, 5-probe virtual self-check, and draggable floating Pause / Stop / Takeover (Handoff) preview overlay.
- **Fail-Closed Observation–Action Protocol (`PhoneUseProtocol.kt`, `PhoneUseEngine.kt`, `ToolsCatalog.kt`)**: Added `phone_use` (`52` total built-in tools) enforcing max 5 actions per batch bound to latest `observation_id`, local PNG zoom crop, `FLAG_SECURE` + payment/CAPTCHA/send/delete hard-stop handoff, per-app policies (`com.android.settings` & finance blocked by default), and transparent `Foreground Assist (Non-Virtual)` Tier 1 degrade labeling.
- **5-Step Phone-use Control Center & 10-Case Benchmarks (`PhoneUseScreen.kt`, `PhoneUseV2Test.kt`, `PHONE_USE_V2_BENCHMARKS.md`)**: Default-off master toggle (`Tier 0`), 5-step onboarding wizard, BYOK locator model routing, and `10 / 10 PASS` (`29 ms` JVM) across all 5 P0 app categories (`83 / 83` unit tests green across 10 suites, `16.37%` overall / `31.6%` `harness/` JaCoCo line coverage, `134 / 134` verified binaries).

### `v0.2.7` (2026-12-15) — Simple Plan P0 Trust, Cost Control & 20-Task Benchmarks
- **Hard Cost Budget Guard (`BudgetEngine.kt`, `AgentLoop.kt`, `KernelTaskStore.kt`, `SettingsScreen.kt`)**: Pre-round per-task / monthly USD cap check (`TASK_CAP` / `MONTHLY_CAP` auto-`PAUSED`), per-workspace spend isolation, `$0.00` local Ollama recognition, and one-tap `+$0.50` / `No Cap Once` recovery.
- **Stateless Connection Health Checkup (`ConnectionHealthEngine.kt`, `SettingsScreen.kt`)**: Zero-token 4-probe health checkup across device transport, proxy tunnel detection, GitHub Releases `update.json`, and BYOK `/models`.
- **Project Space Overview & Goal (`NodesWorkspaces.kt`, `WorkspaceScreens.kt`)**: Persistent per-workspace Project Goal + live Files / Memory / Tasks / Artifacts / Spend counters.
- **4-Step First-Run Onboarding & 20 Standard Kernel Benchmarks (`StandardBenchmarks.kt`, `DiagAndGitScreens.kt`, `STANDARD_20_BENCHMARKS.md`)**: Guided quickstart bar + deterministic `20 / 20` kernel suite (`1,078 ms` JVM), expanding tests to **`81 / 81`** (`16.08%` JaCoCo line / `31.5%` `harness/`).

### `v0.2.6` (2026-12-14)
- **Auto-Proxy Across Overseas Domains (`PhoneHttp.kt`, `DraApp.kt`, `ModelByokGateway.kt`, `EngineNet.kt`)**: System/Wi-Fi `ProxyInfo` -> `JVM ProxySelector` -> local proxy probe -> direct auto-fallback + VPN TUN routing with live `NetworkCallback` reset.
- **Accurate Telemetry & Token Ledger (`ModelCapabilities.kt`, `AgentLoop.kt`, `AccessTier.kt`)**: Fixed multi-round / parallel subagent token summation, single-burst `genMs` distortion in `computeGenTps`, and 7-day token activity weights.
- **English Mode Parity + AST Guard (`UiComponentsAndRoutesTest.kt`)**: Swept remaining UI/VM/harness strings to full English coverage via `S.isZh()`; live hardware check confirmed `0` CJK leaks across all `173` inspected English UI nodes.
- **CI Changelog Extraction & In-App Update Loop (`release-apk.yml`, `AppUpdateEngine.kt`, `ProfileAndAboutScreens.kt`)**: CI extracts real EN/ZH `CHANGELOG` notes into `update.json` and Release body; in-app updater falls back to `update.json` and bundled fallback notes when rate-limited/offline.
- **1080p GitHub Landscape & 9:16 Vertical Promo Videos**: Added `docs/media/drawork_showcase_landscape.mp4` (`5.88 MB`) to `README.md` / `README_ZH.md` and generated `D:\Drawork-promo\Drawork-OpenSource-Vertical-9x16.mp4` (`11.27 MB`).
- **Hardware Device Verification (`Xiaomi M2012K11AC · Android 13`)**:
  - `verify-binaries`: `134 / 134` binaries verified against `BINARY_PROVENANCE.md`
  - Unit tests (`:app:testDebugUnitTest`): All 8 suites passed (including `phoneHttp_detectsSystemProxyVpnAndOverseasDomains`, `telemetryUsageChunkMergeAndGenTpsAccuracy`, `uiAndVmFiles_haveNoUngatedChineseToastOrTitleLeaks`, `appUpdateEngine_extractsLocalizedNotesAndParsesUpdateJsonManifestFallback`)
  - Live Instrumentation (`am instrument` on `83d7db0d`): `DraworkSmokeAndroidTest` `3 / 3` passed (`7.247s`)

### Earlier Retained Releases (`v0.2.5`)
- `v0.2.5`: Persistent `KernelTaskStore` recovery state machine, 3-tier `SandboxPolicy` + secret env stripping + deterministic `ResultVerifier`, GUI `KernelControlBar`, `WorkspaceArtifactEngine` + `[[wikilink]]` KB + `app_flow`, declarative `.zip` `SkillSdkEngine`, and full 51-tool English alignment (`74 / 74` unit tests).

---

### `v0.2.6` Trust, Evidence & Community Hardening (Post-Release `main`)
- **Verifiable Evidence & Docs (`docs/quickstart/`, `docs/evidence/`, `docs/device-matrix/`, `docs/known-limitations/`)**:
  - Live signed-release hardware measurements on `Xiaomi M2012K11AC` (`Android 13 / SDK 33`): awake cold start **`265 ms`**, rendered **`TOTAL PSS: 88,915 KB`** (`~86.8 MB`), `apksigner verify` v2 (`RSA 4096-bit`) verified.
  - Added Gradle `JaCoCo 0.8.12` `:app:jacocoUnitTestReport` + Google Maven Central mirror in `settings.gradle.kts` (`15.56%` overall debug bytecode line coverage across `37,144` lines; `com.dra.app.ui` `80.7%`, `data.local` `44.1%`, `harness` `30.3%`).
- **Security & Community Infra**: Added [SECURITY.md](../SECURITY.md), [CODE_OF_CONDUCT.md](../CODE_OF_CONDUCT.md), [SUPPORT.md](../SUPPORT.md), `.github/ISSUE_TEMPLATE/device_compatibility.yml` & `performance_issue.yml`, updated [CONTRIBUTING.md](../CONTRIBUTING.md), tightened bilingual `README` above-the-fold positioning (*"Drawork is a local-first AI workspace for Android..."*), enabled GitHub **Discussions** (`#11`), and seeded **10** public Roadmap & Good-First-Issue issues (`#1`–`#10`).

## 2. Active Next Backlog

1. Modularize medium-large UI/loop files (`MarkdownView.kt`, `ComposerBar.kt`, `SkillMarketMcp.kt`, `AgentLoop.kt`, `ModelsScreen.kt`) toward `<= 800` lines per file.
2. Add on-device `androidTest` instrumentation coverage for `KernelTaskStore`, `SandboxPolicy`, `AppUpdateEngine`, and `SkillSdkEngine` UI flows.
3. Expand CI emulator smoke matrix across Android 10–17 (`arm64-v8a` / `x86_64`) and dependency CVE checks.

---

## 3. Release Verification Checklist (Mandatory Before Tagging)

- [x] `scripts/verify-binaries.ps1` / exact-set provenance check (`140 / 140` binaries).
- [x] `scripts/check-docs-consistency.ps1` (version `0.3.5`, lockfile, `140` binaries, `Apache-2.0` + `LICENSE-NO-CLAUDE`, zero Claude drift).
- [x] `:app:testLiteDebugUnitTest` (`159 / 159` green), `:app:jacocoVerifyThresholds` (`harness 61.20% >= 60%`, `data/local 72.40% >= 65%`), and `:app:lintLiteDebug` (`0` errors, `abortOnError = true`).
- [x] On-device verification on `Xiaomi M2012K11AC` (`83d7db0d`): `DraworkSmokeAndroidTest` **`5 / 5`** (`3.32s`, `20/20` benchmarks `94ms`), warm `dsh --profile sdk` (`1.05s`), `codex app-server` (`395ms` handshake + streaming), and `agy 1.6.0 --mode accept-edits` (zero `EPERM` warning).
- [x] Version synced across `build.gradle.kts`, `AppUpdateEngine`, `README.md`, `README_ZH.md`, `CHANGELOG.md`, `CHANGELOG_ZH.md`, `docs/evidence/`, `docs/device-matrix/`, `docs/quickstart/`, `docs/known-limitations/`, and `PROGRESS.md`.
- [x] Push `origin/main` and publish signed `v0.3.5` via `.github/workflows/release-apk.yml`, keeping GitHub Releases & local `releases/` aligned to latest 3 signed releases (`v0.3.5`, `v0.3.4`, `v0.3.3`).
