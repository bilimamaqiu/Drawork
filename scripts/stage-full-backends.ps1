param(
    [string]$CacheRoot = "D:\Antigravity\cache\backend_probe",
    [string]$Proxy = ""
)
$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot
$OutDir = Join-Path $RepoRoot "app\app\src\full\jniLibs\arm64-v8a"
New-Item -ItemType Directory -Force -Path $OutDir, $CacheRoot | Out-Null

$curlArgs = @("-fL", "--retry", "3")
if ($Proxy) { $curlArgs = @("-x", $Proxy) + $curlArgs }

# 1. Codex CLI
$codexBin = Join-Path $CacheRoot "codex\package\vendor\aarch64-unknown-linux-musl\bin\codex"
if (!(Test-Path $codexBin)) {
    $codexUrl = (npm.cmd view "@openai/codex@0.178.0-linux-arm64" dist.tarball).Trim()
    $codexTgz = Join-Path $CacheRoot "openai-codex-arm64.tgz"
    & curl.exe @curlArgs -o $codexTgz $codexUrl
    $codexExtract = Join-Path $CacheRoot "codex"
    New-Item -ItemType Directory -Force -Path $codexExtract | Out-Null
    tar -xzf $codexTgz -C $codexExtract
}
Copy-Item $codexBin (Join-Path $OutDir "libcodex_cli.so") -Force

# 2. Antigravity agy CLI (android_arm64)
$agyBin = Join-Path $CacheRoot "agy_android\antigravity"
if (!(Test-Path $agyBin)) {
    $agyJson = (& curl.exe @curlArgs -s "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/android_arm64.json") | ConvertFrom-Json
    $agyTgz = Join-Path $CacheRoot "cli_android_arm64.tar.gz"
    & curl.exe @curlArgs -o $agyTgz $agyJson.url
    $agyExtract = Join-Path $CacheRoot "agy_android"
    New-Item -ItemType Directory -Force -Path $agyExtract | Out-Null
    tar -xzf $agyTgz -C $agyExtract
}
Copy-Item $agyBin (Join-Path $OutDir "libagy_cli.so") -Force

# 3. Claude Code CLI (linux-arm64-musl)
$claudeExtract = Join-Path $CacheRoot "claude_arm64"
$claudeBin = Get-ChildItem $claudeExtract -Recurse -File -Filter "claude" -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName
if (!$claudeBin) {
    $claudeUrl = (npm.cmd view "@anthropic-ai/claude-code-linux-arm64-musl" dist.tarball).Trim()
    $claudeTgz = Join-Path $CacheRoot "claude-arm64-musl.tgz"
    & curl.exe @curlArgs -o $claudeTgz $claudeUrl
    New-Item -ItemType Directory -Force -Path $claudeExtract | Out-Null
    tar -xzf $claudeTgz -C $claudeExtract
    $claudeBin = Get-ChildItem $claudeExtract -Recurse -File -Filter "claude" | Select-Object -First 1 -ExpandProperty FullName
}
Copy-Item $claudeBin (Join-Path $OutDir "libclaude_cli.so") -Force

Get-ChildItem $OutDir | Format-Table Name, Length -AutoSize
