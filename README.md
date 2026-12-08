# CamDeck

CamDeck turns an Android tablet into an always-on wall display: one or more live security cameras, with the time, Hebrew date, zmanim, weather and your calendar arranged around them. It was built for a Samsung Galaxy Tab A7 Lite (One UI 6.1, Android 14) showing UniFi Protect RTSP streams, and it replaces an older Raspberry Pi + `stream_monitor.sh` setup. The ideas carried over from the Pi are simple: play RTSP over TCP, wait quietly while the network is down, and restart the stream the moment pictures stop arriving.

Builds come from GitHub Actions. Every push to `main` produces a signed APK under **Releases**, always signed with the same key, so a new version installs over the old one without losing settings. The app also has a built-in updater that installs new releases from this repo.

## What's on the screen

**Cameras.** libVLC is the default player (the same engine `cvlc` used on the Pi); Media3 ExoPlayer is a per-camera alternative. Each camera can have a username and password, an optional low-resolution link for the grid, and a choice of hardware or software decoding. UniFi `rtsps://…:7441/…?enableSrtp` links are converted to plain `rtsp://…:7447/…` automatically, because neither player handles UniFi's encrypted streams well. Several cameras tile automatically; tap one to enlarge it.

**Honest "live" status.** A camera only says LIVE while new pictures are actually reaching the screen. If the picture freezes, a red border and a **NOT LIVE** banner show how long it has been frozen and when the last real picture arrived. Stalled streams reconnect with backoff (2 → 4 → 8 → 16 → 30 s), and a new player is created whenever the screen comes back on, so the feed recovers after the lock button.

**Clock bar.** Time and date above the camera, with the Hebrew date in Hebrew letters or English. The Hebrew date can roll over at shkiah, tzeis or midnight and is marked ליל once it has. Zmanim, the parsha and today's events (in red) can sit in the same bar so no space is wasted.

**Zmanim.** Free, with no key, from Chabad.org (by US ZIP code) or Hebcal (by the weather location). If the chosen source fails, the other one is used and the screen says so. Each zman can be placed next to the time, under the camera (over the video or in a slim line below it), or in its own card, with English or Hebrew names. Times that passed are dimmed and the next one has a countdown. Candle lighting and Shabbos/Yom Tov end show the coming one all week, labelled with its day. Today plus the next seven days are downloaded and kept on the tablet, which is what feeds those weekly times, the calendar's day view, and today's times if the internet is down at midnight.

**Weather.** A compact, Pixel-style card with hourly and daily detail. The source is selectable: US National Weather Service (default, free, no key), Google Weather (needs a key; its free monthly allowance covers CamDeck's use if you set a daily cap), or Open-Meteo. A rain icon only appears when rain is actually likely, not for a trace in the model. Tap the card for the full forecast.

**Calendar and events.** A month card with Hebrew dates, holidays and Rosh Chodesh. Tap it for the big calendar: swipe or use the arrows to change month, tap a day for its holidays, events, and a **Zmanim** button that lists that day's times. Events come from the tablet's calendars and from CamDeck's own event list (shown in red, optionally next to the clock).

**Invitation scanner.** Tap the gold invitation icon on the month card or in the big calendar, take a photo of an invitation with the tablet's front camera (in the app) or pick one, and a vision AI model reads it. Hebrew, English and mixed invitations are supported. The AI only copies the date as printed; CamDeck converts Hebrew dates itself with the same calendar code the clock uses, moves ליל / מוצאי events to the evening before, and flags anything that doesn't add up. Nothing is saved until you check it in the event editor. You supply your own API key (Google Gemini or OpenRouter; OpenRouter's model list puts free models first). Keys and photos are left out of settings exports.

**Layout.** Cards can go beside, above or below the camera, or be hidden, and each card's size can be adjusted. Real Android widgets can be added too.

## Keeping it running

CamDeck can be the Home app, starts on boot, runs a foreground keep-alive service with a Wi-Fi lock, and comes back to the front if another app stays open. A crash relaunches it, and a watchdog alarm checks it is still running. It runs fullscreen with the screen kept on, can dim on a night schedule, and locks Settings behind a PIN. Settings close after a few idle minutes, and pop-ups close themselves so the camera is never left covered. Everything is logged under Settings → Diagnostics.

Data refreshes on its own and again as soon as Wi-Fi returns. Zmanim are checked every minute, a new day's times load right after midnight, and a failed download keeps the last good times on screen marked "not updated".

## Install

1. On the tablet, open the latest release in this repo and download `CamDeck-x.y.z.apk`. The repo is private, so you need to be signed in to GitHub, or download it on a PC and copy it over USB.
2. Allow your browser or file manager to install unknown apps when prompted, then install.
3. Open CamDeck → Settings → **Cameras** → *Add camera*, and paste the stream link, e.g. `rtsp://10.0.0.1:7447/<stream id>`. A UniFi `rtsps://` link can be pasted as-is.

## Make it survive reboots and One UI (do these once)

Open Settings → **Always on**. Each line has a status dot and a button that goes straight to the right system screen.

1. **Use CamDeck as the Home app.** This is the most important step. Android opens the Home app after every boot and after the Home button, so nothing has to "launch" CamDeck. To reach other apps, use *Use other apps for 10 min* (PIN protected).
2. **Display over other apps**, so CamDeck can bring itself back after a crash or when another app covers it.
3. **Battery: Unrestricted.**
4. **Samsung: Never sleeping apps.** Battery → Background usage limits → Never sleeping apps → add CamDeck. Also consider turning off *Put unused apps to sleep*.
5. **Don't pause app if unused** (Android's auto-revoke).
6. **Notification permission**, so the keep-alive notice can show.
7. In Samsung Settings, set **Screen lock type → None** (or Swipe), so the display can come up after a reboot without a PIN.

For a tablet plugged in 24/7, turn on Battery → More battery settings → **Protect battery** (stops charging at 85%) if your One UI build has it. A constant 100% charge is what makes old tablets' batteries swell.

### Why One UI closes apps

Android sorts apps into *standby buckets* by how recently you used them, and Samsung adds its own **Sleeping** and **Deep sleeping** lists on top: an app unopened for about three days can be put to sleep, which blocks its jobs, alarms and foreground services, and after roughly sixteen days it may only run while on screen. Memory pressure kills background processes outright, and after a reboot nothing reopens an ordinary app. A visible activity with the screen kept on counts as "in use", so the real dangers are reboots, being left in the background, and the sleep lists. Being the Home app fixes the first two; Never sleeping, Unrestricted battery and the foreground service fix the third.

## Optional: true kiosk mode (device owner)

Device owner lets CamDeck pin itself after every boot with no prompt, stay the Home app, and keep the screen on while charging.

1. Remove all accounts from the tablet first (Settings → Accounts and backup → Manage accounts). Android refuses to set a device owner while accounts exist.
2. Enable Developer options → USB debugging, connect to a PC, and run:

   ```
   adb shell dpm set-device-owner com.menachem.camdeck/.kiosk.AdminReceiver
   ```
3. Add your accounts back if you want them.

To undo it, use Settings → Always on → *Remove device owner*, or run:

```
adb shell am broadcast -a com.menachem.camdeck.CLEAR_DEVICE_OWNER -n com.menachem.camdeck/.kiosk.AdminCommandReceiver
```

Other adb escape hatches (only the adb shell can send these):

```
adb shell am broadcast -a com.menachem.camdeck.RESET_PIN  -n com.menachem.camdeck/.kiosk.AdminCommandReceiver
adb shell am broadcast -a com.menachem.camdeck.EXIT_KIOSK -n com.menachem.camdeck/.kiosk.AdminCommandReceiver
```

## How the stream watchdog maps to the old Pi script

| `stream_monitor.sh` | CamDeck |
|---|---|
| `ping` gate before starting VLC | TCP connect to the RTSP port, plus Android's network callback (waits while Wi-Fi is down) |
| `--rtsp-tcp` | "RTSP over TCP" per camera (on by default) |
| `ss … bytes_received` unchanged for 3 checks → restart | VLC's read-bytes/displayed-frames counters (or ExoPlayer's rendered frames) unchanged for *N* seconds → restart |
| fixed 30 s loop | backoff 2 → 30 s, reset after a stable stream |
| `/tmp/stream_monitor.log` | Settings → Diagnostics (shareable, links shortened) |

## Building

**From GitHub:** push to `main`. The *Android APK* workflow builds a signed release. If the build fails, it opens an issue titled "Build failed: run N" with the failing step and the compiler errors, so nobody has to dig through Actions logs. Commits whose message contains `[skip ci]` don't build, which is how multi-part changes are pushed without half-finished builds.

**Locally:** you need JDK 17, the Android SDK (API 36) and Gradle 8.14. Run `python3 scripts/restore-urls.py` once (see below), then `gradle :app:assembleRelease`. The APK is in `app/build/outputs/apk/release/`.

**About `scripts/restore-urls.py`:** some of the tools used to upload code to this repo replace web-address host names with a placeholder. The workflow runs this script before every build to put the real names back and commits the fix. Code that calls web services builds its host names from pieces (for example `listOf("www", "hebcal", "com").joinToString(".")`) so the problem can't happen there.

## Signing key

The first workflow run generated a dedicated signing key and committed it as `keystore/camdeck.jks.b64` (acceptable for a personal, private repo). Every later build reuses it, so each APK updates the previous one in place. To use your own key, add the repository secrets `CAMDECK_KEYSTORE_B64` (base64 of a .jks), `CAMDECK_STORE_PASSWORD` and `CAMDECK_KEY_PASSWORD`, with key alias `camdeck`. Changing the key means uninstalling the old APK once.

## For AI assistants

See [`AGENTS.md`](AGENTS.md): a map of the code, the conventions, and the traps that have bitten earlier changes.

## Licenses and data sources

libVLC is LGPL-2.1 (VideoLAN). Media3 and CameraX are Apache-2.0 (Google). Weather comes from the US National Weather Service, Google Weather or Open-Meteo.com (CC BY 4.0). Jewish calendar data and zmanim come from Hebcal.com (CC BY 4.0) and Chabad.org (an undocumented service that may change without notice).
