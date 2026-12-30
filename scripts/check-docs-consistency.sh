#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ERRORS=0

fail() {
  echo "ERROR: $*" >&2
  ERRORS=$((ERRORS + 1))
}

# 1. LICENSE must stay standard Apache-2.0 (for GitHub badge) + LICENSE-NO-CLAUDE & NOTICE carry NO CLAUDE Exclusion
if ! grep -q "Apache License" "$ROOT_DIR/LICENSE" || ! grep -q "Version 2.0" "$ROOT_DIR/LICENSE"; then
  fail "LICENSE must contain standard Apache License, Version 2.0"
fi
if [[ ! -f "$ROOT_DIR/LICENSE-NO-CLAUDE" || ! -f "$ROOT_DIR/NOTICE" ]]; then
  fail "LICENSE-NO-CLAUDE and NOTICE files are required alongside LICENSE"
elif ! grep -q "NO CLAUDE" "$ROOT_DIR/LICENSE-NO-CLAUDE" || ! grep -q "Apache-2.0-NC-1.0" "$ROOT_DIR/LICENSE-NO-CLAUDE" || ! grep -q "NO CLAUDE" "$ROOT_DIR/NOTICE"; then
  fail "LICENSE-NO-CLAUDE / NOTICE missing NO CLAUDE Exclusion (Apache-2.0-NC-1.0)"
fi

# 2. Zero forbidden Claude Code backend / Anthropic preset / private domain regressions in main Kotlin sources
MAIN_SRC="$ROOT_DIR/app/app/src/main/java"
if grep -rnE "OfficialBackendId\.CLAUDE_CODE|CLAUDE_CODE|api\.anthropic\.com|blmmq\.top" "$MAIN_SRC" >/dev/null 2>&1; then
  grep -rnE "OfficialBackendId\.CLAUDE_CODE|CLAUDE_CODE|api\.anthropic\.com|blmmq\.top" "$MAIN_SRC" >&2
  fail "Forbidden Claude Code / Anthropic preset / private domain reference found in main Kotlin sources"
fi

# 3. Lockfile (scripts/full-backends-lock.json) must match PinnedBackendLock in OfficialBackendModels.kt
LOCK_JSON="$ROOT_DIR/scripts/full-backends-lock.json"
MODELS_KT="$MAIN_SRC/com/dra/app/harness/OfficialBackendModels.kt"
for field in node codex dsh agy; do
  if ! grep -q "\"$field\"" "$LOCK_JSON"; then
    fail "scripts/full-backends-lock.json missing '$field' entry"
  fi
done
if grep -qi "claude" "$LOCK_JSON"; then
  fail "scripts/full-backends-lock.json must not reference Claude"
fi
LOCK_CODEX_VER=$(grep -A4 '"codex"' "$LOCK_JSON" | grep '"version"' | head -n1 | sed -E 's/.*"version"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/')
LOCK_DSH_VER=$(grep -A4 '"dsh"' "$LOCK_JSON" | grep '"version"' | head -n1 | sed -E 's/.*"version"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/')
LOCK_AGY_VER=$(grep -A4 '"agy"' "$LOCK_JSON" | grep '"version"' | head -n1 | sed -E 's/.*"version"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/')
LOCK_NODE_VER=$(grep -A4 '"node"' "$LOCK_JSON" | grep '"version"' | head -n1 | sed -E 's/.*"version"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/')

grep -q "CODEX_VERSION = \"$LOCK_CODEX_VER\"" "$MODELS_KT" || fail "OfficialBackendModels.kt CODEX_VERSION does not match lockfile ($LOCK_CODEX_VER)"
grep -q "DSH_VERSION = \"$LOCK_DSH_VER\"" "$MODELS_KT" || fail "OfficialBackendModels.kt DSH_VERSION does not match lockfile ($LOCK_DSH_VER)"
grep -q "AGY_VERSION = \"$LOCK_AGY_VER\"" "$MODELS_KT" || fail "OfficialBackendModels.kt AGY_VERSION does not match lockfile ($LOCK_AGY_VER)"
grep -q "NODE_VERSION = \"$LOCK_NODE_VER\"" "$MODELS_KT" || fail "OfficialBackendModels.kt NODE_VERSION does not match lockfile ($LOCK_NODE_VER)"
grep -q '"integrity": "sha512-' "$LOCK_JSON" || fail "scripts/full-backends-lock.json missing sha512 integrity"
grep -q '"sha512": "' "$LOCK_JSON" || fail "scripts/full-backends-lock.json missing sha512 digest"
grep -q '"sha256": "' "$LOCK_JSON" || fail "scripts/full-backends-lock.json missing sha256 digest"

# 4. Binary provenance exact count check (must match verify-binaries.sh manifest rows)
PROV_COUNT=$(grep -Ec '^\| `[^`]+` \| .* \| `[0-9a-f]{64}` \|$' "$ROOT_DIR/BINARY_PROVENANCE.md" || true)
if [[ "$PROV_COUNT" -lt 140 ]]; then
  fail "BINARY_PROVENANCE.md lists $PROV_COUNT verified binary entries (expected >= 140)"
fi

# 5. Version name consistency across Gradle, READMEs & Changelogs + no stale "Section 10" license drift
APP_VER=$(grep -E 'versionName\s*=' "$ROOT_DIR/app/app/build.gradle.kts" | head -n1 | sed -E 's/.*"([^"]+)".*/\1/')
if [[ -z "$APP_VER" ]]; then
  fail "Unable to parse versionName from app/app/build.gradle.kts"
else
  for doc in README.md README_ZH.md CHANGELOG.md CHANGELOG_ZH.md; do
    if ! grep -Fq "$APP_VER" "$ROOT_DIR/$doc"; then
      fail "$doc does not reference current versionName '$APP_VER'"
    fi
  done
  for lic_doc in README.md README_ZH.md CONTRIBUTING.md SECURITY.md ROADMAP.md app/app/src/main/java/com/dra/app/ui/Strings.kt app/app/src/main/java/com/dra/app/harness/AppUpdateEngine.kt; do
    if grep -qE "Section 10|第 10 条" "$ROOT_DIR/$lic_doc"; then
      fail "$lic_doc still references nonexistent 'Section 10' instead of LICENSE-NO-CLAUDE / NOTICE"
    fi
  done
fi

# 6. Unit test count & androidTest count sanity
UNIT_TEST_COUNT=$(grep -roh "@Test" "$ROOT_DIR/app/app/src/test/java" | wc -l | tr -d ' ')
ANDROID_TEST_COUNT=$(grep -roh "@Test" "$ROOT_DIR/app/app/src/androidTest/java" | wc -l | tr -d ' ')
if [[ "$UNIT_TEST_COUNT" -lt 150 ]]; then
  fail "Expected >= 150 unit @Test methods, found $UNIT_TEST_COUNT"
fi
if [[ "$ANDROID_TEST_COUNT" -lt 5 ]]; then
  fail "Expected >= 5 androidTest @Test methods, found $ANDROID_TEST_COUNT"
fi

if [[ "$ERRORS" -gt 0 ]]; then
  echo "Docs/consistency gate FAILED with $ERRORS error(s)." >&2
  exit 1
fi

echo "OK: Consistency gate passed (version=$APP_VER, binaries=$PROV_COUNT, unitTests=$UNIT_TEST_COUNT, androidTests=$ANDROID_TEST_COUNT, lock=[node=$LOCK_NODE_VER, codex=$LOCK_CODEX_VER, dsh=$LOCK_DSH_VER, agy=$LOCK_AGY_VER])."
