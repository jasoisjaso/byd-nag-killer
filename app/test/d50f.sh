#!/usr/bin/env bash
# The Sealion 5 / D50F test code against a fake classic BYD SDK (test/fakebyd), on Robolectric.
# Uses the same tools as screens.sh (tools/get-screen-tools.sh once).
set -euo pipefail
cd "$(dirname "$0")/.."
ANDROID_JAR="${ANDROID_JAR:-../tools/platforms/android-30.jar}"
LIB="${SCREEN_TOOLS:-../tools/screens}"
J="${SCREENS_JAVA_HOME:-${JAVA_HOME:-}}"
if [ -z "$J" ]; then   # Homebrew JDK 21 on a Mac, else whatever java is on PATH (as run.sh and screens.sh do)
  J=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
  [ -d "$J" ] || J=$(java -XshowSettings:properties -version 2>&1 | awk '/java.home/ {print $3}')
fi
[ -x "$J/bin/javac" ] || { echo "no javac at '$J' (set SCREENS_JAVA_HOME to a JDK 17 to 21)" >&2; exit 1; }
OUT=build/d50f
[ -d build/gen ] || { echo "run ./build.sh first (R.java)" >&2; exit 1; }
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/fake" "$OUT/cfg/com/android/tools"
CP=$(printf '%s:' "$LIB"/*.jar)
# shellcheck disable=SC2046
"$J/bin/javac" -nowarn -classpath "$ANDROID_JAR" -d "$OUT/fake" $(find test/fakebyd -name '*.java')
# the app's code (without R: these classes don't use it) against android.jar + the fake SDK
"$J/bin/javac" --release 8 -nowarn -Xlint:-options -classpath "$ANDROID_JAR:$OUT/fake" -d "$OUT/classes" \
  src/au/jaso/naglab/D50fPlan.java src/au/jaso/naglab/D50fCar.java src/au/jaso/naglab/D50fShell.java \
  src/au/jaso/naglab/D50fTest.java src/au/jaso/naglab/D50fKeep.java src/au/jaso/naglab/D50fKeepPlan.java src/au/jaso/naglab/D50fProbe.java src/au/jaso/naglab/D50fSeats.java src/au/jaso/naglab/D50fLights.java src/au/jaso/naglab/D50fPhones.java src/au/jaso/naglab/CarFamily.java \
  src/au/jaso/naglab/AdbLocal.java src/au/jaso/naglab/HelperSetup.java src/au/jaso/naglab/HelperScript.java \
  -sourcepath src:build/gen
"$J/bin/javac" -nowarn -classpath "$OUT/classes:$OUT/fake:$ANDROID_JAR:$CP" -d "$OUT/classes" test/au/jaso/naglab/D50fCarTest.java test/au/jaso/naglab/D50fKeepCarTest.java test/au/jaso/naglab/D50fKeepPlanTest.java
cat > "$OUT/cfg/com/android/tools/test_config.properties" <<CFG
android_merged_manifest=$PWD/AndroidManifest.xml
android_custom_package=au.jaso.naglab
CFG
"$J/bin/java" -Drobolectric.dependency.dir="$LIB" -cp "$OUT/classes:$OUT/fake:$OUT/cfg:$CP$ANDROID_JAR" \
  org.junit.runner.JUnitCore au.jaso.naglab.D50fCarTest au.jaso.naglab.D50fKeepCarTest
