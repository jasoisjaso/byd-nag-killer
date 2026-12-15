#!/usr/bin/env python3
"""Write down every setting the app can read on the car, and later say what changed and put it back.

  car-snapshot.py take BASELINE.json [--screen]    the app's reading of every setting (and, with --screen, every mapped switch on BYD's own pages)
  car-snapshot.py diff BASELINE.json [--restore]   read everything again and print "was X, now Y"; --restore asks, then writes the app-readable ones back

Validation puts each field back as it goes; this is the net under that: a test cut short, a setting the owner changed by hand, anything the tool did not
foresee. Seat, mirror and sunshade positions and the climate's own state move by themselves or move the car: they are listed but never written back.
usage as validate-car.py:  --serial 192.168.1.50:5555
"""
import argparse, importlib.util, json, os, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
# Readings that change on their own or by driving; never written back.
VOLATILE = ("cabin.climate.", "audio.volume.", "audio.navvolume.", "cabin.screenbrightness.")
MOVES = ("body.seat.", "body.mirrors.", "body.sunshade.")


def load_validate():
    spec = importlib.util.spec_from_file_location("validate_car", os.path.join(HERE, "validate-car.py"))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


def flatten(readings):
    """{"setting": {"supported": bool, "value": {field: v}}} -> {"setting.field": v}"""
    out = {}
    for sk, r in readings.items():
        for fk, v in ((r or {}).get("value") or {}).items():
            out["%s.%s" % (sk, fk)] = v
    return out


def diff(before, after, tol=0):
    """Lines "tag: was X, now Y" for every tag in either that differs, sorted. Numbers within tol are the same."""
    lines = []
    for tag in sorted(set(before) | set(after)):
        a, b = before.get(tag, "(not read)"), after.get(tag, "(not read)")
        same = a == b or (isinstance(a, (int, float)) and isinstance(b, (int, float)) and not isinstance(a, bool) and not isinstance(b, bool) and abs(a - b) <= tol)
        if not same:
            lines.append((tag, a, b))
    return lines


def kind_of(tag):
    if tag.startswith(MOVES):
        return "moves"
    if tag.startswith(VOLATILE):
        return "volatile"
    return "restorable"


def connect(vc, serial):
    class A:
        pass
    a = A()
    a.serial, a.simulate, a.screen, a.screen_map, a.screen_audit = serial, False, True, None, False
    vc.args = a
    vc.adb("shell", "am broadcast -n %s/.FakeReceiver -a %s.FAKE --es event backend --es value real" % (vc.PKG, vc.PKG))
    time.sleep(4)
    if not vc.ev("gate", to="on").get("ok"):
        print("cannot reach the app (is the debug build installed?)"); sys.exit(2)
    vc.ev("service")
    lst = vc.ev("list")
    for _ in range(20):
        if lst.get("ok") and any(x["backend"] for x in lst["settings"]):
            break
        time.sleep(2)
        lst = vc.ev("list")
    if not lst.get("ok"):
        print("cannot list settings:", lst.get("error")); sys.exit(2)
    return lst["settings"]


def read_all(vc, settings):
    out = {}
    for s in settings:
        if not s["backend"]:
            continue
        r = vc.ev("read", setting=s["key"])
        for _ in range(4):   # the driver-assistance readings come from the service's poll, a few seconds after it starts
            if r.get("ok") and r.get("supported") and isinstance(r.get("value"), dict):
                break
            time.sleep(2)
            vc.ev("service")
            r = vc.ev("read", setting=s["key"])
        if r.get("ok") and r.get("supported") and isinstance(r.get("value"), dict):
            out[s["key"]] = {"supported": True, "value": r["value"]}
    return out


def read_screen(vc):
    """{"setting.field": True/False} for every mapped switch the Mac can read on BYD's pages. {} when the screen cannot be read."""
    vc.setup_screen()
    if vc.screen is None:
        return {}
    got = {}
    pages = {}
    for tag, (page, row) in vc.screen_map.items():
        pages.setdefault(page, []).append((tag, row))
    for page, items in pages.items():
        vc.screen.restart()   # a page keeps what it read when it opened
        seen = vc.screen.read_page(page) or {}
        for tag, row in items:
            v = seen.get(row.lower().strip())
            if v and v[0] == "switch":
                got[tag] = v[1]
    return got


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("cmd", choices=["take", "diff"])
    ap.add_argument("file")
    ap.add_argument("--serial")
    ap.add_argument("--screen", action="store_true", help="also read every mapped switch from BYD's own pages (restarts BYD Settings per page)")
    ap.add_argument("--restore", action="store_true", help="with diff: offer to write the app-readable differences back")
    ap.add_argument("--yes", action="store_true", help="with --restore: do not ask")
    a = ap.parse_args()
    vc = load_validate()
    settings = connect(vc, a.serial)
    now = {"app": flatten(read_all(vc, settings)), "screen": read_screen(vc) if a.screen else {}, "time": time.strftime("%Y-%m-%d %H:%M:%S")}
    if a.cmd == "take":
        json.dump(now, open(a.file, "w"), indent=1)
        print("baseline: %d fields from the app, %d switches from the screen -> %s" % (len(now["app"]), len(now["screen"]), a.file))
        return
    base = json.load(open(a.file))
    app_d = diff(base["app"], now["app"])
    scr_d = diff(base.get("screen", {}), now["screen"]) if a.screen else []
    if not app_d and not scr_d:
        print("Nothing differs from the baseline taken %s (%d fields%s)." % (base.get("time", "?"), len(now["app"]), ", %d switches" % len(now["screen"]) if a.screen else ""))
        return
    print("Differences from the baseline taken %s:" % base.get("time", "?"))
    fix = []
    for tag, was, is_ in app_d:
        k = kind_of(tag)
        note = {"moves": "  (a position: put back by hand)", "volatile": "  (changes by itself: ignored)", "restorable": ""}[k]
        print("  %-38s was %s, now %s%s" % (tag, was, is_, note))
        if k == "restorable" and was != "(not read)" and is_ != "(not read)":
            fix.append((tag, was))
    for tag, was, is_ in scr_d:
        print("  screen %-31s was %s, now %s" % (tag, "on" if was is True else "off" if was is False else was, "on" if is_ is True else "off" if is_ is False else is_))
    if a.restore and fix:
        if not a.yes and input("\nWrite %d of these back now? [y/N] " % len(fix)).strip().lower() != "y":
            return
        for tag, was in fix:
            sk, fk = tag.rsplit(".", 1)
            r = vc.ev("write", setting=sk, field=fk, to=vc.to_arg(was))
            print("  %-38s %s" % (tag, "written back" if r.get("wrote") else "FAILED: %s" % (r.get("writeError") or r.get("error"))))
        again = diff(base["app"], flatten(read_all(vc, settings)))
        left = [t for t, _, _ in again if kind_of(t) == "restorable"]
        print("Still different: %s" % (", ".join(left) if left else "nothing that can be written back."))


if __name__ == "__main__":
    main()
