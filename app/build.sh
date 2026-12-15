#!/usr/bin/env bash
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
KEYSTORE="keys/driverprofiles.keystore"   # created on first build; KEEP IT: a new key cannot update the installed app

if [ ! -f "$ANDROID_JAR" ] || [ ! -x "$BT/aapt2" ]; then
  echo "build tools missing: run tools/get-tools.sh first" >&2
  exit 1
fi

rm -rf build && mkdir -p build/classes build/dex build/assets build/gen
mkdir -p build/assets/lang   # the languages
for f in lang/*.txt; do case "$(basename "$f")" in zz.txt|zr.txt) ;; *) cp "$f" build/assets/lang/;; esac; done   # the pseudo-languages are for debug builds only
[ -n "${DEBUG:-}" ] && python3 tools/pseudo-lang.py build/assets/lang
mkdir -p build/assets/vehicles && cp vehicles/*.json build/assets/vehicles/   # the car models
cp watchdog.sh build/assets/driverprofiles_watchdog.sh   # the app uploads it to /data/local/tmp itself

# The home screen card add-on (homecard/): its own tiny APK, signed with the same key so the two apps can trust each other. It is built first
# because the app carries it as an asset and installs it from Settings.
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" -storepass driverprofiles -keypass driverprofiles \
    -alias driverprofiles -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=DriverProfiles" >/dev/null
fi
sign() { "$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:driverprofiles --key-pass pass:driverprofiles --out "$2" "$1" && "$BT/apksigner" verify "$2"; }
mkdir -p build/homecard/classes build/homecard/dex build/homecard/res/mipmap-hdpi
cp -R homecard/res/. build/homecard/res/
cp res/mipmap-hdpi/ic_launcher.png build/homecard/res/mipmap-hdpi/   # the car's own density; it is only seen in lists of apps
"$BT/aapt2" compile --dir build/homecard/res -o build/homecard/res.zip
"$BT/aapt2" link -o build/homecard/unsigned.apk -I "$ANDROID_JAR" --manifest homecard/AndroidManifest.xml build/homecard/res.zip
# shellcheck disable=SC2046
"$JAVAC" --release 8 -XDstringConcat=inline -nowarn -classpath "$ANDROID_JAR" -d build/homecard/classes $(find homecard/src -name '*.java')
# shellcheck disable=SC2046
"$BT/d8" --min-api 29 --lib "$ANDROID_JAR" --output build/homecard/dex $(find build/homecard/classes -name '*.class')
(cd build/homecard/dex && zip -q -j ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/homecard/unsigned.apk build/homecard/aligned.apk
sign build/homecard/aligned.apk build/assets/homecard.apk

# Resources (launcher icon + drawables). Link first: it generates R.java for javac.
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link ${DEBUG:+--debug-mode} -o build/unsigned.apk -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  -A build/assets --java build/gen build/res.zip

# shellcheck disable=SC2046  # source paths contain no whitespace
"$JAVAC" --release 8 -XDstringConcat=inline -nowarn -classpath "$ANDROID_JAR" -d build/classes \
  $(find src build/gen -name '*.java')
# shellcheck disable=SC2046
"$BT/d8" --min-api 29 --lib "$ANDROID_JAR" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q -j ../unsigned.apk classes.dex)


"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

sign build/aligned.apk build/driverprofiles.apk
echo "built $(pwd)/build/driverprofiles.apk"
