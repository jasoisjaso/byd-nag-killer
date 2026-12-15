package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Mac-side tests for DriveStart: scripted clock and readings, no Android and no car. Run by test/run.sh. */
public class DriveStartTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final long T0 = 1_000_000;

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> o = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o;
    }

    static Profile profile(String id) {
        Profile p = new Profile();
        p.id = id;
        p.name = id;
        return p;
    }

    static void tick(Profile p, Setting s, Map<String, Object> cfg) {
        Profile.Entry e = p.entry(s.key);
        e.ticked = true;
        e.config = cfg;
    }

    static DriveStart.Readings car(boolean on, Object... alerts) {
        DriveStart.Readings r = new DriveStart.Readings();
        r.powerKnown = true;
        r.carOn = on;
        for (int i = 0; i < alerts.length; i += 2) r.alerts.put((Setting) alerts[i], (Integer) alerts[i + 1]);
        return r;
    }

    static boolean has(List<DriveStart.Action> acts, DriveStart.Action.Type t, Setting s) {
        for (DriveStart.Action a : acts) if (a.type == t && a.setting == s) return true;
        return false;
    }

    static int seats(List<DriveStart.Action> acts) {
        int n = 0;
        for (DriveStart.Action a : acts) if (a.type == DriveStart.Action.Type.SEAT_FAN) n++;
        return n;
    }

    public static void main(String[] args) {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();
        Profile alex = profile("alex");
        tick(alex, Setting.ADAS_DMS, m("on", Boolean.FALSE));
        tick(alex, Setting.ADAS_LANE, m("mode", "off"));

        // the car resets driver monitoring at power-on: it is switched off again inside the settle window
        DriveStart d = new DriveStart();
        d.onStart(T0);
        List<DriveStart.Action> a = d.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON, Setting.ADAS_LANE, DriveStart.OFF), T0 + 1000);
        check(has(a, DriveStart.Action.Type.ALERT_OFF, Setting.ADAS_DMS), "start: an alert the car has on is switched off");
        check(!has(a, DriveStart.Action.Type.ALERT_OFF, Setting.ADAS_LANE), "start: one already off is left alone");
        a = d.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + 6000);
        check(has(a, DriveStart.Action.Type.ALERT_OFF, Setting.ADAS_DMS), "settle window: the car switched it back, so it is switched off again");

        // after the settle window the driver is in charge: turning it back on sticks
        a = d.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + 1000 + DriveStart.SETTLE_MS + 1);
        check(a.isEmpty(), "after the settle window: the driver turning it back on sticks");
        a = d.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + 120_000);
        check(a.isEmpty(), "mid-drive: still never forced back");

        // car off re-arms
        d.tick(alex, car(false), T0 + 130_000);
        d.onStart(T0 + 200_000);
        a = d.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + 201_000);
        check(has(a, DriveStart.Action.Type.ALERT_OFF, Setting.ADAS_DMS), "car off then on: the next drive applies the profile afresh");

        // no first apply outside the start window
        DriveStart late = new DriveStart();
        late.onStart(T0);
        a = late.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + DriveStart.START_WINDOW_MS + 1);
        check(a.isEmpty(), "outside the start window: nothing is applied for the first time");
        check(new DriveStart().tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0).isEmpty(), "before any start was seen: nothing is applied");

        // no reading yet: wait, and don't burn the window
        DriveStart wait = new DriveStart();
        wait.onStart(T0);
        check(wait.tick(alex, car(true), T0 + 500).isEmpty(), "no reading yet: nothing to do");
        a = wait.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + 12_000);
        check(has(a, DriveStart.Action.Type.ALERT_OFF, Setting.ADAS_DMS), "a late first reading still gets switched off");

        // an unticked alert or "last used" is never touched
        Profile bare = profile("bare");
        tick(bare, Setting.ADAS_AEB, m("on", Boolean.TRUE));
        Profile lu = profile("lu");
        tick(lu, Setting.ADAS_DMS, m("on", Boolean.FALSE));
        lu.entry(Setting.ADAS_DMS.key).lastUsed = true;
        DriveStart none = new DriveStart();
        none.onStart(T0);
        DriveStart.Readings on = car(true, Setting.ADAS_DMS, DriveStart.ON, Setting.ADAS_LANE, DriveStart.ON, Setting.ADAS_AEB, DriveStart.ON);
        check(none.tick(bare, on, T0 + 1).isEmpty(), "a profile that leaves alerts alone or keeps them on never switches one off");
        check(none.tick(lu, on, T0 + 2).isEmpty() && none.tick(null, on, T0 + 3).isEmpty(), "last-used and no profile: nothing is touched");

        // loading a different profile re-arms for that profile only
        Profile sam = profile("sam");
        tick(sam, Setting.ADAS_LANE, m("mode", "off"));
        DriveStart swap = new DriveStart();
        swap.onStart(T0);
        swap.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + 1000);
        swap.onProfileLoad();
        long later = T0 + DriveStart.START_WINDOW_MS + 5000;
        a = swap.tick(sam, car(true, Setting.ADAS_DMS, DriveStart.ON, Setting.ADAS_LANE, DriveStart.ON), later);
        check(a.isEmpty(), "a load long after the start window applies through its own requests, not the poll");
        swap.onStart(later);
        a = swap.tick(sam, car(true, Setting.ADAS_DMS, DriveStart.ON, Setting.ADAS_LANE, DriveStart.ON), later + 1000);
        check(has(a, DriveStart.Action.Type.ALERT_OFF, Setting.ADAS_LANE) && !has(a, DriveStart.Action.Type.ALERT_OFF, Setting.ADAS_DMS),
                "re-armed: the new profile's alerts apply and the old profile's driver monitoring is not touched");

        // a request (profile load, Undo) applies now and opens a settle window
        DriveStart req = new DriveStart();
        req.requestAlert(Setting.ADAS_DMS, true, T0);
        List<DriveStart.Action> q = req.drainRequests();
        check(q.size() == 1 && q.get(0).type == DriveStart.Action.Type.ALERT_OFF && q.get(0).setting == Setting.ADAS_DMS, "request: queued for the Android side");
        check(req.drainRequests().isEmpty(), "request: drained once");
        a = req.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + 5000);
        check(has(a, DriveStart.Action.Type.ALERT_OFF, Setting.ADAS_DMS), "request: the car resetting it inside the window is caught even outside a start window");
        a = req.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + DriveStart.SETTLE_MS + 1);
        check(a.isEmpty(), "request: and the driver is in charge after the window");
        req.requestAlert(Setting.ADAS_DMS, false, T0 + 40_000);
        check(req.drainRequests().get(0).type == DriveStart.Action.Type.ALERT_RESTORE, "request: back on is a restore");
        a = req.tick(alex, car(true, Setting.ADAS_DMS, DriveStart.ON), T0 + 41_000);
        check(a.isEmpty(), "request: restoring ends any window (a profile that wants it off isn't fought outside a start)");

        // seat fans: applied once, retried until the car reads the level, then left alone
        Profile seatP = profile("seatP");
        tick(seatP, Setting.SEAT_CLIMATE, m("driverVent", "high", "passengerVent", "off", "driverHeat", "off", "passengerHeat", "off"));
        DriveStart seat = new DriveStart();
        DriveStart.Readings r = car(true);
        r.seatDriver = DriveStart.FAN_OFF;
        a = seat.tick(seatP, r, T0);
        check(seats(a) == 1 && a.get(0).driver && a.get(0).level == DriveStart.FAN_HIGH, "seat: the wanted level is sent for the seat that differs");
        r.seatDriver = DriveStart.FAN_HIGH;
        check(seat.tick(seatP, r, T0 + 10_000).isEmpty(), "seat: once the car reads the level it stops");
        r.seatDriver = DriveStart.FAN_OFF;   // the driver turns it off by hand
        check(seat.tick(seatP, r, T0 + 70_000).isEmpty(), "seat: and a hand change for the rest of the drive stays");
        seat.tick(seatP, car(false), T0 + 80_000);
        r.seatDriver = DriveStart.FAN_OFF;
        check(seats(seat.tick(seatP, r, T0 + 90_000)) == 1, "seat: car off then on applies it again");

        DriveStart giveUp = new DriveStart();
        r = car(true);
        r.seatDriver = DriveStart.UNKNOWN;
        int sent = 0;
        for (int i = 0; i < 10; i++) sent += seats(giveUp.tick(seatP, r, T0 + i * 10_000L));
        check(sent == DriveStart.SEAT_RETRIES + 1, "seat: gives up after the retries when the car never answers (" + sent + " tries)");

        Profile noSeat = profile("noSeat");
        check(new DriveStart().tick(noSeat, car(true), T0).isEmpty(), "seat: a profile that leaves seat climate alone is never touched");
        check(new DriveStart().tick(seatP, new DriveStart.Readings(), T0).isEmpty(), "seat: unknown power, nothing is sent");
        DriveStart off = new DriveStart();
        off.onScreenOff();
        check(DriveStart.seatLevel(seatP, true) == DriveStart.FAN_HIGH && DriveStart.seatLevel(seatP, false) == DriveStart.FAN_OFF && DriveStart.seatLevel(null, true) == DriveStart.FAN_OFF, "seat levels come from the profile");
        DriveStart rq = new DriveStart();
        rq.requestSeat(false, DriveStart.FAN_LOW);
        DriveStart.Action sa = rq.drainRequests().get(0);
        check(sa.type == DriveStart.Action.Type.SEAT_FAN && !sa.driver && sa.level == DriveStart.FAN_LOW, "request: a seat fan is queued");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
