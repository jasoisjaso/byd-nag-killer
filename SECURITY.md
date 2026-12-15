# Security

## Reporting a problem

Please report a security problem **privately**, not in a public issue: use GitHub's "Report a vulnerability" button on the repository's Security tab. Give the steps to reproduce, the app version (Settings > About) and the car model. You will get an answer within a week. This is a spare-time project.

## What this app can do on a car, and why that matters

Driver Profiles is not an ordinary app, and you should know what you are installing:

- It is installed over **wireless ADB** (the car's debugging mode), and it asks the car to trust **its own ADB key** so it can run one small helper at start-up. Anyone who can read the app's private files could use that key against the car while debugging is on. The app keeps the key in its own private storage and never sends it anywhere.
- It holds the permissions `WRITE_SECURE_SETTINGS`, `SYSTEM_ALERT_WINDOW` and BYD's own `BYDAUTO_*` permissions, so it can change car settings, including switching driver-assistance and safety systems off when a profile says so.
- It has the `INTERNET` permission **only** to run two small servers on the car's own network: the photo page (a short-lived link and a random token, closed after five minutes) and the optional NFC-tag page. It makes no outbound connections and sends no telemetry.
- Profiles hold a driver's name, photo, phone and key identifiers (Bluetooth addresses, key IDs). They stay on the car, in the app's private storage and in `/sdcard/DriverProfiles/`.

## What counts as a vulnerability here

- Anything that lets another app, another phone on the Wi-Fi, or someone without debugging access read or change profiles, photos or keys, or change car settings.
- The photo page or tag page accepting a request without its token, or staying open after it should have closed.
- Anything that moves the seat, mirrors or sunshade, or switches a safety system off, without the driver's profile saying so.

## Not a vulnerability

Anything that needs debugging mode on and your own computer already connected to the car: that access can already do what the app does.

## Supported versions

Only the latest release.
