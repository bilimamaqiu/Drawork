# Contributing to Drawork

Thanks for helping make Drawork better! Every Pull Request is welcome—whether it improves local tool reliability, UI clarity, security guards, tests, or documentation.

## Development Setup

1. **Prerequisites**
   - JDK 17 (Temurin recommended)
   - Android SDK (API 35 platform + build-tools 35.0.0)
   - Windows PowerShell (`-Dfile.encoding=GBK` recommended for Gradle) or Linux/macOS shell

2. **Clone & Verify Integrity**
   ```bash
   git clone https://github.com/bilimamaqiu/Drawork.git
   cd Drawork
   # Verify bundled prebuilt binaries against BINARY_PROVENANCE.md
   bash scripts/verify-binaries.sh   # or .\scripts\verify-binaries.ps1 on Windows
   ```

3. **Run Unit Tests & Lint**
   ```bash
   cd app
   ./gradlew :app:testDebugUnitTest :app:lintDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
   ```

4. **Build Debug APK**
   ```bash
   cd app
   ./gradlew :app:assembleDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
   ```

## Code & Security Guidelines

- **Keep core files modular**: Aim for `<= 800` lines per core domain file (`vm/`, `harness/`, `ui/screens/`).
- **Preserve fail-closed safety gates**: Irreversible UI actions, destructive shell/file calls, and untrusted external sources (`web_fetch`, `video_analyze`, external docs) must always stay protected by `AccessTier.evaluateRisk`.
- **No `alpha`/`beta` production dependencies**: See [DEPENDENCIES.md](DEPENDENCIES.md) before adding or upgrading any Gradle library.
- **No secrets or telemetry**: Never add API keys, signing keystores, private paths, or background telemetry.

## Pull Request Checklist

- All unit tests pass (`:app:testDebugUnitTest`) and `lintDebug` passes cleanly.
- New behaviors or bug fixes include unit tests under `app/app/src/test/java/com/dra/app/`.
- Binary files (if ever updated) match exact SHA-256 entries in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md).
