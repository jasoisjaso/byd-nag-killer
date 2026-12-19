package au.jaso.naglab;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class BatteryProbeTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] a) {
        check(BatteryProbe.wanted("getChargeBatteryTemp") && BatteryProbe.wanted("getAcSubBatteryTemperature")
                && BatteryProbe.wanted("getBmsLowestCellTemp") && BatteryProbe.wanted("isBatteryPreheating")
                && BatteryProbe.wanted("getChargeTempCtlState"), "battery and heat getters are read");
        check(!BatteryProbe.wanted("setBatteryPreheat") && !BatteryProbe.wanted("setChargeBatteryTemp")
                && !BatteryProbe.wanted("startBatteryHeating") && !BatteryProbe.wanted("requestPreheat"),
                "nothing but get/is: never a set, start or request");
        check(!BatteryProbe.wanted("getSeatHeatingStateDriver") && !BatteryProbe.wanted("getSteeringWheelHeatingState")
                && !BatteryProbe.wanted("getMirrorHeatState") && !BatteryProbe.wanted("getRearWindowHeat"),
                "seat, wheel, mirror, glass heat left out");
        check(BatteryProbe.terrain("getRoadSurfaceMode") && BatteryProbe.terrain("getRoadSurfaceModeNormal")
                && BatteryProbe.terrain("getGoalRoadMode") && BatteryProbe.terrain("getSandAbsModeState")
                && BatteryProbe.terrain("getWadingPatternStateTips") && BatteryProbe.terrain("getSupportDrivingMode")
                && BatteryProbe.terrain("getDriveMode") && BatteryProbe.terrain("getTractionSceneConfig"),
                "terrain getters are read (#57)");
        check(!BatteryProbe.terrain("setRoadSurfaceMode") && !BatteryProbe.terrain("setDriveMode")
                && !BatteryProbe.terrain("getChargeBatteryTemp") && !BatteryProbe.terrain(null),
                "terrain probe: reads only, nothing else");
        boolean onlyGets = BatteryProbe.OTA_READS.length > 0;
        for (Object[] r : BatteryProbe.OTA_READS) {
            String m = (String) r[0];
            onlyGets &= BatteryProbe.READ_OK(m) && (r[1] == null || r[1] instanceof Integer);
        }
        check(onlyGets, "update service (#69): nothing but getters");
        check(!BatteryProbe.wanted("getAndResetBatteryHeatCount") && !BatteryProbe.wanted("getClearBatteryFaultResult")
                && !BatteryProbe.wanted("getBatteryCalibrationStart") && !BatteryProbe.wanted("getBmsSohLearnState")
                && !BatteryProbe.terrain("getResetDriveMode") && !BatteryProbe.terrain("getFactoryDriveMode"),
                "a get whose name says it resets, clears, calibrates or learns is never called");
        check(BatteryProbe.wanted("getRearSaveTemp") && BatteryProbe.wanted("getFridgeWorkSaveTemperature")
                && BatteryProbe.wanted("getTotalBatteryCapacity"), "plain getters seen on cars are still read");
        check(!BatteryProbe.wanted("getLaneAssistType") && !BatteryProbe.wanted("get") && !BatteryProbe.wanted(null)
                && !BatteryProbe.wanted("getter"), "unrelated getters left out");

        byte[] dex = ("junk\0Lcom/ts/lib/caradapter/body/ICarBodyService$Stub;\0more"
                + "\0Lcom/ts/lib/caradapter/energy/IEnergyService$Stub;\0Lcom/ts/lib/caradapter/body/ICarBodyService$Stub;"
                + "\0Lcom/ts/lib/caradapter/body/ICarBodyService$Stub$Proxy;\0Lcom/other/IThing$Stub;\0")
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        List<String> s = BatteryProbe.stubs(dex);
        check(s.size() == 2 && s.get(1).contains("energy"), "every car adapter stub once, others ignored (" + s + ")");
        check("body".equals(BatteryProbe.subName(s.get(0)))
                && "com.ts.lib.caradapter.energy.IEnergyService".equals(BatteryProbe.iface(s.get(1)))
                && BatteryProbe.subName("nope") == null, "lookup name and interface token from the stub");

        Map<String, Integer> consts = new LinkedHashMap<>();
        consts.put("TRANSACTION_getChargeBatteryTemp", 192);
        consts.put("TRANSACTION_setChargeBatteryTemp", 193);
        consts.put("TRANSACTION_getPowerLevel", 304);
        consts.put("DESCRIPTOR_LEN", 7);
        Map<String, Integer> g = BatteryProbe.getters(consts);
        check(g.size() == 1 && g.get("getChargeBatteryTemp") == 192, "only the wanted getters' numbers");

        check("-".equals(BatteryProbe.show(Integer.MIN_VALUE)) && "25".equals(BatteryProbe.show(25))
                && "-40".equals(BatteryProbe.show(-40)), "plain answers");
        check(BatteryProbe.show(Float.floatToIntBits(18.5f)).contains("as float 18.5"), "a float answer is shown as one");

        System.out.println(fails == 0 ? "BatteryProbeTest OK" : "BatteryProbeTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
