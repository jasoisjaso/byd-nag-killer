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

# with a token (what the client says : what the tool answers): a stranger gets nothing, not even
# the answer; the right client gets the answer and then pictures; each picture says when it was
# taken, so one that waited in the line reads as old; and it ends with the client
"$T/nkcam" serve 5592 1,3 576 390 secret123:proof456 49,4,74,27 > "$T/tok.log" 2>&1 &
pid=$!
python3 - <<'EOF' || fail "token"
import socket, struct, time
def conn():
    for _ in range(50):
        try:
            s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 576 * 390 * 2)   # as the app does
            s.settimeout(3); s.connect(("127.0.0.1", 5592)); return s
        except OSError: time.sleep(0.05)
    raise SystemExit("no server")
s = conn(); s.sendall(b"secretXXX\x03")
try: assert s.recv(1) == b"", "a stranger got data"
except ConnectionResetError: pass
s = conn(); s.sendall(b"secret123")
def read(n):
    b = b""
    while len(b) < n:
        k = s.recv(n - len(b)); assert k; b += k
    return b
assert read(8) == b"proof456", "the tool didn't say who it is"
s.sendall(bytes([3]))
def frame():   # the camera, and how old the picture is on arrival
    m, cam, w, h, seq, took = struct.unpack("<6I", read(24)); assert m == 0x4E4B4346 and (w, h) == (576, 390)
    read(w * h * 2)
    return cam, (int(time.clock_gettime(time.CLOCK_MONOTONIC) * 1000) - took) & 0xFFFFFFFF
cam, age = frame()
assert cam == 3 and age < 100, (cam, age)
time.sleep(1)                       # a client that stalls: what waited says it is old, then new ones again
ages = [frame()[1] for _ in range(14)]
assert 500 < ages[0] < 3000, ages
assert max(ages[10:]) < 100, ages
s.sendall(bytes([1]))
for _ in range(8):
    if frame()[0] == 1: break
else: raise SystemExit("never changed camera")
print("token, answer, honest ages, camera change ok; ages", ages)
EOF
sleep 0.5
kill -0 $pid 2>/dev/null && fail "still holding the cameras after the client left"
grep -q "the app left" "$T/tok.log" || fail "log: $(cat "$T/tok.log")"
grep -q "stranger" "$T/tok.log" || fail "no stranger line"

# the app's own hello (SideCamPlan.greet) and picture ages (SideCamPlan.takenAt) against the tool,
# and the same hello refusing a tool that answers wrong
javac -nowarn -d "$T/j" ../../src/au/jaso/naglab/SideCamPlan.java Bench.java
"$T/nkcam" serve 5593 1,3 576 390 hello111:itsme222 49,4,74,27 > "$T/j1.log" 2>&1 &
pid=$!
java -cp "$T/j" au.jaso.naglab.Bench 5593 hello111 itsme222 3 || fail "the app's hello against the tool"
wait $pid || true
"$T/nkcam" serve 5594 1,3 576 390 hello111:someone1 49,4,74,27 > "$T/j2.log" 2>&1 &
pid=$!
java -cp "$T/j" au.jaso.naglab.Bench 5594 hello111 itsme222 3 && fail "the app took a tool that answered wrong"
wait $pid || true

# started and then not wanted (out of D meanwhile): one hello and goodbye, and it lets go at once
"$T/nkcam" serve 5595 1,3 576 390 hello111:itsme222 49,4,74,27 > "$T/bye.log" 2>&1 &
pid=$!
python3 - <<'EOF' || fail "hello and goodbye"
import socket, time
for _ in range(50):
    try: s = socket.create_connection(("127.0.0.1", 5595), timeout=3); break
    except OSError: time.sleep(0.05)
else: raise SystemExit("no server")
s.sendall(b"hello111"); s.close()
EOF
sleep 1
kill -0 $pid 2>/dev/null && fail "sent away, and still holding the cameras a second later"
grep -q "the app left" "$T/bye.log" || fail "log: $(cat "$T/bye.log")"
rm -rf "$T" cam3-stream.ppm
echo "ALL OK"
