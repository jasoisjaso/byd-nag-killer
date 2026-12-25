package au.jaso.naglab;

import java.io.File;
import java.util.Map;

/** Needs a copy of the car's ts-framework.jar (not in the repo: it's BYD's file).
 *  Pass its path as the first argument; skipped when absent. Numbers below are from the
 *  owner's AU Sealion 7 (checked with dexdump). */
public final class DexConstsTest {
    private static int fails;

    public static void main(String[] a) throws Exception {
        if (a.length == 0 || !new File(a[0]).isFile()) {
            System.out.println("DexConstsTest: skipped (no ts-framework.jar given)");
            return;
        }
        Map<String, Integer> m = DexConsts.read(new File(a[0]),
                "Lcom/ts/lib/caradapter/assist/ICarAssistAdapterService$Stub;");
        eq(m.get("TRANSACTION_getCpdStatus"), 187);
        eq(m.get("TRANSACTION_setCpdStatus"), 185);
        eq(m.get("TRANSACTION_getLaneAssistType"), 11);
        eq(m.get("TRANSACTION_setLaneAssistType"), 12);
        eq(m.get("TRANSACTION_getAiEmergencyBrakeState"), 46);
        eq(m.get("TRANSACTION_getEmergencyLaneAssistance2F0State"), 80);
        eq(m.get("TRANSACTION_getPairingProcess"), 195);
        int tx = 0;
        for (String k : m.keySet()) if (k.startsWith("TRANSACTION_")) tx++;
        eq(tx, 360);
        Map<String, Integer> root = DexConsts.read(new File(a[0]),
                "Lcom/ts/lib/caradapter/ICarAdapterService$Stub;");
        eq(root.get("TRANSACTION_getCarAdapterService"), 2);
        // seat fans + power level, proven on the car 2026-11-08
        Map<String, Integer> st = DexConsts.read(new File(a[0]),
                "Lcom/ts/lib/caradapter/setting/ISettingService$Stub;");
        eq(st.get("TRANSACTION_getSeatVentilatingState"), 354);
        eq(st.get("TRANSACTION_getSeatVentilatingNotL1PState"), 462);
        eq(st.get("TRANSACTION_setSeatVentilatingStateDriver"), 358);
        eq(st.get("TRANSACTION_setSeatVentilatingStatePassenger"), 359);
        eq(st.get("TRANSACTION_getSeatHeatingStateDriver"), 346);
        eq(st.get("TRANSACTION_getSeatHeatingNotL1PState"), 459);
        eq(st.get("TRANSACTION_setSeatHeatingStateDriver"), 350);
        eq(st.get("TRANSACTION_setSeatHeatingStatePassenger"), 351);
        eq(st.get("TRANSACTION_getSeatHeatingStateRearLeft"), 457);
        eq(st.get("TRANSACTION_getSeatHeatingStateRearRight"), 458);
        eq(st.get("TRANSACTION_getSeatHeatingStateLeftRear"), 348);
        eq(st.get("TRANSACTION_getSeatHeatingStateRightRear"), 349);
        eq(st.get("TRANSACTION_setSeatHeatingStateLeftRear"), 352);
        eq(st.get("TRANSACTION_setSeatHeatingStateRightRear"), 353);
        eq(st.get("TRANSACTION_getSteeringWheelHeatingState"), 381);
        eq(st.get("TRANSACTION_setSteeringWheelHeatingState"), 382);
        eq(st.get("TRANSACTION_resetSeatParamsDriver"), 173);
        eq(st.get("TRANSACTION_saveSeatParamsAllDriver"), 254);
        // wheel heat levels + someone-in-the-seat answers (PR #16, @m1ckyb's AU car)
        eq(st.get("TRANSACTION_setSteeringWheelHeatingGear"), 511);
        eq(st.get("TRANSACTION_getSteeringWheelHeatingGear"), 512);
        eq(st.get("TRANSACTION_getPassengerStatePassenger"), 75);
        eq(st.get("TRANSACTION_getPassengerStateBackLeft"), 76);
        eq(st.get("TRANSACTION_getPassengerStateBackRight"), 77);
        Map<String, Integer> bo = DexConsts.read(new File(a[0]),
                "Lcom/ts/lib/caradapter/body/ICarBodyService$Stub;");
        eq(bo.get("TRANSACTION_getPowerLevel"), 304);
        // sunshade, seen opening the blind on the car 2026-12-02
        eq(bo.get("TRANSACTION_setVoiceCtlSunshadePanelS"), 102);
        eq(bo.get("TRANSACTION_getWindowOpenPercentPanel"), 75);
        eq(bo.get("TRANSACTION_setWindowOpenPercentPanel"), 82);
        // drive mode, regen and ambient colour per driver (#29). These have no built-in number:
        // a firmware without the name gets nothing sent, so the names must exist.
        eq(bo.get("TRANSACTION_setOperationMode"), 467);
        eq(bo.get("TRANSACTION_getOperationMode"), 5);
        eq(bo.get("TRANSACTION_setIalColor"), 272);
        eq(bo.get("TRANSACTION_getIalColorFront"), 269);
        eq(st.get("TRANSACTION_setEnergyFeedback"), 20);
        eq(st.get("TRANSACTION_getEnergyFeedback"), 19);
        // lifetime counter and the car's own lifetime average (issue #21)
        Map<String, Integer> ge = DexConsts.read(new File(a[0]),
                "Lcom/ts/lib/caradapter/general/ICarGeneralService$Stub;");
        eq(ge.get("TRANSACTION_getTotalElecConPHMValue"), 132);
        eq(ge.get("TRANSACTION_getTotalElecConValue"), 138);
        Map<String, Integer> hv = DexConsts.read(new File(a[0]),
                "Lcom/ts/lib/caradapter/hvac/IHvacAdapterService$Stub;");
        eq(hv.get("TRANSACTION_getTempratureOut"), 18);
        // hot day start (#41): BYD's A/C and Max cooling buttons, the side windows, the lock
        eq(hv.get("TRANSACTION_start"), 33);
        eq(hv.get("TRANSACTION_getAcStartState"), 23);
        // per-driver temperature and ambient brightness
        eq(hv.get("TRANSACTION_getTempratureMain"), 15);
        eq(hv.get("TRANSACTION_setAcTemperatureMain"), 27);
        eq(bo.get("TRANSACTION_getIalBrightnessFront"), 274);
        eq(bo.get("TRANSACTION_getAmbientMulticolorState"), 360);
        eq(bo.get("TRANSACTION_setAmbientMulticolorState"), 361);
        eq(bo.get("TRANSACTION_getAmbientMusicModeState"), 356);
        eq(bo.get("TRANSACTION_setAmbientMusicModeState"), 357);
        eq(bo.get("TRANSACTION_setIalBrightness"), 277);
        eq(hv.get("TRANSACTION_getAcMaxCoolingState"), 9);
        eq(hv.get("TRANSACTION_getAcWindLevel"), 40);
        eq(hv.get("TRANSACTION_setAcMaxCoolingState"), 10);
        eq(bo.get("TRANSACTION_getWindowOpenPercentLeftFront"), 70);
        eq(bo.get("TRANSACTION_getWindowOpenPercentRightRear"), 73);
        eq(bo.get("TRANSACTION_setWindowOpenPercentLeftFront"), 77);
        eq(bo.get("TRANSACTION_setWindowOpenPercentRightRear"), 80);
        eq(bo.get("TRANSACTION_getDoorLockStatusRightFront"), 261);
        // #47 battery temperature, car report only
        eq(bo.get("TRANSACTION_getChargeBatteryTemp"), 192);
        eq(bo.get("TRANSACTION_getChargeBatteryLimitTemp"), 191);
        eq(bo.get("TRANSACTION_getChargeTempCtlState"), 115);
        eq(hv.get("TRANSACTION_getAcSubBatteryTemperature"), 87);
        // #53 which wheels drive, and discussion #57 what a hybrid gives for its fuel: Live and the
        // car report. No built-in numbers, so the names must exist.
        Map<String, Integer> ss = DexConsts.read(new File(a[0]),
                "Lcom/ts/lib/caradapter/selfstudy/ISelfStudyService$Stub;");
        eq(ss.get("TRANSACTION_getDriveConfig"), 6);
        // Live on the dash asks the dash for its full navigation display (ClusterClient): the one
        // command of the cluster service the app sends. No built-in number.
        eq(DexConsts.read(new File(a[0]), "Lcom/ts/lib/cluster/common/IClusterCommService$Stub;").get("TRANSACTION_sendCommand"), 1);
        eq(ge.get("TRANSACTION_getFuelDrivingRangeValue"), 129);
        eq(ge.get("TRANSACTION_getFuelPercentageValue"), 130);
        eq(ge.get("TRANSACTION_getDrivingRangeAll"), 134);
        if (DexConsts.read(new File(a[0]), "Lno/such/Klass;").size() != 0) fail("missing class not empty");
        // A second jar, from an EU (left-hand-drive) Sealion 7, when there is one: BYD's EU
        // firmware has five more assist commands ahead of child detection, so those numbers
        // sit five higher (issue #2), and everything else the app asks for is where the AU car
        // has it.
        if (a.length > 1 && new File(a[1]).isFile()) {
            File eu = new File(a[1]);
            Map<String, Integer> ea = DexConsts.read(eu, "Lcom/ts/lib/caradapter/assist/ICarAssistAdapterService$Stub;");
            eq(ea.get("TRANSACTION_setCpdStatus"), 190);
            eq(ea.get("TRANSACTION_getCpdStatus"), 192);
            eq(ea.get("TRANSACTION_getLaneAssistType"), 11);
            eq(ea.get("TRANSACTION_getAiEmergencyBrakeState"), 46);
            Map<String, Integer> es = DexConsts.read(eu, "Lcom/ts/lib/caradapter/setting/ISettingService$Stub;");
            eq(es.get("TRANSACTION_setSeatHeatingStateDriver"), 350);
            eq(es.get("TRANSACTION_setSteeringWheelHeatingState"), 382);
            eq(es.get("TRANSACTION_resetSeatParamsDriver"), 173);
            eq(es.get("TRANSACTION_setSteeringWheelHeatingGear"), 511);
            eq(es.get("TRANSACTION_getSteeringWheelHeatingGear"), 512);
            eq(es.get("TRANSACTION_getPassengerStatePassenger"), 75);
            eq(es.get("TRANSACTION_getPassengerStateBackLeft"), 76);
            eq(es.get("TRANSACTION_getPassengerStateBackRight"), 77);
            Map<String, Integer> eb = DexConsts.read(eu, "Lcom/ts/lib/caradapter/body/ICarBodyService$Stub;");
            eq(eb.get("TRANSACTION_getPowerLevel"), 304);
            eq(eb.get("TRANSACTION_setVoiceCtlSunshadePanelS"), 102);
            eq(eb.get("TRANSACTION_getWindowOpenPercentPanel"), 75);
            eq(eb.get("TRANSACTION_setWindowOpenPercentPanel"), 82);
            eq(eb.get("TRANSACTION_setOperationMode"), 467);
            eq(eb.get("TRANSACTION_getOperationMode"), 5);
            eq(eb.get("TRANSACTION_setIalColor"), 272);
            eq(eb.get("TRANSACTION_getIalColorFront"), 269);
            eq(es.get("TRANSACTION_setEnergyFeedback"), 20);
            eq(es.get("TRANSACTION_getEnergyFeedback"), 19);
            Map<String, Integer> eg = DexConsts.read(eu, "Lcom/ts/lib/caradapter/general/ICarGeneralService$Stub;");
            eq(eg.get("TRANSACTION_getTotalElecConPHMValue"), 132);
            eq(eg.get("TRANSACTION_getTotalElecConValue"), 138);
            Map<String, Integer> eh = DexConsts.read(eu, "Lcom/ts/lib/caradapter/hvac/IHvacAdapterService$Stub;");
            eq(eh.get("TRANSACTION_getTempratureOut"), 18);
            // the all-wheel-drive cars are European: their Live page goes by this one (#53)
            eq(DexConsts.read(eu, "Lcom/ts/lib/caradapter/selfstudy/ISelfStudyService$Stub;").get("TRANSACTION_getDriveConfig"), 6);
            eq(DexConsts.read(eu, "Lcom/ts/lib/cluster/common/IClusterCommService$Stub;").get("TRANSACTION_sendCommand"), 1);
            for (String n : new String[]{"start", "getAcStartState", "getAcMaxCoolingState", "setAcMaxCoolingState", "getAcWindLevel"}) {
                if (eh.get("TRANSACTION_" + n) == null) fail("EU jar has no " + n);
            }
            for (String n : new String[]{"getWindowOpenPercentLeftFront", "setWindowOpenPercentLeftFront",
                    "getWindowOpenPercentRightRear", "setWindowOpenPercentRightRear", "getDoorLockStatusRightFront"}) {
                if (eb.get("TRANSACTION_" + n) == null) fail("EU jar has no " + n);
            }
            System.out.println("DexConstsTest: EU jar " + (fails > 0 ? "FAILED" : "ok"));
        } else {
            System.out.println("DexConstsTest: EU jar skipped (none given)");
        }
        if (fails > 0) {
            System.out.println("DexConstsTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("DexConstsTest: ok (" + m.size() + " constants)");
    }

    private static void eq(Integer got, int want) {
        if (got == null || got != want) fail("want " + want + " got " + got);
    }

    private static void fail(String s) {
        fails++;
        System.out.println("FAIL " + s);
    }
}
