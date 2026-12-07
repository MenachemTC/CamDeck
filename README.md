# CamDeck

An always-on camera display for an Android tablet, built for a Samsung Galaxy Tab A7 Lite (One UI 6.1, Android 14) showing a UniFi Protect RTSP stream. It replaces the old Raspberry Pi + `stream_monitor.sh` setup and keeps the same ideas: RTSP over TCP, wait quietly while the network is down, and restart the stream when no new data arrives.

Builds come from GitHub Actions. Every push to `main` produces a signed APK under **Releases**, always signed with the same key, so new versions install over old ones without losing settings.

## What it does

- **Plays RTSP with open-source engines it doesn't rebuild.** libVLC (the same engine `cvlc` used on the Pi) is the default. Media3 ExoPlayer is a per-camera alternative.
- **Recovers on its own.** It checks the port is reachable before it connects, detects stalls when video stops arriving, and retries with backoff (2 → 4 → 8 → 16 → 30 s). It waits for Wi-Fi instead of looping, and can do a preventive refresh every few hours. Everything is logged in Settings → Diagnostics.
- **Grows to multiple cameras.** Add more streams and they tile automatically. Tap a tile to enlarge it. Each camera can have an optional low-resolution URL for the grid.
- **Has an info panel.** It shows a clock, optional Hebrew date, weather from Open-Meteo (no key, no ads, no tracking), upcoming calendar events from the tablet's calendars, and optional Shabbos/Yom Tov times from Hebcal. Any real Android widget, such as Samsung Calendar or Google weather, can also be placed in the panel.
- **Starts on boot and stays in front.** It can be the Home app, starts on boot, runs a foreground keep-alive service with a Wi-Fi lock, and returns to the display automatically if another app stays open. A crash relaunches it, and a periodic watchdog alarm checks it is still running. Optional device-owner kiosk mode re-pins it after every reboot.
- **Works as a kiosk.** It runs fullscreen with the screen kept on, shows over the lock screen, can dim on a night schedule, and locks Settings behind a PIN. Settings close after 3 idle minutes, and you can export and import your configuration.

## Install

1. On the tablet, open the latest release in this repo and download `CamDeck-x.y.z.apk`. The repo is private, so you need to be signed in to GitHub. Alternatively, download it on a PC and copy it over USB.
2. Allow your browser or file manager to install unknown apps when prompted, then install.
3. Open CamDeck → Settings → **Cameras** → *Add camera*, and paste the stream URL, e.g. `rtsp://10.0.0.1:7447/<stream id>`. If you copied the `rtsps://…:7441/…?enableSrtp` link from UniFi Protect, tap the convert button.

## Make it survive reboots and One UI (do these once)

Open Settings → **Always on**. Each line has a status dot and a button that goes straight to the right system screen.

1. **Use CamDeck as the Home app.** This is the most important step. Android itself opens the Home app after every boot and after the Home button, so nothing has to "launch" CamDeck. To reach other apps, use *Use other apps for 10 min* (PIN protected).
2. **Display over other apps.** This lets CamDeck bring itself back from the background after a crash, or when another app covers it.
3. **Battery: Unrestricted.**
4. **Samsung: Never sleeping apps.** Go to Battery → Background usage limits → Never sleeping apps → add CamDeck. Also consider turning off *Put unused apps to sleep*.
5. **Don't pause app if unused** (Android's auto-revoke).
6. **Notification permission**, so the keep-alive notice can show.
7. In Samsung Settings: set **Screen lock type → None** (or Swipe), so the display can come up after a reboot without a PIN. If you enabled scheduled auto-restart, CamDeck now handles it.

Strongly recommended for a tablet that is plugged in 24/7: Battery → More battery settings → **Protect battery** (stops charging at 85%), if your One UI build has it. Constant 100% charge is what makes old tablets' batteries swell.

### Why One UI closes apps

One UI layers several systems on top of Android:

- Android sorts apps into *standby buckets* (Active, Working set, Frequent, Rare, Restricted) based on how recently you actually used them. The Diagnostics/Always-on screen shows CamDeck's current bucket.
- Samsung adds its own **Sleeping** and **Deep sleeping** lists. An app that hasn't been opened for about 3 days and uses background battery can be put to sleep, which blocks jobs, alarms and foreground services. After roughly 16 days unused it can go into deep sleep, where it only runs while it's on screen.
- When memory is tight, background processes are killed outright.
- After a reboot, nothing reopens an ordinary app.

An activity that is visible with the screen kept on counts as "in use". The real failures are a reboot (nothing reopens it), being left in the background (it becomes a kill target), and Samsung's sleep lists. The Home-app setting fixes the first two. Never sleeping, Unrestricted battery and the foreground service fix the third.

## Optional: true kiosk mode (device owner)

Device owner lets CamDeck pin itself after every boot with no prompt. It also stays the Home app and keeps the screen on while charging.

1. Remove all accounts from the tablet first (Samsung and Google): Settings → Accounts and backup → Manage accounts. Android refuses to set a device owner while accounts exist.
2. Enable Developer options → USB debugging, connect to a PC, and run:

   ```
   adb shell dpm set-device-owner com.menachem.camdeck/.kiosk.AdminReceiver
   ```
3. Add your accounts back if you want them.

To undo it, use Settings → Always on → *Remove device owner*, or run:

```
adb shell am broadcast -a com.menachem.camdeck.CLEAR_DEVICE_OWNER -n com.menachem.camdeck/.kiosk.AdminCommandReceiver
```

Other adb escape hatches. Only the adb shell can send these; other apps can't.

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
| `/tmp/stream_monitor.log` | Settings → Diagnostics (shareable, URLs shortened) |

## Signing key

The first workflow run generates a dedicated signing key and commits it as `keystore/camdeck.jks.b64` (fine for a personal, private repo). Every later build reuses it, so each APK updates the previous one in place. To use your own key instead, add these repository secrets: `CAMDECK_KEYSTORE_B64` (base64 of a .jks), `CAMDECK_STORE_PASSWORD` and `CAMDECK_KEY_PASSWORD`. The key alias must be `camdeck`. Changing the key means uninstalling the old APK once.

## Build locally

You need JDK 17, the Android SDK (API 36) and Gradle 8.14. Then run `gradle :app:assembleRelease`. The APK is in `app/build/outputs/apk/release/`.

## Licenses of the parts used

libVLC is LGPL-2.1 (VideoLAN). Media3 is Apache-2.0 (Google). Weather data comes from Open-Meteo.com (CC BY 4.0) and Shabbos times from Hebcal.com (CC BY 4.0).
