package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The Sealion's real Parts table, run through PartsCapability with a scripted car: the order and skips of the Climate and the speed alarm. Run by test/run.sh. */
public class BydPartsTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static Map<String, Object> m(Object... kv) { Map<String, Object> o = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); return o; }
    static List<String> l(String... s) { return Arrays.asList(s); }

    static PartsCapability cap(Setting s, PartsCapabilityTest.ScriptedPort port) {
        return new PartsCapability(s, BydParts.parts(s), port, PartsCapability.Policy.STRICT, x -> { }, false, BydParts.notCompared(s));
    }

    public static void main(String[] args) throws Exception {
        TestLang.en();

        check(BydParts.settings().equals(new HashSet<>(Arrays.asList(Setting.HUD, Setting.DRIVE_MODE, Setting.CREEP, Setting.LOCK_BEHAVIOUR, Setting.WELCOME, Setting.ADAS_SPEED_WARN, Setting.CLIMATE,
                Setting.REGEN, Setting.STEERING_FEEL, Setting.BRAKE_FEEL, Setting.AUTO_WIPER, Setting.MIRROR_FOLD, Setting.HEADLIGHT_HEIGHT,
                Setting.WINDOW_SHORTCUTS, Setting.HOME_LIGHTS, Setting.COMFORT_PARKING, Setting.AC_EXTRAS, Setting.EASY_ENTRY, Setting.RANGE_DISPLAY, Setting.INSTRUMENT, Setting.ADAS_BSD, Setting.ADAS_DOW, Setting.ADAPTIVE_LIGHT,
                Setting.CRUISE_ASSIST, Setting.SIGN_RECOGNITION, Setting.SPEED_CONTROL, Setting.LANE_ALERT, Setting.ADAS_RCW, Setting.ADAS_FCW, Setting.ADAS_FCTA, Setting.ADAS_RCTA, Setting.ADAS_RCTB, Setting.CLUSTER_BRIGHTNESS))),
                "the Settings made of Parts: " + BydParts.settings());
        boolean named = true;
        for (Setting s : BydParts.settings()) for (PartsCapability.Part p : BydParts.parts(s)) named &= (SealionPartsPort.GLOBAL.equals(p.target) || p.getter.startsWith("get") && p.setter.startsWith("set")) && !p.getter.isEmpty() && !p.setter.isEmpty() && !p.target.isEmpty() && p.codec != null;
        check(named, "every Part names a getter, a setter, a target and has a Wire codec");
        List<String> hud = new ArrayList<>();
        for (PartsCapability.Part p : BydParts.parts(Setting.HUD)) hud.add(p.field);
        check(hud.equals(l("on", "brightness", "height", "rotation", "displayMode", "safeDriving", "navigation")), "HUD: Parts in the order BYD's page lists them: " + hud);

        // Climate: off Auto, manual goes first and fan and distribution follow; on Auto they are left out and Auto goes last
        PartsCapabilityTest.ScriptedPort cl = new PartsCapabilityTest.ScriptedPort();
        PartsCapability climate = cap(Setting.CLIMATE, cl);
        String air = Setting.CLIMATE.field("distribution").choices[0];
        climate.write(m("auto", false, "fan", 3, "distribution", air, "ac", true));
        check(cl.writes.equals(l("setAcControlMode=1/pre[0]", "setAcWindLevel=3/pre[0]", "setAcWindMode=1/pre[0]", "setAcCompressorMode=2/pre[0]")), "climate off Auto: manual first, then fan, distribution, A/C: " + cl.writes);
        cl.writes.clear();
        climate.write(m("auto", true, "fan", 3, "distribution", air, "ac", true));
        check(cl.writes.equals(l("setAcCompressorMode=2/pre[0]", "setAcControlMode=2/pre[0]")), "climate on Auto: fan and distribution not sent, A/C then Auto last: " + cl.writes);
        cl.writes.clear();
        climate.write(m("sync", true, "driverTemp", 21, "passengerTemp", 24));
        check(cl.writes.equals(l("setAcTemperatureControlMode=1/pre[0]", "setAcTemperatureMain=21")), "climate synced: only the driver's temperature is sent: " + cl.writes);
        cl.writes.clear();
        climate.write(m("sync", false, "driverTemp", 21, "passengerTemp", 24));
        check(cl.writes.equals(l("setAcTemperatureControlMode=2/pre[0]", "setAcTemperatureMain=21", "setAcTemperatureDeputy=24")), "climate separate: both temperatures are sent: " + cl.writes);
        check(climate.notCompared(m("auto", true, "sync", true)).equals(new HashSet<>(l("fan", "distribution", "passengerTemp"))) && climate.notCompared(m("auto", false, "sync", false)).isEmpty(), "climate: Auto excuses fan and distribution, synced excuses the passenger temperature");

        // Speed Limit Warning (SLW): one switch, written as the car's page writes it
        PartsCapabilityTest.ScriptedPort sp = new PartsCapabilityTest.ScriptedPort();
        PartsCapability speed = cap(Setting.ADAS_SPEED_WARN, sp);
        speed.write(m("on", false, "speed", 100));
        speed.write(m("on", true));
        check(sp.writes.equals(l("setIntelligentSpeedLimitAlertState=1", "setIntelligentSpeedLimitAlertState=2")), "speed limit warning: off writes 1, on writes 2, no speed: " + sp.writes);

        // the single-call Settings, through the same module: read, write, and the rules the old hand-written class held
        PartsCapabilityTest.ScriptedPort rg = new PartsCapabilityTest.ScriptedPort();
        PartsCapability regen = cap(Setting.REGEN, rg);
        rg.answers.put("level", 3);
        check(regen.isSupported() && regen.read().equals(m("level", "high")), "regen: 3 reads as High: " + regen.read());
        regen.write(m("level", "standard"));
        check(rg.writes.equals(l("setEnergyFeedback=2")), "regen: Standard writes 2: " + rg.writes);
        rg.answers.put("level", 9);
        check(!regen.isSupported(), "regen: a number the app does not know hides the row instead of failing it");

        PartsCapabilityTest.ScriptedPort st = new PartsCapabilityTest.ScriptedPort();
        PartsCapability steer = cap(Setting.STEERING_FEEL, st);
        st.answers.put("feel", 1);
        st.locked.add("feel");
        String locked = null;
        try { steer.write(m("feel", "sport")); } catch (CarBackend.CarException e) { locked = e.getMessage(); }
        check(locked != null && locked.contains("locked") && st.writes.isEmpty(), "steering feel: refused while the car has it locked: " + locked);
        st.locked.clear();
        steer.write(m("feel", "sport"));
        check(st.writes.equals(l("setSteerAssis=3")) && steer.read().equals(m("feel", "comfort")), "steering feel: Sport writes 3; 1 reads as Comfort: " + st.writes);

        PartsCapabilityTest.ScriptedPort bk = new PartsCapabilityTest.ScriptedPort();
        PartsCapability brake = cap(Setting.BRAKE_FEEL, bk);
        brake.write(m("feel", "comfort"));
        bk.writes.add("|");
        brake.write(m("feel", "sport"));
        check(bk.writes.equals(l("setBrakePedalMode=2", "|", "setBrakePedalMode=1")), "brake feel: writes 2 Comfort, 1 Sport: " + bk.writes);


        // the fitment gates: the ids the backend asks are the ones Gates.reads promises a vehicle file, for every Setting made of Parts (the lists are what the backend asked before they moved here)
        String[][] expected = {
            {"STEERING_FEEL", "selfstudy:getSteerAssisSupport", "setting:getSteerAssisSupported"}, {"BRAKE_FEEL", "selfstudy:getBrakePedalModeSupport"},
            {"AUTO_WIPER", "selfstudy:getAutoWiperSupport"}, {"MIRROR_FOLD", "setting:getAutoExternalRearMirrorFollowUpSwitchSupport", "body:hasMessage(174)"}, {"COMFORT_PARKING", "selfstudy:getComfortableParkingSupport"},
            {"RANGE_DISPLAY", "selfstudy:getDriveDistanceShowModeSupport", "setting:getTrailerModeMileage"}, {"INSTRUMENT"}, {"ADAS_BSD", "selfstudy:getSupportBlindSpotAssist"}, {"ADAS_DOW", "selfstudy:getSupportDoorOpenWarning"}, {"ADAPTIVE_LIGHT", "selfstudy:getSupportAiDistanceLight"}, {"WINDOW_SHORTCUTS"}, {"HOME_LIGHTS"}, {"AC_EXTRAS"}, {"EASY_ENTRY"},
            {"HEADLIGHT_HEIGHT", "selfstudy:getHeadlampSupport"},
            {"HUD", "body:hasMessage(156)", "setting:getHudModeParams"}, {"DRIVE_MODE", "body:getOperationMode"}, {"CREEP", "selfstudy:getCreepConfig"},
            {"LOCK_BEHAVIOUR", "selfstudy:getIntelligentLockSupport", "selfstudy:getLockCarRiseWindowSupport"},
            {"WELCOME", "selfstudy:getUsherLightSupport"}, {"ADAS_SPEED_WARN", "selfstudy:getRemindSpeedSupport"},
            {"CLIMATE", "hvac:getAcWindLevel", "hvac:getTemperatureUnit"}, {"REGEN"},
            {"CRUISE_ASSIST", "selfstudy:getSupportIntelligentNavigation"}, {"SIGN_RECOGNITION", "selfstudy:getSupportTrafficSignRecogniton"}, {"SPEED_CONTROL"},
            {"LANE_ALERT", "selfstudy:getSupportShakeAlert"}, {"ADAS_RCW", "selfstudy:getSupportRearCollisionWarning"}, {"ADAS_FCW", "selfstudy:getHasPredictCrashAlertMode"}, {"ADAS_FCTA"},
            {"ADAS_RCTA", "selfstudy:getSupportRearTrafficCrossingAlert"}, {"ADAS_RCTB", "selfstudy:getSupportRearCrossBrake"}, {"CLUSTER_BRIGHTNESS", "selfstudy:getInstrumentHeightSupport"}};
        for (String[] e : expected) {
            Setting gs = Setting.valueOf(e[0]);
            check(BydParts.gates(gs).equals(Arrays.asList(e).subList(1, e.length)), "gates: " + e[0] + " " + BydParts.gates(gs));
            List<String> reads = new java.util.ArrayList<String>();
            for (Gates.Gate g : Gates.readsAll(gs)) reads.add(g.id);
            check(reads.equals(BydParts.gates(gs)), "gates: " + e[0] + " is what Gates.readsAll lists");
        }
        check("setting:getSteerAssisSupported".equals(BydParts.writableGate(Setting.STEERING_FEEL)) && BydParts.writableGate(Setting.BRAKE_FEEL) == null, "gates: only Steering Assist Mode has a writable gate");
        check("setting:getHudModeParams".equals(BydParts.partGate(Setting.HUD, "navigation")) && BydParts.partGate(Setting.HUD, "on") == null && BydParts.partGate(Setting.CLIMATE, "fan") == null, "gates: a Part has its own gate or none");
        boolean registered = true;
        for (Setting rs : BydParts.settings()) for (String id : BydParts.gates(rs)) registered &= Gates.all().containsKey(id);
        check(registered, "gates: every id BydParts names is registered in Gates");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
