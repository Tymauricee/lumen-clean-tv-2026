# Lumen – Startbildschirm für den XGIMI Horizon Pro

[English](README.md) · **Deutsch**

Ein werbefreier Startbildschirm für Android TV, gebaut und getestet auf dem XGIMI Horizon Pro (XK03H, Android 11, Mali-G52). Auf anderen Android-TV-Geräten ab Android 10 sollte er laufen, getestet ist er dort nicht.

**Download:** Die fertige App und die beiden vorgerenderten 4K-Szenen gibt es auf der [Release-Seite](../../releases/latest).

Lumen spricht Deutsch und Englisch. Es richtet sich nach der Systemsprache (Deutsch auf deutsch eingestellten Geräten, sonst Englisch); in den Lumen-Einstellungen lässt sich die Sprache auch fest einstellen.

## Was Lumen kann

**Startbildschirm**
- Live-Hintergrund, auf der Grafikkarte in Echtzeit berechnet: Silk, Kosmos, Tageszeit (echter Sonnenstand und echte Mondphase), Polarlicht, Galaxie.
- Alle Szenen bewegen sich beim Navigieren räumlich mit (Parallax); Silk, Kosmos und Tageszeit nehmen dazu sanft die Farbe der angewählten App an. Sonne und Mond der Tageszeit-Szene gehen in der Dämmerung fließend ineinander über.
- Echte App-Banner (YouTube, Prime Video …). Die angewählte Karte wird etwas größer und leuchtet leicht, die anderen treten zurück. Ruhige Bewegungen ohne Nachfedern.
- Glas-Leiste oben rechts mit einfarbigen Symbolen: Showcase, HDMI-Eingang, Projektor (Trapezkorrektur, Turbo-Helligkeit, Ton, Bildschirmschoner, Datum & Uhrzeit), WLAN, Bluetooth, Einstellungen, Lumen-Einstellungen.
- Öffnet sich ein Menü, wird der Startbildschirm zu Milchglas: Die Karten verschwimmen, die Live-Szene läuft dahinter weiter.
- Uhr mit weich wechselnden Ziffern und ein Wetter-Chip mit dem wichtigsten Hinweis des Tages.
- Leise Klänge beim Navigieren, standardmäßig aus.

**Begrüßung**
- Kommt beim Einschalten (nach mindestens 1 Minute aus) und wenn du nach über 15 Minuten Showcase oder Bildschirmschoner zurückkommst.
- Jedes Mal anders: Der Text passt zu Tageszeit, Wochentag, Wetter und besonderen Tagen (Neujahr, Weihnachten, Silvester; in Deutschland auch Advent und die Feiertage deines Bundeslandes). Mit deinem Namen, wenn du einen einträgst.
- Dazu das Wetter und bis zu drei Hinweise, nach Wichtigkeit sortiert: Gewitter und Sturm, Regen (ab wann, bis wann trocken), Schnee, Glätte, Kälte nach gefühlter Temperatur, Hitze und Badewetter, UV, Nebel, Zeitumstellung (nach der Zeitzone des Geräts), Sternschnuppen-Nächte bei klarem Himmel, Vollmond, Sonnenuntergang. In Deutschland außerdem „Heute einkaufen“ vor Sonn- und Feiertagen und frühe Ladenschlüsse an Heiligabend und Silvester.
- Temperaturen in °F und Wind in mph dort, wo man sie so liest (USA; Wind auch in Großbritannien).

**Standby-Showcase**
- Startet nach 3 Minuten ohne Eingabe (einstellbar) und läuft auch als Android-Bildschirmschoner, wenn eine andere App offen ist.
- Wechselt zwischen Live-Szenen, vorgerenderten 4K-Fassungen von Galaxie und Polarlicht (siehe unten) und **echten 4K-Aufnahmen des James-Webb- und Hubble-Weltraumteleskops** (ESA, CC BY 4.0, der Bildnachweis wird angezeigt). Die 8 Videos (ca. 1 GB) lädt Lumen einmalig im Hintergrund über WLAN, danach laufen sie ruckelfrei vom Gerät. Abschaltbar in den Lumen-Einstellungen.
- Eigene Videos: einfach einen Ordner `Lumen` auf einen USB-Stick legen.
- Jede Taste beendet den Showcase. Tasten, die Lumen selbst nicht braucht, behalten dabei ihre normale Funktion.
- Läuft der Showcase 4 Stunden ohne Eingabe und ist der Projektor so eingestellt, dass er nie von selbst ausgeht, wird das Bild dunkel, bis eine Taste gedrückt wird.

## Bedienung

| Taste | Wirkung |
|---|---|
| Pfeiltasten | navigieren |
| OK | App öffnen / Funktion auslösen |
| OK lange drücken | App-Menü: Favorit an/aus, Verschieben (mit ← →), App-Info, Deinstallieren, Ausblenden |
| Zurück | an den Anfang |
| Menü | Lumen-Einstellungen |

In den **Lumen-Einstellungen** (Glas-Leiste ganz rechts oder Menü-Taste): Hintergrund, Standby-Zeit, Inhalte des Showcase, Begrüßung, dein Name, Ort fürs Wetter (leer = Standort des Projektors; ein Ort, den Open-Meteo nicht kennt, wird nicht gespeichert), Klänge, ausgeblendete Apps und Sprache. Texteingaben speichern mit dem ✓ der Bildschirmtastatur, mit Enter oder mit „Speichern“.

## Installieren

Du brauchst einen Windows-PC mit den [Android Platform-Tools](https://developer.android.com/tools/releases/platform-tools) (für `adb`) im selben Netz wie der Projektor.

1. Am Projektor einmalig USB-Debugging einschalten: *Einstellungen › Geräteeinstellungen › Info*, 7× auf „Build“ klicken, dann *Entwickleroptionen › USB-Debugging*. Die IP-Adresse steht unter *Netzwerk & Internet*.
2. Dieses Repo laden (*Code › Download ZIP*) und die APK von der [Release-Seite](../../releases/latest), oder die App selbst bauen (siehe *Entwicklung*).
3. In PowerShell im Ordner des Repos:

```powershell
.\install.ps1 -Ip <IP-des-Projektors> -Apk <Pfad-zur-APK>
```

Das installiert Lumen, macht es zum Startbildschirm und trägt Lumen Showcase als Bildschirmschoner ein. Der Google-Startbildschirm und sein Empfehlungsdienst werden dafür deaktiviert, nicht gelöscht; was vorher eingestellt war, merkt sich das Skript in `stock-launcher.txt` und `stock-screensaver.txt`. Ohne `-Apk` nimmt es die selbst gebaute App. Steht die Zeitzone falsch, zusätzlich z. B. `-TimeZone Europe/Berlin`. Videos in einem Ordner `renders` im Repo-Ordner kopiert das Skript mit (nur wenn sie neu sind): die beiden 4K-Videos aus dem Release vorher dort hineinlegen.

Rückgängig machen:

```powershell
.\restore.ps1 -Ip <IP-des-Projektors>
```

holt den vorherigen Startbildschirm und Bildschirmschoner zurück; mit `-Uninstall` wird Lumen auch entfernt.

## Datenschutz

- Lumen hat kein Konto, keine Werbung, keine Analyse.
- Wetter von [Open-Meteo](https://open-meteo.com) (kostenlos, ohne Konto). Der Standort des Projektors wird vorher auf etwa 5 km gerundet.
- Die Weltraumvideos kommen direkt von den Servern der ESA (esawebb.org, esahubble.org).
- Dein Name und alle Einstellungen bleiben auf dem Projektor.

## Was die Hardware kann

- Der Projektor gibt 4K aus. Android selbst zeichnet aber jede Oberfläche in 1920×1080, auch die von Google. Videos laufen über eine eigene Hardware-Ebene in echtem 4K. Lumen nutzt das für die Weltraumaufnahmen und die vorgerenderten Szenen.
- Die Grafikeinheit ist ein einzelner Mali-G52-Kern, und sie setzt zusätzlich alle Bildebenen zusammen. Auf dem Gerät gemessen kostet jeder eigene Durchgang in voller HD-Auflösung 3 bis 12 ms von den 16,7 ms, die ein Bild bei 60 fps hat.
- Deshalb rechnet Lumen die Live-Szenen in 960×540 und lässt sie beim Zusammensetzen hochskalieren, was nichts extra kostet. Die weichen Szenen rechnen innen mit 216 bis 405 Zeilen, je nachdem, was 60 fps hält. Gemessen: Galaxie 60 fps in voller 960×540-Auflösung, Polarlicht und Silk 60 fps mit 324 Zeilen.
- Die Galaxie summiert ihr Licht in einem 16-Bit-Gleitkomma-Puffer und wird danach mit der ACES-Kurve abgebildet. So bleibt der helle Kern farbig und strukturiert, statt weiß auszubrennen.
- Während ein Video läuft, zeichnet Lumen keine eigenen Bilder (gemessen: 0 % statt 12 % CPU im Grafik-Thread), und Symbole über dem Video stehen still.

## 4K-Szenen vorrendern (optional)

Im Release liegen sie fertig. Selbst machen: Galaxie und Polarlicht gibt es zusätzlich als echte 4K-Videos (3840×2160, 60 fps, HEVC 10 Bit). Sie laufen über die Video-Ebene des Projektors und ersetzen im Showcase die Live-Versionen. Das Bild bleibt bis zum Encoder in 16-Bit-Gleitkomma und wird als echtes 10-Bit-YUV übergeben; die Farbangaben (BT.709) stehen im Videostrom selbst. Ohne diese Videos zeigt der Showcase die Szenen live.

Dafür brauchst du Python 3, [ffmpeg](https://ffmpeg.org) und Microsoft Edge:

1. `python tools/render_server.py <Repo-Ordner> <ffmpeg.exe> <Repo-Ordner>/renders` starten. Der Server liefert die Shader aus und reicht die Bilder an ffmpeg (x265) weiter. Er nimmt nur Verbindungen von seiner eigenen Seite an.
2. `.\tools\render_clip.ps1 -Scene galaxy -Ffmpeg <ffmpeg.exe>` (bzw. `-Scene aurora`) rendert den Clip in einem unsichtbaren Edge, in Teilen von je 25 Sekunden. Bricht ein Teil ab (Edge entlädt Seiten, wenn der Arbeitsspeicher knapp wird), wird nur dieser Teil wiederholt; am Ende werden die Teile ohne Neukodierung verbunden. Jedes Bild wird für seine exakte Zeit in voller 4K-Auflösung gerendert, mit 120.000 statt 22.000 Sternen. Je nach PC dauert ein Clip 20 bis 40 Minuten.
   - Von Hand geht es auch: `http://127.0.0.1:8770/render.html?scene=galaxy&seconds=150` in Edge oder Chrome öffnen.
   - Testbild statt Video: `render.html?scene=galaxy&t=70&png=test` speichert ein PNG in `renders/`.
3. `install.ps1` kopiert die fertigen Dateien aus `renders/` mit auf den Projektor.

## Entwicklung

- Build: `.\gradlew.bat assembleRelease` (JDK 17, Android SDK 34). Lint bricht bei Fehlern ab (`.\gradlew.bat lintRelease`). Unit-Tests für Himmelsrechnung, Feiertage, Briefing, Begrüßung, Favoriten, Wetter-Parser und Einheiten: `.\gradlew.bat testReleaseUnitTest`.
- Aufbau: `MainActivity` (Startbildschirm, Begrüßung, Showcase-Steuerung), `Overlays` (alles, was darüber aufgeht), `DeviceMenus` (Eingänge, Projektor, WLAN, Bluetooth), `AppActions` (App-Menü), `SceneView` (OpenGL ES 3), `Showcase` (Programm, Videos), `Briefing` (Begrüßung und Hinweise), `Weather`, `Lang` (Deutsch und Englisch, Einheiten).
- Jeder Text auf dem Bildschirm steht als `tr("Deutsch", "English")` im Code; eine weitere Sprache bräuchte dort eine dritte Spalte.
- Die Shader liegen in `app/src/main/assets/shaders/` und werden von der App, von `lab.html` (Browser-Testseite, `?scene=galaxy|aurora|cosmos|dusk|silk`) und von `render.html` identisch benutzt.
- Testbefehle per ADB: `adb shell am broadcast -a app.lumen.launcher.CMD --es cmd "<befehl>"` mit `greet`, `showcase`, `clips`, `home`, `scene:GALAXY`, `act:AURORA` (die 4K-Fassung, falls vorhanden), `live:AURORA` (immer live), `name:Max`, `lang:de` (oder `en`, `auto`), `surface:1920x1080`, `level:0` (Qualitätsstufe festhalten, `level:-1` = automatisch); mehrere mit `;` getrennt. Nur die ADB-Shell darf diese Befehle senden (Berechtigung `DUMP`), andere Apps nicht.
- `adb logcat -s Lumen` zeigt Bildrate und Auflösung der Szenen.

## Rechtliches

- Lumen steht in keiner Verbindung zu XGIMI, Google oder der ESA. Benutzung auf eigene Verantwortung; `restore.ps1` stellt den ursprünglichen Startbildschirm wieder her.
- Weltraumvideos: ESA/Webb und ESA/Hubble, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/); der vollständige Bildnachweis steht im Showcase. Wetterdaten: [Open-Meteo](https://open-meteo.com), CC BY 4.0.
- Der Code steht unter der [MIT-Lizenz](LICENSE).
