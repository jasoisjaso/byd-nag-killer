# Contributing

Thanks for helping. This app runs on a car's screen and changes car settings, so the bar is "does it behave safely, and can we show it".
Read [`README.md`](README.md) for what it does and [`SPEC.md`](SPEC.md) (section 4.4 first) for the safety rules.

## Ways to help

* **Real-car data** is the most valuable thing. Run **Settings > Check settings** and **Settings > Car report** on your car, then attach the report to an
  issue (see [`PROBE.md`](PROBE.md) and [`VALIDATE.md`](VALIDATE.md)). No VIN, serial numbers, MAC addresses or phone names are in it.
* Pick an issue labelled `good first issue` or `help wanted`. For anything bigger, open an issue first so we can agree the approach.

## Workflow

1. Open or claim an issue. Say which car and software version you are working on if it matters.
2. Branch from `main` (`fix/short-name` or `feat/short-name`) and keep a pull request to one change.
3. Run the checks below. In the pull request, say what you tested and on what (unit tests, the fake car, or a real car).
4. One approving review before merge. Squash or rebase, with no merge commits.

## Checks

Get the build tools once with `tools/get-tools.sh`. Run what your change needs.

| You changed | Run |
|---|---|
| Docs, comments, issue templates | Nothing |
| Pure Java in `app/src/com/chrisfriday/driverprofiles/profiles/` | `app/test/run.sh` |
| A screen or layout | `app/test/run.sh`, then look at it in light and dark at 1920 by 1080 |
| Language files or text | `app/test/run.sh`, which checks the files, then look at the screen in light and dark |
| A vehicle file in `app/vehicles/` | `app/test/run.sh`, which validates every file |

A failing check is reported as failing in the pull request. Do not rerun until it passes.

## Adding a car model

A car model is one file, `app/vehicles/<id>.json`, and needs no code. The app picks it by the model code the car reports.
A car that no file lists gets `unknown.json` and a notice that points to the Car report.

1. Copy `app/vehicles/unknown.json` to `<id>.json`. Use lower-case letters, digits and dashes, and name the file after its `id`.
2. Fill in `identity.autoType` (the model codes from the Car report), `market` and `driveSide`. Leave `autoType` empty until you have read it from a car.
3. List the settings the car has under `settings`, each `proven` or `assumed`, with the `gates` (getter names) that say it is fitted.
   A setting that is not listed is not offered. List only what you know.
4. Add the `screens` the car has (width, height, density) and set `checked` once you have looked at the app at that size.
5. Run `app/test/run.sh`. It fails on an unknown setting, a missing gate, a bad status or a clashing model code.
6. Open a pull request with the Car report attached. Anything not seen on a real car stays `assumed`.

## Adding a language

Words the driver reads live in `app/lang/<code>.txt` (UTF-8, one `key=Text` per line, and `#` starts a comment). `en.txt` is the complete list and the fallback.
A partial translation is fine.

1. Copy `app/lang/en.txt` to `app/lang/<code>.txt`. Change only the text after the `=`, never the key.
2. Set `lang.name` to the language's own name for itself, for example `Deutsch`.
3. Keep `{0}` and `{1}` exactly as they are. Do not start the text after a colon with a lowercase letter.
4. Run `app/tools/check-lang.sh <code>` and then `app/test/run.sh`. They list missing keys, keys English does not have and changed placeholders.
5. Build, pick the language in Settings > Language and look at every screen in light and dark. Long words must not push buttons off the screen.
6. Open a pull request and say who checked the wording.

## Ground rules

* Anything assumed about a particular car must be labelled `assumed` in the code and in the docs. Do not present guessed values as car values.
* Seat and mirrors only move in Park with the driver's door shut (SPEC 4.4). Do not weaken a safety rule to make a check pass.
* New car models and languages are data, not code. Do not hard-code a model or a string where a table fits.
* Do not commit BYD's software or anything copied from it.
* A change on screen animates where it happens. It does not jump, and it does not redraw the whole screen (SPEC 5).
* Heights come from `Elevation` and colours from `Colors`, never a number at the call.
* Text that reads as a sentence ends with a full stop. Headings, labels and buttons do not. Start the text after a colon with a capital letter.
* Keep text plain and short. It is read by a driver in a parked car.
