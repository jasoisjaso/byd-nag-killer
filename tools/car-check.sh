#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

PKG=com.chrisfriday.driverprofiles
ADB="${ADB:-$([ -x ../platform-tools/adb ] && echo "$PWD/../platform-tools/adb" || echo adb)}"
export ADB
command -v "$ADB" >/dev/null || { echo "adb not found (set ADB=/path/to/adb)" >&2; exit 2; }

. tools/car-net.sh
# a sleeping Mac drops wireless ADB: keep it awake for as long as this runs (macOS)
command -v caffeinate >/dev/null 2>&1 && { caffeinate -dims -w $$ >/dev/null 2>&1 & }

PORT="${SCAN_PORT:-5555}"   # SCAN_BASE and SCAN_PORT: for a rehearsal of the search
COLLECT=0; FIND=0; IP=""
for a in "$@"; do case "$a" in --collect) COLLECT=1 ;; --find) FIND=1 ;; *) IP="$a" ;; esac; done
[ -n "$IP" ] || IP="$(cat app/.car-ip 2>/dev/null || true)"

answers() { [ -n "$1" ] && nc -z -G 3 "$1" "$PORT" 2>/dev/null; }
# BYD's own Settings is there: not some other Android thing on the network that also has debugging on
is_car() {
  "$ADB" connect "$1:$PORT" </dev/null >/dev/null 2>&1 || return 1
  "$ADB" -s "$1:$PORT" shell pm path com.byd.carsettings </dev/null 2>/dev/null | grep -q '^package:'
}
# locate_car: leaves IP at an address that answers, looking for the car or asking when the remembered one does not
locate_car() {
  local hit typed
  while ! answers "$IP"; do
    echo "${IP:+The car does not answer at $IP. }Looking for it on this network (about 10 seconds) ..."
    for hit in $(scan_for_car || true); do
      if is_car "$hit"; then IP="$hit"; echo "Found the car at $IP."; return 0; fi
    done
    echo "Not found. Is the car on, with Wireless ADB on, on the same network as this Mac? Allow this Mac on the car's screen if it asks."
    read -r -p "Press Enter to look again, or type the car's address (Settings > Wi-Fi), or q to stop: " typed || return 1
    case "$typed" in q) return 1 ;; ?*) IP="$typed" ;; esac
  done
}
if [ -n "${CAR_SERIAL:-}" ]; then SER="$CAR_SERIAL"
else
  locate_car || exit 2
  SER="$IP:$PORT"
  echo "$IP" > app/.car-ip
fi
if (( FIND )); then echo "$SER"; exit 0; fi
car() { "$ADB" -s "$SER" "$@"; }
event() { car shell "am broadcast -n $PKG/.FakeReceiver -a $PKG.FAKE --es event $1 ${2:+--es value $2}" </dev/null; }
connect() {
  if [ -z "${CAR_SERIAL:-}" ]; then "$ADB" connect "$SER" >/dev/null 2>&1 || true; fi
  car get-state </dev/null >/dev/null 2>&1 || { echo "The car does not answer at $SER. Is it on, with Wireless ADB on, on the same network as this Mac?" >&2; return 1; }
}
log_lines() { car exec-out run-as $PKG cat files/validation-panel.jsonl </dev/null 2>/dev/null || true; }

OUT="car-day-evidence-check-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT"
LOGCAT=""; SHOTS=""

# the car's log into the evidence folder for as long as the panel is up, picked up again after a drop in the connection
follow_log() {
  local child="" since=""
  trap '[ -n "$child" ] && kill "$child" 2>/dev/null; exit 0' TERM INT
  while :; do
    # adb itself, not the car function: $! must be the process to stop. After a drop, only from now on: an old request for a picture must not be answered late
    "$ADB" -s "$SER" logcat -v time ${since:+-T 1} </dev/null >> "$OUT/logcat.txt" 2>/dev/null &
    child=$!
    while kill -0 "$child" 2>/dev/null && car get-state </dev/null >/dev/null 2>&1; do sleep 3; done
    # each may "fail" because it has already ended, which must not end this loop (set -e)
    kill "$child" 2>/dev/null || true; wait "$child" 2>/dev/null || true; child=""
    echo "  (the connection to the car dropped: reconnecting. The panel on the car carries on.)"
    until car get-state </dev/null >/dev/null 2>&1; do
      sleep 3
      if [ -z "${CAR_SERIAL:-}" ]; then "$ADB" disconnect "$SER" >/dev/null 2>&1 || true; "$ADB" connect "$SER" </dev/null >/dev/null 2>&1 || true; fi
    done
    echo "  (connected again)"
    since=now
  done
}
cleanup() { [ -n "$SHOTS" ] && kill "$SHOTS" 2>/dev/null; [ -n "$LOGCAT" ] && kill "$LOGCAT" 2>/dev/null; SHOTS=""; LOGCAT=""; return 0; }
trap cleanup EXIT

# "Something else" on the panel asks for a picture in the log: take it from here and tell the panel
watch_shots() {
  local name done_names=" "
  while sleep 0.5; do
    for name in $(grep -o 'check panel: shot [A-Za-z0-9._-]*\.png' "$OUT/logcat.txt" 2>/dev/null | awk '{print $4}'); do
      case "$done_names" in *" $name "*) continue ;; esac
      done_names="$done_names$name "
      mkdir -p "$OUT/screenshots"
      if car exec-out screencap -p </dev/null > "$OUT/screenshots/$name" 2>/dev/null && [ -s "$OUT/screenshots/$name" ]; then
        event shotdone "$name" >/dev/null 2>&1 || true
        echo "  (picture taken: $name)"
      else rm -f "$OUT/screenshots/$name"; fi
    done
  done
}

# how much of the car's log is from earlier sessions, so the summary is about this one
BEFORE=0
if (( ! COLLECT )); then
  if [ -z "${CAR_SERIAL:-}" ]; then
    echo "Installing the debug build (it builds first) ..."
    DEBUG=1 app/install.sh "$IP" > "$OUT/install.txt" 2>&1 || { tail -15 "$OUT/install.txt"; exit 1; }
  fi
  connect
  # a whole line count, from the log as it is before the panel comes up
  BEFORE=$(log_lines | wc -l | tr -d ' ')
  echo "$BEFORE" > app/.car-check-from
  car logcat -c </dev/null || true
  : > "$OUT/logcat.txt"
  follow_log & LOGCAT=$!
  watch_shots & SHOTS=$!
  event backend real >/dev/null
  sleep 5
  event checkpanel | grep -q checkpanel || { echo "The app did not take the command: is the debug build installed?" >&2; exit 1; }
  cat <<'EOF'

The panel is on the car's screen. Park, driver's door shut.
  - It opens the page it needs. Drag it by its title, or shrink it, if it covers something.
  - Leave this Mac connected: it takes the picture when you tap "Something else".
  - Seats, mirrors, HUD and the sunshade come first. Stop whenever you like: what is done stays done.

EOF
  read -r -p "Press Enter here when you have finished: " _ || true
  [ -n "$SHOTS" ] && kill "$SHOTS" 2>/dev/null; SHOTS=""
else
  BEFORE=$(cat app/.car-check-from 2>/dev/null || echo 0)
fi

if ! connect 2>/dev/null; then
  # the car may be back under another address
  if [ -z "${CAR_SERIAL:-}" ] && locate_car; then SER="$IP:$PORT"; echo "$IP" > app/.car-ip; fi
  connect || { echo "Run tools/car-check.sh --collect once the car answers again." >&2; exit 1; }
fi
echo "Bringing back the results ..."
car pull /sdcard/DriverProfiles/check "$OUT/screenshots-from-the-car" </dev/null >/dev/null 2>&1 || true
pull_report() { car pull /sdcard/Android/data/$PKG/files/car-report.txt "$OUT/car-report.txt" </dev/null >/dev/null 2>&1; }
if car shell "run-as $PKG true" </dev/null >/dev/null 2>&1; then   # the debug build: its files can be read, and it makes a report when asked
  log_lines > "$OUT/validation-panel.jsonl"
  event carreport > "$OUT/carreport-said.txt" 2>&1 || true
  pull_report || echo "No car report came back (see $OUT/carreport-said.txt)."
else   # the release build: only what the last car report made in the car holds
  if ! pull_report || ! grep -q '^Check panel log' "$OUT/car-report.txt"; then
    echo "No check results to bring back. In the car: Settings > System > Car report > Make report. Then run this again." >&2
    exit 1
  fi
  awk '/^End of check panel log/{f=0} f; /^Check panel log/{f=1}' "$OUT/car-report.txt" > "$OUT/validation-panel.jsonl"
  BEFORE=0   # all of it: nothing says where an earlier collection stopped
  echo "From the car report made $(sed -n 's/^time  *//p' "$OUT/car-report.txt" | head -1). Anything checked since then needs a new report."
fi

python3 -I - "$OUT/validation-panel.jsonl" "$BEFORE" <<'EOF'
import json, sys
lines = open(sys.argv[1], encoding="utf8", errors="replace").read().splitlines()
start = int(sys.argv[2])
if start > len(lines):
    start = 0
marks, shots, unfinished, carplay, results = {}, [], {}, None, {}
# settings taken out of the app: their old marks stay in the log but are not results
RETIRED = {"body.tailgateheight", "cabin.welcome"}
for line in lines[start:]:
    try:
        e = json.loads(line)
    except ValueError:
        continue
    tag = "%s.%s" % (e.get("setting"), e.get("field"))
    if e.get("setting") in RETIRED:
        continue
    if e.get("event") == "mark":
        marks[tag] = e
    elif e.get("event") == "check_result":
        results[e.get("tag")] = e
    elif e.get("event") == "carplay_check":
        carplay = e
    elif e.get("event") == "check_detail":
        if e.get("what") == "screenshot":
            shots.append("%s: %s" % (tag, e.get("file") or "not taken, " + str(e.get("failed"))))
        elif e.get("what") == "no reading":
            unfinished[tag] = "the app can't read it yet: %s" % e.get("numbers")
for title, state in (("Passed", "VALIDATED"), ("Failed", "FAILED"), ("Not on this car", "NOT_ON_CAR")):
    got = [(t, e) for t, e in marks.items() if e.get("status") == state]
    print("\n%s (%d)" % (title, len(got)))
    for t, e in got:
        print("  " + t + ("   " + e.get("note", "") if state == "FAILED" else ""))
other = [t for t, e in marks.items() if e.get("status") not in ("VALIDATED", "FAILED", "NOT_ON_CAR")]
if other or unfinished:
    print("\nNot finished")
    for t in other:
        r = results.get(t)
        print("  " + t + ("   %s: %s" % (r.get("outcome"), r.get("note")) if r else ""))
    for t, why in unfinished.items():
        print("  %s   %s" % (t, why))
if carplay:
    print("\nCarPlay phone")
    print("  %s   %s   %s" % (carplay.get("status"), carplay.get("phones"), carplay.get("note")))
if shots:
    print("\nScreenshots")
    for s in shots:
        print("  " + s)
if not marks and not unfinished and not carplay:
    print("\nNothing was checked in this session.")
EOF

if [ -s "$OUT/validation-panel.jsonl" ]; then
  python3 tools/validation/apply-validation.py --log "$OUT/validation-panel.jsonl" --vehicle app/vehicles/sealion7-premium-au.json > "$OUT/apply-dry-run.txt" 2>&1 || true
  echo; echo "What the whole log would change in the code (nothing is changed yet): $OUT/apply-dry-run.txt"
fi
echo "Everything is in $OUT/"
cleanup   # the install below reconnects, which the log follower would report as a dropped connection
if (( ! COLLECT )) && [ -z "${CAR_SERIAL:-}" ]; then
  read -r -p "Put the ordinary (release) build back on the car? Your marks and profiles stay. [y/N] " yes || yes=""
  if [[ "$yes" =~ ^[Yy] ]]; then app/install.sh "$IP" > "$OUT/install-release.txt" 2>&1 && echo "Release build installed." || tail -15 "$OUT/install-release.txt"; fi
fi
