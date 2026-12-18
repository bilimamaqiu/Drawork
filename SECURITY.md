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

### API Key Lifecycle (`AndroidKeyStore`)
- User-supplied API keys (`OpenAI`, `Anthropic`, `Gemini`, `DeepSeek`, custom compatible endpoints) are encrypted directly on device via hardware-backed **`AndroidKeyStore` (`AES/GCM/NoPadding`)** (`ByokStore.kt`, key alias `dra_byok_aes256_v1`).
- No `androidx.security:security-crypto` alpha/beta libraries are compiled (`DEPENDENCIES.md`).
- API keys are transmitted **only** to the explicit endpoint URL configured by the user.

### Scoped Workspace & Subprocess Sandbox (`SandboxPolicy.kt`)
- Workspaces live under scoped app files (`<filesDir>/workspaces/<id>/`) or user-granted SAF directories.
- `SandboxPolicy` enforces three selectable tiers: `READ_ONLY`, `WORKSPACE_WRITE`, and `FULL_ACCESS`.
- Path traversal outside the active workspace or attempts to read private preferences / keystore directories are rejected before execution.
- Subprocesses spawned by `run_python`, `run_js`, and `shell` explicitly strip sensitive environment keys matching `API_KEY`, `SECRET`, `TOKEN`, `PASSWORD`, or `KEYSTORE`.

### Skill Package & MCP Extensions (`SkillSdkEngine.kt`)
- Imported `.zip` / `drawork-skill.json` packages reside inside `<filesDir>/skills_sdk/`.
- Every skill or MCP server displaying custom runtime actions triggers a mandatory permission pre-review modal; unapproved skills never register schemas into active model tool lists.

### Untrusted External Input & Irreversible Action Hard-Gate (`AccessTier.kt`)
- Data returned by `web_fetch`, `video_analyze`, external documents, or subtitles is taint-tagged as **`UNTRUSTED_EXTERNAL`**.
- Instructions coming from tainted turns cannot silently drive accessibility UI clicks, payment/send/delete/uninstall flows, or destructive shell commands—they degrade cleanly to single-shot human approval (`Allow once` / `Deny`).

### Network & Proxy Routing (`PhoneHttp.kt`)
- On-device requests (model endpoints, GitHub update checks, web search) honor explicit user proxy configuration first, then fall back automatically to Android system/Wi-Fi `ProxyInfo`, `JVM ProxySelector`, active VPN `TUN` routes, or direct connections.
- Crash logs and optional diagnostic exports (`CrashGuard.kt`) stay 100% offline inside app storage until the user explicitly copies or shares a redacted bundle (API keys, bearer tokens, and private filesystem prefixes stripped).

## 3. Binary Provenance & Release Integrity

- Every checked-in `.so`, `.aar`, and `.jar` (all **138** bundled binaries, including `libproot.so`, `libproot-loader.so`, `libtalloc.so.2`, and `libatomic.so.1`) is indexed with exact SHA-256 digests in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) and verified in CI by `scripts/verify-binaries.sh`.
- Signed release APKs use the project RSA 4096-bit release key (`cert SHA-256: 83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`) with matching `SHA256SUMS` published on every release.

## 4. Reporting a Vulnerability

Please **do not** open public issues for exploitable security bugs:
1. Use GitHub **Private Vulnerability Reporting** under **Security -> Advisories -> Report a vulnerability** on `bilimamaqiu/Drawork`, **or**
2. Contact maintainers via GitHub Security Advisory / Discussions notice marked confidential.

Include app version (`v0.2.x`), Android API level, reproduction steps, and affected file/component if known. We aim to acknowledge reports within **72 hours**.
