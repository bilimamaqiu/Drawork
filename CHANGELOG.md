# Changelog

All notable changes to Drawork are documented in this file.

## [0.2.2] - 2026-12-12

### Security & Trust
- **Formally Signed Releases**: Dedicated release keystore signing (`SHA-256: 83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`) with `SHA256SUMS` verification.
- **Android Keystore Vault (`AES-256-GCM`)**: Replaced `androidx.security:security-crypto:1.1.0-alpha06` with hardware-backed `AndroidKeyStore` (`AES/GCM/NoPadding`) and automatic legacy vault migration. Zero `alpha`/`beta` production dependencies remain.
- **Step-by-Step Permissions**: Removed `REQUEST_INSTALL_PACKAGES` and `QUERY_ALL_PACKAGES` from `AndroidManifest.xml`; first launch requests `POST_NOTIFICATIONS` only. Sensitive permissions (Accessibility, All-Files, Overlay, Location) present clear rationale dialogs before requesting.
- **Irreversible & Prompt-Injection Risk Gates**: `AccessTier.evaluateRisk` guards irreversible actions (`delete_file`, payment/send/delete/uninstall UI actions, destructive shell/Python/JS) and external untrusted-source taint (`web_search`, `web_fetch`, `video_analyze`, external docs) with hard confirmation in `Guarded` mode and mandatory pre-action workspace snapshot backups + optional 4s countdown warning in `Full Access`.
- **Binary Provenance Manifest**: Added [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) tracking all 134 bundled binaries (`132` `.so` files, `sherpa-onnx-2.0.3.aar`, `gradle-wrapper.jar`) plus `scripts/verify-binaries.sh` / `.ps1`.

### Size, Onboarding & Diagnostics
- **ABI-Split Release APKs (Full Features Preserved)**: Separate `arm64-v8a` (~64.8 MB) and `x86_64` (~67.6 MB) APKs alongside `universal` (~153.3 MB), each retaining the full CPython 3.13 + Node.js v26 + JGit + Sherpa-ONNX kernel.
- **Updated BYOK Presets & Welcome Experience**: Updated preset model catalogs (DeepSeek, OpenAI, Anthropic, Gemini, Kimi, GLM, Qwen, MiniMax, Grok, Doubao, OpenRouter, Ollama), keyless demo preview toggles, and 3 starter task templates.
- **Voice Cache Readout & GitHub Feedback**: Shows real SenseVoice / MeloTTS cache MB usage with one-tap delete; redacts API keys & private paths before copying/sharing crash diagnostics or opening pre-filled GitHub Issues.

### Engineering
- Split monolithic `AppState.kt` (4,357 lines), `Thread.kt` (2,728 lines), `SettingsAndParity.kt` (2,076 lines), and `HarnessUnitTest.kt` (1,938 lines) into clean focused modules under `<= 800` lines each.

## [0.2.1] - 2026-12-11
- Initial standalone open-source mobile agent & on-device kernel release with pure BYOK providers, `/multi` concurrent lane streaming, CPython 3.13 + Javet Node.js v26 + JGit + Sherpa-ONNX offline voice, and dual-ABI packaging.
