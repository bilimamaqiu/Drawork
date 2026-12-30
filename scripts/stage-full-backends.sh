#!/usr/bin/env bash
# Fetch and stage pinned, digest-verified official ARM64 Linux binaries + Debian 12 ARM64 rootfs
# + Node.js v26.15.0 Linux ARM64 for the Full edition without committing large blobs to Git.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
LOCK_FILE="$ROOT_DIR/scripts/full-backends-lock.json"
OUT_DIR="$ROOT_DIR/app/app/src/full/jniLibs/arm64-v8a"
ASSET_DIR="$ROOT_DIR/app/app/src/full/assets/linux"
TMP_DIR="${TMPDIR:-/tmp}/drawork_stage_full"
rm -rf "$TMP_DIR"
trap 'rm -rf "$TMP_DIR"' EXIT
mkdir -p "$OUT_DIR" "$ASSET_DIR" "$TMP_DIR"

test -f "$LOCK_FILE"

lock_get() {
  python3 - "$LOCK_FILE" "$1" <<'PY'
import json, sys
data = json.load(open(sys.argv[1], "r", encoding="utf-8"))
cur = data
for part in sys.argv[2].split("."):
    cur = cur[part]
print(cur)
PY
}

verify_sri_sha512() {
  local file="$1"
  local expected_sri="$2"
  python3 - "$file" "$expected_sri" <<'PY'
import base64, hashlib, sys
path, sri = sys.argv[1], sys.argv[2].strip()
assert sri.startswith("sha512-"), f"Unsupported SRI: {sri}"
h = hashlib.sha512()
with open(path, "rb") as fp:
    for chunk in iter(lambda: fp.read(65536), b""):
        h.update(chunk)
actual = "sha512-" + base64.b64encode(h.digest()).decode("ascii")
assert actual == sri, f"SRI mismatch for {path}: got {actual}, expected {sri}"
print(f"OK SRI sha512: {path}")
PY
}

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

CODEX_VER="$(lock_get codex.version)"
CODEX_URL="$(lock_get codex.tarball)"
CODEX_SRI="$(lock_get codex.integrity)"
echo "[1/5] Staging OpenAI Codex CLI + code-mode-host + rg (@openai/codex@${CODEX_VER})..."
curl -fsSL -o "$TMP_DIR/codex.tgz" "$CODEX_URL"
verify_sri_sha512 "$TMP_DIR/codex.tgz" "$CODEX_SRI"
tar -xzf "$TMP_DIR/codex.tgz" -C "$TMP_DIR" \
  "package/vendor/aarch64-unknown-linux-musl/bin/codex" \
  "package/vendor/aarch64-unknown-linux-musl/bin/codex-code-mode-host" \
  "package/vendor/aarch64-unknown-linux-musl/codex-path/rg"
cp "$TMP_DIR/package/vendor/aarch64-unknown-linux-musl/bin/codex" "$OUT_DIR/libcodex_cli.so"
cp "$TMP_DIR/package/vendor/aarch64-unknown-linux-musl/bin/codex-code-mode-host" "$OUT_DIR/libcodex_code_mode_host.so"
cp "$TMP_DIR/package/vendor/aarch64-unknown-linux-musl/codex-path/rg" "$OUT_DIR/libcodex_rg.so"
chmod 755 "$OUT_DIR/libcodex_cli.so" "$OUT_DIR/libcodex_code_mode_host.so" "$OUT_DIR/libcodex_rg.so"
verify_elf64_arm64 "$OUT_DIR/libcodex_cli.so"
verify_elf64_arm64 "$OUT_DIR/libcodex_code_mode_host.so"
verify_elf64_arm64 "$OUT_DIR/libcodex_rg.so"

AGY_VER="$(lock_get agy.version)"
AGY_URL="$(lock_get agy.tarball)"
AGY_SHA512="$(lock_get agy.sha512)"
echo "[2/5] Staging Google Antigravity CLI (v${AGY_VER}, linux_arm64 for Debian PRoot)..."
curl -fsSL -o "$TMP_DIR/agy.tar.gz" "$AGY_URL"
echo "${AGY_SHA512}  $TMP_DIR/agy.tar.gz" | sha512sum -c -
mkdir -p "$TMP_DIR/agy"
tar -xzf "$TMP_DIR/agy.tar.gz" -C "$TMP_DIR/agy"
cp "$TMP_DIR/agy/antigravity" "$OUT_DIR/libagy_cli.so"
chmod 755 "$OUT_DIR/libagy_cli.so"
verify_elf64_arm64 "$OUT_DIR/libagy_cli.so"
rm -f "$OUT_DIR/libclaude_cli.so"

DEBIAN_BASE="$(lock_get debianRootfs.baseUrl)"
echo "[3/5] Staging Debian 12 (Bookworm) ARM64 rootfs for PRoot (verified via upstream SHA256SUMS)..."
DEBIAN_VER="$(curl -fsSL "$DEBIAN_BASE" | grep -oE '202[0-9]{5}_[0-9]{2}:[0-9]{2}' | sort -u | tail -n1)"
test -n "$DEBIAN_VER"
curl -fsSL -o "$TMP_DIR/debian.SHA256SUMS" "${DEBIAN_BASE}${DEBIAN_VER}/SHA256SUMS"
EXPECTED_DEBIAN_SHA="$(awk '$2=="rootfs.tar.xz" || $2=="./rootfs.tar.xz" {print $1; exit}' "$TMP_DIR/debian.SHA256SUMS")"
test -n "$EXPECTED_DEBIAN_SHA"
echo "Resolved Debian 12 ARM64 snapshot: ${DEBIAN_VER} (sha256=${EXPECTED_DEBIAN_SHA})"
curl -fsSL -o "$ASSET_DIR/debian-bookworm-arm64-rootfs.tar.xz" "${DEBIAN_BASE}${DEBIAN_VER}/rootfs.tar.xz"
echo "${EXPECTED_DEBIAN_SHA}  $ASSET_DIR/debian-bookworm-arm64-rootfs.tar.xz" | sha256sum -c -

NODE_VER="$(lock_get node.version)"
NODE_URL="$(lock_get node.tarball)"
NODE_SHA256="$(lock_get node.sha256)"
echo "[4/5] Staging Node.js ${NODE_VER} Linux ARM64 runtime for PRoot (DSH/npm)..."
curl -fsSL -o "$ASSET_DIR/node-linux-arm64.tgz" "$NODE_URL"
echo "${NODE_SHA256}  $ASSET_DIR/node-linux-arm64.tgz" | sha256sum -c -

DSH_VER="$(lock_get dsh.version)"
DSH_URL="$(lock_get dsh.tarball)"
DSH_SRI="$(lock_get dsh.integrity)"
echo "[5/5] Staging Official DeepSeek Harness (@deepseek-ai/dsh@${DSH_VER} linux-arm64)..."
curl -fsSL -o "$TMP_DIR/dsh-pkg.tgz" "$DSH_URL"
verify_sri_sha512 "$TMP_DIR/dsh-pkg.tgz" "$DSH_SRI"
DSH_DIR="$TMP_DIR/dsh_stage"
mkdir -p "$DSH_DIR"
(
  cd "$DSH_DIR"
  npm init -y >/dev/null
  npm install "$TMP_DIR/dsh-pkg.tgz" --save-exact --os=linux --cpu=arm64 --libc=glibc --ignore-scripts --no-audit --no-fund
  INSTALLED_DSH_VER="$(node -p "require('./node_modules/@deepseek-ai/dsh/package.json').version")"
  test "$INSTALLED_DSH_VER" = "$DSH_VER" || { echo "ERROR: DSH version mismatch ($INSTALLED_DSH_VER != $DSH_VER)" >&2; exit 1; }
  find node_modules -type f \( -name '*.map' -o \( -name '*.ts' ! -name '*.d.ts' \) \) -delete || true
  find node_modules -type d \( -name 'darwin-*' -o -name 'win32-*' -o -name 'linux-x64*' \) -exec rm -rf {} + 2>/dev/null || true
  rm -rf node_modules/@deepseek-ai/libreoffice-kit-linux-arm64-glibc node_modules/sherpa-onnx-linux-arm64 || true
  tar -czf "$ASSET_DIR/dsh-cli-linux.tgz" node_modules package.json
)

rm -rf "$TMP_DIR"
ls -lh "$OUT_DIR" "$ASSET_DIR"
