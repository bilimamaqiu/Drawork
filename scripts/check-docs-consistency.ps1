param()
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$errors = 0

function Fail([string]$msg) {
    Write-Error "ERROR: $msg" -ErrorAction Continue
    $script:errors++
}

# 1. LICENSE must remain standard Apache-2.0 (for GitHub badge) + LICENSE-NO-CLAUDE & NOTICE carry NO CLAUDE Exclusion
$lic = Get-Content (Join-Path $root 'LICENSE') -Raw
if ($lic -notmatch 'Apache License' -or $lic -notmatch 'Version 2\.0') {
    Fail 'LICENSE must contain standard Apache License, Version 2.0'
}
$ncPath = Join-Path $root 'LICENSE-NO-CLAUDE'
$noticePath = Join-Path $root 'NOTICE'
if (-not (Test-Path $ncPath) -or -not (Test-Path $noticePath)) {
    Fail 'LICENSE-NO-CLAUDE and NOTICE files are required alongside LICENSE'
} else {
    $nc = Get-Content $ncPath -Raw
    $notice = Get-Content $noticePath -Raw
    if ($nc -notmatch 'NO CLAUDE' -or $nc -notmatch 'Apache-2\.0-NC-1\.0' -or $notice -notmatch 'NO CLAUDE') {
        Fail 'LICENSE-NO-CLAUDE / NOTICE missing NO CLAUDE Exclusion (Apache-2.0-NC-1.0)'
    }
}

# 2. Zero forbidden Claude Code / Anthropic preset / private domain regressions in main Kotlin sources
$mainSrc = Join-Path $root 'app\app\src\main\java'
$badHits = Get-ChildItem -Path $mainSrc -Recurse -Filter '*.kt' | Select-String -Pattern 'OfficialBackendId\.CLAUDE_CODE|CLAUDE_CODE|api\.anthropic\.com|blmmq\.top'
if ($badHits) {
    $badHits | ForEach-Object { Write-Host "$($_.Path):$($_.LineNumber): $($_.Line.Trim())" }
    Fail 'Forbidden Claude Code / Anthropic preset / private domain reference found in main Kotlin sources'
}

# 3. Lockfile must match PinnedBackendLock in OfficialBackendModels.kt
$lockPath = Join-Path $root 'scripts\full-backends-lock.json'
$lockRaw = Get-Content $lockPath -Raw
if ($lockRaw -match '(?i)claude') {
    Fail 'scripts/full-backends-lock.json must not reference Claude'
}
$lock = $lockRaw | ConvertFrom-Json
$modelsKt = Get-Content (Join-Path $mainSrc 'com\dra\app\harness\OfficialBackendModels.kt') -Raw
if ($modelsKt -notmatch [regex]::Escape("CODEX_VERSION = `"$($lock.codex.version)`"")) { Fail "CODEX_VERSION mismatch ($($lock.codex.version))" }
if ($modelsKt -notmatch [regex]::Escape("DSH_VERSION = `"$($lock.dsh.version)`"")) { Fail "DSH_VERSION mismatch ($($lock.dsh.version))" }
if ($modelsKt -notmatch [regex]::Escape("AGY_VERSION = `"$($lock.agy.version)`"")) { Fail "AGY_VERSION mismatch ($($lock.agy.version))" }
if ($modelsKt -notmatch [regex]::Escape("NODE_VERSION = `"$($lock.node.version)`"")) { Fail "NODE_VERSION mismatch ($($lock.node.version))" }
if (-not $lock.codex.integrity -or -not $lock.dsh.integrity -or -not $lock.agy.sha512 -or -not $lock.node.sha256) {
    Fail 'scripts/full-backends-lock.json missing required cryptographic digest (integrity/sha512/sha256)'
}

# 4. Binary provenance count (must match verify-binaries.ps1 manifest rows)
$provLines = (Select-String -Path (Join-Path $root 'BINARY_PROVENANCE.md') -Pattern '^\| `[^`]+` \| .* \| `[0-9a-f]{64}` \|$').Count
if ($provLines -lt 140) {
    Fail "BINARY_PROVENANCE.md lists $provLines verified binary entries (expected >= 140)"
}
$actualBins = $provLines

# 5. Version name consistency across Gradle, READMEs & Changelogs + no stale "Section 10" license drift
$gradle = Get-Content (Join-Path $root 'app\app\build.gradle.kts') -Raw
$verMatch = [regex]::Match($gradle, 'versionName\s*=\s*"([^"]+)"')
$appVer = if ($verMatch.Success) { $verMatch.Groups[1].Value } else { '' }
if (-not $appVer) { Fail 'Unable to parse versionName from app/app/build.gradle.kts' }
else {
    foreach ($docName in @('README.md', 'README_ZH.md', 'CHANGELOG.md', 'CHANGELOG_ZH.md')) {
        $docRaw = Get-Content (Join-Path $root $docName) -Raw
        if ($docRaw -notmatch [regex]::Escape($appVer)) {
            Fail "$docName does not reference current versionName '$appVer'"
        }
    }
    foreach ($licDoc in @('README.md', 'README_ZH.md', 'CONTRIBUTING.md', 'SECURITY.md', 'ROADMAP.md', 'app\app\src\main\java\com\dra\app\ui\Strings.kt', 'app\app\src\main\java\com\dra\app\harness\AppUpdateEngine.kt')) {
        $rawText = Get-Content (Join-Path $root $licDoc) -Raw
        if ($rawText -match 'Section 10|第 10 条') {
            Fail "$licDoc still references nonexistent 'Section 10' instead of LICENSE-NO-CLAUDE / NOTICE"
        }
    }
}

$unitTests = (Get-ChildItem -Path (Join-Path $root 'app\app\src\test\java') -Recurse -Filter '*.kt' | Select-String -Pattern '@Test').Count
$androidTests = (Get-ChildItem -Path (Join-Path $root 'app\app\src\androidTest\java') -Recurse -Filter '*.kt' | Select-String -Pattern '@Test').Count
if ($unitTests -lt 150) { Fail "Expected >= 150 unit @Test methods, found $unitTests" }
if ($androidTests -lt 5) { Fail "Expected >= 5 androidTest @Test methods, found $androidTests" }

if ($errors -gt 0) {
    Write-Host "Docs/consistency gate FAILED with $errors error(s)." -ForegroundColor Red
    exit 1
}

Write-Host "OK: Consistency gate passed (version=$appVer, binaries=$actualBins, unitTests=$unitTests, androidTests=$androidTests, lock=[node=$($lock.node.version), codex=$($lock.codex.version), dsh=$($lock.dsh.version), agy=$($lock.agy.version)])." -ForegroundColor Green
