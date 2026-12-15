#!/usr/bin/env bash
# Install / update Driver Profiles on the car and (re)start its watchdog.
# Car needs Wireless ADB on. Usage: app/install.sh [car-ip] [--photo Name=file.jpg ...]
# It builds before it installs: DEBUG=1 app/install.sh gives the debug build (needed by the validation tool); without it, the release build.
# (IP is remembered in app/.car-ip.) --photo pushes a driver's photo for the app to adopt on next start;
# Name is the profile's name, e.g.  app/install.sh --photo Alex=alex.jpg --photo Sam=sam.png
set -euo pipefail
cd "$(dirname "$0")"

ADB="${ADB:-adb}"
command -v "$ADB" >/dev/null || { echo "adb not found (install platform-tools or set ADB=/path/to/adb)" >&2; exit 2; }
PHOTOS=()
ARGS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --photo) PHOTOS+=("${2:?--photo needs Name=file}"); shift 2 ;;
    *) ARGS+=("$1"); shift ;;
  esac
done
IP="${ARGS[0]:-$(cat .car-ip 2>/dev/null || true)}"
[ -n "$IP" ] || { echo "usage: $0 <car-ip>" >&2; exit 2; }
SER="$IP:5555"
A=("$ADB" -s "$SER")

nc -z -G 3 "$IP" 5555 2>/dev/null || nc -z -w 3 "$IP" 5555 2>/dev/null \
  || { echo "car not reachable on $IP:5555 (Wireless ADB on?)" >&2; exit 1; }
"$ADB" disconnect "$SER" >/dev/null 2>&1 || true
"$ADB" connect "$SER" >/dev/null
"${A[@]}" wait-for-device
echo "$IP" > .car-ip

if [ -n "${DEBUG:-}" ]; then BUILD="debug build (the validation tool can talk to it; it uses the fake car until the tool switches it)"
else BUILD="release build (the validation tool cannot talk to it: that needs DEBUG=1 app/install.sh)"; fi
# SKIP_BUILD=1 (the car-day wizard sets it when build/driverprofiles.apk is the one it built and tested a moment ago): install it as it is
if [ -n "${SKIP_BUILD:-}" ] && [ -f build/driverprofiles.apk ]; then echo "Using the build already made"; else ./build.sh >/dev/null; fi
echo "Installing the $BUILD"
"${A[@]}" install -r build/driverprofiles.apk | tail -1
# Notification access = the system revives the app after BYD's force-stop and after a
# head-unit reboot, with no ADB (ReviveListener). Proven on the car 2026-10-24.
"${A[@]}" shell cmd notification allow_listener com.chrisfriday.driverprofiles/com.chrisfriday.driverprofiles.ReviveListener
# Start-up picker = "display over other apps".
"${A[@]}" shell appops set com.chrisfriday.driverprofiles SYSTEM_ALERT_WINDOW allow
# Screen brightness as a profile setting = "modify system settings" (spec 9.21).
"${A[@]}" shell appops set com.chrisfriday.driverprofiles WRITE_SETTINGS allow
"${A[@]}" shell pm grant com.chrisfriday.driverprofiles android.permission.WRITE_SECURE_SETTINGS || echo "WARN could not grant WRITE_SECURE_SETTINGS: display mode and screensaver will not be offered"

# Watchdog first (survives BYD's force-stop of third-party apps at ACC off), so the app screen
# opened below already sees a heartbeat and does not try to start a second one itself.
# Same stop/start logic as HelperScript.ensure(): a stale pid from before a reboot is only
# trusted when /proc/<pid>/cmdline names the watchdog.
"${A[@]}" push watchdog.sh /data/local/tmp/driverprofiles_watchdog.sh >/dev/null
# shellcheck disable=SC2016  # runs on the car; expansion is meant to happen there
"${A[@]}" shell 'D=/data/local/tmp; S=$D/driverprofiles_watchdog.sh; chmod 755 $S; rm -f $D/driverprofiles_watchdog.disabled;
  P=$(cat $D/driverprofiles_watchdog.pid 2>/dev/null);
  if [ -n "$P" ] && kill -0 "$P" 2>/dev/null && grep -q driverprofiles_watchdog /proc/$P/cmdline 2>/dev/null; then
    kill -- "-$P" 2>/dev/null || kill "$P" 2>/dev/null; fi;
  rm -f $D/driverprofiles_watchdog.pid;
  setsid nohup $S >/dev/null 2>&1 </dev/null &'
sleep 2
WPID=$("${A[@]}" shell cat /data/local/tmp/driverprofiles_watchdog.pid 2>/dev/null | tr -d '\r' || true)
if [ -n "$WPID" ] && "${A[@]}" shell "kill -0 $WPID" 2>/dev/null; then
  echo "watchdog running (pid $WPID)"
else
  echo "WARNING: watchdog did not start" >&2
  exit 1
fi

# Start the service (and open the alerts screen once), then the driver picker.
"${A[@]}" shell am start -n com.chrisfriday.driverprofiles/.ProfilesActivity >/dev/null

# Driver photos: the app adopts anything in /sdcard/DriverProfiles/import named after a profile.
if [ "${#PHOTOS[@]}" -gt 0 ]; then
  "${A[@]}" shell pm grant com.chrisfriday.driverprofiles android.permission.READ_EXTERNAL_STORAGE
  "${A[@]}" shell pm grant com.chrisfriday.driverprofiles android.permission.WRITE_EXTERNAL_STORAGE
  "${A[@]}" shell mkdir -p /sdcard/DriverProfiles/import
  for P in "${PHOTOS[@]}"; do
    NAME="${P%%=*}"; FILE="${P#*=}"
    [ -f "$FILE" ] || { echo "photo not found: $FILE" >&2; exit 1; }
    EXT="${FILE##*.}"
    "${A[@]}" push "$FILE" "/sdcard/DriverProfiles/import/$NAME.$EXT" >/dev/null
    echo "queued photo for $NAME"
  done
fi
"${A[@]}" shell am start -n com.chrisfriday.driverprofiles/.ProfilesActivity >/dev/null
