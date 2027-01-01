# Verified Device & Android Matrix (`v1.5.0` pre-release · latest release `v1.4.0`)

Drawork (`minSdk = 26`, `targetSdk = 35`) explicitly separates **hardware-verified**, **partially verified**, and **theoretical baseline** device tiers—no vague blanket claims.

## 1. Compatibility Legend

| Badge | Meaning |
| :--- | :--- |
| **Verified** | Physically installed and executed by maintainers with measured ADB / instrumentation / UI traversal logs |
| **Partial Verified** | Executed end-to-end manually on device; full CI instrumentation suite pending |
| **Theoretical Baseline** | Meets `API 26+` (`arm64-v8a` / `x86_64`) ABI + NDK requirements (`not yet physically benchmarked in CI`) |

## 2. Device Matrix

| Device / Environment | Android / API | ABI | Verification Status | Measured Notes & Links |
| :--- | :--- | :--- | :--- | :--- |
| **`Xiaomi M2012K11AC`** (Snapdragon 870, 8 GB) | Android 13 (`SDK 33`) | `arm64-v8a` | **Verified (`v1.0.2`; `v1.4.0` pending ADB)** | Historical `v1.0.2` verified on hardware. `v1.4.0` (`feat/v1.4.0`) passed JVM/JaCoCo/Lint/debug APK build; physical-device re-run pending connected ADB device. See [Evidence](../evidence/README.md). |
| **`OnePlus 15` (`PLK110`)** | Android 17 (`SDK 37`) | `arm64-v8a` | **Verified (`v1.4.0`; `v1.5.0` pending ADB)** | Lossless `adb install -r` upgrade from `v1.2.0` → `v1.4.0`: **`372 ms`** cold launch, **`156,583 KB`** PSS, live `DraworkKernelMcpServer` `tools/call` (`drule_rename_self` + Undo), Atelier/Settings/Group Chat screenshots inspected, zero crashes/ANRs. `v1.5.0` signed Lite release built (`66.6 MB`); overwrite-install re-test pending ADB reconnect. |
| **Android Emulator / WSA** (`x86_64`) | Android 10–15 | `x86_64` | **Debug Build Verified (`v1.4.0`)** | `app-lite-x86_64-debug.apk` built cleanly on `feat/v1.4.0` with `140` exact-set binaries; automated emulator UI matrix planned on Roadmap. |
| **Other Android 8.0–15 Devices** | Android 8.0–15 (`API 26+`, `targetSdk 35`) | `arm64-v8a` / `x86_64` | **Theoretical Baseline** | Compatible across Android 8.0–15 via `Lite` (`arm64` / `x86_64` / `universal`) & `Full` (`arm64-v8a` offline 3-backend CLI) editions; `32-bit armeabi-v7a` is **not** supported due to embedded 64-bit CPython 3.13 + Node.js 26 + PRoot runtimes. |

## 3. Submit Your Device Report

Tested Drawork on Pixel, Samsung OneUI, NothingOS, Honor MagicOS, Vivo OriginOS, or Android 8–15? Submit a [Device Compatibility Issue](https://github.com/bilimamaqiu/Drawork/issues/new?template=device_compatibility.yml) with your startup timing and runtime check results!
