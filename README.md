# OpenSNCF

**English** · [Русский](README.ru.md) · [Français](README.fr.md)

Android app for SNCF trains: your next train, its platform and delays at a glance, plus a home-screen widget.
Built on official SNCF open data. **No account, no API key, no ads, no tracking.**

## Features

- **My train.** Set your usual route once (for example Vendenheim → Strasbourg). The app shows the next train,
  a countdown, its platform, delays and cancellations, and the following departures. Reverse the direction with one tap.
- **Timetable.** Any two stations, any day and time: a strip of days, quick “morning / midday / evening” buttons
  and a clock picker.
- **Widget** (large or compact): departure → arrival, platform, a live countdown, status (on time / delay /
  cancelled) and the next departures. It switches to the next train exactly at departure time.
  Buttons: find my station by GPS, reverse direction, refresh.
- **Cancellations.** If the next train is cancelled, the app says so and shows the following one instead.
- **Auto direction by GPS** (optional). After your train arrives, the app checks which station of your route
  you are at and reverses the route by itself.
- **Three languages:** English, Russian, French (system language or chosen in the app).
- **Setup wizard** on first launch: language, route, permissions, widget.
- **Warnings at the top** when something prevents the app from working (location off, battery saving…),
  with a “Fix” button.
- **In-app updates** from GitHub releases.

## Install

1. Download the latest `OpenSNCF-x.y.z.apk` from [Releases](https://github.com/CubaSnusik/OpenSNCF/releases).
2. Open it on your phone and allow installing apps from that source.
3. Google Play Protect may warn about an unknown app (it is not on Google Play).
   Tap “More details” → “Install anyway”.

Next versions install from inside the app: a banner appears at the top when an update is available
(checked every 6 hours, or manually in **More → Check for updates**).

Requires Android 8.0 or newer. Works without Google services (for example on Huawei).

## Data

Official SNCF open data from [transport.data.gouv.fr](https://transport.data.gouv.fr):

| What | Source | When it is downloaded |
|---|---|---|
| Timetable (TGV INOUI, OUIGO, Intercités, TER, TER coaches) | GTFS, about 6 MB | every 3 days; then trains are searched offline |
| Delays and cancellations | GTFS-Realtime, about 0.8 MB | only when a train leaves within 3 hours |
| Platforms | SIRI Lite, about 14 MB | for trains within the next hour; over Wi-Fi automatically, over mobile data only if enabled or on demand |

Limitation: only **direct** trains are shown (no connections). All times are Paris time.

## Permissions

All optional; the app explains each one in the setup wizard.

| Permission | Why |
|---|---|
| Location | “I'm here” button: find the nearest station |
| Background location | auto direction while the app is closed |
| Exact alarms | the widget switches to the next train exactly at departure |
| Ignore battery optimization | widget and auto direction keep working in the background |
| Install packages | installing updates of this app from its GitHub releases |

Location is only used on the phone to find the nearest station. Nothing is sent anywhere.

## Build from source

Requirements: JDK 17+, Android SDK (platform 35), Gradle 8.10.

```powershell
gradle assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Release builds are signed with your own key. Create `keystore.properties` in the project root (it is git-ignored):

```properties
storeFile=C:/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Without it the release build stops with an error instead of producing an unsigned APK.

### Publishing a release

1. Increase `versionCode` and `versionName` in `app/build.gradle.kts`, commit and push.
2. Install the [GitHub CLI](https://cli.github.com/) once and run `gh auth login`.
3. Run `.\scripts\release.ps1 -Notes "What's new"`. It builds the APK and creates the `v<versionName>` release.

Keep a backup of the keystore: without the same key, installed apps cannot be updated.

### Tests on real data

```powershell
$env:GTFS_ZIP  = "path\to\Export_OpenData_SNCF_GTFS_NewTripId.zip"
$env:GTFS_RT   = "path\to\sncf-gtfs-rt-trip-updates.pb"
$env:GTFS_SIRI = "path\to\sncf-siri-lite-estimated-timetable.xml"
gradle testDebugUnitTest
```

Tests are skipped when the files are not set. The platform test needs a SIRI file downloaded recently,
since it only covers trains around the current time.

## Project structure

```
app/src/main/java/com/opensncf/app/
  data/     timetable index (GTFS), real time (GTFS-RT), platforms (SIRI), settings, updates, location
  render/   train drawing (shared by the app and the widget)
  widget/   widget, alarms, background work (WorkManager), GPS button
  ui/       Compose screens: train, timetable, more, setup wizard, banners
```

OpenSNCF is an independent project and is not affiliated with SNCF.
