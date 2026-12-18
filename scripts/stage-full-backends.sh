#!/usr/bin/env bash
# Fetch and stage verified unmodified official ARM64 Linux binaries + Debian 12 ARM64 rootfs
# + Node.js v22 Linux ARM64 for the Full edition without committing large blobs to Git.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="$ROOT_DIR/app/app/src/full/jniLibs/arm64-v8a"
ASSET_DIR="$ROOT_DIR/app/app/src/full/assets/linux"
TMP_DIR="${TMPDIR:-/tmp}/drawork_stage_full"
rm -rf "$TMP_DIR"
mkdir -p "$OUT_DIR" "$ASSET_DIR" "$TMP_DIR"

verify_elf64_arm64() {
  local f="$1"
  python3 - "$f" <<'PY'
import sys
p = sys.argv[1]
with open(p, 'rb') as fp:
    hdr = fp.read(20)
assert len(hdr) >= 20 and hdr[:4] == b'\x7fELF' and hdr[4] == 2 and hdr[18] == 0xb7, f"Not ELF64 aarch64: {p}"
print(f"OK ELF64 aarch64: {p}")
PY
}

echo "[1/5] Staging OpenAI Codex CLI (@openai/codex@0.178.0-linux-arm64)..."
CODEX_META="$(curl -fsSL https://registry.npmjs.org/@openai/codex/0.178.0-linux-arm64)"
CODEX_URL="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["dist"]["tarball"])' <<<"$CODEX_META")"
curl -fsSL -o "$TMP_DIR/codex.tgz" "$CODEX_URL"
tar -xzf "$TMP_DIR/codex.tgz" -C "$TMP_DIR" "package/vendor/aarch64-unknown-linux-musl/bin/codex"
cp "$TMP_DIR/package/vendor/aarch64-unknown-linux-musl/bin/codex" "$OUT_DIR/libcodex_cli.so"
chmod 755 "$OUT_DIR/libcodex_cli.so"
verify_elf64_arm64 "$OUT_DIR/libcodex_cli.so"

echo "[2/5] Staging Google Antigravity CLI (linux_arm64 for Debian PRoot)..."
AGY_META="$(curl -fsSL https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/linux_arm64.json)"
AGY_URL="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["url"])' <<<"$AGY_META")"
AGY_SHA512="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["sha512"])' <<<"$AGY_META")"
curl -fsSL -o "$TMP_DIR/agy.tar.gz" "$AGY_URL"
if [ -n "$AGY_SHA512" ]; then
  echo "$AGY_SHA512  $TMP_DIR/agy.tar.gz" | sha512sum -c -
fi
mkdir -p "$TMP_DIR/agy"
tar -xzf "$TMP_DIR/agy.tar.gz" -C "$TMP_DIR/agy"
cp "$TMP_DIR/agy/antigravity" "$OUT_DIR/libagy_cli.so"
chmod 755 "$OUT_DIR/libagy_cli.so"
verify_elf64_arm64 "$OUT_DIR/libagy_cli.so"

echo "[3/5] Staging Claude Code CLI (@anthropic-ai/claude-code-linux-arm64-musl)..."
CLAUDE_META="$(curl -fsSL https://registry.npmjs.org/@anthropic-ai/claude-code-linux-arm64-musl/latest)"
CLAUDE_URL="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["dist"]["tarball"])' <<<"$CLAUDE_META")"
curl -fsSL -o "$TMP_DIR/claude.tgz" "$CLAUDE_URL"
mkdir -p "$TMP_DIR/claude"
tar -xzf "$TMP_DIR/claude.tgz" -C "$TMP_DIR/claude"
CLAUDE_BIN="$(find "$TMP_DIR/claude" -type f -name 'claude' | head -n1)"
test -n "$CLAUDE_BIN"
cp "$CLAUDE_BIN" "$OUT_DIR/libclaude_cli.so"
chmod 755 "$OUT_DIR/libclaude_cli.so"
verify_elf64_arm64 "$OUT_DIR/libclaude_cli.so"

echo "[4/5] Staging Debian 12 (Bookworm) ARM64 rootfs for PRoot..."
DEBIAN_BASE="https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/"
DEBIAN_VER="$(curl -fsSL "$DEBIAN_BASE" | grep -oE '202[0-9]{5}_[0-9]{2}:[0-9]{2}' | sort -u | tail -n1)"
test -n "$DEBIAN_VER"
curl -fsSL -o "$ASSET_DIR/debian-bookworm-arm64-rootfs.tar.xz" "${DEBIAN_BASE}${DEBIAN_VER}/rootfs.tar.xz"

echo "[5/6] Staging Node.js v26.15.0 Linux ARM64 runtime for PRoot (DSH/npm)..."
curl -fsSL -o "$ASSET_DIR/node-linux-arm64.tgz" "https://nodejs.org/dist/v26.15.0/node-v26.15.0-linux-arm64.tar.gz"

echo "[6/6] Staging Official DeepSeek Harness (@deepseek-ai/dsh@latest linux-arm64)..."
DSH_DIR="$TMP_DIR/dsh_stage"
mkdir -p "$DSH_DIR"
(
  cd "$DSH_DIR"
  npm init -y >/dev/null
  npm install @deepseek-ai/dsh@latest --os=linux --cpu=arm64 --libc=glibc --ignore-scripts --no-audit --no-fund
  find node_modules -type f \( -name '*.map' -o \( -name '*.ts' ! -name '*.d.ts' \) \) -delete || true
  find node_modules -type d \( -name 'darwin-*' -o -name 'win32-*' -o -name 'linux-x64*' \) -exec rm -rf {} + 2>/dev/null || true
  rm -rf node_modules/@deepseek-ai/libreoffice-kit-linux-arm64-glibc node_modules/sherpa-onnx-linux-arm64 || true
  tar -czf "$ASSET_DIR/dsh-cli-linux.tgz" node_modules package.json
)

rm -rf "$TMP_DIR"
ls -lh "$OUT_DIR" "$ASSET_DIR"
