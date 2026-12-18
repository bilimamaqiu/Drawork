# Drawork Security Policy & Threat Model

> **Drawork by Darwork** — Open-source local-first AI workspace for Android (`bilimamaqiu/Drawork`).
> Strict BYOK privacy architecture: zero backend telemetry, zero cloud proxies, zero analytics SDKs.

## 1. Supported Versions

| Version | Security & Bugfix Support | Release Channel |
| :--- | :--- | :--- |
| **`v0.3.2`** | Active (Latest · `Lite` & `Full`) | [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/tag/v0.3.2) |
| **`v0.3.0`** | Maintenance | [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/tag/v0.3.0) |
| **`v0.2.7`** | Maintenance | [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/tag/v0.2.7) |
| `< v0.2.7` | End-of-Life (Upgrade recommended) | Pruned per 3-release policy |

## 2. Data Boundary & Threat Model

### API Key Lifecycle (`AndroidKeyStore` — Fail-Closed)
- User-supplied API keys (`OpenAI`, `Anthropic`, `Gemini`, `DeepSeek`, custom compatible endpoints) are encrypted directly on device via hardware-backed **`AndroidKeyStore` (`AES/GCM/NoPadding`)** (`ByokStore.kt`, key alias `dra_byok_aes256_v1`).
- If `AndroidKeyStore` is unavailable on a device, `ByokStore` **fails closed** into memory-only ephemeral session storage and never persists plaintext keys to disk.
- No `androidx.security:security-crypto` alpha/beta libraries are compiled (`DEPENDENCIES.md`).
- API keys are transmitted **only** to the explicit endpoint URL configured by the user; cross-origin HTTP redirects strip `Authorization`, `x-api-key`, `x-dsh-auth-token`, `x-goog-api-key`, and `Cookie` headers (`PhoneHttp.kt`).

### Scoped Workspace, Public Mirror & Execution Boundaries (`SandboxPolicy.kt`)
- Workspaces live under scoped app files (`<filesDir>/workspaces/<id>/`) or user-granted SAF directories.
- `SandboxPolicy` provides three selectable permission tiers: `READ_ONLY`, `WORKSPACE_WRITE`, and `FULL_ACCESS`.
- Path traversal outside the active workspace or attempts to read private preferences / keystore directories are rejected before execution.
- Subprocesses spawned by `run_python`, `run_js`, `shell`, and background `job_start` explicitly sanitize environment variables matching `API_KEY`, `SECRET`, `TOKEN`, `PASSWORD`, or `KEYSTORE`, and background jobs are isolated per chat session.
- **Public Download Mirror Transparency**: For convenience so users can inspect generated reports, spreadsheets, and scripts in Android's system Files app, workspace outputs are mirrored to `Download/Drawork/<workspace>/`. Sensitive filenames (`.env*`, `*.pem`, `*.key`, `*.jks`, `*.p12`, `*secret*`, `*token*`, `*credential*`, `id_rsa*`) are automatically excluded from the public mirror.
- **In-Process Runtime Boundary**: Embedded CPython 3.13 (`libpython3.13.so`) and Node.js 26 V8 (`libnode.so`) run in the app process / child processes under the Android app UID to provide fast zero-copy workspace tooling. They are **not** an OS-level VM hypervisor against malicious native code; treat untrusted Python/JS scripts and third-party Skill packages with the same care as desktop local code execution.

### Skill Package & MCP Extensions (`SkillSdkEngine.kt`)
- Imported `.zip` / `drawork-skill.json` packages reside inside `<filesDir>/skills_sdk/` using streaming ZIP limits (max 200 entries, 2 MB/entry, 4 MB total, 50x compression ratio cap) and atomic directory staging.
- Tool `scriptPath` values are canonicalized and strictly confined inside the skill package directory; unreviewed skills cannot be enabled without explicit user permission approval.

### Untrusted External Input & Irreversible Action Hard-Gate (`AccessTier.kt`)
- Data returned by `web_fetch`, `video_analyze`, external documents, or subtitles is taint-tagged as **`UNTRUSTED_EXTERNAL`**.
- Instructions coming from tainted turns cannot silently drive accessibility UI clicks, payment/send/delete/uninstall flows, or destructive shell commands—they degrade cleanly to single-shot human approval (`Allow once` / `Deny`).

### Network, SSRF Guard & Local Component Boundaries (`PhoneHttp.kt`, `JsonHelper.kt`, `AndroidManifest.xml`)
- `HarnessCore.safeUrl` / `isBlockedHost` blocks loopback, RFC1918, CGNAT (`100.64.0.0/10`), link-local/cloud metadata (`169.254.0.0/16`), IPv6 ULA (`fc00::/7`), and IPv4-mapped/compatible IPv6 private literals (`::ffff:127.0.0.1`, `::ffff:169.254.169.254`).
- `AutomationAlarmReceiver` is `android:exported="false"`, `FileProvider` is scoped to app private directories and `Download/Drawork/` only, and `VoiceMessageStorage` canonicalizes all voice file paths inside `<filesDir>/voice_clips/`.
- Crash logs and optional diagnostic exports (`CrashGuard.kt`) stay 100% offline inside app storage until the user explicitly copies or shares a redacted bundle (API keys including `sk-ant-`/`sk-proj-`/`glpat-`/`github_pat_`, JWTs, `x-dsh-auth-token`, Basic auth, query tokens, and private filesystem paths stripped).

## 3. Binary Provenance & Release Integrity

- Every checked-in `.so`, `.aar`, and `.jar` (all **138** bundled binaries, including `libproot.so`, `libproot-loader.so`, `libtalloc.so.2`, and `libatomic.so.1`) is indexed with exact SHA-256 digests in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) and verified as an **exact set** in CI by `scripts/verify-binaries.sh`.
- Full-edition official CLI binaries (`Codex`, `DSH`, `agy`, `Claude Code`, `Node.js v26.15.0`) are pinned with cryptographic SRI/SHA digests in [`scripts/full-backends-lock.json`](scripts/full-backends-lock.json).
- Gradle wrapper distribution integrity is pinned via `distributionSha256Sum` in `app/gradle/wrapper/gradle-wrapper.properties`.
- Signed release APKs use the project RSA 4096-bit release key (`cert SHA-256: 83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`), enforced fail-closed by `apksigner` in `.github/workflows/release-apk.yml`, with matching `SHA256SUMS` published on every release.

## 4. Reporting a Vulnerability

Please **do not** open public issues for exploitable security bugs:
1. Use GitHub **Private Vulnerability Reporting** under **Security -> Advisories -> Report a vulnerability** on `bilimamaqiu/Drawork`, **or**
2. Contact maintainers via GitHub Security Advisory / Discussions notice marked confidential.

Include app version (`v0.3.x`), Android API level, reproduction steps, and affected file/component if known. We aim to acknowledge reports within **72 hours**.
