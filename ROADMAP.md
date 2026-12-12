# Drawork Public Roadmap

[English](ROADMAP.md) · [README](README.md) · [Changelog](CHANGELOG.md)

Our core priority is **trust** (safe to install & verify), **first-task retention** (fast BYOK onboarding without blockers), and **maintainable engineering**, before expanding into heavy extra surfaces.

## Completed in `v0.2.2`
- **Formally Signed ABI-Split Releases**: Separate `Drawork-0.2.2-arm64-stable.apk` (~64.8 MB) and `Drawork-0.2.2-x86_64-stable.apk` (~67.6 MB) plus `universal` fallback—all shipping full local runtimes (CPython 3.13 + Node.js v26 + JGit + Sherpa-ONNX) with published SHA-256 & signing certificate fingerprints.
- **Step-by-Step Permissions**: Removed unused `REQUEST_INSTALL_PACKAGES` and `QUERY_ALL_PACKAGES`; first launch requests **Notifications only** (`POST_NOTIFICATIONS`), while Accessibility, All-Files, Overlay, and Location display clear purpose/impact explanations before requesting.
- **Binary Provenance Manifest**: Full inventory of all **134** checked-in binaries (`BINARY_PROVENANCE.md`) with automated verification scripts (`scripts/verify-binaries.sh` / `.ps1`).
- **Irreversible Action & Prompt-Injection Hard Gate**: Hard confirmation in `Guarded` mode for payment/send/delete/uninstall UI actions and external untrusted-source (`web_fetch`, `video_analyze`, external docs) driven control/shell; `Full Access` keeps pre-action workspace snapshot backups, full audit logs, and an optional 4-second countdown warning.
- **First-Run Onboarding & Offline Demos**: Pre-filled December 2026 model presets (DeepSeek, OpenAI, Anthropic, Gemini, Kimi, GLM, Qwen, MiniMax, Grok, Ollama), 3 curated starter tasks, and lightweight keyless demo previews.
- **On-Disk Voice Cache Management & Feedback Loop**: Settings displays real disk MB usage for SenseVoice ASR & MeloTTS with one-tap deletion; built-in sanitized GitHub Issues feedback launcher and diagnostic redaction.
- **Modular Refactor & Dependency Governance**: Split `AppState.kt`, `Thread.kt`, `SettingsAndParity.kt`, and `HarnessUnitTest.kt` into focused modules (`< 800` lines each); removed `androidx.security:security-crypto` alpha in favor of native `AndroidKeyStore (AES-256-GCM)`.

## Upcoming Milestones
- **Demo Media & Interactive Walkthroughs**: Add short 30-second screen recordings showcasing mobile Excel+Python, `/multi`, and video breakdown directly in `README.md`.
- **Expanded Instrumentation & CI Fuzzing**: Automated UI smoke tests across Android 10–15 (`arm64-v8a`) and dependency CVE checks on PRs.
- **Community Curated Local Skills & MCP Presets**: Verified community recipe directory for zero-backend mobile workflows.
