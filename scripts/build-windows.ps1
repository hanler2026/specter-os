# Specter OS — Windows ISO Build Helper
# Automatically uses Docker Desktop or WSL2 if available.

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path "$PSScriptRoot\..").Path

Write-Host "=== Specter OS ISO Builder (Windows) ===" -ForegroundColor Cyan

$hasDocker = Get-Command docker -ErrorAction SilentlyContinue
$hasWsl = $false
try {
    $wslCheck = wsl -l -q 2>&1
    if ($LASTEXITCODE -eq 0 -and ($wslCheck -join "").Trim().Length -gt 0) {
        $hasWsl = $true
    }
} catch {}

if ($hasDocker) {
    Write-Host "Docker detected! Building Specter OS ISO inside a privileged Debian live-build container..." -ForegroundColor Green
    docker build -t specter-os-builder -f "$RepoRoot\Dockerfile.builder" "$RepoRoot"
    if ($LASTEXITCODE -ne 0) {
        Write-Host "Docker could not build the live-build environment." -ForegroundColor Red
        exit $LASTEXITCODE
    }
    docker run --rm --privileged -v "${RepoRoot}:/workspace" specter-os-builder
    exit $LASTEXITCODE
}

if ($hasWsl) {
    Write-Host "WSL2 detected! Staging the source inside the Linux filesystem before building..." -ForegroundColor Green
    $wslPath = (wsl wslpath -a ($RepoRoot -replace '\\', '/')).Trim()
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($wslPath)) {
        Write-Host "WSL could not resolve the repository path. Set a default WSL distribution and retry." -ForegroundColor Red
        exit 1
    }
    wsl -u root -- bash -lc "bash '$wslPath/scripts/build-wsl.sh' '$wslPath'"
    exit $LASTEXITCODE
}

Write-Host ""
Write-Host "Neither Docker Desktop nor WSL2 is installed on this Windows PC yet." -ForegroundColor Yellow
Write-Host "You have two fast ways to compile the bootable .iso:" -ForegroundColor White
Write-Host "  1. Cloud Build: push the branch to GitHub, then run 'Build Specter OS Prototype ISO' from the Actions tab." -ForegroundColor Cyan
Write-Host "  2. Local Build: install WSL2 with Debian, open it once, then re-run this script." -ForegroundColor Cyan
exit 1
