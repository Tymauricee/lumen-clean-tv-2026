# Lumen – a home screen for the XGIMI Horizon Pro

**English** · [Deutsch](README.de.md)

An ad-free Android TV home screen, built and tested on the XGIMI Horizon Pro (XK03H, Android 11, Mali-G52). It should run on other Android TV devices from Android 10 on, but it has not been tested there.

**Download:** the ready-made app and the two pre-rendered 4K scenes are on the [Releases page](../../releases/latest).

Lumen speaks English and German. It follows the system language (German on devices set to German, English everywhere else), and the language can also be set in the Lumen settings.

## What Lumen does

**Home screen**
- A live background, computed on the GPU in real time: Silk, Cosmos, Time of day (the real position of the sun and phase of the moon), Aurora, Galaxy.
- All scenes move in depth as you navigate (parallax); Silk, Cosmos and Time of day also take on the color of the selected app. In the Time of day scene, sun and moon blend smoothly at dusk.
- Real app banners (YouTube, Prime Video …). The selected card grows a little and glows softly, the others step back. Calm motion without overshoot.
- A glass bar at the top right with single-color icons: Showcase, HDMI input, Projector (keystone, turbo brightness, sound, screensaver, date & time), Wi-Fi, Bluetooth, Android settings, Lumen settings.
- When a menu opens, the home screen turns to frosted glass: the cards blur, the live scene keeps running behind them.
- A clock with softly rolling digits and a weather chip with the most important note of the day.
- Quiet sounds while navigating, off by default.

**Greeting**
- Appears when you switch on (after at least a minute off) and when you come back after more than 15 minutes of showcase or screensaver.
- Different each time: the text fits the time of day, the weekday, the weather and special days (New Year, Christmas; in Germany also Advent and the public holidays of your state). With your name, if you enter one.
- Then the weather and up to three notes, most important first: thunderstorms and gales, rain (from when, and when it will be dry), snow, icy roads, cold by felt temperature, heat and beach weather, UV, fog, clock changes (by the device's time zone), meteor shower nights with a clear sky, full moon, sunset. In Germany also "shop today" before Sundays and public holidays, and early closing on Christmas Eve and New Year's Eve.
- Temperatures in °F and wind in mph where people read them that way (the US; for wind also the UK).

**Standby showcase**
- Starts after 3 minutes without input (adjustable) and also runs as the Android screensaver while another app is open.
- Alternates between live scenes, pre-rendered 4K versions of Galaxy and Aurora (see below) and **real 4K footage from the James Webb and Hubble space telescopes** (ESA, CC BY 4.0, the credit is shown). Lumen downloads the 8 videos (about 1 GB) once in the background over Wi-Fi; after that they play smoothly from the device. Can be switched off in the Lumen settings.
- Your own videos: put a folder named `Lumen` on a USB stick.
- Any key ends the showcase. Keys Lumen does not use itself keep their normal function.
- If the showcase runs for 4 hours without input and the projector is set to never switch off by itself, the picture goes dark until a key is pressed.

## Controls

| Key | Action |
|---|---|
| Arrow keys | navigate |
| OK | open an app / run a function |
| Hold OK | app menu: favorite on/off, move (with ← →), app info, uninstall, hide |
| Back | back to the start |
| Menu | Lumen settings |

In the **Lumen settings** (the glass bar on the far right, or the Menu key): background, standby time, showcase content, greeting, your name, place for the weather (empty = the projector's location; a place Open-Meteo does not know is not saved), sounds, hidden apps and language. Text fields save with the ✓ of the on-screen keyboard, with Enter or with "Save".

## Install

You need a Windows PC with the [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools) (for `adb`) on the same network as the projector.

1. On the projector, turn on USB debugging once: *Settings › Device Preferences › About*, click "Build" 7 times, then *Developer options › USB debugging*. The IP address is under *Network & Internet*.
2. Download this repository (*Code › Download ZIP*) and the APK from the [Releases page](../../releases/latest), or build the app yourself (see *Development*).
3. In PowerShell, in the repository folder:

```powershell
.\install.ps1 -Ip <projector-IP> -Apk <path-to-the-APK>
```

This installs Lumen, makes it the home screen and sets Lumen Showcase as the screensaver. Google's home screen and its recommendation service are disabled for this, not deleted; the script remembers what was set before in `stock-launcher.txt` and `stock-screensaver.txt`. Without `-Apk` it takes the app you built yourself. If the time zone is wrong, add e.g. `-TimeZone Europe/London`. Videos in a folder `renders` inside the repository folder are copied along (only when they are new): put the two 4K videos from the release there first.

To undo:

```powershell
.\restore.ps1 -Ip <projector-IP>
```

brings back the previous home screen and screensaver; with `-Uninstall`, Lumen is removed as well.

## Privacy

- Lumen has no account, no ads, no analytics.
- Weather from [Open-Meteo](https://open-meteo.com) (free, no account). The projector's location is rounded to about 5 km first.
- The space videos come straight from ESA's servers (esawebb.org, esahubble.org).
- Your name and all settings stay on the projector.

## What the hardware can do

- The projector outputs 4K, but Android itself draws every surface in 1920×1080, Google's too. Videos play on their own hardware plane in real 4K. Lumen uses this for the space footage and the pre-rendered scenes.
- The GPU is a single Mali-G52 core, and it also composes all the layers. Measured on the device, every full-HD pass of its own costs 3 to 12 ms of the 16.7 ms a frame has at 60 fps.
- So Lumen computes the live scenes in 960×540 and lets the compositor scale them up, which costs nothing extra. The soft scenes compute 216 to 405 lines inside, whatever holds 60 fps. Measured: Galaxy at 60 fps in full 960×540, Aurora and Silk at 60 fps with 324 lines.
- The galaxy adds up its light in a 16-bit floating-point buffer and is then mapped with the ACES curve. That keeps the bright core colorful and detailed instead of burning out to white.
- While a video plays, Lumen draws no frames of its own (measured: 0 % instead of 12 % CPU on the GL thread), and icons over the video stay still.

## Pre-rendering the 4K scenes (optional)

The release has them ready. To make them yourself: Galaxy and Aurora also exist as real 4K videos (3840×2160, 60 fps, 10-bit HEVC). They play on the projector's video plane and replace the live versions in the showcase. The picture stays in 16-bit floating point up to the encoder and is handed over as real 10-bit YUV; the color information (BT.709) is in the video stream itself. Without these videos, the showcase shows the scenes live.

You need Python 3, [ffmpeg](https://ffmpeg.org) and Microsoft Edge:

1. Start `python tools/render_server.py <repo-folder> <ffmpeg.exe> <repo-folder>/renders`. The server serves the shaders and passes the frames on to ffmpeg (x265). It only accepts connections from its own page.
2. `.\tools\render_clip.ps1 -Scene galaxy -Ffmpeg <ffmpeg.exe>` (or `-Scene aurora`) renders the clip in an invisible Edge, in parts of 25 seconds each. If a part breaks off (Edge unloads pages when memory runs low), only that part is repeated; at the end the parts are joined without re-encoding. Every frame is rendered for its exact time in full 4K, with 120,000 instead of 22,000 stars. Depending on the PC, a clip takes 20 to 40 minutes.
   - By hand: open `http://127.0.0.1:8770/render.html?scene=galaxy&seconds=150` in Edge or Chrome.
   - A test picture instead of a video: `render.html?scene=galaxy&t=70&png=test` saves a PNG in `renders/`.
3. `install.ps1` copies the finished files from `renders/` to the projector.

## Development

- Build: `.\gradlew.bat assembleRelease` (JDK 17, Android SDK 34). Lint stops on errors (`.\gradlew.bat lintRelease`). Unit tests for sky math, holidays, briefing, greeting, favorites, the weather parser and units: `.\gradlew.bat testReleaseUnitTest`.
- Structure: `MainActivity` (home screen, greeting, showcase control), `Overlays` (everything that opens on top), `DeviceMenus` (inputs, projector, Wi-Fi, Bluetooth), `AppActions` (app menu), `SceneView` (OpenGL ES 3), `Showcase` (program, videos), `Briefing` (greeting and notes), `Weather`, `Lang` (German and English, units).
- Every text on screen is written as `tr("Deutsch", "English")` in the code; another language would need a third column there.
- The shaders live in `app/src/main/assets/shaders/` and are used unchanged by the app, by `lab.html` (browser test page, `?scene=galaxy|aurora|cosmos|dusk|silk`) and by `render.html`.
- Test commands over ADB: `adb shell am broadcast -a app.lumen.launcher.CMD --es cmd "<command>"` with `greet`, `showcase`, `clips`, `home`, `scene:GALAXY`, `act:AURORA` (the 4K version, if present), `live:AURORA` (always live), `name:Max`, `lang:en` (or `de`, `auto`), `surface:1920x1080`, `level:0` (hold a quality level, `level:-1` = automatic); several separated by `;`. Only the ADB shell may send these commands (permission `DUMP`), other apps cannot.
- `adb logcat -s Lumen` shows the frame rate and resolution of the scenes.

## Legal

- Lumen is not affiliated with XGIMI, Google or ESA. Use at your own risk; `restore.ps1` brings back the original home screen.
- Space videos: ESA/Webb and ESA/Hubble, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/); the full credit is shown in the showcase. Weather data: [Open-Meteo](https://open-meteo.com), CC BY 4.0.
- The code is under the [MIT license](LICENSE).
