# Known Limitations & OEM Caveats (`v0.2.6`)

Transparency matters more than hype. Below are the known technical constraints of running an autonomous AI kernel locally inside Android:

## 1. Architecture & Runtime Limits

- **64-bit Hardware Only (`arm64-v8a` / `x86_64`)**: Legacy 32-bit `armeabi-v7a` phones are **unsupported** because embedded `CPython 3.13.9` and `Node.js 26.10.0` (Javet V8) compile exclusively as 64-bit native libraries.
- **No Built-In Cloud LLM / Credits**: Pure BYOK architecture—you must provide your own API key (DeepSeek, OpenAI, Anthropic, Gemini, OpenRouter, etc.) or run a local endpoint such as Ollama.
- **Native Binary Wheels (`pylibs/`)**: Pure-Python wheels (e.g., `openpyxl`) install cleanly on device; C-extension packages requiring full compiler toolchains (`gcc`/`rustc`) cannot compile inside the phone sandbox unless pre-packaged for Android `aarch64`.

## 2. Android OS & OEM Background Restrictions

- **Aggressive Background Process Kills (MIUI / HyperOS / ColorOS / OriginOS)**: Android vendors may kill background processes during long multi-step turns when the screen locks. Drawork persists every round atomically in `KernelTaskStore` (`<filesDir>/tasks/`) and marks interrupted turns for one-tap recovery on reopen, though OEM battery whitelist exemption improves continuous background runs.
- **MIUI / HyperOS USB Debugging Install Restrictions**: `adb install` requires enabling **Developer Options -> Install via USB** manually on Xiaomi devices, otherwise Android rejects ADB pushes with `INSTALL_FAILED_USER_RESTRICTED`.

## 3. Permissions & UI Automation

- **Accessibility Service Dependency**: `quick_app_action`, `computer_control`, and `app_flow` recipes require manually enabling Drawork Accessibility in Android Settings. Standard chat, Python, Node.js, JGit, and MCP tools work normally if denied.
- **Irreversible Hard-Gate**: In `Guarded` mode (default), untrusted webpage/document text cannot autonomously trigger payments, messages, file deletions, or app uninstalls—explicit single-shot tap confirmation is mandatory.

## 4. Network & Test Coverage Caveats

- **Shared Proxy / VPN Exit IPs**: `api.github.com` unauthenticated endpoints rate-limit shared VPN IPs (`HTTP 403`). As of `v0.2.6`, **Check for Updates** automatically falls back to `releases/latest/download/update.json` and bundled changelog notes when rate-limited.
- **UI & Emulator CI Matrix**: Unit suites cover core kernel logic cleanly (`78 / 78`), while Compose UI runtime coverage currently relies on on-device `DraworkSmokeAndroidTest` (`3 / 3`) rather than a multi-API GitHub Actions emulator fleet (planned on [ROADMAP.md](../../ROADMAP.md)).
