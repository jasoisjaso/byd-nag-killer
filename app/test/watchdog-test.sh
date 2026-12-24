#!/usr/bin/env bash
# shellcheck disable=SC2016  # check() takes code to eval, single-quoted on purpose
# Runs app/watchdog.sh on the Mac against stand-in pidof / am / pm / logcat and checks the
# crash-loop cap and the exit after an uninstall. About 50 s (each start waits 2 s, as on the car).
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1
WD=$(pwd)/watchdog.sh
fails=0
check() { if eval "$1"; then :; else echo "FAIL watchdog: $2"; fails=$((fails + 1)); fi; }

# One scenario: $1 name; files in $T/state steer the stand-ins.
setup() {
  T=$(mktemp -d "${TMPDIR:-/tmp}/nk-wd.XXXXXX")
  mkdir -p "$T/bin" "$T/state"
  cp "$WD" "$T/naglab_watchdog.sh"
  cat > "$T/bin/pidof" <<EOF
#!/bin/sh
[ -f "$T/state/running" ]
EOF
  # state/fgs_fails = start-foreground-service fails like on the Sealion 5 (D63);
  # state/bc_fails = the broadcast fails too.
  cat > "$T/bin/am" <<EOF
#!/bin/sh
echo "\$*" >> "$T/state/am.log"
case "\$1" in
  start-foreground-service)
    if [ -f "$T/state/fgs_fails" ]; then echo "Error: Not allowed to start service Intent { cmp=au.jaso.naglab/.NagService }"; exit 255; fi ;;
  broadcast)
    if [ -f "$T/state/bc_fails" ]; then echo "Exception occurred while executing 'broadcast'"; exit 255; fi
    echo "Broadcast completed: result=0" ;;
  start)
    if [ -f "$T/state/wake_fails" ]; then echo "Error: Activity class {au.jaso.naglab/au.jaso.naglab.WakeActivity} does not exist."; exit 255; fi
    echo "Starting: Intent { cmp=au.jaso.naglab/.WakeActivity }" ;;
esac
exit 0
EOF
  cat > "$T/bin/pm" <<EOF
#!/bin/sh
[ -f "$T/state/gone" ] && exit 1
if [ -f "$T/state/fail_left" ]; then
  n=\$(cat "$T/state/fail_left")
  if [ "\$n" -gt 0 ]; then echo \$((n - 1)) > "$T/state/fail_left"; exit 1; fi
fi
echo "package:/data/app/au.jaso.naglab/base.apk"
EOF
  # Service state: state/svc = NagService running, state/nodump = dumpsys gives nothing useful.
  cat > "$T/bin/dumpsys" <<EOF
#!/bin/sh
[ -f "$T/state/nodump" ] && exit 1
echo "ACTIVITY MANAGER SERVICES (dumpsys activity services)"
if [ -f "$T/state/svc" ]; then echo "  * ServiceRecord{1 u0 au.jaso.naglab/.NagService}"; else echo "  (nothing)"; fi
EOF
  # Secure settings: state/set_<key> holds the value ("null" when there is none, like Android);
  # every put is logged to state/settings.log, every get to state/settings-get.log.
  # state/get_fails = the car can't read settings right now (no output, an error code).
  cat > "$T/bin/settings" <<EOF
#!/bin/sh
case "\$1 \$2" in
  "get secure")
    echo "get \$3" >> "$T/state/settings-get.log"
    if [ -f "$T/state/get_fails" ]; then echo "cmd: Can't find service: settings" >&2; exit 20; fi
    if [ -f "$T/state/set_\$3" ]; then cat "$T/state/set_\$3"; else echo null; fi ;;
  "put secure") echo "\$4" > "$T/state/set_\$3"; echo "put \$3 \$4" >> "$T/state/settings.log" ;;
esac
EOF
  printf '#!/bin/sh\nexec sleep 3600\n' > "$T/bin/logcat"
  chmod +x "$T/bin/"*
}

# Starts the watchdog in its own session (it ends with kill 0 on its process group).
run_wd() {
  PATH="$T/bin:$PATH" NAGLAB_WD_STEP=0.05 NAGLAB_WD_QUICK="${QUICK_ENV:-60}" NAGLAB_WD_FAIL_WAIT="${FAIL_WAIT_ENV:-30}" NAGLAB_WD_WAKE_EVERY="${WAKE_EVERY_ENV:-60}" perl -MPOSIX -e 'POSIX::setsid(); exec @ARGV' \
    sh "$T/naglab_watchdog.sh" > /dev/null 2>&1 &
  WDPID=$!
  disown "$WDPID"
}

# Waits until $1 (code to eval) holds, up to $2 seconds. Fixed sleeps failed when the Mac was
# busy (a screen test run alongside): the watchdog was just slower, not wrong.
wait_for() {
  local end=$((SECONDS + $2))
  while [ "$SECONDS" -lt "$end" ]; do eval "$1" && return 0; sleep 0.2; done
  return 1
}

starts() {
  if [ -f "$T/state/am.log" ]; then grep -c 'start-foreground-service' "$T/state/am.log" || true; else echo 0; fi
}

stop_wd() {
  touch "$T/naglab_watchdog.disabled"
  for _ in $(seq 1 50); do kill -0 "$WDPID" 2>/dev/null || break; sleep 0.1; done
  kill -9 -- "-$WDPID" 2>/dev/null
}

# 1. App never stays up: five starts that each die at once, then it waits.
setup
run_wd
wait_for 'grep -q "crash loop" "$T/naglab_watchdog.log" 2>/dev/null' 60
sleep 3   # it is now waiting: no sixth start may follow
check '[ "$(starts)" -eq 5 ]' "crash loop: expected 5 starts, got $(starts)"
check 'grep -q "crash loop" "$T/naglab_watchdog.log"' "crash loop: logged"
check 'grep -q -- "--es why watchdog" "$T/state/am.log"' "start says who started it"
check 'kill -0 $WDPID 2>/dev/null' "crash loop: still running (waiting, not gone)"
stop_wd
check '! kill -0 $WDPID 2>/dev/null' "disabled marker still stops it"
rm -rf "$T"

# 1b. App dies, but each time after it has been up longer than QUICK (here 1 s): that's BYD's
# force-stop after a drive, not a crash. Never held back.
setup
QUICK_ENV=1 run_wd
wait_for '[ "$(starts)" -ge 7 ]' 60
check '[ "$(starts)" -ge 7 ]' "slow deaths: kept starting it (got $(starts))"
check '! grep -q "crash loop" "$T/naglab_watchdog.log"' "slow deaths: no crash loop"
stop_wd
rm -rf "$T"

# 2. Uninstalled: exits after GONE_CHECKS steps, starts nothing, removes its pid file.
setup
touch "$T/state/gone"
run_wd
for _ in $(seq 1 100); do kill -0 "$WDPID" 2>/dev/null || break; sleep 0.1; done
check '! kill -0 $WDPID 2>/dev/null' "uninstalled: exited"
check '[ "$(starts)" -eq 0 ]' "uninstalled: started nothing"
check 'grep -q "not installed any more" "$T/naglab_watchdog.log"' "uninstalled: logged"
check '[ ! -f "$T/naglab_watchdog.pid" ]' "uninstalled: pid file removed"
kill -9 -- "-$WDPID" 2>/dev/null
rm -rf "$T"

# 3. An update: the package is missing for a few checks, then back. Keeps going, starts the app.
setup
echo 5 > "$T/state/fail_left"
run_wd
wait_for '[ "$(starts)" -ge 1 ]' 30
check 'kill -0 $WDPID 2>/dev/null' "update blip: still running"
check '[ "$(starts)" -ge 1 ]' "update blip: app started once it was back"
stop_wd
rm -rf "$T"

# 4. App running: nothing started.
setup
touch "$T/state/running" "$T/state/svc"
run_wd
sleep 1
check '[ "$(starts)" -eq 0 ]' "app running: nothing started"
stop_wd
rm -rf "$T"

# 5. Process up, NagService gone (D63): started once, not again while it stays gone (a
# service with nothing to do stops itself); once seen running and then gone again, started again.
setup
touch "$T/state/running"
run_wd
wait_for '[ "$(starts)" -ge 1 ]' 20
sleep 1
check '[ "$(starts)" -eq 1 ]' "service gone: started exactly once (got $(starts))"
check 'grep -q "NagService not running" "$T/naglab_watchdog.log"' "service gone: logged"
touch "$T/state/svc"
sleep 1
rm -f "$T/state/svc"
wait_for '[ "$(starts)" -ge 2 ]' 20
check '[ "$(starts)" -eq 2 ]' "service gone again after running: started again (got $(starts))"
stop_wd
rm -rf "$T"

# 7. Sealion 5 (D63, DAPBEX): start-foreground-service fails every time. The error is logged
# once, the app is asked through the HelperPing broadcast instead, and that counts as a start.
setup
touch "$T/state/fgs_fails"
run_wd
wait_for 'grep -q "start true" "$T/state/am.log" 2>/dev/null' 20
sleep 1
check 'grep -q -- "-n au.jaso.naglab/.HelperPing -f 0x20 --ez start true" "$T/state/am.log"' "fgs fails: asked the app by broadcast"
check '[ "$(grep -c "start-foreground-service failed" "$T/naglab_watchdog.log")" -eq 1 ]' "fgs fails: error logged once"
check 'grep -q "Not allowed to start service" "$T/naglab_watchdog.log"' "fgs fails: the car's own error text is in the log"
wait_for 'grep -q "NagService started" "$T/naglab_watchdog.log"' 10
check 'grep -q "NagService started" "$T/naglab_watchdog.log"' "fgs fails: broadcast route counts as a start"
wait_for '[ -s "$T/naglab_watchdog_why.log" ]' 20
check 'grep -q "start refused: Error: Not allowed" "$T/naglab_watchdog_why.log"' "fgs fails: what the car said is saved for the report"
check 'grep -q "broadcast said: Broadcast completed" "$T/naglab_watchdog_why.log"' "fgs fails: broadcast answer saved too"
stop_wd
rm -rf "$T"

# 8. Both routes fail: not a crash loop (that's what kept D63's watchdog in 2-min holds), one
# log line, and tries again after FAIL_WAIT, not every step.
setup
touch "$T/state/fgs_fails" "$T/state/bc_fails" "$T/state/wake_fails"
FAIL_WAIT_ENV=1 run_wd
sleep 8
check '! grep -q "crash loop" "$T/naglab_watchdog.log"' "both fail: no crash loop"
check '[ "$(grep -c "could not start NagService" "$T/naglab_watchdog.log")" -eq 1 ]' "both fail: logged once"
n=$(starts)
check '[ "$n" -ge 2 ] && [ "$n" -le 5 ]' "both fail: retried about every FAIL_WAIT s, not every step (got $n tries in 8 s)"
check '[ "$(grep -c "WakeActivity" "$T/state/am.log")" -eq 1 ]' "all fail: wake screen tried once per WAKE_EVERY, not every try"
check 'grep -q "wake screen: Error: Activity class" "$T/naglab_watchdog.log"' "all fail: the wake screen's error is in the log"
stop_wd
rm -rf "$T"

# 9. Sealion 5 after quickboot (D63, FDMBYZ): service start and broadcast don't bring the app up,
# the wake screen is opened, and that counts as a start.
setup
touch "$T/state/fgs_fails" "$T/state/bc_fails"
run_wd
wait_for 'grep -q "WakeActivity" "$T/state/am.log" 2>/dev/null' 20
sleep 1
check 'grep -q -- "start -n au.jaso.naglab/.WakeActivity" "$T/state/am.log"' "quickboot: wake screen opened"
check 'grep -q "opened its wake screen: ok" "$T/naglab_watchdog.log"' "quickboot: logged"
check 'grep -q "NagService started" "$T/naglab_watchdog.log"' "quickboot: wake screen counts as a start"
check '! grep -q "could not start NagService" "$T/naglab_watchdog.log"' "quickboot: not a failed start"
stop_wd
rm -rf "$T"

# 10. Normal cars: the service start works, the wake screen is never opened.
setup
run_wd
wait_for 'grep -q "start-foreground-service" "$T/state/am.log" 2>/dev/null' 20
sleep 3
check '! grep -q "WakeActivity" "$T/state/am.log"' "normal start: no wake screen"
stop_wd
rm -rf "$T"

# 6. dumpsys unusable: nothing started while the process is up.
setup
touch "$T/state/running" "$T/state/nodump"
run_wd
sleep 1
check '[ "$(starts)" -eq 0 ]' "no dumpsys: nothing started"
stop_wd
rm -rf "$T"

# 11. Sealion 5 (D63, EGT3XC): the app wants its accessibility hook kept on (marker file). BYD's
# force-stop takes it out of the list, so after bringing the app back the watchdog puts it in
# again: here the list is empty, so it ends up just ours, with accessibility on.
export OURS=au.jaso.naglab/au.jaso.naglab.NagAccess   # read inside check's eval'd strings
a11y() { cat "$T/state/set_enabled_accessibility_services" 2>/dev/null; }
setup
touch "$T/naglab_a11y.want"
run_wd
wait_for '[ -n "$(a11y)" ] && [ -f "$T/state/set_accessibility_enabled" ]' 20   # list first, then the switch
check '[ "$(a11y)" = "$OURS" ]' "a11y: empty list -> ours (got '$(a11y)')"
check '[ "$(cat "$T/state/set_accessibility_enabled" 2>/dev/null)" = 1 ]' "a11y: accessibility switched on"
stop_wd
rm -rf "$T"

# 12. Someone else's accessibility service is in the list already (BYD's own, Overdrive): ours
# goes on the end, theirs stays.
setup
touch "$T/naglab_a11y.want"
echo "com.byd.voice/com.byd.voice.VoiceAccess" > "$T/state/set_enabled_accessibility_services"
run_wd
wait_for 'grep -q enabled_accessibility_services "$T/state/settings.log" 2>/dev/null' 20
check '[ "$(a11y)" = "com.byd.voice/com.byd.voice.VoiceAccess:$OURS" ]' "a11y: others kept, ours added (got '$(a11y)')"
stop_wd
rm -rf "$T"

# 13. Already there (Android may keep the short form): the list is never written again.
setup
touch "$T/naglab_a11y.want" "$T/state/running" "$T/state/svc"
echo "x.y/.Z:au.jaso.naglab/.NagAccess" > "$T/state/set_enabled_accessibility_services"
echo 1 > "$T/state/set_accessibility_enabled"
run_wd
sleep 3
check '! grep -q enabled_accessibility_services "$T/state/settings.log" 2>/dev/null' "a11y: already on, list left alone"
stop_wd
rm -rf "$T"

# 14. App already up when the watchdog starts (after a reboot the owner opened it, or the
# notification listener brought it back): no revive happens, so the hook still goes back on.
setup
touch "$T/naglab_a11y.want" "$T/state/running" "$T/state/svc"
run_wd
wait_for '[ -n "$(a11y)" ]' 20
check '[ "$(a11y)" = "$OURS" ]' "a11y: app already up -> ours added anyway (got '$(a11y)')"
stop_wd
rm -rf "$T"

# 15. Every other car (no marker): accessibility settings never touched.
setup
run_wd
wait_for 'grep -q "NagService started" "$T/naglab_watchdog.log" 2>/dev/null' 20
sleep 2
check '[ ! -f "$T/state/settings.log" ]' "a11y: no marker, no settings written"
stop_wd
rm -rf "$T"

# 16. The car can't read its settings just then (the settings service not up yet, or busy): that
# is not an empty list. Others' accessibility services (BYD's voice, Overdrive) must not be
# written over with only ours; nothing is written at all, the next pass tries again.
setup
touch "$T/naglab_a11y.want" "$T/state/running" "$T/state/svc" "$T/state/get_fails"
echo "com.byd.voice/com.byd.voice.VoiceAccess" > "$T/state/set_enabled_accessibility_services"
run_wd
wait_for 'grep -q enabled_accessibility_services "$T/state/settings-get.log" 2>/dev/null' 20
sleep 1
check 'grep -q enabled_accessibility_services "$T/state/settings-get.log"' "a11y: unreadable list: the watchdog did ask"
check '[ "$(a11y)" = "com.byd.voice/com.byd.voice.VoiceAccess" ]' "a11y: unreadable list -> others' services left as they are (got '$(a11y)')"
check '[ ! -f "$T/state/settings.log" ]' "a11y: unreadable list -> nothing written"
stop_wd
rm -rf "$T"

if [ "$fails" -eq 0 ]; then echo "WatchdogTest: all passed"; else echo "WatchdogTest: $fails FAILED"; exit 1; fi
