<img src="app/res/mipmap-xxxhdpi/ic_launcher.png" width="96" align="right" alt="">

# Nag Killer

**Your BYD Sealion 7, set up the way you like it, every time you start it.**

Nag Killer runs on the car's own screen. It switches off the alerts you don't want, sets your
seats, opens your apps, and keeps a log of your trips, charging and battery health. No root,
nothing on the car's system is changed.

[![Latest release](https://img.shields.io/github/v/release/jasoisjaso/byd-nag-killer?label=download)](https://github.com/jasoisjaso/byd-nag-killer/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/jasoisjaso/byd-nag-killer/total)](https://github.com/jasoisjaso/byd-nag-killer/releases)
[![Licence: GPL 3.0](https://img.shields.io/badge/licence-GPL--3.0-blue)](LICENSE)
[![Shout me a coffee](https://img.shields.io/badge/shout_me_a_coffee-tip-orange)](#shout-me-a-coffee)

<a href="https://youtu.be/Y4R-WaEi63g"><img src="img/video.jpg" width="640" alt="Video: what Nag Killer does, in two minutes"></a>

▶ [What it does, in two minutes](https://youtu.be/Y4R-WaEi63g) · ▶ [How to install it](https://www.youtube.com/watch?v=ABNEyFDvFFk)

**New in 0.10.28:** what's playing on Live on the dash, with the cover in a ring that fills as the
song plays, and a new background round the gauge; the dash can stay up over phone maps; the trip
map while you drive; the phone follows the driver with Android Auto too; short top-ups and charges
with the car left on count; backup by code; BYD's light effects go with the driver. On cars before
release: Now Playing (CarPlay on my car, Android Auto on another Australian Sealion 7, before its
new look), the dash over phone maps (Android Auto, in its author's build) and the phone switch with
Android Auto (a tester's car). Not on a car yet: the rest, the new dash look included.
Everything is checked by the app's tests and screen checks in all 8 languages.
[What's new](https://github.com/jasoisjaso/byd-nag-killer/releases/latest)

**Live on the dash.** Your own live stats on the driver's display, where BYD's
map goes: a power meter under the speed, this drive's usage, and the range you'll actually get
the way you drive. ▶ [Watch it on the car](https://youtu.be/D5rr6Uig6mQ) · [How to turn it on](#live-on-the-dash)

**Got a Tang or another BYD?** I'm looking for owners to help test it on theirs. [Here's how to help](https://github.com/jasoisjaso/byd-nag-killer/discussions/57).

## Features

**Nags off, every start.** BYD turns these back on each time you start the car. Nag Killer
switches the ones you pick off again within seconds:

* Driver monitoring (fatigue and distraction alerts), or only the distraction alerts
* Lane assist, completely or steering only (keeps the lane warnings; experimental, Sealion 7
  only, [#83](https://github.com/jasoisjaso/byd-nag-killer/issues/83))
* Speed limit chime
* Child presence alarm
* Emergency braking, cross traffic brake, emergency lane keeping\*

\*Safety systems. Never touched unless you switch them on, and the app asks you to confirm.

**Quick button.** A floating button, over CarPlay too, that switches your chosen nags off in one
tap.

**Driver profiles.** Two drivers, each with their own nags, seat heat, seat position,
drive mode, regen braking, steering feel, brake feel, apps and quick button. Tap your initial to switch, and the seat
moves to your spot.

**Seats.** Fan or heat on at every start, or Auto by the outside temperature. Passenger and rear
seats can stay off until someone sits in them. Heated wheel, rear seat heat and roof sunshade
too, where fitted.

**Hot day start** (new). On a hot day the A/C goes on Max cooling for the first minute, and
in Park the front windows drop a little to let the hot air out, then close.

**Open at start.** Your apps open by themselves when the car comes on, two side by side if you
like, or one playing in the background.

**Live, and a mini window.** Speed and power dials, this drive's use, top speed and peaks, and
the range you'll actually get. The mini window keeps the key figures in a small card over maps,
CarPlay or music, and Live on the dash puts them on the driver's display.

**Trips, charging and battery health.** Every drive and charge with what it cost, savings
against petrol, and a battery health figure from a proper full-charge test. Your data stays on
the car.

| | |
|---|---|
| ![Nags](img/main-screen.png) | ![Start-up: seats and apps](img/seats.png) |
| ![Trips](img/trips.png) | ![Battery health](img/health.png) |
| ![Driver profiles](img/drivers.png) | ![Charging](img/battery.png) |

## Install

**Easiest: the install page, in eight languages:
[jasoisjaso.github.io/byd-nag-killer](https://jasoisjaso.github.io/byd-nag-killer/)**

You need a Mac or Windows computer on the same Wi-Fi as the car for a few minutes. The car
won't install apps from a USB stick or its own browser.

<a href="https://www.youtube.com/watch?v=ABNEyFDvFFk"><img src="img/install-video.jpg" width="480" alt="Video: how to install Nag Killer, step by step"></a>

▶ [Watch the install, step by step](https://www.youtube.com/watch?v=ABNEyFDvFFk), or follow the steps below.

**1. Turn on debugging in the car** (parked):

1. Settings > System > Version.
2. Tap the white words **"Factory reset"** 7 times, about two taps a second.
   **Never tap the blue Reset button. It wipes the car.**
3. Turn the screen to portrait, tap the first grey button, **"CONNECT USB TO ENABLE DEBUGGING
   MODE"**, then turn the screen back.

**2. Run the installer.** Paste one line and press Enter. It finds the car, downloads and
installs the app, and sets it up. Its files go in a `nag-killer` folder in your Downloads.

* **Windows:** press the Windows key, type **PowerShell**, Enter, then paste:

      [Net.ServicePointManager]::SecurityProtocol = 'Tls12'; irm https://raw.githubusercontent.com/jasoisjaso/byd-nag-killer/main/install/install-windows.ps1 | iex

* **Mac** (or Linux): open **Terminal** and paste:

      bash -c "$(curl -fsSL https://raw.githubusercontent.com/jasoisjaso/byd-nag-killer/main/install/install-mac.command)"

Rather download a file? Every release has
[`nag-killer-installer-windows.zip`](https://github.com/jasoisjaso/byd-nag-killer/releases/latest/download/nag-killer-installer-windows.zip)
(unzip, double-click `install-windows.bat`; if Windows warns you, More info > Run anyway) and
[`nag-killer-installer-mac.zip`](https://github.com/jasoisjaso/byd-nag-killer/releases/latest/download/nag-killer-installer-mac.zip)
(in Terminal type `bash ` with a space, drag `install-mac.command` in, Enter).

When the car asks **"Allow USB debugging?"**, tick Always allow and tap Allow. That's it.

<details>
<summary>Install by hand with adb instead</summary>

1. Download `naglab.apk` from [the latest release](https://github.com/jasoisjaso/byd-nag-killer/releases/latest)
   and Google's [platform-tools](https://developer.android.com/tools/releases/platform-tools).
   Put the APK in the platform-tools folder.
2. Find the car's IP under Settings > Wi-Fi > your network.
3. In a terminal in that folder (`.\adb` on Windows, `./adb` on Mac):

       adb connect 192.168.1.50:5555
       adb install -r naglab.apk
       adb shell cmd notification allow_listener au.jaso.naglab/au.jaso.naglab.NagListener
       adb shell appops set au.jaso.naglab SYSTEM_ALERT_WINDOW allow
       adb shell appops set au.jaso.naglab GET_USAGE_STATS allow
       adb shell pm grant au.jaso.naglab android.permission.WRITE_SECURE_SETTINGS

4. Open Nag Killer in the car. If a line in the menu says the background helper isn't running, or
   that the car hasn't allowed the app yet, tap it, tick Always allow, then tap Allow.

</details>

**Updating:** in the app, About > Check for update (debugging on). Settings are kept.

**Does it survive a BYD update (OTA)?** So far, yes: the app and all its settings stay on the car.
My Australian Sealion 7 went to V3.2.0 with the app installed, and the Android side of the head unit
came through unchanged, file for file, with debugging still on. On the
[German Sealion 7 forum](https://www.byd-sealion7-forum.de/forum/thread/627-apps-die-getestet-sind-und-funktionieren/?pageNo=3)
an owner kept everything going from 3.2.3 to 3.3.0. A BYD update can switch debugging off, though.
The nags are still kept off without it, but updates, Open at start and the background helper need
it, so turn it on again if it's gone (Keep debugging on, below, does that by itself from 0.10.25).

**Keep debugging on (new in 0.10.25):** the car sometimes switches debugging off by itself
(after a BYD update, and on some cars after a restart). Updates, Open at start, Keep Wi-Fi on and
the background helper all need it, so Nag Killer now switches it straight back on. It needs one
permission that only debugging can give, so it's given once while debugging still works: the
installers and the in-app update do it, and the app does it itself the next time it starts with
debugging on. Switch it off under About > Check for update if you want debugging to stay off.
The car report says whether it's on, whether the permission is there, and what it last did.
On my Sealion 7 it had debugging back within 2 seconds, both when I switched it off by hand and
when a screen restart switched it off. It hasn't been on a Shark 6 or a Sealion 5 yet.

**Taking it off** (before a service visit, say): turn debugging on and run the remover the same
way as the installer: the same line with `uninstall-` in place of `install-`, or
`uninstall-mac.command` / `uninstall-windows.bat` from the installer zip. It asks whether to keep your settings and trips on the car, so they're
back when you install again, or to remove everything. Either way it first saves a copy of the app,
your trip log and (from 0.10.17) all your settings, drivers and trip history on your computer,
in a `nag-killer-backup` folder. If the service wipes the car anyway, run the installer from the same
folder afterwards: it asks to put the saved settings back. The app on the car has to be 0.10.17 or
newer for its settings to be saved, so update it before you run the remover. It's new: tried on
plain Android 11 and a pretend car so far, not yet on a real one, so post an issue if it trips up.

## Using it

The menu on the driver's side (left on a left-hand drive car, right on a right-hand drive car)
has **Nags, Start-up, Trips, Charging and Health**. About, at the bottom,
has the version, updates (Check for update shows what's new before you install), the car report and
Back up to your phone.

* **Nags:** flip the switch beside a nag. It goes off now and at every start, and the row says
  **Kept off**. Flip it back and the car goes back to how it was. The sliders beside Driver
  monitoring and Lane assist choose how much of each goes off.
* **Quick button:** on Nags, under the safety systems. Show it, pick what one tap switches off. Hold and drag to
  move it.
* **Tow mode:** on Nags, beside the Quick button (test build 0.10.29-exp3,
  [#49](https://github.com/jasoisjaso/byd-nag-killer/issues/49)). For a bike rack or trailer that sets
  off the rear sensors: rear cross traffic alert and its brake go off, and the parking sensors, front
  ones included, go quiet in R and come back when you leave it. For one drive, unless you take out
  "Switch off at the next start"; then every start says it's on. What it switched off is put back at
  the next start. An earlier build did this on my car while parked; the faster press in R, the box and
  the home screen button haven't been on a car yet, and it hasn't been tried with a rack or trailer on.
* **Start-up:** seats, sunshade, Open at start and Keep Wi-Fi on. Open at start and Keep Wi-Fi
  on need debugging left on in the car.
* **Driver profiles:** tap the person button at the top of the menu, then Add driver. With two
  drivers, tapping who's driving opens that driver's page: cabin light, temperature, HUD, seat,
  Driving and Phone, each in its own tile. To set each person's seat, sit it their way and tap
  **Save seat** on their page (in Park). Drive mode, regen, steering feel and brake feel are in
  the **Driving** tile. **Cabin light** has eight colours to tap, and **More colours** for the
  car's whole range: drag along the strip and the cabin changes as you go. **Back** puts the
  cabin back as it was, **Keep** keeps the colour. Names, the **Who's
  driving box at start**, the **Driver button** and what each driver keeps for themselves are
  in **Driver set-up**, behind the sliders button on the page.
* **Comfort buttons:** Start-up > **Comfort buttons** (next to Seats). A small card on the car's
  home screen with seat heat and seat fans for both front seats, and wheel heat on cars that
  have it. Each tap goes the way the car's own buttons do (off, high, low, off), hold and drag to move it. **Background** sets how solid the card is (50% at the least, so the icons stay readable).
* **Hot day start:** on Start-up. Pick the temperature it kicks in at (28°C to start with).
* **Live:** the round dial at the top of the menu. Speed, power and regen, this drive's use, top
  speed and peaks, and the range you'll actually get. Shows all-wheel or rear-wheel drive when
  the car says which. Tap the power dial to switch between kW and PS (KM in Polish). The
  settings button at the top right has the mini window and Show on dash.
* **Preheat battery:** the button next to Live's settings button, on cars that have BYD's
  preheat switch. See [Battery preheating](#battery-preheating).
* **Mini window:** Live > settings button > **Mini window**. A small card with power, this
  drive's kWh/100 km, your range and the battery; plugged in, it shows charging power, battery,
  time to full and range added per hour. Hold and drag to move it, tap it to open Live. **Home
  screen only** (on to start with) keeps it off other apps; switch that off to have it over
  CarPlay and maps too. **Background** sets how see-through the card is. It hides while BYD's
  pull-down panel (Wi-Fi, Bluetooth, brightness) is open and comes back when it goes up.
* **Battery test:** on Health. Start it at 10% or less and charge to 100% on AC without driving.

### Live on the dash

From 0.10.16. It reads the car and draws its own picture where BYD's map sits on the driver's
display. The one thing it sets on the car (from 0.10.17) is the size of the dash's navigation
display, the same way the car's own Instrument settings page does.

![Live on the dash](https://img.youtube.com/vi/D5rr6Uig6mQ/hqdefault.jpg)

1. **Update to 0.10.16 or later:** About > **Check for update** (debugging on in the car, as
   for any update).
2. **Show the map view on the dash:** press the button on the **right of the steering wheel**
   that switches what the dash shows, until BYD's map is on it.
3. **Turn it on:** open **Live** (the small round dial at the top of the menu), tap the settings
   button at the top right and switch on **Show on dash**. The map area turns into the Live dash
   within a second.

The picture needs the dash's navigation display at **Full**. From 0.10.17 the app sets that by
itself when you switch Show on dash on, and once at each start while the car is in Park. When you
switch Show on dash off it goes back to the size you had, unless you've changed it yourself since.
If the dash doesn't change within half a minute, set it by hand: in the car's settings, under the
instrument (dash) settings, set the navigation display to Full.

What it shows (from 0.10.18): one round gauge in the middle, under BYD's speed. Power fills the
band clockwise from 0 at the top in your drive mode's colour, regen anticlockwise in orange, and
the band gets deeper as power climbs. The power figure is in the middle, the drive mode is a badge
at the bottom, and a thin mark holds your recent peak for a moment. Sport gets a carbon face and
a red glow. When you change drive mode, a light runs once round the gauge after BYD's own mode
card has gone. On the left, this drive: its kWh/100 km, a small scale comparing it with your recent
use, the distance and how much regen won back. On the right, the range you'll actually get the way
you've been driving, and your recent use. From 0.10.28 a faint pattern of glass facets sits
round the gauge in the drive mode's colour (white, green in Eco, red in Sport), lighter by day;
it doesn't move, and each side's figures sit on a dark panel in front of it (not on a car yet).

The car only updates its power figure about once a second, so the needle glides from one figure
to the next over the time the car takes between them, instead of jumping and waiting.

* **Back to BYD's normal dash:** press the same right steering wheel button. Your stats come
  back when you switch to the map view again. To switch it off for good, switch **Show on dash**
  off in Live's settings.
* It stays on until you turn it off, including after the car restarts. It comes down by itself
  when the car goes to sleep, and comes back by itself on the next start, after a night parked
  too. Switching the dash view away and back doesn't bury it under BYD's map.
* **Day and night:** it has day colours for when the dash is light (the same
  picture on light grey) and stays black at night. It goes by the car's own day and night
  setting, the one the screens and the dash follow.
* **CarPlay and Android Auto:** while they're connected but not navigating, the Live dash stays.
  Once they start navigating, their map takes over the dash. With CarPlay it doesn't hand
  back when the route ends (a BYD bug); it comes back when CarPlay disconnects or you start a
  route on BYD's own map.
  **Keep over phone maps** (Live's settings, off by default, from 0.10.28, by
  [@seanus94](https://github.com/seanus94)) keeps the Live dash up while they navigate; the
  directions stay on the car's screen. It uses Android's accessibility list: the app puts its own
  entry in while the switch is on and the car is on, takes it out again when you switch it or
  **Show on dash** off, and reads nothing on the screen. Works with Android Auto on an
  Australian Sealion 7, also when a route is already running at the start; not tried with CarPlay yet.
* **What's playing:** **Show Now Playing on dash** (Live's settings, off by default, from
  0.10.28, by [@m1ckyb](https://github.com/m1ckyb), idea and layout by
  [@syonius](https://github.com/syonius)) puts the song on the right: your range
  over your recent use on the left of that side, and a round cover beside them in a thin ring that
  fills as the song plays, then the name on up to two lines, the artist and the running time
  (1:42 / 3:58). No ring and no time when the source doesn't say how long the song is. It only
  reads. Works with CarPlay and with Android Auto on Australian Sealion 7s; the round
  cover has been on my car. From 0.10.29-exp2 it looks in more places on the car for the cover of
  the car's own music apps (not on a car yet); it never downloads one.
* **BYD's own navigation:** the Live dash covers BYD's map, turn-by-turn included. Switch
  **Show on dash** off while you follow a route.
* **This drive against recent use, on the Live page too:** the dash's scale under this drive's figures,
  green when you're using less, amber when more. It follows "Compare with long-term use".
* **Side camera when indicating** (Live's settings, off by default, Sealion 7 only, in the test
  build 0.10.29-exp1, [#101](https://github.com/jasoisjaso/byd-nag-killer/issues/101)): in D,
  indicate left or right and that side's camera takes over that side of the dash. It looks back
  along the side of the car like a door mirror and goes 1.5 seconds after the indicator stops.
  Nothing shows with the hazards on or out of D, so BYD's reverse view has the cameras to itself,
  and if the picture stalls your figures come back instead of a frozen one. It needs debugging
  left on in the car. It only reads the cameras: nothing is recorded and no picture leaves the
  car. It's an extra, not a mirror, so keep using your mirrors and shoulder checks. On my car at
  home the sides were right and reverse still came up, and it works on other owners' Sealion 7s in
  Australia and Europe. If the cameras don't start, another camera app may have them: from
  0.10.29-exp2 the app tries again every 5 minutes in D.
* **kW or PS:** the dash follows the choice on the Live page.
* **Only shows after BYD's navigation has been opened?** Seen on some European all-wheel-drive
  cars. In Live's settings, with Show on dash on, switch on **Open BYD navigation at start**: at
  each start it opens BYD's navigation for a moment, then goes back to what was on screen. Off by
  default, and it steps aside if CarPlay or Android Auto is on screen. It works through the
  car's debugging, so debugging has to be left on in the car; when the car has switched it off,
  nothing opens until it's back on. From 0.10.25 it tries again when debugging doesn't answer
  at first, and waits for Keep debugging on to bring debugging back. Those tries haven't been
  confirmed on a car yet. Still empty? Send a car
  report (About > Car report > Send it) and post the code on
  [#53](https://github.com/jasoisjaso/byd-nag-killer/issues/53).
* **Battery preheating** shows in the middle of the gauge while it's happening. See
  [Battery preheating](#battery-preheating).
* **Low battery** (experimental, Sealion 7 only, from 0.10.23,
  [#90](https://github.com/jasoisjaso/byd-nag-killer/issues/90)): under 15% BYD's "plug car in on
  time" warning covers the right of the dash, so the range moves to the left column and this drive
  to the right. They swap back once the battery is over 20%. Not yet seen on a car under 15%; a
  photo in #90 helps. On the Shark 6 the range stays on the right.
* Tested on an Australian Sealion 7 RWD. If it looks wrong on yours, a photo of the dash in
  [#53](https://github.com/jasoisjaso/byd-nag-killer/issues/53) helps.

### Battery preheating

From 0.10.18. Before a fast charge in the cold, the car can warm its battery so it charges
quicker. Nag Killer shows it in front of you and gives you the switch.

* **On the dash:** while the battery warms, an amber battery with heat rising off it and
  **Battery warming**. When the car says it's done, a white tick and **Battery ready** for
  2 minutes (some cars may skip straight to off, and then the sign just goes). The rest of the
  time nothing shows. With Live on the dash on, it sits in the middle
  of the gauge; with it off, a small pill shows low on the dash, only while it's happening.
* **Preheat battery button,** next to the settings button on the Live page. It does the same as
  the switch in BYD's own settings: tap once, then **Tap again to start** within 5 seconds
  (preheating uses battery energy). While it warms the button is amber; one tap stops it. If the
  car says the battery is already warm enough, the button is grey and a tap only says so: nothing
  is sent. It only shows on cars that have BYD's preheat switch.
* It shows the car's own preheating state, not a temperature. The cell temperature isn't
  available to apps on the car's screen (see
  [#69](https://github.com/jasoisjaso/byd-nag-killer/issues/69)).
* It's the one charging setting Nag Killer changes, and only when you tap the button. It sends
  only BYD's own on and off, then checks the car's reading to see it took.
* Checked so far on a warm Australian car (it says no preheating needed). Not yet seen on a cold
  car: if it doesn't come on, or stays up after, send a car report and post the code on
  [#69](https://github.com/jasoisjaso/byd-nag-killer/issues/69).

<details>
<summary>More detail on each feature</summary>

**Driver profiles.** Per driver: nags kept off, quick button set, driver's seat heat/fan and
Auto temperatures, seat position (driver 1 = the car's Position 1, driver 2 = Position 2), Open
at start and background app, sunshade, Keep Wi-Fi on, drive mode (Normal, Eco or Sport), regen
braking, steering feel (Comfort or Sport) and brake feel (the car's Brake assist mode, Comfort or
Sport). The last four are in the Driving tile on each driver's page, and are only ever set in Park.
Every change on the page is read back from the car. When the car takes it nothing more is said;
the top line speaks up only when a change didn't go in, has to wait, or the car didn't say; with
no reading the tile says "No reading" instead of guessing. In Driver set-up, three more
things can be each driver's own (on by default for a second driver added from 0.10.24, off for
drivers added before): the cabin light (colour and brightness), HUD height and brightness (set when
the car is standing still), and the cabin temperature (only set while the A/C is on). The cabin
light takes any of the car's 127 colours. The swatches and the More colours strip are drawn in the
colours BYD's own light page uses for each number, and they matched the cabin on my car. Brightness runs from Off (0 where the word
is too long for the button) to 5. BYD's own **dynamic
multi-colour** and **music rhythm** effects run the light by themselves, so picking a colour or Off
switches them off, and the page says so. They are each driver's own (from 0.10.28, not on a
car yet): a switch to a driver with a plain colour puts them off, and the driver who had them on
gets them back. The colour is sent and read back, and a colour that never showed in the cabin
isn't saved as the other driver's, brightness and the next start included from 0.10.28 ([#113](https://github.com/jasoisjaso/byd-nag-killer/issues/113)). **Who's
driving box at start** (new look in 0.10.25, tried on my car): top centre over the
car's screen, both drivers as tiles saying what switching brings (seat position, cabin light,
temperature, and any safety system that driver keeps off), a close button and a bar that runs
out after 10, 20, 30 or 60 seconds. A tap on the other driver switches; closing it, a tap
outside it or the time running out changes nothing. On for a second driver added from 0.10.25;
cars that already had two drivers keep what they had (switch it on in Driver set-up). The **Driver button** can be Off, **Home
only** (the car's home screen; it steps aside over CarPlay, maps and other apps, like the mini
window) or Always. A button you already had stays over every app, as it was, until you pick Home
only in Driver set-up; a second driver added from 0.10.25 starts with Home only. When the app
can't tell which app is in front, Home only shows the button everywhere. Drivers are shown by
their initials; they no longer have a colour of their own. **Phone
follows the driver** (experimental, a test feature, Sealion 7 only, off by default,
[#50](https://github.com/jasoisjaso/byd-nag-killer/issues/50)): pick each driver's phone from the
phones the car knows. In Park, at a driver switch and about 20 seconds after each start, the
driver's phone becomes the car's favourite and is connected, the other phone is taken off CarPlay
or Android Auto, and CarPlay or Android Auto comes up on the driver's phone, whichever it has been
on in this car before. The other phone can stay connected by Bluetooth, and one on a cable is left
alone. If the driver's phone isn't connected after 15 seconds and another one is, the app asks the
car for it anyway, the way the car's own phone page does (from 0.10.28; the
idea is @chrisfriday's). The other phone comes off CarPlay or Android Auto while the car looks. If
the driver's phone isn't there it gets it back after about a minute, and the next starts leave it
alone until that phone has been seen again. From 0.10.28 the app only calls it done when
CarPlay or Android Auto is really up, not while the car is still connecting, and leaves the car's
Wi-Fi alone meanwhile (on a tester's car with Android Auto). When it doesn't come up on the
driver's phone and no other phone had it, the app asks the car once more, in Park only (test
build 0.10.29-exp1, after a tester's start where the car gave up; not on a car yet). From
0.10.29-exp2, when the car is on a home Wi-Fi, the app takes it off that before it asks for Android
Auto, because Android Auto needs the car's own hotspot (needs debugging on; not on a car yet). Don't switch
driver mid-call. When the car can't say which phone is connected, the app only sets the favourite.
CarPlay moved both ways between two iPhones on one Sealion 7 (25 December); the swap at a start
hasn't been seen on a car yet. One Sealion 7 with two Android Auto phones took the other phone off
Android Auto; asking for it on the driver's phone is new and hasn't been on a car. Switching
ambient lights off is meant to put the car's own colour back, which hasn't been checked on a car
yet. The same for everyone: passenger and rear
seats, the wheel, prices, battery test, sharing, updates. Switching changes nags and seat heat at
once; the seat moves in Park, or at the next Park. At each start a strip says "Driving: Jaso"
with a Change button. It's orange if that driver keeps a safety system off. With "Who's driving
box at start" on in Driver set-up, the box comes up at each start instead.

**Seats.** Off, Fan low/high, Heat low/high or Auto per seat. Auto puts heat on below your "Heat
below" temperature and the fan on above "Fan above". Set once per start; turn one off mid-drive
and it stays off. "Only when someone's in it" keeps passenger and rear seats off while empty.
"Move the driver's seat" moves to or saves the car's two seat positions.

**Sunshade.** Off, Always, or When cool. Opens once about 10 seconds after start, to your "Open
amount". It only ever opens the blind. Hidden on cars without one.

**Hot day start.** Off, or on above your temperature (outside, as the car reads it). At the
start: A/C on with Max cooling for one minute, then back to the temperature you had (or one you
pick). If the car is in Park, the front windows open to 15, 25 or 50% for that minute and close
again. Driving off inside the minute closes them, or keeps them open for the rest of the minute
under 60 km/h if you pick that. They also close if the car turns off. Rear windows are never
touched. A locked car (a remote pre-cool from the BYD app) is left alone.

**Car colour.** Tap the car picture in the menu to pick your paint colour. It only changes Nag
Killer's own picture.

**Open at start.** One or two apps (side by side in the car's split screen), plus an optional
background app. Music apps marked "Silent play" start without coming on screen. Leaves CarPlay
and Android Auto alone.

**Keep Wi-Fi on.** Wireless CarPlay and Android Auto switch the car's Wi-Fi off; this turns it
back on. If the car turns it off four times in ten minutes it stops fighting, and when CarPlay or
Android Auto ends it puts Wi-Fi back on about 10 seconds later and looks for your network.
Tested with CarPlay; not yet confirmed with Android Auto. It also starts fresh when the head unit wakes from
a night parked, and checks once a minute while the car is on if Wi-Fi is off.

**Join this Wi-Fi at start** (from 0.10.23, under Keep Wi-Fi on). Pick one of the car's saved networks,
for example your phone's hotspot. A minute after each start the app switches Wi-Fi on and asks the
car to join that network. Android only shows an app the saved networks if it has location access,
so the app gets that when you open the list (never at setup); this doesn't read where you are or any
password. Idea and first code by Mitch ([@MBj1703](https://github.com/MBj1703)).

**Trips.** Copies the car's own trip counter, so figures match the dash. Stops under 10 minutes
join into one trip. A card with three tabs adds things up: **Since start** (0 at every car start),
**Long term** (your recorded trips until you tap Reset) and **Since charge** (starts again once the
battery has gone up 2%, or 1 kWh by the car's own count), each with distance, time, kWh, kWh/100 km and average speed. Reset works
while driving too and asks first. A second range figure, "~", is worked out from your own driving. Each trip shows the
battery from start to end and how much it used, like "45% → 34% = 11%". A copy of
the log is saved as `trips.csv` in `/sdcard/Android/data/au.jaso.naglab/files/`.

**Map my trips** (off by default, on the Trips page under Record trips). Says what it does and asks
first. While you drive, the app then saves the car's GPS position, speed and power. Tap a
trip with a › and the left side becomes that trip: its figures, and its route on a dark street map,
with the time it began and ended and round clock times along the way. Green is where slowing put
energy back into the battery. Under the map is the drive's power from start to end: touch it to read
the time, speed and kW at that point. (Drives recorded on test builds before 0.10.27-exp4 have
the route and times only.) Pinch or double tap to zoom; Full map opens it big; X goes back to the last trip. This
works while driving too, and tapping the drive you're on (the row that says "now") shows it so far,
following the car; a finger on it lets you pinch and move it, and it follows the car again 10 seconds
after you let go (from 0.10.28, not on a car yet). When the drive ends it stays as a finished trip.
The **Live** page can show it too (Car | Map in the middle).
GPS is only used while driving and for a minute after. The map is
[OpenStreetMap](https://www.openstreetmap.org/copyright), no account or key needed; without internet
you still see the route, and the map says so only when nothing has loaded since it opened, or
nothing for 20 seconds while several squares fail, not when one square is slow (from 0.10.28). It loads over whatever the car is on, its own mobile data included (about 1
to 3 MB an hour of looking at it). Some cars, seen in Europe, keep sideloaded apps off their own SIM;
the app then asks the car, through the background helper, to let it through, and asks again when an open
map stops loading (from 0.10.28, not on a car yet). When you switch it off
you can delete the saved routes.

**Back up to your phone** (About): your settings, drivers, trips and battery test as one file
(`settings-backup.txt`, the same one the remover saves). With the car on Wi-Fi or your phone's
hotspot, a phone on the same network opens the address shown and downloads it; keep it in Files,
iCloud Drive or Google Drive. To put it back after the car is reset, put the file in a
`nag-killer-backup` folder next to the installer and run the installer. Nothing goes to a cloud
from the car unless you tap Save online.

**Save online** (About > Back up, from 0.10.28, not on a car yet): the same file, locked on the
car with a 16-letter code it shows you, kept on our server for 14 days and then deleted. To put it
back, even after a reset once Nag Killer is installed again: About > Back up > Put back from a code.
Neither copy has the map routes of your trips in it.

**Charging.** Each charge with kWh and cost (enter your AC and DC prices). The car keeps no record
of when charging started, so a charge row shows when the car was parked ("Parked 6:09 pm –
8:12 am"). If the app was running while it charged, it shows the real times. AC costs include
charging losses, 8% unless your battery test measured yours. When the car gives a reason a charge
stopped, the row says it in the car's words (for example "Car says: finished").
A short top-up counts too: a rise of 1 kWh or more in the car's own count is a charge even when
the battery % moved less than 2 (from 0.10.28, not on a car yet). A charge with the car left
on counts too, also in the middle of a drive (from 0.10.28, not on a car yet): it shows once
you drive on, and the drive to the charger and the drive after it are two rows, as they are when
you switch the car off there. Since start still counts the whole way.
The card on top has a Week / Month / Year switch, like Trips: kWh charged, how many charges, what
they cost and the average per kWh. A charge can be AC, DC or **Free** (your own solar, or a
charger you didn't pay for, #94): its kWh still count, it just costs nothing, and if part of it
came from the grid you can type what that part cost. When there's DC or Free in the period, a bar
shows the split with what each cost (Free: roughly what it saved at your AC price), and in the
chart free energy is striped. The newest charge you haven't sorted has three buttons under it
(your AC price, Free, Other) so it's one tap.
Parked, it also says when the battery last got to 100% and how far you've driven since: the
Blade battery wants a full charge now and then to keep its percentage right.

**Health.** What a full battery holds now against new (82.56 kWh, or 91.3 kWh on the European
Excellence AWD), against BYD's 70% warranty line. The battery report is a one-page summary you
can open on your phone over Wi-Fi. It's the car's battery computer's figure, not an independent
test.

</details>

## Privacy

The side camera on the dash (off unless you switch it on) reads the car's two side cameras while
the car is in D. The pictures go straight to the driver's display: none is saved, and none
leaves the car.

Everything stays on the car, with these exceptions:

* **Update checks**, only when you tap Check for update or switch on the check at start.
* **A car report you choose to send** (About > Car report > Send it, then Send). Only on that tap,
  never by itself. It's the report you've just seen on screen (no VIN, serial numbers or names),
  it goes to our own server, and you get a short code to post with your question.
  Only the developer can open it, and it's deleted after 90 days. Two things in it to know about:
  * From 0.10.23 every report (the daily one too) carries an **anonymous car ID**: a random ID the
    app makes on its first start. It lasts, so reports from the same car count as one car. It isn't
    made from the VIN, serial number, network address or anything else about the car or you, and
    it isn't the battery-sharing ID. To start a new one: About > Car report > Anonymous ID > Make a
    new ID. A settings backup leaves it out.
  * The phones part lists each paired phone by role only (driver 1's phone, other phone 1) with
    the **last 4 characters of its Bluetooth address**, so I can tell phones apart. Never the
    phone's name or its full address.
* **A daily car report, if you turn it on** (Car report > Send up to 4 a day for a week). Off
  unless you switch it on. Test builds ask you once, and nothing is sent if you say no. When
  it's on, the same report goes up to 4 times a day, only while the car is being driven or
  charging and at least 2 hours apart, with a random tester number (so the week's reports can be read
  together). It switches itself off after 7 days. Same server, same 90 days. If you said yes
  to an earlier test build's "once a day", it stays once a day until you switch it on again.
* **An installer log you choose to send**, only if the installer or remover stops and you type
  `y` when it asks. It's what the window showed (the Wi-Fi addresses it tried and what the car
  answered), with your home folder replaced by `~` and Windows' computer and user name left
  out. Same server, same code, same 90 days.
* **A backup you choose to save online** (About > Back up > Save online, only on that tap). It's
  locked on the car before it goes, with a key made from the code you're shown; the server only
  gets the locked copy, filed under a scrambled form of the code, so nobody can open it without
  the code, the developer included. The car keeps your last code. Deleted after 14 days.
* **The map, if you turn on Map my trips** (off unless you switch it on). Routes stay on the car
  for 90 days and aren't in car reports, settings backups or `trips.csv`. Opening a trip loads the
  map pictures from OpenStreetMap, so its servers see the car's network address and which area
  you're looking at, not your route. That can be over the car's own mobile data.
* **Battery test results** are shared so owners can compare batteries at similar distances. On
  by default, shown clearly on the Health page, and off with one tap (your result is then
  deleted).

Two things that never leave your hands but are worth knowing about. The remover copies your
settings and trips to your own computer (the `nag-killer-backup` folder), and the app keeps the
same copy in its own folder on the car (`settings-backup.txt`, next to `trips.csv`, refreshed
when you leave its screen). Back up to your phone hands that same file to a phone on the car's
Wi-Fi while its box is open, and nothing else. And the mini window's Home screen only uses Android's own record of
which app is in front. It's read on the car and goes nowhere.

<details>
<summary>Exactly what a shared battery result contains</summary>

Sent: battery health and size, the percent the test started from, month of the test, charger kWh
if you typed it, the kWh that went into the battery during the test (`into_kwh`, when the car
gives it), the driving check after the test (`drive_kwh`, the car's trip counter, and `drive_bat`,
what the battery figure went down by over the same drives), odometer rounded to 1,000 km,
energy use since new, share of fast charges, the
car's software version and command numbers, the app version, a random ID (so a retest replaces
your result), and your country (worked out from the connection, the address isn't kept).

Never sent: VIN, location, trips, charges, your name. The code is in
[`Share.java`](app/src/au/jaso/naglab/Share.java).

![What's shared](img/whats-shared.png)

</details>

## Compatibility

| Car | Status |
|---|---|
| Sealion 7, Australia | Tested daily on the developer's car, now on BYD's V3.2.0 update |
| Sealion 7, Europe | Confirmed by owners |
| Shark 6 | Supported from 0.10.21, tested on an owner's car over a dozen builds ([#22](https://github.com/jasoisjaso/byd-nag-killer/issues/22), [#57](https://github.com/jasoisjaso/byd-nag-killer/discussions/57)). Nags off at every start, Live, the dash and the mini window with every drive mode by name, and fuel beside the battery. Drive mode per driver (Normal, Eco or Sport, in Park) from 0.10.23, confirmed on Peter's Shark ([@pvandenh](https://github.com/pvandenh)). Not on the Shark: moving the driver's seat at start, and detecting trailer mode (the car doesn't report it). No battery health test: a plug-in hybrid keeps about 20% in reserve, so it can't reach the test's 10% start. |
| Sealion 5 | A test page from 0.10.23 ([#63](https://github.com/jasoisjaso/byd-nag-killer/discussions/63)), on this car only: About > Sealion 5 test. Parked, try each nag off once; **Keep off at every start** then keeps off only the switches that read back off on your car, and lane assist Off or Warning only. Keep off at every start is confirmed on kosmos5457's car after a normal power-off (all six switches, lane Off included). Nothing else in the app changes anything on this car. If the car refuses three tries in a row, it has another go 10, 20 and 40 minutes later before it waits for the next start (0.10.28, not on a car yet). After a full screen reboot (not the usual power-off) the app comes back by itself, but its background helper sometimes doesn't, and then after the next power-off nothing runs until you open the app once; from 0.10.28 the car report says why the helper didn't start. |
| Tang | Some may run the same software as the Sealion 7. Please don't install yet; [send a version screen photo](https://github.com/jasoisjaso/byd-nag-killer/discussions/57) first |
| Other BYDs | Unknown. [Send a version screen photo](https://github.com/jasoisjaso/byd-nag-killer/discussions/57) first |
| DiLink 3 (older Atto 3, Dolphin, Seal, Seal U / Sealion 6) | Won't work |

The app reads BYD's command numbers from the car itself, so firmware updates that move them are
handled. On a car that isn't on the Sealion 7's software (checked when the app starts), it only
reads and changes nothing (on a Sealion 5, only the test page changes anything); the car report says which. Got another BYD? Don't install it yet. Post a photo of your car's version screen (VIN
covered) with the model, year and country in [this discussion](https://github.com/jasoisjaso/byd-nag-killer/discussions/57). Everyone who helps test gets
their name here and in the release notes.

## What car reports have shown

Owners who send car reports (About > Car report) help everyone. These are things seen on
several cars, not just one. Last updated 22 Dec 2026, from 21 cars.

* **The Sealion 7's screen restarts by itself around 2:30 am** on most nights, in Australia and
  Europe and on every BYD software version seen so far. Nag Killer came back on its own after
  every one of these restarts in the reports.
* **The 12 V battery is only reported in whole volts** (13 V on every car so far), so the app
  can't track 12 V battery health.
* **The power figure on the dash** updates about every 1.5 seconds on a Sealion 7 and every
  2 to 4 seconds on a Shark 6. That's how often the car gives a new reading.
* **The trip counter's energy use** comes to 90 to 98% of what the battery reports for the same
  drives, depending on the car.
* **Drive mode per driver and seat position per driver** work on the Sealion 7 (drive mode per
  driver also on the Shark 6 from 0.10.23, confirmed by [@pvandenh](https://github.com/pvandenh)). One Sealion 7 on older 2604 software
  didn't move the seat; if yours is on that version, a car report would help.
* **Many testers are a few test builds behind.** The app only looks for a new version when you
  tap Check for update, or at every start if you switch on Check at every start in About. If
  you're testing a fix, check you're on the newest test build first.

## Related projects

* [Driver Profiles](https://github.com/chrisfriday/build-your-profiles) by chrisfriday: a fork of Nag Killer that focuses on driver profiles (seat, mirrors, climate, phone and CarPlay per driver). Tested on an Australian Sealion 7 Premium.
* [BYD Pulse](https://github.com/m1ckyb/BYDPulse) by m1ckyb: a fork of Nag Killer with its own home screen (battery, range, tyre pressures, seats, sunshade and Android Auto now playing on one page). Tested on an Australian Sealion 7.

## Languages

The app follows the car's language, or pick one in About > Language and units.

Car set to miles? Switch on Distances in miles there. The car already gives its numbers in
miles, so the app only changes km to mi.

| Language | State |
|---|---|
| English | done |
| Polski | new, fixes welcome |
| Deutsch | new, fixes welcome |
| Français | first go, not yet checked by a French speaker: fixes welcome |
| Español | first go, not yet checked by a Spanish speaker: fixes welcome |
| Italiano | first go, not yet checked by an Italian speaker: fixes welcome |
| Bahasa Melayu | first go, not yet checked by a Malay speaker: fixes welcome |
| ไทย (Thai) | first go, not yet checked by a Thai speaker: fixes welcome |

The computer installers and the [install page](https://jasoisjaso.github.io/byd-nag-killer/) speak
the same eight languages.

Spot a wrong or clumsy word? Open a
[translation fix](https://github.com/jasoisjaso/byd-nag-killer/issues/new?template=translation.yml),
no code needed. Want the app in your language? See [Translations](CONTRIBUTING.md#translations).

## Troubleshooting

<details>
<summary>Common problems</summary>

* **The installer stopped:** it says why, and offers to send what its window showed. Type `y`
  and you get a six-letter code; post that in an issue. Nothing is sent unless you type `y`, and
  your name and folders are left out.
* **No debugging button after 7 taps:** turn the screen to portrait. If nothing happened, tap
  again slowly and evenly.
* **Installer or `adb connect` can't find the car:** the car turns debugging off after it's been
  parked a while. Turn it on again (from 0.10.25 Keep debugging on then switches it back by
  itself). On Windows you can type the car's IP when asked. Still
  stuck: `adb kill-server` and try again.
* **Floating buttons don't show:** run the `appops` line from the manual install.
* **App doesn't come back after the car's been off:** run the `allow_listener` line and open the
  app once.
* **Background helper won't start:** the app still works, it just comes back a little slower.
  Make a car report and post it in an issue.
* **The car never asked to allow debugging for the app:** then Open at start and a few other
  things can't work. From 0.10.28 a line in the menu says so: parked, tap it, tick Always
  allow, then tap Allow (not on a car yet).
* **Sending a car report:** About > Car report > **Send it**. You get a six-letter code; post
  that in your issue or discussion instead of attaching a file.
* **A nag shows "Back on" or "Can't read":** tap Switch off now. If it keeps happening, post a
  car report.
* **Remove the app:** run the remover (see Taking it off, above). By hand: turn the Keep off
  switches off, then `adb uninstall au.jaso.naglab`.

</details>

## Roadmap

Being worked on: leave lock (locks itself once everyone's out).

Next:

* **Heated steering wheel per driver.** (Temperature, ambient light brightness and the HUD are
  done.)
* **Auto wipers that wait.** Keep the auto wipers from sweeping while you're getting in, on with
  the first gear instead.
* **Your lock settings per driver.** BYD's own lock options (auto lock while driving, unlock when
  you turn the car off, close the windows after locking, fold the mirrors) set the way each driver
  likes them. The car still does the locking; Nag Killer only sets its switches.
* Rear cross traffic brake, and seatbelt chime off for a bag on the passenger seat.

Looking into:

* **Unlock as you walk up.** The car already knows when the key is near, because the courtesy
  lights come on. If BYD's own approach unlock works on Australian cars, Nag Killer will let you
  switch it on. If it needs the car recoded, it won't happen.

Not doing: unlocking hidden features, coding the car, anything needing root, and locking or
unlocking based on guesses about where the key is.

Ideas and bugs: [open an issue](https://github.com/jasoisjaso/byd-nag-killer/issues). Questions,
install help or showing off your setup: [Discussions](https://github.com/jasoisjaso/byd-nag-killer/discussions).
To hear about new versions: Watch > Custom > Releases.

## Credits

Built by [@jasoisjaso](https://github.com/jasoisjaso), with a lot of features from
[@m1ckyb](https://github.com/m1ckyb) (auto seats, rear and wheel heat, sunshade, Keep Wi-Fi on,
background app, steering feel) and testing from owners in Australia and Europe. For 0.10.18:
[@pama84-spec](https://github.com/pama84-spec) and [@syonius](https://github.com/syonius)
(battery preheating, the mini window, the dash), [@pvandenh](https://github.com/pvandenh) (Shark 6
drive modes) and [@m1ckyb](https://github.com/m1ckyb) (the Trips driver badge fix). For 0.10.23: [@MBj1703](https://github.com/MBj1703)
(Join this Wi-Fi at start, and the wake-from-sleep check behind the Keep Wi-Fi fix),
[@pvandenh](https://github.com/pvandenh) (Shark 6 drive mode per driver, tested on his car),
[@obewil](https://github.com/obewil) (lane assist steering only, tested on his car),
[@kosmos5457](https://github.com/kosmos5457) (the Sealion 5, tested build after build),
[@pama84-spec](https://github.com/pama84-spec) (the Trips summaries and the one-decimal battery
result) and [@chrisfriday](https://github.com/chrisfriday) (the phone route behind phone follows
the driver). For 0.10.24: [@dizzie131](https://github.com/dizzie131) (the driver page idea and
lights per driver) and [@sbormann](https://github.com/sbormann) (comfort buttons on the home screen).
For 0.10.25: [@christianzappa](https://github.com/christianzappa) (the driver button on the home
screen only), [@dizzie131](https://github.com/dizzie131) (more cabin light colours),
[@tomistef30-star](https://github.com/tomistef30-star) and
[@dragonspy00](https://github.com/dragonspy00) (the Who's driving box at start and how long it
waits) and [@kosmos5457](https://github.com/kosmos5457) (asked for debugging to stay on). For 0.10.26:
[@m1ckyb](https://github.com/m1ckyb) (the driver page no longer flashing the old value, the green
charging bar and Off on the cabin light) and [@chrisfriday](https://github.com/chrisfriday) (how to
ask the car for CarPlay on a phone). For 0.10.27: [@RichRadd](https://github.com/RichRadd) (the map of
each drive), [@m1ckyb](https://github.com/m1ckyb) (the sunshade and head-up display per driver, and
the km budget the FBT year log grew from), [@pama84-spec](https://github.com/pama84-spec) (free
charges, charging by week and year, and what the Trips page should look like),
[@bonswar](https://github.com/bonswar) and [@goldi-cmd](https://github.com/goldi-cmd) (asked for the
sunshade and head-up display to follow the driver). For 0.10.29: [@m1ckyb](https://github.com/m1ckyb) (the
Tow mode switch: the idea, the findings on his car with a trailer plugged in, and the
first version in BYD Pulse) and [@obewil](https://github.com/obewil) (asked for it for one drive at a time).

Building it yourself, or curious how it talks to the car? See [DEVELOPERS.md](DEVELOPERS.md).

If Nag Killer saves you some grief, give it a star. That's how other owners find it.


## Shout me a coffee

Nag Killer is free and always will be. If it saves you some grief, a couple of dollars helps keep
it going. Tap a link or scan a code with your phone:

<a href="https://donate.stripe.com/cNi6oG77G9S62m02sq4AU01"><img src="img/tip-qr-card.png" width="160" alt="QR code: tip by card, Apple Pay or Google Pay"></a>&nbsp;&nbsp;&nbsp;<a href="https://paypal.me/jaso1990"><img src="img/tip-qr-paypal.png" width="160" alt="QR code: tip with PayPal"></a>

- **[Card, Apple Pay or Google Pay](https://donate.stripe.com/cNi6oG77G9S62m02sq4AU01)**: no account or login needed
- **[PayPal](https://paypal.me/jaso1990)**

It's also in the app: Shout me a coffee, in the side menu and in About.

## Disclaimer

Use at your own risk. Driver monitoring, child detection, emergency braking, cross traffic brake
and emergency lane keeping are safety features. This app is for people who've decided they don't
want them and are tired of the car ignoring that. You're still the driver.

## Licence

Nag Killer is free and open source under [GPL 3.0](LICENSE). You're welcome to copy it, change
it and build on it. If you share what you build, keep the notice in [NOTICE](NOTICE), credit
Nag Killer, and release your version's source code under GPL 3.0 too.

Releases up to and including 0.10.24-exp3 were MIT and stay MIT. Some contributed parts are
still MIT, listed in [NOTICE](NOTICE).

Not affiliated with BYD.
