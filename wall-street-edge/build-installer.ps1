<#
.SYNOPSIS
    Clean-builds the Wall Street Edge Windows installer.

.DESCRIPTION
    This script performs a full clean rebuild:
      [1] Ensures it is run as Administrator.
      [2] Stops stray Node/Electron processes.
      [3] Clears the Electron cache.
      [4] Removes previous node_modules and dist folders.
      [5] Installs exact dependencies using npm ci.
      [6] Builds the installer via npm run dist.
      [7] Logs everything to build-log.txt and prints the installer path.

.REQUIREMENTS
    * PowerShell 5.1+ (built-in on Windows 10/11)
    * Node.js >= 20.x (added to PATH)
    * npm (bundled with Node)
    * electron-builder defined in package.json (already present)

.NOTES
    Run this script from an elevated PowerShell window.
    If you get a permission error, close the window, right-click PowerShell -> "Run as Administrator".
#>

# ---------- [1] Verify Administrator rights ----------
if (-not ([Security.Principal.WindowsPrincipal] [Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltinRole]::Administrator)) {
    Write-Host "`n[!] Please re-run this script from an Administrator PowerShell." -ForegroundColor Yellow
    exit 1
}
Write-Host "`n[+] Running with Administrator privileges." -ForegroundColor Green

# ---------- [2] Define project root ----------
$projectRoot = "C:\Users\Bhavik\Documents\Wall Street Edge"
Set-Location $projectRoot
Write-Host "`n[dir] Project root set to: $projectRoot" -ForegroundColor Cyan

# ---------- [3] Setup logging ----------
$logFile = Join-Path $projectRoot "build-log.txt"
"--- Build started: $(Get-Date) ---" | Out-File -FilePath $logFile -Encoding utf8
function Log {
    param([string]$msg)
    $msg | Tee-Object -FilePath $logFile -Append
    Write-Host $msg
}

# ---------- [4] Kill stray processes ----------
Log "`n[tool] Stopping any running Node/Electron processes..."
Get-Process node, npm, electron -ErrorAction SilentlyContinue |
Stop-Process -Force -ErrorAction SilentlyContinue

# ---------- [5] Clear Electron cache ----------
$electronCache = Join-Path $env:LOCALAPPDATA "electron\Cache"
if (Test-Path $electronCache) {
    Log "[cache] Removing Electron cache at $electronCache ..."
    Remove-Item -Recurse -Force $electronCache -ErrorAction SilentlyContinue
}
else {
    Log "[cache] No Electron cache found - skipping."
}

# ---------- [6] Keep existing node_modules for offline build ----------
$nodeModules = Join-Path $projectRoot "node_modules"
if (Test-Path $nodeModules) {
    Log "[clean] Existing node_modules folder found. Preserving it for offline build."
}
else {
    Log "[clean] node_modules folder not found. Will install in Step 9."
}

# ---------- [7] Delete previous build output ----------
$distFolder = Join-Path $projectRoot "dist"
if (Test-Path $distFolder) {
    Log "[clean] Removing previous build output (dist folder)..."
    Remove-Item -Recurse -Force $distFolder -ErrorAction SilentlyContinue
}

# ---------- [8] Verify Node & npm ----------
Log "`n[check] Checking Node & npm versions..."
$nodeVer = & node -v 2>$null
$npmVer = & npm -v 2>$null
if ($nodeVer -and $npmVer) {
    Log "[+] Node version: $nodeVer"
    Log "[+] npm version : $npmVer"
}
else {
    Log "[-] Node.js or npm not found in PATH. Install from https://nodejs.org"
    exit 1
}

# ---------- [9] Install dependencies ----------
if (Test-Path $nodeModules) {
    Log "`n[build] node_modules already exists. Skipping installation to avoid offline download failures."
} else {
    $packageLock = Join-Path $projectRoot "package-lock.json"
    if (Test-Path $packageLock) {
        Log "`n[build] Installing exact dependency versions (npm ci)..."
        npm ci
    } else {
        Log "`n[build] package-lock.json not found. Installing dependencies via npm install..."
        npm install
    }
    if ($LASTEXITCODE -ne 0) {
        Log "[-] Dependency installation failed (exit code $LASTEXITCODE). Check the log."
        exit $LASTEXITCODE
    }
    Log "[+] Dependencies installed."
}

# ---------- [10] Build the Windows installer ----------
Log "`n[build] Building installer with electron-builder (npm run dist)..."
npm run dist
if ($LASTEXITCODE -ne 0) {
    Log "[-] Build failed (exit code $LASTEXITCODE). See the log for details."
    exit $LASTEXITCODE
}
Log "[+] Build succeeded."

# ---------- [11] Locate the generated package ----------
$package = Get-ChildItem -Path "$projectRoot\dist\*.zip", "$projectRoot\dist\*Setup*.exe" -ErrorAction SilentlyContinue |
           Select-Object -First 1
if ($package) {
    Log "`n[+] Package created at:`n   $($package.FullName)"
}
else {
    Log "`n[-] Package not found in the dist folder. Something went wrong."
    exit 1
}

# ---------- [12] (Optional) Clean up intermediate unpacked folder ----------
# Kept dist/win-unpacked for direct local testing and offline running.
Log "`n[info] Unpacked application is available at: $projectRoot\dist\win-unpacked\"

Log "`n[+] All done! Launch the unpacked app or distribute the packaged file."
Log "--- Build finished: $(Get-Date) ---"
Write-Host "`n[info] Full console output saved to: $logFile" -ForegroundColor Magenta
