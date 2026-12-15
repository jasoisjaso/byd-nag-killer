# Car probe: the first session at the car

A guided, **read-only** check of the assumptions the app is built on. It never writes to the car. Do it parked, with the car awake and the
screen on. The steps take about ten minutes; the last one switches the car off and on.

## Before you go
- Install the current debug or release build of Driver Profiles (the probe is in both).
- Don't pick a driver while probing: A loaded profile changes the readings the probe compares. If the floating picker appears, close it.
- Have your phone on **wireless** CarPlay before you start, if you use it: two steps ask the car what it shows when that phone leaves.
- Make sure the car report works first: Settings > Car report > Make report. If that says "can't reach the car's ADAS service", the probe has nothing to record.
  The report also answers which settings the car has (see "The Car report beside it" below), so keep that file.

## At the car
1. Open the app > **Settings** > scroll to **Car probe** > **Start probe**.
2. Follow each prompt, then press **Next**: unlock, open and close the driver's door, the passenger door, lock, shift through D R N P
   (foot on the brake, stay stopped), move the seat and a mirror, press the car's own memory button for a position you never saved, change seat heating and ventilation with the car's
   own control, open and close the sunshade with the car's own control, switch a special mode on and off, turn your phone's Bluetooth and Wi-Fi off
   (in the phone's Settings, not Control Centre) and later on again. Last, switch the car off and on, then press Finish.
   **Skip this** any step you can't do (it is reported NOT TESTED, not as a failure). To finish early, press **Stop**: The report is still written
   (ignore the verdict of the step you stopped on).
   If **You changed a setting** appears over the probe, press **Not now**. If the start-up picker or home screen covers it, open the app again.
   The probe carries on where it was, also after the screen changes between day and night.
3. At the end the result appears on screen. Photograph it, and/or `adb pull` the path it shows (`car-probe.txt`). The dialog may also offer
   **Set driver side: left/right** if the car showed which front door is the driver's and the app has it the other way round: press it.
4. **If the app was stopped part way** (the probe dialog is gone after reopening; the car may do this when it is switched off), press **Start probe**
   again and choose **Continue**. It goes on at the step it had reached, with what it had recorded: do that step again. The report says it carried on;
   anything that changed while the app was stopped may be missing, and phone numbers may not match across the break. **Start again** drops the saved
   record and starts at step 1.
   Up to the last step started, the record is also readable in `car-probe-partial.txt`, in the same folder (a probe that is carried on or started again
   first renames it `car-probe-partial-<date>-<time>.txt`). A finished probe removes its partial file and its journal (`car-probe-journal.txt`).

## Reading the result
Each verdict line starts with one word:

| Word | Meaning |
|---|---|
| OK | The car did what the app assumes. |
| MISMATCH | The car did something else; the line says what. The fix is usually one line (below). |
| NO CHANGE | The reading did not move during that step: the getter may not exist on this car, or the step was not done. |
| NOT SEEN | An event the app listens for never arrived. The app then relies on its 10 to 60 s poll for that change: slower, not broken. |
| INFO | Values we cannot judge yet (special modes), or a comparison that had nothing to compare (no phone joined Bluetooth in a phone key step): they are recorded for us to decide what they mean. |
| NOT TESTED | The step was skipped. |

## Where each fix lives
| Verdict about | Change here |
|---|---|
| Unlock / lock values | `CarReading.lock`, `AdasClient.readCar`, `CarEvents.diff` (unlock is lock 2 -> 1) |
| Door open/closed values | `CarEvents.doorFromRaw` (assumed 2 open, 1 closed, 0 unknown) |
| Driver side | the `driver_side` setting (probe offers a button); default in `CarEvents.defaultDriverRight` |
| Gear values | `CarEvents.gear`, `CarReading.GEAR_P` |
| Power values (the `power` verdict) | `AdasClient.readCar` (`power`), `CarEvents.stateOf` and `diff` (assumed 1 off, 2 ACC, 3 on; only a reading that is neither 2 nor 3 counts as off). MISMATCH "never showed an off value" means the switch-off would not end the drive: the car rests at accessory, so `diff` must treat that value as off. |
| How long the car's first reading took after the app started | Not a probe verdict. Read the log line `start-up: waited N x 2 s for the car's first reading` (in the logcat the wizard keeps); `ArrivalSequence.MAX_RETRIES` is 10 waits of 2 s, and "decided without it" means that was not enough. |
| Event ids NOT SEEN | `AdasClient.CABIN_IDS` / `BODY_IDS`: the report lists the ids that DID fire in each step, so the right id is in the file |
| Phone presence and CarPlay (spec 9.12) | See "Your phone: what to read off and what it decides" below. |
| Special mode signal | a reading listed under INFO for the "mode" step: wire it into `SpecialMode` detection |
| Seat / mirror / sunshade scale | See "Movement: what to read off and what it decides" below. |
| Outside light (automatic HUD brightness) | The "light" step and the `light sensor` verdict. `sensor.getLightIntensity` (SDK levels 1..5, read as an int), Android's own light sensor (`android.TYPE_LIGHT`, named in the report header, lux in the timeline), `cabin.getDayNightMode`, `setting.getHudBrightness` and the gate `selfstudy.getHudLightSdjustSupport`. Verdicts: **OK**: the level moved within 1..5 with real light, so the sensor can drive the HUD. **NO CHANGE (stayed N)**: not filled in on this car; use the sun's height only. **MISMATCH**: not levels 1..5; find the unit. **NOT SEEN** plus an `INFO Android light sensor` line with lux: use that sensor instead. Neither answering means sun height alone. |
| HUD / seat heating / roof gates | Final raw readings: `setting.getHudModeParams` (1 = the page the app assumes), `getSeatHeatingStateDriver` and `getSeatHeatingNotL1PState` (1..3 = the low/high heating the app assumes), `body.getMoonRoofConfigTwo` / `getMoonRoofConfig` (2 = sunshade only), `body.getRearviewMirrorSupport`. A different answer means that setting stays hidden on this car; the Car report lists each gate with its answer, and the tests are in `profiles/Gates.java`. |

## Keys and seat memory: dropped
The car does not say which key, card or phone unlocked it, and the app no longer tries to tell drivers apart: the driver picks their profile in the
floating window or in the app. The probe therefore has no digital key steps and no memory-slot detection. Its report still records the car's key and
seat memory events (`DIGITAL KEY EVENTS` and `SEAT MEMORY EVENTS`), in case that is ever worth another look.

## Movement: what to read off and what it decides
Seat and door mirror movement on the real car (Settings > "Let profiles move the seat and mirrors") is **off by default and
stays off until this probe has been read.** Nothing in the app moves a part on a number it has not seen on a car. The probe is read-only: you move
things with the car's OWN controls and the probe watches. Do the "seat", "recall_empty", "comfort" and "sunshade" steps; the verdict lines to
read are the ones starting `position scale`, `recall of ...`, `seat comfort events` and `sunshade`. Copy them into the issue / HANDOFF.

| Read off | How | What the answer decides |
|---|---|---|
| **`position scale`** (the one that matters most) | In the "seat" step move the seat end to end with its own switch (forwards and back, backrest, height), nudge a door mirror, then press memory 1 / 2. The probe records `setting.getSeatHorizationDriver`, `getSeatbackrestPostionDriver`, `getSeatTurnHeightDriver`, the seven `body.getDriverSeat*Position` and four `body.getRearviewMirror*` readings, and `body.getWindowOpenPercentPanel` (open the sunshade in its step) | **OK ... within 0..100**: the app's assumption holds and the movement switch can be tried on that car. **MISMATCH ... look like fractions** (every value within 0..1): the app would send 0..100 to a 0..1 axis; fix the axis table in `BydCarBackend.Movement` first, and the default must not change. **MISMATCH ... outside 0..100**: the app already refuses to touch that axis; find out what the unit is. **INFO ... did not move**: the scale is unknown: repeat the step with a longer movement. Only an OK on all three seat axes may ever lead to the switch being offered by default, and then only after a person has used it on a car. |
| **`recall of an EMPTY slot`** | "recall_empty": press the memory button of a slot never saved | If the state reading differs from a saved recall, the app can tell an empty slot from "already there" and should say so; if both look the same (`looks the same as 'already there'`) the app's honest limit stays ("reached (nothing moved...)"). If the car **moved the seat** on an empty slot, tell us at once: the recall then does something the app does not expect. |
| **`seat comfort events`** | "comfort": change driver then passenger seat heating and ventilation with the car's own control | The ids on the `setting` callback and which readings moved with them. **NOT SEEN** means the "last used" of seat heating works only by the poll. Today the app takes ANY setting event (the ids are guesses); once the ids are known it can listen to those only. |
| **`sunshade`** | "sunshade": open fully, close, stop half way once | The values of `body.getWindowOpenPercentPanel` (0 closed .. 100 open expected) and `body.getSunroofWindowblindPosition` (1 open / 2 closed from My Car's code). My Car's own stop is `setWindowOpenPercentPanel(254)` and its "release" marker 255; the probe cannot test them (it never writes), so the first real stop is a person's test. |

The report's final raw readings also carry the seat tile's gate (`selfstudy.getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl` / `...ByGCtrl`,
1..3 = My Car shows Seat Adjustment), `body.getWindowblindInitState` (1 = My Car enables the sunshade buttons) and the passenger and "437" seat comfort readings.

The report's second section lists **every** property id the car announced in each step, watched or not, so a missing event can be matched to the
id that actually fired. The third section is a timeline of every reading change with its step and time.

## Your phone: what to read off and what it decides
(CarPlay switching is built and proven on a car, 2026-12-09; the rest of this section is the reasoning and what the phone steps still record.) Asking the car's CarPlay service for a phone that isn't there drops the phone that is, and leaves the car with nobody to reconnect to
(seen in testing). So a profile may only switch CarPlay once the app can tell the profile's phone
is there. The two phone steps find out whether the car's own list can. Phones appear as `phone1`, `phone2` in the order the car lists them.

| Verdict | What it decides |
|---|---|
| `CarPlay: the phone on wireless CarPlay ...` | The car's CarPlay service answers an ordinary app. **NOT SEEN**: read the "phone connection" section for why (permission, bind, command number). |
| `phone presence` **OK** | The connected list dropped the phone when it left: the app can check that list before switching. Check too that a phone which never joined CarPlay (a passenger's, in the car) reads `connected_list yes`, and one left at home reads `no`. |
| `phone presence` **MISMATCH** | The list did not follow the phone. Look at the next INFO line and the timeline for a state that did (`state`, `links`, `bt_profiles`); if none did, switching by profile is not safe to build. |
| `phone presence` **NO CHANGE** | The phone never left. Turn both radios off in the phone's Settings and run the probe again. |
| `phone return` | Whether CarPlay comes back to that phone by itself, and how the list reads when it does. |

## Twenty-first pass additions (issues 11 and 12)
The probe also samples the gates and states behind the settings the app now has an encoder for: `body.getOperationMode`, `getRoadSurfaceMode`, `selfstudy.getCreepConfig`, `getIntelligentLockSupport`, `getLockCarRiseWindowSupport`, `getRemindSpeedSupport`, `getWelcomeCeremonySwitchSetting`, and the states `setting.getCreepModeState`, `getIntelligentLockState`, `getLockCarRiseWindow`, `getSmartWelcomeLightState`, `getWelcomeState`, `getSpeedReminderValue` and `assist.getOverspeedAlarm`. They are read only. Most of these settings have no control on the car's screen, so the timeline will usually show one value that never changes: that value (and whether the gate is 0, 1 or 2) is the evidence for the fitment and for which number means on. If the car does have a control for one, change it during the "mode" step and the timeline shows both numbers.

It also records the BYD account message (`cabin.getAccountMessage`, issue 12) as a **length, one letter per byte (0 zero, p printable, x other) and a checksum, never the bytes**, because an account id may be inside. Read it in the timeline: it should change when a different BYD account is signed in on the car. The shape tells us whether the format is text, a short record or opaque; no account source is built until it has been seen.

## The Car report beside it
The probe watches things change; the Car report asks every Car read once (`profiles/CarReads.java`) and never writes. The screen shows a short list under
**CAR READS**, in the saved `car-report.txt` it is followed by everything:

| Part of the report | What it says |
|---|---|
| Fitment gates, by Setting | Each question the app asks, the car's answer, and `passes`, `DOES NOT PASS` (with what that hides), `LOCKED` (greyed out, not hidden), `no answer` or `no such call` (the car's jar lacks it). Seat, mirrors, sunshade, ambient light and seat heating are decided from several answers together, and the line under them says what the app concludes. |
| Values | Every value the app reads, with the raw number and what the app makes of it. `NOT UNDERSTOOD` is a number no codec knows: a Part like that can hide a setting even when its gate passes. Some are expected: the car answers one of two families of a reading. |
| Vehicle file | Every answer in the vehicle file for the car's model code (the Sealion 7 Premium file when that one lists none), and each one this car gives differently. The driver monitor's four are another service's and are not asked. |

Android settings (time format, display mode, screensaver, screen and adaptive brightness, key sounds, voice alert broadcast) are not car calls and are not in these lists. Each report replaces
the last: pull or photograph one before making the next.

## What the probe samples
The moving settings' positions, the readings the verdicts use, exploratory candidates, and the value behind every setting made of Parts, so a change made on the
car's own screen shows in the timeline with the number it made. Fitment gates are the Car report's job. The header says how long one pass took.

Each pass also records every phone the car lists (`phone1.connected_list`, `.state`, `.links`, `.bt_profiles`, `.projection`, `.paired`, `.favourite`; the
states are the car's own numbers, and `projection 512=4` means wireless CarPlay is connected) and `carplay.active`, the phone CarPlay says it is on.

## What is in the file
The app and BYD app versions, the car's build, whether the command numbers were read from this car, then the verdicts, events, timeline and
final raw readings. No VIN, serial numbers, MAC addresses or phone names.

Near the top there is a **phone connection** section (spec 9.12, "Your phone"): whether `ts-dcm-service` is installed, whether this app could bind
its `CmService`, whether CarPlay is supported, and counts of the phones the car lists (with a Bluetooth address, paired, wireless-CarPlay capable,
connected now), whether its command numbers match the app's, whether this app was granted `car.permission.CARPLAY_DEVICE_LIST` and could bind the
CarPlay service, and which phone number that service says is on wireless CarPlay. Read-only: the probe takes each command number it can from the car's own
apps and sends nothing that connects or disconnects a phone. If it says the bind was refused, "Your phone" cannot work on that car. If the numbers are
**DIFFERENT**, "Your phone" would send the wrong command on that car: don't set a phone on a profile there until the numbers are fixed.

The digital key readings (`assist.getNfcKeyUnlockType` and the others) are sampled with the rest, and the digital key events are listed in their own section.

