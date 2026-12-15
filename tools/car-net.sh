# Sourced by tools/car-day.sh and tools/car-check.sh: finding the car on the network.

# scan_for_car: the addresses on this Mac's network (a /24) that answer on the debugging port, one a line. SCAN_BASE=127.0.0 SCAN_PORT=... for a test.
scan_for_car() {
  local base="${SCAN_BASE:-}" port="${SCAN_PORT:-5555}" me=""
  if [[ -z "$base" ]]; then
    me=$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || true)
    [[ -n "$me" ]] || return 1
    base="${me%.*}"
  fi
  seq 1 254 | xargs -P 64 -I{} sh -c "nc -z -G 1 $base.{} $port 2>/dev/null && echo $base.{}" | grep -vxF "$me" | sort -t. -k4 -n
}
