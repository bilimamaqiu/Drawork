# Verified Device & Android Matrix (`v0.3.3`)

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
| **`Xiaomi M2012K11AC`** (Snapdragon 870, 8 GB) | Android 13 (`SDK 33`) | `arm64-v8a` | **Verified (`v0.3.3`)** | Live `v0.3.3` on-device verified: isolated Debian 12 + DeepSeek DSH sign-in & `deepseek-flash` replies, `backends_state.json` `0600` boot auto-scrub, monochrome status icon, zero crashes; signed release baseline `292 ms` cold start (`265 ms` on `v0.2.6`), `94,171 KB` PSS; `DraworkSmokeAndroidTest` `3/3` green. See [Evidence](../evidence/README.md). |
| **`OnePlus 15`** | Android 17 | `arm64-v8a` | **Partial Verified** (`v0.2.4`+) | Verified installation, onboarding, local runtime launch & chat session flow manually on physical device. |
| **Android Emulator / WSA** (`x86_64`) | Android 10–17 | `x86_64` | **CI Build Verified (`v0.3.3`)** | `Drawork-0.3.3-lite-x86_64-stable.apk` (`71.3 MB`) compiled, signed & verified with `138` exact-set provenance-audited binaries; automated emulator UI matrix planned on Roadmap. |
| **Other Android 8.0–17 Devices** | Android 8.0–17 (`API 26+`) | `arm64-v8a` / `x86_64` | **Theoretical Baseline** | Compatible from Android 8.0 (`minSdk = 26`) through Android 17 via `Lite` (`arm64` / `x86_64` / `universal`) & `Full` (`arm64-v8a` offline 4-backend) editions; `32-bit armeabi-v7a` is **not** supported due to embedded 64-bit CPython 3.13 + Node.js 26 + PRoot runtimes. |

## 3. Submit Your Device Report

Tested Drawork on Pixel, Samsung OneUI, NothingOS, Honor MagicOS, Vivo OriginOS, or Android 8–17? Submit a [Device Compatibility Issue](https://github.com/bilimamaqiu/Drawork/issues/new?template=device_compatibility.yml) with your startup timing and runtime check results!
