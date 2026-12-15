# Changelog

Notable changes to the app, newest first. Version numbers follow `versionName` in `app/AndroidManifest.xml`.

## 1.0.0

- **Moving CarPlay to a profile's phone works on a real car.** Checked in both directions between two phones. Following a phone that joins later (up to four minutes after a load) has not been tried on a car yet.
- **Instrument mileage.** The car numbers it 1 ODO, 2 Trip A, 3 Trip B (4 and 5 are hybrid trips); the app had 4 and 5 for Trip A and B, so a car showing Trip A was held, with Instrument brightness beside it.
- **Check settings.** The log now records the car's own numbers for every pass and hold, not only for a fail, and results for rows the app no longer has are dropped.
- **The settings validated on a real car now show to every owner of that model.** 88 fields checked on a Sealion 7 Premium (model code 208) are listed in its vehicle file and shown without each owner checking them again; an owner's own failed check still hides a field on their car. A car update does not hide anything. A model the app does not know has an opt-in in Settings to use those settings, with a warning.
- **Three more alert rows** under Safety Alert Broadcast: Leaving the Vehicle Not in P, No Key Detected and Driver Monitoring Assist. Check settings tests Safety Alert Broadcast last and alone, because BYD's page hides the others while it is off.
- **Instrument mileage fixed.** BYD's page writes Trip A as 4 and Trip B as 5 but reads them back as 2 and 3; the app wrote the read numbers, so a car without a hybrid battery ignored it.
- **Home screen card removed from Settings.** The car already has an app under the name the card needs, so the add-on cannot be installed.
- **Navigation display on the dashboard** (Off, Simple, Small, Full) is offered again, written as the Android setting BYD's own page uses (`moet_extension_navi_display_mode`). Not yet run on a car: it stays hidden until Check settings shows it works.
- **Tailgate opening height removed.** It belongs to the car, not to a driver, and the car did not take writes of it.
- **The driver picks.** Settings no longer has detection sources or a picker style: at switch-on a floating window waits for a tap, or pick in the app. The car key and card, memory slots, NFC tag and hotspot are no longer ways to recognise a driver.
- **Car probe.** The key, card and seat-memory steps are gone; the seat step stays for the position scale.
- **Changes at park.** The prompt reads "Was: X, Now: Y". Drivers screen cards slide when the status line appears.
- **Sunshade.** Opens and closes on profile load (the car needs a 255 after the position), and the slider reads Closed to Open.
- **Controls.** Checkboxes, sliders and On | Off switches share one look; the soft shading option is gone because it is always on.
- **Depth.** The screens now share one physical hierarchy of heights (floor, sunk, control, main action, card, featured, overlay), soft gradient fills, and a single press that sinks the whole card or button. Every height and every movement comes from `Elevation`, and tests keep new screens in line.
- Profile photos, CarPlay move, the check-panel log and the debug state dump were pulled out into their own modules with tests.

## 0.8.5

The version the app was at when this changelog started. Earlier history is in the commit log.
