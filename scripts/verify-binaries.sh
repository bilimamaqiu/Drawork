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

while IFS= read -r line; do
  if [[ "$line" =~ ^\|\ \`([^\`]+)\`\ \|\ [^|]+\ \|\ ([0-9]+)\ \|\ .*\ \|\ \`([0-9a-f]{64})\`\ \|$ ]]; then
    rel="${BASH_REMATCH[1]}"
    expected_size="${BASH_REMATCH[2]}"
    expected_sha="${BASH_REMATCH[3]}"
    target="$REPO_ROOT/$rel"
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

if (( count < 130 )); then
  echo "ERROR: Expected >=130 manifest entries, found $count" >&2
  exit 1
fi

if (( failures > 0 )); then
  echo "FAILED: $failures binary verification error(s)" >&2
  exit 1
fi

echo "OK: Verified $count bundled binaries against BINARY_PROVENANCE.md"
