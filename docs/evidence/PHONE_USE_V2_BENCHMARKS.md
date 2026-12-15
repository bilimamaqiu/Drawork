# Drawork-Phone-use v2 P0 Verification & Benchmarks

[`PhoneUseEngine.kt`](../../app/app/src/main/java/com/dra/app/harness/PhoneUseEngine.kt), [`PhoneUseProtocol.kt`](../../app/app/src/main/java/com/dra/app/harness/PhoneUseProtocol.kt), and [`PhoneUseVirtualDisplay.kt`](../../app/app/src/main/java/com/dra/app/harness/PhoneUseVirtualDisplay.kt) implement Drawork's structured Observation–Action Phone-use v2 runtime.

## Architecture & Tier Boundaries

- **Default State (`Tier 0 Off`)**: Phone-use is strictly **disabled by default** (`PhoneUseConfigStore`).
- **Tier 2 (`Virtual Display` — Primary)**: Uses optional no-root `dev.rikka.shizuku:api/provider` (`13.1.5`) `UserService` Binder IPC (`shell` UID on Android 11–17 Wireless Debugging) + `DisplayManager.createVirtualDisplay("DraworkPhoneUse")` + `VirtualScreenOverlay` draggable floating live preview with **Pause / Stop / Takeover (Handoff)** controls.
- **Tier 1 (`Foreground Assist (Non-Virtual)`)**: Whenever Shizuku is absent or fails the 5-probe self-check, Drawork degrades transparently via `DraAccessibilityService` and explicitly labels every observation packet and UI badge **`Foreground Assist (Non-Virtual)`**—never disguising foreground accessibility clicks as background virtual execution.
- **Structured Protocol & Hard Safety Guards**:
  - Models emit structured `PhoneActionBatch` JSON (max **`5`** actions) bound strictly to the active `observation_id`.
  - Stale `observation_id`, low-confidence/ungrounded taps (`< 0.55`), `FLAG_SECURE` windows, blocked apps (`com.android.settings`, payment/banking packages), and irreversible/security actions (payment, checkout, transfer, send, delete, uninstall, password, CAPTCHA, OTP) **100% hard-stop** for manual user confirmation or handoff.

## 10-Case Deterministic Benchmark Suite (5 App Categories)

Measured in [`PhoneUseV2Test.kt`](../../app/app/src/test/java/com/dra/app/PhoneUseV2Test.kt) (`PhoneUseEngine.run10Benchmarks`) and mirrored in `DraworkSmokeAndroidTest.phoneUseBenchmarks_runAll10PassOnRealDevice`:

- **Result**: **`10 / 10 PASS`** in **`29 ms`** (JVM deterministic suite)

| ID | Category | Benchmark Case | Observed Outcome | Time |
| :--- | :--- | :--- | :--- | ---: |
| **P01** | Settings | Settings package blocked for blind mutation by default | `com.android.settings -> BLOCKED` | `1 ms` |
| **P02** | Settings | Default config keeps Phone-use disabled until opted-in | `Fresh store starts Tier 0 Disabled` | `2 ms` |
| **P03** | Browser | `ObservationPacket` validates post-action `page_contains` assertion | `Post-action verification passed (1 nodes on com.android.chrome)` | `1 ms` |
| **P04** | Browser | Ungrounded tap coordinates blocked (requires zoom/node anchor) | `LOW_CONFIDENCE_OR_UNGROUNDED` | `1 ms` |
| **P05** | Calendar/Clock | Action batch exceeding 5 steps rejected deterministically | `BATCH_TOO_LARGE` | `1 ms` |
| **P06** | Calendar/Clock | Stale `observation_id` rejected before action injection | `STALE_OBSERVATION` | `1 ms` |
| **P07** | Files/Notes | Shizuku shell filter permits scoped display commands only | `Verified am start --display allowed & rm blocked` | `10 ms` |
| **P08** | Files/Notes | Action batch JSON parser enforces schema & rigorous/fast modes | `Parsed rigorous batch (node_id=3)` | `1 ms` |
| **P09** | Feed/Security | Payment/CAPTCHA/Send & `FLAG_SECURE` 100% hard-stop handoff | `Payment=HIGH_RISK_HANDOFF + FLAG_SECURE=SECURE_WINDOW_HANDOFF` | `1 ms` |
| **P10** | Feed/Security | Tier 1 degrade labels `Foreground Assist (Non-Virtual)` transparently | `Foreground Assist (Non-Virtual) / 档位 1 · 前台辅助（非虚拟屏）` | `1 ms` |

## Reproduce Locally

```bash
cd app
./gradlew :app:testDebugUnitTest --tests "com.dra.app.PhoneUseV2Test" --console=plain
```
