#!/usr/bin/env bash
# One tiny side mirror test at the car. UNPROVEN numbers: park, and be ready on the mirror switch.
#   bash tools/mirror-pulse.sh install   build, install the debug app, connect it to the car
#   bash tools/mirror-pulse.sh 1         one 0.3 s press of number 1 (1..8), then stop
set -euo pipefail
cd "$(dirname "$0")/.."
PKG=com.chrisfriday.driverprofiles
ADB="$PWD/../platform-tools/adb"
echo "Looking for the car ..."
FOUND="$(bash tools/car-check.sh --find </dev/null 2>&1)" || { printf '%s\n' "$FOUND" "Could not reach the car." ; exit 1; }
SER="$(printf '%s\n' "$FOUND" | tail -1)"
echo "Car: $SER"
"$ADB" connect "$SER" </dev/null
event() { "$ADB" -s "$SER" shell "am broadcast -n $PKG/.FakeReceiver -a $PKG.FAKE --es event $1 --es value $2" </dev/null; }
if [ "${1:-}" = install ]; then
  DEBUG=1 app/install.sh "${SER%:*}"
  event backend real
  echo "Installed. Wait 5 seconds, then: bash tools/mirror-pulse.sh 1"
else
  event mirrorpulse "${1:?give a number from 1 to 8, or install}" | tee -a car-day-evidence-mirror.txt
fi
