# BYD Pulse

A personal fork of [jasoisjaso/byd-nag-killer](https://github.com/jasoisjaso/byd-nag-killer) for DiLink 5 BYD vehicles (built and tested on an AU BYD Sealion 7, Android 11) that adds a **single-screen split-cockpit Home Launcher** and extra comfort/body controls on top of Nag Killer's core features.

> **Credit:** All core ADAS/DMS silencing, driver profiles, start-up automations, Hot Day Start, trips, charging, battery health, and DiLink 5 `CarAdapterService` binder plumbing come from [@jasoisjaso's `byd-nag-killer`](https://github.com/jasoisjaso/byd-nag-killer). BYD Pulse uses its own package ID (`au.m1ckyb.bydpulse`) and watchdog (`bydpulse_watchdog.sh`) so it installs cleanly alongside `au.jaso.naglab` without clashing.

![BYD Pulse Split-Cockpit Launcher](img/pulse-launcher.png)

## Extra Features in BYD Pulse

On top of everything in `byd-nag-killer` (`v0.10.15`):

- **Split-Cockpit Home Launcher (`LauncherActivity`)**: Replaces BYD's stock home screen with a single-screen dashboard showing SOC %, BYD & real-world range, charging bar, A/C setpoints, sunshade %, 4× live TPMS pressures, 12V battery state, outside temperature, Drive Mode & Regen pills, and Driver switcher. Auto-restores as default Home after DiLink reboots.
- **Comfort & Dynamic Seats**: One-tap **Warm up** / **Cool down** / **All off** scenes plus Driver & Passenger seat heating/ventilation and heated steering wheel controls.
- **Dynamic Body Controls**: Live **Sunshade %** slider + quick **Sunshade**, **Windows** (vent/close), and **Tailgate** controls.
- **Android Auto Now Playing**: Binds directly to `com.ts.androidauto.projectionservice/.AndroidAutoService` (`car.permission.ANDROIDAUTO_APP`) for live playback metadata & transport controls right on the home screen.
- **Standalone "Who's Driving?" Dock Shortcut**: Bundled zero-permission trampoline APK (`au.m1ckyb.bydpulse.driver`, 1-tap install from **Pulse → System**) that stays pinned on BYD's stock dock across app updates and opens the "Who's driving?" overlay on demand — ideal if you stick with the stock launcher and don't want floating bubbles.
- **Local JSON Backup & Restore**: One-tap export/restore of all settings, driver profiles, launcher dock, and trip history to a single JSON file on external storage.
- **ADB Rescue & Dealer Prep Uninstall**: Restores Wireless ADB after reboots and provides a clean one-tap local backup + helper removal + uninstall flow.

![Pulse Hub System Settings](img/pulse-hub-system.png)

## Building from Source

Zero-Gradle shell build using Docker (`cirrusci/android-sdk:33`):

```bash
docker run --rm -v "$PWD:/project" -w /project/app cirrusci/android-sdk:33 bash -c '
BT=$(ls -d /opt/android-sdk-linux/build-tools/* | sort -V | tail -1)
ANDROID_JAR=$(ls /opt/android-sdk-linux/platforms/android-*/android.jar | sort -V | tail -1)
export BT ANDROID_JAR
./build.sh
'
```

Output APK: `app/build/bydpulse.apk` (bundles `driver-shortcut/build/bydpulse-driver.apk` automatically).

## Having an issue?

- **Launcher / BYD Pulse features or enhancements**: Open an issue on the [BYD Pulse issue tracker](https://github.com/m1ckyb/BYDPulse/issues).
- **Core Nag Killer features** (nag silencing, driver profiles, start-up comfort, trips, charging, battery health, etc.): The best place to ask or report is the [byd-nag-killer issue tracker](https://github.com/jasoisjaso/byd-nag-killer/issues).

## Shout @jasoisjaso (byd-nag-killer) a coffee

Nag Killer is free and always will be. If it saves you some grief, a couple of dollars helps keep it going. Tap a link or scan a code with your phone:

👉 **[Shout @jasoisjaso (byd-nag-killer) a coffee](https://github.com/jasoisjaso/byd-nag-killer#shout-me-a-coffee)**

## Disclaimer

Use at your own risk. BYD Pulse is a personal hobby project and is not affiliated with BYD. Always keep your attention on the road and verify active safety systems for yourself.
