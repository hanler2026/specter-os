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
    docker run --rm --privileged -v "${RepoRoot}:/workspace" specter-os-builder
    exit $LASTEXITCODE
}

if ($hasWsl) {
    Write-Host "WSL2 detected! Running os/build.sh inside WSL..." -ForegroundColor Green
    $wslPath = (wsl wslpath -a ($RepoRoot -replace '\\', '/')).Trim()
    wsl -u root bash -c "apt-get update && apt-get install -y live-build debootstrap squashfs-tools xorriso && cd '$wslPath' && bash os/build.sh"
    exit $LASTEXITCODE
}

Write-Host ""
Write-Host "Neither Docker Desktop nor WSL2 is installed on this Windows PC yet." -ForegroundColor Yellow
Write-Host "You have two fast ways to compile the bootable .iso:" -ForegroundColor White
Write-Host "  1. Cloud Build (Zero install): Push this folder to GitHub -> Actions -> 'Build Specter OS ISO' -> Download .iso" -ForegroundColor Cyan
Write-Host "  2. Local Build on Windows: Run 'wsl --install -d Debian' in an Admin PowerShell, reboot, then re-run this script." -ForegroundColor Cyan
exit 1
