# 5-Minute Quickstart (`v1.0.2`)

> **Drawork** — Get from zero to your first verified local Python/Node.js task or warm official multi-backend session (`Codex` / `DSH` / `agy`) on Android in under 5 minutes. Licensed under `Apache-2.0` + `LICENSE-NO-CLAUDE (Apache-2.0-NC-1.0)`.

## Step 1: Pick Your Edition & Verify Checksum (1 min)

1. Download from [GitHub Releases (`v1.0.2`)](https://github.com/bilimamaqiu/Drawork/releases/tag/v1.0.2):
   - **`Drawork-1.0.2-lite-arm64-stable.apk`** (Recommended for most phones — bundles CPython 3.13 + Node 26 + JGit + PRoot; installs Debian 12 & official backends on demand with China/Global mirrors).
   - **`Drawork-1.0.2-full-arm64-stable.apk`** (100% Offline All-in-One — pre-bundles Debian 12 + Node 26.15 + official `DSH` + `Codex` (`code-mode-host` + `rg`) + `agy` with automatic first-boot initialization).
   - **`Drawork-1.0.2-lite-x86_64-stable.apk`** (for PC Android emulators / WSA).
2. Verify file SHA-256 against [`SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/SHA256SUMS):
   ```bash
   sha256sum -c SHA256SUMS --ignore-missing
   ```
3. Verify APK signature certificate (`RSA 4096-bit`):
   ```bash
   apksigner verify --print-certs Drawork-1.0.2-lite-arm64-stable.apk
   # Expected SHA-256 digest:
   # 837f61e2c02ca21a429992218339859a9f7858934fc42a2fcde4b538d2c34124
   ```
4. Launch Drawork — only **Notifications** permission is prompted at startup.

## Step 2: Connect Either a BYOK Key or an Official Backend (1 min)

Choose either (or both — you can hot-switch between all 4 engines inside any chat!):

### Option A — Drawork Native Kernel (Pure BYOK)
1. Open **Me → Models & API Keys** (or tap `+ DeepSeek` / `+ OpenAI` / `+ Gemini` / `+ Ollama` directly on the **Me** screen).
2. Paste your API key (encrypted locally in `AndroidKeyStore AES-256-GCM v1:`) and tap **Fetch Models** / **Save**. For local LAN Ollama/vLLM `http://192.168.x.x` endpoints, enable **Settings → Allow LAN Cleartext HTTP Models**.
3. *(Optional)* Configure per-task / monthly spend caps under **Me → Settings → Cost Budget & Model Pricing** (`$0.00` for local Ollama).

### Option B — Official Multi-Backends (`Codex`, `DSH`, `agy`)
1. Open **Me → Official Backends** (or tap the bottom engine capsule inside any chat).
2. On **Lite**, pick your mirror (`Auto` / `China` / `Global`) and tap any backend icon — Drawork silently installs the isolated Debian 12 + official client with a live progress bar (zero terminal UI; **Full** edition skips downloads completely).
3. Tap **Sign in** (opens Floating Mini-Browser or System Browser for official account OAuth) or connect via a live-verified official API key. Your real account models sync automatically.

## Step 3: Run Verifiable On-Device Tasks (3 min)

Try these four copy-paste prompts inside a new local session:

1. **Local Python Runtime (`run_python`)**:
   > *"Run Python to calculate compounding growth on 10,000 at 8% over 5 years, print the table, and export `growth.xlsx` into the workspace."*
   *(When the Downloads Mirror toggle is enabled, non-secret deliverables auto-mirror to `/sdcard/Download/Drawork/<workspace>/` so your phone file manager sees them immediately.)*
2. **Local Node.js V8 Runtime (`run_js`)**:
   > *"Use `run_js` to compute exact BigInt Fibonacci F(80) and print `process.version`."*
3. **JGit Diff & One-Tap Rollback (`TurnCheckpointStore`)**:
   > *"Write a summary section into `notes.md`, show the unified diff, and test reverting the change."*
4. **Mid-Chat 4-Engine Hot-Switch or `/multi` Parallel Subagents**:
   > Tap the left engine capsule in the composer to switch between **Drawork**, **DSH**, **Codex**, and **agy** mid-conversation — or run `"/multi Compare Python and Node.js runtimes on this phone."`

## Next Docs

- [Architecture & Rootless Multi-Backend Internals](../ARCHITECTURE.md)
- [Verified Runtime & Benchmark Evidence](../evidence/README.md)
- [Tested Device & Android Matrix](../device-matrix/README.md)
- [Known Limitations & Troubleshooting](../known-limitations/README.md)
- [Security & Threat Model](../../SECURITY.md)
