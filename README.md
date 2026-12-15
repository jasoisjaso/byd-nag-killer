<img src="app/res/mipmap-xxxhdpi/ic_launcher.png" width="96" align="right" alt="">

# Driver Profiles for the BYD Sealion 7

This is a fork of [byd-nag-killer](https://github.com/jasoisjaso/byd-nag-killer) by jasoisjaso, but focuses on driver profile settings.

Fair warning: this was written using Claude Code, but it has been tested on my own car. Use your own judgement about installing it on yours. It fixes a glaring omission from the standard BYD software and addresses a need I had. I'm sharing it as I thought it would be of use to others.

Each driver gets a profile and the car settings are applied when they pick it. It supports settings such as seat and mirrors, sunshade position, climate, seat heating and ventilation, HUD, ambient lighting, driver-assistance settings, etc.

![The drivers screen](img/drivers.png)

**Safety.** Use it only while the car is parked, and you remain the driver. Some settings switch off driver-assistance and safety systems. That is your choice and your risk. See the [disclaimer](#disclaimer).

**Status.** Built and tested on an Australian Premium Sealion, including:

* Seat, mirror and sunshade position
* HUD settings
* Drive feel and regenerative braking
* Ambient lighting settings
* A/C settings
* Driver-monitoring and driver-assistance settings
* Moving CarPlay to a profile's phone (Android Auto has not been tested, only CarPlay)

## Supported cars

This has only been validated on an Australian Sealion 7 Premium.

## Have a different car?

1. **Check your model.** Install the app (see below) and open **Settings > Car probe**. It only reads, with the car parked, and says what your car answers.
2. **Will it work?** There is no promise. Settings the car doesn't answer are hidden.
3. **Try settings safely.** **Settings > Check settings** tests one setting at a time, puts the original value back and lights up the ones that pass. Do it parked, and compare with the car's own screen.

## What it does

* **Profiles.** Up to 8 drivers, each with a photo, an associated phone and a set of car settings. Tick what a profile controls. Anything unticked is left alone.
* **Save driver's seat and mirror positions** saves where the seat and mirrors are now. Any other setting is saved from its own row (**Save current**).
* **You pick who's driving.** When the car is switched on and parked, a small floating window asks who's driving, with the last driver highlighted. It loads nothing until someone taps, and you can also pick in the app.
* **Your phone.** A profile can name one of the car's paired phones. When it loads, the app asks the car to prefer and connect that phone. Those calls alone do not move CarPlay, so there is a separate switch, **Move CarPlay to this phone**, which moves CarPlay to it when the profile loads. It only asks for a phone that is connected, because asking for one that is not there drops the one that is. This has only been tested with CarPlay. Android Auto has not been tested.
* **Applies once, then leaves you in charge.** A profile sets the car when a drive begins and never forces anything back. When you park it offers to save the settings you changed during the drive.
* **Safety rules.** Seat and mirror moves only happen in Park at 0 km/h with the driver's door shut, and stop if the gear leaves Park or the door opens. A load while moving applies everything else and holds the seat and mirrors for the next stop. Safety systems (AEB, cross traffic brake, lane keeping, child detection, blind spot detection, door open warning, the collision and cross traffic warnings, spoken alerts) are never touched unless you add them, and each asks you to confirm. 
* **Photos from your phone.** Scan a QR code on the car's screen, pick a photo on your phone and frame it (drag, pinch or slide to zoom, with a circle showing the avatar). Tap the photo on the car's edit page to move and zoom it again later. It goes straight to the car over Wi-Fi. The page exists only while the window is open, at a one-time address, and closes after the upload or 5 minutes.

![Editing a driver's car settings](img/car-settings.png)

![The Phone tab: the driver's phone, which the car connects and can move CarPlay to](img/phone-tab.png)

![The HUD with Automatic brightness on](img/hud-auto.png)

![Adding a photo from a phone](img/photo-upload.png)

![The start-up picker](img/startup-picker.png)

The screenshots show sample drivers (the portraits are AI-generated, credits in [`img/CREDITS.md`](img/CREDITS.md)).

## Using it

Open **Driver Profiles** and tap a driver to load them. 
**Edit** opens a driver:
  **Car settings** - Tick, then set
  **Phone** - The phone the car should connect for this driver
  **Profile preferences** - Name, photo, colour, offer to save changes, order, delete.
**Settings** holds the language, the background helper, **Check settings**, the Car report and the Car probe.

Photos can also be pushed from a computer: `app/install.sh --photo Alex=alex.jpg --photo Sam=sam.png`.

## Install on the car

You need a computer on the same Wi-Fi as the car for a couple of minutes. A USB stick or the car's browser won't work: the car blocks installs from its own screen.

1. Build the APK (see [Building](#building)) or take `driverprofiles.apk` from a release, and get Google's
   [platform-tools](https://developer.android.com/tools/releases/platform-tools).
2. Turn on debugging in the car, parked: Settings > System > Version. Tap the white words "Factory reset" 7 times, about 2 taps a second. **Don't touch the blue Reset button.** Rotate the screen to portrait and tap the first long grey button, "CONNECT USB TO ENABLE DEBUGGING MODE", then rotate back. Note the car's IP under Settings > Wi-Fi. The car turns debugging off again after a while. You only need it to install.
3. With the car's IP:

       adb connect 192.168.1.50:5555
       adb install -r driverprofiles.apk
       adb shell cmd notification allow_listener com.chrisfriday.driverprofiles/com.chrisfriday.driverprofiles.ReviveListener
       adb shell appops set com.chrisfriday.driverprofiles SYSTEM_ALERT_WINDOW allow
       adb shell appops set com.chrisfriday.driverprofiles WRITE_SETTINGS allow
       adb shell pm grant com.chrisfriday.driverprofiles android.permission.WRITE_SECURE_SETTINGS

   Tick Always allow when the car asks. The `allow_listener` line lets the app restart itself after the car shuts it down. `SYSTEM_ALERT_WINDOW` lets the floating start-up picker show over other apps. `WRITE_SETTINGS` and `WRITE_SECURE_SETTINGS` let a profile set the screen brightness, display mode and screensaver. `app/install.sh <car-ip>` does all of this, plus the watchdog and photos.
4. Open Driver Profiles. If the Background helper row says it's off, tap Start and then Allow. (Adaptive brightness and the voice alert broadcast are offered only once this has been done.)


## Building

Get the build tools once with `tools/get-tools.sh`, then run `./build.sh` in `app/`. The APK is `app/build/driverprofiles.apk`. `DEBUG=1 ./build.sh` makes a debug build that uses the fake car instead. Unit tests are `app/test/run.sh`.

## How it's built

    app/src/com/chrisfriday/driverprofiles/
      profiles/      pure Java, no Android, unit-tested on the Mac: settings, profiles, storage, loading rules, QR codes,
                     upload server, Lang (the language files) and VehicleDef (car models as data). The rules behind the screens and the
                     backends live here as deep modules: AlertTick/AlertSwitch/AlertWire (the Alerts: poll, switch off, Restore, the call names and write numbers), PartsCapability and SealionPartsPort (the Sealion's calls for the Parts, over CarCalls)
                     (a Setting made of Parts, for both real backends) with BydParts and EvoWire as its tables, Capture and MoveNow
                     (the edit screen's reads and moves), Phones, Roster, LoadFlow, Movement, Wire/Gates (numbers and fitment), BuildPolicy,
                     Arrival (who arrived and what to do about it), AppSettings (the app's own settings), StagedPhotos, Brightness, PhotoMath,
                     AlertRound (one switch-off or Restore, read back), EchoFilter (the driver's change or our own echo), HomeText,
                     LoadedBubble (the lines under "Loaded"), BubbleStage (where that bubble is), SettingRow (what a Setting row offers), PickerDismissal and EvoTelemetry, AmbientFitment and
                     SeatHeatWire (the Ambient light and seat heat wire rules, as lists of calls), SeatFans (the seat level numbers ventilation and heating share), CarCalls (the seam under the Sealion's adapters), CarReads (every question put to the car, for the Car report and probe), PhonePick (what the phone picker shows),
                     HudAuto / HudAutoTick / HudAutoPort / SunPosition (automatic HUD brightness: the curve, the look at the light each drive, the sun's height)
      ProfilesActivity, SettingsPanel, ChoiceList, ...  the screens (built in code)
      CarShell                              commands run as the shell user through the car's own adbd: the key, uploads, why it failed
      BydCarBackend  the Sealion 7: binder calls to the car's services, command numbers looked up by name on the car
      EvoCarBackend  the Atto 3 Evo (debug builds only): bydauto calls through EvoBypass
      DcmClient      the car's phone connection service ("Your phone")
      CarProbe, ProbeLog, ProbePhones, CarPlayProbe     the read-only session at the car and its verdicts (it can carry on after the app is stopped)
      KeyEvents, MemoryEvents,              the digital key and seat memory events the probe records,
      PacketField, EventPacket              and the reading of their values from the car's packets
      Cars, ProfileService, ...             wiring, the start-up flow and the always-running service
    app/lang/        one text file per language (en.txt is the complete list)
    app/vehicles/    one JSON file per car model: settings, fitment, movement, screens

All UI and profile logic talk to a `CarBackend`: `FakeCarBackend` is the in-memory car, and each supported platform has a real one. Unsupported settings are hidden, not greyed out. Every write is read back and a mismatch is shown. BYD force-stops third-party apps when the car turns off. Notification access and a small `watchdog.sh` bring the app back within seconds.


## Troubleshooting

* No debugging button after the 7 taps: rotate to portrait, or tap the white words slowly and evenly.
* `adb connect` fails: the car turned debugging off. Redo step 2. If it still fails, `adb kill-server`.
* Background helper says off and Start fails: `adb push app/watchdog.sh /data/local/tmp/driverprofiles_watchdog.sh` then `adb shell "chmod 755 /data/local/tmp/driverprofiles_watchdog.sh; setsid nohup /data/local/tmp/driverprofiles_watchdog.sh >/dev/null 2>&1 </dev/null &"`.
* The floating start-up picker doesn't show: run the `appops` lines from step 3. It also needs the car in Park.
* The app doesn't come back after the car's been off: run the `allow_listener` line and open the app once.
* The car dropped off the Wi-Fi and wireless ADB stopped answering: wireless CarPlay starts the car's own hotspot, so the car leaves your home network whenever CarPlay starts or moves. Wait for it to rejoin (it may come back at another address, `tools/car-check.sh --find` looks for it), then turn wireless ADB off and on again if the port refuses.
* Something doesn't switch: **Settings > Car report** writes a report of what the car answers, and of what **Check settings** found. Logs: `adb logcat -s DriverProfiles:W DriverProfilesApp:I`.

## Update or remove

* Update: `adb install -r driverprofiles.apk`. Profiles and settings are kept.
* Stop the helper: `adb shell touch /data/local/tmp/driverprofiles_watchdog.disabled`
* Remove: `adb uninstall com.chrisfriday.driverprofiles`.

## Contributing

You are welcome to fork this to suit your own needs. I'll update it to keep it in line with car software updates. Feel free to report issues or submit pull requests.

## Disclaimer

Unofficial software calling undocumented systems. A BYD software update can break any of it or close ADB access. Some settings switch off driver-assistance and safety systems (driver monitoring, child detection, blind spot detection, door open warning, collision and cross traffic warnings, spoken alerts, AEB, cross traffic braking, emergency lane keeping). The last three brake or steer to avoid a crash. Warranty and insurance risk sits with you. You're still the driver. Use at your own risk.

## Credits and licence

A fork of [byd-nag-killer](https://github.com/jasoisjaso/byd-nag-killer) by jasoisjaso, whose work on talking to the Sealion 7's settings services, and whose watchdog this builds on.
MIT licence, see `LICENSE`.

