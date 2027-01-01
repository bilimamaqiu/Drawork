# Verified Runtime & Test Evidence (`v1.5.0` pre-release on `feat/v1.5.0`)

Every number in this document comes from actual command runs, Gradle JUnit/JaCoCo/Lint execution, `apksigner` outputs, and previously recorded physical hardware runs (`Xiaomi M2012K11AC`, `OnePlus 15`)—no synthetic estimates or inflated claims.

> **Device note for `v1.5.0` (`feat/v1.5.0`)**: Signed `app-lite-arm64-v8a-release.apk` (`66.6 MB`, `69,850,703` bytes, `D:\DraworkKeys\drawork-open-release.jks`) is built and ready; physical-device overwrite-install (`adb install -r`) on **`OnePlus 15` (`PLK110`, Android 17)** is **pending ADB reconnect** (latest device-verified build remains `v1.4.0`: `372 ms` cold start, `156,583 KB` TOTAL PSS, live `DraworkKernelMcpServer` `tools/call` `drule_rename_self` + Undo). `DraworkSmokeAndroidTest` was **not** re-run on `PLK110` because `androidTest` uses the `.debug` package suffix.

---

## 1. Public Test & Verification Matrix

| Module / Capability | Verification Type | Scope & Counts | Real Status |
| :--- | :--- | :--- | :--- |
| **AccessTier, Untrusted Taint & Irreversible Hard-Gate** | Unit (`AccessTierAndSafetyTest`) + `androidTest` | `11` unit + instrumentation checks | **Verified** (`0` failures) |
| **BYOK KeyStore Vault & Model Presets** | Unit (`ByokGatewayAndPresetsTest`) + `androidTest` | `13` unit + hardware `AndroidKeyStore AES-GCM` roundtrip | **Verified** (`0` failures) |
| **`KernelTaskStore`, `SandboxPolicy`, `ResultVerifier`, Telemetry** | Unit (`KernelAndSandboxTest`) | `6` unit tests | **Verified** (`0` failures) |
| **Cost Budget Caps, Connection Check & 20 Standard Benchmarks** | Unit (`BudgetAndBenchmarksTest`) + `androidTest` + [Benchmark Table](STANDARD_20_BENCHMARKS.md) | `20 / 20` benchmarks pass in `98 ms` on Xiaomi `M2012K11AC` (historical hardware run) | **Verified** (`0` failures) |
| **Phone-use v2 (`VirtualDisplay`, Shizuku, Observation–Action Guards)** | Unit (`PhoneUseV2Test`) + `androidTest` + [Benchmarks](PHONE_USE_V2_BENCHMARKS.md) | `30 / 30` category benchmarks pass on device (historical `androidTest` run) | **Verified** (`0` failures) |
| **Runtimes (`Node.js` / `CPython`), `Git`, `AppUpdateEngine`** | Unit (`RuntimesGitAndDocsTest`, `JsAndByokRegressionTest`) | `17` unit tests | **Verified** (`0` failures) |
| **UI Routes, English Leak AST Guard & Compose Smoke** | Unit (`UiComponentsAndRoutesTest`) + `androidTest` | `15` unit + `5` `androidTest` checks (on-device re-run pending for `v1.3.0`) | **JVM Verified** (`androidTest` pending device) |
| **Android Auto-Proxy (`PhoneHttp`), Voice Codec & Automation** | Unit (`VideoSearchAndAutomationTest`) | `13` unit tests (`zh-CN` & `en-US` locales) | **Verified** (`0` failures) |
| **Workspace Artifact Registry & `.zip` Skill SDK** | Unit (`WorkspaceAndSkillSdkTest`) | `3` unit tests | **Verified** (`0` failures) |
| **Official Multi-Backends (`Codex / DSH / agy`) & Full Access Boundary** | Unit (`OfficialBackendsAndFullAccessTest`, `V034LinuxAndBackendsTest`) | Genuine DSH headless JSONL, usage, error unwrapping, PRoot staging & path mapping | **Verified** (`0` failures) |
| **`v1.3.0`–`v1.5.0` Trust, Sentinel v2, Memory v2, Muse Brain, No-API GitHub, MCP Timeout Fix & Shizuku-Free Phone-use** | Unit (`V130*Test` + `V140MemorySpacesConnectorsTest` + `V150MuseBrainAndShizukuFreeTest` + existing suites) | **`266 / 266`** total unit tests passing across **`34`** suites | **Verified** (`0` failures, `0` skipped) |
| **Android Lint (`:app:lintLiteDebug`)** | Static Analysis (`abortOnError = true`, no baseline) | **`0` errors**, **`389` warnings** (`lint-baseline.xml` removed) | **Verified** local (`v1.5.0`) |
| **Lite Release APK Build (`:app:assembleLiteRelease`)** | Gradle (`arm64-v8a`, R8 minified & signed) | `app-lite-arm64-v8a-release.apk` (`66.6 MB`) built cleanly | **Verified** local (`v1.5.0`; `PLK110` pending ADB) |
| **Bundled Prebuilt Binaries (`.so` / `.aar` / `.jar`)** | Exact-Set Script (`scripts/verify-binaries.ps1` / `.sh`) | **`140 / 140`** SHA-256 exact-set matches | **Verified** local (`v1.5.0`) |
| **Docs / Lockfile / License / NO-CLAUDE Consistency Gate** | Script (`scripts/check-docs-consistency.ps1` / `.sh`) | Version `1.5.0`, lockfile, `140` binaries, license & zero Claude drift | **Verified** local (`v1.5.0`) |

---

## 2. Enforced Automated Unit Test Coverage (`JaCoCo 0.8.12`)

Measured and enforced by `./gradlew :app:testLiteDebugUnitTest :app:jacocoVerifyThresholds :app:lintLiteDebug` across **`266 / 266`** passing unit tests in **`34`** suites (`0` fail, `0` err, `0` skip):

| Package | Line Coverage | Enforced CI Gate | Notes |
| :--- | :---: | :---: | :--- |
| `com.dra.app.harness` (Kernel, PRoot, Warm Backend Pool, Official Backends, BYOK, Sandbox, MCP, Drule v2 / Muse Brain, No-API GitHub, Shizuku-Free Phone-use, Custom Connectors, Budget, Updater) | **`60.04%`** (`19,343 / 32,215`) | **`>= 60%` PASS** | Fail-closed CI threshold enforced on `push main`, PR, and manual dispatch in [ci.yml](../../.github/workflows/ci.yml) |
| `com.dra.app.data.local` (`SessionStore`, `TurnCheckpointStore`, `TurnsLedger`) | **`70.55%`** (`987 / 1,399`) | **`>= 65%` PASS** | Auto-rebuild, optional AES-256-GCM encryption migration, split checkpoints, full wipe cleanup |
| `com.dra.app.ui` (`Theme`, `Strings`, `Routes`) | **`58.33%`** (`350 / 600`) | — | Bilingual localization & `MaterialTheme` tokens |
| `com.dra.app.ui.kit` / `ui.screens` / `vm` | Compose UI | On-device `androidTest` | `v1.5.0` live screenshot & device verification pending ADB reconnect |

> JaCoCo XML/HTML artifacts and `:app:jacocoVerifyThresholds` now run on `push main`, PRs, and manual dispatches in [Android CI](../../.github/workflows/ci.yml) (`permissions: contents: read`, `persist-credentials: false`).

---

## 3. Live Physical Device Measurements (`Xiaomi M2012K11AC`)

Observed directly via USB ADB on **`Xiaomi M2012K11AC`** (`Android 13 / SDK 33`, `arm64-v8a`):

### Live `androidTest` Instrumentation Run (`v0.3.5`, `5 / 5` Passing)

```text
> adb -s 83d7db0d shell am instrument -w -e class com.dra.app.DraworkSmokeAndroidTest com.dra.app.open.debug.test/androidx.test.runner.AndroidJUnitRunner
com.dra.app.DraworkSmokeAndroidTest:.INSTRUMENTATION_STATUS: BENCHMARK_SUMMARY=20/20 (94ms)
INSTRUMENTATION_STATUS_CODE: 0
....

Time: 3.322

OK (5 tests)
```

- Covers: cold launch + bilingual Settings switch (`中文 <-> English`), `20 / 20` Standard Kernel Benchmarks (`94 ms`), `30 / 30` Phone-use v2 Benchmarks, hardware `AndroidKeyStore` AES-GCM roundtrip, and `AccessTier` irreversible/taint hard-gates.
- Live `v0.3.5` hardware checks also verified: persistent warm `dsh --profile sdk` (`1.05s` warm end-to-end turn vs `8.7–10.1s` cold `headless`), `codex app-server` `395ms` handshake + token streaming, and `agy 1.6.0 --mode accept-edits` eliminating Android `EPERM` user-namespace warnings.

### Cold Start Latency & Memory Baseline (`v0.2.7` Signed Release)

```text
> adb -s 83d7db0d shell am force-stop com.dra.app.open
> adb -s 83d7db0d shell am start -W -n com.dra.app.open/com.dra.app.MainActivity
Starting: Intent { cmp=com.dra.app.open/com.dra.app.MainActivity }
Status: ok
LaunchState: COLD
Activity: com.dra.app.open/com.dra.app.MainActivity
TotalTime: 292
WaitTime: 295
Complete
```

- Signed release baseline: `292 ms` cold start (`265 ms` on `v0.2.6`), `TOTAL PSS: 94,171 KB` (~`92.0 MB`; `88,915 KB` on `v0.2.6`).

### Signed Release Integrity (`apksigner verify`)

```text
> apksigner verify -v --print-certs Drawork-0.3.x-lite-arm64-stable.apk
Verified using v2 scheme (APK Signature Scheme v2): true
Signer #1 certificate DN: CN=Drawork, OU=OpenSource, O=Drawork, C=US
Signer #1 certificate SHA-256 digest: 837f61e2c02ca21a429992218339859a9f7858934fc42a2fcde4b538d2c34124
Signer #1 key algorithm: RSA (4096 bits)
```

---

## 4. Reproduce Locally

```bash
# 1. Verify all 140 bundled binaries (exact set) & docs/license consistency gate
bash scripts/verify-binaries.sh
bash scripts/check-docs-consistency.sh

# 2. Run unit tests + enforced JaCoCo thresholds + zero-error Lint
cd app
./gradlew :app:testLiteDebugUnitTest :app:jacocoVerifyThresholds :app:lintLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"

# 3. Inspect coverage HTML in browser
# app/app/build/reports/jacoco/jacocoUnitTestReport/html/index.html
```
