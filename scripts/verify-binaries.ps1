$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$Manifest = Join-Path $RepoRoot "BINARY_PROVENANCE.md"
if (!(Test-Path $Manifest)) { throw "Missing BINARY_PROVENANCE.md" }

$lines = Get-Content $Manifest -Encoding UTF8 | Where-Object { $_ -match '^\| `([^`]+)` \| .* \| `([0-9a-f]{64})` \|$' }
if ($lines.Count -lt 140) { throw "Expected >=140 entries in BINARY_PROVENANCE.md, got $($lines.Count)" }

$failures = 0
$verifiedCount = 0
$manifestSet = New-Object 'System.Collections.Generic.HashSet[string]'
foreach ($ln in $lines) {
    if ($ln -match '^\| `([^`]+)` \| [^|]+ \| (\d+) \| .* \| `([0-9a-f]{64})` \|$') {
        $verifiedCount++
        $rel = $Matches[1]
        $expectedSize = [long]$Matches[2]
        $expectedHash = $Matches[3]
        [void]$manifestSet.Add($rel)
        $full = Join-Path $RepoRoot ($rel -replace '/', '\')
        if (!(Test-Path $full)) {
            Write-Error "MISSING: $rel"
            $failures++
            continue
        }
        $actualSize = (Get-Item $full).Length
        $actualHash = (Get-FileHash $full -Algorithm SHA256).Hash.ToLower()
        if ($actualSize -ne $expectedSize -or $actualHash -ne $expectedHash) {
            Write-Host "MISMATCH: $rel (size $actualSize vs $expectedSize, hash $actualHash vs $expectedHash)" -ForegroundColor Red
            $failures++
        }
    }
}

# Exact-set scan: reject any unindexed .so / .so.* / .aar / .jar in main jniLibs, assets/linux, libs, or wrapper
$repoPrefix = $RepoRoot.Path.TrimEnd('\') + '\'
foreach ($scanRel in @("app\app\src\main\jniLibs", "app\app\src\main\assets\linux", "app\app\libs", "app\gradle\wrapper")) {
    $scanDir = Join-Path $RepoRoot $scanRel
    if (Test-Path $scanDir) {
        Get-ChildItem -Path $scanDir -Recurse -File | Where-Object {
            $_.Name -match '\.(so(\.\d+)*|aar|jar)$'
        } | ForEach-Object {
            $relPosix = $_.FullName.Substring($repoPrefix.Length) -replace '\\', '/'
            if (-not $manifestSet.Contains($relPosix)) {
                Write-Host "UNINDEXED BINARY (missing from BINARY_PROVENANCE.md): $relPosix" -ForegroundColor Red
                $failures++
            }
        }
    }
}

if ($failures -gt 0) { throw "Binary provenance check failed with $failures error(s)." }
if ($verifiedCount -lt 140) { throw "Only $verifiedCount fully parsed binary rows verified (expected >=140)." }
Write-Host "OK: Verified $verifiedCount bundled binaries (exact set) against BINARY_PROVENANCE.md" -ForegroundColor Green
