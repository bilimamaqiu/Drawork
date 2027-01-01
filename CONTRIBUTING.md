# Contributing to Drawork

Thanks for helping make Drawork better! Every Pull Request is welcome—whether it improves local tool reliability, UI clarity, security guards, tests, or documentation.

## Your First Contribution (10-Minute Path)

New to the codebase? Check [Good First Issues](https://github.com/bilimamaqiu/Drawork/issues?q=is%3Aissue+is%3Aopen+label%3A%22good+first+issue%22), review [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/evidence/README.md](docs/evidence/README.md), and pick one bounded starter track:
- **Tests & Coverage**: Add unit tests for `SandboxPolicy`, `KernelTaskStore`, or `SkillSdkEngine` under `app/app/src/test/java/com/dra/app/`.
- **Device Verification**: Test a signed APK on your Android phone (`8.0–15`) and submit a [Device Compatibility report](.github/ISSUE_TEMPLATE/device_compatibility.yml).
- **UI & Localization**: Audit English/Chinese parity or accessibility labels in `app/app/src/main/java/com/dra/app/ui/`.

See also [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), [SUPPORT.md](SUPPORT.md), and [SECURITY.md](SECURITY.md).

## Development Setup

1. **Prerequisites**
   - JDK 17 (Temurin recommended)
   - Android SDK (API 35 platform + build-tools 35.0.0)
   - Windows PowerShell (`-Dfile.encoding=GBK` recommended for Gradle) or Linux/macOS shell

2. **Clone & Verify Integrity**
   ```bash
   git clone https://github.com/bilimamaqiu/Drawork.git
   cd Drawork
   # Verify bundled prebuilt binaries against BINARY_PROVENANCE.md (140 exact-set)
   bash scripts/verify-binaries.sh   # or .\scripts\verify-binaries.ps1 on Windows
   # Verify docs, lockfile, license, and NO-CLAUDE consistency gate
   bash scripts/check-docs-consistency.sh
   ```

3. **Run Unit Tests, JaCoCo Thresholds & Zero-Error Lint**
   ```bash
   cd app
   ./gradlew :app:testLiteDebugUnitTest :app:jacocoVerifyThresholds :app:lintLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
   ```

4. **Build Debug APK**
   ```bash
   cd app
   ./gradlew :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
   ```

## Code, License & Security Guidelines

- **License Compliance (`Apache-2.0-NC-1.0`)**: Contributions are licensed under [LICENSE](LICENSE) (`Apache-2.0`) together with [LICENSE-NO-CLAUDE](LICENSE-NO-CLAUDE) and [NOTICE](NOTICE). Do not add Anthropic/Claude presets, icons, backends, or branding.
- **Keep core files modular**: Aim for `<= 800` lines per core domain file (`vm/`, `harness/`, `ui/screens/`).
- **Preserve fail-closed safety gates**: Irreversible UI actions, destructive shell/file calls, and untrusted external sources (`web_fetch`, `video_analyze`, external docs) must always stay protected by `AccessTier.evaluateRisk`.
- **No `alpha`/`beta` production dependencies**: See [DEPENDENCIES.md](DEPENDENCIES.md) before adding or upgrading any Gradle library.
- **No secrets or telemetry**: Never add API keys, signing keystores, private paths, or background telemetry.

## Pull Request Checklist

- All unit tests pass (`:app:testLiteDebugUnitTest`), JaCoCo thresholds pass (`:app:jacocoVerifyThresholds`: `harness >= 60%`, `data/local >= 65%`), and `:app:lintLiteDebug` passes with **0 errors** (no lint baselines or suppressions).
- `scripts/check-docs-consistency.sh` and `scripts/verify-binaries.sh` both pass cleanly.
- New behaviors or bug fixes include unit tests under `app/app/src/test/java/com/dra/app/`.
- Binary files (if ever updated) match exact SHA-256 entries in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md).

## Maintainer Release & Bilingual Sync Checklist

When bumping `versionName` / `versionCode` in `app/app/build.gradle.kts`, increment the patch digit by **`0.0.1`** by default (for example `1.4.0` → `1.4.1`); only increment the minor digit (`0.1`) for explicitly designated major updates. Keep every release surface synchronized:

1. **Bilingual Hero Banners**: Maintain both English (`docs/media/hero_banner.png`) and Simplified Chinese (`docs/media/hero_banner_zh.png`) `1280×640` banners, and update the repository Social Preview if headline assets change.
2. **Bilingual READMEs & Changelogs**: Update `versionName`, release download badge/URLs, APK sizes, `SHA256SUMS` digests, verified device list, and release notes identically across `README.md`, `README_ZH.md`, `CHANGELOG.md`, and `CHANGELOG_ZH.md`.
3. **Release Artifacts & 3-Version Retention**: Sync `Strings.kt` (`version`) and `localVersionName`, publish signed `arm64`, `x86_64`, and `universal` APKs alongside `SHA256SUMS` and `update.json`, and keep **both GitHub Releases / Git Tags and local `releases/` strictly aligned to the latest 3 versions**.
