# Dependency Inventory & Upgrade Governance

Drawork targets reproducible, stable production dependencies—zero `alpha` / `beta` libraries are shipped in release APKs.

## Upgrade Cadence
- **Monthly dependency & security review**: First week of each month (patch & minor upgrades audited against CI unit tests + `lintDebug`).
- **Pre-alpha/unstable ban**: Gradle build dependencies must use stable tags; `androidx.security:security-crypto:1.1.0-alpha06` was removed in `v0.2.2` and replaced with native `AndroidKeyStore (AES-256-GCM)` in [ByokStore.kt](app/app/src/main/java/com/dra/app/harness/ByokStore.kt) / [ModelCapabilities.kt](app/app/src/main/java/com/dra/app/harness/ModelCapabilities.kt).
- **Prebuilt native artifact policy**: All prebuilt `.so` / `.aar` / `.jar` files must be recorded with exact SHA-256 checksums in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md).

## Gradle Dependencies (`app/app/build.gradle.kts`)

| Artifact | Current Version | Stability | Role |
| :--- | :--- | :--- | :--- |
| `com.android.tools:desugar_jdk_libs_nio` | `2.1.5` | Stable | Java 17 / NIO desugaring on Android 8.0+ |
| `androidx.compose:compose-bom` | `2024.12.01` | Stable | Compose UI, Foundation, Material 3 |
| `androidx.activity:activity-compose` | `1.9.3` | Stable | Activity Compose host & Edge-to-Edge |
| `androidx.lifecycle:lifecycle-runtime-ktx` / `viewmodel-compose` | `2.8.7` | Stable | Lifecycle awareness |
| `androidx.navigation:navigation-compose` | `2.8.3` | Stable | Compose routing helpers |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.9.0` | Stable | Async scheduling & multi-model parallel lanes |
| `androidx.documentfile:documentfile` | `1.0.1` | Stable | Scoped SAF folder I/O |
| `androidx.core:core-ktx` | `1.13.1` | Stable | Compat APIs & notifications |
| `androidx.work:work-runtime-ktx` | `2.9.1` | Stable | Scheduled background briefs & web watch |
| `org.eclipse.jgit:org.eclipse.jgit` | `5.13.5.202508271544-r` | Stable | Per-session workspace Git engine |
| `com.caoccao.javet:javet-node-android` | `6.0.2` | Stable | Embedded Node.js v26 + V8 runtime |
| `libs/sherpa-onnx-2.0.3.aar` | `2.0.3` | Stable | Offline SenseVoice ASR & MeloTTS inference |
| `androidx.camera:camera-{camera2,lifecycle,view}` | `1.4.1` | Stable | Camera capture & scanner (16KB page-aligned) |
| `org.tukaani:xz` | `1.10` | Stable | Pure-JVM `.tar.xz` decompression for Debian ARM64 rootfs |
| `com.google.mlkit:barcode-scanning` | `17.3.0` | Stable | Offline QR / barcode parsing |
| `dev.rikka.shizuku:api` & `provider` | `13.1.5` | Stable | Optional Shizuku UID-shell IPC for Tier 2 VirtualDisplay phone-use |
| `junit:junit` (`testImplementation`) | `4.13.2` | Stable | JVM unit test runner |
| `org.json:json` (`testImplementation`) | `20240303` | Stable | Standard JSON parsing in JVM tests |
| `androidx.compose.ui:ui-test-junit4` & `ui-test-manifest` | `2024.12.01` (BOM) | Stable | On-device Compose UI instrumentation assertions |
| `androidx.test.ext:junit` / `runner` / `rules` | `1.2.1` / `1.6.2` / `1.6.1` | Stable | Physical device & emulator `androidTest` runner |

## API Key Storage Migration (`v0.2.2`)
- **Previous**: `androidx.security:security-crypto:1.1.0-alpha06` (`EncryptedSharedPreferences`)
- **Current**: Platform `AndroidKeyStore` (`AES/GCM/NoPadding`, 256-bit key alias `dra_byok_aes256_v1`) stored in `dra_byok_v2` SharedPreferences with automatic one-time migration from `dra_byok_fallback`. Zero external crypto dependency required.
