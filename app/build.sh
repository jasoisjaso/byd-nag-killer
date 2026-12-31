#!/usr/bin/env bash
# Build the Nag Killer APK with bare build-tools (no Gradle).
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
KEYSTORE="keys/naglab.keystore"   # created on first build; KEEP IT: a new key cannot update the installed app
# SHA-256 of the certificate every published release is signed with (public, not a secret).
# NK_RELEASE=1 ./build.sh refuses to make an APK signed with anything else: an APK with another
# key can't update the app on owners' cars, and the in-app update would fail for everyone.
RELEASE_CERT=5384d3fe90cd28dd8837cf8316ac2652e869c54e4bbb737a583818d76540b8c1

if [ ! -f "$ANDROID_JAR" ] || [ ! -x "$BT/aapt2" ]; then
  echo "build tools missing: run tools/get-tools.sh first" >&2
  exit 1
fi

rm -rf build && mkdir -p build/classes build/dex build/assets build/gen
cp nkcam/nkcam build/assets/nkcam   # side camera tool, built by nkcam/build.sh
cp watchdog.sh build/assets/naglab_watchdog.sh   # the app uploads it to /data/local/tmp itself

# Resources (launcher icon + drawables). Link first: it generates R.java for javac.
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  -A build/assets --java build/gen build/res.zip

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
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" -storepass naglab -keypass naglab \
    -alias naglab -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=NagLab" >/dev/null
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:naglab --key-pass pass:naglab \
  --out build/naglab.apk build/aligned.apk
"$BT/apksigner" verify build/naglab.apk
CERT=$("$BT/apksigner" verify --print-certs build/naglab.apk 2>/dev/null \
  | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
if [ "$CERT" != "$RELEASE_CERT" ]; then
  if [ "${NK_RELEASE:-}" = 1 ]; then
    echo "NK_RELEASE=1 but the APK is signed with $CERT, not the release key: not a release" >&2
    rm -f build/naglab.apk
    exit 1
  fi
  echo "note: signed with your own key ($CERT), not the release key" >&2
fi
echo "built $(pwd)/build/naglab.apk"
