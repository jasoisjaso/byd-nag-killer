#!/usr/bin/env bash
# Mac-side unit tests for the pure-Java parts (CarShell, HelperScript, Report). Needs ~/.android/adbkey (made by adb).
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home
  [ -d "$JAVA_HOME" ] || JAVA_HOME=$(java -XshowSettings:properties -version 2>&1 | awk '/java.home/ {print $3}')
fi
export JAVA_HOME
rm -rf build/test && mkdir -p build/test
# app sources with the same --release 8 as build.sh, so a Java 9+ API cannot sneak past the tests
"$JAVA_HOME/bin/javac" --release 8 -nowarn -d build/test src/com/chrisfriday/driverprofiles/AdbLocal.java src/com/chrisfriday/driverprofiles/CarShell.java src/com/chrisfriday/driverprofiles/ShellWrite.java src/com/chrisfriday/driverprofiles/HelperScript.java src/com/chrisfriday/driverprofiles/HomeCardScript.java src/com/chrisfriday/driverprofiles/Report.java src/com/chrisfriday/driverprofiles/DexConsts.java src/com/chrisfriday/driverprofiles/CarReading.java src/com/chrisfriday/driverprofiles/CarEvents.java src/com/chrisfriday/driverprofiles/Colors.java src/com/chrisfriday/driverprofiles/ProbeLog.java src/com/chrisfriday/driverprofiles/KeyEvents.java src/com/chrisfriday/driverprofiles/PacketField.java src/com/chrisfriday/driverprofiles/MemoryEvents.java src/com/chrisfriday/driverprofiles/ProbePhones.java src/com/chrisfriday/driverprofiles/ButtonSpec.java src/com/chrisfriday/driverprofiles/Describe.java src/com/chrisfriday/driverprofiles/profiles/*.java
"$JAVA_HOME/bin/javac" -nowarn -cp build/test -d build/test test/com/chrisfriday/driverprofiles/AdbLocalTest.java test/com/chrisfriday/driverprofiles/PretendCar.java test/com/chrisfriday/driverprofiles/CarShellTest.java test/com/chrisfriday/driverprofiles/HelperScriptTest.java test/com/chrisfriday/driverprofiles/HomeCardScriptTest.java test/com/chrisfriday/driverprofiles/ShellWriteTest.java test/com/chrisfriday/driverprofiles/ReportTest.java test/com/chrisfriday/driverprofiles/DexConstsTest.java test/com/chrisfriday/driverprofiles/DexShorties.java test/com/chrisfriday/driverprofiles/profiles/CarSends.java test/com/chrisfriday/driverprofiles/ButtonSpecTest.java test/com/chrisfriday/driverprofiles/DescribeTest.java test/com/chrisfriday/driverprofiles/CarEventsTest.java test/com/chrisfriday/driverprofiles/ThemeColorsTest.java test/com/chrisfriday/driverprofiles/ProbeLogTest.java test/com/chrisfriday/driverprofiles/profiles/ProfilesTest.java test/com/chrisfriday/driverprofiles/profiles/DriveStartTest.java test/com/chrisfriday/driverprofiles/profiles/LoadHistoryTest.java test/com/chrisfriday/driverprofiles/profiles/LoadFlowTest.java test/com/chrisfriday/driverprofiles/profiles/AlertTickTest.java test/com/chrisfriday/driverprofiles/profiles/AlertSwitchTest.java test/com/chrisfriday/driverprofiles/profiles/AlertWireTest.java test/com/chrisfriday/driverprofiles/profiles/SealionPartsPortTest.java test/com/chrisfriday/driverprofiles/profiles/PartsCapabilityTest.java test/com/chrisfriday/driverprofiles/profiles/BydPartsTest.java test/com/chrisfriday/driverprofiles/profiles/MovementWireTest.java test/com/chrisfriday/driverprofiles/profiles/CaptureTest.java test/com/chrisfriday/driverprofiles/profiles/PhonesTest.java test/com/chrisfriday/driverprofiles/profiles/BuildPolicyTest.java test/com/chrisfriday/driverprofiles/profiles/LoaderPartsTest.java test/com/chrisfriday/driverprofiles/profiles/EvoGatesTest.java test/com/chrisfriday/driverprofiles/profiles/MediaVolumeTest.java test/com/chrisfriday/driverprofiles/profiles/MovementTest.java test/com/chrisfriday/driverprofiles/profiles/RosterTest.java test/com/chrisfriday/driverprofiles/profiles/SettingSchemaTest.java test/com/chrisfriday/driverprofiles/profiles/TestLang.java test/com/chrisfriday/driverprofiles/profiles/LangTest.java test/com/chrisfriday/driverprofiles/profiles/VehicleDefTest.java test/com/chrisfriday/driverprofiles/profiles/ValidationTest.java test/com/chrisfriday/driverprofiles/profiles/ValidationWriteTest.java test/com/chrisfriday/driverprofiles/profiles/CheckRunTest.java test/com/chrisfriday/driverprofiles/profiles/WireTest.java test/com/chrisfriday/driverprofiles/profiles/SpokenAlertsTest.java test/com/chrisfriday/driverprofiles/profiles/EvoWireTest.java test/com/chrisfriday/driverprofiles/profiles/UploadPageTest.java test/com/chrisfriday/driverprofiles/profiles/CropMathTest.java test/com/chrisfriday/driverprofiles/profiles/AlertsTest.java test/com/chrisfriday/driverprofiles/profiles/GatesTest.java test/com/chrisfriday/driverprofiles/profiles/ArrivalTest.java test/com/chrisfriday/driverprofiles/profiles/ArrivalSequenceTest.java test/com/chrisfriday/driverprofiles/profiles/NavigationTest.java test/com/chrisfriday/driverprofiles/profiles/AppSettingsTest.java test/com/chrisfriday/driverprofiles/profiles/StagedPhotosTest.java test/com/chrisfriday/driverprofiles/profiles/UploadServerTest.java test/com/chrisfriday/driverprofiles/profiles/BrightnessTest.java test/com/chrisfriday/driverprofiles/profiles/EchoFilterTest.java test/com/chrisfriday/driverprofiles/profiles/SeatFansTest.java test/com/chrisfriday/driverprofiles/profiles/ManualScheduler.java test/com/chrisfriday/driverprofiles/profiles/AlertRoundTest.java test/com/chrisfriday/driverprofiles/profiles/HomeTextTest.java test/com/chrisfriday/driverprofiles/profiles/PhotoMathTest.java test/com/chrisfriday/driverprofiles/profiles/LoadedBubbleTest.java test/com/chrisfriday/driverprofiles/profiles/BubbleStageTest.java test/com/chrisfriday/driverprofiles/profiles/CardSwitchTest.java test/com/chrisfriday/driverprofiles/profiles/ChangePromptTest.java test/com/chrisfriday/driverprofiles/profiles/PickerDismissalTest.java test/com/chrisfriday/driverprofiles/profiles/SettingRowTest.java test/com/chrisfriday/driverprofiles/profiles/EvoTelemetryTest.java test/com/chrisfriday/driverprofiles/profiles/AmbientWireTest.java test/com/chrisfriday/driverprofiles/profiles/AmbientFitmentTest.java test/com/chrisfriday/driverprofiles/profiles/SeatHeatWireTest.java test/com/chrisfriday/driverprofiles/profiles/PhonePickTest.java test/com/chrisfriday/driverprofiles/profiles/HudAutoTest.java test/com/chrisfriday/driverprofiles/profiles/HudAutoTickTest.java test/com/chrisfriday/driverprofiles/profiles/HudAutoPortTest.java test/com/chrisfriday/driverprofiles/profiles/HudAutoBrightnessTest.java test/com/chrisfriday/driverprofiles/profiles/SettingFactsTest.java test/com/chrisfriday/driverprofiles/profiles/AlertCapabilityTest.java test/com/chrisfriday/driverprofiles/profiles/CarReadsTest.java test/com/chrisfriday/driverprofiles/profiles/CarPlaySwitchTest.java test/com/chrisfriday/driverprofiles/profiles/CarPlayFollowTest.java test/com/chrisfriday/driverprofiles/profiles/CarPlayMoveTest.java test/com/chrisfriday/driverprofiles/profiles/CarPlayCheckTest.java test/com/chrisfriday/driverprofiles/profiles/PhoneOnLoadTest.java test/com/chrisfriday/driverprofiles/profiles/CheckLogTest.java test/com/chrisfriday/driverprofiles/profiles/SurfaceShadeTest.java test/com/chrisfriday/driverprofiles/profiles/ElevationTest.java test/com/chrisfriday/driverprofiles/profiles/DepthRulesTest.java
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.AdbLocalTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.CarShellTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.HelperScriptTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.HomeCardScriptTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.ShellWriteTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.ReportTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.ButtonSpecTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.DescribeTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.CarEventsTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.ThemeColorsTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.ProbeLogTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.ProfilesTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.DriveStartTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.LoadHistoryTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.LoadFlowTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.AlertTickTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.AlertSwitchTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.AlertWireTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.SealionPartsPortTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.PartsCapabilityTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.BydPartsTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.MovementWireTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CaptureTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.PhonesTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.BuildPolicyTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.LoaderPartsTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.EvoGatesTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.MediaVolumeTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.MovementTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.RosterTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.SettingSchemaTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.LangTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.VehicleDefTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.ValidationTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.ValidationWriteTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CheckRunTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.WireTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.SpokenAlertsTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.EvoWireTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.UploadPageTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CropMathTest
python3 tools/gen-upload-page.py --check
[ -f ../tools/validation/test-validation-tools.py ] && python3 -B ../tools/validation/test-validation-tools.py   # the maintainer's car tooling; a checkout without it skips this
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.AlertsTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.GatesTest
TS_IMAGE_JAR=${TS_IMAGE_JAR-}
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.DexConstsTest "${TS_FRAMEWORK_JAR:-}" "$TS_IMAGE_JAR"
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.ArrivalTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.ArrivalSequenceTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.NavigationTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.AppSettingsTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.StagedPhotosTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.UploadServerTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.BrightnessTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.EchoFilterTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.SeatFansTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.AlertRoundTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.HomeTextTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.PhotoMathTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.LoadedBubbleTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.BubbleStageTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CardSwitchTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.ChangePromptTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.PickerDismissalTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.SettingRowTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.EvoTelemetryTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.AmbientWireTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.AmbientFitmentTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.SeatHeatWireTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.PhonePickTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.HudAutoTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.HudAutoTickTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.HudAutoPortTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.HudAutoBrightnessTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.SettingFactsTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.AlertCapabilityTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CarReadsTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CarPlaySwitchTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CarPlayFollowTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CarPlayMoveTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CarPlayCheckTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.PhoneOnLoadTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.CheckLogTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.SurfaceShadeTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.ElevationTest
"$JAVA_HOME/bin/java" -cp build/test com.chrisfriday.driverprofiles.profiles.DepthRulesTest
