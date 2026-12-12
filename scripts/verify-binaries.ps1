$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$Manifest = Join-Path $RepoRoot "BINARY_PROVENANCE.md"
if (!(Test-Path $Manifest)) { throw "Missing BINARY_PROVENANCE.md" }

$lines = Get-Content $Manifest -Encoding UTF8 | Where-Object { $_ -match '^\| `([^`]+)` \| .* \| `([0-9a-f]{64})` \|$' }
if ($lines.Count -lt 130) { throw "Expected >=130 entries in BINARY_PROVENANCE.md, got $($lines.Count)" }

$failures = 0
foreach ($ln in $lines) {
    if ($ln -match '^\| `([^`]+)` \| [^|]+ \| (\d+) \| .* \| `([0-9a-f]{64})` \|$') {
        $rel = $Matches[1]
        $expectedSize = [long]$Matches[2]
        $expectedHash = $Matches[3]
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
if ($failures -gt 0) { throw "Binary provenance check failed with $failures error(s)." }
Write-Host "OK: Verified $($lines.Count) bundled binaries against BINARY_PROVENANCE.md" -ForegroundColor Green
