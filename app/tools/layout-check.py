#!/usr/bin/env python3
"""Checks a uiautomator dump of one screen: nothing off the screen, and every touch target at least 48 dp (issues 16 and 17).
usage: layout-check.py <ui.xml> <width_px> <height_px> <density_dpi> [--min-dp 48] [--list]
Prints one line per problem and "OK n nodes, m targets" when there is none; exit 1 on a problem.
A touch target is a clickable node that holds no other clickable node. Two cases are not counted, because the driver can hit something bigger:
a control inside a clickable row that is itself 48 dp (a switch in its row), and a row cut off by the edge of the window (it is scrolled, so only part shows). A disabled control is not a target."""
import re, sys
args = [a for a in sys.argv[1:] if not a.startswith('--')]
path, W, H, dpi = args[0], int(args[1]), int(args[2]), int(args[3])
min_dp = 48
if '--min-dp' in sys.argv: min_dp = int(sys.argv[sys.argv.index('--min-dp') + 1]); args = [a for a in args if a != str(min_dp)]
need = round(min_dp * dpi / 160)
xml = open(path, encoding='utf-8').read().replace('\n', '')
nodes = []
for m in re.finditer(r'<node [^>]*?>', xml):
    n = m.group(0)
    b = re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', n)
    if not b: continue
    l, t, r, bt = map(int, b.groups())
    attr = lambda k: (re.search(k + r'="([^"]*)"', n) or [None, ''])[1]
    nodes.append(dict(l=l, t=t, r=r, b=bt, click=attr('clickable') == 'true' and attr('enabled') != 'false', text=attr('text'), desc=attr('content-desc'), cls=attr('class'), pkg=attr('package')))
mine = [n for n in nodes if n['pkg'] == 'com.chrisfriday.driverprofiles']
bad = []
for n in mine:
    name = n['desc'] or n['text'] or n['cls']
    if n['r'] > W + 1 or n['l'] < -1 or n['b'] > H + 1 or n['t'] < -1: bad.append('off screen: %s [%d,%d][%d,%d]' % (name, n['l'], n['t'], n['r'], n['b']))
targets = 0
bottom = max([n['b'] for n in mine] or [0])
for n in mine:
    if not n['click']: continue
    inner = [o for o in mine if o is not n and o['click'] and o['l'] >= n['l'] and o['r'] <= n['r'] and o['t'] >= n['t'] and o['b'] <= n['b']]
    if inner: continue
    targets += 1
    w, h = n['r'] - n['l'], n['b'] - n['t']
    if n['b'] >= bottom and h < need: continue   # cut off by the bottom of the window: a scrolled row
    outer = [o for o in mine if o is not n and o['click'] and o['l'] <= n['l'] and o['r'] >= n['r'] and o['t'] <= n['t'] and o['b'] >= n['b']
             and min(o['r'] - o['l'], o['b'] - o['t']) >= need - 2]
    if outer: continue   # a switch inside its row
    if min(w, h) < need - 2: bad.append('touch target %dx%d px is under %d dp (%d px): %s' % (w, h, min_dp, need, n['desc'] or n['text'] or n['cls']))
for b in bad: print(b)
if not bad: print('OK %d nodes, %d targets' % (len(mine), targets))
sys.exit(1 if bad else 0)
