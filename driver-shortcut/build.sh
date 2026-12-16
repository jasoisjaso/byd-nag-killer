#!/usr/bin/env bash
# Build the standalone "Who's Driving?" dock shortcut APK (au.m1ckyb.bydpulse.driver).
set -euo pipefail
cd "$(dirname "$0")"

BT="${BT:-../tools/build-tools}"
ANDROID_JAR="${ANDROID_JAR:-../tools/platforms/android-30.jar}"
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home
  [ -d "$JAVA_HOME" ] || JAVA_HOME=$(java -XshowSettings:properties -version 2>&1 | awk '/java.home/ {print $3}')
fi
export JAVA_HOME
JAVAC="$JAVA_HOME/bin/javac"
APK_OUT="build/bydpulse-driver.apk"
KEYSTORE="../app/keys/bydpulse.keystore"

rm -rf build && mkdir -p build/res build/classes build/dex build/gen
cp -r ../app/res/mipmap-* build/res/

"$BT/aapt2" compile --dir build/res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  --java build/gen build/res.zip

# shellcheck disable=SC2046
"$JAVAC" --release 8 -XDstringConcat=inline -nowarn -classpath "$ANDROID_JAR" -d build/classes \
  $(find src build/gen -name '*.java')
# shellcheck disable=SC2046
"$BT/d8" --min-api 29 --lib "$ANDROID_JAR" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q -j ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:bydpulse --key-pass pass:bydpulse \
  --out "$APK_OUT" build/aligned.apk
"$BT/apksigner" verify "$APK_OUT"
echo "built $(pwd)/$APK_OUT ($(wc -c < "$APK_OUT") bytes)"
