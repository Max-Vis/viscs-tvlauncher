# Builds the Dock launcher and installs it on the TV.
# Usage: powershell -ExecutionPolicy Bypass -File build-and-install.ps1 [-Device 192.168.178.28:5555] [-NoInstall]
param(
    [string]$Device = '192.168.178.28:5555',
    [switch]$NoInstall
)
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = (Get-ChildItem 'C:\Program Files\Microsoft' -Directory -Filter 'jdk-17*' | Select-Object -Last 1).FullName
$gradle = "$env:LOCALAPPDATA\Gradle\gradle-8.11.1\bin\gradle.bat"
$adb = "$env:LOCALAPPDATA\Microsoft\WinGet\Packages\Google.PlatformTools_Microsoft.Winget.Source_8wekyb3d8bbwe\platform-tools\adb.exe"

Push-Location $PSScriptRoot
try {
    & $gradle --no-daemon -q assembleDebug
    if ($LASTEXITCODE -ne 0) { throw "Build failed" }
    $apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'
    Write-Host "Built: $apk"
    if ($NoInstall) { return }

    & $adb connect $Device | Out-Null
    & $adb -s $Device install -r -g $apk
    if ($LASTEXITCODE -ne 0) { throw "Install failed" }
    Write-Host "Installed on $Device"
}
finally {
    Pop-Location
}
