# Drawork Security Policy & Threat Model

> **Drawork** — Source-available local-first AI workspace for Android (`bilimamaqiu/Drawork`, distributed under `Apache-2.0` + `LICENSE-NO-CLAUDE` / `NOTICE` addendum, `Apache-2.0-NC-1.0`).
> Strict BYOK privacy architecture: zero backend telemetry, zero cloud proxies, zero analytics SDKs.

## 1. Supported Versions

| Version | Security & Bugfix Support | Release Channel |
| :--- | :--- | :--- |
| **`v1.4.0`** | Active (Latest · `Lite` & `Full`) | [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/tag/v1.4.0) |
| **`v1.2.0`** | Maintenance | [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/tag/v1.2.0) |
| **`v1.1.0`** | Maintenance | [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/tag/v1.1.0) |
| `< v1.1.0` | End-of-Life (Upgrade recommended) | Pruned from Releases |

## 2. Data Boundary & Threat Model

### API Key Lifecycle (`AndroidKeyStore` — Fail-Closed)
- User-supplied API keys (`DeepSeek`, `OpenAI`, `Gemini`, `Ollama`, custom compatible endpoints) are encrypted directly on device via hardware-backed **`AndroidKeyStore` (`AES/GCM/NoPadding`)** (`ByokStore.kt`, key alias `dra_byok_aes256_v1`).
- If `AndroidKeyStore` is unavailable on a device, `ByokStore` **fails closed** into memory-only ephemeral session storage and never persists plaintext keys to disk.
- No `androidx.security:security-crypto` alpha/beta libraries are compiled (`DEPENDENCIES.md`).
- API keys are transmitted **only** to the explicit endpoint URL configured by the user; cross-origin HTTP redirects strip `Authorization`, `x-api-key`, `x-dsh-auth-token`, `x-goog-api-key`, and `Cookie` headers (`PhoneHttp.kt`).

### Scoped Workspace, Public Mirror & Execution Boundaries (`SandboxPolicy.kt`)
- Workspaces live under scoped app files (`<filesDir>/workspaces/<id>/`) or user-granted SAF directories.
- `SandboxPolicy` provides three selectable permission tiers: `READ_ONLY`, `WORKSPACE_WRITE`, and `FULL_ACCESS`.
- Path traversal outside the active workspace or attempts to read private preferences / keystore directories are rejected before execution.
- Subprocesses spawned by `run_python`, `run_js`, `shell`, and background `job_start` explicitly sanitize environment variables matching `API_KEY`, `SECRET`, `TOKEN`, `PASSWORD`, or `KEYSTORE`, and background jobs are isolated per chat session.
- **Public Download Mirror Transparency & Opt-In Toggle**: When enabled (configurable in **Settings → Workspace & Permissions**), workspace deliverables are mirrored to `Download/Drawork/<workspace>/`. Both sensitive filenames (`.env*`, `*.pem`, `*.key`, `*.jks`, `*.p12`, `*secret*`, `*token*`, `*credential*`, `id_rsa*`) and file contents matching high-confidence secret/key patterns are automatically blocked from the public mirror.
- **App-Level Policy & PRoot Boundary (Honest Disclosure)**: `SandboxPolicy` and `DruleSentinelGate` provide **app-level approval and path checks, NOT an OS/kernel sandbox**. Embedded CPython 3.13 (`libpython3.13.so`), Node.js 26 V8 (`libnode.so`), and the rootless Debian 12 PRoot container (`libproot.so`) run under the Android app UID. Official CLI backends (`Codex`, `DSH`, `agy`) execute with unrestricted access flags inside PRoot because Android lacks Landlock/bubblewrap user namespaces. `run_python`/`run_js` and shell checks block known private keystore/path patterns at the app layer but cannot enforce kernel filesystem isolation. Treat untrusted scripts, third-party Skill packages, and `FULL_ACCESS` turns with the same care as desktop local code execution.
- **Sentinel v2 Hard-Gate & Emergency Stop**: Irreversible deletions (files, memories, routines, watchers) and external forwards (`delegate_to_group`, `mcp_call`, etc.) require explicit single-shot Sentinel approval across **all** access tiers (including `FULL_ACCESS`). Emergency Stop runs at the entry of `AgentLoop.dispatchTool` and covers `extraToolHandler`, `phone_use`, `mcp_call`, and dynamic MCP tools.
- **Localhost MCP Isolation**: `DraworkKernelMcpServer` binds strictly to `127.0.0.1` with a 128-bit random Bearer token, validates `Host`/`Origin`, isolates turn contexts per `sessionId`, enforces `SandboxPolicy` + `druleBridgeAuthorized` privacy checks, and updates config files atomically under lock.

### Skill Package & MCP Extensions (`SkillSdkEngine.kt`)
- Imported `.zip` / `drawork-skill.json` packages reside inside `<filesDir>/skills_sdk/` using streaming ZIP limits (max 200 entries, 2 MB/entry, 4 MB total, 50x compression ratio cap) and atomic directory staging.
- Tool `scriptPath` values are canonicalized and strictly confined inside the skill package directory; unreviewed skills cannot be enabled without explicit user permission approval.

### Untrusted External Input & Irreversible Action Hard-Gate (`AccessTier.kt`)
- Data returned by `web_fetch`, `video_analyze`, external documents, or subtitles is taint-tagged as **`UNTRUSTED_EXTERNAL`**.
- Instructions coming from tainted turns cannot silently drive accessibility UI clicks, payment/send/delete/uninstall flows, or destructive shell commands—they degrade cleanly to single-shot human approval (`Allow once` / `Deny`).

### Network, SSRF Guard & Local Component Boundaries (`PhoneHttp.kt`, `JsonHelper.kt`, `AndroidManifest.xml`)
- `HarnessCore.safeUrl` defaults to `requireHttpsForPublic = true`, and `isBlockedHost` **fails closed on DNS resolution errors**. It blocks loopback, RFC1918, CGNAT (`100.64.0.0/10`), link-local/cloud metadata (`169.254.0.0/16`), IPv6 ULA (`fc00::/7`), and IPv4-mapped/compatible IPv6 private literals (`::ffff:127.0.0.1`, `::ffff:169.254.169.254`). `network_security_config.xml` sets `<base-config cleartextTrafficPermitted="false" />`, allowing cleartext only for explicit loopback hosts (`127.0.0.1` / `localhost`). Note: Android `network_security_config` does not support RFC1918 IP wildcards, so LAN HTTP models require HTTPS or a loopback forwarder.
- `AutomationAlarmReceiver` is `android:exported="false"`, `FileProvider` is scoped strictly to `workshop/`, `workspaces/`, `voice/`, `exports/`, `share_staging/`, `external-files-path`, and `Download/Drawork/`. `FloatingMiniBrowser` restricts `DraBridge` payloads to trusted HTTPS/DSH origins and redacts password/OTP/card inputs during DOM inspection. Inline Markdown HTML previews default to **JavaScript disabled + strict offline CSP + HTTP 403 network blocking** (users can explicitly toggle local offline JS per card). `Drule` notification sync and `druleBridgeAuthorized` group bridge are **opt-in (default OFF)** — skipping onboarding never turns them on; proactive Drule notifications use `VISIBILITY_PRIVATE` with a generic lockscreen stub.
- Crash logs and optional diagnostic exports (`CrashGuard.kt`) stay 100% offline inside app storage until the user explicitly copies or shares a redacted bundle (API keys including `sk-proj-`/`glpat-`/`github_pat_`, JWTs, `x-dsh-auth-token`, Basic auth, query tokens, and private filesystem paths stripped).

## 3. Binary Provenance & Release Integrity

- Every checked-in `.so`, `.aar`, and `.jar` (all **140** bundled binaries, including `libproot.so`, `libproot_loader.so`, `libproot_talloc.so`, `libandroid-shmem.so`, and `libatomic.so.1`) is indexed with exact SHA-256 digests in [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) and verified as an **exact set** in CI by `scripts/verify-binaries.sh`.
- Full-edition official CLI binaries (`Codex`, `DSH`, `agy`, `Node.js v26.15.0`) are pinned with cryptographic SRI/SHA digests in [`scripts/full-backends-lock.json`](scripts/full-backends-lock.json).
- Gradle wrapper distribution integrity is pinned via `distributionSha256Sum` in `app/gradle/wrapper/gradle-wrapper.properties`.
- Signed release APKs use the project RSA 4096-bit release key (`cert SHA-256: 83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`), enforced fail-closed by `apksigner` in `.github/workflows/release-apk.yml`, with matching `SHA256SUMS` published on every release.

## 4. Reporting a Vulnerability

Please **do not** open public issues for exploitable security bugs:
1. Use GitHub **Private Vulnerability Reporting** under **Security -> Advisories -> Report a vulnerability** on `bilimamaqiu/Drawork`, **or**
2. Contact maintainers via GitHub Security Advisory / Discussions notice marked confidential.

Include app version (`v1.2.x`), Android API level, reproduction steps, and affected file/component if known. We aim to acknowledge reports within **72 hours**.
