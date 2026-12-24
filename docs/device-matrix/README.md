# Verified Device & Android Matrix (`v1.0.1`)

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
| **`Xiaomi M2012K11AC`** (Snapdragon 870, 8 GB) | Android 13 (`SDK 33`) | `arm64-v8a` | **Verified (`v1.0.1`)** | Live `v1.0.1` verified: `agy` `"event":"user"` warm multi-turn fix (#12) + live per-account model sync (`agy models` TSV / Codex `model/list` / DSH `/models`), smart round-aware circuit breaker + graceful wrap-up, persistent warm `dsh --profile sdk` (`1.05s` vs `8.7–10.1s` cold), `codex app-server` (`395ms` handshake + live delta streaming), core `DraworkSmokeAndroidTest` (`3 / 3`). Signed release baseline `292 ms` cold start, `94,171 KB` PSS. See [Evidence](../evidence/README.md). |
| **`OnePlus 15`** | Android 17 | `arm64-v8a` | **Partial Verified** (`v0.2.4`+) | Verified installation, onboarding, local runtime launch & chat session flow manually on physical device. |
| **Android Emulator / WSA** (`x86_64`) | Android 10–15 | `x86_64` | **CI Build Verified (`v1.0.1`)** | `Drawork-1.0.1-lite-x86_64-stable.apk` compiled, signed & verified with `140` exact-set provenance-audited binaries; automated emulator UI matrix planned on Roadmap. |
| **Other Android 8.0–15 Devices** | Android 8.0–15 (`API 26+`, `targetSdk 35`) | `arm64-v8a` / `x86_64` | **Theoretical Baseline** | Compatible across Android 8.0–15 via `Lite` (`arm64` / `x86_64` / `universal`) & `Full` (`arm64-v8a` offline 3-backend CLI) editions; `32-bit armeabi-v7a` is **not** supported due to embedded 64-bit CPython 3.13 + Node.js 26 + PRoot runtimes. |

## 3. Submit Your Device Report

Tested Drawork on Pixel, Samsung OneUI, NothingOS, Honor MagicOS, Vivo OriginOS, or Android 8–15? Submit a [Device Compatibility Issue](https://github.com/bilimamaqiu/Drawork/issues/new?template=device_compatibility.yml) with your startup timing and runtime check results!
