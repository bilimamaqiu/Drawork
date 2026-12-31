# Known Limitations & OEM Caveats (`v1.4.0`)

## 1. Architecture, Edition & Runtime Limits

- **64-bit Only (`arm64-v8a` / `x86_64`)**: 32-bit `armeabi-v7a` / `x86` devices are unsupported.
- **Android 15/16 16KB ELF Page Alignment**: CameraX, `sherpa-onnx`, and `javet-node-android` are 16KB-aligned; the prebuilt CPython bridge libraries (`libdraworkpy.so` and bundled `libc++_shared.so`) remain 4KB-aligned pending an NDK r27+ source rebuild.
- **`Full` Offline Edition is `arm64-v8a` Only**: `x86_64` emulators use `Lite`.
- **App-Level Policy, Not an OS Sandbox**: `READ_ONLY`, `WORKSPACE_WRITE`, `FULL_ACCESS`, and Sentinel v2 enforce app-level approval policies inside Drawork. They are **not** a kernel/VM sandbox; official CLIs running inside PRoot have full access to their isolated rootfs and `/workspace`.
- **PRoot Userspace Separation**: PRoot separates Linux homes (`/var/drawork/backends/{codex,dsh,agy}`, host `/Download` unbound) inside the unprivileged Android UID; it is not a kernel-level VM hypervisor.
- **Cleartext LAN HTTP Blocked by OS `network_security_config`**: `v1.3.0` sets `base-config cleartextTrafficPermitted="false"` with explicit loopback (`127.0.0.1` / `localhost`) exceptions. Because Android's XML `<domain-config>` does not support RFC1918 IP wildcards (`192.168.*`), plain `http://` LAN endpoints are rejected at the OS network layer unless placed behind HTTPS or loopback forwarding.
- **Native Python Wheels**: Pure-Python wheels install cleanly into `pylibs/`; C-extension wheels requiring `gcc`/`rustc` cannot compile on-device.

## 2. Official CLI Backend Caveats

- **`agy 1.6.0` Stream Chunk Granularity**: Live `OnePlus 15` logs show `agy 1.6.0` emits `text_delta` inside `step_update` in ~34–370 byte bursts over ~580 ms after a ~2.5 s warm TTFT (~7.1 s cold first turn). That pacing originates from the upstream CLI rather than dropped deltas.
- **Account Eligibility Prompts**: Personal Google Antigravity plans can return `Eligibility check failed: Account verification is required` (`rc=1`). Drawork now keeps the session intact and surfaces the error instead of clearing login state.
- **DSH MCP Plugin Availability**: `DraworkKernelMcpServer` injects into DSH `cordis.patch.yml` only when `@deepseek-ai/dsh-mcp-client` is present in the installed DSH tree; Codex and Antigravity connect natively out of the box.

## 3. Network, Rate Limits & OEM Restrictions

- **Shared VPN/Proxy GitHub Rate Limits**: Anonymous `api.github.com` requests share exit-IP quotas (`60/hr`) and can return `HTTP 403`. `GitHubConnectorEngine` falls back to `.atom` feeds for releases, and adding an optional KeyStore-encrypted PAT in `Drule → Atelier → Compute` raises limits to `5,000/hr`.
- **OEM Background Kills**: ColorOS / HyperOS / OriginOS may reclaim background processes during long runs. Exempting Drawork from battery throttling improves scheduled routines and multi-step execution.
- **Background Browser Launch Restrictions**: Some OEMs restrict delayed `startActivity` calls after async PRoot startup; `openExternalUrl` now falls back through `createChooser` and the built-in floating browser.
- **UI & Emulator CI Matrix**: JVM unit suites cover `255 / 255` tests across `33` suites (`harness` `60.18%`, `data/local` `70.55%`) with `0`-error / `387`-warning Android Lint; `v1.3.0`–`v1.4.0` physical-device smoke & screenshots are pending a connected ADB device. GitHub Actions commit-SHA pinning remains pending online verification.
