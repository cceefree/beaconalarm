# Beacon Alarm

Sounds an alarm when a given Bluetooth LE beacon is not heard for a
configurable time (default: 2 minutes). Works on Android 7.0 (API 24) and up.

## How it works
- You enter the beacon's **MAC address** (find it with a BLE scanner app such
  as "nRF Connect" — look for your beacon's name/advertised data).
- A foreground service scans continuously (with a partial wake lock so it
  keeps scanning with the screen off) and records the last time the beacon
  was heard.
- A check every 10 s compares the silence duration to the configured timeout
  (default 120 s). If the beacon has been silent for longer than that, an
  alarm ringtone plays at full volume, the phone vibrates, and the app opens.
- "SILENCE" stops the alarm for 1 minute; if the beacon is still missing it
  alarms again. Monitoring stops only via the Stop button.

## Build the APK

Option A — Android Studio (easiest):
1. Install Android Studio.
2. Open this folder as a project.
3. Build > Build Bundle(s)/APK(s) > Build APK(s).
4. The debug APK lands in app/build/outputs/apk/debug/app-debug.apk.

Option B — command line (no IDE):
1. Install the Android SDK command-line tools and set the ANDROID_HOME
   (or ANDROID_SDK_ROOT) environment variable.
2. Create a local.properties file in this folder containing:
       sdk.dir=/path/to/your/Android/Sdk
3. Run:   gradlew assembleDebug   (Linux/macOS; on Windows use gradlew.bat)
   If you don't have a Gradle wrapper, run once with Android Studio or use:
       gradle wrapper --gradle-version 8.7
4. APK: app/build/outputs/apk/debug/app-debug.apk

## Install on the phone
1. Copy app-debug.apk to the phone (USB, email, Drive…).
2. Enable "Unknown sources" for the app you use to open the APK
   (Settings > Security on Android 7).
3. Open the APK and install.
4. Open "Beacon Alarm", type the beacon MAC, keep 120 seconds, tap
   "Start monitoring", and grant Location + Bluetooth permissions when asked.

## Notes / reliability tips
- Keep Bluetooth on, obviously. The app does not turn it on by itself.
- The foreground-service notification shows how long the beacon has been
  silent; don't swipe it away or Android may kill the service.
- Exclude the app from battery optimisation (Settings > Battery) so Doze
  doesn't delay the checks.
- On Android 7 specifically, scanning in the background is allowed for
  foreground services, which is exactly what this app uses.
- If the beacon advertises only intermittently (many beacons advertise a few
  times per second, but some are much slower), set the timeout accordingly.

## Customisation
- Timeout: edit the "Alarm after seconds without beacon" field (120 = 2 min).
- Matching by MAC is the most reliable; if you prefer to match by iBeacon
  UUID, that requires parsing the scan record — the ScanFilter can be
  extended with setServiceData / manufacturer-data matching instead.

## Build without installing anything (GitHub Actions)
1. Create a free account at https://github.com and a new (public) repository.
2. On the repository page choose "uploading an existing file", then drag-and-drop
   the whole unzipped BeaconAlarm folder into the browser.
3. Commit. The workflow in .github/workflows/android-build.yml runs
   automatically (or go to the Actions tab and press "Run workflow").
4. After ~5-10 minutes, open the finished run and download the
   "app-debug-apk" artifact — that's your APK.
The free GitHub quota is more than enough (a build uses a few minutes).
