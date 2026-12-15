#!/usr/bin/env python3
"""Tests for the validation session's tools: validate-car.py's per-field flow against a scripted car and owner, and what apply-validation.py counts
from a log. No device, and nothing in the repo is touched. Run by app/test/run.sh."""
import argparse, contextlib, importlib.util, io, json, os, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
fails = 0


def check(ok, what):
    global fails
    print(("PASS " if ok else "FAIL ") + what)
    if not ok:
        fails += 1


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), os.path.join(HERE, name + ".py"))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


class Clock:
    """Stands in for the time module, so a 45 s wait takes no time."""
    now = 0.0

    def time(self):
        return self.now

    def sleep(self, s):
        self.now += s

    def strftime(self, f):
        return "2026-01-01 00:00:00"


class Session:
    """One field's test. `value` is what the app reads; the owner changes it when the tool asks (unless a switch below says otherwise)."""

    def __init__(self, value, field="on", kind="SWITCH", off_only=False, choices=None, sees_change=True, shows_change=True, puts_back=True,
                 interrupt=False):
        self.m = load("validate-car")
        self.value = self.orig = value
        self.sees_change, self.shows_change, self.puts_back, self.interrupt = sees_change, shows_change, puts_back, interrupt
        self.marks, self.questions, self.applied, self.printed = [], [], [], ""
        self.asked_change = False
        self.f = {"key": field, "kind": kind, "state": "NONE", "wire": "NONE"}
        if choices:
            self.f["choices"] = choices
        self.s = {"key": "adas.test", "group": "CABIN", "offOnly": off_only, "fields": [self.f]}
        m = self.m
        m.args = argparse.Namespace(simulate=False, sim_wrong=None, allow_movement=False)
        m.log_file = io.StringIO()
        m.time = Clock()
        m.ev, m.ask = self.ev, self.ask

    def ev(self, cmd, **kw):
        if cmd == "read":
            if self.interrupt and self.asked_change:
                self.interrupt = False
                raise KeyboardInterrupt
            return {"ok": True, "supported": True, "value": {self.f["key"]: self.value}}
        if cmd == "mark":
            self.marks.append((kw["status"], kw.get("note", "")))
        if cmd == "apply":
            to = kw["to"]
            self.value = {"true": True, "false": False}.get(to, to)
            self.applied.append(self.value)
            return {"ok": True, "applied": True, "back": {self.f["key"]: self.value}}
        if cmd == "restore":
            self.value = self.orig
        if cmd == "check":
            return {"ok": True, "back": self.value == self.orig, "was": self.orig, "is": self.value, "changed": {}}
        return {"ok": True}

    def ask(self, prompt, choices="yn", default=None, sim=None):
        self.questions.append(prompt.strip())
        if "own screen show this" in prompt:
            # the change on the car comes right after this answer
            self.asked_change = True
            return "y"
        if "Is that what the car now shows" in prompt:
            return "y" if self.shows_change else "n"
        if "back to how it was on the car" in prompt:
            if self.puts_back:
                self.value = self.orig
            return "y"
        return "y"

    def run(self):
        out = io.StringIO()
        real = self.m.begin

        def begin(s, f):   # the owner makes the change on the car once the tool has started the test
            ok = real(s, f)
            if self.sees_change:
                self.value = self.m.other_value(f, self.orig)
            return ok
        self.m.begin = begin
        with contextlib.redirect_stdout(out):
            self.m.validate_field(self.s, self.f)
        self.printed = out.getvalue()
        return self

    def asked_back(self):
        return any("back to how it was on the car" in q for q in self.questions)

    def statuses(self):
        return [m[0] for m in self.marks]


# a good run
r = Session(True).run()
check(r.statuses() == ["READ_OK", "VALIDATED"] and r.asked_back(), "a good field: put back after the car's change, then READ_OK and VALIDATED: %s" % r.marks)

# issue 30: every way out of the car-to-app step asks for the original back
r = Session(True, sees_change=False).run()
check(r.asked_back() and r.statuses() == ["FAILED"] and "not seen" in r.marks[0][1] and not r.applied,
      "a change the app does not see: the owner is asked to put it back, FAILED: %s" % r.marks)
r = Session(True, shows_change=False).run()
check(r.asked_back() and r.statuses() == ["FAILED"] and r.value is True and not r.applied, "a change seen wrongly: asked back, FAILED: %s" % r.marks)
s = Session(True, interrupt=True)
try:
    s.run()
    raised = False
except KeyboardInterrupt:
    raised = True
check(raised and s.asked_back(), "Ctrl-C while waiting for the change: still asked to put it back")
r = Session(True, puts_back=False).run()
check(r.statuses() == ["FAILED"] and "put back" in r.marks[0][1] and any(q.startswith("Set on to") for q in r.questions) and not r.applied,
      "the original is not read again: said so, asked to set it, FAILED and no write: %s" % r.marks)

# issue 31: nothing is VALIDATED when nothing was sent
r = Session("off", field="mode", kind="CHOICE", off_only=True, choices=["off", "alert", "assist"]).run()
check(r.statuses() == [] and not r.applied and "off already" in r.printed, "lane assist already off: nothing marked, nothing written: %s" % r.marks)
r = Session(False, off_only=True).run()
check(r.statuses() == [] and not r.applied, "a switch the app can only switch off, already off: nothing marked: %s" % r.marks)
r = Session("assist", field="mode", kind="CHOICE", off_only=True, choices=["off", "alert", "assist"]).run()
check(r.statuses() == ["READ_OK", "VALIDATED"] and r.applied == ["off"], "lane assist on: off is written and VALIDATED: %s %s" % (r.marks, r.applied))
r = Session("alert", field="mode", kind="CHOICE", off_only=True, choices=["alert", "assist"]).run()
check(r.statuses() == ["READ_OK"] and not r.applied and "nothing was written" in r.printed, "no value to try: left READ_OK, never VALIDATED: %s" % r.marks)

# issue 32: rehearsals and marks from before a reset do not count
s = Session(True)
s.m.args.simulate = True
s.m.log(event="mark", setting="a.b", field="on", status="VALIDATED")
check(json.loads(s.m.log_file.getvalue())["simulated"] is True, "a rehearsal's log entries are tagged")
s = Session(True)
s.m.log(event="mark", setting="a.b", field="on", status="VALIDATED")
check("simulated" not in json.loads(s.m.log_file.getvalue()), "a session at the car is not tagged")

ap = load("apply-validation")


def marks_of(*entries):
    fd, path = tempfile.mkstemp(suffix=".jsonl")
    with os.fdopen(fd, "w", encoding="utf8") as f:
        for e in entries:
            f.write(json.dumps(e) + "\n")
    try:
        return ap.read_marks(path)
    finally:
        os.remove(path)


def mark(field, status, **more):
    return dict(event="mark", setting="a.b", field=field, status=status, **more)


marks, rehearsed = marks_of(mark("x", "FAILED"), mark("x", "VALIDATED", simulated=True), mark("y", "VALIDATED", simulated=True))
check(list(marks) == [("a.b", "x")] and marks[("a.b", "x")]["status"] == "FAILED" and rehearsed == 2, "rehearsal marks are left out and counted")
marks, rehearsed = marks_of(mark("x", "VALIDATED"), dict(event="reset"), mark("y", "READ_OK"))
check(list(marks) == [("a.b", "y")] and rehearsed == 0, "marks from before a reset are forgotten")
marks, rehearsed = marks_of(mark("x", "VALIDATED"), dict(event="reset", simulated=True))
check(list(marks) == [("a.b", "x")], "a rehearsal's reset forgets nothing from the car")

# issue 37: a movement setting that is not fitted takes its movement entry with it
with tempfile.TemporaryDirectory() as tmp:
    with open(os.path.join(HERE, "..", "..", "app", "vehicles", "sealion7-premium-au.json"), encoding="utf8") as f:
        car = json.load(f)
    veh, logfile = os.path.join(tmp, "car.json"), os.path.join(tmp, "log.jsonl")
    with open(veh, "w", encoding="utf8") as f:
        json.dump(car, f)
    sys.path.insert(0, HERE)
    table = ap.setting_table(os.path.join(ap.PROFILES, "Setting.java"))
    moving = ("body.seat", "body.mirrors", "body.sunshade")
    with open(logfile, "w", encoding="utf8") as f:
        for sk in moving:
            for fk in table[sk][1]:
                f.write(json.dumps(dict(event="mark", setting=sk, field=fk, status="NOT_ON_CAR")) + "\n")
    argv, sys.argv = sys.argv, ["apply-validation.py", "--log", logfile, "--vehicle", veh, "--write"]
    with contextlib.redirect_stdout(io.StringIO()):
        ap.main()
    sys.argv = argv
    with open(veh, encoding="utf8") as f:
        out = json.load(f)
    mv = out["movement"]
    check(all(s in car["settings"] and s not in out["settings"] and s in out["notFitted"] for s in moving), "movement settings the car lacks move to notFitted")
    check(not mv.get("seat") and mv.get("mirrors") is False and mv.get("sunshade") is False, "...and the movement section no longer names them: %s" % mv)

# issue 38: the app's movement switch is not "this car lacks it"
for switch, expect in ((False, True), (True, False)):
    s = Session(True)
    s.s["movement"] = True
    s.m.args.allow_movement = True
    ev = s.ev
    s.m.ev = lambda cmd, **kw: {"ok": True, "movement": switch} if cmd == "status" else ev(cmd, **kw)
    s.run()
    held = "movement switch" in s.printed
    check(held == expect and (not held or (not s.marks and not s.questions)),
          "movement switch %s: %s" % ("on" if switch else "off", "the field is tested" if switch else "said so, nothing asked or marked"))

cr = load("compare-rows")
exp = "# comment\n## Vehicle > Light\nHeadlight Height\nWelcome  Light\n\n## Vehicle > Intelligent Chassis\nSteering\n\n## System > Display\nBrightness\n"
same = "## Vehicle > Light\nheadlight height\nWelcome Light\n\n## Vehicle > Intelligent Chassis\nSteering\n\n## System > Display\nBrightness\n"
lines, pages, rows = cr.compare(exp, same)
check(lines == [] and pages == 3 and rows == 4, "rows: the same rows are the same, whatever the case or spacing (%s)" % lines)
car = "## Vehicle > Light\nHeadlight Height\nHome Lights\n\n## System > Display\nBrightness\n\n## System > Foo\nBar\n"
lines, pages, rows = cr.compare(exp, car)
check("EXTRA    Vehicle > Light: Home Lights" in lines and "MISSING  Vehicle > Light: Welcome  Light" in lines, "rows: an extra row and a missing row are named with their page")
check("NO PAGE  Vehicle > Intelligent Chassis" in lines and "NEW PAGE System > Foo" in lines, "rows: a page only one side has is named")
lines, _, _ = cr.compare(exp, car, {"System > Display"})
check(lines == [], "rows: only the pages asked about are compared")
lines, _, _ = cr.compare(exp, car, {"Vehicle > Intelligent Chassis"})
check(lines == ["NO PAGE  Vehicle > Intelligent Chassis"], "rows: a page the car lacks, asked about alone")
lines, _, _ = cr.compare(exp, "# not read: System; Vehicle > Light\n## Vehicle > Intelligent Chassis\nSteering\n")
check(lines == ["NOT READ Vehicle > Light (the walk could not read it: look at it by eye)", "NOT READ System > Display (the walk could not read it: look at it by eye)"],
      "rows: a page or a sidebar entry the walk could not read is not called missing (%s)" % lines)
import subprocess
with tempfile.TemporaryDirectory() as d:
    a, b = os.path.join(d, "a.txt"), os.path.join(d, "b.txt")
    open(a, "w").write(exp); open(b, "w").write(same)
    out = subprocess.run([sys.executable, os.path.join(HERE, "compare-rows.py"), a, b], capture_output=True, text=True).stdout
check(out.strip() == "same: 3 pages, 4 rows", "rows: the command prints one line when there is nothing to say (%s)" % out.strip())

# byd_screen.py: which label a switch on BYD's page belongs to, one column or two cards side by side
bs = load("byd_screen")
def node(text="", cls="TextView", l=0, t=0, r=0, b=0, checked=False):
    return bs.Node(ET.fromstring('<node text="%s" class="android.widget.%s" checked="%s" checkable="%s" selected="false" resource-id="" bounds="[%d,%d][%d,%d]"/>'
                                 % (text, cls, str(checked).lower(), str(cls == "Switch").lower(), l, t, r, b)))
import xml.etree.ElementTree as ET
col = [node("Auto Wiper", l=876, t=252, r=1212, b=293), node("Fatigue", l=876, t=362, r=1194, b=403),
       node(cls="Switch", l=1410, t=237, r=1506, b=309, checked=True), node(cls="Switch", l=1410, t=347, r=1506, b=419)]
check(bs._label_of(col[2], col[:2]).text == "Auto Wiper" and bs._label_of(col[3], col[:2]).text == "Fatigue", "screen: in one column a switch belongs to the label level with it")
cards = [node("Left", l=72, t=237, r=498, b=278), node("Right", l=831, t=237, r=1103, b=278),
         node(cls="Switch", l=663, t=308, r=759, b=380), node(cls="Switch", l=1422, t=308, r=1518, b=380)]
check(bs._label_of(cards[2], cards[:2]).text == "Left" and bs._label_of(cards[3], cards[:2]).text == "Right", "screen: with two cards side by side each switch under its own label")
bs.nodes = lambda: cards + [node("Lower", l=72, t=549, r=332, b=590), node(cls="Switch", l=663, t=620, r=759, b=692, checked=True)]
rows = {lab: sw for lab, sw, _ in bs.rows_on_screen()}
check(rows == {"Left": False, "Right": False, "Lower": True}, "screen: rows come out with their own switch's state (%s)" % rows)

# car-snapshot.py: what changed since the baseline
cs = load("car-snapshot")
check(cs.flatten({"a.b": {"supported": True, "value": {"on": True, "n": 3}}, "c.d": None}) == {"a.b.on": True, "a.b.n": 3}, "snapshot: readings are flattened to setting.field")
d = cs.diff({"a.on": True, "a.n": 5, "x.y": "low", "gone.v": 1}, {"a.on": False, "a.n": 6, "x.y": "low", "new.v": 2}, tol=1)
check(d == [("a.on", True, False), ("gone.v", 1, "(not read)"), ("new.v", "(not read)", 2)], "snapshot: a change, a field that vanished and one that appeared are listed; a number within tolerance is the same (%s)" % d)
check(cs.diff({"a.on": True}, {"a.on": True}) == [], "snapshot: nothing differs when nothing changed")
check([cs.kind_of(t) for t in ("body.seat.height", "cabin.climate.fan", "cabin.hud.on")] == ["moves", "volatile", "restorable"], "snapshot: positions are never written back, a climate reading is ignored")

# car-day-summary.py
sm = load("car-day-summary")
with tempfile.TemporaryDirectory() as d:
    log = os.path.join(d, "validation-log.jsonl")
    with open(log, "w") as f:
        for r in ({"event": "mark", "setting": "a.b", "field": "x", "status": "VALIDATED"},
                  {"event": "mark", "setting": "a.b", "field": "y", "status": "FAILED", "note": "read: app says 1, car shows 2"},
                  {"event": "mark", "setting": "a.b", "field": "y", "status": "READ_OK"},
                  {"event": "mark", "setting": "c.d", "field": "z", "status": "FAILED", "note": "n"},
                  {"event": "mark", "setting": "e.f", "field": "w", "status": "VALIDATED", "simulated": True}):
            f.write(json.dumps(r) + "\n")
    open(os.path.join(d, "findings.md"), "w").write("- [stage 3] hello\n")
    text = sm.build(d, log)
check("3 real marks, 1 from rehearsals left out" in text.replace("**", "") or "3 real marks, 1 from rehearsals left out" in text, "summary: counts real marks and leaves rehearsals out")
check("- a.b.x" in text and "- c.d.z - n" in text and "a.b.y - " not in text, "summary: the last real mark of each field counts; a failure carries its note")
check("- [stage 3] hello" in text and "(no car-identity.txt" in text, "summary: findings are quoted and a missing part is said so")

print("ALL PASS" if not fails else "%d FAILED" % fails)
sys.exit(1 if fails else 0)
