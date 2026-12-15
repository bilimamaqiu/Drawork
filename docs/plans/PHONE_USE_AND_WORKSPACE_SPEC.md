# Drawork Master Evolution Spec (`Milestone 1–3`)

> Agreed Architecture Blueprint (`2026-12-15`) · Pure Open-Source Android Workspace (`bilimamaqiu/Drawork`, `Apache-2.0`).

---

## 1. Strategic Decisions Locked

1. **Product Focus**: `Drawork` is exclusively focused on the open-source mobile Android workspace (`D:\Dra手机版-open` / `bilimamaqiu/Drawork`, pure BYOK, zero login walls, zero proprietary servers).
2. **Sequential Phasing**:
   - **Milestone 1 (`Simple Plan P0`)**: Per-task & monthly cost budgets with auto-pause, stateless connection health checkup, scoped Project Space summary, 4-step first-run onboarding, and 20 reproducible local kernel benchmarks.
   - **Milestone 2 (`Phone-use v2 P0`)**: Shizuku-backed `IUserService` background `VirtualDisplay` execution engine (`am start --display <id>`, `input -d <id>`, `screencap -d <id>` + local crop/zoom), structured `ObservationPacket` & `PhoneActionBatch` (max 5 steps) using the user's configured BYOK vision model, live floating virtual-screen preview + Pause/Stop/Handoff, 5-step onboarding wizard, Tier 1 Accessibility foreground degrade mode, and 10 hardware benchmarks across 5 low-friction app categories.
   - **Milestone 3 (`Simple Plan Phase 2 + Phone-use v2 P1`)**: Rigorous multi-role validation mode, per-app capability/policy matrix, default-off Connectors (`Local Folder`, `Git Repo`, `Web Watch`), and Tier 2 Proactive Watch ("Notify & Prepare Draft / Confirmable `KernelTask`" gated on API, budget, network, and battery).
3. **Unchanged Release Policy**: Keep current versioning & `.github/workflows/release-apk.yml` release cadence with strict 3-release retention (`v0.2.6`, `v0.2.5`, `v0.2.4`).

---

## 2. Milestone 1 Architecture (`Simple Plan P0`)

### 2.1 Token Pricing & Budget Hard-Stop (`BudgetEngine.kt`)
- **Reference Pricing + User Override**: Pre-populate public reference rates per 1M tokens (`inputPer1M`, `outputPer1M`, `cachedInputPer1M`) for common BYOK providers (`DeepSeek`, `OpenAI`, `Anthropic`, `Gemini`, `Ollama = $0`), editable per model in BYOK Settings (`$0` / custom currency).
- **Pre-Round Estimate & Hard Budget Cap**:
  - Track `taskSpentUsd`, `monthlySpentUsd` (`<filesDir>/budget_ledger.json`), configurable `perTaskBudgetUsd` and `monthlyBudgetUsd`.
  - Before starting a ReAct round or after streaming usage updates, evaluate `checkBudget(taskBudget, monthlyRemaining, estimatedNextCost)`.
  - If exceeded, transition active `KernelTask` cleanly to `KernelTaskState.PAUSED` (`BUDGET_EXCEEDED`), freeze further tool/LLM calls, and surface an interactive **"Increase Budget / Continue Once / Stop"** confirmation card.

### 2.2 Stateless Connection Health Checkup (`ConnectionHealthEngine.kt`)
- Single-tap diagnostics verifying:
  1. Active Android `ConnectivityManager` transport (`Wi-Fi` / `Cellular` / `VPN`).
  2. Auto-resolved proxy (`System ProxyInfo` / `JVM ProxySelector` / local HTTP/SOCKS probe / direct).
  3. GitHub Release metadata reachability (`update.json` fallback verification).
  4. Active BYOK provider `/models` reachability (stateless `GET`, zero prompt tokens billed).

### 2.3 Scoped Project Space Dashboard (`ProjectSpace`)
- Strictly partitions per-workspace state under `WorkspaceManager` / `MemoryStore` / `KernelTaskStore` / `WorkspaceArtifactEngine`:
  - **Goal** (pinned workspace goal & instructions), **Files**, **Memory**, **Tasks**, **Artifacts**, and **Audit/Spend Ledger**.

### 2.4 20 Standard Benchmark Tasks (`StandardBenchmarks.kt`)
- Reproducible 20-case harness spanning File/JGit Rollback (4), CPython/Excel/Math (4), Node.js V8/JSON (4), Sandbox/Taint/Hard-Gate (4), and `KernelTask`/Budget/Artifact Recovery (4) — measured and published under `docs/evidence/STANDARD_20_BENCHMARKS.md`.

---

## 3. Milestone 2 Blueprint (`Drawork-Phone-use v2 P0`)

- **Tier 2 Virtual Screen (Primary)**: `dev.rikka.shizuku` (`api` + `provider`) `IUserService` running under `shell` UID (`adb` Wireless Debugging pairing on Android 11–16, zero root):
  - `DisplayManager` virtual screen lifecycle + real-time floating preview overlay on user's main screen.
  - Pre-action & post-action deterministic guards (`observation_id` freshness, `FLAG_SECURE` stop -> handoff, dialog/keyboard/IME re-observation, payment/send/delete/CAPTCHA/login 100% hard-stop).
- **Tier 1 Foreground Assist (Fallback)**: Reuses `DraAccessibilityService` with explicit `"Foreground Assist (Non-Virtual)"` labeling and single-step confirmation whenever Shizuku is absent or fails self-check.
- **Model Selection**: Honors user's own configured BYOK model directly (with optional separate locator model selection if configured).
- **First 5 Benchmark App Categories**: (1) System Settings, (2) System Browser (`MiniBrowser` / Chrome), (3) System Calendar / Clock, (4) Files / Notes, (5) Public Feed / Store search list (read/export only; stops immediately on login/CAPTCHA/payment).
