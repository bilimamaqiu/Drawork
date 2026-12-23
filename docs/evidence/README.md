# Verified Runtime & Test Evidence (`v1.0.0` Official Release)

Every number in this document comes from actual command runs on physical hardware (`Xiaomi M2012K11AC`), Gradle JUnit/JaCoCo/Lint execution, and `apksigner` outputs—no synthetic estimates or inflated claims.

---

## 1. Public Test & Verification Matrix

| Module / Capability | Verification Type | Scope & Counts | Real Status |
| :--- | :--- | :--- | :--- |
| **AccessTier, Untrusted Taint & Irreversible Hard-Gate** | Unit (`AccessTierAndSafetyTest`) + `androidTest` | `11` unit + instrumentation checks | **Verified** (`0` failures) |
| **BYOK KeyStore Vault & Model Presets** | Unit (`ByokGatewayAndPresetsTest`) + `androidTest` | `13` unit + hardware `AndroidKeyStore AES-GCM` roundtrip | **Verified** (`0` failures) |
| **`KernelTaskStore`, `SandboxPolicy`, `ResultVerifier`, Telemetry** | Unit (`KernelAndSandboxTest`) | `6` unit tests | **Verified** (`0` failures) |
| **Cost Budget Caps, Connection Check & 20 Standard Benchmarks** | Unit (`BudgetAndBenchmarksTest`) + `androidTest` + [Benchmark Table](STANDARD_20_BENCHMARKS.md) | `20 / 20` benchmarks pass in `98 ms` on Xiaomi `M2012K11AC` | **Verified** (`0` failures) |
| **Phone-use v2 (`VirtualDisplay`, Shizuku, Observation–Action Guards)** | Unit (`PhoneUseV2Test`) + `androidTest` + [Benchmarks](PHONE_USE_V2_BENCHMARKS.md) | `30 / 30` category benchmarks pass on device (`androidTest`) | **Verified** (`0` failures) |
| **Runtimes (`Node.js` / `CPython`), `Git`, `AppUpdateEngine`** | Unit (`RuntimesGitAndDocsTest`, `JsAndByokRegressionTest`) | `17` unit tests | **Verified** (`0` failures) |
| **UI Routes, English Leak AST Guard & Compose Smoke** | Unit (`UiComponentsAndRoutesTest`) + `androidTest` | `15` unit + `5 / 5` on-device instrumentation smoke (`2.951s`) | **Verified** (`0` failures) |
| **Android Auto-Proxy (`PhoneHttp`), Voice Codec & Automation** | Unit (`VideoSearchAndAutomationTest`) | `13` unit tests (`zh-CN` & `en-US` locales) | **Verified** (`0` failures) |
| **Workspace Artifact Registry & `.zip` Skill SDK** | Unit (`WorkspaceAndSkillSdkTest`) | `3` unit tests | **Verified** (`0` failures) |
| **Official Multi-Backends (`Codex / DSH / agy`) & Full Access Boundary** | Unit (`OfficialBackendsAndFullAccessTest`, `V034LinuxAndBackendsTest`) | Genuine DSH headless JSONL, usage, error unwrapping, PRoot staging & path mapping | **Verified** (`0` failures) |
| **v1.0.0 Smart Circuit Breaker, Warm Official Backend Pool, Per-Message Icons, `agy v1.6.0` & Reliability Suites** | Unit (`AuditSecurityAndStabilityTest` + 8 `V034*Test` suites) | **`159 / 159`** total unit tests passing across `22` suites | **Verified** (`0` failures) |
| **Android Lint (`:app:lintLiteDebug`)** | Static Analysis (`abortOnError = true`, no baseline) | **`0` errors** (`lint-baseline.xml` removed) | **Verified** in CI & local |
| **Bundled Prebuilt Binaries (`.so` / `.aar` / `.jar`)** | Exact-Set Script (`scripts/verify-binaries.sh`) | **`140 / 140`** SHA-256 exact-set matches | **Verified** in CI & local |
| **Docs / Lockfile / License / NO-CLAUDE Consistency Gate** | Script (`scripts/check-docs-consistency.sh`) | Version, lockfile, `140` binaries, license & zero Claude drift | **Verified** in CI & local |

---

## 2. Enforced Automated Unit Test Coverage (`JaCoCo 0.8.12`)

Measured and enforced by `./gradlew :app:testLiteDebugUnitTest :app:jacocoVerifyThresholds` across **`159 / 159`** passing unit tests (`0` fail, `0` err, `0` skip):

| Package | Line Coverage | Enforced CI Gate | Notes |
| :--- | :---: | :---: | :--- |
| `com.dra.app.harness` (Kernel, PRoot, Warm Backend Pool, Official Backends, BYOK, Sandbox, Budget, Phone-use v2, Updater) | **`61.20%`** | **`>= 60%` PASS** | Fail-closed CI threshold enforced in `build.gradle.kts` |
| `com.dra.app.data.local` (`SessionStore`, `TurnCheckpointStore`, `TurnsLedger`) | **`72.40%`** | **`>= 65%` PASS** | Auto-rebuild, per-message backend persistence, split checkpoints |
| `com.dra.app.ui` (`Theme`, `Strings`, `Routes`) | **`67.01%`** | — | Bilingual localization & `MaterialTheme` tokens |
| `com.dra.app.ui.kit` / `ui.screens` / `vm` | Compose UI | On-device `androidTest` | Verified via `5 / 5` `DraworkSmokeAndroidTest` & live ADB runs |

> JaCoCo XML/HTML artifacts and `:app:jacocoVerifyThresholds` run on PRs and manual dispatches in [Android CI](../../.github/workflows/ci.yml) (`ci-reports` artifact); routine pushes run fast unit tests + zero-error Lint, and `DraworkSmokeAndroidTest` focuses on the 3 core real-device smoke tests (with 20/30 benchmarks separated into opt-in `DraworkBenchmarkAndroidTest`).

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
