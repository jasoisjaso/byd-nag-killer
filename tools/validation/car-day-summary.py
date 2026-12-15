#!/usr/bin/env python3
"""One page of the car day: what the evidence folder holds, in the order you read it.

usage: car-day-summary.py EVIDENCE_DIR [VALIDATION_LOG]      writes EVIDENCE_DIR/SUMMARY.md and prints it
Rehearsal marks (simulated) are left out, as apply-validation.py leaves them out. Every part is optional: a file that is not there is said so.
"""
import json, os, re, sys


def last_marks(log):
    """{(setting, field): mark} the last real mark of each field, after the last reset."""
    marks, rehearsed = {}, 0
    if not os.path.exists(log):
        return marks, 0
    for line in open(log):
        try:
            d = json.loads(line)
        except ValueError:
            continue
        if d.get("event") == "reset" and not d.get("simulated"):
            marks = {}
        elif d.get("event") == "mark":
            if d.get("simulated"):
                rehearsed += 1
            else:
                marks[(d.get("setting"), d.get("field"))] = d
    return marks, rehearsed


def section(title, lines):
    return ["## " + title, ""] + (lines if lines else ["(nothing)"]) + [""]


def read_lines(path, skip=None):
    if not os.path.exists(path):
        return None
    return [l.rstrip("\n") for l in open(path, errors="replace") if l.strip() and not (skip and skip(l))]


def build(evid, log):
    out = ["# Car day summary", ""]
    ident = read_lines(os.path.join(evid, "car-identity.txt"))
    out += section("The car", ["    " + l.strip() for l in ident] if ident else ["(no car-identity.txt: stage 3 was not run)"])

    marks, rehearsed = last_marks(log)
    by = {}
    for (s, f), d in sorted(marks.items()):
        by.setdefault(d.get("status"), []).append("%s.%s%s" % (s, f, (" - " + d["note"]) if d.get("status") in ("FAILED", "NOT_ON_CAR") and d.get("note") else ""))
    order = ["FAILED", "VALIDATED", "READ_OK", "NOT_ON_CAR"]
    lines = ["%d real marks%s." % (len(marks), (", %d from rehearsals left out" % rehearsed) if rehearsed else "")]
    for st in order + sorted(set(by) - set(order)):
        if st in by:
            lines += ["", "**%s (%d)**" % (st, len(by[st]))] + ["- " + x for x in by[st]]
    out += section("Validation", lines)

    findings = read_lines(os.path.join(evid, "findings.md"))
    out += section("Findings you and the wizard noted", findings)

    probe = read_lines(os.path.join(evid, "car-probe.txt"), skip=lambda l: not re.search(r"MISMATCH|NOT SEEN|NO CHANGE", l))
    out += section("Probe: lines that need a look", [("    " + l.strip())[:200] for l in probe[:40]] if probe else ["(no probe file)" if probe is None else "none: every step was OK, INFO or NOT TESTED"])

    rows = read_lines(os.path.join(evid, "rows-diff.txt"))
    out += section("BYD Settings rows against the expected list", ["    " + l for l in rows[:60]] if rows else ["(not compared)"] if rows is None else ["same"])

    base = read_lines(os.path.join(evid, "baseline-diff.txt"))
    out += section("The car against this morning's baseline", ["    " + l for l in base[:60]] if base else ["(no baseline diff)"])

    jar = read_lines(os.path.join(evid, "jar-check.txt"), skip=lambda l: not l.startswith("FAIL"))
    out += section("Calls this car's software lacks", [("    " + l)[:200] for l in jar[:30]] if jar else ["(no jar check)" if jar is None else "none"])

    out += ["## Files", ""] + ["- " + f for f in sorted(os.listdir(evid))] + [""]
    return "\n".join(out)


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__); sys.exit(2)
    evid = sys.argv[1]
    text = build(evid, sys.argv[2] if len(sys.argv) > 2 else os.path.join(evid, "validation-log.jsonl"))
    open(os.path.join(evid, "SUMMARY.md"), "w").write(text)
    print(text)
