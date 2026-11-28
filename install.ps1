# Installs or updates Lumen on an XGIMI Horizon Pro (or another Android TV projector) and makes it the home screen.
# Lumen auf einem XGIMI Horizon Pro (oder einem anderen Android-TV-Projektor) installieren
# oder aktualisieren und als Startbildschirm einrichten.
#
# Voraussetzung am Projektor (einmalig):
#   Einstellungen > Geräteeinstellungen > Info > 7x auf "Build" klicken,
#   dann Geräteeinstellungen > Entwickleroptionen > USB-Debugging einschalten.
#   Die IP-Adresse steht unter Einstellungen > Netzwerk & Internet.
#
# Aufruf:       .\install.ps1 -Ip <IP-des-Projektors>
# Zeitzone:     .\install.ps1 -Ip <IP> -TimeZone Europe/Berlin   (nur falls sie falsch eingestellt ist)
# Rückgängig:   .\restore.ps1 -Ip <IP>

param(
    [Parameter(Mandatory = $true)][string]$Ip,
    [string]$Apk = "$PSScriptRoot\app\build\outputs\apk\release\app-release.apk",
    # Olson-Name wie Europe/Berlin oder Europe/Vienna; leer = Zeitzone nicht anfassen
    [string]$TimeZone = ""
)

$ErrorActionPreference = "Stop"

# Meldungen auf Deutsch, wenn Windows Deutsch spricht, sonst auf Englisch
$german = (Get-UICulture).TwoLetterISOLanguageName -eq 'de'
function T([string]$de, [string]$en) { if ($german) { $de } else { $en } }
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { $adb = "adb" }
$dev = "${Ip}:5555"
$pkg = "app.lumen.launcher"

# adb meldet Fehler nur über den Exit-Code: jeder wichtige Schritt wird geprüft.
function Invoke-Adb {
    $out = & $adb -s $dev @args 2>&1
    if ($LASTEXITCODE -ne 0) { throw (T "adb $($args -join ' ') ist fehlgeschlagen: $out" "adb $($args -join ' ') failed: $out") }
    return $out
}
# Schritte, ohne die Lumen trotzdem läuft: nur eine Warnung.
function Try-Adb([string]$what) {
    $out = & $adb -s $dev @args 2>&1
    if ($LASTEXITCODE -ne 0) { Write-Warning (T "$what hat nicht geklappt: $out" "$what did not work: $out") }
    return $out
}

if (-not (Test-Path $Apk)) {
    throw (T "Keine App gefunden: $Apk (vorher bauen: .\gradlew.bat assembleRelease, oder -Apk <Pfad>)" "No app found: $Apk (build it first with .\gradlew.bat assembleRelease, or pass -Apk <path>)")
}

& $adb connect $dev | Out-Null
Write-Host (T "Falls am Projektor 'USB-Debugging zulassen?' erscheint: 'Immer zulassen' anhaken und OK druecken." "If the projector asks 'Allow USB debugging?': tick 'Always allow' and press OK.")
& $adb -s $dev wait-for-device
if ($LASTEXITCODE -ne 0) { throw (T "Projektor unter $dev nicht erreichbar." "Cannot reach the projector at $dev.") }

# Bisherigen Startbildschirm und Bildschirmschoner merken, bevor Lumen sie ersetzt (für restore.ps1)
$stockFile = "$PSScriptRoot\stock-launcher.txt"
if (-not (Test-Path $stockFile)) {
    $stockHome = (Invoke-Adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME |
        Select-Object -Last 1).ToString().Trim()
    if ($stockHome -notmatch '^[\w.]+/[\w.$]+$' -or $stockHome.StartsWith("$pkg/") -or $stockHome.StartsWith("android/")) {
        $stockHome = "com.google.android.tvlauncher/.MainActivity"   # werkseitiger Startbildschirm
    }
    Set-Content -Path $stockFile -Value $stockHome -Encoding utf8
    Write-Host (T "Bisheriger Startbildschirm: $stockHome" "Previous home screen: $stockHome")
}
$saverFile = "$PSScriptRoot\stock-screensaver.txt"
if (-not (Test-Path $saverFile)) {
    $saver = (Invoke-Adb shell settings get secure screensaver_components).ToString().Trim()
    if ($saver -and $saver -ne "null" -and -not $saver.StartsWith("$pkg/")) { Set-Content -Path $saverFile -Value $saver -Encoding utf8 }
}

Write-Host (T "Installiere Lumen ..." "Installing Lumen ...")
Invoke-Adb install -r $Apk | Out-Null

# Standort fuer das Wetter (die App rundet ihn auf ca. 5 km) und eigene Videos aus einem Ordner "Lumen"
Try-Adb (T "Standort-Berechtigung" "Location permission") shell pm grant $pkg android.permission.ACCESS_COARSE_LOCATION | Out-Null
Try-Adb (T "Speicher-Berechtigung" "Storage permission") shell pm grant $pkg android.permission.READ_EXTERNAL_STORAGE | Out-Null

if ($TimeZone) {
    Try-Adb (T "Automatische Zeitzone aus" "Automatic time zone off") shell settings put global auto_time_zone 0 | Out-Null
    $tz = & $adb -s $dev shell cmd alarm set-timezone $TimeZone 2>&1
    if ($LASTEXITCODE -ne 0 -or "$tz" -match 'Unknown|Error') {
        # aeltere Android-Versionen kennen den Befehl nicht; der Binder-Aufruf passt nur zu Android 11
        $sdk = (Invoke-Adb shell getprop ro.build.version.sdk).ToString().Trim()
        if ($sdk -eq "30") { Try-Adb (T "Zeitzone" "Time zone") shell service call alarm 3 s16 $TimeZone | Out-Null }
        else { Write-Warning (T "Zeitzone bitte in den Einstellungen unter Datum & Uhrzeit setzen." "Please set the time zone in the settings under Date & time.") }
    }
}

# Lumen als Startbildschirm. Der Google-Launcher hat hoehere Prioritaet, deshalb wird er
# deaktiviert (nicht geloescht), ebenso sein Empfehlungs-/Werbedienst, der ohne ihn abstuerzt.
Invoke-Adb shell cmd role add-role-holder android.app.role.HOME $pkg 0 | Out-Null
Try-Adb (T "Google-Launcher deaktivieren" "Disabling the Google launcher") shell pm disable-user --user 0 com.google.android.tvlauncher | Out-Null
Try-Adb (T "Empfehlungsdienst deaktivieren" "Disabling the recommendation service") shell pm disable-user --user 0 com.google.android.tvrecommendations | Out-Null

# Lumen Showcase als Bildschirmschoner (laeuft dann auch, wenn eine andere App offen ist)
Invoke-Adb shell settings put secure screensaver_components "$pkg/.ShowcaseDream" | Out-Null

# Vorgerenderte 4K-Szenen mitnehmen, falls vorhanden; was schon gleich gross drauf ist, bleibt
$clips = Get-ChildItem "$PSScriptRoot\renders\*-4k60.mp4" -ErrorAction SilentlyContinue
if ($clips) {
    $dest = "/sdcard/Android/data/$pkg/files/rendered"
    Invoke-Adb shell mkdir -p $dest | Out-Null
    foreach ($c in $clips) {
        $there = (& $adb -s $dev shell stat -c %s "$dest/$($c.Name)" 2>$null | Select-Object -First 1)
        if ("$there".Trim() -eq "$($c.Length)") { Write-Host (T "$($c.Name) ist schon auf dem Projektor." "$($c.Name) is already on the projector."); continue }
        Write-Host (T "Kopiere $($c.Name) ($([int]($c.Length / 1MB)) MB) ..." "Copying $($c.Name) ($([int]($c.Length / 1MB)) MB) ...")
        Invoke-Adb push $c.FullName "$dest/$($c.Name)" | Out-Null
    }
}

Try-Adb (T "Startbildschirm oeffnen" "Opening the home screen") shell input keyevent KEYCODE_HOME | Out-Null
Write-Host ""
Write-Host (T "Fertig. Lumen ist der Startbildschirm. Rueckgaengig: .\restore.ps1 -Ip $Ip" "Done. Lumen is the home screen. To undo: .\restore.ps1 -Ip $Ip")
