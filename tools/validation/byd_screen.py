#!/usr/bin/env python3
"""Read what BYD's own Settings app shows for one row, over adb (uiautomator). Reads only, except tap_switch.

The car-day validation asks the owner "does the car's screen show this?". This module lets the Mac answer that itself: it opens the page
(`Vehicle > Light`), finds the row by its label and says what the row shows: a switch on or off, or the text of the value / the selected option.
Everything here is best effort: a page or row it cannot find gives None, and the caller falls back to asking the owner.

    byd_screen.py rows "Vehicle > Light"       print every row of a page with what it shows (for building the mapping)
"""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

SER = os.environ.get("ANDROID_SERIAL")
SIDEBAR_X = 1650      # the sidebar is to the right of this
CONTENT_TOP = 200     # below the tab strip
ROW_BAND = 55         # a value belongs to a label when their vertical centres are this close
_here = {"page": None}


def adb(*a, **k):
    base = ["adb"] + (["-s", SER] if SER else [])
    return subprocess.run(base + list(a), capture_output=True, **k)


class Node:
    def __init__(self, e):
        self.text = (e.get("text") or "").strip()
        self.cls = (e.get("class") or "").split(".")[-1]
        self.checked = e.get("checked") == "true"
        self.checkable = e.get("checkable") == "true"
        self.selected = e.get("selected") == "true"
        self.rid = (e.get("resource-id") or "").split("/")[-1]
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", e.get("bounds") or "")
        self.l, self.t, self.r, self.b = map(int, m.groups()) if m else (0, 0, 0, 0)

    @property
    def cy(self):
        return (self.t + self.b) // 2

    @property
    def cx(self):
        return (self.l + self.r) // 2


def nodes():
    out = adb("exec-out", "uiautomator", "dump", "/dev/tty", text=True).stdout
    i = out.rfind("</hierarchy>")
    if i < 0:
        return []
    out = out[:i + len("</hierarchy>")]
    try:
        return [Node(e) for e in ET.fromstring(out).iter("node")]
    except ET.ParseError:
        return []


def readable():
    """True when the screen can be read at all (some head units block uiautomator)."""
    return len([n for n in nodes() if n.text]) >= 3


# ---- getting to a page ----------------------------------------------------------------------------------

def _tap(x, y):
    adb("shell", "input", "tap", str(x), str(y))


def _tabs():
    return [n for n in nodes() if 100 <= n.t <= 135 and n.l > 20 and n.r < SIDEBAR_X and n.b - n.t >= 55 and n.text]


def _swipe_strip(direction):
    a, b = (1400, 600) if direction == "left" else (600, 1400)
    adb("shell", "input", "swipe", str(a), "155", str(b), "155", "300")
    time.sleep(0.8)


def ensure_settings():
    focus = adb("shell", "dumpsys", "window", text=True).stdout.split("mCurrentFocus")[-1][:200]
    if "com.byd.carsettings" in focus:
        return
    adb("shell", "am", "force-stop", "com.byd.mycar")
    adb("shell", "am", "start", "-n", "com.byd.carsettings/.MainActivity")
    time.sleep(4)
    _here["page"] = None


_where = {}   # page -> (sidebar x, y, tab x, y, strip swipes to the left): where it was found last time, so the next visit needs no screen reads


def restart():
    """Start BYD Settings again. A page already open shows what it read when it was opened, and neither another tab nor another sidebar entry
    reads it again; a new start does."""
    adb("shell", "am", "force-stop", "com.byd.mycar")
    adb("shell", "am", "force-stop", "com.byd.carsettings")
    adb("shell", "am", "start", "-n", "com.byd.carsettings/.MainActivity")
    time.sleep(5)
    _here["page"] = None


def goto(page, fresh=False):
    """Open "Side > Tab" in BYD Settings. True when it is on screen. fresh: start BYD Settings again first (see restart), so the page shows the
    car's values as they are now; the way to the page is taken from the last visit when it is known."""
    if _here["page"] == page and not fresh:
        return True
    side, _, tab = page.partition(" > ")
    if fresh:
        restart()
        w = _where.get(page)
        if w:   # the way there is known: tap it without reading the screen
            _tap(w[0], w[1])
            time.sleep(2.5)
            for _ in range(w[4]):
                _swipe_strip("left")
            _tap(w[2], w[3])
            time.sleep(2)
            _here["page"] = page
            return True
    ensure_settings()
    pos = None
    for _ in range(4):
        pos = next((n for n in nodes() if n.text == side and n.l > SIDEBAR_X and n.t > CONTENT_TOP), None)
        if pos:
            break
        time.sleep(2)
    if not pos:
        return False
    _tap(pos.cx, pos.cy)
    time.sleep(3)
    for _ in range(6):
        _swipe_strip("right")     # the strip keeps its scroll position: start at the left end
    swipes = 0
    for direction in ("none", "left", "left", "left", "left", "left", "left"):
        for t in _tabs():
            if t.text == tab:
                _tap(t.cx, t.cy)
                time.sleep(2)
                _here["page"] = page
                _where[page] = (pos.cx, pos.cy, t.cx, t.cy, swipes)
                return True
        if direction != "none":
            _swipe_strip(direction)
            swipes += 1
    return False


def scroll_top():
    for _ in range(5):
        adb("shell", "input", "swipe", "1190", "420", "1190", "950", "200")
        time.sleep(0.5)


# ---- reading a row --------------------------------------------------------------------------------------

def _label_of(sw, labels):
    """The label a switch belongs to. Rows are one column (label and switch level) or two side-by-side cards (switch under its label), so: among the
    labels to the left of the switch that are level with it or just above it, the nearest one across."""
    best = None
    for lab in labels:
        level = abs(sw.cy - lab.cy) <= ROW_BAND
        below = 0 <= sw.t - lab.b <= 120
        if lab.l < sw.l and (level or below):
            key = (lab.l, -abs(sw.cy - lab.cy))   # the nearest column first, then the nearest row
            if best is None or key > best[0]:
                best = (key, lab)
    return best[1] if best else None


def rows_on_screen():
    """[(label, switch_checked or None, [value texts])] for what is on screen now, top to bottom."""
    ns = [n for n in nodes() if n.t >= CONTENT_TOP and n.l < SIDEBAR_X]
    texts = [n for n in ns if n.text]
    switches = [n for n in ns if n.cls in ("Switch", "CheckBox", "ToggleButton") or (n.checkable and not n.text)]
    labels = sorted([n for n in texts if n.l < 1000], key=lambda n: (n.t, n.l))
    owner = {}
    for sw in switches:
        lab = _label_of(sw, labels)
        if lab is not None:
            owner[id(lab)] = sw
    out = []
    for lab in labels:
        name = lab.text.split("&#10;")[0].strip()
        if name in [o[0] for o in out]:
            continue
        sw = owner.get(id(lab))
        band = [n for n in texts if n is not lab and abs(n.cy - lab.cy) <= ROW_BAND and n.l > lab.l]
        sel = [n.text for n in band if n.selected]
        vals = sel or [n.text for n in sorted(band, key=lambda n: n.l)]
        out.append((name, (sw.checked if sw is not None else None), vals))
    return out


def read_row(page, label, fresh=True):
    """What BYD's page shows for the row: ("switch", True/False), ("text", "Value") or None when the page or row is not found.
    Scrolls the page when the row is below the visible part. The page is drawn again first (see goto), so a value that changed is not missed."""
    if not goto(page, fresh):
        return None
    got = _find_row(label)
    if got is None and fresh and page in _where:   # the remembered way may have missed: once the long way
        _where.pop(page)
        _here["page"] = None
        if goto(page):
            got = _find_row(label)
    return got


def _find_row(label):
    want = label.lower().strip()
    for attempt in range(2):
        for lab, sw, vals in rows_on_screen():
            if lab.lower().strip() == want and (sw is not None or vals):
                if sw is not None:
                    return ("switch", sw)
                return ("text", ", ".join(vals))
        if attempt == 0:
            scroll_top()   # not on the visible part: from the top, then down
            for _ in range(8):
                for lab, sw, vals in rows_on_screen():
                    if lab.lower().strip() == want and sw is not None:
                        return ("switch", sw)
                adb("shell", "input", "swipe", "1190", "850", "1190", "300", "500")
                time.sleep(1.2)
    return None


def read_page(page):
    """{label lower-case: ("switch", True/False) or ("text", "value")} for the whole page, in one pass from the top. None when the page is not found."""
    if not goto(page):
        return None
    scroll_top()
    got = {}
    for _ in range(8):
        before = len(got)
        for lab, sw, vals in rows_on_screen():
            key = lab.lower().strip()
            if sw is not None or key not in got:   # a label at the screen's edge is seen first without its switch: keep the sighting that has one
                got[key] = ("switch", sw) if sw is not None else ("text", ", ".join(vals))
        adb("shell", "input", "swipe", "1190", "850", "1190", "300", "500")
        time.sleep(1.5)
        if len(got) == before and _ > 0:
            break
    return got


def tap_switch(page, label):
    """Tap the switch of a row. True when a switch was found and tapped."""
    if not goto(page):
        return False
    scroll_top()
    want = label.lower().strip()
    for _ in range(8):
        ns = [n for n in nodes() if n.t >= CONTENT_TOP and n.l < SIDEBAR_X]
        labels = [n for n in ns if n.text and n.l < 1000]
        for sw in ns:
            if sw.cls in ("Switch", "CheckBox", "ToggleButton") or (sw.checkable and not sw.text):
                lab = _label_of(sw, labels)
                if lab is not None and lab.text.split("&#10;")[0].strip().lower() == want:
                    _tap(sw.cx, sw.cy)
                    time.sleep(1.5)
                    return True
        adb("shell", "input", "swipe", "1190", "850", "1190", "300", "500")
        time.sleep(1.5)
    return False


if __name__ == "__main__":
    if len(sys.argv) >= 3 and sys.argv[1] == "rows":
        if not goto(sys.argv[2]):
            print("page not found"); sys.exit(1)
        scroll_top()
        seen = set()
        for _ in range(6):
            for lab, sw, vals in rows_on_screen():
                if lab not in seen:
                    seen.add(lab)
                    print("%-60s switch=%-5s %s" % (lab, sw, vals))
            adb("shell", "input", "swipe", "1190", "850", "1190", "300", "500")
            time.sleep(1.5)
    else:
        print(__doc__)
