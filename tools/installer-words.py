#!/usr/bin/env python3
"""Writes install/words.tsv into the installers, between their "---- words" markers.

install-mac.command gets one shell function per language (W_name='...').
install-windows.ps1 gets a table written in plain ASCII, other letters as \\uXXXX: Windows
PowerShell 5 reads a file without a byte-order mark in the old code page, so a raw "é" or a
Thai letter would come out garbled when install-windows.bat runs it. The table is decoded
when the installer starts.

Checks: every name in every language, the same number of %s as the English.
Run from anywhere:  python3 tools/installer-words.py      (--check: only check, write nothing)
"""
import os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LANGS = ["en", "de", "pl", "fr", "es", "it", "ms", "th"]
START = "# ---- words: made by tools/installer-words.py from install/words.tsv. Edit them there."
END = "# ---- end of words"


def read():
    words, order = {}, []
    for i, line in enumerate(open(os.path.join(ROOT, "install", "words.tsv"), encoding="utf-8"), 1):
        line = line.rstrip("\n")
        if not line.strip() or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) != 3:
            sys.exit(f"words.tsv:{i}: needs name, language, words (two tabs): {line[:60]}")
        name, lang, text = parts
        if lang not in LANGS:
            sys.exit(f"words.tsv:{i}: unknown language {lang}")
        if not re.fullmatch(r"[a-z0-9_]+", name):
            sys.exit(f"words.tsv:{i}: bad name {name}")
        if name not in words:
            words[name] = {}
            order.append(name)
        if lang in words[name]:
            sys.exit(f"words.tsv:{i}: {name} {lang} twice")
        words[name][lang] = text
    bad = []
    for n in order:
        for l in LANGS:
            if l not in words[n]:
                bad.append(f"{n}: no {l}")
            elif words[n][l].count("%s") != words[n]["en"].count("%s"):
                bad.append(f"{n} {l}: {words[n][l].count('%s')} %s, English has {words[n]['en'].count('%s')}")
            elif "%" in words[n][l].replace("%s", ""):
                bad.append(f"{n} {l}: a % that isn't %s")
    if bad:
        sys.exit("\n".join(bad))
    return words, order


def sh(text):
    text = text.replace("\\", "\\\\").replace("%", "%%").replace("%%s", "%s")
    return "'" + text.replace("'", "'\\''") + "'"


def ps(text):
    n = [0]
    def gap(_):
        n[0] += 1
        return "{%d}" % (n[0] - 1)
    text = text.replace("{", "{{").replace("}", "}}")
    text = re.sub(r"%s", gap, text)
    out = []
    for c in text.replace("\\", "\\\\"):
        if c == "'":
            out.append("''")
        elif ord(c) < 128:
            out.append(c)
        else:
            out.append("\\u%04x" % ord(c))
    return "'" + "".join(out) + "'"


def block_sh(words, order):
    out = [START]
    for l in LANGS:
        out.append("# shellcheck disable=SC2034  # read through t()")
        out.append(f"nk_words_{l}() {{")
        for n in order:
            out.append(f"  W_{n}={sh(words[n][l])}")
        out.append("}")
    out.append(END)
    return "\n".join(out)


def block_ps(words, order):
    out = [START, "$NkWords = @{"]
    for l in LANGS:
        out.append(f"  '{l}' = @{{")
        for n in order:
            out.append(f"    '{n}' = {ps(words[n][l])}")
        out.append("  }")
    out.append("}")
    out.append(END)
    return "\n".join(out)


def put(path, block, check):
    s = open(path, encoding="utf-8").read()
    a, b = s.find(START), s.find(END)
    if a < 0 or b < a:
        sys.exit(f"{path}: no words markers")
    new = s[:a] + block + s[b + len(END):]
    if path.endswith(".ps1") and any(ord(c) > 127 for c in new):
        line = next(i for i, l in enumerate(new.split("\n"), 1) if any(ord(c) > 127 for c in l))
        sys.exit(f"{path}:{line}: not plain ASCII (Windows PowerShell would garble it)")
    if new != s:
        if check:
            sys.exit(f"{path} is out of date: run python3 tools/installer-words.py")
        open(path, "w", encoding="utf-8", newline="").write(new)
        print("wrote", os.path.relpath(path, ROOT))


if __name__ == "__main__":
    check = "--check" in sys.argv
    words, order = read()
    put(os.path.join(ROOT, "install", "install-mac.command"), block_sh(words, order), check)
    put(os.path.join(ROOT, "install", "install-windows.ps1"), block_ps(words, order), check)
    print(f"{len(order)} lines x {len(LANGS)} languages OK")
