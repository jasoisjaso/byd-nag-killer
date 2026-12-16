#!/usr/bin/env bash
# Build the BYD Pulse APK with bare build-tools (no Gradle).
# Needs: JDK (javac), android-30 android.jar, build-tools (aapt2, d8, zipalign, apksigner).
set -euo pipefail
cd "$(dirname "$0")"

BT="${BT:-../tools/build-tools}"                        # build-tools 36; r34 d8 crashes on JDK 27
ANDROID_JAR="${ANDROID_JAR:-../tools/platforms/android-30.jar}"
if [ -z "${JAVA_HOME:-}" ]; then   # Homebrew JDK on a Mac, else whatever java is on PATH
  JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home
  [ -d "$JAVA_HOME" ] || JAVA_HOME=$(java -XshowSettings:properties -version 2>&1 | awk '/java.home/ {print $3}')
fi
export JAVA_HOME
[ -x "$JAVA_HOME/bin/javac" ] || { echo "no javac at '$JAVA_HOME' (install a JDK 17+ or set JAVA_HOME)" >&2; exit 1; }
JAVAC="$JAVA_HOME/bin/javac"
PKG="au.m1ckyb.bydpulse"
APK_OUT="build/bydpulse.apk"
KEYSTORE="keys/bydpulse.keystore"   # created on first build; KEEP IT: a new key cannot update the installed app

if [ ! -f "$ANDROID_JAR" ] || [ ! -x "$BT/aapt2" ]; then
  echo "build tools missing: run tools/get-tools.sh first" >&2
  exit 1
fi

rm -rf build && mkdir -p build/classes build/dex build/assets build/gen
cp watchdog.sh build/assets/bydpulse_watchdog.sh   # the app uploads it to /data/local/tmp itself
if [ -x ../driver-shortcut/build.sh ]; then
  (cd ../driver-shortcut && ./build.sh)
  cp ../driver-shortcut/build/bydpulse-driver.apk build/assets/bydpulse-driver.apk
fi

# Resources (launcher icon + drawables). Link first: it generates R.java for javac.
# --rename-manifest-package keeps Java package au.jaso.naglab for clean upstream merges
# while installing as au.m1ckyb.bydpulse side-by-side with Nag Killer.
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  --rename-manifest-package "$PKG" -A build/assets --java build/gen build/res.zip

# shellcheck disable=SC2046  # source paths contain no whitespace
"$JAVAC" --release 8 -XDstringConcat=inline -nowarn -classpath "$ANDROID_JAR" -d build/classes \
  $(find src build/gen -name '*.java')
# shellcheck disable=SC2046
"$BT/d8" --min-api 29 --lib "$ANDROID_JAR" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q -j ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

if [ ! -f "$KEYSTORE" ]; then
  if [ "${NK_RELEASE:-}" = 1 ]; then
    echo "NK_RELEASE=1 but $KEYSTORE is missing: put the release keystore back, don't make a new one" >&2
    exit 1
  fi
  echo "note: no $KEYSTORE, making a new signing key (your own builds only; it can't update a released install)" >&2
  mkdir -p "$(dirname "$KEYSTORE")"
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" -storepass bydpulse -keypass bydpulse \
    -alias bydpulse -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=BYDPulse" >/dev/null
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:bydpulse --key-pass pass:bydpulse \
  --out "$APK_OUT" build/aligned.apk
"$BT/apksigner" verify "$APK_OUT"
echo "built $(pwd)/$APK_OUT"
