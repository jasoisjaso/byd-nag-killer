#!/usr/bin/env python3
"""Turn a validation session into the edits it implies (after validate-car.py has been run at the car).

validate-car.py leaves a log (validation-log.jsonl). This tool reads the last mark of every field in it and works out:
  1. Wire codecs to confirm: a field that ended VALIDATED, whose numbers are in profiles/Wire.java, is added to PROVEN_ON_CAR there (the codec then
     reports PROVEN). A field that FAILED is listed with where its numbers came from, because wrong numbers are the likeliest cause.
  2. The vehicle file of the car you tested: a setting whose every field ended VALIDATED becomes "proven"; one whose every field ended NOT_ON_CAR is
     moved to notFitted; a mixed result is listed for a person to look at.
  3. Settings that validated but are not in the vehicle file (hidden by the owner until the car showed a control: creep, lock behaviour, welcome, speed
     alarm). These need the car's fitment answers from the Car report, so they are listed, never added for you.

It makes NO change unless you pass --write, and only edits the PROVEN_ON_CAR block of Wire.java and the vehicle file you name. Afterwards run
app/test/run.sh (a codec named in PROVEN_ON_CAR must exist) and app/build.sh.

usage:  apply-validation.py --log validation-log.jsonl --vehicle app/vehicles/sealion7-premium-au.json [--write]
        Atto 3 Evo: add --wire-java app/src/com/chrisfriday/driverprofiles/profiles/EvoWire.java and --vehicle app/vehicles/atto3-evo-premium-au.json
"""
import argparse, collections, json, os, re, sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
PROFILES = os.path.join(ROOT, "app", "src", "com", "chrisfriday", "driverprofiles", "profiles")
BEGIN, END = "// BEGIN PROVEN_ON_CAR", "// END PROVEN_ON_CAR"


def read_marks(path):
    """The last mark of each (setting, field) made at the car since the last --reset (the one that stands when a field was tried more than once),
    and how many rehearsal (--simulate) entries were left out."""
    marks, rehearsed = {}, 0
    with open(path, encoding="utf8") as f:
        for line in f:
            try:
                e = json.loads(line)
            except ValueError:
                continue
            if e.get("simulated"):
                rehearsed += 1
            elif e.get("event") == "reset":
                marks.clear()
            elif e.get("event") == "mark" and "setting" in e and "field" in e:
                marks[(e["setting"], e["field"])] = e
    return marks, rehearsed


def setting_table(java):
    """Setting key ("cabin.hud") -> (ENUM_NAME, [field keys]), read from Setting.java."""
    text = open(java, encoding="utf8").read()
    starts = list(re.finditer(r'^ {4}([A-Z][A-Z0-9_]*)\("([a-z0-9.]+)"', text, re.M))
    table = {}
    for i, m in enumerate(starts):
        end = starts[i + 1].start() if i + 1 < len(starts) else len(text)
        body = text[m.start():end]
        if i + 1 == len(starts):
            cut = body.find(");")
            body = body[:cut + 2] if cut >= 0 else body
        fields = re.findall(r'\b(?:sw|choice|range)\("(\w+)"', body)
        table[m.group(2)] = (m.group(1), fields)
    return table


def app_own_fields(java):
    """Setting key -> the fields that are the app's own choices and no call on the car (HudAutoBrightness.java): validate-car.py never marks them."""
    m = re.search(r'String ON = "(\w+)", MIN = "(\w+)", MAX = "(\w+)"', open(java, encoding="utf8").read())
    if not m:
        sys.exit("cannot find the HUD's Automatic brightness fields in %s" % java)
    return {"cabin.hud": set(m.groups())}


def drop_movement(vehicle, sk):
    """The "movement" section of a setting the car lacks goes with it: VehicleDef rejects a file that moves what it does not list."""
    movement = vehicle.get("movement", {})
    if sk == "body.seat":
        movement.pop("seat", None)
    elif sk == "body.mirrors" and "mirrors" in movement:
        movement["mirrors"] = False
    elif sk == "body.sunshade" and "sunshade" in movement:
        movement["sunshade"] = False


def wire_keys(wire_java):
    """Every "SETTING.field" that has a codec in Wire.java."""
    text = open(wire_java, encoding="utf8").read()
    keys = set("%s.%s" % (a, b) for a, b in re.findall(r'Setting\.([A-Z][A-Z0-9_]*), "(\w+)"', text))
    keys |= set("%s.%s" % (a, b) for a, b in re.findall(r'Setting\.([A-Z][A-Z0-9_]*), (?:part\(|new Part\()"(\w+)"', text))   # EvoWire.java: put(Setting.X, part("field", ...))
    return keys


def proven_block(wire_java):
    text = open(wire_java, encoding="utf8").read()
    i, j = text.index(BEGIN), text.index(END)
    return text, i, j, re.findall(r'"([A-Z][A-Z0-9_]*\.\w+)"', text[i:j])


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--log", required=True, help="the validation log validate-car.py wrote")
    ap.add_argument("--vehicle", required=True, help="the vehicle file of the car that was tested")
    ap.add_argument("--write", action="store_true", help="apply the edits (without it nothing is changed)")
    ap.add_argument("--setting-java", default=os.path.join(PROFILES, "Setting.java"))
    ap.add_argument("--wire-java", default=os.path.join(PROFILES, "Wire.java"))
    args = ap.parse_args()

    marks, rehearsed = read_marks(args.log)
    if rehearsed:
        print("note: left out %d entries from rehearsals (--simulate); they say nothing about the car." % rehearsed)
    if not marks:
        print("no marks in", args.log); return 1
    table = setting_table(args.setting_java)
    own = app_own_fields(os.path.join(os.path.dirname(args.setting_java), "HudAutoBrightness.java"))
    have_codec = wire_keys(args.wire_java)
    wire_text, bi, ei, already = proven_block(args.wire_java)
    vehicle = json.load(open(args.vehicle, encoding="utf8"), object_pairs_hook=collections.OrderedDict)

    by_setting = collections.OrderedDict()
    for (sk, fk), e in marks.items():
        by_setting.setdefault(sk, collections.OrderedDict())[fk] = e

    new_proven, failed_wire, notes = [], [], []
    to_proven, to_notfitted, mixed, add_by_hand = [], [], [], []
    for sk, fields in by_setting.items():
        if sk not in table:
            notes.append("%s is not a Setting in Setting.java (skipped)" % sk); continue
        name, declared = table[sk]
        skip = own.get(sk, set())
        declared = [fk for fk in declared if fk not in skip]
        states = {fk: e["status"] for fk, e in fields.items() if fk not in skip}
        if not states:
            continue
        covered = all(fk in states for fk in declared) if declared else True
        for fk, e in fields.items():
            key = "%s.%s" % (name, fk)
            if e["status"] == "VALIDATED" and key in have_codec and key not in already:
                new_proven.append((key, e.get("time", "")[:10]))
            elif e["status"] in ("FAILED",) and key in have_codec:
                failed_wire.append((key, e.get("note", "")))
        vals = set(states.values())
        if vals == {"VALIDATED"} and covered:
            verdict = "proven"
        elif vals == {"NOT_ON_CAR"} and covered:
            verdict = "notfitted"
        else:
            verdict = "mixed"
        listed = sk in vehicle["settings"]
        hidden = sk in vehicle.get("notFitted", [])
        if verdict == "proven":
            if listed and vehicle["settings"][sk].get("status") != "proven":
                to_proven.append(sk)
            elif not listed:
                add_by_hand.append((sk, hidden))
        elif verdict == "notfitted":
            if listed:
                to_notfitted.append(sk)
        else:
            mixed.append((sk, states, declared))
        if not covered:
            notes.append("%s: not every field was tried (missing %s), so it is not marked proven or not fitted" % (sk, ", ".join(f for f in declared if f not in states)))

    print("Validation log: %s   (%d fields on %d settings)" % (args.log, len(marks), len(by_setting)))
    print("Vehicle file:   %s\n" % args.vehicle)

    print("1. Wire codecs confirmed on this car -> PROVEN_ON_CAR in Wire.java")
    for key, day in new_proven:
        print("   + %-34s %s" % (key, day))
    if not new_proven:
        print("   (none)")
    if failed_wire:
        print("   Failed fields with Wire numbers (look at the numbers first; the source says where they came from):")
        for key, note in failed_wire:
            print("   ! %-34s %s" % (key, note))

    print("\n2. Vehicle file statuses")
    for sk in to_proven:
        print("   %-28s %s -> proven" % (sk, vehicle["settings"][sk].get("status")))
    for sk in to_notfitted:
        print("   %-28s moved to notFitted (every field NOT_ON_CAR)" % sk)
    for sk, states, declared in mixed:
        print("   %-28s mixed, left as it is: %s" % (sk, ", ".join("%s=%s" % kv for kv in states.items())))
    if not (to_proven or to_notfitted or mixed):
        print("   (no change)")

    if add_by_hand:
        print("\n3. Validated but not in the vehicle file: add BY HAND (they need the car's fitment answers from the Car report, see VALIDATE.md)")
        for sk, hidden in add_by_hand:
            print("   %-28s%s" % (sk, "  (is in notFitted: take it out there too)" if hidden else ""))
    for n in notes:
        print("\nnote: " + n)

    # 4. The fields that ended VALIDATED, as "setting|field": the vehicle file's "validated" list. The app shows these to every owner of the model
    #    without their own check. One that FAILED here comes out; ones from earlier sessions stay.
    validated = set(vehicle.get("validated", []))
    for (sk, fk), e in marks.items():
        if sk not in table: continue
        tag = "%s|%s" % (sk, fk)
        if e["status"] == "VALIDATED": validated.add(tag)
        elif e["status"] == "FAILED": validated.discard(tag)
    validated = sorted(validated)
    new_validated = validated != vehicle.get("validated", [])
    print("\n4. Fields shown to every owner of this model: %d (%d new)" % (len(validated), len(set(validated) - set(vehicle.get("validated", [])))))

    changes = bool(new_proven or to_proven or to_notfitted or new_validated)
    if not args.write:
        print("\nNothing changed (dry run). Add --write to apply %s." % ("these edits" if changes else "them (there is nothing to apply)"))
        return 0
    if not changes:
        print("\nNothing to write."); return 0

    if new_proven:
        keys = sorted(set(already) | set(k for k, _ in new_proven))
        days = dict(new_proven)
        lines = []
        for k in keys:
            lines.append('            "%s",%s' % (k, ("   // %s %s" % (days[k], vehicle.get("id", ""))) if k in days else ""))
        indent = "            "
        head = wire_text[:bi + len(BEGIN)]
        tail = wire_text[ei:]
        old_block = wire_text[bi + len(BEGIN):ei]
        # keep the comment text of entries already there
        for ln in old_block.splitlines():
            m = re.search(r'"([A-Z][A-Z0-9_]*\.\w+)",(\s*//.*)?', ln)
            if m and m.group(2) and m.group(1) not in days:
                lines[keys.index(m.group(1))] = '            "%s",%s' % (m.group(1), m.group(2))
        wire_text = head + "\n" + "\n".join(lines) + "\n" + indent + tail.lstrip(" ")
        open(args.wire_java, "w", encoding="utf8").write(wire_text)
        print("\nWrote %d codec(s) to %s" % (len(new_proven), args.wire_java))
    if to_proven or to_notfitted or new_validated:
        if new_validated: vehicle["validated"] = validated
        for sk in to_proven:
            vehicle["settings"][sk]["status"] = "proven"
        for sk in to_notfitted:
            vehicle["settings"].pop(sk, None)
            drop_movement(vehicle, sk)
            vehicle.setdefault("notFitted", [])
            if sk not in vehicle["notFitted"]:
                vehicle["notFitted"].append(sk)
        open(args.vehicle, "w", encoding="utf8").write(json.dumps(vehicle, indent=1, ensure_ascii=False) + "\n")
        print("Wrote %s" % args.vehicle)
    print("Now run app/test/run.sh and app/build.sh, and read the diff before committing.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
