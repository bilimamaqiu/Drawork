# Known Limitations & OEM Caveats (`v1.0.3`)

Transparency matters more than hype. Below are the known technical constraints of running an autonomous AI kernel and isolated official CLI backends locally inside Android:

## 1. Architecture, Edition & Runtime Limits

- **64-bit Hardware Only (`arm64-v8a` / `x86_64`)**: Legacy 32-bit `armeabi-v7a` / `x86` phones are **unsupported** (and 32-bit JNI slices are explicitly excluded from universal APKs in `v1.0.3` to reduce size by ~17.9 MB) because embedded `CPython 3.13.9`, `Node.js 26.10.0` (Javet V8), and the `arm64` PRoot Debian 12 container run exclusively on 64-bit ABIs.
- **Android 15/16 16KB ELF Page Alignment Status**: `libimage_processing_util_jni.so` is 16KB-aligned via CameraX `1.4.1` (`v1.0.3`), alongside `sherpa-onnx` and `javet-node-android`. The two legacy prebuilt CPython bridge libraries (`libdraworkpy.so` and bundled `libc++_shared.so`) remain 4KB-aligned because their native C sources are outside this repository; rebuilding them with Android NDK r27+ (`-Wl,-z,max-page-size=16384`) is tracked for a future runtime refresh.
- **`Full` Offline Edition is `arm64-v8a` Only**: `Drawork-1.0.3-full-arm64-stable.apk` pre-bundles Debian 12 ARM64 + Node `v26.15.0` + 3 official backends (`Codex` + `codex-code-mode-host` + `rg`, `DSH`, `agy`) for physical 64-bit phones. `x86_64` emulators use the `Lite` build.
- **No Built-In Cloud Credits & License Scope**: Pure BYOK & official-client architecture — supply your own API key (live-verified online before saving), sign into your own official `Codex` / `DSH` / `agy` account, or connect a local LAN endpoint (e.g., Ollama). Distributed under `Apache-2.0` (`LICENSE`) together with `LICENSE-NO-CLAUDE` & `NOTICE` (`Apache-2.0-NC-1.0`).
- **PRoot Userspace Separation (Not a VM Hypervisor)**: PRoot runs inside the unprivileged Android app UID to separate Linux filesystems/homes (`/var/drawork/backends/{codex,dsh,agy}`, with host `/Download` unbound); it is not a kernel-level VM hypervisor.
- **Native Binary Wheels (`pylibs/`)**: Pure-Python wheels (e.g., `openpyxl`) install cleanly on device; C-extension packages requiring full native compiler toolchains (`gcc`/`rustc`) cannot compile inside the app sandbox unless pre-built for Android `aarch64`.

## 2. Android OS & OEM Background Restrictions

- **Aggressive Background Process Kills (MIUI / HyperOS / ColorOS / OriginOS)**: Vendors may kill background processes during long multi-step turns when the screen locks. Drawork persists rounds atomically in `KernelTaskStore` (`<filesDir>/tasks/`), auto-rebuilds `SessionStore` if `index.json` is lost, and isolates background notices per `sessionId` in `LocalRunService`, though exempting Drawork from OEM battery throttling improves continuous background runs.
- **MIUI / HyperOS USB Debugging Install Restrictions**: `adb install` requires enabling **Developer Options → Install via USB** manually on Xiaomi devices, otherwise Android rejects ADB pushes with `INSTALL_FAILED_USER_RESTRICTED`.

## 3. Permissions & UI Automation

- **Accessibility & Shizuku Tiers**: **42** Intent/DeepLink shortcuts and the Floating Mini-Browser (`stealth_web` with origin allowlist) work with zero extra permissions; deeper screen reading (`DraAccessibilityService`) requires manually enabling Accessibility, and background `VirtualDisplay` execution (`Phone-use v2`) requires local Wireless ADB or Shizuku pairing. Standard chat, Python, Node.js, JGit, MCP, and official backends work normally without these permissions.
- **Irreversible Hard-Gate**: In `Guarded` mode (default), untrusted webpage/document text cannot autonomously trigger payments, messages, file deletions, or app uninstalls—explicit single-shot confirmation is mandatory.

## 4. Network & Test Coverage Caveats

- **Shared Proxy / VPN Exit IPs**: Unauthenticated `api.github.com` endpoints rate-limit shared VPN IPs (`HTTP 403`). **Check for Updates** automatically falls back to `releases/latest/download/update.json` and bundled changelog notes when rate-limited, and `PhoneHttp.isOverseasUrl()` uses pure IP-literal checks to stay immune to Clash FakeIP DNS pollution.
- **UI & Emulator CI Matrix**: JVM unit suites cover core kernel, smart circuit breaker, multi-backend warm pool, sandbox, persistence, and security logic cleanly (**`160 / 160`** passing with `0`-error Android Lint and PR/manual JaCoCo gates), while Compose UI runtime coverage relies on on-device core `DraworkSmokeAndroidTest` (`3 / 3`) + opt-in `DraworkBenchmarkAndroidTest` (`2 / 2`) rather than a multi-API GitHub Actions emulator fleet (planned on [ROADMAP.md](../../ROADMAP.md)).
