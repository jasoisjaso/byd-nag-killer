# Notices

## Where this comes from

Driver Profiles began as a fork of [byd-nag-killer](https://github.com/jasoisjaso/byd-nag-killer) by jasoisjaso (MIT, v0.8.2), whose work on talking to the Sealion 7's settings services and the watchdog it builds on is still in here. Both copyright lines are in [`LICENSE`](LICENSE). The rest was written for this project with an AI coding assistant (Claude, by Anthropic).

> I used AI to scratch an itch I had with the lack of profiles on my Sealion 7. Use at your own risk. I'm sharing because I think it would be of benefit to others.

## Not affiliated with BYD

"BYD", "DiLink", "Sealion" and "Atto" are trademarks of their owners. This project is not made, endorsed or supported by BYD Company Limited or any BYD distributor. It uses the names only to say which cars it is meant for. The README pictures may show parts of the car's own screens. This project contains **none** of BYD's code or files. It calls the car's services by name.

## Third-party material

| What | Where | Licence |
|---|---|---|
| Stock portraits for the sample drivers Alex and Sam | `app/dev-photos/`, `img/` | CC0 (credits in [`img/CREDITS.md`](img/CREDITS.md)) |
| The QR code encoder | `app/src/.../profiles/QrCode.java` | Written for this project (the QR Code format is an open standard; "QR Code" is a trademark of Denso Wave) |
| Android build tools and `android.jar` | downloaded by `tools/get-tools.sh`, not stored here | Google's Android SDK licence |

The app draws everything itself and uses the system typeface. It bundles no fonts, icon sets or libraries.
