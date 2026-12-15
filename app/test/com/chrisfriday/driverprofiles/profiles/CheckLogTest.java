package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The check panel's log lines, in the form the Mac tools read. Run from app/ by test/run.sh. */
public class CheckLogTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    public static void main(String[] args) {
        final List<String> out = new ArrayList<>();
        CheckLog log = new CheckLog(new CheckLog.Sink() {
            @Override public void line(String json) { out.add(json); }
            @Override public String time() { return "2026-12-10 21:00:00"; }
            @Override public String software() { return "SW1"; }
        });

        log.mark("seat_heat", "level", ValidationStore.State.VALIDATED, "ok", "EXACT");
        check(out.size() == 1, "a validated field with a proven encoding: one line");
        Map<String, Object> m = MiniJson.parseObject(out.get(0));
        check("mark".equals(m.get("event")) && "seat_heat".equals(m.get("setting")) && "level".equals(m.get("field")) && "VALIDATED".equals(m.get("status")), "mark: event, setting, field, status");
        check("exact".equals(m.get("how")) && Integer.valueOf(0).equals(toInt(m.get("tolerance"))) && "SW1".equals(m.get("software")) && "2026-12-10 21:00:00".equals(m.get("time")),
                "mark: how, tolerance, software, time, as apply-validation.py reads them");

        out.clear();
        log.mark("seat_heat", "level", ValidationStore.State.VALIDATED, null, "ASSUMED");
        check(out.size() == 2 && "wire_confirmed".equals(MiniJson.parseObject(out.get(1)).get("event")) && "ASSUMED".equals(MiniJson.parseObject(out.get(1)).get("was")),
                "an assumed encoding that passed is confirmed on a second line");
        check("".equals(MiniJson.parseObject(out.get(0)).get("note")), "a null note is an empty one");

        out.clear();
        log.mark("seat_heat", "level", ValidationStore.State.FAILED, "x", "ASSUMED");
        log.mark("seat_heat", "level", null, "x", "SEEN");
        check(out.size() == 2 && "NONE".equals(MiniJson.parseObject(out.get(1)).get("status")), "a failed or cleared field confirms nothing; no state is NONE");

        out.clear();
        log.result("seat_heat.level", "HELD", "line one\nline two");
        check(out.size() == 1 && out.get(0).indexOf('\n') < 0 && "check_result".equals(MiniJson.parseObject(out.get(0)).get("event")), "a result is one line even when its note is not");

        out.clear();
        Map<String, Object> found = new LinkedHashMap<>();
        found.put("file", "a.png");
        log.detail("seat_heat", "level", found);
        m = MiniJson.parseObject(out.get(0));
        check("check_detail".equals(m.get("event")) && "a.png".equals(m.get("file")) && "level".equals(m.get("field")), "detail copies what was found");

        out.clear();
        log.carPlay("VALIDATED", "", "phone 1 to phone 2 and back");
        m = MiniJson.parseObject(out.get(0));
        check("carplay_check".equals(m.get("event")) && "phone 1 to phone 2 and back".equals(m.get("phones")) && "SW1".equals(m.get("software")), "carplay_check: status, phones, software");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    static Integer toInt(Object o) { return o instanceof Number ? ((Number) o).intValue() : null; }
}
