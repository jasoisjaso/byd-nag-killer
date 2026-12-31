#!/usr/bin/env python3
"""Mac-side check of `nkcam serve`: ask for one camera, count frames for N
seconds, keep the last one as a PPM.  Needs `adb forward tcp:5590 tcp:5590`.

  python3 nkcam-view.py <cam id> [seconds] [port]
"""
import socket, struct, sys, time

cam = int(sys.argv[1])
secs = float(sys.argv[2]) if len(sys.argv) > 2 else 5
port = int(sys.argv[3]) if len(sys.argv) > 3 else 5590

s = socket.create_connection(("127.0.0.1", port), timeout=5)
s.sendall(bytes([cam]))


def read(n):
    b = bytearray()
    while len(b) < n:
        k = s.recv(n - len(b))
        if not k:
            raise SystemExit("server closed")
        b += k
    return bytes(b)


t0 = time.time()
frames, last, gaps = 0, None, []
prev = t0
while time.time() - t0 < secs:
    magic, cid, w, h, seq, age = struct.unpack("<6I", read(24))
    if magic != 0x4E4B4346:
        raise SystemExit("bad header")
    last = (w, h, read(w * h * 2))
    t = time.time()
    gaps.append(t - prev)
    prev = t
    frames += 1
s.sendall(b"\xff")
s.close()

el = time.time() - t0
print(f"cam {cam}: {frames} frames in {el:.1f} s = {frames / el:.1f} fps, "
      f"worst gap {max(gaps[1:] or [0]) * 1000:.0f} ms")
if last:
    w, h, px = last
    out = bytearray()
    for (v,) in struct.iter_unpack("<H", px):
        out += bytes(((v >> 11) << 3, ((v >> 5) & 63) << 2, (v & 31) << 3))
    name = f"cam{cam}-stream.ppm"
    with open(name, "wb") as f:
        f.write(b"P6\n%d %d\n255\n" % (w, h) + out)
    print("last frame:", name)
