$ErrorActionPreference = "Stop"

$projectRoot = (Resolve-Path -LiteralPath $PSScriptRoot).Path
$packagePath = Join-Path $projectRoot "package.json"
$lockPath = Join-Path $projectRoot "package-lock.json"

if (-not (Test-Path -LiteralPath $packagePath -PathType Leaf)) {
    throw "Cannot build Wall Street Edge: package.json is missing from $projectRoot."
}

$package = Get-Content -LiteralPath $packagePath -Raw | ConvertFrom-Json
if (-not $package.scripts -or -not $package.scripts.dist) {
    throw "Wall Street Edge is not build-ready: package.json has no dist script. Add pinned Electron/electron-builder dependencies and a lockfile before packaging."
}
if (-not (Test-Path -LiteralPath $lockPath -PathType Leaf)) {
    throw "Wall Street Edge is not build-ready: package-lock.json is required for npm ci."
}
if (-not (Get-Command npm -ErrorAction SilentlyContinue)) {
    throw "npm was not found. Install Node.js and npm, then retry."
}

Push-Location $projectRoot
try {
    & npm ci
    if ($LASTEXITCODE -ne 0) {
        throw "npm ci failed with exit code $LASTEXITCODE."
    }

    & npm run dist
    if ($LASTEXITCODE -ne 0) {
        throw "The Wall Street Edge packaging command failed with exit code $LASTEXITCODE."
    }

    $distDirectory = Join-Path $projectRoot "dist"
    $installer = Get-ChildItem -LiteralPath $distDirectory -File -Filter "*Setup*.exe" -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $installer) {
        throw "The packaging command completed without a Windows Setup executable in $distDirectory."
    }

    Write-Host "Installer created: $($installer.FullName)"
}
finally {
    Pop-Location
}
