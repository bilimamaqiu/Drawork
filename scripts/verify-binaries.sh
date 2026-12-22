#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MANIFEST="$REPO_ROOT/BINARY_PROVENANCE.md"

if [[ ! -f "$MANIFEST" ]]; then
  echo "ERROR: Missing $MANIFEST" >&2
  exit 1
fi

count=0
failures=0
declare -A manifest_paths=()

while IFS= read -r raw_line || [[ -n "$raw_line" ]]; do
  line="${raw_line%$'\r'}"
  if [[ "$line" =~ ^\|\ \`([^\`]+)\`\ \|\ [^|]+\ \|\ ([0-9]+)\ \|\ .*\ \|\ \`([0-9a-f]{64})\`\ \|$ ]]; then
    rel="${BASH_REMATCH[1]}"
    expected_size="${BASH_REMATCH[2]}"
    expected_sha="${BASH_REMATCH[3]}"
    target="$REPO_ROOT/$rel"
    manifest_paths["$rel"]=1
    count=$((count + 1))

    if [[ ! -f "$target" ]]; then
      echo "MISSING: $rel" >&2
      failures=$((failures + 1))
      continue
    fi

    actual_size="$(wc -c < "$target" | tr -d ' ')"
    if command -v sha256sum >/dev/null 2>&1; then
      actual_sha="$(sha256sum "$target" | awk '{print $1}')"
    else
      actual_sha="$(shasum -a 256 "$target" | awk '{print $1}')"
    fi

    if [[ "$actual_size" != "$expected_size" || "$actual_sha" != "$expected_sha" ]]; then
      echo "MISMATCH: $rel (size=$actual_size/$expected_size, sha=$actual_sha/$expected_sha)" >&2
      failures=$((failures + 1))
    fi
  fi
done < "$MANIFEST"

# Exact-set scan: reject any unindexed .so / .so.* / .aar / .jar checked into main jniLibs, assets/linux, libs, or wrapper
for scan_root in "app/app/src/main/jniLibs" "app/app/src/main/assets/linux" "app/app/libs" "app/gradle/wrapper"; do
  if [[ -d "$REPO_ROOT/$scan_root" ]]; then
    while IFS= read -r -d '' found; do
      rel="${found#"$REPO_ROOT/"}"
      if [[ -z "${manifest_paths[$rel]+x}" ]]; then
        echo "UNINDEXED BINARY (missing from BINARY_PROVENANCE.md): $rel" >&2
        failures=$((failures + 1))
      fi
    done < <(find "$REPO_ROOT/$scan_root" -type f \( -name '*.so' -o -name '*.so.*' -o -name '*.aar' -o -name '*.jar' \) -print0)
  fi
done

if (( count < 140 )); then
  echo "ERROR: Expected >=140 manifest entries, found $count" >&2
  exit 1
fi

if (( failures > 0 )); then
  echo "FAILED: $failures binary verification error(s)" >&2
  exit 1
fi

echo "OK: Verified $count bundled binaries (exact set) against BINARY_PROVENANCE.md"
