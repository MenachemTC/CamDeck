# AGENTS.md — notes for AI assistants working on CamDeck

Read this before changing code. It records how the project is put together and the mistakes that already cost failed builds. Human-facing docs are in `README.md`.

## What the app is

Single-activity Android app (Kotlin, Jetpack Compose, Material 3), package `com.menachem.camdeck`. Target device: Samsung Galaxy Tab A7 Lite, One UI 6.1, Android 14, landscape, always on, usually the Home app / kiosk. The owner (GitHub `MenachemTC`) tests on that tablet; nobody else runs it. There is no emulator or device in CI, so **"it builds" is the only thing CI proves**. Say so honestly when reporting.

## Build and release pipeline

- Workflow: `.github/workflows/android.yml` (shown as *Android APK*). Every push to `main` without `[skip ci]` in the message builds a signed release APK and publishes a GitHub Release `vX.Y.Z` (`CamDeck-X.Y.Z.apk`).
- On failure the workflow opens an issue **"Build failed: run N"** containing the failed step and the Kotlin/Gradle errors. Read that issue instead of asking the user for logs (Actions logs aren't readable without sign-in). Close stale failure issues after fixing.
- Multi-file changes: push the parts with `[skip ci]` and let only the final commit build. A build takes about 2 minutes; check about every 90 seconds rather than sleeping for long periods.
- When rewriting an existing file by hand, prove the copy is exact: undo your edits on a copy and compare its git blob SHA (`git hash-object`) with the SHA GitHub reports for the file. Push only when they match.
- No Kotlin compiler is available in the assistant sandbox. Review code by reading it carefully: imports, nullability/smart casts, named arguments matching data-class property names, `@Composable` calls only inside composables.
- Toolchain: JDK 17, Android SDK API 36, build-tools 36.0.0, Gradle 8.14. The SDK package `tools` no longer exists; don't add it back to setup steps.
- Signing key: `keystore/camdeck.jks.b64`, reused by every build so updates install in place. Never regenerate it.
- The GitHub tool can only write text files. Binary assets (images) are embedded as Base64 in Kotlin (see `ui/InviteIcon.kt`).

## The upload filter (most important trap)

The tool path used to write files into this repo **replaces web-address host names with the placeholder `<scrubbed-url-domain>`**. It broke `AndroidManifest.xml`, drawable XML namespaces and API endpoints before.

- In Kotlin, build hosts from pieces: `"https://" + listOf("www", "hebcal", "com").joinToString(".")`. Every network call in the app already does this. Do the same in new code.
- Avoid literal web addresses (a scheme followed by a host name) in any file you push, including Markdown: the filter rewrites them there too, and nothing repairs `.md` files.
- `scripts/restore-urls.py` runs first in the workflow and repairs known files (manifest, launcher/notification drawables, `WeatherRepository.kt`, `JewishCalendar.kt`), committing the fix as github-actions ("Restore host names … [skip ci]"). If you add a file that must contain a literal host (XML namespaces), add it to `FIXES` in that script with the hosts in order. The script fails the build if placeholders remain in any `.xml`, `.kt` or `.kts` file.
- After pushing, pull from the repo again before editing further: the bot's restore commit changes files.

## Source map (`app/src/main/java/com/menachem/camdeck/`)

Roles of `player/`, `kiosk/` and `update/` are summarised from their names and past work; open the files before relying on details.

| Path | Role |
|---|---|
| `CamDeckApp.kt`, `AppState.kt` | Application init, activity/touch state |
| `data/Models.kt` | `AppSettings` (one JSON document: `toJson` / `fromJson`), enums such as `ZSource`, `ZNames`, `ZSpot`, `Placement`, `ZField`, `DEFAULT_ZFIELDS`, `CustomEvent` |
| `data/Prefs.kt` | `Prefs.settings` StateFlow, `Prefs.update { it.copy(...) }`, settings migrations (`migrate`) |
| `info/DailyZmanim.kt` | Zmanim from Chabad.org / Hebcal with fallback, cache, 8-day preload, calendar look-ups |
| `info/JewishCalendar.kt` | Hebrew date (`HebrewDate`), Hebcal month data (`HebcalMonth`, `HolidayItem`) |
| `info/WeatherRepository.kt` | Weather from NWS / Google / Open-Meteo, rain-icon sanity rules |
| `info/CalendarRepository.kt`, `info/EventStore.kt` | Tablet calendars + CamDeck's own events (`EventStore.RED`) |
| `info/InviteScanner.kt`, `info/InviteDates.kt` | Invitation photo → vision model → fields; Hebrew date parsing is done locally (ICU), not by the model |
| `player/` | libVLC / ExoPlayer wrappers, stall detection, NOT LIVE logic |
| `kiosk/` | Device-owner admin receivers, keep-alive, watchdog |
| `kiosk/CrashGuard.kt` | Crash history; backs off relaunches (3 s → 30 s → 2 min → 10 min) and starts in safe mode (no Android widgets, red banner) after 3 crashes in 10 min |
| `update/` | In-app updater using GitHub Releases |
| `ui/Dashboard.kt`, `ui/Panels.kt` | Main screen, clock bar, cards and their placement (month card has the invitation Scan button) |
| `ui/ZmanimViews.kt` | Zmanim chips/lines/cards and the Zmanim settings section |
| `ui/Details.kt` | Full-screen weather and big calendar dialogs (day panel with Zmanim toggle and Scan button) |
| `ui/EventDetail.kt` | Google-Calendar-style event card (`EventDetailDialog`): when, Hebrew date, place, notes, repeat, calendar, Edit/Delete for CamDeck events. Opened from the big calendar's day schedule and the Coming up card |
| `ui/InviteIcon.kt` | The gold invitation icon (96 px PNG as Base64) and `InviteScanIcon(size)` |
| `ui/SettingsScreen.kt`, `ui/SettingsComponents.kt`, `ui/WeatherSettings.kt` | Settings; reuse `SettingsCard`, `ChoiceRow`, `SliderRow`, `SwitchRow`, `Hint`, `SectionHeader` |
| `ui/EventEditor.kt`, `ui/InviteScan.kt` | Event editor (review-before-save), scanner UI with in-app front camera (CameraX) |
| `util/EventLog.kt`, `util/NetUtil.kt` | Diagnostics log (`EventLog.log(tag, msg)`), HTTP helpers |
| `util/SunCalc.kt` | Offline sunrise/sunset/tzeis (8.5°) from lat/lon; last fallback for the Hebrew-date rollover and NWS sunrise/sunset |

## Conventions

- Settings live only in `AppSettings`. Add a field with a default, include it in `toJson`/`fromJson`, edit through `Prefs.update`. Renamed values get a migration in `Prefs.migrate` so old installs keep working.
- Secrets (API keys, GitHub token) are excluded from settings export and must never be written to `EventLog`.
- Hebrew text: use `bidiStyle()` for mixed-direction strings; keep gershayim (״ ׳) as typed.
- Every on-screen zman is one `ZField` (key, spot, optional custom label), placed in exactly one spot (clock bar, under the camera, card, or off).
- Zmanim keys are canonical across sources (`alos`, `shma`, `shkiah`, `candles`, `shabbosEnds`, …). `candles` and `shabbosEnds` are *weekly*: the coming one shows all week with its day name. They come from the 8-day preload when the source provides them (Chabad.org does) and fall back to Hebcal's month calendar (which uses `candleMinutes`). The old keys `nextCandles` / `nextHavdalah` are migrated to these.
- Anything that downloads goes through a Mutex or equivalent so older data never overwrites newer data; failures keep the last good data on screen and say it's stale.
- Zmanim highlight rule (`nextToHighlight` in `ui/ZmanimViews.kt`): only the first zman still ahead *today*, plus "Shabbos/Yom Tov ends" while Shabbos/Yom Tov is in progress. Weekly times days away are never highlighted. Views read today's zmanim through `DailyZmanim.current()` so the preload covers an offline midnight.
- Pop-ups use `ReturnWhenIdle` so the camera is never left covered.
- User-facing text is plain English, short, and says where to find things ("Settings → Zmanim").

## Working with the owner

- Wants complete, working changes pushed to `main`, followed by the build result. Don't claim a feature works on the tablet unless they confirmed it.
- Reports bugs from real use (screenshots, Diagnostics log). Treat new evidence as a reason to change the diagnosis.
- Likes dense screens without wasted space, Hebrew options everywhere, and settings grouped by what they affect on screen.
- Lives in Brooklyn, NY (US ZIP for Chabad.org zmanim, US weather sources).
