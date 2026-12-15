#!/usr/bin/env python3
"""Compare the rows BYD Settings shows on the car with the rows expected for the model.

usage:  compare-rows.py <expected.rows.txt> <car.rows.txt> [Page > Name;Page > Name]   (the third argument limits the answer to those pages)

Both files are made by dump-expected-rows.py (`## Sidebar > Tab`, then one row label per line; # lines are comments). Prints one line per difference:
    MISSING  Vehicle > Light: Headlight Height       expected, not on the car
    EXTRA    Vehicle > Light: Something New          on the car, not expected
    NO PAGE  Vehicle > Intelligent Chassis           expected, the car has not
    NEW PAGE System > Foo                            the car has it, not expected
    NOT READ System > Audio (...)                    the walk could not read it ("# not read:" in the car's file), so it is not a difference
and "same: N pages, M rows" when there is none. Labels are compared without case or extra spaces. Exit 0 always: the wizard records what it prints.
"""
import re, sys


def norm(s):
    return re.sub(r"\s+", " ", s.strip().lower())


def sections(text):
    out, cur = {}, None
    for line in text.split("\n"):
        if line.startswith("#") and not line.startswith("## "):
            continue
        if line.startswith("## "):
            cur = line[3:].strip()
            out.setdefault(cur, [])
        elif cur is not None and line.strip():
            out[cur].append(line.strip())
    return out


def not_read(car):
    """What the walk of the car said it could not read: sidebar entries ("System") and pages ("Vehicle > Light")."""
    out = set()
    for line in car.split("\n"):
        if line.startswith("# not read:"):
            out.update(x.strip() for x in line[len("# not read:"):].split(";") if x.strip())
    return out


def compare(expected, car, only=None):
    """The differences, as printable lines, in the order of the expected file; and how many pages and rows matched."""
    e, c = sections(expected), sections(car)
    skipped = not_read(car)
    lines, pages, rows = [], 0, 0
    for page, exp_rows in e.items():
        if only is not None and page not in only:
            continue
        if page not in c:
            if page in skipped or page.split(" > ")[0] in skipped:
                lines.append("NOT READ %s (the walk could not read it: look at it by eye)" % page)
            else:
                lines.append("NO PAGE  %s" % page)
            continue
        pages += 1
        have = {norm(r) for r in c[page]}
        want = {norm(r) for r in exp_rows}
        for r in exp_rows:
            if norm(r) not in have:
                lines.append("MISSING  %s: %s" % (page, r))
            else:
                rows += 1
        for r in c[page]:
            if norm(r) not in want:
                lines.append("EXTRA    %s: %s" % (page, r))
    for page in c:
        if page not in e and (only is None or page in only):
            lines.append("NEW PAGE %s" % page)
    return lines, pages, rows


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 0
    expected, car = open(argv[1]).read(), open(argv[2]).read()
    only = set(a.strip() for a in argv[3].split(";")) if len(argv) > 3 and argv[3] else None
    lines, pages, rows = compare(expected, car, only)
    for l in lines:
        print(l)
    if not lines:
        print("same: %d pages, %d rows" % (pages, rows))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
