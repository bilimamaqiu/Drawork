#!/usr/bin/env bash
# Fetch and stage verified unmodified official ARM64 binaries for the Full edition
# into app/app/src/full/jniLibs/arm64-v8a/ without committing large binaries to Git.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="$ROOT_DIR/app/app/src/full/jniLibs/arm64-v8a"
TMP_DIR="${TMPDIR:-/tmp}/drawork_stage_full"
rm -rf "$TMP_DIR"
mkdir -p "$OUT_DIR" "$TMP_DIR"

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

echo "[1/3] Staging OpenAI Codex CLI (@openai/codex@0.178.0-linux-arm64)..."
CODEX_META="$(curl -fsSL https://registry.npmjs.org/@openai/codex/0.178.0-linux-arm64)"
CODEX_URL="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["dist"]["tarball"])' <<<"$CODEX_META")"
curl -fsSL -o "$TMP_DIR/codex.tgz" "$CODEX_URL"
tar -xzf "$TMP_DIR/codex.tgz" -C "$TMP_DIR" "package/vendor/aarch64-unknown-linux-musl/bin/codex"
cp "$TMP_DIR/package/vendor/aarch64-unknown-linux-musl/bin/codex" "$OUT_DIR/libcodex_cli.so"
chmod 755 "$OUT_DIR/libcodex_cli.so"
verify_elf64_arm64 "$OUT_DIR/libcodex_cli.so"

echo "[2/3] Staging Google Antigravity CLI (android_arm64)..."
AGY_META="$(curl -fsSL https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/android_arm64.json)"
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

echo "[3/3] Staging Claude Code CLI (@anthropic-ai/claude-code-linux-arm64-musl)..."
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

rm -rf "$TMP_DIR"
ls -lh "$OUT_DIR"
