# Rendert eine Lumen-Szene als 4K60-Clip, in Teilen von je 25 Sekunden, jeden in
# einem frischen, unsichtbaren Edge mit eigenem Wegwerf-Profil. Bricht ein Teil ab
# (Edge entlädt Seiten, wenn der Arbeitsspeicher knapp wird), wird nur dieser Teil
# neu gerendert. Jedes Bild wird für seine exakte Zeit berechnet, daher fügen sich
# die Teile nahtlos zusammen; am Ende werden sie ohne Neukodierung verbunden.
#
# Vorher tools/render_server.py starten (siehe README), dann z. B.:
#   .\tools\render_clip.ps1 -Scene aurora -Ffmpeg C:\Tools\ffmpeg\bin\ffmpeg.exe
param(
    [Parameter(Mandatory = $true)][ValidateSet('galaxy', 'aurora')][string]$Scene,
    [Parameter(Mandatory = $true)][string]$Ffmpeg,
    [int]$Seconds = 150,
    [int]$Fps = 60,
    [int]$PartFrames = 1500,
    [int]$Port = 8770,
    [string]$ProfileRoot = $env:TEMP,
    [string]$Edge = "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe"
)
$ErrorActionPreference = 'Stop'
$out = Join-Path (Split-Path $PSScriptRoot -Parent) 'renders'
$ffprobe = Join-Path (Split-Path $Ffmpeg) 'ffprobe.exe'
$total = $Seconds * $Fps
$name = "$Scene-4k60"

# Number of frames in a finished clip; 0 while it is still being written (no index yet).
function Get-Frames([string]$file) {
    $ErrorActionPreference = 'Continue'   # ffprobe complains on a file still being written
    if (-not (Test-Path $file)) { return 0 }
    $n = & $ffprobe -v error -select_streams v:0 -show_entries stream=nb_frames -of csv=p=0 $file 2>$null
    if ($n -match '^\d+$') { return [int]$n } else { return 0 }
}

function Stop-Render([string]$profileDir) {
    # stop this render's browser and its helpers, wait until they are gone, then delete the profile
    for ($i = 0; $i -lt 10; $i++) {
        $procs = @(Get-CimInstance Win32_Process -Filter "Name='msedge.exe'" | Where-Object { $_.CommandLine -like "*$profileDir*" })
        if ($procs.Count -eq 0) { break }
        $procs | ForEach-Object { try { Stop-Process -Id $_.ProcessId -Force -ErrorAction Stop } catch {} }
        Start-Sleep -Seconds 1
    }
    for ($i = 0; $i -lt 5 -and (Test-Path $profileDir); $i++) {
        Remove-Item $profileDir -Recurse -Force -ErrorAction SilentlyContinue
        if (Test-Path $profileDir) { Start-Sleep -Seconds 1 }
    }
}

$parts = @()
for ($from = 0; $from -lt $total; $from += $PartFrames) {
    $to = [Math]::Min($total, $from + $PartFrames)
    $part = "$name.part{0:D2}" -f [int]($from / $PartFrames)
    $file = Join-Path $out "$part.mp4"
    $parts += $file
    for ($try = 1; (Get-Frames $file) -ne ($to - $from); $try++) {
        if ($try -gt 4) { throw "$part ist viermal abgebrochen" }
        $profileDir = Join-Path $ProfileRoot "lumen-render-$part-$try"
        $url = "http://127.0.0.1:$Port/render.html?scene=$Scene&seconds=$Seconds&from=$from&to=$to&name=$part"
        $p = Start-Process -FilePath $Edge -PassThru -ArgumentList @(
            '--headless=new', '--use-angle=d3d11', '--ignore-gpu-blocklist', "--user-data-dir=$profileDir",
            '--no-first-run', '--disable-extensions', '--mute-audio', '--window-size=1280,720',
            '--disable-background-timer-throttling', '--disable-renderer-backgrounding',
            '--disable-backgrounding-occluded-windows', $url)
        "{0:HH:mm:ss}  {1}: Bilder {2}-{3}, Versuch {4}" -f (Get-Date), $part, $from, ($to - 1), $try
        $size = -1; $still = 0
        while ((Get-Frames $file) -ne ($to - $from)) {
            Start-Sleep -Seconds 10
            $now = if (Test-Path $file) { (Get-Item $file).Length } else { 0 }
            if ($now -eq $size) { $still += 10 } else { $still = 0; $size = $now }
            if ($still -ge 90 -or $p.HasExited) { "{0:HH:mm:ss}  {1} abgebrochen, neuer Versuch" -f (Get-Date), $part; break }
        }
        Stop-Render $profileDir
    }
}

# join the parts without re-encoding
$list = Join-Path $out "$name.parts.txt"
$parts | ForEach-Object { "file '" + ($_ -replace '\\', '/') + "'" } | Set-Content -Encoding ascii $list
$final = Join-Path $out "$name.mp4"
& $Ffmpeg -hide_banner -loglevel error -y -f concat -safe 0 -i $list -c copy -tag:v hvc1 -movflags +faststart $final
$n = Get-Frames $final
if ($n -ne $total) { throw "$name.mp4 hat $n statt $total Bildern" }
Remove-Item $list
$parts | ForEach-Object { Remove-Item $_ }
"{0:HH:mm:ss}  fertig: {1} ({2} Bilder, {3:N0} MB)" -f (Get-Date), $final, $n, ((Get-Item $final).Length / 1MB)
