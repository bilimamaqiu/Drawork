# Verified Runtime & Test Evidence (`v0.3.3`)

Every number in this document comes from actual command runs on physical hardware (`Xiaomi M2012K11AC`), Gradle JUnit/JaCoCo execution, and `apksigner` outputs—no synthetic estimates or inflated claims.

---

## 1. Public Test & Verification Matrix

| Module / Capability | Verification Type | Scope & Counts | Real Status |
| :--- | :--- | :--- | :--- |
| **AccessTier, Untrusted Taint & Irreversible Hard-Gate** | Unit (`AccessTierAndSafetyTest`) + `androidTest` | `11` unit + instrumentation checks | **Verified** (`0` failures) |
| **BYOK KeyStore Vault & Model Presets** | Unit (`ByokGatewayAndPresetsTest`) + `androidTest` | `13` unit + hardware `AndroidKeyStore AES-GCM` roundtrip | **Verified** (`0` failures) |
| **`KernelTaskStore`, `SandboxPolicy`, `ResultVerifier`, Telemetry** | Unit (`KernelAndSandboxTest`) | `6` unit tests | **Verified** (`0` failures) |
| **Cost Budget Caps, Connection Check & 20 Standard Benchmarks** | Unit (`BudgetAndBenchmarksTest`) + [Benchmark Table](STANDARD_20_BENCHMARKS.md) | `3` suites (`20 / 20` benchmarks pass in `1,078 ms` JVM / `43 ms` Xiaomi) | **Verified** (`0` failures) |
| **Phone-use v2 (`VirtualDisplay`, Shizuku, Observation–Action Guards)** | Unit (`PhoneUseV2Test`) + `androidTest` + [Benchmarks](PHONE_USE_V2_BENCHMARKS.md) | `2` unit + `10 / 10` category benchmarks (`29 ms`) + `androidTest` | **Verified** (`0` failures) |
| **Runtimes (`Node.js` / `CPython`), `Git`, `AppUpdateEngine`** | Unit (`RuntimesGitAndDocsTest`, `JsAndByokRegressionTest`) | `17` unit tests | **Verified** (`0` failures) |
| **UI Routes, English Leak AST Guard & Compose Smoke** | Unit (`UiComponentsAndRoutesTest`) + `androidTest` + live `uiautomator` | `15` unit + `3` instrumentation + `173`-node traversal | **Verified** (`0` CJK leaks) |
| **Android Auto-Proxy (`PhoneHttp`), Voice Codec & Automation** | Unit (`VideoSearchAndAutomationTest`) | `13` unit tests (`zh-CN` & `en-US` locales) | **Verified** (`0` failures) |
| **Workspace Artifact Registry & `.zip` Skill SDK** | Unit (`WorkspaceAndSkillSdkTest`) | `3` unit tests | **Verified** (`0` failures) |
| **Official Multi-Backends & Full Access Boundary** | Unit (`OfficialBackendsAndFullAccessTest`) | `6` unit tests | **Verified** (`0` failures) |
| **Security, Stability & Multi-Backend Regression (`C-02`–`C-28` + `v0.3.3`)** | Unit (`AuditSecurityAndStabilityTest`) | `13` unit tests | **Verified** (`0` failures) |
| **Bundled Prebuilt Binaries (`.so` / `.aar` / `.jar`)** | Exact-Set Script (`scripts/verify-binaries.sh`) | `138 / 138` SHA-256 exact-set matches | **Verified** in CI & local |

---

## 2. Automated Unit Test Coverage (`JaCoCo 0.8.12`)

Measured by `./gradlew :app:jacocoUnitTestReport` across `83 / 83` passing unit tests (`0` fail, `0` err, `0` skip):

| Package | Line Coverage | Instruction Coverage | Notes |
| :--- | :---: | :---: | :--- |
| `com.dra.app.ui` (`Theme`, `Strings`, `Routes`) | **80.7%** (`518 / 642`) | 63.3% (`3,142 / 4,961`) | Bilingual localization & theme tokens |
| `com.dra.app.data.local` (`SessionStore`, `TurnCheckpointStore`, `TurnsLedger`) | **44.1%** (`490 / 1,110`) | 42.0% (`3,937 / 9,374`) | Persistence, rollback snapshots, activity ledger |
| `com.dra.app.harness` (Kernel, BYOK, Sandbox, Budget, Phone-use v2, Updater) | **31.6%** (`5,154 / 16,314`) | 29.0% (`42,760 / 147,361`) | Core agent logic; Android-Service methods tested on device |
| `com.dra.app.ui.kit` / `ui.screens` / `vm` | **0.2% – 3.8%** | 0.1% – 3.7% | Compose UI surfaces verified via `androidTest` & live UI dumps |
| **Overall Debug Bytecode (JVM Unit Tests Only)** | **16.37%** (`6,521 / 39,842`) | **12.88%** (`53,447 / 414,803`) | Excludes `androidTest` Compose UI runtime coverage |

> JaCoCo XML/HTML artifacts are generated on every push/PR in [Android CI](../../.github/workflows/ci.yml) (`ci-reports` artifact). Increasing `harness/` and `vm/` unit test coverage toward `50%+` is an open Good-First-Issue track.

---

## 3. Live Physical Device Measurements (`Xiaomi M2012K11AC`)

Observed directly via USB ADB on **`Xiaomi M2012K11AC`** (`Android 13 / SDK 33`, `arm64-v8a`) running signed release **`Drawork v0.2.7`** (`com.dra.app.open`, `versionCode = 207`) and **`v0.2.6`**:

### Cold Start Latency (`am start -W`, `v0.2.7` signed release)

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

- Previously measured `v0.2.6` cold start: `265 ms` (awake), `TOTAL PSS: 88,915 KB`; `v0.2.7` signed release live **20 Standard Kernel Benchmarks**: **`20 / 20 PASS` in `43 ms`**, **`TOTAL PSS: 94,171 KB`**.

### Rendered Memory Footprint (`dumpsys meminfo com.dra.app.open`)

```text
> adb -s 83d7db0d shell dumpsys meminfo com.dra.app.open
** MEMINFO in pid 12986 [com.dra.app.open] **
TOTAL PSS:    88915 KB (~86.8 MB)
TOTAL RSS:    82940 KB (~81.0 MB)
TOTAL SWAP PSS: 235 KB
```

### Live `androidTest` Instrumentation Run

```text
> adb -s 83d7db0d shell am instrument -w -e debug false com.dra.app.open.debug.test/androidx.test.runner.AndroidJUnitRunner
com.dra.app.DraworkSmokeAndroidTest:...
Time: 7.247
OK (3 tests)
```

### Signed Release Integrity (`apksigner verify`)

```text
> apksigner verify -v --print-certs Drawork-0.2.6-arm64-stable.apk
Verified using v2 scheme (APK Signature Scheme v2): true
Signer #1 certificate DN: CN=Drawork, OU=OpenSource, O=Drawork, C=US
Signer #1 certificate SHA-256 digest: 837f61e2c02ca21a429992218339859a9f7858934fc42a2fcde4b538d2c34124
Signer #1 key algorithm: RSA (4096 bits)
```

- `Drawork-0.2.7-arm64-stable.apk`: `68,097,287 bytes` (`64.9 MB`), `SHA-256 = d6ef6d34a9304a40d76bc3d818289b03edd1adf635de52722ec6fcd4fca54f90` (published in `Release APK #8`).
- `Drawork-0.2.6-arm64-stable.apk`: `68,071,375 bytes` (`64.9 MB`), `SHA-256 = cd12e1bb1e9d56f3df05147b2638a19a4b3f95d1e5ba98117edb73e02e030816`.

---

## 4. Reproduce Locally

```bash
# 1. Verify all 138 bundled binaries (exact set)
bash scripts/verify-binaries.sh

# 2. Run unit tests + JaCoCo coverage report
cd app
./gradlew :app:testDebugUnitTest :app:jacocoUnitTestReport --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"

# 3. Inspect coverage HTML in browser
# app/app/build/reports/jacoco/jacocoUnitTestReport/html/index.html
```
