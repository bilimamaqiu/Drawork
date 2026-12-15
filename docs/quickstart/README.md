# 5-Minute Quickstart (`v0.2.6`)

> **Drawork by Darwork** — Get from zero to your first verified local Python/Node.js task on Android in under 5 minutes.

## Step 1: Install & Verify Checksum (1 min)

1. Download **`Drawork-0.2.6-arm64-stable.apk`** from [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/tag/v0.2.6) (`arm64-v8a` for physical phones; `x86_64` for PC emulators).
2. Verify file SHA-256 against `SHA256SUMS`:
   ```bash
   sha256sum Drawork-0.2.6-arm64-stable.apk
   # Expected (v0.2.6 arm64):
   # cd12e1bb1e9d56f3df05147b2638a19a4b3f95d1e5ba98117edb73e02e030816
   ```
3. Verify APK signature certificate (`RSA 4096-bit`):
   ```bash
   apksigner verify --print-certs Drawork-0.2.6-arm64-stable.apk
   # Expected SHA-256 digest:
   # 837f61e2c02ca21a429992218339859a9f7858934fc42a2fcde4b538d2c34124
   ```
4. Launch Drawork — only **Notifications** permission is prompted at startup.

## Step 2: Configure Minimal BYOK API Key (1 min)

> No key on hand yet? Tap **Excel**, **/multi**, or **Video** on the first-screen welcome card to inspect offline demo runs immediately.

1. Tap **Add Key ->** (or **Me -> Models & API**).
2. Pick any provider preset (`DeepSeek`, `OpenAI`, `Anthropic`, `Gemini`, or local `Ollama`).
3. Paste your key (encrypted locally in `AndroidKeyStore AES/GCM`) and tap **Fetch Models** / **Save**.
4. *(Optional)* If your region requires a proxy for GitHub/API calls, Drawork auto-detects Android system/Wi-Fi/VPN proxies (`Me -> Settings -> Overseas Proxy`).

## Step 3: Run Verifiable On-Device Tasks (3 min)

Try these four copy-paste prompts inside a new local session:

1. **Local Python Runtime (`run_python`)**:
   > *"Run Python to calculate compounding growth on 10,000 at 8% over 5 years, print the table, and export `growth.xlsx` into the workspace."*
2. **Local Node.js V8 Runtime (`run_js`)**:
   > *"Use `run_js` to compute exact BigInt Fibonacci F(80) and print `process.version`."*
3. **JGit Diff & One-Tap Rollback (`TurnCheckpointStore`)**:
   > *"Write a summary section into `notes.md`, show the unified diff, and test reverting the change."*
4. **`/multi` Concurrent Subagents**:
   > *"`/multi` Launch two parallel subagents: one checks `sys.version` in Python and one verifies `BigInt` multiplication in Node.js 26, then summarize both."*

## Next Docs

- [Verified Runtime & Benchmark Evidence](../evidence/README.md)
- [Tested Device & Android Matrix](../device-matrix/README.md)
- [Known Limitations & Troubleshooting](../known-limitations/README.md)
- [Security & Threat Model](../../SECURITY.md)
