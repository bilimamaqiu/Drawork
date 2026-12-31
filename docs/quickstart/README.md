# 5-Minute Quickstart (`v1.4.0` / latest release `v1.2.0`)

Get from zero to a local Python/Node.js run, warm official CLI session (`Codex` / `DSH` / `Antigravity`) with loopback MCP, or live GitHub lookup in Drule on Android (`arm64-v8a` / `x86_64`, `Android 8.0–17`).

## 1. Choose an Edition & Verify Checksum

Download from [GitHub Releases (`v1.2.0`)](https://github.com/bilimamaqiu/Drawork/releases/tag/v1.2.0):
- **`Drawork-1.2.0-lite-arm64-stable.apk`** (recommended): bundles CPython 3.13 + Node 26 + JGit + PRoot; installs Debian 12 and official CLIs on demand with mirror switching (`Auto` / `China` / `Global`).
- **`Drawork-1.2.0-full-arm64-stable.apk`**: offline all-in-one bundling Debian 12 + Node `26.15.0` + `Codex` + `DSH` + `Antigravity`.
- **`Drawork-1.2.0-lite-x86_64-stable.apk`**: PC emulators / WSA.

> **Upgrade Tip (`Full → Lite`)**: Once you have installed **Full** once (without uninstalling or clearing app data), future updates **only require overwrite-installing Lite unless release notes state otherwise**—the extracted offline Debian 12 / Node.js / CLI runtimes and logins remain intact.
>
> **升级提示**：设备只要**安装过一次 Full 版**（且未卸载/清数据），后续更新**无特殊说明时只需覆盖安装 Lite 版**即可，已解压的离线环境与登录态都会完整保留。

Verify SHA-256 and certificate fingerprint (`83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`):
```bash
sha256sum -c SHA256SUMS --ignore-missing
apksigner verify --print-certs Drawork-1.2.0-lite-arm64-stable.apk
```

## 2. Connect a Backend

### Option A — BYOK Native Kernel
1. Open **Settings → Models & Engines → + Add API Key or Local Model**.
2. Save your key (encrypted in `AndroidKeyStore AES-256-GCM v1:`). Starting in `v1.3.0`, `network_security_config.xml` defaults `cleartextTrafficPermitted="false"` (loopback `127.0.0.1`/`localhost` only); remote/LAN model servers should use HTTPS or local port forwarding.
3. Optional Drule privacy switches (notification inbox & summary) default **OFF** for new users and Skip Onboarding.

### Option B — Official CLI Backends (`Codex`, `DSH`, `Antigravity`)
1. Open **Settings → Official Accounts & Runtime** (or tap the composer engine capsule).
2. On **Lite**, install the desired backend via the progress bar.
3. Tap **Sign in** — Drawork shows an immediate opaque loading sheet and opens the official OAuth URL (system browser with chooser/Mini-Browser fallback). Once signed in, `DraworkKernelMcpServer` automatically attaches Drawork's native tools to the CLI over `127.0.0.1` (`NO_PROXY` configured).

### Optional — GitHub Connector for Drule & MCP
Public repositories work with zero config. To unlock private repos, code search, unread notifications, and `5,000 req/hr`, open **Drule → Atelier → Compute → GitHub Connector**, save an optional PAT (encrypted in `AndroidKeyStore`), and tap **Test**.

## 3. Quick Smoke Prompts

1. **Local Python**: `"Use Python to calculate 10,000 compounding at 8% for 5 years and export growth.xlsx."`
2. **Local Node.js**: `"Use run_js to compute BigInt Fibonacci F(80) and print process.version."`
3. **Loopback MCP from Codex / Antigravity**: `"Call Drawork MCP github_repo for bilimamaqiu/Drawork."`
4. **Drule Watchers**: `"Watch github://bilimamaqiu/Drawork/releases and notify me when a new tag ships."`

## Next Docs

- [Architecture (EN)](../ARCHITECTURE.md) · [Architecture (ZH)](../ARCHITECTURE_ZH.md)
- [Verified Evidence](../evidence/README.md) · [Device Matrix](../device-matrix/README.md)
- [Known Limitations](../known-limitations/README.md) · [Security Policy](../../SECURITY.md)
