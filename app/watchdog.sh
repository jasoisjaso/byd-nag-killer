#!/system/bin/sh
# Part of Nag Killer, Copyright (C) 2026 jasoisjaso, GPL-3.0-or-later.
# https://github.com/jasoisjaso/byd-nag-killer  Keep this notice in any copy.
#
# Nag Killer watchdog. Runs as the adb shell user (uid 2000), started with setsid by
# app/install.sh (Mac) or by the app itself over local ADB (HelperSetup), so it leads its own
# process group (stopped with kill -- -PGID).
#
# 1. BYD's power service (com.ts.appservice.power, CarPowerBinder.forceStopThirdApp)
#    force-stops EVERY third-party app at each ACC off, and a force-stopped app cannot
#    restart itself. Shell processes are not touched, so this loop brings Nag Killer back.
# 2. Overdrive coexistence: at home Overdrive (ON-only) sleeps at ACC off and only wakes when
#    its BootReceiver gets com.byd.action.ACC_ON, which this car never sends (checked
#    2026-10-18). On real car power-on (SystemUI logs "onPowerLevelChanged level: 2 ---
#    lastPowerLevel: 0") with Overdrive's parked marker present, we send it that broadcast.
#    Verified by hand: Overdrive admits ACC ON, clears the marker, restarts its daemons.
#
# Dies only when the head unit reboots. Then the system revives the app through its
# notification listener (NagListener) and the app starts this again over local ADB with its
# once-approved key; fallback: open Nag Killer with Wireless ADB on, or re-run app/install.sh.
# Stop it for good: touch naglab_watchdog.disabled beside this script (usually /data/local/tmp,
# /sdcard/Download/.naglab on cars where that folder is locked).
PKG=au.jaso.naglab
# Our own folder: /data/local/tmp, or shared storage where the car won't let the shell write
# there (Shark 6 SOC_260811_S, #22). Started as "sh <path>", so $0 is the path.
case "$0" in */naglab_watchdog.sh) DIR=${0%/*} ;; *) DIR=/data/local/tmp ;; esac
LOG=$DIR/naglab_watchdog.log
PIDFILE=$DIR/naglab_watchdog.pid
OFF=$DIR/naglab_watchdog.disabled
OD_MARKER=/data/local/tmp/overdrive_parked_shutdown   # Overdrive's own file, wherever we run

# The pid file survives a head-unit reboot: only trust a pid that is really us.
is_watchdog() {
  [ -n "$1" ] && [ "$1" != "$$" ] && kill -0 "$1" 2>/dev/null \
    && grep -q naglab_watchdog "/proc/$1/cmdline" 2>/dev/null
}

if is_watchdog "$(cat "$PIDFILE" 2>/dev/null)"; then
  exit 0   # already running
fi
echo $$ > "$PIDFILE"
echo "[$(date)] watchdog started pid $$" >> "$LOG"

# Heartbeat so the app can show "background helper running" (and knows when it must
# start it again after a screen reboot). 0x20 = FLAG_INCLUDE_STOPPED_PACKAGES.
ping_app() { am broadcast -n "$PKG/.HelperPing" -f 0x20 >/dev/null 2>&1; }

# Start (or poke) NagService; harmless if it is already running (re-opens its fast-poll
# window, which is what we want right after a power-on).
# On the Sealion 5 (D63, report DAPBEX) `am start-foreground-service` from the shell fails every
# time. Then: log why (once per different error), and ask the app to start its own service
# through the HelperPing receiver instead (it can: its boot receiver does the same after an
# update). Fails only when both fail.
AM_ERR_SEEN=
start_app() {
  out=$(am start-foreground-service -n "$PKG/.NagService" --es why watchdog 2>&1)
  rc=$?
  case "$out" in *Error*|*Exception*|*rror:*) [ "$rc" -eq 0 ] && rc=1 ;; esac
  [ "$rc" -eq 0 ] && return 0
  first=$(printf '%s\n' "$out" | grep -v '^$' | grep -iE 'error|exception|denied|not allowed' | head -n 1)
  [ -n "$first" ] || first=$(printf '%s\n' "$out" | grep -v '^$' | head -n 1)
  if [ "$first" != "$AM_ERR_SEEN" ]; then
    AM_ERR_SEEN=$first
    echo "[$(date)] am start-foreground-service failed (rc $rc): ${first:-no output}" >> "$LOG"
  fi
  out=$(am broadcast -n "$PKG/.HelperPing" -f 0x20 --ez start true 2>&1)
  why_snapshot "$first" "$out"
  bc_ok=1
  case "$out" in *Error*|*Exception*) bc_ok=0 ;; esac
  # D63 (FDMBYZ): BYD's quickboot force-stops the app at car off, and then neither of the above
  # brings it up. Opening an app always works there, so open its invisible wake screen (a launch
  # like a tap), at most once every WAKE_EVERY s so a car that refuses that too isn't hammered.
  sleep 2
  pidof "$PKG" >/dev/null 2>&1 && return 0
  now=$(date +%s)
  if [ $((now - WAKE_LAST)) -ge "$WAKE_EVERY" ]; then
    WAKE_LAST=$now
    out=$(am start -n "$PKG/.WakeActivity" 2>&1)
    res=ok
    case "$out" in *Error*|*Exception*|*rror:*) res=$(printf '%s\n' "$out" | grep -iE 'error|exception' | head -n 1) ;; esac
    if [ "$res" != "$WAKE_SEEN" ]; then
      WAKE_SEEN=$res
      echo "[$(date)] app still not up: opened its wake screen: $res" >> "$LOG"
    fi
    [ "$res" = ok ] && return 0
  fi
  [ "$bc_ok" = 1 ] && return 0
  return 1
}
WAKE_LAST=0
WAKE_SEEN=
WAKE_EVERY=${NAGLAB_WD_WAKE_EVERY:-60}

# Sealion 5 (D63, EGT3XC): after a full head-unit reboot this watchdog is gone and the car never
# brought the app up (no boot broadcast, the notification listener not bound for 20+ min). Android
# binds an enabled accessibility service at boot, so the app has one that does nothing but start
# it (NagAccess). BYD's force-stop at every car off takes it out of Android's list, so put it back
# after each revive. Only where the app asked for it (marker file, written by the helper setup on
# the Sealion 5); other services in the list are kept as they are.
A11Y_WANT=$DIR/naglab_a11y.want
A11Y_OURS=$PKG/$PKG.NagAccess
a11y_keep() {
  [ -f "$A11Y_WANT" ] || return 0
  # A read that fails is not an empty list: writing then would take everyone else's service
  # (BYD's voice, Overdrive) out of it. Leave it all alone; the next pass asks again.
  cur=$(settings get secure enabled_accessibility_services 2>/dev/null) || return 0
  case ":$cur:" in
    *":$A11Y_OURS:"*|*":$PKG/.NagAccess:"*) ;;
    *)
      case "$cur" in ""|null) new=$A11Y_OURS ;; *) new=$cur:$A11Y_OURS ;; esac
      settings put secure enabled_accessibility_services "$new" >/dev/null 2>&1
      ;;
  esac
  [ "$(settings get secure accessibility_enabled 2>/dev/null)" = 1 ] \
    || settings put secure accessibility_enabled 1 >/dev/null 2>&1
  return 0
}

# D63 (AJFRTS): on the Sealion 5 the car answers "Not found; no service started" and the
# broadcast doesn't bring the app up either. Once per watchdog run, a few seconds after the first
# refused start, write down what the car itself says (read only) for the car report.
WHY=$DIR/naglab_watchdog_why.log
WHY_DONE=
why_snapshot() {
  [ -z "$WHY_DONE" ] || return 0
  WHY_DONE=1
  (
    sleep 3
    {
      echo "[$(date)] start refused: ${1:-?}"
      echo "broadcast said: $(printf '%s' "$2" | tr '\n' ' ' | cut -c1-160)"
      echo "app process 3 s later: $(pidof "$PKG" || echo none)"
      echo "package: $(dumpsys package "$PKG" 2>/dev/null | grep -oE '(stopped|enabled|suspended|hidden|installed|notLaunched)=[a-z0-9]+' | sort -u | tr '\n' ' ')"
      echo "appops: $(cmd appops get "$PKG" 2>/dev/null | grep -iE 'BACKGROUND|FOREGROUND|START' | tr '\n' ';' | cut -c1-200)"
      echo "standby bucket: $(am get-standby-bucket "$PKG" 2>/dev/null)"
      echo "car logcat (naglab / app start):"
      logcat -d -t 600 2>/dev/null | grep -iE 'naglab|appstart|startmanag' | grep -v ' NagLab ' | tail -n 15
    } > "$WHY" 2>&1
  ) &
}

wake_overdrive() {
  [ -f "$OD_MARKER" ] || return 0
  pm path com.overdrive.app >/dev/null 2>&1 || return 0
  sleep 3
  # 0x10000020 = FLAG_RECEIVER_FOREGROUND | FLAG_INCLUDE_STOPPED_PACKAGES
  if am broadcast -a com.byd.action.ACC_ON -n com.overdrive.app/.receiver.BootReceiver \
      -f 0x10000020 >/dev/null 2>&1; then
    echo "[$(date)] Overdrive was parked-asleep -> sent it ACC_ON" >> "$LOG"
  fi
}

acc_watch() {
  while true; do
    since=$(date +'%m-%d %H:%M:%S.000')
    logcat -v brief -T "$since" 'AbsBYDAutoBodyworkListener:W' '*:S' 2>/dev/null | while read -r line; do
      case "$line" in
        *"onPowerLevelChanged level: 2 --- lastPowerLevel: 0"*)
          now=$(date +%s)
          last=$(cat "$DIR/naglab_lastpoweron" 2>/dev/null || echo 0)
          if [ $((now - last)) -ge 60 ]; then
            echo "$now" > "$DIR/naglab_lastpoweron"
            echo "[$(date)] car power-on" >> "$LOG"
            start_app     # DMS resets to ON right about now: make the app re-check fast
            ping_app
            wake_overdrive
          fi
          ;;
      esac
    done
    sleep 5   # logcat ended (buffer cleared?): restart it
  done
}

acc_watch &

ping_app
# Started mid-drive (after a head-unit reboot killed the old watchdog, the owner opened Nag
# Killer): the power-on moment has passed, so wake a parked-asleep Overdrive now. Only runs
# when its parked marker exists; the app and install.sh only start us with the car on.
wake_overdrive &

FAILED=0
TICK=0
# Seconds between checks (the tests shorten it; on the car it is always 5).
STEP=${NAGLAB_WD_STEP:-5}
# Crash-loop cap. Only a QUICK death counts: the app gone again within QUICK seconds of being
# started. BYD's force-stop at power-off comes after a drive, so a normal drive never counts
# (only on/off inside a minute, five times running, could). After MAX_QUICK quick deaths in a
# row, wait HOLD seconds, then try again. The power-on start (acc_watch) is never held back.
QUICK=${NAGLAB_WD_QUICK:-60}
MAX_QUICK=5
HOLD=120
LAST_START=0
QUICK_DEATHS=0
HOLD_UNTIL=0
# App gone: after an uninstall nothing is left to start. Exit once the package has been
# missing for GONE_CHECKS checks in a row (about 5 minutes): an update also takes the package
# away for a moment, and must not end us.
GONE_CHECKS=60
GONE=0
# Service check while the process is up: every SVC_EVERY checks (~10 s on the car).
SVC_EVERY=${NAGLAB_WD_SVC_EVERY:-2}
SVC_TRIED=0
# Both start routes failed: wait this long before the next try (the tests shorten it).
FAIL_WAIT=${NAGLAB_WD_FAIL_WAIT:-30}

stop_all() {   # $1 = why
  echo "[$(date)] $1, exiting" >> "$LOG"
  rm -f "$PIDFILE"
  kill 0   # whole process group = us + acc_watch + its logcat (we are the setsid leader)
  exit 0
}

while true; do
  TICK=$((TICK + 1))
  # every ~2 min (app treats >6 min as dead); the accessibility hook too, for a force-stop the
  # watchdog didn't see (the listener got the app back first) or an app already up at our start
  if [ $((TICK % 24)) -eq 0 ]; then ping_app; a11y_keep; fi
  if [ -f "$OFF" ]; then
    stop_all "disabled marker found"
  fi
  if ! pidof "$PKG" >/dev/null 2>&1; then
    if pm path "$PKG" >/dev/null 2>&1; then
      GONE=0
    else
      GONE=$((GONE + 1))
      if [ "$GONE" -ge "$GONE_CHECKS" ]; then stop_all "Nag Killer is not installed any more"; fi
      sleep "$STEP"
      continue
    fi
    NOW=$(date +%s)
    if [ "$NOW" -lt "$HOLD_UNTIL" ]; then
      sleep "$STEP"
      continue
    fi
    if [ "$LAST_START" -gt 0 ] && [ $((NOW - LAST_START)) -lt "$QUICK" ]; then
      QUICK_DEATHS=$((QUICK_DEATHS + 1))
    else
      QUICK_DEATHS=0
    fi
    if [ "$QUICK_DEATHS" -ge "$MAX_QUICK" ]; then
      echo "[$(date)] app died within $QUICK s of starting $MAX_QUICK times in a row: crash loop?, waiting $((HOLD / 60)) min" >> "$LOG"
      HOLD_UNTIL=$((NOW + HOLD))
      QUICK_DEATHS=0
      LAST_START=0
      sleep "$STEP"
      continue
    fi
    if start_app; then
      LAST_START=$NOW
      echo "[$(date)] app was not running (BYD force-stop?) -> NagService started" >> "$LOG"
      sleep 2
      ping_app
      a11y_keep
    else
      # A start that never happened is not a crash (D63: it was counted as one, so the
      # watchdog sat in "crash loop" holds all day). Try again in FAIL_WAIT s.
      LAST_START=0
      QUICK_DEATHS=0
      HOLD_UNTIL=$((NOW + FAIL_WAIT))
      if [ "$FAILED" != 1 ]; then
        echo "[$(date)] could not start NagService (am failed, broadcast too)" >> "$LOG"
        FAILED=1
      fi
    fi
  else
    FAILED=0
    # The process can be up with NagService gone (suspected on the Sealion 5, D63: there the app
    # only came back when the owner opened it, never by the watchdog). Then pidof alone never
    # starts it. Every SVC_EVERY checks,
    # ask the system whether the service is there; if it isn't, start it. A service with nothing
    # to do stops itself again, so after one start we wait until we've seen it running before
    # we'd start it again (no loop). Unknown dumpsys output (no header) = do nothing.
    if [ $((TICK % SVC_EVERY)) -eq 0 ]; then
      OUT=$(dumpsys activity services "$PKG/.NagService" 2>/dev/null)
      case "$OUT" in
        *ServiceRecord*) SVC_TRIED=0 ;;
        *"ACTIVITY MANAGER SERVICES"*)
          if [ "$SVC_TRIED" = 0 ]; then
            SVC_TRIED=1
            if start_app; then
              echo "[$(date)] app process up but NagService not running -> started" >> "$LOG"
            fi
          fi
          ;;
      esac
    fi
  fi
  # keep the log small
  if [ "$(wc -c < "$LOG" 2>/dev/null)" -gt 65536 ] 2>/dev/null; then
    tail -n 200 "$LOG" > "$LOG.tmp" && mv "$LOG.tmp" "$LOG"
  fi
  sleep "$STEP"
done
