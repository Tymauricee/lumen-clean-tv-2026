# Den vorherigen Startbildschirm und Bildschirmschoner zurückholen (die, die install.ps1
# in stock-launcher.txt und stock-screensaver.txt gemerkt hat).
# Lumen bleibt installiert (in der App-Liste) und kann mit install.ps1 wieder aktiviert werden.
#
# Aufruf:                 .\restore.ps1 -Ip <IP-des-Projektors>
# Lumen ganz entfernen:   .\restore.ps1 -Ip <IP-des-Projektors> -Uninstall

param(
    [Parameter(Mandatory = $true)][string]$Ip,
    [switch]$Uninstall
)

$ErrorActionPreference = "Stop"
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { $adb = "adb" }
$dev = "${Ip}:5555"

function Invoke-Adb {
    $out = & $adb -s $dev @args 2>&1
    if ($LASTEXITCODE -ne 0) { throw "adb $($args -join ' ') ist fehlgeschlagen: $out" }
    return $out
}
function Try-Adb([string]$what) {
    $out = & $adb -s $dev @args 2>&1
    if ($LASTEXITCODE -ne 0) { Write-Warning "$what hat nicht geklappt: $out" }
    return $out
}

# Der Startbildschirm von vorher, z. B. "com.google.android.tvlauncher/.MainActivity"
$stockFile = "$PSScriptRoot\stock-launcher.txt"
$stock = if (Test-Path $stockFile) { (Get-Content $stockFile -Raw).Trim() } else { "com.google.android.tvlauncher/.MainActivity" }
$stockPackage = $stock.Split('/')[0]
# Der Bildschirmschoner von vorher; ohne Notiz der von Google
$saverFile = "$PSScriptRoot\stock-screensaver.txt"
$saver = if (Test-Path $saverFile) { (Get-Content $saverFile -Raw).Trim() } else { "com.google.android.backdrop/.Backdrop" }
Write-Host "Stelle wieder her: $stock (Bildschirmschoner: $saver)"

& $adb connect $dev | Out-Null
& $adb -s $dev wait-for-device
if ($LASTEXITCODE -ne 0) { throw "Projektor unter $dev nicht erreichbar." }

Invoke-Adb shell pm enable $stockPackage | Out-Null
Try-Adb "Empfehlungsdienst einschalten" shell pm enable com.google.android.tvrecommendations | Out-Null
Invoke-Adb shell cmd role add-role-holder android.app.role.HOME $stockPackage 0 | Out-Null
Try-Adb "Startbildschirm festlegen" shell cmd package set-home-activity $stock | Out-Null
Try-Adb "Bildschirmschoner" shell settings put secure screensaver_components $saver | Out-Null

if ($Uninstall) { Invoke-Adb uninstall app.lumen.launcher | Out-Null }

Try-Adb "Startbildschirm oeffnen" shell input keyevent KEYCODE_HOME | Out-Null
Write-Host "Der urspruengliche Startbildschirm ist zurueck."
