package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Mac-side tests for AlertCapability: what an Alert reads as, and the request a write hands the service. Run by test/run.sh. */
public class AlertCapabilityTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** The service, as a list of what it was asked. */
    static final class Recording implements DriveRequests {
        final List<String> asked = new ArrayList<>();
        @Override public void alert(Setting alert, boolean off) { asked.add("alert " + alert.key + (off ? " off" : " restore")); }
        @Override public void seat(boolean driver, int level) { asked.add("seat " + (driver ? "D" : "P") + level); }
        @Override public void ensureService() { asked.add("ensure"); }
    }

    static Map<String, Object> on(boolean v) { return Collections.<String, Object>singletonMap("on", v); }

    public static void main(String[] a) throws Exception {
        AlertState st = new AlertState();
        Recording rec = new Recording();
        AlertCapability fctb = new AlertCapability(Setting.ADAS_FCTB, st, rec);
        AlertCapability lane = new AlertCapability(Setting.ADAS_LANE, st, rec);

        check(!fctb.isSupported(), "not read yet: not supported");
        boolean threw = false;
        try { fctb.read(); } catch (CarBackend.CarException e) { threw = true; }
        check(threw, "not read yet: a read says it is not readable");

        st.readings.fctb = 1;
        check(fctb.isSupported() && Boolean.TRUE.equals(fctb.read().get("on")), "read as on: supported, on is true");
        st.readings.fctb = 0;
        check(fctb.isSupported() && Boolean.FALSE.equals(fctb.read().get("on")), "read as off: on is false");
        st.readings.fctb = 3;
        check(!fctb.isSupported(), "read as not fitted (3): not supported");

        st.readings.lane = 3;
        check("assist".equals(lane.read().get("mode")), "lane assist reads its mode: 3 is assist");
        st.readings.lane = 0;
        check("off".equals(lane.read().get("mode")), "lane assist reads its mode: 0 is off");

        fctb.write(on(false));
        fctb.write(on(true));
        fctb.write(Collections.<String, Object>emptyMap());
        lane.write(Collections.<String, Object>singletonMap("mode", "off"));
        lane.write(Collections.<String, Object>singletonMap("mode", "assist"));
        check(rec.asked.equals(java.util.Arrays.asList("alert " + Setting.ADAS_FCTB.key + " off", "alert " + Setting.ADAS_FCTB.key + " restore", "alert " + Setting.ADAS_FCTB.key + " restore",
                "alert " + Setting.ADAS_LANE.key + " off", "alert " + Setting.ADAS_LANE.key + " restore")), "write: on=false and mode=off ask for off; anything else asks to restore: " + rec.asked);

        check(fctb.asyncWrite() && fctb.setting() == Setting.ADAS_FCTB && fctb.fields() == null, "an Alert's write is applied later by the service, and all its parts are offered");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
