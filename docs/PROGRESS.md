# Drawork Project Progress & Engineering Ledger

> **Git-Persisted State**: This file is intentionally committed to `main` so engineering milestones, verification baselines, and release checklists survive any local workspace or session resets.

- **Current Version**: `0.2.5` (`versionCode = 205`, `applicationId = com.dra.app.open`)
- **Last Updated**: `2026-12-14`
- **Maintained Release Window**: Latest **3** signed releases (`v0.2.5`, `v0.2.4`, `v0.2.3`)

---

## 1. Completed Milestones

### `v0.2.5` (2026-12-14)
- **`KernelTaskStore` & Cold-Boot Recovery (`c42489f`)**: Dual-layer persistent task state machine (`<filesDir>/tasks/`) with `PENDING`, `RUNNING`, `PAUSED`, `WAITING_APPROVAL`, `RETRYING`, `INTERRUPTED`, `FAILED`, `COMPLETED`, `CANCELLED` lifecycle, zero-loss Pause/Resume/Retry/Cancel, and OS-kill auto-recovery.
- **`SandboxPolicy` & `ResultVerifier` (`8a5ea32`)**: 3-tier sandbox (`READ_ONLY`, `WORKSPACE_WRITE`, `FULL_ACCESS`), secret env sanitization (`API_KEY`/`SECRET`/`TOKEN`/`PASSWORD`/`KEYSTORE`), live audit ring log, and deterministic validation of written files, OOXML/PDF exports, and Python/JS tracebacks.
- **GUI Execution Control Center & English Parity (`f99d8ff`)**: Added `ControlCenterWidgets.kt` (`KernelControlBar`, sandbox tier selector, live audit log & task recovery cards) and enforced complete English localization across all `51` tools (`ToolsCatalog.ALL`), marketplace entries, and skill templates.
- **`WorkspaceArtifactEngine` & `app_flow` (`1fcad8e`)**: SHA-256 artifact registry (`<filesDir>/artifacts/`), `[[Task:<id>]]` wikilink cross-links in `MemoryStore`, incremental SAF file indexing, and deterministic multi-step accessibility `app_flow` recipes (`LocalAppScripts.kt`).
- **Declarative Skill SDK (`c80386d`)**: `.zip` / `drawork-skill.json` extension packaging (`SkillSdkEngine.kt`) with custom Python/Node tool bindings (`skill__<id>__<tool>`) gated behind explicit user permission pre-review.
- **Verification Baseline**:
  - `verify-binaries`: `134 / 134` binaries verified against `BINARY_PROVENANCE.md`
  - Unit tests (`:app:testDebugUnitTest`): **`74 / 74` passed** across 8 suites (`AccessTierAndSafetyTest`: 11, `ByokGatewayAndPresetsTest`: 13, `JsAndByokRegressionTest`: 1, `KernelAndSandboxTest`: 5, `RuntimesGitAndDocsTest`: 15, `UiComponentsAndRoutesTest`: 14, `VideoSearchAndAutomationTest`: 12, `WorkspaceAndSkillSdkTest`: 3)
  - Instrumentation build (`:app:assembleDebugAndroidTest`): **Passed**

### Earlier Retained Releases (`v0.2.3` – `v0.2.4`)
- `v0.2.4`: Split remaining 5 `>1,500`-line files into `<= 788`-line modules, replaced all 9 empty catches with `DraLog.w`, added `DraworkSmokeAndroidTest.kt`, added English recorded GIFs/screenshots, redesigned bilingual hero banners (`hero_banner.png` & `hero_banner_zh.png`), fixed `Apache-2.0` `LICENSE`, verified `Xiaomi M2012K11AC (Android 13)` & `OnePlus 15 (Android 17)`.
- `v0.2.3`: Added in-app GitHub Releases updater (`AppUpdateEngine.kt`), automatic `Auto`/`中文`/`English` localization, `docs/ARCHITECTURE.md` / `ARCHITECTURE_ZH.md`, and fixed Node.js `run_js` `allowEval(true)` async execution.

---

## 2. Active Next Backlog

1. Modularize medium-large UI/loop files (`MarkdownView.kt`, `ComposerBar.kt`, `SkillMarketMcp.kt`, `AgentLoop.kt`, `ModelsScreen.kt`) toward `<= 800` lines per file.
2. Add on-device `androidTest` instrumentation coverage for the new `KernelTaskStore`, `SandboxPolicy`, and `SkillSdkEngine` UI flows.
3. Expand CI emulator smoke matrix across Android 10–15 (`arm64-v8a` / `x86_64`) and dependency CVE checks.

---

## 3. Release Verification Checklist (Mandatory Before Tagging)

- [ ] `scripts/verify-binaries.sh` / `.ps1` confirms `134 / 134` binaries.
- [ ] `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebugAndroidTest` pass green.
- [ ] Version synced across `build.gradle.kts`, `Strings.kt` (`version`), `localVersionName`, `README.md`, `README_ZH.md`, `CHANGELOG.md`, `CHANGELOG_ZH.md`, and `ROADMAP.md`.
- [ ] Signed APKs (`arm64-v8a`, `x86_64`, `universal`) + `SHA256SUMS` + `update.json` published via `.github/workflows/release-apk.yml`.
- [ ] Latest **3** releases retained both on GitHub Releases and in `releases/` (`v0.2.5`, `v0.2.4`, `v0.2.3`).
