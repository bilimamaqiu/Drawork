param(
    [string]$Proxy = "http://127.0.0.1:7890"
)
$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$OutDir = Join-Path $RootDir "app\app\src\full\jniLibs\arm64-v8a"
$AssetDir = Join-Path $RootDir "app\app\src\full\assets\linux"
$CacheRoot = "D:\Antigravity\cache\v0.3.2_assets"
$TmpDir = "D:\Antigravity\cache\drawork_stage_full"
if (Test-Path $TmpDir) { Remove-Item -Recurse -Force $TmpDir }
New-Item -ItemType Directory -Force -Path $OutDir, $AssetDir, $TmpDir | Out-Null

$CurlArgs = @("-fsSL", "--connect-timeout", "20", "--max-time", "240")
if ($Proxy) { $CurlArgs += @("-x", $Proxy) }
$FastCurl = @("-fsSL", "--connect-timeout", "20", "--max-time", "240")

function Verify-Elf64Arm64([string]$Path) {
    $bytes = [System.IO.File]::ReadAllBytes($Path)
    if ($bytes.Length -lt 20 -or $bytes[0] -ne 0x7F -or $bytes[1] -ne 0x45 -or $bytes[2] -ne 0x4C -or $bytes[3] -ne 0x46 -or $bytes[4] -ne 2 -or $bytes[18] -ne 0xB7) {
        throw "Not ELF64 aarch64: $Path"
    }
    Write-Host ("OK ELF64 aarch64: {0} ({1:N2} MB)" -f (Split-Path -Leaf $Path), ($bytes.Length / 1MB))
}

Write-Host "[1/5] Staging OpenAI Codex CLI (@openai/codex@0.178.0-linux-arm64)..."
$cachedCodex = Join-Path $CacheRoot "libcodex_cli.so"
if (Test-Path $cachedCodex) {
    Copy-Item -Force $cachedCodex "$OutDir\libcodex_cli.so"
} else {
    $codexMeta = (& curl.exe @FastCurl "https://registry.npmmirror.com/@openai/codex/0.178.0-linux-arm64") | ConvertFrom-Json
    & curl.exe @FastCurl -o "$TmpDir\codex.tgz" $codexMeta.dist.tarball
    tar.exe -xzf "$TmpDir\codex.tgz" -C $TmpDir "package/vendor/aarch64-unknown-linux-musl/bin/codex"
    Copy-Item -Force "$TmpDir\package\vendor\aarch64-unknown-linux-musl\bin\codex" $cachedCodex
    Copy-Item -Force $cachedCodex "$OutDir\libcodex_cli.so"
}
Verify-Elf64Arm64 "$OutDir\libcodex_cli.so"

Write-Host "[2/5] Staging Google Antigravity CLI (linux_arm64)..."
$cachedAgy = Join-Path $CacheRoot "libagy_linux_cli.so"
if (Test-Path $cachedAgy) {
    Copy-Item -Force $cachedAgy "$OutDir\libagy_cli.so"
} else {
    $agyMeta = (& curl.exe @CurlArgs "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/linux_arm64.json") | ConvertFrom-Json
    & curl.exe @CurlArgs -o "$TmpDir\agy.tar.gz" $agyMeta.url
    New-Item -ItemType Directory -Force -Path "$TmpDir\agy" | Out-Null
    tar.exe -xzf "$TmpDir\agy.tar.gz" -C "$TmpDir\agy"
    Copy-Item -Force "$TmpDir\agy\antigravity" $cachedAgy
    Copy-Item -Force $cachedAgy "$OutDir\libagy_cli.so"
}
Verify-Elf64Arm64 "$OutDir\libagy_cli.so"

Write-Host "[3/5] Staging Claude Code CLI (@anthropic-ai/claude-code-linux-arm64-musl)..."
$cachedClaude = Join-Path $CacheRoot "libclaude_cli.so"
if (Test-Path $cachedClaude) {
    Copy-Item -Force $cachedClaude "$OutDir\libclaude_cli.so"
} else {
    $claudeMeta = (& curl.exe @FastCurl "https://registry.npmmirror.com/@anthropic-ai/claude-code-linux-arm64-musl/latest") | ConvertFrom-Json
    & curl.exe @FastCurl -o "$TmpDir\claude.tgz" $claudeMeta.dist.tarball
    New-Item -ItemType Directory -Force -Path "$TmpDir\claude" | Out-Null
    tar.exe -xzf "$TmpDir\claude.tgz" -C "$TmpDir\claude"
    $claudeBin = Get-ChildItem -Path "$TmpDir\claude" -Recurse -File -Filter "claude" | Select-Object -First 1
    if (-not $claudeBin) { throw "claude binary not found in tarball" }
    Copy-Item -Force $claudeBin.FullName $cachedClaude
    Copy-Item -Force $cachedClaude "$OutDir\libclaude_cli.so"
}
Verify-Elf64Arm64 "$OutDir\libclaude_cli.so"

Write-Host "[4/5] Staging Debian 12 (Bookworm) ARM64 rootfs..."
$cachedRootfs = Join-Path $CacheRoot "debian-bookworm-arm64-rootfs.tar.xz"
if (Test-Path $cachedRootfs) {
    Copy-Item -Force $cachedRootfs "$AssetDir\debian-bookworm-arm64-rootfs.tar.xz"
} else {
    $base = "https://mirrors.tuna.tsinghua.edu.cn/lxc-images/images/debian/bookworm/arm64/default/"
    $ver = (& curl.exe -fsSL $base | Select-String -Pattern '202[0-9]{5}_[0-9]{2}:[0-9]{2}' -AllMatches | ForEach-Object { $_.Matches.Value } | Select-Object -Unique | Select-Object -Last 1)
    & curl.exe -fsSL -o "$AssetDir\debian-bookworm-arm64-rootfs.tar.xz" "$base$ver/rootfs.tar.xz"
}

Write-Host "[5/6] Staging Node.js v26.15.0 Linux ARM64..."
$cachedNode = Join-Path $CacheRoot "node-v26.15.0-linux-arm64.tar.gz"
if (Test-Path $cachedNode) {
    Copy-Item -Force $cachedNode "$AssetDir\node-linux-arm64.tgz"
} else {
    & curl.exe -fsSL -o $cachedNode "https://npmmirror.com/mirrors/node/v26.15.0/node-v26.15.0-linux-arm64.tar.gz"
    Copy-Item -Force $cachedNode "$AssetDir\node-linux-arm64.tgz"
}

Write-Host "[6/6] Staging Official DeepSeek Harness (@deepseek-ai/dsh@latest linux-arm64)..."
$cachedDsh = Join-Path $CacheRoot "dsh-cli-linux.tar.gz"
if (Test-Path $cachedDsh) {
    Copy-Item -Force $cachedDsh "$AssetDir\dsh-cli-linux.tgz"
} else {
    $dshDir = Join-Path $TmpDir "dsh_stage"
    New-Item -ItemType Directory -Force -Path $dshDir | Out-Null
    Push-Location $dshDir
    & npm init -y | Out-Null
    & npm install @deepseek-ai/dsh@latest --os=linux --cpu=arm64 --libc=glibc --registry=https://registry.npmmirror.com --ignore-scripts --no-audit --no-fund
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
