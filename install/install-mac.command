#!/bin/bash
# Nag Killer installer for Mac (and Linux). Double-click it, or run it in Terminal.
# It downloads Google's adb and the latest Nag Killer, finds the car on your Wi-Fi, installs
# the app and sets it up. Nothing is installed on your computer: everything it downloads goes
# in a "nag-killer-install" folder next to this file, which you can delete afterwards.
#
#   NAGKILLER_APK=/path/to/naglab.apk   install this file instead of the latest release
#   NAGKILLER_IP=192.168.1.50           skip the search and use this address
set -u
REPO="jasoisjaso/byd-nag-killer"
PKG="au.jaso.naglab"
# Where its files go: next to this file, or, when it's run with the one line from the install
# page (no file), a "nag-killer" folder in Downloads. Installer and remover use the same place,
# so the remover's saved copy is found again.
case "$0" in
  *.command|*.sh) HERE="$(cd "$(dirname "$0")" && pwd)" ;;
  *) HERE="$HOME/Downloads/nag-killer"; [ -d "$HOME/Downloads" ] || HERE="$HOME/nag-killer"; mkdir -p "$HERE" ;;
esac
WORK="$HERE/nag-killer-install"
mkdir -p "$WORK"

# Everything this window shows also goes to a log. If it stops, the owner can send that log to
# the developer and gets a code to post (the same collector as the app's car report).
LOG="$WORK/install-log.txt"
exec > >(tee "$LOG") 2>&1
echo "($(date '+%Y-%m-%d %H:%M %z'), $(uname -sm), $( (sw_vers -productVersion || uname -r) 2>/dev/null | head -1), install mac)"
send_log() {
  [ -s "$LOG" ] || return 0
  echo "Want help? This can send what this window shows to the Nag Killer developer."
  echo "It's only the steps above: the Wi-Fi addresses it tried and what the car answered."
  echo "Your name and folders aren't in it. A copy stays in: $LOG"
  case "$(ask "Send it? Type y and press Enter, or just press Enter to skip:")" in y|Y|yes|Yes|YES) ;; *) return 0 ;; esac
  local body reply code
  # progress bars and colours out, your home folder as ~, then JSON by hand (no jq or python
  # on a stock Mac)
  body="$(tail -c 60000 "$LOG" | tr '\r' '\n' | grep -v -E '^[#=O~ -]+[0-9.]*%?$' \
    | awk -v h="$HOME" 'BEGIN { ORS = ""; bs = sprintf("%c", 92); q = sprintf("%c", 34); esc = sprintf("%c", 27) }
      { s = $0
        if (h != "") while ((i = index(s, h)) > 0) s = substr(s, 1, i - 1) "~" substr(s, i + length(h))
        out = ""; skip = 0
        for (i = 1; i <= length(s); i++) {
          c = substr(s, i, 1)
          if (c == esc) { skip = 1; continue }                       # colour codes: ESC [ ... letter
          if (skip) { if (c ~ /[A-Za-z]/) skip = 0; continue }
          if (c == bs || c == q) out = out bs c
          else if (c == "\t") out = out bs "t"
          else if (c >= " " || c > "~") out = out c
        }
        print out bs "n" }')"
  reply="$(printf '{"report":"Nag Killer car report (installer log: install mac)\\n%s","app":"installer-mac","build":"","car":""}' "$body" \
    | curl -fsS -m 30 -H 'Content-Type: application/json' --data-binary @- https://nag-killer.tbsonline.workers.dev/v1/report 2>&1)"
  code="$(printf '%s' "$reply" | sed -n 's/.*"code":"\([A-Z0-9]*\)".*/\1/p')"
  if [ -n "$code" ]; then
    printf '\nSent. Your code is  %s\nPost it in a new issue (https://github.com/%s/issues) or reply with it where you asked for help.\n\n' "$code" "$REPO"
  else
    echo "Couldn't send it ($reply). You can attach the log file above to an issue instead."
  fi
}

note() { printf '\n%s\n' "$*"; }   # not "say": that is the Mac's talking command
die() { printf '\nSTOPPED: %s\n\n' "$*"; send_log; read -r -p "Press Enter to close." _; exit 1; }
ask() { local a; read -r -p "$1 " a; printf '%s' "$a"; }

echo "Nag Killer installer"
echo "===================="
echo "Before you start, in the car (parked, on the same Wi-Fi as this computer):"
echo "  Settings > System > Version. Tap the white words \"Factory reset\" 7 times"
echo "  (NOT the blue Reset button), turn the screen upright, and tap"
echo "  \"CONNECT USB TO ENABLE DEBUGGING MODE\". The README has this step in full."

# ---- 1. adb (Google's platform-tools)
case "$(uname -s)" in
  Darwin) OS=darwin ;;
  Linux)  OS=linux ;;
  *) die "This installer is for Mac and Linux. On Windows use install-windows.bat." ;;
esac
ADB="$(command -v adb || true)"
if [ -z "$ADB" ]; then
  ADB="$WORK/platform-tools/adb"
  if [ ! -x "$ADB" ]; then
    note "Downloading Google's adb tool..."
    curl -fL --progress-bar -o "$WORK/platform-tools.zip" \
      "https://dl.google.com/android/repository/platform-tools-latest-$OS.zip" \
      || die "Couldn't download adb. Check this computer's internet connection."
    (cd "$WORK" && unzip -q -o platform-tools.zip) || die "Couldn't unzip adb."
    xattr -dr com.apple.quarantine "$WORK/platform-tools" 2>/dev/null || true
  fi
fi
[ -x "$ADB" ] || die "adb is missing."

# ---- 2. the app
APK="${NAGKILLER_APK:-}"
if [ -z "$APK" ] && [ -f "$HERE/naglab.apk" ]; then APK="$HERE/naglab.apk"; fi
if [ -z "$APK" ]; then
  APK="$WORK/naglab.apk"
  note "Downloading the latest Nag Killer..."
  curl -fL --progress-bar -o "$APK" "https://github.com/$REPO/releases/latest/download/naglab.apk" \
    || die "Couldn't download Nag Killer from GitHub."
fi
[ -s "$APK" ] || die "The app file is missing or empty: $APK"
WD="$WORK/naglab_watchdog.sh"
if [ -f "$HERE/naglab_watchdog.sh" ]; then WD="$HERE/naglab_watchdog.sh"
else curl -fsL -o "$WD" "https://github.com/$REPO/releases/latest/download/naglab_watchdog.sh" || WD=""; fi

# ---- 3. find the car: anything on this Wi-Fi answering on the debugging port
# -G (give up connecting after a second) is the Mac's nc; elsewhere it is -w. Trying one and
# then the other made every address with nothing on it wait out a 75 second connect on a Mac
# (13 Nov 2026: the search took 76 s per network instead of a couple).
if [ "$OS" = darwin ]; then probe() { nc -z -G 1 "$1" 5555 >/dev/null 2>&1; }
else probe() { nc -z -w 1 "$1" 5555 >/dev/null 2>&1; }; fi
find_cars() {
  local ip base i
  # ifconfig on a Mac; ip on Linux, where ifconfig often isn't installed
  for ip in $( { ifconfig 2>/dev/null | awk '/inet / {sub(/^addr:/, "", $2); print $2}'
                 ip -4 -o addr show 2>/dev/null | awk '{split($4, a, "/"); print a[1]}'; } \
               | grep -E '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$' | grep -v -E '^(127|169\.254)\.' | sort -u); do
    base="${ip%.*}"
    for i in $(seq 1 254); do
      ( probe "$base.$i" && echo "$base.$i" ) &
    done
    wait
  done | sort -u
}
IP="${NAGKILLER_IP:-}"
while [ -z "$IP" ]; do
  note "Looking for the car on your Wi-Fi (a few seconds)..."
  FOUND="$(find_cars)"
  N=$(printf '%s\n' "$FOUND" | grep -c . || true)
  if [ "$N" = 1 ]; then
    IP="$FOUND"; echo "Found it at $IP."
  elif [ "$N" -gt 1 ]; then
    echo "More than one device answered:"
    # shellcheck disable=SC2086  # one address per line
    printf '  %s\n' $FOUND
    IP="$(ask "Type the car's address (Settings > Wi-Fi > your network on the car):")"
  else
    echo "Didn't find the car. Check debugging is on and the car is on the same Wi-Fi as this computer."
    IP="$(ask "Press Enter to look again, or type the car's address (e.g. 192.168.1.50):")"
  fi
done
SER="$IP:5555"
probe "$IP" || die "Nothing is answering at $IP. Is debugging on in the car, and is it on this Wi-Fi?"

# ---- 4. connect, and wait for "Allow USB debugging?" on the car
# Said BEFORE connecting: the car's question pops up straight away, and said after it an owner
# who had already tapped Allow went looking for a box that was gone (issue #37).
note "The car's screen will ask \"Allow USB debugging?\". Tick \"Always allow\" and tap Allow."
echo "Already tapped Allow? Then just wait here."
"$ADB" disconnect "$SER" >/dev/null 2>&1
"$ADB" connect "$SER" >/dev/null 2>&1
TOLD=1
KICKED=0
for TRY in $(seq 1 60); do
  STATE="$("$ADB" -s "$SER" get-state 2>&1 | tr -d '\r')"
  [ "$STATE" = device ] && break
  if [ "$TOLD" = 0 ]; then
    note "Look at the car's screen: when it asks \"Allow USB debugging?\", tick \"Always allow\" and tap Allow."
    TOLD=1
  fi
  # Not even asking after a while: adb on this computer can get stuck while the car answers
  # fine. Restarting it once is what fixes that.
  case "$STATE" in
    *unauthorized*) ;;
    *) if [ "$TRY" -ge 8 ] && [ "$KICKED" = 0 ]; then "$ADB" kill-server >/dev/null 2>&1; KICKED=1; fi ;;
  esac
  sleep 2
  "$ADB" connect "$SER" >/dev/null 2>&1
done
[ "${STATE:-}" = device ] || die "The car didn't allow the connection. Run this again and tap Allow on the car's screen."
A() { "$ADB" -s "$SER" "$@" </dev/null; }   # (adb must not swallow what is typed at the questions)

# ---- 5. make sure it's a BYD screen before installing anything
if ! A shell pm list packages 2>/dev/null | grep -q -i "byd"; then
  MODEL="$(A shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
  echo "The device at $IP (\"$MODEL\") doesn't look like a BYD car screen."
  [ "$(ask "Install anyway? Type yes to go on:")" = yes ] || die "Nothing was installed."
fi

# ---- 6. install and set up
note "Installing Nag Killer on the car..."
OUT="$(A install -r "$APK" 2>&1)"
# The car has a newer version than the latest release (a test version), or the kept settings
# of one: put back the copy uninstall-mac.command saved when it took the app off.
case "$OUT" in *VERSION_DOWNGRADE*)
  SAVED=""
  for f in "$HERE"/nag-killer-backup/naglab-*.apk; do
    [ -f "$f" ] || continue
    if [ -z "$SAVED" ] || [ "$f" -nt "$SAVED" ]; then SAVED="$f"; fi
  done
  if [ -n "$SAVED" ]; then
    echo "The car had a newer version than the latest release. Putting that one back ($(basename "$SAVED"))..."
    OUT="$(A install -r "$SAVED" 2>&1)"
  fi ;;
esac
if ! printf '%s' "$OUT" | grep -q Success; then
  printf '%s\n' "$OUT" | tail -3
  case "$OUT" in
    *VERSION_DOWNGRADE*) die "The car has a newer version than this one, or the kept settings of one. To go back to this version, remove everything first: run uninstall-mac.command (next to this installer on GitHub) and pick 2. That clears its settings. Then run this again." ;;
    *UPDATE_INCOMPATIBLE*|*SIGNATURES*) die "The car has a copy from a different source. Remove it first:  \"$ADB\" -s $SER uninstall $PKG  then run this again." ;;
    *) die "The install failed (the message is above)." ;;
  esac
fi
# lets the system bring the app back after the car shuts it down
A shell cmd notification allow_listener "$PKG/$PKG.NagListener" >/dev/null 2>&1 \
  || echo "Note: couldn't set the restart permission. The app will ask in the car."
# lets the floating button show over other apps
A shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1 \
  || echo "Note: couldn't set the floating button permission."
# background helper (brings the app back within seconds of a restart)
if [ -n "$WD" ] && [ -s "$WD" ]; then
  # /data/local/tmp, or shared storage where the car locks it (Shark 6, #22)
  # shellcheck disable=SC2016  # runs on the car
  DIR=$(A shell 'for d in /data/local/tmp /sdcard/Download/.naglab; do mkdir -p "$d" 2>/dev/null; if ( : > "$d/.naglab_w" ) 2>/dev/null; then rm -f "$d/.naglab_w"; echo "$d"; exit 0; fi; done; echo /data/local/tmp' | tr -d '\r')
  A push "$WD" "$DIR/naglab_watchdog.sh" >/dev/null 2>&1
  # shellcheck disable=SC2016  # runs on the car
  A shell "D=$DIR; "'S=$D/naglab_watchdog.sh; chmod 755 $S; rm -f $D/naglab_watchdog.disabled;
    P=$(cat $D/naglab_watchdog.pid 2>/dev/null);
    if [ -n "$P" ] && kill -0 "$P" 2>/dev/null && grep -q naglab_watchdog /proc/$P/cmdline 2>/dev/null; then
      kill -- "-$P" 2>/dev/null || kill "$P" 2>/dev/null; fi;
    rm -f $D/naglab_watchdog.pid;
    case "$D" in /data/local/tmp) setsid nohup sh "$S" >/dev/null 2>&1 </dev/null & ;;
    *) setsid nohup sh -c "$(cat "$S")" "$S" >/dev/null 2>&1 </dev/null & ;; esac' >/dev/null 2>&1
  # (shared storage: run from memory, any app can write the file there)
fi
A shell am start -n "$PKG/.MainActivity" >/dev/null 2>&1
VER="$(A shell dumpsys package "$PKG" 2>/dev/null | awk -F= '/versionName/ {print $2; exit}' | tr -d '\r')"

note "Done. Nag Killer ${VER:-} is installed and open on the car's screen."
echo "Pick the nags you want kept off in the car. You don't need this computer again."
echo "You can delete the \"nag-killer-install\" folder."
echo
read -r -p "Press Enter to close." _
