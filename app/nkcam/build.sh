#!/usr/bin/env bash
# Builds nkcam (the side camera tool the app starts as the shell user) for the car. Needs the Android NDK.
set -euo pipefail
cd "$(dirname "$0")"
NDK="${NDK:-$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/ndk/* | sort -V | tail -1)}"
"$(ls "$NDK"/toolchains/llvm/prebuilt/*/bin/aarch64-linux-android30-clang | head -1)" -O2 -Wall -Wextra -s -o nkcam nkcam.c -ldl -lm
