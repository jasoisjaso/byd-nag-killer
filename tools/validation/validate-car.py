#!/usr/bin/env python3
"""Validate settings on the real car, field by field.

Everything is hidden in the app until a field has been checked on THIS car. This tool lists every setting, you pick one, and for each field it:
  1. READ      shows what the app thinks the field is on the car; you compare with the car's own screen.
  2. CAR->APP  asks you to change it on the car and watches the app see the change; you put it back.
     Passing 1 and 2 marks the field READ_OK, which makes it visible in the app.
  3. APP->CAR  makes the app itself write the values (that one field, through the app's loader) and you confirm each on the car's screen.
     Passing marks the field VALIDATED; a failure hides it again. The original value is put back each time, and the whole setting is compared
     with how it was: if the field didn't come back, or anything else changed, you are told what to put right on the car before going on. After
     a driver-assistance setting you are also asked whether the car's screen shows it as before: the app cannot read every mode apart.
A field the car decides for itself at the moment (the fan on Auto) is held, unmarked, until you change that on the car. The seat's memory
recall has nothing to read, so it goes straight to step 3.
The car's screen is the judge. Exact values (switches, choices, numbers you can read) are tried at every option / min, middle, max. Values that cannot be
told apart exactly (seat angle, colour index) are recorded as "sampled", with a tolerance.

--screen: for plain switch fields (tools/validation/screen-map-*.json) the Mac reads BYD's own Settings over adb instead of asking you, taps the switch for the car-side
change and puts it back, and checks the screen after each app write. If the screen cannot be read, or shows something else, you are asked as usual.

Every field also carries the status of its Wire values (the numbers the app sends and reads, profiles/Wire.java): PROVEN, SEEN (seen on a screen, not on a car) or ASSUMED (never seen on a screen or a car). The tool shows it with the field, warns when you are about to test assumed numbers,
and `--wire` lists the fields still to test, assumed ones first.

usage:  validate-car.py [--serial 192.168.1.50:5555] [--log FILE]
        validate-car.py --simulate --only adas.lane.mode,cabin.hud   (a rehearsal: the tool plays the car's side)
Needs the DEBUG build of Driver Profiles installed (its debug commands do the work) and `adb` to the car.
"""
import argparse, json, os, subprocess, sys, time

PKG = "com.chrisfriday.driverprofiles"
args = None
log_file = None


def adb(*a, timeout=30):
    cmd = ["adb"] + (["-s", args.serial] if args.serial else []) + list(a)
    try:
        return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout).stdout
    except subprocess.TimeoutExpired:
        return ""


def ev(cmd, **kw):
    """Send a validate command to the app and read its answer."""
    adb("shell", "run-as %s rm -f files/validate-out.json" % PKG)
    extra = " ".join("--es %s '%s'" % (k, str(v).replace("'", "")) for k, v in kw.items())
    adb("shell", "am broadcast -n %s/.FakeReceiver -a %s.FAKE --es event validate --es value %s %s" % (PKG, PKG, cmd, extra))
    for _ in range(40):
        out = adb("shell", "run-as %s cat files/validate-out.json" % PKG)
        if out.strip().startswith("{"):
            try:
                return json.loads(out)
            except ValueError:
                pass
        time.sleep(0.5)
    return {"ok": False, "error": "no answer from the app (is the debug build installed and the app started?)"}


def log(**kw):
    kw["time"] = time.strftime("%Y-%m-%d %H:%M:%S")
    if args is not None and args.simulate:
        kw["simulated"] = True   # a rehearsal: apply-validation.py never counts it
    if log_file:
        log_file.write(json.dumps(kw) + "\n")
        log_file.flush()


def ask(prompt, choices="yn", default=None, sim=None):
    """A question for the owner. In --simulate it answers itself (sim, else the default, else the first choice)."""
    if args.simulate:
        a = sim if sim is not None else (default or choices[0])
        print("%s [%s] -> %s (simulated)" % (prompt, choices, a))
        return a
    while True:
        a = input("%s [%s] " % (prompt, "/".join(choices))).strip().lower() or (default or "")
        if a in list(choices) or not choices:
            return a


# ---- the Mac reading BYD's own Settings instead of the owner (--screen) ------------------------------------------------------
screen = None          # byd_screen module once --screen works
screen_map = {}        # "setting.field" -> [page, row label] for plain switch rows


def setup_screen():
    """Turn --screen on when the car's screen can be read. Anything that does not work leaves the owner to answer, as before."""
    global screen, screen_map
    here = os.path.dirname(os.path.abspath(__file__))
    sys.path.insert(0, here)
    try:
        import byd_screen
    except Exception as e:   # noqa: BLE001
        print("--screen: cannot load the screen reader (%s): you will be asked as usual." % e); return
    byd_screen.SER = args.serial
    path = args.screen_map or os.path.join(here, "screen-map-sealion7-premium-au.json")
    try:
        screen_map = {k: v for k, v in json.load(open(path)).items() if not k.startswith("_")}
    except (OSError, ValueError) as e:
        print("--screen: cannot read %s (%s): you will be asked as usual." % (path, e)); return
    if not byd_screen.readable():
        print("--screen: the car's screen cannot be read (BYD Settings not showing, or uiautomator is blocked): you will be asked as usual."); return
    screen = byd_screen
    print("--screen: the Mac will read BYD's Settings for %d switch fields; everything else is asked as usual." % len(screen_map))


def screen_switch(tag, retries=1):
    """What BYD's page shows for this field's switch: True, False, or None (not mapped, not found, or --screen off)."""
    if screen is None or tag not in screen_map:
        return None
    page, row = screen_map[tag]
    got = None
    for i in range(retries):
        got = screen.read_row(page, row)
        if got and got[0] == "switch":
            log(event="screen_read", field=tag, page=page, row=row, shows=got[1])
            return got[1]
        time.sleep(1.5)
    log(event="screen_read", field=tag, page=page, row=row, shows=None)
    return None


def screen_agrees(tag, want, what):
    """True when the Mac read the car's screen and it shows `want`. A screen that shows something else, or cannot be read, is False: the owner decides."""
    got = screen_switch(tag)
    if got is None:
        return False
    if got == bool(want):
        print("    (read from the car's screen by the Mac: %s)" % what)
        return True
    print("    The Mac read the car's screen and it shows the switch %s, not %s: check it by eye." % ("on" if got else "off", "on" if want else "off"))
    return False


def screen_tap(tag):
    """Tap the field's switch on the car's screen. True when it was tapped."""
    if screen is None or tag not in screen_map or args.simulate:
        return False
    ok = screen.tap_switch(*screen_map[tag])
    log(event="screen_tap", field=tag, ok=ok)
    return ok


def label_of(f, v):
    if f["kind"] == "RANGE":
        return "%s" % v
    return str(v)


def wait_for(sk, fk, pred, seconds=45):
    """Poll the app's raw read until pred(value) holds."""
    end = time.time() + seconds
    last = None
    while time.time() < end:
        r = ev("read", setting=sk)
        last = r
        if r.get("ok") and isinstance(r.get("value"), dict) and fk in r["value"] and pred(r["value"][fk]):
            return r["value"][fk]
        time.sleep(1)
    return None


def other_value(f, cur):
    if f["kind"] == "SWITCH":
        return not cur
    if f["kind"] == "CHOICE":
        for c in f["choices"]:
            if c != cur:
                return c
    lo, hi = f["min"], f["max"]
    return lo if cur != lo else hi


def points(f, s=None):
    """The values the app write test tries: every option, or low / middle / high of a range. The driver-assistance settings can only be switched off
    (and put back), so only "off" is tried for them."""
    if s and s.get("offOnly"):
        return [False] if f["kind"] == "SWITCH" else ["off"] if f["kind"] == "CHOICE" and "off" in f["choices"] else []
    if f["kind"] == "SWITCH":
        return [True, False]
    if f["kind"] == "CHOICE":
        return list(f["choices"])
    lo, hi = f["min"], f["max"]
    return sorted({lo, (lo + hi) // 2, hi})


def to_arg(v):
    return str(v).lower() if isinstance(v, bool) else str(v)


def close_enough(got, want, tol):
    if isinstance(want, (int, float)) and not isinstance(want, bool) and isinstance(got, (int, float)):
        return abs(got - want) <= tol
    return got == want


def mark(s, f, status, how="exact", tol=0, note=""):
    r = ev("mark", setting=s["key"], field=f["key"], status=status, how=how, tol=tol, note=note)
    log(event="mark", setting=s["key"], field=f["key"], status=status, how=how, tolerance=tol, note=note)
    return r


WIRE_ORDER = {"ASSUMED": 0, "SEEN": 1, "PROVEN": 2, "NONE": 3}
WIRE_MARK = {"ASSUMED": "?", "SEEN": "e", "PROVEN": "p", "NONE": " "}


def wire_note(f):
    """What the app's Wire values for this field rest on, for the owner to read before judging the car's screen."""
    w = f.get("wire", "NONE")
    if w == "NONE":
        return ""
    return "wire values %s: %s" % (w, f.get("wireSource", ""))


shown_gates = set()


def show_gates(s):
    """The Fitment gates the app asks about this setting, once per setting: the answer decides whether the setting is shown at all on this car."""
    if s["key"] in shown_gates or not s.get("gates"):
        return
    shown_gates.add(s["key"])
    print("    gates the app asks the car for %s:" % s["key"])
    for g in s["gates"]:
        print("      %-8s %s  (%s)" % (g["status"], g["id"], g["kind"].lower()))


def show_gate_list(settings):
    """Every gate, least trusted first, with the settings that ask it."""
    rows = {}
    for s in settings:
        for g in s.get("gates", []):
            rows.setdefault(g["id"], (g, []))[1].append(s["key"])
    ordered = sorted(rows.values(), key=lambda r: (WIRE_ORDER.get(r[0]["status"], 3), r[0]["id"]))
    print("\nFitment gates (the car's answer decides whether a setting is shown; a field passing here proves the gate passed on this car, not that its test is right for a car without the feature, so edit a gate's status by hand):")
    for g, keys in ordered:
        print("%-9s %-66s %-8s %s" % (g["status"], g["id"], g["kind"].lower(), ", ".join(keys)))
    print("\n%d gates, %d not yet PROVEN." % (len(ordered), sum(1 for g, _ in ordered if g["status"] != "PROVEN")))


def show_wire(settings):
    """Every field with Wire values, the least trusted first, then what has been checked on this car."""
    rows = [(WIRE_ORDER.get(f.get("wire", "NONE"), 3), s["key"] + "." + f["key"], f) for s in settings for f in s["fields"] if f.get("wire", "NONE") != "NONE"]
    rows.sort(key=lambda r: (r[0], r[1]))
    print()
    for _, tag, f in rows:
        print("%-9s %-36s %-10s %s" % (f["wire"], tag, f["state"], f.get("wireSource", "")))
    open_n = sum(1 for _, _, f in rows if f["wire"] != "PROVEN" and f["state"] != "VALIDATED")
    print("\n%d fields with Wire values; %d are neither PROVEN in the code nor VALIDATED on this car." % (len(rows), open_n))
    show_gate_list(settings)


def confirm_done(prompt):
    """Nothing goes on until the owner says the car is right again."""
    while ask("    " + prompt, "yn", sim="y") != "y":
        pass


def begin(s, f):
    """Have the app remember the whole setting. False (and the reason on screen) when the field cannot be tested now."""
    r = ev("begin", setting=s["key"], field=f["key"])
    log(event="begin", setting=s["key"], field=f["key"], answer=r)
    if not r.get("ok"):
        print("    the app could not start the test: %s" % r.get("error"))
        return False
    if r.get("held"):
        print("    held, nothing marked: %s. Run this field again after that." % r["held"])
        return False
    return True


def put_back(s, f, orig, tol):
    """Send the original back, compare the whole setting with how it was, and have the owner put right whatever differs.
    Returns (None, note) when the tested field is as it was, else (why not, note). A field that did not come back is marked FAILED here."""
    sk, fk = s["key"], f["key"]
    r = ev("restore", setting=sk, field=fk)
    log(event="restore", setting=sk, field=fk, answer=r)
    c = ev("check", setting=sk, field=fk, tol=tol)
    # some settings are applied by the app's background service a few seconds later: give it up to 30 s to come back
    end = time.time() + 30
    while c.get("ok") and not c.get("back") and time.time() < end:
        time.sleep(1)
        c = ev("check", setting=sk, field=fk, tol=tol)
    log(event="check", setting=sk, field=fk, answer=c)
    fix = "Set %s to %s on the car now." % (fk, label_of(f, orig)) if orig is not None else None
    if not r.get("ok") or not c.get("ok"):
        lost = "the app could not put it back or check it: %s" % (r.get("error") or c.get("error"))
    elif not c.get("back"):
        lost = "%s was %s before the test and the car now reads %s" % (fk, c.get("was"), c.get("is"))
    else:
        lost = None
    # the app reads some of the car's modes alike (lane assist: prevention only and both), so after an Alert the car's screen has the last word
    if not lost and s.get("offOnly"):
        a = "y" if f["kind"] == "SWITCH" and "restore" not in (args.sim_wrong or "").split(",") \
            and screen_agrees("%s.%s" % (sk, fk), orig, "the switch is %s, as before the test" % ("on" if orig else "off")) \
            else ask("    Does the car's screen show %s exactly as it was before the test?" % sk, "yn", sim="n" if "restore" in (args.sim_wrong or "").split(",") else "y")
        log(event="restore_screen", setting=sk, field=fk, answer=a)
        if a != "y":
            lost = "the car's screen does not show it as it was before the test (the app reads %s)" % c.get("is")
            fix = "Set %s on the car back to how it was before the test." % sk
    if lost:
        print("    NOT PUT BACK: %s" % lost)
        if fix:
            print("    " + fix)
        mark(s, f, "FAILED", note="restore: " + lost)
        confirm_done("Have you put it right on the car?")
    elif orig is not None:
        print("    put back: %s = %s again" % (fk, label_of(f, orig)))
    changed = c.get("changed") or {}
    note = ""
    if changed:
        note = "also changed: " + ", ".join("%s %s -> %s" % (k, v[0], v[1]) for k, v in sorted(changed.items()))
        print("    Other parts of %s changed during the test:" % sk)
        for k, v in sorted(changed.items()):
            print("      %-18s was %s, now %s" % (k, v[0], v[1]))
        confirm_done("Put these back on the car. Done?")
    return lost, note


def restore_on_car(s, f, orig, tol, tapped_by_mac=False):
    """After the owner was asked to change something on the car: have it put back, wait for their word, and see that the app reads it so.
    False when the app does not read the original again."""
    sk, fk = s["key"], f["key"]
    if args.simulate:
        ev("write", setting=sk, field=fk, to=to_arg(orig))
    elif tapped_by_mac and screen_tap("%s.%s" % (sk, fk)):
        print("    The Mac tapped the switch back.")
        if wait_for(sk, fk, lambda v: close_enough(v, orig, tol), 20) is not None:
            return True   # the app reads it as it was: nothing to ask
        print("    The app does not read it as it was yet.")
    else:
        print("    Put it back to %s on the car, exactly as it showed before." % label_of(f, orig))
    confirm_done("Is it back to how it was on the car?")
    if wait_for(sk, fk, lambda v: close_enough(v, orig, tol), 45) is not None:
        return True
    now = (ev("read", setting=sk).get("value") or {}).get(fk)
    print("    NOT PUT BACK, as far as the app can see. %s was %s and the app now reads %s." % (fk, label_of(f, orig), label_of(f, now) if now is not None else "nothing"))
    log(event="restore_on_car_not_seen", setting=sk, field=fk, was=orig, now=now)
    confirm_done("Set %s to %s on the car. Done?" % (fk, label_of(f, orig)))
    return False


def validate_recall(s, f):
    """A write-only field: the app asks the car to go to its own memory position, and only the car can say whether it did."""
    sk, fk = s["key"], f["key"]
    r = ev("read", setting=sk)
    log(event="read", setting=sk, field=fk, answer=r)
    offered = r.get("ok") and r.get("supported") and (r.get("fields") == "all" or fk in (r.get("fields") or []))
    if not offered:
        print("    the app does not offer this: %s" % (r.get("error") or "the car has no seat memory, or the setting is not on this car"))
        if ask("    Mark as not on this car?", "yn", sim="y") == "y":
            mark(s, f, "NOT_ON_CAR", note="not offered")
        return
    print("    the car reports nothing to read for this, so only the app's own write is tested. It MOVES the seat.")
    if not begin(s, f):
        return
    mark(s, f, "READ_OK", how="write only", note="write-only: recall under test")   # the app writes only fields that have been let through
    problems, finished, note = [], False, ""
    try:
        for p in [c for c in f["choices"] if c != f["def"]]:
            if ask("    Move the seat well away from the car's %s. Ready for the app to recall it?" % p, "yn", sim="y") != "y":
                problems.append("%s not tried" % p)
                continue
            res = ev("apply", setting=sk, field=fk, to=to_arg(p))
            log(event="apply", setting=sk, field=fk, wrote=p, result=res)
            if res.get("held") or not res.get("applied") or res.get("failure") or res.get("mismatch"):
                problems.append("%s: %s" % (p, res.get("held") or res.get("failure") or res.get("mismatch") or res.get("error") or "not applied"))
                print("    %s" % problems[-1])
                continue
            if ask("    Did the seat go to the car's %s?" % p, "yn", sim="y") != "y":
                problems.append("recalled %s, the seat did not go there" % p)
        finished = True
    finally:
        if not finished:
            mark(s, f, "FAILED", note="recall test not finished")
        lost, note = put_back(s, f, None, 0)
    if lost:
        return   # already marked FAILED
    if problems:
        print("    FAILED: %s" % "; ".join(problems))
        mark(s, f, "FAILED", how="write only", note="write: " + "; ".join(problems))
    else:
        print("    VALIDATED (write only)")
        mark(s, f, "VALIDATED", how="write only", note="; ".join(x for x in ("recalled both positions", note) if x))
        log_wire(s, f)


def log_wire(s, f):
    if f.get("wire") in ("ASSUMED", "SEEN"):
        print("    Its Wire values are marked %s in the code; this car has now confirmed them. apply-validation.py will mark %s.%s PROVEN after the session." % (f["wire"], s["key"], f["key"]))
        log(event="wire_confirmed", setting=s["key"], field=f["key"], was=f["wire"])


def marker_path():
    log = getattr(args, "log", None)
    return log + ".open" if log else None


def open_marker(tag, orig):
    """Written when a field is about to be changed, removed when its test is over (also after an error or Ctrl-C). One still there at the next
    start means the last session ended mid-test: that field may be left changed."""
    if not marker_path():
        return
    try:
        with open(marker_path(), "w") as m:
            json.dump({"field": tag, "was": orig, "time": time.strftime("%Y-%m-%d %H:%M:%S")}, m)
    except OSError:
        pass


def close_marker():
    if not marker_path():
        return
    try:
        os.remove(marker_path())
    except OSError:
        pass


def field_name(tag):
    """(name, where on the car) from field-names.tsv, or None."""
    try:
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "field-names.tsv")) as names:
            for line in names:
                part = line.rstrip("\n").split("\t")
                if len(part) == 3 and part[0] == tag:
                    return part[1], part[2]
    except OSError:
        pass
    return None


def last_status(log):
    """{"setting.field": status} of each field's last real mark since the last reset (rehearsal marks left out)."""
    got = {}
    try:
        with open(log) as lines:
            for line in lines:
                try:
                    d = json.loads(line)
                except ValueError:
                    continue
                if d.get("simulated"):
                    continue
                if d.get("event") == "reset":
                    got = {}
                elif d.get("event") == "mark":
                    got["%s.%s" % (d.get("setting"), d.get("field"))] = d.get("status")
    except OSError:
        pass
    return got


DONE = ("VALIDATED", "NOT_ON_CAR")


def validate_field(s, f):
    try:
        _validate_field(s, f)
    finally:
        close_marker()


def _validate_field(s, f):
    sk, fk = s["key"], f["key"]
    tag = "%s.%s" % (sk, fk)
    print("\n--- %s  (%s)" % (tag, f["kind"].lower()))
    if field_name(tag):
        print("    %s   [%s]" % field_name(tag))
    if f.get("follows"):
        print("    the app's own choice, not a call on the car: nothing to check here. It is shown whenever '%s' is." % f["follows"])
        return
    show_gates(s)
    if wire_note(f):
        print("    " + wire_note(f))
    if f.get("wire") == "ASSUMED":
        print("    These numbers have never been seen on a car. If a screen check below shows the opposite of what was sent, say so: that is the answer this test is for.")
    if s.get("movement") and not args.allow_movement:
        print("    movement setting: skipped until the Car probe has been read (use --allow-movement once it has).")
        return
    if s.get("movement") and ev("status").get("movement") is False:
        print("    the app does not offer this while its movement switch is off. On the car, switch on Settings > Let profiles move the seat and mirrors,")
        print("    then run this field again. Nothing is marked.")
        log(event="held", setting=sk, field=fk, why="movement switch off")
        return
    if s.get("group") in ("DRIVING", "ADAS") or s.get("safety"):
        if ask("    This setting changes how the car drives or its safety systems. Is the car parked, with the handbrake on?", "yn", sim="y") != "y":
            print("    skipped."); return

    if f.get("writeOnly"):
        validate_recall(s, f); return

    # 1. READ
    r = ev("read", setting=sk)
    for _ in range(8):   # a just-started service needs a few seconds before its first reading
        if r.get("ok") and r.get("supported"):
            break
        time.sleep(2)
        ev("service")
        r = ev("read", setting=sk)
    log(event="read", setting=sk, field=fk, answer=r)
    if not r.get("ok") or not r.get("supported"):
        print("    the app cannot read this setting: %s" % (r.get("error") or "the car does not have it, or the call is missing"))
        if ask("    Mark as not on this car?", "yn", sim="y") == "y":
            mark(s, f, "NOT_ON_CAR", note=str(r.get("error") or "unsupported"))
        return
    if r.get("readError"):
        print("    the car answered something the app does not understand: %s" % r["readError"])
        mark(s, f, "FAILED", note="read: " + r["readError"]); return
    val = r["value"]
    if fk not in val:
        print("    this car has no '%s' part of the setting (it reads %s)." % (fk, sorted(val)))
        mark(s, f, "NOT_ON_CAR", note="the car does not report this part"); return
    orig = val[fk]
    print("    the app reads: %s = %s" % (fk, label_of(f, orig)))
    wrong = args.sim_wrong and tag in args.sim_wrong.split(",")
    if f["kind"] == "SWITCH" and not wrong and screen_agrees(tag, orig, "the switch is %s, as the app reads" % ("on" if orig else "off")):
        a = "y"
    else:
        a = ask("    Does the car's own screen show this?", "ynsx", sim="n" if wrong else "y")
    if a == "s":
        return
    if a == "x":
        mark(s, f, "NOT_ON_CAR", note="not on the car's screen"); return
    if a == "n":
        seen = "(simulated)" if args.simulate else input("    What does the car show? ")
        log(event="read_mismatch", setting=sk, field=fk, app=orig, car_shows=seen, raw=val)
        mark(s, f, "FAILED", note="read: app says %s, car shows %s" % (orig, seen)); return
    if s.get("offOnly") and orig in points(f, s):
        print("    the app can only switch this off, and it is off already, so writing it would prove nothing. Set it to something else on the car,")
        print("    then run this field again. Nothing is marked.")
        log(event="held", setting=sk, field=fk, why="already %s" % orig)
        return
    open_marker(tag, orig)
    if not begin(s, f):   # remembers the setting as it is now; a field the car decides itself at the moment stops here, unmarked
        return

    how, tol = "exact", 0
    if f["kind"] == "RANGE":
        readable = ask("    Can you read an exact number for this on the car's screen?", "yn", sim="y")
        if readable != "y":
            how = "sampled"
            tol = 3 if args.simulate else int(ask("    Tolerance for a match, in this setting's own units", "", default=str(max(s.get("tolerance") or 0, 2))) or 2)

    # 2. CAR -> APP
    target = other_value(f, orig)
    problem = None
    tapped_by_mac = False
    try:
        if args.simulate:
            ev("write", setting=sk, field=fk, to=to_arg(target))
        else:
            if f["kind"] == "SWITCH" and screen_tap(tag):
                print("    The Mac tapped the switch on the car's screen for you.")
                tapped_by_mac = True
            else:
                print("    Now change it on the car's own screen to anything different (e.g. %s)." % label_of(f, target))
        seen = wait_for(sk, fk, lambda v: v != orig, 45)
        if seen is None:
            print("    the app did not see the change.")
            log(event="change_not_seen", setting=sk, field=fk, was=orig)
            problem = "a change made on the car was not seen"
        else:
            print("    the app saw: %s" % label_of(f, seen))
            if not (f["kind"] == "SWITCH" and screen_agrees(tag, seen, "the switch is %s, as the app saw" % ("on" if seen else "off"))) \
                    and ask("    Is that what the car now shows?", "yn", sim="y") != "y":
                log(event="change_mismatch", setting=sk, field=fk, app=seen)
                problem = "change seen as %s but the car shows something else" % seen
    finally:   # a change was asked for, so it is asked back, also after a failure, an error or Ctrl-C
        restored = restore_on_car(s, f, orig, tol, tapped_by_mac)
    if not restored:
        problem = "; ".join(x for x in (problem, "the app did not see it put back") if x)
    if problem:
        mark(s, f, "FAILED", note=problem); return
    mark(s, f, "READ_OK", how=how, tol=tol, note="read and car change seen")
    print("    -> READ_OK: the field is now visible in the app. Next: the app's own write.")

    # 3. APP -> CAR
    if s.get("offOnly"):
        print("    Note exactly how the car's screen shows this setting now: you'll be asked to compare it after the test.")
    problems = []
    tested = []
    held, lost, note, sent = None, None, "", False
    try:
        for p in points(f, s):
            if close_enough(orig, p, tol) and f["kind"] != "SWITCH" and p == orig:
                tested.append(p); continue
            had_sent, sent = sent, True   # from here on there is something to put back, even if this is interrupted
            res = ev("apply", setting=sk, field=fk, to=to_arg(p))
            if res.get("held"):
                held, sent = res["held"], had_sent
                log(event="held", setting=sk, field=fk, wrote=p, why=held)
                break
            back = (res.get("back") or {}).get(fk)
            if res.get("applied") and not close_enough(back, p, tol):
                # some settings are applied by the app's background service a few seconds later: keep reading until it lands (or 30 s)
                late = wait_for(sk, fk, lambda v: close_enough(v, p, tol), 30)
                if late is not None:
                    back = late
            mismatch = res.get("mismatch")
            if res.get("applied") and mismatch and mismatch.startswith(fk + ":") and ";" not in mismatch and close_enough(back, p, tol):
                # the app checked before the car had caught up (seen on the real car): it passes only if a later read still holds the value
                time.sleep(2)
                if wait_for(sk, fk, lambda v: close_enough(v, p, tol), 10) is not None:
                    print("    (the app's own check was early: %s; a later read has the written value)" % mismatch)
                    log(event="late_confirm", setting=sk, field=fk, wrote=p, mismatch=mismatch)
                    mismatch = None
            ok = res.get("applied") and not res.get("failure") and not mismatch and close_enough(back, p, tol)
            print("    the app wrote %s; it reads back %s%s" % (label_of(f, p), label_of(f, back), "" if ok else "  <- not as written"))
            log(event="apply", setting=sk, field=fk, wrote=p, back=back, result=res)
            if not ok:
                problems.append("wrote %s, read back %s%s" % (p, back, (" (%s)" % (res.get("mismatch") or res.get("failure"))) if res.get("mismatch") or res.get("failure") else ""))
                continue
            a = "y" if f["kind"] == "SWITCH" and screen_agrees("%s.%s" % (sk, fk), p, "the switch is %s, as the app wrote" % ("on" if p else "off")) \
                else ask("    Does the car's screen show %s?" % label_of(f, p), "yn", sim="y")
            if a != "y":
                problems.append("wrote %s, the car does not show it" % p)
            else:
                tested.append(p)
    finally:   # also on an error or Ctrl-C
        if sent:
            lost, note = put_back(s, f, orig, tol)
    if lost:
        return   # already marked FAILED
    if problems:
        if f.get("wire") == "ASSUMED" and f["kind"] == "SWITCH":
            print("    (a switch with assumed numbers that fails on every value is probably inverted: see Wire.ON / Wire.OFF)")
        print("    FAILED: %s" % "; ".join(problems))
        mark(s, f, "FAILED", how=how, tol=tol, note="; ".join(x for x in ("write: " + "; ".join(problems), note) if x))
    elif held:
        print("    held, left as READ_OK: %s. Run this field again after that." % held)
    elif not sent:
        print("    nothing was written, so this stays READ_OK. Set %s to something else on the car and run this field again." % fk)
        log(event="nothing_written", setting=sk, field=fk, was=orig)
    else:
        print("    VALIDATED (%s%s) at %s" % (how, ", within %s" % tol if how == "sampled" else "", tested))
        mark(s, f, "VALIDATED", how=how, tol=tol, note="; ".join(x for x in ("tried %s" % tested, note) if x))
        log_wire(s, f)


def audit_screen(bykey):
    """Every mapped switch, read from the app and from BYD's page: where they differ, either the mapping or the app is wrong. Changes nothing."""
    if screen is None:
        print("the car's screen cannot be read: nothing to audit."); return
    by_page = {}
    for tag, (page, row) in screen_map.items():
        by_page.setdefault(page, []).append((tag, row))
    same = differ = unread = 0
    for page, items in by_page.items():
        seen_now = screen.read_page(page)   # the whole page in one pass
        for tag, row in items:
            sk, fk = tag.rsplit(".", 1)
            if sk not in bykey:
                print("  not in the app: %s" % tag); continue
            r = ev("read", setting=sk)
            app = (r.get("value") or {}).get(fk) if r.get("ok") and r.get("supported") else None
            got = (seen_now or {}).get(row.lower().strip())
            shows = got[1] if got and got[0] == "switch" else None
            if shows is None or app is None:
                unread += 1
                print("  ?   %-36s app %s, screen %s   (%s > %s)" % (tag, app, "not read" if shows is None else shows, page, row))
            elif bool(app) == shows:
                same += 1
                print("  ok  %-36s %s" % (tag, "on" if shows else "off"))
            else:
                differ += 1
                print("  DIFFERENT %-30s app %s, screen %s   (%s > %s)" % (tag, "on" if app else "off", "on" if shows else "off", page, row))
            log(event="screen_audit", field=tag, app=app, screen=shows)
    print("\n%d the same, %d different, %d not read." % (same, differ, unread))


def show_list(settings, only_open):
    print()
    for i, s in enumerate(settings, 1):
        st = "".join({"VALIDATED": "V", "READ_OK": "r", "FAILED": "x", "NOT_ON_CAR": "-"}.get(f["state"], ".") for f in s["fields"])
        wm = "".join(WIRE_MARK.get(f.get("wire", "NONE"), " ") for f in s["fields"])
        if only_open and all(f["state"] == "VALIDATED" for f in s["fields"]):
            continue
        print("%3d. %-26s %-32s %-8s %-8s %-8s%s" % (i, s["key"], str(s.get("label", ""))[:32], s["group"].lower(), st, wm, "  (the backend has it)" if s["backend"] else ""))
    print("     V validated  r read ok, write untested  x failed  - not on car  . not checked        (second column: ? wire values assumed  e seen on a screen  p proven)")


def main():
    global args, log_file
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--serial", help="adb device, e.g. 192.168.1.50:5555 (default: the only one connected)")
    ap.add_argument("--log", default="validation-log.jsonl")
    ap.add_argument("--simulate", action="store_true", help="rehearsal: the tool plays the car's side and answers the questions")
    ap.add_argument("--only", help="comma separated setting[.field] to run without the menu")
    ap.add_argument("--skip-done", action="store_true", help="with --only: leave out fields whose last result is VALIDATED or NOT_ON_CAR; failed and untested ones run")
    ap.add_argument("--todo", help="comma separated setting.field: print the ones still to do, failed ones first, then exit (reads the log only)")
    ap.add_argument("--sim-wrong", help="with --simulate: setting.field whose first screen check answers 'no', or 'restore' for the screen check after an Alert is put back (to rehearse a failure)")
    ap.add_argument("--allow-movement", action="store_true", help="only after the Car probe has been read at the car")
    ap.add_argument("--wire", action="store_true", help="list every field's Wire values with their status and source, least trusted first, and what this car has validated; then exit")
    ap.add_argument("--screen", action="store_true", help="the Mac reads BYD's own Settings for plain switch fields (and taps them) instead of asking you; anything it cannot read is asked as usual")
    ap.add_argument("--screen-map", help="the file saying where each switch is on BYD's pages (default tools/validation/screen-map-sealion7-premium-au.json)")
    ap.add_argument("--screen-audit", action="store_true", help="read every mapped switch from the car's screen and from the app, print the ones that differ, then exit (changes nothing)")
    ap.add_argument("--reset", action="store_true", help="forget every validation mark first")
    args = ap.parse_args()
    if args.todo is not None:
        status = last_status(args.log)
        left = [t for t in args.todo.split(",") if t and status.get(t) not in DONE]
        for t in sorted(left, key=lambda t: status.get(t) != "FAILED"):
            print(t)
        return
    log_file = open(args.log, "a")
    if marker_path() and os.path.exists(marker_path()):
        try:
            m = json.load(open(marker_path()))
            print("WARNING: the last session ended in the middle of testing %s (%s). It was %s before that test: look at it on the car and put it right.\n" %
                  (m.get("field"), m.get("time"), m.get("was")))
        except (OSError, ValueError):
            print("WARNING: the last session ended in the middle of a test (%s): check the field it was testing.\n" % marker_path())
        close_marker()

    print("Switching the app to the real backend and turning the validated-only gate on ...")
    adb("shell", "am broadcast -n %s/.FakeReceiver -a %s.FAKE --es event backend --es value real" % (PKG, PKG))
    time.sleep(4)
    r = ev("gate", to="on")
    if not r.get("ok"):
        print("cannot reach the app:", r.get("error")); sys.exit(2)
    if args.reset:
        if ev("clear").get("ok"):
            log(event="reset")   # apply-validation.py forgets the marks before this too
    ev("service")   # the driver-assistance readings come from the app's background service
    lst = ev("list")
    for _ in range(20):   # the car connection comes up a few seconds after the app restarts
        if lst.get("ok") and any(x["backend"] for x in lst["settings"]):
            break
        time.sleep(2)
        lst = ev("list")
    if not lst.get("ok"):
        print("cannot list settings:", lst.get("error")); sys.exit(2)
    settings = lst["settings"]
    bykey = {s["key"]: s for s in settings}

    if args.wire:
        show_wire(settings)
        return

    if args.screen or args.screen_audit:
        setup_screen()
    if args.screen_audit:
        audit_screen(bykey)
        return

    if args.only:
        for item in args.only.split(","):
            parts = item.split(".")
            sk, fk = (".".join(parts[:2]), parts[2] if len(parts) > 2 else None)
            if sk not in bykey:
                print("no such setting", sk); sys.exit(2)
            for f in bykey[sk]["fields"]:
                if fk is None or f["key"] == fk:
                    if args.skip_done and last_status(args.log).get("%s.%s" % (sk, f["key"])) in DONE:
                        print("%s.%s: already done, skipped" % (sk, f["key"])); continue
                    validate_field(bykey[sk], f)
        return

    only_open = False
    while True:
        show_list(settings, only_open)
        c = input("\nPick a number or key, u = hide the validated ones, q = quit: ").strip()
        if c == "q":
            break
        if c == "u":
            only_open = not only_open; continue
        s = None
        if c.isdigit() and 1 <= int(c) <= len(settings):
            s = settings[int(c) - 1]
        elif c in bykey:
            s = bykey[c]
        if not s:
            continue
        print("\n%s (%s): fields %s" % (s["key"], s["label"], ", ".join(f["key"] for f in s["fields"])))
        for f in s["fields"]:
            if f.get("follows") or ask("Check '%s' now?" % f["key"], "yn", default="y") == "y":
                validate_field(s, f)
        settings = ev("list")["settings"]; bykey = {x["key"]: x for x in settings}


if __name__ == "__main__":
    main()
