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
