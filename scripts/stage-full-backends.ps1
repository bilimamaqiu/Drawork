param(
    [string]$Proxy = "http://127.0.0.1:7890"
)
$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$LockFile = Join-Path $PSScriptRoot "full-backends-lock.json"
if (!(Test-Path $LockFile)) { throw "Missing lockfile: $LockFile" }
$Lock = Get-Content $LockFile -Raw -Encoding UTF8 | ConvertFrom-Json

$OutDir = Join-Path $RootDir "app\app\src\full\jniLibs\arm64-v8a"
$AssetDir = Join-Path $RootDir "app\app\src\full\assets\linux"
$CacheRoot = "D:\Antigravity\cache\v0.3.2_assets"
$TmpDir = "D:\Antigravity\cache\drawork_stage_full"
if (Test-Path $TmpDir) { Remove-Item -Recurse -Force $TmpDir }
New-Item -ItemType Directory -Force -Path $OutDir, $AssetDir, $TmpDir, $CacheRoot | Out-Null

$CurlArgs = @("-fsSL", "--connect-timeout", "20", "--max-time", "240")
if ($Proxy) { $CurlArgs += @("-x", $Proxy) }
$FastCurl = @("-fsSL", "--connect-timeout", "20", "--max-time", "240")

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

Write-Host "[1/5] Staging OpenAI Codex CLI + code-mode-host + rg (@openai/codex@$($Lock.codex.version))..."
$cachedCodex = Join-Path $CacheRoot "libcodex_cli.so"
$cachedCodexCmh = Join-Path $CacheRoot "libcodex_code_mode_host.so"
$cachedCodexRg = Join-Path $CacheRoot "libcodex_rg.so"
if ((Test-Path $cachedCodex) -and (Test-Path $cachedCodexCmh) -and (Test-Path $cachedCodexRg)) {
    Copy-Item -Force $cachedCodex "$OutDir\libcodex_cli.so"
    Copy-Item -Force $cachedCodexCmh "$OutDir\libcodex_code_mode_host.so"
    Copy-Item -Force $cachedCodexRg "$OutDir\libcodex_rg.so"
} else {
    & curl.exe @CurlArgs -o "$TmpDir\codex.tgz" $Lock.codex.tarball
    Verify-SriSha512 "$TmpDir\codex.tgz" $Lock.codex.integrity
    tar.exe -xzf "$TmpDir\codex.tgz" -C $TmpDir `
        "package/vendor/aarch64-unknown-linux-musl/bin/codex" `
        "package/vendor/aarch64-unknown-linux-musl/bin/codex-code-mode-host" `
        "package/vendor/aarch64-unknown-linux-musl/codex-path/rg"
    Copy-Item -Force "$TmpDir\package\vendor\aarch64-unknown-linux-musl\bin\codex" $cachedCodex
    Copy-Item -Force "$TmpDir\package\vendor\aarch64-unknown-linux-musl\bin\codex-code-mode-host" $cachedCodexCmh
    Copy-Item -Force "$TmpDir\package\vendor\aarch64-unknown-linux-musl\codex-path\rg" $cachedCodexRg
    Copy-Item -Force $cachedCodex "$OutDir\libcodex_cli.so"
    Copy-Item -Force $cachedCodexCmh "$OutDir\libcodex_code_mode_host.so"
    Copy-Item -Force $cachedCodexRg "$OutDir\libcodex_rg.so"
}
Verify-Elf64Arm64 "$OutDir\libcodex_cli.so"
Verify-Elf64Arm64 "$OutDir\libcodex_code_mode_host.so"
Verify-Elf64Arm64 "$OutDir\libcodex_rg.so"

Write-Host "[2/5] Staging Google Antigravity CLI (v$($Lock.agy.version), linux_arm64)..."
$cachedAgy = Join-Path $CacheRoot "libagy_linux_cli.so"
if (Test-Path $cachedAgy) {
    Copy-Item -Force $cachedAgy "$OutDir\libagy_cli.so"
} else {
    & curl.exe @CurlArgs -o "$TmpDir\agy.tar.gz" $Lock.agy.tarball
    Verify-HexHash "$TmpDir\agy.tar.gz" "SHA512" $Lock.agy.sha512
    New-Item -ItemType Directory -Force -Path "$TmpDir\agy" | Out-Null
    tar.exe -xzf "$TmpDir\agy.tar.gz" -C "$TmpDir\agy"
    Copy-Item -Force "$TmpDir\agy\antigravity" $cachedAgy
    Copy-Item -Force $cachedAgy "$OutDir\libagy_cli.so"
}
Verify-Elf64Arm64 "$OutDir\libagy_cli.so"
Remove-Item -Force -ErrorAction SilentlyContinue "$OutDir\libclaude_cli.so"

Write-Host "[3/5] Staging Debian 12 (Bookworm) ARM64 rootfs..."
$cachedRootfs = Join-Path $CacheRoot "debian-bookworm-arm64-rootfs.tar.xz"
if (Test-Path $cachedRootfs) {
    Copy-Item -Force $cachedRootfs "$AssetDir\debian-bookworm-arm64-rootfs.tar.xz"
} else {
    $base = "https://mirrors.tuna.tsinghua.edu.cn/lxc-images/images/debian/bookworm/arm64/default/"
    $ver = (& curl.exe -fsSL $base | Select-String -Pattern '202[0-9]{5}_[0-9]{2}:[0-9]{2}' -AllMatches | ForEach-Object { $_.Matches.Value } | Select-Object -Unique | Select-Object -Last 1)
    & curl.exe -fsSL -o "$TmpDir\debian.SHA256SUMS" "$base$ver/SHA256SUMS"
    $expectedSha = ((Get-Content "$TmpDir\debian.SHA256SUMS" | Where-Object { $_ -match 'rootfs\.tar\.xz$' } | Select-Object -First 1) -split '\s+')[0]
    if (-not $expectedSha) { throw "Missing expected SHA256 for Debian rootfs.tar.xz" }
    & curl.exe -fsSL -o $cachedRootfs "$base$ver/rootfs.tar.xz"
    Verify-HexHash $cachedRootfs "SHA256" $expectedSha
    Copy-Item -Force $cachedRootfs "$AssetDir\debian-bookworm-arm64-rootfs.tar.xz"
}

Write-Host "[4/5] Staging Node.js $($Lock.node.version) Linux ARM64..."
$cachedNode = Join-Path $CacheRoot "node-$($Lock.node.version)-linux-arm64.tar.gz"
if (!(Test-Path $cachedNode)) {
    & curl.exe @FastCurl -o $cachedNode "https://npmmirror.com/mirrors/node/$($Lock.node.version)/node-$($Lock.node.version)-linux-arm64.tar.gz"
}
Verify-HexHash $cachedNode "SHA256" $Lock.node.sha256
Copy-Item -Force $cachedNode "$AssetDir\node-linux-arm64.tgz"

Write-Host "[5/5] Staging Official DeepSeek Harness (@deepseek-ai/dsh@$($Lock.dsh.version) linux-arm64)..."
$cachedDsh = Join-Path $CacheRoot "dsh-cli-linux.tar.gz"
if (Test-Path $cachedDsh) {
    Copy-Item -Force $cachedDsh "$AssetDir\dsh-cli-linux.tgz"
} else {
    & curl.exe @CurlArgs -o "$TmpDir\dsh-pkg.tgz" $Lock.dsh.tarball
    Verify-SriSha512 "$TmpDir\dsh-pkg.tgz" $Lock.dsh.integrity
    $dshDir = Join-Path $TmpDir "dsh_stage"
    New-Item -ItemType Directory -Force -Path $dshDir | Out-Null
    Push-Location $dshDir
    & npm init -y | Out-Null
    & npm install "$TmpDir\dsh-pkg.tgz" --os=linux --cpu=arm64 --libc=glibc --registry=https://registry.npmmirror.com --ignore-scripts --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { Pop-Location; throw "npm install @deepseek-ai/dsh failed" }
    Get-ChildItem -Path "$dshDir\node_modules" -Recurse -Include '*.map','*.ts' -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -notlike '*.d.ts' } | Remove-Item -Force -ErrorAction SilentlyContinue
    Get-ChildItem -Path "$dshDir\node_modules" -Recurse -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^(darwin-|win32-|linux-x64)' } | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
    @("$dshDir\node_modules\@deepseek-ai\libreoffice-kit-linux-arm64-glibc", "$dshDir\node_modules\sherpa-onnx-linux-arm64") | ForEach-Object { if (Test-Path $_) { Remove-Item -Recurse -Force $_ } }
    Pop-Location
    tar.exe -czf $cachedDsh -C $dshDir node_modules package.json
    Copy-Item -Force $cachedDsh "$AssetDir\dsh-cli-linux.tgz"
}
Remove-Item -Force -ErrorAction SilentlyContinue "$AssetDir\node-linux-arm64.tar.gz","$AssetDir\dsh-cli-linux.tar.gz"

Remove-Item -Recurse -Force $TmpDir
Get-ChildItem $OutDir, $AssetDir | Select-Object Name, Length, @{N='MB';E={[math]::Round($_.Length/1MB,2)}}
