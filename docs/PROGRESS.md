# Drawork Project Progress & Engineering Ledger

> **Git-Persisted State**: This file is intentionally committed to `main` so engineering milestones, verification baselines, and release checklists survive any local workspace or session resets.

- **Current Version**: `0.2.7` (`versionCode = 207`, `applicationId = com.dra.app.open`)
- **Last Updated**: `2026-12-15`
- **Maintained Release Window**: Latest **3** signed releases (`v0.2.7`, `v0.2.6`, `v0.2.5`)

---

## 1. Completed Milestones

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
- **Security & Community Infra**: Added [SECURITY.md](../SECURITY.md), [CODE_OF_CONDUCT.md](../CODE_OF_CONDUCT.md), [SUPPORT.md](../SUPPORT.md), `.github/ISSUE_TEMPLATE/device_compatibility.yml` & `performance_issue.yml`, updated [CONTRIBUTING.md](../CONTRIBUTING.md), tightened bilingual `README` above-the-fold positioning (*"Drawork is a local-first AI workspace for Android..."* by Darwork), enabled GitHub **Discussions** (`#11`), and seeded **10** public Roadmap & Good-First-Issue issues (`#1`–`#10`).

## 2. Active Next Backlog

1. Modularize medium-large UI/loop files (`MarkdownView.kt`, `ComposerBar.kt`, `SkillMarketMcp.kt`, `AgentLoop.kt`, `ModelsScreen.kt`) toward `<= 800` lines per file.
2. Add on-device `androidTest` instrumentation coverage for `KernelTaskStore`, `SandboxPolicy`, `AppUpdateEngine`, and `SkillSdkEngine` UI flows.
3. Expand CI emulator smoke matrix across Android 10–17 (`arm64-v8a` / `x86_64`) and dependency CVE checks.

---

## 3. Release Verification Checklist (Mandatory Before Tagging)

- [x] `scripts/verify-binaries.ps1` confirms `134 / 134` binaries.
- [x] `:app:testDebugUnitTest` (`78 / 78` green across all 8 suites on both `zh-CN` & `en-US` locales), CI `:app:lintDebug`, `:app:assembleDebugAndroidTest`, and live `DraworkSmokeAndroidTest` (`3 / 3`) passed.
- [x] Version synced across `build.gradle.kts`, `Strings.kt`, `localVersionName`, `AppUpdateEngine`, and ALL `.md` files (`README.md`, `README_ZH.md`, `CHANGELOG.md`, `CHANGELOG_ZH.md`, `ROADMAP.md`, `PROGRESS.md`) audited via `Select-String`.
- [x] Signed APKs (`arm64-v8a` `64.9 MB` `sha256:d6ef6d34...`, `x86_64` `67.7 MB`, `universal` `153 MB`) + `SHA256SUMS` + `update.json` published via `.github/workflows/release-apk.yml` (`#8`, `v0.2.7`).
- [x] Latest **3** releases retained both on GitHub Releases and in `releases/` (`v0.2.7`, `v0.2.6`, `v0.2.5`; `v0.2.4` pruned).
