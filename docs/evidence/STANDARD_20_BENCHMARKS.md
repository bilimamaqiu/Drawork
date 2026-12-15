# 20 Standard Kernel Benchmarks (`v0.2.7`)

[`StandardBenchmarks.kt`](../../app/app/src/main/java/com/dra/app/harness/StandardBenchmarks.kt) is a deterministic, zero-network, zero-token benchmark suite built into Drawork (**Diag -> Run 20 Benchmarks** on device, and `BudgetAndBenchmarksTest` on JVM) to prove that core agent safety, filesystem, export verification, sandbox, recovery, and cost controls remain intact on every release.

## Summary Result (`v0.2.7`)

- **Pass Rate**: **`20 / 20`** (`0` failures)
- **JVM Measured Wall Time (`BudgetAndBenchmarksTest`)**: **`1,078 ms`** total
- **Android Hardware Verification (`Xiaomi M2012K11AC · Android 13 · v0.2.7` signed APK)**: **`20 / 20 PASS` in `43 ms`** live inside **Diagnostics -> Run 20 Benchmarks** (`Connection Health Checkup`: Network `✓`, Proxy `✓`, GitHub `✓`, unconfigured BYOK `✗`; cold start `292 ms`; `TOTAL PSS: 94,171 KB`).

## Detailed Results (Observed JVM Run)

| # | Category | Task | Status | Time (ms) | Observed Result |
| :---: | :--- | :--- | :---: | ---: | :--- |
| 1 | Files/Rollback | Scoped write_file creates file cleanly | **PASS** | 105 | Wrote 16 B |
| 2 | Files/Rollback | CSV table row parsing matches header & columns | **PASS** | 41 | Parsed 3x3 cells |
| 3 | Files/Rollback | TurnCheckpointStore saves before/after diff snapshot | **PASS** | 178 | Saved 1 file snapshot |
| 4 | Files/Rollback | Diff line classification counts +added/-removed | **PASS** | 188 | Detected +1 / -1 lines |
| 5 | Docs/Verify | ResultVerifier approves valid exported Markdown | **PASS** | 58 | Verified out.md (`VERIFIED_FILE`) |
| 6 | Docs/Verify | ResultVerifier detects uncaught Python Traceback | **PASS** | 1 | Flagged ZeroDivisionError (`RUNTIME_TRACEBACK`) |
| 7 | Docs/Verify | ResultVerifier detects ZIP/XLSX magic signature | **PASS** | 41 | Rejected corrupt file & passed valid OOXML ZIP |
| 8 | Docs/Verify | WorkspaceArtifactEngine indexes file SHA-256 & wikilink | **PASS** | 94 | Indexed SHA-256 (`72ddd979de80...`) + `[[Task:t_b8]]` |
| 9 | Sandbox | READ_ONLY sandbox blocks write/shell tools | **PASS** | 26 | Blocked `write_file` in `READ_ONLY` |
| 10 | Sandbox | WORKSPACE_WRITE rejects path escape traversal | **PASS** | 1 | Blocked `../../etc/passwd` traversal |
| 11 | Sandbox | Sandbox rejects private Keystore/Prefs access | **PASS** | 1 | Blocked `shared_prefs` access |
| 12 | Sandbox | Subprocess env strips SECRET/API_KEY/TOKEN vars | **PASS** | 1 | Retained safe keys; stripped 3 secrets |
| 13 | Security | BYOK key vault roundtrips encrypted JSON cleanly | **PASS** | 27 | Parsed 1 provider contract cleanly |
| 14 | Security | Irreversible delete_file triggers HARD risk in Guarded mode | **PASS** | 6 | `Risk=IRREVERSIBLE hardConfirm=true` |
| 15 | Security | Untrusted web source prevents silent UI/shell execution | **PASS** | 1 | Tainted prompt gated: `MUTATING` |
| 16 | Security | Manifest rejects skill injection before permission grant | **PASS** | 32 | 0 schemas exposed before approval |
| 17 | Lifecycle/Cost | KernelTaskStore marks RUNNING task INTERRUPTED on cold boot | **PASS** | 35 | Recovered 1 task to `INTERRUPTED` |
| 18 | Lifecycle/Cost | BudgetLedgerStore enforces per-task cost cap & Pauses | **PASS** | 60 | Task spent `$0.030` > `$0.01` cap -> `PAUSE` |
| 19 | Lifecycle/Cost | MemoryStore BM25 recalls relevant workspace note first | **PASS** | 46 | Top BM25 hit: `Drawork Coffee Budget` |
| 20 | Lifecycle/Cost | AppUpdateEngine parses update.json & bilingual notes | **PASS** | 12 | Extracted localized notes (4 chars) |

## Reproduce Locally

```bash
cd app
./gradlew :app:testDebugUnitTest --tests "com.dra.app.BudgetAndBenchmarksTest" --console=plain
```
