#!/bin/bash
# Host test of nkcam against the stand-in AIS library. Exit 0 = all checks pass.
set -eu
cd "$(dirname "$0")"
T=$(mktemp -d)
cc -O2 -shared -fPIC -o "$T/libais_client.so" fake_ais.c
cc -O2 -Wall -Wextra -o "$T/nkcam" ../nkcam.c -ldl -lm
export LD_LIBRARY_PATH=$T
fail() { echo "FAIL: $*"; exit 1; }

out=$("$T/nkcam" info 0,1,4,9)
echo "$out"
echo "$out" | grep -q "cam 0: frame" || fail "cam 0 frame"
echo "$out" | grep -q "cam 4: open failed" || fail "cam 4 open failed"
echo "$out" | grep -q "cam 9: no frame in 2 s" || fail "cam 9 no frame"

"$T/nkcam" snap 3 "$T/s.ppm" 15
head -c 15 "$T/s.ppm" | grep -q "960 650" || fail "snap header"
python3 - "$T/s.ppm" <<'EOF' || fail "snap pixels"
import sys
d = open(sys.argv[1], "rb").read()
hdr_end = d.index(b"255\n") + 4
px = d[hdr_end:]
w = 960
def at(x, y): i = (y * w + x) * 3; return px[i:i+3]
assert len(px) == 960 * 650 * 3
assert at(100, 300)[0] < 40 and at(800, 300)[0] > 200, (at(100, 300), at(800, 300))
white = [at(x, 10)[0] > 240 for x in range(960)]
bars = sum(1 for x in range(960) if white[x] and (x == 0 or not white[x - 1]))
assert bars == 4, bars   # cam 3 -> 4 bars of 100 px (50 px at half size)
print("snap pixels ok")
EOF

"$T/nkcam" serve 5591 1,3 640 400 > "$T/serve.log" 2>&1 &
pid=$!
sleep 0.5
python3 ../nkcam-view.py 3 3 5591 | tee "$T/view.txt"
kill -INT $pid; wait $pid || true
cat "$T/serve.log"
fps=$(sed -n 's/.*= \([0-9.]*\) fps.*/\1/p' "$T/view.txt")
python3 -c "import sys; sys.exit(0 if float('$fps') > 25 else 1)" || fail "stream fps $fps"
grep -q "cam 1: [1-9]" "$T/serve.log" || fail "cam 1 kept being drained"
e=$(sed -n "s/^empty answers //p" "$T/serve.log"); [ "${e:-999}" -lt 60 ] || fail "$e empty answers in 3.5 s (each is an error line in the car's log)"

# with a token: a stranger gets nothing, the right client gets pictures, and it ends with the client
"$T/nkcam" serve 5592 1,3 576 390 secret123 49,4,74,27 > "$T/tok.log" 2>&1 &
pid=$!
python3 - <<'EOF' || fail "token"
import socket, struct, time
def conn():
    for _ in range(50):
        try: return socket.create_connection(("127.0.0.1", 5592), timeout=3)
        except OSError: time.sleep(0.05)
    raise SystemExit("no server")
s = conn(); s.sendall(b"secretXXX\x03")
try: assert s.recv(1) == b"", "a stranger got data"
except ConnectionResetError: pass
s = conn(); s.sendall(b"secret123" + bytes([3]))
def read(n):
    b = b""
    while len(b) < n:
        k = s.recv(n - len(b)); assert k; b += k
    return b
def frame():
    m, cam, w, h, seq, age = struct.unpack("<6I", read(24)); assert m == 0x4E4B4346 and (w, h) == (576, 390)
    read(w * h * 2); return cam, seq, age
assert frame()[0] == 3
time.sleep(1)                       # a client that stalls must not then be fed old pictures
old = [frame()[2] for _ in range(6)]
assert max(old[3:]) < 100, old
s.sendall(bytes([1]))
for _ in range(8):
    if frame()[0] == 1: break
else: raise SystemExit("never changed camera")
print("token, newest frame, camera change ok; ages", old)
EOF
sleep 0.5
kill -0 $pid 2>/dev/null && fail "still holding the cameras after the client left"
grep -q "the app left" "$T/tok.log" || fail "log: $(cat "$T/tok.log")"
grep -q "stranger" "$T/tok.log" || fail "no stranger line"
rm -rf "$T" cam3-stream.ppm
echo "ALL OK"
