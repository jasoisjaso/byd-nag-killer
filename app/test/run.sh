#!/usr/bin/env bash
# Mac-side unit tests for the pure-Java parts (AdbLocal, HelperScript, Report, DexConsts, Trips, Routes, Version, Seats, Share, KeepWifi, DriverKeys, Nag, Words, KeepOffTries, EventLog, SettingsFile, NavWake, BackupCode).
# Needs ~/.android/adbkey (made by adb).
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home
  [ -d "$JAVA_HOME" ] || JAVA_HOME=$(java -XshowSettings:properties -version 2>&1 | awk '/java.home/ {print $3}')
fi
export JAVA_HOME
rm -rf build/test && mkdir -p build/test
# app sources with the same --release 8 as build.sh, so a Java 9+ API cannot sneak past the tests
"$JAVA_HOME/bin/javac" --release 8 -nowarn -d build/test src/au/jaso/naglab/AdbLocal.java src/au/jaso/naglab/HelperScript.java src/au/jaso/naglab/Report.java src/au/jaso/naglab/DexConsts.java src/au/jaso/naglab/Trips.java src/au/jaso/naglab/Version.java src/au/jaso/naglab/Seats.java src/au/jaso/naglab/Sunshade.java src/au/jaso/naglab/HotStart.java src/au/jaso/naglab/AutoOpen.java src/au/jaso/naglab/AutoOpener.java src/au/jaso/naglab/NavWake.java src/au/jaso/naglab/CabinLight.java src/au/jaso/naglab/DriverStart.java src/au/jaso/naglab/AdbKeep.java src/au/jaso/naglab/Share.java src/au/jaso/naglab/KeepWifi.java src/au/jaso/naglab/SleepGap.java src/au/jaso/naglab/StartupWifi.java src/au/jaso/naglab/DriverKeys.java src/au/jaso/naglab/Nag.java src/au/jaso/naglab/Words.java src/au/jaso/naglab/KeepOffTries.java src/au/jaso/naglab/EventLog.java src/au/jaso/naglab/Units.java src/au/jaso/naglab/CarPaint.java src/au/jaso/naglab/CarFamily.java src/au/jaso/naglab/CarModel.java src/au/jaso/naglab/DmsMode.java src/au/jaso/naglab/LaneMode.java src/au/jaso/naglab/Live.java src/au/jaso/naglab/HookTries.java src/au/jaso/naglab/MobileLift.java src/au/jaso/naglab/PowerGate.java src/au/jaso/naglab/SettingsFile.java src/au/jaso/naglab/DailyReport.java src/au/jaso/naglab/BatteryProbe.java src/au/jaso/naglab/DashStyle.java src/au/jaso/naglab/PowerCadence.java src/au/jaso/naglab/Preheat.java src/au/jaso/naglab/PanelCover.java src/au/jaso/naglab/PreheatControl.java src/au/jaso/naglab/D50fKeepPlan.java src/au/jaso/naglab/WifiJoin.java src/au/jaso/naglab/Glide.java src/au/jaso/naglab/TwelveVolt.java src/au/jaso/naglab/D50fPlan.java src/au/jaso/naglab/PhonePlan.java src/au/jaso/naglab/PhoneFollow.java src/au/jaso/naglab/TripSums.java src/au/jaso/naglab/Routes.java src/au/jaso/naglab/MapLabels.java src/au/jaso/naglab/ReleaseNotes.java src/au/jaso/naglab/ChargeSums.java src/au/jaso/naglab/HelperHandoff.java src/au/jaso/naglab/RangeSide.java src/au/jaso/naglab/SongTime.java src/au/jaso/naglab/SideCamPlan.java src/au/jaso/naglab/CarId.java src/au/jaso/naglab/DriverPage.java src/au/jaso/naglab/Comfort.java src/au/jaso/naglab/FbtYear.java src/au/jaso/naglab/BackupCode.java src/au/jaso/naglab/MapRules.java src/au/jaso/naglab/WifiHold.java src/au/jaso/naglab/HomeCards.java src/au/jaso/naglab/RackMode.java
"$JAVA_HOME/bin/javac" -nowarn -cp build/test -d build/test test/au/jaso/naglab/AdbLocalTest.java test/au/jaso/naglab/BatteryProbeTest.java test/au/jaso/naglab/HelperScriptTest.java test/au/jaso/naglab/ReportTest.java test/au/jaso/naglab/DexConstsTest.java test/au/jaso/naglab/TripsTest.java test/au/jaso/naglab/VersionTest.java test/au/jaso/naglab/SeatsTest.java test/au/jaso/naglab/SunshadeTest.java test/au/jaso/naglab/HotStartTest.java test/au/jaso/naglab/AutoOpenTest.java test/au/jaso/naglab/NavWakeTest.java test/au/jaso/naglab/CabinLightTest.java test/au/jaso/naglab/DriverStartTest.java test/au/jaso/naglab/AdbKeepTest.java test/au/jaso/naglab/ShareTest.java test/au/jaso/naglab/BatteryCheckTest.java test/au/jaso/naglab/KeepWifiTest.java test/au/jaso/naglab/SleepGapTest.java test/au/jaso/naglab/StartupWifiTest.java test/au/jaso/naglab/DriversTest.java test/au/jaso/naglab/NagTest.java test/au/jaso/naglab/WordsTest.java test/au/jaso/naglab/KeepOffTriesTest.java test/au/jaso/naglab/EventLogTest.java test/au/jaso/naglab/UnitsTest.java test/au/jaso/naglab/CarPaintTest.java test/au/jaso/naglab/CarFamilyTest.java test/au/jaso/naglab/CarModelTest.java test/au/jaso/naglab/DmsModeTest.java test/au/jaso/naglab/LaneModeTest.java test/au/jaso/naglab/LiveTest.java test/au/jaso/naglab/HookTriesTest.java test/au/jaso/naglab/MobileLiftTest.java test/au/jaso/naglab/PowerGateTest.java test/au/jaso/naglab/SettingsFileTest.java test/au/jaso/naglab/DailyReportTest.java test/au/jaso/naglab/DashStyleTest.java test/au/jaso/naglab/PowerCadenceTest.java test/au/jaso/naglab/PreheatTest.java test/au/jaso/naglab/PanelCoverTest.java test/au/jaso/naglab/PreheatControlTest.java test/au/jaso/naglab/D50fKeepPlanTest.java test/au/jaso/naglab/WifiJoinTest.java test/au/jaso/naglab/GlideTest.java test/au/jaso/naglab/TwelveVoltTest.java test/au/jaso/naglab/D50fPlanTest.java test/au/jaso/naglab/PhonePlanTest.java test/au/jaso/naglab/PhoneFollowTest.java test/au/jaso/naglab/TripSumsTest.java test/au/jaso/naglab/RoutesTest.java test/au/jaso/naglab/MapLabelsTest.java test/au/jaso/naglab/ReleaseNotesTest.java test/au/jaso/naglab/ChargeSumsTest.java test/au/jaso/naglab/HelperHandoffTest.java test/au/jaso/naglab/RangeSideTest.java test/au/jaso/naglab/SongTimeTest.java test/au/jaso/naglab/SideCamPlanTest.java test/au/jaso/naglab/CarIdTest.java test/au/jaso/naglab/DriverPageTest.java test/au/jaso/naglab/ComfortTest.java test/au/jaso/naglab/FbtYearTest.java test/au/jaso/naglab/BackupCodeTest.java test/au/jaso/naglab/MapRulesTest.java test/au/jaso/naglab/WifiHoldTest.java test/au/jaso/naglab/HomeCardsTest.java test/au/jaso/naglab/RackModeTest.java
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.AdbLocalTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.HelperScriptTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.HelperHandoffTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.ReportTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.TripsTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.TripSumsTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.RoutesTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.MapLabelsTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.MapRulesTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.ReleaseNotesTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.ChargeSumsTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.DailyReportTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.BatteryProbeTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.PowerCadenceTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.PreheatTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.PanelCoverTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.PreheatControlTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.D50fKeepPlanTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.WifiJoinTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.WifiHoldTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.HomeCardsTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.RackModeTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.GlideTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.DashStyleTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.RangeSideTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.SongTimeTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.SideCamPlanTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.CarIdTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.TwelveVoltTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.D50fPlanTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.PhonePlanTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.PhoneFollowTest
# again with the default time zone of cars with daylight saving (EU, southern Australia)
for tz in Australia/Sydney Europe/Berlin; do
  "$JAVA_HOME/bin/java" -Duser.timezone="$tz" -cp build/test au.jaso.naglab.TripsTest | tail -1 | sed "s|\$| ($tz)|"
done
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.VersionTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.SeatsTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.SunshadeTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.HotStartTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.AutoOpenTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.NavWakeTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.AdbKeepTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.ShareTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.BatteryCheckTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.KeepWifiTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.SleepGapTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.StartupWifiTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.DmsModeTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.LaneModeTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.LiveTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.HookTriesTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.MobileLiftTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.DriversTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.BackupCodeTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.DriverPageTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.DriverStartTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.CabinLightTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.ComfortTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.FbtYearTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.NagTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.CarPaintTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.CarFamilyTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.PowerGateTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.CarModelTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.WordsTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.KeepOffTriesTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.EventLogTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.SettingsFileTest
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.UnitsTest
# needs a copy of the car's ts-framework.jar (BYD's file, not in the repo); skipped without one
# a second one from an EU car is checked too when it is there
"$JAVA_HOME/bin/java" -cp build/test au.jaso.naglab.DexConstsTest "${TS_FRAMEWORK_JAR:-../../byd-sealion7/downloads/byd-system/ts-framework.jar}" "${TS_FRAMEWORK_JAR_EU:-../../byd-sealion7/downloads/byd-system/ts-framework-eu.jar}"

# the watchdog script against stand-in car commands (about 30 s)
test/watchdog-test.sh
