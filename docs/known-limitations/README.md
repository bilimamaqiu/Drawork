# Known Limitations & OEM Caveats (`v0.3.3`)

Transparency matters more than hype. Below are the known technical constraints of running an autonomous AI kernel and isolated official CLI backends locally inside Android:

## 1. Architecture, Edition & Runtime Limits

- **64-bit Hardware Only (`arm64-v8a` / `x86_64`)**: Legacy 32-bit `armeabi-v7a` phones are **unsupported** because embedded `CPython 3.13.9`, `Node.js 26.10.0` (Javet V8), and the `arm64` PRoot Debian 12 container compile exclusively for 64-bit ABIs.
- **`Full` Offline Edition is `arm64-v8a` Only**: `Drawork-0.3.3-full-arm64-stable.apk` (`679 MB`) pre-bundles Debian 12 ARM64 + Node `v26.15.0` + 4 official backends for physical 64-bit phones. `x86_64` emulators use the `Lite` build (`71.3 MB`).
- **No Built-In Cloud Credits**: Pure BYOK & official-client architecture—you either supply your own API key (live-verified online before saving) or sign into your own official `Codex` / `DSH` / `agy` / `Claude` account, or run a local endpoint such as Ollama.
- **Native Binary Wheels (`pylibs/`)**: Pure-Python wheels (e.g., `openpyxl`) install cleanly on device; C-extension packages requiring full native compiler toolchains (`gcc`/`rustc`) cannot compile inside the app sandbox unless pre-built for Android `aarch64`.

## 2. Android OS & OEM Background Restrictions

- **Aggressive Background Process Kills (MIUI / HyperOS / ColorOS / OriginOS)**: Vendors may kill background processes during long multi-step turns when the screen locks. Drawork persists rounds atomically in `KernelTaskStore` (`<filesDir>/tasks/`) and isolates background notices per `sessionId` in `LocalRunService`, though exempting Drawork from OEM battery throttling improves continuous background runs.
- **MIUI / HyperOS USB Debugging Install Restrictions**: `adb install` requires enabling **Developer Options → Install via USB** manually on Xiaomi devices, otherwise Android rejects ADB pushes with `INSTALL_FAILED_USER_RESTRICTED`.

## 3. Permissions & UI Automation

- **Accessibility & Shizuku Tiers**: **42** Intent/DeepLink shortcuts and the Floating Mini-Browser work with zero extra permissions; deeper screen reading (`DraAccessibilityService`) requires manually enabling Accessibility, and background `VirtualDisplay` execution (`Phone-use v2`) requires local Wireless ADB or Shizuku pairing. Standard chat, Python, Node.js, JGit, MCP, and official backends work normally without these permissions.
- **Irreversible Hard-Gate**: In `Guarded` mode (default), untrusted webpage/document text cannot autonomously trigger payments, messages, file deletions, or app uninstalls—explicit single-shot confirmation is mandatory.

## 4. Network & Test Coverage Caveats

- **Shared Proxy / VPN Exit IPs**: Unauthenticated `api.github.com` endpoints rate-limit shared VPN IPs (`HTTP 403`). **Check for Updates** automatically falls back to `releases/latest/download/update.json` and bundled changelog notes when rate-limited, and `PhoneHttp.isOverseasUrl()` uses pure IP-literal checks to stay immune to Clash FakeIP DNS pollution.
- **UI & Emulator CI Matrix**: JVM unit suites cover core kernel, multi-backend, sandbox, and security logic cleanly (**`102 / 102`** passing across 12 suites), while Compose UI runtime coverage currently relies on on-device `DraworkSmokeAndroidTest` rather than a multi-API GitHub Actions emulator fleet (planned on [ROADMAP.md](../../ROADMAP.md)).
