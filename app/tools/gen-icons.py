#!/usr/bin/env python3
"""Writes the launcher icons (res/mipmap-*/ic_launcher.png) and the in-app header logo (res/drawable-nodpi/hero.png) from the master, logo/profile-logo.png.

The master is a rounded square on a black background with no transparency, so the corners are made transparent here: the black that is connected to the four corners
is cut out (so dark parts inside the picture, like the car, stay), the cut is pulled in a pixel and softened so the edge has no dark fringe.
usage: python3 app/tools/gen-icons.py        (run from the repo root or app/; needs Pillow)
"""
import os
import sys
from collections import deque

from PIL import Image, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
MASTER = os.path.join(APP, "logo", "profile-logo.png")
SIZES = {"mipmap-mdpi/ic_launcher.png": 48, "mipmap-hdpi/ic_launcher.png": 72, "mipmap-xhdpi/ic_launcher.png": 96,
         "mipmap-xxhdpi/ic_launcher.png": 144, "mipmap-xxxhdpi/ic_launcher.png": 192, "drawable-nodpi/hero.png": 320}
BLACK = 12   # a pixel whose three channels are all at most this is background


def with_rounded_corners(im):
    im = im.convert("RGB")
    w, h = im.size
    px = im.load()
    outside = bytearray(w * h)
    q = deque()
    for x, y in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
        q.append((x, y))
        outside[y * w + x] = 1
    while q:
        x, y = q.popleft()
        for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
            if 0 <= nx < w and 0 <= ny < h and not outside[ny * w + nx] and max(px[nx, ny]) <= BLACK:
                outside[ny * w + nx] = 1
                q.append((nx, ny))
    mask = Image.new("L", (w, h), 255)
    mp = mask.load()
    for y in range(h):
        for x in range(w):
            if outside[y * w + x]:
                mp[x, y] = 0
    mask = mask.filter(ImageFilter.MinFilter(5)).filter(ImageFilter.GaussianBlur(1.2))   # pull the edge in two pixels, then soften it
    out = im.convert("RGBA")
    out.putalpha(mask)
    return out


def main():
    master = with_rounded_corners(Image.open(MASTER))
    for rel, size in SIZES.items():
        path = os.path.join(APP, "res", rel)
        master.resize((size, size), Image.LANCZOS).save(path, optimize=True)
        print("wrote", os.path.relpath(path, APP), size)


if __name__ == "__main__":
    sys.exit(main())
