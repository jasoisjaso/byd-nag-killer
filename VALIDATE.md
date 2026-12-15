# Checking settings on your car

The app shows only the settings you have checked on **your** car, plus the ones already checked on the same model. This page is for owners.

## In the car: Settings > Check settings

1. Park the car with the handbrake on and open **Settings > Check settings**.
2. The panel tests one setting at a time. It asks what the car shows, writes a different value, asks whether the car followed, and puts the original back.
3. Settings that pass light up in the app. Settings that fail stay hidden.
4. Settings that change how the car drives or its safety systems ask you to confirm first.
5. When it finishes, open **Settings > Car report** and tap **Make report**. The report says what the car answered and which checks passed.

A car software update does not hide anything you have already checked. Check settings asks about those settings again, behind the untested ones.

## Sharing what you found

Blur your VIN if it shows, then attach the report to a
[car data issue](https://github.com/chrisfriday/build-your-profiles/issues/new?template=car_data.yml).
The first thing the panel checks is whether CarPlay can move between two phones. Android Auto has not been tested.

## From a computer

`tools/car-check.sh` installs the app, runs the panel and brings the results back over wireless ADB. `tools/validation/validate-car.py --serial <car-ip>:5555 --wire`
lists every value the app sends to the car and whether it has been seen on a car. `tools/validation/apply-validation.py` turns a log into the edits it implies.
It is a dry run unless you add `--write`.

## What the marks mean

| Mark | Meaning |
|---|---|
| `PROVEN` | Seen working on a car |
| `ASSUMED` | Never seen on a screen or a car |

An assumed field is hidden until your own check passes it.
