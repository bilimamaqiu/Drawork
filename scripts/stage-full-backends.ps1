param(
    [string]$Proxy = $(if ($env:HTTPS_PROXY) { $env:HTTPS_PROXY } elseif ($env:HTTP_PROXY) { $env:HTTP_PROXY } else { "" }),
    [string]$CacheRoot = $(if ($env:DRAWORK_STAGE_CACHE) { $env:DRAWORK_STAGE_CACHE } else { Join-Path ([System.IO.Path]::GetTempPath()) "drawork_stage_cache" })
)
$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$LockFile = Join-Path $PSScriptRoot "full-backends-lock.json"
if (!(Test-Path $LockFile)) { throw "Missing lockfile: $LockFile" }
$Lock = Get-Content $LockFile -Raw -Encoding UTF8 | ConvertFrom-Json

$OutDir = Join-Path $RootDir "app\app\src\full\jniLibs\arm64-v8a"
$AssetDir = Join-Path $RootDir "app\app\src\full\assets\linux"
$TmpDir = Join-Path $CacheRoot "_tmp_stage_full"
if (Test-Path $TmpDir) { Remove-Item -Recurse -Force $TmpDir }
New-Item -ItemType Directory -Force -Path $OutDir, $AssetDir, $TmpDir, $CacheRoot | Out-Null

$CurlArgs = @("-fsSL", "--connect-timeout", "20", "--max-time", "240")
if ($Proxy) { $CurlArgs += @("-x", $Proxy) }
$FastCurl = @("-fsSL", "--connect-timeout", "20", "--max-time", "240")

function Invoke-Checked([string]$Exe, [string[]]$CmdArgs, [string]$Label) {
    & $Exe @CmdArgs
    if ($LASTEXITCODE -ne 0) { throw "$Label failed with exit code $LASTEXITCODE" }
}

function Verify-SriSha512([string]$Path, [string]$ExpectedSri) {
    if (-not $ExpectedSri.StartsWith("sha512-")) { throw "Unsupported SRI: $ExpectedSri" }
    $hashBytes = [System.Security.Cryptography.SHA512]::Create().ComputeHash([System.IO.File]::ReadAllBytes($Path))
    $actual = "sha512-" + [System.Convert]::ToBase64String($hashBytes)
    if ($actual -ne $ExpectedSri) { throw "SRI mismatch for $Path (got $actual, expected $ExpectedSri)" }
    Write-Host "OK SRI sha512: $(Split-Path -Leaf $Path)"
}

function Verify-HexHash([string]$Path, [string]$Algo, [string]$ExpectedHex) {
    $actual = (Get-FileHash $Path -Algorithm $Algo).Hash.ToLower()
    if ($actual -ne $ExpectedHex.ToLower()) { throw "$Algo mismatch for $Path (got $actual, expected $ExpectedHex)" }
    Write-Host "OK ${Algo}: $(Split-Path -Leaf $Path)"
}

function Verify-Elf64Arm64([string]$Path) {
    $bytes = [System.IO.File]::ReadAllBytes($Path)
    if ($bytes.Length -lt 20 -or $bytes[0] -ne 0x7F -or $bytes[1] -ne 0x45 -or $bytes[2] -ne 0x4C -or $bytes[3] -ne 0x46 -or $bytes[4] -ne 2 -or $bytes[18] -ne 0xB7) {
        throw "Not ELF64 aarch64: $Path"
    }
    Write-Host ("OK ELF64 aarch64: {0} ({1:N2} MB)" -f (Split-Path -Leaf $Path), ($bytes.Length / 1MB))
}

function SafeKey([string]$Raw) {
    return ($Raw -replace '[^A-Za-z0-9._-]', '_')
}

Write-Host "[1/5] Staging OpenAI Codex CLI + code-mode-host + rg (@openai/codex@$($Lock.codex.version))..."
$codexKey = SafeKey $Lock.codex.version
$cachedCodexTgz = Join-Path $CacheRoot "codex-$codexKey.tgz"
if (!(Test-Path $cachedCodexTgz)) {
    Invoke-Checked "curl.exe" ($CurlArgs + @("-o", "$TmpDir\codex.tgz", $Lock.codex.tarball)) "curl codex"
    Move-Item -Force "$TmpDir\codex.tgz" $cachedCodexTgz
}
Verify-SriSha512 $cachedCodexTgz $Lock.codex.integrity
Invoke-Checked "tar.exe" @(
    "-xzf", $cachedCodexTgz, "-C", $TmpDir,
    "package/vendor/aarch64-unknown-linux-musl/bin/codex",
    "package/vendor/aarch64-unknown-linux-musl/bin/codex-code-mode-host",
    "package/vendor/aarch64-unknown-linux-musl/codex-path/rg"
) "tar extract codex"
Copy-Item -Force "$TmpDir\package\vendor\aarch64-unknown-linux-musl\bin\codex" "$OutDir\libcodex_cli.so"
Copy-Item -Force "$TmpDir\package\vendor\aarch64-unknown-linux-musl\bin\codex-code-mode-host" "$OutDir\libcodex_code_mode_host.so"
Copy-Item -Force "$TmpDir\package\vendor\aarch64-unknown-linux-musl\codex-path\rg" "$OutDir\libcodex_rg.so"
Verify-Elf64Arm64 "$OutDir\libcodex_cli.so"
Verify-Elf64Arm64 "$OutDir\libcodex_code_mode_host.so"
Verify-Elf64Arm64 "$OutDir\libcodex_rg.so"

Write-Host "[2/5] Staging Google Antigravity CLI (v$($Lock.agy.version), linux_arm64)..."
$agyKey = SafeKey $Lock.agy.version
$cachedAgyTgz = Join-Path $CacheRoot "agy-$agyKey.tar.gz"
if (!(Test-Path $cachedAgyTgz)) {
    Invoke-Checked "curl.exe" ($CurlArgs + @("-o", "$TmpDir\agy.tar.gz", $Lock.agy.tarball)) "curl agy"
    Move-Item -Force "$TmpDir\agy.tar.gz" $cachedAgyTgz
}
Verify-HexHash $cachedAgyTgz "SHA512" $Lock.agy.sha512
New-Item -ItemType Directory -Force -Path "$TmpDir\agy" | Out-Null
Invoke-Checked "tar.exe" @("-xzf", $cachedAgyTgz, "-C", "$TmpDir\agy") "tar extract agy"
Copy-Item -Force "$TmpDir\agy\antigravity" "$OutDir\libagy_cli.so"
Verify-Elf64Arm64 "$OutDir\libagy_cli.so"
Remove-Item -Force -ErrorAction SilentlyContinue "$OutDir\libclaude_cli.so"

Write-Host "[3/5] Staging Debian 12 (Bookworm) ARM64 rootfs..."
$base = if ($Lock.debianRootfs.mirrorBaseUrl) { $Lock.debianRootfs.mirrorBaseUrl } else { $Lock.debianRootfs.baseUrl }
$indexHtml = & curl.exe -fsSL $base
if ($LASTEXITCODE -ne 0) { throw "Failed querying Debian rootfs index at $base" }
$ver = ($indexHtml | Select-String -Pattern '202[0-9]{5}_[0-9]{2}:[0-9]{2}' -AllMatches | ForEach-Object { $_.Matches.Value } | Select-Object -Unique | Select-Object -Last 1)
if (-not $ver) { throw "Unable to determine latest Debian Bookworm ARM64 rootfs timestamp from $base" }
Invoke-Checked "curl.exe" @("-fsSL", "-o", "$TmpDir\debian.SHA256SUMS", "$base$ver/SHA256SUMS") "curl debian SHA256SUMS"
$expectedSha = ((Get-Content "$TmpDir\debian.SHA256SUMS" | Where-Object { $_ -match 'rootfs\.tar\.xz$' } | Select-Object -First 1) -split '\s+')[0]
if (-not $expectedSha) { throw "Missing expected SHA256 for Debian rootfs.tar.xz" }
$cachedRootfs = Join-Path $CacheRoot "debian-bookworm-arm64-$($expectedSha.Substring(0, 12)).tar.xz"
if (!(Test-Path $cachedRootfs)) {
    Invoke-Checked "curl.exe" @("-fsSL", "-o", "$TmpDir\rootfs.tar.xz", "$base$ver/rootfs.tar.xz") "curl debian rootfs"
    Move-Item -Force "$TmpDir\rootfs.tar.xz" $cachedRootfs
}
Verify-HexHash $cachedRootfs "SHA256" $expectedSha
Copy-Item -Force $cachedRootfs "$AssetDir\debian-bookworm-arm64-rootfs.tar.xz"

Write-Host "[4/5] Staging Node.js $($Lock.node.version) Linux ARM64..."
$nodeKey = SafeKey $Lock.node.version
$cachedNode = Join-Path $CacheRoot "node-$nodeKey-linux-arm64.tar.gz"
if (!(Test-Path $cachedNode)) {
    $nodeUrl = if ($Proxy) { $Lock.node.tarball } else { "https://npmmirror.com/mirrors/node/$($Lock.node.version)/node-$($Lock.node.version)-linux-arm64.tar.gz" }
    $nodeCurl = if ($Proxy) { $CurlArgs } else { $FastCurl }
    Invoke-Checked "curl.exe" ($nodeCurl + @("-o", "$TmpDir\node.tar.gz", $nodeUrl)) "curl node"
    Move-Item -Force "$TmpDir\node.tar.gz" $cachedNode
}
Verify-HexHash $cachedNode "SHA256" $Lock.node.sha256
Copy-Item -Force $cachedNode "$AssetDir\node-linux-arm64.tgz"

Write-Host "[5/5] Staging Official DeepSeek Harness (@deepseek-ai/dsh@$($Lock.dsh.version) linux-arm64)..."
$dshKey = SafeKey $Lock.dsh.version
$cachedDshPkg = Join-Path $CacheRoot "dsh-pkg-$dshKey.tgz"
$cachedDsh = Join-Path $CacheRoot "dsh-cli-linux-$dshKey.tgz"
$cachedDshStamp = "$cachedDsh.sri"
if (!(Test-Path $cachedDshPkg)) {
    Invoke-Checked "curl.exe" ($CurlArgs + @("-o", "$TmpDir\dsh-pkg.tgz", $Lock.dsh.tarball)) "curl dsh tarball"
    Move-Item -Force "$TmpDir\dsh-pkg.tgz" $cachedDshPkg
}
Verify-SriSha512 $cachedDshPkg $Lock.dsh.integrity
if ((Test-Path $cachedDsh) -and (Test-Path $cachedDshStamp) -and ((Get-Content $cachedDshStamp -Raw).Trim() -eq $Lock.dsh.integrity)) {
    Copy-Item -Force $cachedDsh "$AssetDir\dsh-cli-linux.tgz"
} else {
    $dshDir = Join-Path $TmpDir "dsh_stage"
    New-Item -ItemType Directory -Force -Path $dshDir | Out-Null
    Push-Location $dshDir
    try {
        & npm init -y | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "npm init failed" }
        & npm install $cachedDshPkg --save-exact --os=linux --cpu=arm64 --libc=glibc --registry=https://registry.npmmirror.com --ignore-scripts --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw "npm install @deepseek-ai/dsh failed" }
        $installedDshVer = (& node -p "require('./node_modules/@deepseek-ai/dsh/package.json').version").Trim()
        if ($installedDshVer -ne $Lock.dsh.version) { throw "DSH version mismatch ($installedDshVer != $($Lock.dsh.version))" }
        Get-ChildItem -Path "$dshDir\node_modules" -Recurse -Include '*.map','*.ts' -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -notlike '*.d.ts' } | Remove-Item -Force -ErrorAction SilentlyContinue
        Get-ChildItem -Path "$dshDir\node_modules" -Recurse -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^(darwin-|win32-|linux-x64)' } | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
        @("$dshDir\node_modules\@deepseek-ai\libreoffice-kit-linux-arm64-glibc", "$dshDir\node_modules\sherpa-onnx-linux-arm64") | ForEach-Object { if (Test-Path $_) { Remove-Item -Recurse -Force $_ } }
    } finally {
        Pop-Location
    }
    Invoke-Checked "tar.exe" @("-czf", "$TmpDir\dsh-cli-linux.tgz", "-C", $dshDir, "node_modules", "package.json") "tar pack dsh"
    Move-Item -Force "$TmpDir\dsh-cli-linux.tgz" $cachedDsh
    Set-Content -Path $cachedDshStamp -Value $Lock.dsh.integrity -NoNewline
    Copy-Item -Force $cachedDsh "$AssetDir\dsh-cli-linux.tgz"
}
Remove-Item -Force -ErrorAction SilentlyContinue "$AssetDir\node-linux-arm64.tar.gz","$AssetDir\dsh-cli-linux.tar.gz"

if (Test-Path $TmpDir) { Remove-Item -Recurse -Force $TmpDir -ErrorAction SilentlyContinue }
Get-ChildItem $OutDir, $AssetDir | Select-Object Name, Length, @{N='MB';E={[math]::Round($_.Length/1MB,2)}}
