#!/usr/bin/env bash
# Lists the keys a language is missing (English fills them in), unknown keys and changed {0} placeholders.
# usage: app/tools/check-lang.sh [code ...]     (no code = every file in app/lang except English). Exit 1 on an unknown key or wrong placeholder.
set -euo pipefail
cd "$(dirname "$0")/.."
JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home}"; [ -d "$JAVA_HOME" ] || JAVA_HOME=$(java -XshowSettings:properties -version 2>&1 | awk '/java.home/ {print $3}')
rm -rf build/langcheck && mkdir -p build/langcheck
"$JAVA_HOME/bin/javac" --release 8 -nowarn -d build/langcheck src/com/chrisfriday/driverprofiles/profiles/Lang.java test/com/chrisfriday/driverprofiles/profiles/LangTest.java test/com/chrisfriday/driverprofiles/profiles/LangCheck.java \
  src/com/chrisfriday/driverprofiles/profiles/*.java 2>/dev/null
"$JAVA_HOME/bin/java" -cp build/langcheck com.chrisfriday.driverprofiles.profiles.LangCheck "$@"
