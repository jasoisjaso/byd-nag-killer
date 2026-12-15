# Driver Profiles

An app for the BYD Sealion 7 that remembers each driver's car settings and applies them when that driver gets in.

## Language

**Profile**:
A driver's saved choices for the car: who they are (keys, phone, photo) and which settings to apply, and to what.
_Avoid_: Account, user, preset

**Load**:
Making a Profile the current one and applying its settings to the car, because the driver arrived or chose it.
_Avoid_: Switch, activate, restore

**Guest**:
Nobody being the loaded driver, chosen from a picker or the Drivers screen, or following the loaded Profile's deletion. Nothing is written to the car; what the last Load still had waiting for Park is dropped.
_Avoid_: Visitor profile (there is no Profile), log out

**Undo**:
Taking back the latest Load within 10 seconds of it: the car's settings go back to what they were before it, and so does the app's record of who is loaded. A Load made twice, because the car connected late, goes back to before the first try.
_Avoid_: Restore (that is an Alert), revert

**Drive start**:
The moment the car is switched on for a drive. A loaded Profile's settings are applied at this point and the driver is in charge from then on.
_Avoid_: Ignition, boot

**Applied**:
A setting the Profile has sent to the car during this drive. It is not sent again unless the driver loads a Profile again.
_Avoid_: Enforced, kept, locked

**Settle window**:
The short time after a setting is applied during which the car may switch it back by itself, and the setting is applied again. After it, whatever the driver does sticks.
_Avoid_: Keep-off, enforcement

**Language file**:
A text file in `app/lang/` with one `key=Text` line per piece of text. English has every key and fills any gap in another language.
_Avoid_: Translation table, strings.xml

**Vehicle definition**:
A JSON file in `app/vehicles/` describing one car model: its settings, fitment answers, movement axes and screen sizes. Marked proven or assumed.
_Avoid_: Car profile (that means a driver's Profile)

**Wire value**:
The number the car's own call carries for one choice of a Setting. Writing and reading can use different numbers for the same choice, because the car does. Each is marked proven or assumed.
_Avoid_: Raw value, code

**Alert**:
One of the seven driver-assistance Settings a Profile can switch off at a Drive start: driver monitoring, lane assist, speed limit chime, child detection, emergency braking, front cross traffic brake and emergency lane keeping. Four of them are safety systems, which a Profile switches off only after an explicit, confirmed choice.
_Avoid_: ADAS warning, nag

**Restore**:
Putting an Alert back on, in the mode it had before the app switched it off.
_Avoid_: Undo, re-enable, back on

**Remembered mode**:
How an Alert was set just before the app switched it off, kept so a Restore can put it back the same way. An Alert switched off by a Drive start has none, so its Restore uses the car's usual setting. Switching off an Alert that is already off keeps what was remembered.
_Avoid_: Snapshot, backup

**Car probe**:
The guided, read-only session at the car: a person does one step after another while the app records what the car reads and announces, then says which of the app's assumptions held. One the app was stopped in can carry on at the step it had reached.
_Avoid_: Test drive, diagnostics

**Validation write**:
The app's own write test of one field of a Setting at the car, before the field counts as checked there. Only that field is sent; it is held while the car decides the field itself; afterwards the original goes back and the whole Setting is compared with how it was. The car's screen, not the test, says whether it passed.
_Avoid_: Apply test, probe (that is the read-only session)

**Part**:
One field of a Setting together with the car call that carries it, such as the driver's temperature or the Auto switch of Climate. A Setting made of several Parts has them written in a fixed order, and some Parts are left out of a write by what the rest of the value says. A Setting with one call (regen, steering feel and the like) is a Setting of one Part; a Part can be offered only while the car's answer is one the app knows, and can be refused while the car has it locked.
_Avoid_: Sub-setting

**Capture**:
Reading a Setting's current value from the car into a Profile. The first time a Setting is ticked it starts from what the car has now; saving one explicitly stores exactly what the car has now and stops "apply whatever was last used".
_Avoid_: Save car's state, snapshot

**Axis**:
One thing a moving Setting moves: the seat's forward and back, the backrest and the height, each of the four mirror directions, the sunshade's opening. Each has its own car call to send a position and its own reading of where it is now. The park rules apply to the whole Setting, not to one Axis.
_Avoid_: Motor, channel

**Fitment gate**:
One question the app asks the car, or a Vehicle definition answers for it, to learn whether a Setting is on this car: one getter, and what its answer must be. Marked proven or assumed, the same as a Wire value. The Atto 3 Evo's gates are the same kind of thing, named by the device they ask. The gate ids sit with the module that asks them (`BydParts` for the Parts, `MovementWire`, `AmbientFitment`, `SeatHeatWire`), and `Gates.reads` derives from them, so what the app asks and what a vehicle file must list are one list.
_Avoid_: Capability check, feature flag

**Car read**:
One question the app puts to the car by name: a service, a getter and any numbers it takes. Fitment gates and the values behind Settings are both Car reads. One module (`CarReads`) lists every one of them, taken from the modules that own the calls; the Car report asks each and says what the car answered, and the Car probe samples the ones that can change while someone uses the car's own controls. Nothing in it writes.
_Avoid_: Probe (that is the session at the car), query

**Ambient fit**:
What this car's ambient lighting has: its colour tier (7, 31, 64 or 127 colours) and whether it has brightness steps, a lit-area choice, Dynamic Colors and Rhythm Ambient. Read from the Fitment gates and kept while the service is away, so a moment without it does not make the Setting vanish. The editor shows only the rows the fit has; a backend that asks no gates has everything.
_Avoid_: Palette (that is the list of colours of one tier), capability

**Arrival**:
The moment a driver gets into the car, as far as the app can tell: a key unlock, a phone joining Bluetooth, an NFC tag tap, a phone on the hotspot, power on, or a memory-slot recall. An Arrival ends in one of three outcomes: **Load now** (the Profile is Loaded straight away), **Show picker** (the driver chooses, with a preselected Profile), or **Skip** (the app stays out of the way, for example the car is not parked). With the floating picker and the car on, every Arrival shows it, whatever was loaded recently. With the full screen picker, a repeat of the same driver and key, or a screen wake shortly after a Load that identifies nobody, is Skipped as the same session; switching the car off ends that session. The log still says "start-up".
_Avoid_: Start-up (except in the log line), login, detection

**Arrival sequence**:
The wait and the order of it between a sign of an Arrival and the decision: a key unlock or tag tap is checked 1.5 s later, so a phone's Bluetooth can join first; power on and a screen wake are checked unless one was made in the last two minutes and the car has not been switched off since; a check made before the car has said what it is doing waits 2 s and looks again, up to ten times, then decides anyway; a memory-slot recall is carried out at once; with the floating picker, the app starting while the car is on is checked like a power on. Switching the car off drops a check that is still waiting. The decision itself is the Arrival's.
_Avoid_: Start-up flow (except in the log line), debounce

**Navigation**:
Which screen of the app is showing and the rules that follow: Drivers is home and every other screen is one step deeper; going deeper slides the new page in, going back slides it away, a move between two deeper screens raises it from below, and showing the same screen again moves nothing. A screen says once whether a car event or a resume draws it again (not New driver or the phone picker, which hold something half done) and where Back goes. Leaving Settings is reported so the home screen card can be told.
_Avoid_: Router, screen stack

**App setting**:
One of the app's own choices, not a Profile's: which backend, whether seat and mirror movement is on, the driving side, which detection sources listen, how the picker looks. Kept on the device, the same for every driver.
_Avoid_: Preference (a Profile has its own preferences, such as auto-load), global setting

**Home screen card**:
The card on the car's home screen with the drivers loaded most recently (two to four) and a way into the app. A tap on a driver is a Load, the same as choosing them in the app. It is drawn by the app and shown by the **card add-on**, a second app under a package name the car's home screen accepts, which Settings installs and removes. Not the app's plain shortcut on the same strip, which only opens the app.
_Avoid_: Widget (except in code), chip, tile

**Ask even when sure**:
The App setting that shows the full screen start-up picker even when an Arrival identified the driver clearly; its countdown then Loads that driver. The floating picker is shown on every Arrival anyway.
_Avoid_: Always show picker, picker mode (the per-Profile choice it replaced)

**Your phone**:
The one paired phone a Profile names as its driver's. A Load asks the car to prefer and connect it, and, once **Check settings** has moved CarPlay between two phones on this car, moves CarPlay to it too (see **CarPlay phone**). It is not a key (keys say who has arrived).
_Avoid_: Preferred phone (except in the spec's table), CarPlay phone

**CarPlay phone**:
The phone CarPlay is running on now. The car's CarPlay service remembers the last one and goes back to it; that memory is separate from the car's favourite phone. It holds one device only, so moving CarPlay means letting go of the current phone, waiting for CarPlay to be idle, and then asking for the other (proven on a car 2026-12-09).
_Avoid_: Active phone, favourite

**Phone presence**:
Whether the car can tell that a particular phone is in or near it. Switching CarPlay to a phone that is not there drops the one that is, so a switch needs presence first. The car's connected list is what the app uses: it asks only for a phone the car lists as connected and able to do wireless CarPlay.
_Avoid_: Online, connected (the car's connected list is only the candidate)

**Staged photo**:
A photo pushed into the staging folder with adb. The app gives it to the Profile whose name or id matches its file name, once, and never lets it replace a photo uploaded later from a phone.
_Avoid_: Imported photo

**Echo window**:
The time after the app's own write to a Setting during which a change the car reports is taken as the echo of that write, not the driver's doing on the car's own controls. Seat ventilation's is 6 s (its write goes through the setting service), climate's 3 s. Outside it, a changed reading is the driver's and "Settings last used" hears about it.
_Avoid_: Debounce (that is the 700 ms wait after a burst of car announcements, a separate thing), cooldown

**Alert round**:
One switch-off, or Restore, of a set of Alerts, and finding out what really happened: act on each, read the car again at 1.2 s and write once more to any Alert (never driver monitoring) that is still wrong, and at 2.6 s report one outcome per Alert. A write to driver monitoring's own service that cannot go out yet waits for the service to bind, and is sent once. Nothing keeps an Alert that way afterwards; that is the Settle window's job.
_Avoid_: Kill all, enforcement

**Loaded bubble**:
The pill that follows a Load with the Profile's name, any safety system the Load turned off, and an Undo button. Under the headline it lists what the Load did not do as asked: left alone for a special mode, seat and mirrors not moved, waiting for Park, not kept by the car, failed. There is only ever one: in the app while the app is in front, otherwise floating or, where it may not float, on a small screen of its own; it moves with the driver and keeps the time it has left. One module decides those lines and one where the pill is. A **late problem** is one that comes in after the bubble was drawn (a seat that stopped short, a write that was still waiting on the car): the bubble is drawn again with it, without Undo once there is too little time to press it, and the Drivers screen keeps saying it until the next Load.
_Avoid_: Toast, snackbar

**Automatic brightness**:
A switch in the HUD setting. While it is on, the app itself moves the HUD's level between a Minimum and a Maximum from the light outside (the sun's height, and the car's light level when it gives one), through the drive. The HUD's own Brightness is then only where it starts. A level the driver sets by hand stops it for the rest of the drive. Choosing Guest, deleting the loaded Profile, or loading a Profile that doesn't set it (HUD not ticked, or saved without this switch), switches it off; Undo of that load switches it on again. Not a call on the car.
_Avoid_: Auto-dim, adaptive brightness

**CarPlay check**:
The step in **Check settings** that moves CarPlay from the phone it is on to the other paired phone and back, and asks the owner whether the car's screen showed it. It passes only when the move, the sighting and the move back all happen; until CarPlay is back where it was, the check owes the owner a move back, and a panel closed on the way shows that first next time.
_Avoid_: CarPlay test, CarPlay probe (the Car probe is read-only)
