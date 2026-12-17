#!/bin/bash
# Nag Killer remover for Mac (and Linux). Double-click it, or run it in Terminal.
# Takes Nag Killer off the car, for example before a service or warranty visit. It can leave
# your settings, trips and battery test in the car's storage, so they are back when you install
# Nag Killer again with install-mac.command. Before it removes anything it saves a copy of the
# app, your settings and your trip log in a "nag-killer-backup" folder next to this file, so even
# if the car is wiped at the service, install-mac.command can put it all back afterwards.
#
#   NAGKILLER_IP=192.168.1.50      skip the search and use this address
#   NAGKILLER_REMOVE=keep          don't ask: take it off, keep the settings and trips
#   NAGKILLER_REMOVE=all           don't ask: remove everything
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
SAVE="$HERE/nag-killer-backup"
mkdir -p "$WORK"

# Everything this window shows also goes to a log. If it stops, the owner can send that log to
# the developer and gets a code to post (the same collector as the app's car report).
LOG="$WORK/uninstall-log.txt"
exec > >(tee "$LOG") 2>&1
echo "($(date '+%Y-%m-%d %H:%M %z'), $(uname -sm), $( (sw_vers -productVersion || uname -r) 2>/dev/null | head -1), uninstall mac)"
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
  reply="$(printf '{"report":"Nag Killer car report (installer log: uninstall mac)\\n%s","app":"installer-mac","build":"","car":""}' "$body" \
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

echo "Nag Killer remover"
echo "=================="
echo "Takes Nag Killer off the car, for example before a service visit."
echo "Before you start, in the car (parked, on the same Wi-Fi as this computer), turn"
echo "debugging on the same way as for the install:"
echo "  Settings > System > Version. Tap the white words \"Factory reset\" 7 times"
echo "  (NOT the blue Reset button), turn the screen upright, and tap"
echo "  \"CONNECT USB TO ENABLE DEBUGGING MODE\"."

# ---- 1. adb (Google's platform-tools), shared with the installer
case "$(uname -s)" in
  Darwin) OS=darwin ;;
  Linux)  OS=linux ;;
  *) die "This is for Mac and Linux. On Windows use uninstall-windows.bat." ;;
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

# ---- 2. find the car: anything on this Wi-Fi answering on the debugging port
# (-G is the Mac's connect timeout, -w everyone else's: see install-mac.command)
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
    echo "Where to find it: on the car, Settings > Wi-Fi, tap the network it's connected to. Its IP address shows there (looks like 192.168.1.50)."
    IP="$(ask "Type the car's address:")"
  else
    echo "Didn't find the car. Check debugging is on and the car is on the same Wi-Fi as this computer."
    echo "Where to find it: on the car, Settings > Wi-Fi, tap the network it's connected to. Its IP address shows there (looks like 192.168.1.50)."
    IP="$(ask "Press Enter to look again, or type the car's address (e.g. 192.168.1.50):")"
  fi
done
SER="$IP:5555"
probe "$IP" || die "Nothing is answering at $IP. Is debugging on in the car, and is it on this Wi-Fi?"

# ---- 3. connect, and wait for "Allow USB debugging?" on the car
"$ADB" disconnect "$SER" >/dev/null 2>&1
"$ADB" connect "$SER" >/dev/null 2>&1
TOLD=0
KICKED=0
for TRY in $(seq 1 60); do
  STATE="$("$ADB" -s "$SER" get-state 2>&1 | tr -d '\r')"
  [ "$STATE" = device ] && break
  if [ "$TOLD" = 0 ]; then
    note "Look at the car's screen: if it asks \"Allow USB debugging?\", tick \"Always allow\" and tap Allow."
    TOLD=1
  fi
  case "$STATE" in
    *unauthorized*) ;;
    *) if [ "$TRY" -ge 8 ] && [ "$KICKED" = 0 ]; then "$ADB" kill-server >/dev/null 2>&1; KICKED=1; fi ;;
  esac
  sleep 2
  "$ADB" connect "$SER" >/dev/null 2>&1
done
[ "${STATE:-}" = device ] || die "The car didn't allow the connection. Run this again and tap Allow on the car's screen."
A() { "$ADB" -s "$SER" "$@" </dev/null; }   # (adb must not swallow what is typed at the questions)

# ---- 4. what is on the car: the app, only its kept settings, or nothing
listed() { A shell pm list packages "$@" 2>/dev/null | tr -d '\r' | grep -q "^package:$PKG\$"; }
if listed "$PKG"; then HAVE=app
elif listed -u "$PKG"; then HAVE=kept
else HAVE=nothing; fi

MODE="${NAGKILLER_REMOVE:-}"
VER=""
case "$HAVE" in
  app)
    VER="$(A shell dumpsys package "$PKG" 2>/dev/null | awk -F= '/versionName/ {print $2; exit}' | tr -d '\r')"
    note "Found Nag Killer ${VER:-} on the car."
    if [ "$MODE" != keep ] && [ "$MODE" != all ]; then
      echo "  1  Take it off, but keep my settings, trips and battery test in the car's storage."
      echo "     Nothing of it runs or shows on the home screen, and it all comes back when Nag Killer"
      echo "     is installed again. An app list in the car's Settings may still show \"$PKG\"."
      echo "  2  Remove everything, so nothing of Nag Killer is left on the car."
      echo "  Either way, a copy of your settings and trips is saved on this computer first."
      case "$(ask "Type 1 or 2 and press Enter (Enter alone = 1):")" in 2) MODE=all ;; *) MODE=keep ;; esac
    fi ;;
  kept)
    note "Nag Killer is already off this car. Only its kept settings and trips are still in the car's storage."
    if [ "$MODE" = keep ]; then MODE=tidy
    elif [ "$MODE" != all ]; then
      if [ "$(ask "Type yes to remove those as well, or press Enter to leave them:")" = yes ]; then MODE=all; else MODE=tidy; fi
    fi ;;
  *)
    note "Nag Killer isn't installed on the device at $IP. Checking for anything it left behind..."
    MODE=tidy ;;
esac

# ---- 5. copies to this computer, before anything is removed
newest_saved() {   # the newest app file an earlier run saved
  local f best=""
  for f in "$SAVE"/naglab-*.apk; do
    [ -f "$f" ] || continue
    if [ -z "$best" ] || [ "$f" -nt "$best" ]; then best="$f"; fi
  done
  printf '%s' "$best"
}
# The app's settings backup comes as base64 in the answers to broadcasts, a piece at a time
# (Android 11 keeps adb out of the app's own folders). Writes the file to $1.
b64d() { if base64 -d </dev/null >/dev/null 2>&1; then base64 -d; else base64 -D; fi; }
fetch_settings() {
  local part=0 total=1 got
  : > "$1.b64"
  while [ "$part" -lt "$total" ]; do
    got="$(A shell am broadcast -f 32 -n "$PKG/.SettingsBackup" -a "$PKG.SAVE_SETTINGS" --ei part "$part" 2>/dev/null \
      | tr -d '\r' | sed -n 's|.*data="\([0-9]*\)/\([0-9]*\) \([A-Za-z0-9+/=]*\)".*|\1 \2 \3|p')"
    [ "${got%% *}" = "$part" ] || { rm -f "$1.b64"; return 1; }
    got="${got#* }"; total="${got%% *}"
    printf '%s' "${got#* }" >> "$1.b64"
    part=$((part + 1))
  done
  b64d < "$1.b64" > "$1" 2>/dev/null; rm -f "$1.b64"
  head -1 "$1" 2>/dev/null | grep -q '^nag-killer-settings '
}
SAVED=""
GOT_TRIPS=no
if [ "$HAVE" = app ]; then
  mkdir -p "$SAVE"
  note "Saving copies to this computer first..."
  # The app as it is on the car: the same version can go back even if it's a test version
  # that is newer than the latest release.
  ON_CAR="$(A shell pm path "$PKG" 2>/dev/null | tr -d '\r' | sed -n 's/^package://p' | head -1)"
  if [ -n "$ON_CAR" ] && A pull "$ON_CAR" "$SAVE/naglab-${VER:-car}.apk" >/dev/null 2>&1 \
      && [ -s "$SAVE/naglab-${VER:-car}.apk" ]; then
    SAVED="the app (naglab-${VER:-car}.apk)"
  else
    rm -f "$SAVE/naglab-${VER:-car}.apk"
  fi
  # What the app wrote where a computer can read it: the settings, trip log, car and battery reports.
  rm -rf "$SAVE/.pull"
  if A pull "/sdcard/Android/data/$PKG/files" "$SAVE/.pull" >/dev/null 2>&1; then
    [ -d "$SAVE/.pull/files" ] && mv "$SAVE"/.pull/files/* "$SAVE/.pull/" 2>/dev/null
    for f in "$SAVE"/.pull/*; do
      [ -f "$f" ] || continue
      case "$(basename "$f")" in update.apk) continue ;; esac   # a downloaded update, not needed
      mv -f "$f" "$SAVE/" && SAVED="${SAVED:+$SAVED, }$(basename "$f")"
      [ "$(basename "$f")" = trips.csv ] && GOT_TRIPS=yes
    done
  fi
  rm -rf "$SAVE/.pull"
  # Your settings, drivers, prices, trip history and battery test as one file, asked from the
  # app now (0.10.17-exp5 and later). Without it, a copy the app left in its folder (pulled
  # above, on cars that let a computer read it) is the next best.
  FRESH=no
  if fetch_settings "$SAVE/settings-backup.new"; then
    mv -f "$SAVE/settings-backup.new" "$SAVE/settings-backup.txt"; FRESH=yes
  fi
  rm -f "$SAVE/settings-backup.new"
  GOT_SETTINGS=no
  if [ -s "$SAVE/settings-backup.txt" ] && head -1 "$SAVE/settings-backup.txt" | grep -q '^nag-killer-settings '; then
    # (a dated copy as well: removing again later never overwrites the only good one)
    cp -f "$SAVE/settings-backup.txt" "$SAVE/settings-backup-$(date +%Y%m%d-%H%M).txt"
    GOT_SETTINGS=yes; GOT_TRIPS=yes
    if [ "$FRESH" = yes ]; then echo "Your settings, drivers and trips are saved (settings-backup.txt)."
    else echo "Your settings are saved as they were the last time Nag Killer's screen was open (settings-backup.txt)."; fi
  fi
  if [ -n "$SAVED" ]; then echo "Saved in \"nag-killer-backup\": $SAVED"
  else echo "Nothing could be copied (the car didn't let this computer read the files)."; fi
  if [ "$GOT_SETTINGS" = no ]; then
    echo "Your settings themselves couldn't be saved (Nag Killer 0.10.17-exp5 or newer does that)."
    echo "If the car keeps them (choice 1) they come back anyway, unless the service wipes the car."
  fi
  # Removing everything without a copy of the trips: make sure that is what's wanted.
  if [ "$MODE" = all ] && [ "$GOT_TRIPS" = no ] && [ -z "${NAGKILLER_REMOVE:-}" ]; then
    echo "Your trip log couldn't be copied: the car hasn't written one yet, or it doesn't let a"
    echo "computer read it. Removing everything deletes your trips and battery test for good."
    [ "$(ask "Type yes to remove everything anyway:")" = yes ] || die "Nothing was removed."
  fi
fi

# ---- 6. remove the app
# "pm uninstall -k" keeps the app's own data folder on the car; adb's own "uninstall -k"
# refuses to run, so it goes through the car's shell.
if [ "$MODE" = keep ] || [ "$MODE" = all ]; then
  note "Removing Nag Killer from the car..."
  if [ "$MODE" = keep ]; then OUT="$(A shell pm uninstall -k "$PKG" 2>&1)"
  else OUT="$(A shell pm uninstall "$PKG" 2>&1)"; fi
  if [ "$MODE" = all ] && [ "$HAVE" = kept ] && ! printf '%s' "$OUT" | grep -q Success; then
    # Some cars can't clear kept settings by themselves: put the app back for a moment
    # (same version or newer), then remove it completely.
    APK="$(newest_saved)"
    if [ -z "$APK" ]; then
      APK="$WORK/naglab.apk"
      curl -fsL -o "$APK" "https://github.com/$REPO/releases/latest/download/naglab.apk" || APK=""
    fi
    if [ -n "$APK" ] && A install -r "$APK" 2>&1 | grep -q Success; then
      OUT="$(A shell pm uninstall "$PKG" 2>&1)"
    fi
  fi
  if ! printf '%s' "$OUT" | grep -q Success; then
    printf '%s\n' "$OUT" | tail -3
    die "The car didn't remove it (the message is above). Nothing was changed."
  fi
fi

# ---- 7. the background helper and the files outside the app
# Tell the helper to stop (it checks every 5 seconds), stop it, wait until it is gone, then
# remove its files and the app's folder of exports (trip log, reports; some cars don't let
# a computer touch that folder, and then it stays with the kept settings or goes with the
# app). These lines run on the car and have no double quotes on purpose: Windows PowerShell
# drops them on the way to adb. Same lines as uninstall-windows.ps1.
# shellcheck disable=SC2016  # runs on the car
A shell 'for d in /data/local/tmp /sdcard/Download/.naglab; do [ -d $d ] || continue; touch $d/naglab_watchdog.disabled; p=$(tr -cd 0-9 < $d/naglab_watchdog.pid); case x$p in x) ;; *) grep -q naglab_watchdog /proc/$p/cmdline && { kill -- -$p || kill $p; } ;; esac; done 2>/dev/null' >/dev/null 2>&1
running() { A shell "pgrep -f '[n]aglab_watchdog'" 2>/dev/null | tr -d '\r' | grep -E '^[0-9]+$'; }
for _ in 1 2 3 4 5 6; do
  [ -z "$(running)" ] && break
  sleep 2
done
if [ -n "$(running)" ]; then
  A shell "pkill -f '[n]aglab_watchdog'" >/dev/null 2>&1
  sleep 1
fi
A shell "rm -f /data/local/tmp/naglab*; rm -rf /sdcard/Download/.naglab /sdcard/Android/data/$PKG" >/dev/null 2>&1

# ---- 8. check what is left, and say so
PROBLEM=""
listed "$PKG" && PROBLEM="the app is still installed"
[ -n "$(running)" ] && PROBLEM="${PROBLEM:+$PROBLEM; }the background helper is still running"
KEPT=no
listed -u "$PKG" && KEPT=yes
LEFT="$(A shell "ls -d /data/local/tmp/naglab* /sdcard/Download/.naglab 2>/dev/null" | tr -d '\r' | tr '\n' ' ')"
# the exports folder may stay only together with kept settings
if [ "$KEPT" = no ] && A shell "ls -d /sdcard/Android/data/$PKG 2>/dev/null" | grep -q "$PKG"; then
  LEFT="$LEFT/sdcard/Android/data/$PKG"
fi
[ -n "${LEFT// /}" ] && PROBLEM="${PROBLEM:+$PROBLEM; }files left: $LEFT"
[ -n "$PROBLEM" ] && die "Not everything could be removed: $PROBLEM. Run this again, and if it stays, post it in an issue."

case "$MODE" in
  keep)
    note "Done. Nag Killer is off the car: the app is gone and nothing of it is running."
    if [ "$KEPT" = yes ]; then
      echo "Your settings, trips and battery test are still in the car's storage. To put Nag Killer"
      echo "back, turn debugging on and run install-mac.command from this folder: everything comes"
      echo "back as it was."
    else
      echo "This car did NOT keep the settings: it cleared them with the app. Please post this in an issue."
      if [ "${GOT_SETTINGS:-no}" = yes ]; then
        echo "Your saved copy is safe: install-mac.command offers to put it back."
      fi
    fi ;;
  all)
    note "Done. Nag Killer and everything it saved are off the car." ;;
  *)
    if [ "$KEPT" = yes ]; then
      note "Done. Nothing of Nag Killer is running on the car. Its kept settings and trips are still in"
      echo "the car's storage; run install-mac.command to put Nag Killer back."
    else
      note "Done. Nothing of Nag Killer is on this car."
    fi ;;
esac
if [ "$MODE" = keep ] || [ "$MODE" = all ]; then
  echo "The car switches its own alerts back on the next time it's started. Debugging turns itself"
  echo "off once the car has been parked a while."
fi
if [ "${GOT_SETTINGS:-no}" = yes ]; then
  echo
  echo "Coming back after the service: turn debugging on and run install-mac.command from this folder."
  echo "If the car was wiped, it asks to put your saved settings, drivers and trips back."
fi
[ -d "$SAVE" ] && echo "Keep the \"nag-killer-backup\" folder. You can delete \"nag-killer-install\"."
echo
read -r -p "Press Enter to close." _
