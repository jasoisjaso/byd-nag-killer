# Nag Killer: building and internals

## Building it yourself

Needs a Mac or Linux machine with JDK 17+ and adb. No Gradle.

    tools/get-tools.sh            # once, downloads build-tools and android-30.jar from Google
    app/install.sh 192.168.1.50   # build, install, grant permissions, start the helper
    app/test/run.sh               # tests
    tools/get-screen-tools.sh     # once, for the screen check (about 330 MB, needs JDK 17 to 21)
    app/test/screens.sh           # draws every page at the car's screen size and checks nothing is cut off

The first build creates `app/keys/naglab.keystore`. Your own build can't install over the
release APK (different key), so uninstall first.

## How it stays running

BYD force-stops third-party apps when the car turns off, and the screen sometimes reboots
overnight. Two things bring the app back:

* Notification access. Android restarts the app after it's killed or after a reboot. The app
  doesn't read your notifications; this is only the hook.
* A small background script (`naglab_watchdog.sh` in `/data/local/tmp`) that restarts the app
  within a few seconds. If it's gone after a reboot, the app starts it again over the car's own
  debugging connection. If the app dies within a minute of being started 5 times in a row (a
  build that crashes at start), it waits 2 minutes before trying again. BYD's stop at power-off
  doesn't count, and the start at power-on is never held back. It exits by itself about 5
  minutes after the app is uninstalled.

The car's "Disable Autostart" list works by switching off the app's boot receiver, and a BYD
update can add the app to it. The service checks that receiver each time it starts and switches
it back on. The car report shows whether this has happened.

The app keeps its own small event log (`events.log`: what started it, crashes, keep-off backing
off) and the last crash (`last-crash.txt`) in its files folder, because logcat is gone after the
screen reboots. Both go in the car report.

Releases are built with `NK_RELEASE=1 app/build.sh`, which stops unless the APK is signed with
the release key.

## How it talks to the car

DMS: bind `com.ts.appservice.settings/.SettingsService` (action
`com.ts.lib.settings.ISettingsAdapterService`), transact 2 with `"dms"` to get
`com.ts.lib.settings.dms.IDmsSettingsService`. Codes: 2 set DMS, 4 set fatigue, 5 set attention,
6/7/8 read them, 11/12 subscribe/unsubscribe. 0 is off, 1 is on. All three are set because
turning only the master off leaves the other two on.

Everything else: bind `com.ts.appservice.caradapter/.CarAdapterService` (action
`com.ts.lib.caradapter.ICarAdapterService`) and transact 2 with the sub-binder name.

`"assist"` (read and write codes differ):

| | Read | Write |
|---|---|---|
| Lane assist | 11: 0 off, 1 warning, 2 prevent, 3 both | 12: 1 off, 2 warning, 5 prevent, 4 both |
| Speed limit tone | 64: 0 on, 1 off | 65: 2 on, 1 off |
| Over-limit warning | 71 / 72: 1 on | 22: 2 on, 1 off |
| Child detection | 187: 1 standard, 3 delay, 2 off | 185: same |
| Emergency braking | 46: 1 on, 0 off | 47: 2 on, 1 off |
| Cross traffic brake | 53: 1 on, 0 off | 54: 2 on, 1 off |
| Emergency lane keeping | 79 (or 80 on some cars): 1 on, 0 off | 35: 2 on, 1 off |

`"setting"` (`ISettingService`):

| | Read | Write |
|---|---|---|
| Driver seat fan | 354: 1 off, 2 low, 3 high | 358: 1 high, 2 low, 3 off |
| Passenger seat fan | 462: same | 359: same |
| Driver seat heat | 346: 1 off, 2 low, 3 high | 350: 1 high, 2 low, 3 off |
| Passenger seat heat | 459: same | 351: same |
| Rear left seat heat | 348: 1 off, 2 low, 3 high | 352: 1 high, 2 low, 3 off |
| Rear right seat heat | 349: same | 353: same |
| Heated steering wheel on/off | 381: 1 off, 2 on | 382: 1 off, 2 on |
| Heated steering wheel level | 512: 1 low, 2 med, 3 high | 511: same |
| Someone in the passenger / rear left / rear right seat | 75 / 76 / 77: 1 empty, 2 someone | |
| Driver seat to a saved position | | 173 `resetSeatParamsDriver`: 1 or 2 |
| Save the driver seat's position | | 254 `saveSeatParamsAllDriver`: 1 or 2 |
| Regen braking | 19 `getEnergyFeedback`: 2 standard, 3 high | 20 `setEnergyFeedback`: same |
| Steering feel | `getSteerAssis`: 2 comfort, 3 sport | `setSteerAssis`: same |
| Brake feel (Brake assist mode) | 140 `getBrakePedalMode`: 0 comfort, 1 sport | 141 `setBrakePedalMode`: 2 comfort, 1 sport |

Brake feel reads the new value a moment after the write (a read 10 ms later still shows the old
one), so the app reads it back 1.5 s later. The writes are what BYD's own chassis screen sends.

Seat writes are the reverse of reads. 355 and 347 look like the passenger getters but read 0 on
the AU car; the climate app uses 462 and 459. A seat's heat and fan are exclusive.

173 is called "reset" but it's the recall: it's what the Position buttons on the car's own seat
screen send on a tap, and a hold sends 254. Neither answers with a result. A second recall while
the seat is still moving stops it.

`"body"` (`ICarBodyService`): sunshade write 102 `setVoiceCtlSunshadePanelS` 1 = open (reply is
always 0), write 82 `setWindowOpenPercentPanel` 10-100 for part open, read 75
`getWindowOpenPercentPanel` 0-100. Driver seat position reads 596/598/600 (slide, backrest,
height). Drive mode: write 467 `setOperationMode` 1 normal, 2 eco, 3 sport, 4 snow (reply is
always 0), read 5 `getOperationMode` 0-3, one less than the write. The `"drive_mode"` sub-binder
is null on the AU car. Ambient light: write 272 `setIalColor(0, colour 1-127, 1)`, read 269
`getIalColorFront` (assumed to be the same 1-127 scale; not checked on a car yet, the app logs
it after every write).

Hot day start: `"hvac"` A/C on = `start(0)` (what BYD's A/C button sends), read
`getAcStartState` 1 on, 2 off; Max cooling `setAcMaxCoolingState` 1 on, 2 off (on the AU car the
read can say 2 with Max on, so the app judges it by the set temperature and fan). `"body"`
front windows `setWindowOpenPercent*` / `getWindowOpenPercent*` 0-100, lock state
`getDoorLockStatusRightFront` 1 unlocked, 2 locked. Numbers are looked up by name on each car.

Drive mode and regen change how the car drives, so the app only sends them in Park and standing
still (`DriverKeys.parkWrite`), the mode first and the regen 2 s later. The car refuses a regen
change in some drive modes.

`"hvac"` (`IHvacAdapterService`): 18 `getTempratureOut` (int, °C). `getTemperatureSensorValue` on
`"sensor"` stays 0 on the Sealion 7.

The write calls don't say whether the car took the change, so the app reads it back.

All the numbers above are from the AU 2604 firmware. BYD moves them between firmware versions,
so for everything on `CarAdapterService` the app looks each one up by method name in the car's
`/system/framework/ts-framework.jar` and only falls back to these if it can't. The fall-back
list (`AdasClient.BUILT_IN*`) covers the nags, seats and trips. The sunshade, drive mode, regen
and ambient light have no fall-back: on a car whose list can't be read, or that doesn't have the
name, nothing is sent. `DexConstsTest` checks those names against an AU and an EU jar. The DMS
numbers are used as they are.

## The dash's navigation display

Live on the dash needs the dash's navigation display at Full, and the app sets it (`ClusterClient`,
`NagService.navTo`). Bind `com.ts.appservice.cluster/.service.ClusterCoreService`
(`com.ts.lib.cluster.common.IClusterCommService`) and call `sendCommand(16, bundle)` one-way, with
`msgType` 3, `subtype` 3, `DataType` 30 and `mode` 1 off, 2 simple, 3 small, 4 full. That's what
BYD's Instrument settings page sends. `sendCommand`'s number is looked up by name and has no
fall-back.

The service doesn't answer, so the app reads the setting back from `Settings.Global`
(`moet_extension_navi_display_mode`, same 1 to 4) every 1.5 s. It sends up to three times and
gives up after 30 s with a line in the event log (`Live.navSend`, `Live.navGiveUp`). It asks when
Show on dash is switched on and once per start in Park. The size it found first is kept in
`live_dash_nav_was` and put back when Show on dash goes off, if the dash still reads full.

## Battery preheating

`"body"` (`ICarBodyService`), all looked up by name with no fall-back:

| | Read | Write |
|---|---|---|
| Preheat state | `getChargePreheatState`: 0 off, 1 heating, 2 done, 3 off (after a finished or stopped heat) | `setChargePreheatState`: 1 on, 2 off |
| Needed? | `getChargePreheatAllow`: 0 may preheat, 1 not needed | |

That's what BYD's own switch does (car settings, `ElectricityManageFragment`): it reads
`getChargePreheatAllow` first and, unless it's 0, shows "no preheating is required" and sends
nothing; on confirms before sending 1; off sends 2. `PreheatControl` is the same logic (pure Java,
`PreheatControlTest`): the Live page's button only shows when the car has the setter and answers
both reads, needs a second tap within 5 s to start, and after a send `NagService.sendPreheat`
reads the state back for up to 10 s on its own thread and logs what happened. Nothing else ever
sends it.

The dash sign (`Preheat`, `PreheatChip`, `LiveDash` hub) reads the state every 2 s
(`preheatLoop`): 1 shows Battery warming, 2 shows Battery ready for 2 minutes, 0 and 3 nothing, and
10 s without an answer takes it down. Seen on cars so far: 0 then 1 when preheating was switched
on, and 3 after a heat had switched itself off, so a car that goes from 1 straight to 3 never
shows Ready (not settled yet, #69).
For a parked look without heating: `am start -n au.jaso.naglab/.MainActivity --ei preheat 1` (or 2)
shows the sign for 60 s.

The cell temperature isn't available to apps. The update service's `getBatteryTemp(0/1)` are two
environment temperatures, not the battery (checked against an OBD reader, #69).

## BYD's pull-down panel

BYD's SystemUI broadcasts `com.byd.action.panel.state.change` with a boolean extra `expanded`
when its pull-down panel opens and closes (`StatusBar.sendBroadcastPanelState`). `PanelCover`
hides the mini window while it's open, with a 2-minute fail-safe in case "closed" never comes.

## The dash gauge

The car only moves its power figure (`getEnginePower`) about once a second, however often it's
asked (measured on several cars: one change every 1.1 to 1.8 s); motor torque, speed and current
on the cloud service don't answer. The dash reads it every 100 ms and `Glide` (pure Java,
`GlideTest`) turns each new figure into an ease-out glide that lasts about as long as the car's
own gap between figures (learned, 150 ms to 1.2 s), starting from wherever the needle is. The car
report's `dash power reading` line shows the pace on each car.

## When the car counts as off

"Off" re-arms everything done once per start, so one odd power read mid-drive must not count.
`PowerGate` takes each power read: unreadable is unknown, and anything that isn't "on" only counts
as off once it has held for 8 s with no "on" read in between and the car not moving. The first
such read puts the poll on its 2 s cadence until that's settled, so the 8 s is several reads.
`carOff` then re-arms the lot. A fresh process is armed too, because BYD force-stops the app at
every power-off.

## The side camera

An app can't open the car's surround cameras (Camera2 doesn't list them), the shell user can,
through Qualcomm's camera library. So the app carries a small native tool of its own,
`app/nkcam/nkcam.c` (MIT, built by `app/nkcam/build.sh` with the Android NDK; the binary is
committed and the release script checks it is what the source builds to).

* `SideCam` puts it in `/data/local/tmp` as `naglab_nkcam` over the app's own adb connection and
  starts it there while the car is in D with the switch on. It streams the camera asked for to the
  app on `127.0.0.1:5590`, and its log is `/data/local/tmp/naglab_nkcam.log`. The removers take both.
* Any app on the car can reach that port or listen on it first, so the two say half of a random
  token each before any picture (`SideCamPlan.greet`): the tool sends nothing to a stranger, and
  the app reads nothing from one. The app says its half only after the start command has seen
  the tool's own "serving" line (`SideCamPlan.startCommand`), so the tool holds the port by then
  and nothing else can be listening there to pass the halves on.
* The tool lets the cameras go and exits when the app hangs up, when BYD stops the app, when
  nobody comes within 5 s, and when frames stop for 1.5 s (something else took the cameras).
* Each picture carries the time the tool got it; the dash draws one only while it is under 300 ms
  old, so a held-up picture is never shown as live.
* `SideCamPlan` has the rules (when the cameras run, which side, the retries) and
  `app/nkcam/test/run.sh` runs the tool against a stand-in camera library on your own machine.

Nothing is written anywhere but that log (a few lines of text), and nothing is sent.

## The mini window

`LiveMini` is a `TYPE_APPLICATION_OVERLAY` card owned by `NagService`, refreshed twice a second
while it's wanted (`miniLoop`). It hides while the app's own screens are up.

* **Home screen only** needs to know which app is in front. `Foreground` reads that from
  Android's app-use events (`UsageStatsManager.queryEvents`), which needs the `GET_USAGE_STATS`
  app-op. The installers and the helper's grants give it; failing that the app asks the car's
  shell for it over its own adb connection, three tries at most. Without it the card shows
  everywhere.
* **A tap opens Live through the car's shell** (`am start` over the local adb connection).
  Android holds back an app that starts a screen from the background for 5 s after Home is
  pressed; the shell isn't held back. With debugging off it's started the normal way.

## Settings backup

For a service visit: the remover saves everything the owner set up, and the installer puts it
back on a wiped car. `SettingsFile` is the format (pure Java, `SettingsFileTest`), one
tab-separated line per thing:

    nag-killer-settings 1
    app     0.10.17
    made    1766000000000
    pref    naglab  b  keep_wifi_on  true      (b i l f s = boolean int long float string)
    pref    naglab  S  some_set  one  two      (S = string set)
    file    trips.tsv  base64...
    end                                        (missing = the copy was cut short)

It holds every `naglab*` settings file plus `trips.tsv` and `battery-test.tsv`. Left out: the
app's adb key, and settings that describe this moment on this car (`helper_ping_*`,
`helper_last_error`, `boot_receiver_fixed`, `update_seen_at`, `live_dash_nav_*`) or this car and
this install (`car_anon_id`, `byd_software_last`, `byd_software_change`, `helper_handed_vc`,
`helper_try_vc`, `helper_tries`). So a restore never copies one car's anonymous ID to another, and
a reinstall followed by a restore gives the car a new ID.

Android 11 keeps adb out of the app's folders, so the file travels inside broadcasts, as base64
in pieces of 20,000 characters. `SettingsBackup` is an exported receiver that needs
`android.permission.DUMP`, which the adb shell has and ordinary apps can't get:

    am broadcast -f 32 -n au.jaso.naglab/.SettingsBackup -a au.jaso.naglab.SAVE_SETTINGS --ei part N
        result data: "N/TOTAL BASE64PIECE" (part 0 takes the snapshot)
    am broadcast -f 32 -n au.jaso.naglab/.SettingsBackup -a au.jaso.naglab.RESTORE_SETTINGS
            --ei part N --ei parts TOTAL --es data BASE64PIECE
        result data: "got N", then "restored SETTINGS FILES" or "failed WHY" after the last piece

A piece out of order throws the staged ones away. Nothing is written until the whole file has
been read and checked. After a restore the process ends a second later and the installer opens
the app again; that start counts as "just updated", not as a car start
(`NagService.settingsRestored`), so the seats, sunshade and Open at start don't run in the garage.

The installers install the latest release. If that release is older than the version that made
the copy and doesn't answer, they install the app file the remover saved next to it
(`nag-killer-backup/naglab-<version>.apk`) and ask again. The app also writes the same file to
its external files folder (`settings-backup.txt`) each time its screen is left, for cars where a
computer can read that folder.

## Adding a nag

One row in `Nag.java` (name, the line under it, Keep off key, and for a safety system the text
its question asks) gives it its row on the Nags page, its chip in the quick button box, its
place in the button set and in driver profiles (a safety system is never copied to a new driver
and is named in the driver notice). What's left is the car side: the read in
`NagService.adasRead` and `state`, the off write in `killAdas`, the on write in `restore`, and
the calls in `AdasClient`. `NagTest` and `DriversTest` fail if a row is half done.

Its words also go in `app/res/values/strings.xml` (`pure_nag_<id>`, `pure_nag_<id>_sub`, and
`_confirm` / `_confirm_title` for a safety system), with a `case` for it in `Nag.label()`,
`sub()`, `confirm()` and `confirmTitle()`. Without those it still works, but it shows in English
in every language. Anything else the app says on screen goes through `Words.t` / `Words.f` with
the name written out in the call, which is what `WordsTest` looks for.
