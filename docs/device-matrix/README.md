# Verified Device & Android Matrix (`v0.2.7`)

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
| **`Xiaomi M2012K11AC`** (Snapdragon 870, 8 GB) | Android 13 (`SDK 33`) | `arm64-v8a` | **Verified** (`v0.2.6`) | Signed release cold start `265 ms` (awake) / `303 ms` (post-install); rendered PSS `88,915 KB`; `DraworkSmokeAndroidTest` `3/3` green; `173`-node EN traversal `0` CJK leaks. See [Evidence](../evidence/README.md). |
| **`OnePlus 15`** | Android 17 | `arm64-v8a` | **Partial Verified** (`v0.2.4`+) | Verified installation, onboarding, local runtime launch & chat session flow manually on physical device. |
| **Android Emulator / WSA** (`x86_64`) | Android 10–17 | `x86_64` | **CI Build Verified** | `Drawork-0.2.7-x86_64-stable.apk` target ABI compiled & verified with `134` provenance-audited `.so`/`.aar` binaries; automated emulator UI matrix planned on Roadmap. |
| **Other Android 8.0–17 Devices** | Android 8.0–17 (`API 26+`) | `arm64-v8a` / `x86_64` | **Theoretical Baseline** | Compatible from Android 8.0 (`minSdk = 26`) through Android 17 via dual-ABI splits; `32-bit armeabi-v7a` is **not** supported due to embedded 64-bit CPython 3.13 + Node.js 26 V8 runtimes. |

## 3. Submit Your Device Report

Tested Drawork on Pixel, Samsung OneUI, NothingOS, Honor MagicOS, Vivo OriginOS, or Android 8–17? Submit a [Device Compatibility Issue](https://github.com/bilimamaqiu/Drawork/issues/new?template=device_compatibility.yml) with your startup timing and runtime check results!
