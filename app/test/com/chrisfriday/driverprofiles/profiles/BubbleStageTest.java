package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;

public class BubbleStageTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** The head unit as the stage sees it. `log` lists every drawing and removal, `up` the places holding a bubble now. */
    static final class Fake implements BubbleStage.Hosts {
        boolean app, parked = true, overlay = true, putFails;
        final List<String> log = new ArrayList<>();
        final List<BubbleStage.Place> up = new ArrayList<>();
        BubbleStage.Bubble last;

        public boolean appVisible() { return app; }
        public boolean mayFloat() { return overlay; }
        public boolean parked() { return parked; }

        public boolean put(BubbleStage.Place at, BubbleStage.Bubble b) {
            if (putFails) return false;
            log.add("put " + at);
            if (!up.contains(at)) up.add(at);
            last = b;
            return true;
        }

        public void take(BubbleStage.Place at) { log.add("take " + at); up.remove(at); }
        public void leave(BubbleStage.Place at) { log.add("leave " + at); up.remove(at); }

        String where() { return up.toString(); }
    }

    static final class Fixture {
        final Fake car = new Fake();
        final ManualScheduler clock = new ManualScheduler(1_000_000);
        final BubbleStage stage = new BubbleStage(car, clock);

        /** A Load made now. */
        ProfileLoader.Result load() {
            Profile p = new Profile();
            p.id = "p1";
            p.name = "Alex";
            ProfileLoader.Result r = new ProfileLoader.Result(p, clock.now());
            stage.show(r);
            return r;
        }

        void openApp() { car.app = true; stage.appShown(); }
        void leaveApp() { car.app = false; stage.appHidden(); }
    }

    public static void main(String[] args) {
        TestLang.en();
        final long WINDOW = ProfileLoader.UNDO_WINDOW_MS;

        // a Load: one bubble, where the driver is looking
        Fixture a = new Fixture();
        a.car.app = true;
        a.load();
        check(a.car.where().equals("[APP]"), "app in front: the app's own bubble, and no other: " + a.car.where());
        a = new Fixture();
        a.car.app = true;
        a.car.parked = false;
        a.load();
        check(a.car.where().equals("[APP]"), "app in front, out of Park: still the app's own");
        a = new Fixture();
        a.load();
        check(a.car.where().equals("[FLOATING]") && a.car.last.stays == WINDOW && a.car.last.of == WINDOW && a.car.last.undo,
                "app not in front, parked: the floating bubble, with Undo for the whole window: " + a.car.where());
        a = new Fixture();
        a.car.overlay = false;
        a.load();
        check(a.car.where().equals("[SCREEN]"), "no permission to draw over apps: the bubble screen");
        a = new Fixture();
        a.car.parked = false;
        a.load();
        check(a.car.where().equals("[SCREEN]"), "out of Park: the bubble screen, which the car's own screens can come over");

        // it leaves when its time is up
        a = new Fixture();
        a.load();
        a.clock.advance(WINDOW - 1);
        check(a.car.where().equals("[FLOATING]"), "still there just before the end");
        a.clock.advance(1);
        check(a.car.log.contains("leave FLOATING") && a.car.up.isEmpty(), "at the end it leaves, with its animation: " + a.car.log);
        a.openApp();
        check(a.car.up.isEmpty(), "a bubble that has gone does not come back in the app");

        // a newer Load replaces it, and the older one's time does not end the newer
        a = new Fixture();
        a.load();
        a.clock.advance(6_000);
        a.car.app = true;
        a.load();
        check(a.car.where().equals("[APP]"), "a newer Load somewhere else: only the newer bubble: " + a.car.where());
        a.clock.advance(5_000);
        check(a.car.where().equals("[APP]"), "the older bubble's time running out leaves the newer alone");
        a.clock.advance(5_000);
        check(a.car.up.isEmpty(), "and the newer leaves at its own end");

        // it follows the driver, with the time it has left
        a = new Fixture();
        a.load();
        a.clock.advance(3_000);
        a.openApp();
        check(a.car.where().equals("[APP]") && a.car.last.stays == WINDOW - 3_000 && a.car.last.of == WINDOW && a.car.last.undo,
                "app opened: the bubble moves into it, with what is left: " + a.car.where() + " " + a.car.last.stays);
        a.clock.advance(5_000);
        a.leaveApp();
        check(a.car.where().equals("[FLOATING]") && a.car.last.stays == 2_000 && a.car.last.undo,
                "app left: back to the floating bubble, still offering the Undo it came with: " + a.car.where() + " " + a.car.last.stays);
        a.clock.advance(2_000);
        check(a.car.up.isEmpty(), "moving does not give it more time");

        // activity drawn again (a theme change): the new one gets the bubble
        a = new Fixture();
        a.car.app = true;
        a.load();
        a.car.log.clear();
        a.stage.appShown();
        check(a.car.log.equals(java.util.Collections.singletonList("put APP")), "the app drawn again gets the bubble again: " + a.car.log);

        // with under a second left a move would only flash it
        a = new Fixture();
        a.load();
        a.clock.advance(WINDOW - 500);
        a.openApp();
        check(a.car.up.isEmpty(), "app opened with half a second left: the floating one goes, none appears: " + a.car.where());
        a = new Fixture();
        a.car.app = true;
        a.load();
        a.clock.advance(WINDOW - 500);
        a.leaveApp();
        check(a.car.up.isEmpty(), "app left with half a second left: nothing appears outside");

        // out of Park nothing new appears outside the app
        a = new Fixture();
        a.car.app = true;
        a.load();
        a.car.parked = false;
        a.leaveApp();
        check(a.car.up.isEmpty(), "app left out of Park: nothing appears outside it: " + a.car.where());
        a.openApp();
        check(a.car.where().equals("[APP]"), "and it is still there when the app comes back in time");
        a = new Fixture();
        a.car.app = true;
        a.load();
        a.car.overlay = false;
        a.leaveApp();
        check(a.car.up.isEmpty(), "app left without permission to draw over apps: no screen is started behind the driver's back");
        a = new Fixture();
        a.load();
        a.car.parked = false;
        a.stage.leftPark();
        check(a.car.up.isEmpty(), "leaving Park takes the floating bubble at once");
        a.openApp();
        check(a.car.where().equals("[APP]"), "the app can still show it");
        a = new Fixture();
        a.car.parked = false;
        a.load();
        a.stage.leftPark();
        check(a.car.where().equals("[SCREEN]"), "leaving Park leaves the bubble screen alone");
        a.openApp();
        check(a.car.where().equals("[APP]"), "opening the app moves the bubble screen into it too: " + a.car.where());

        // Undo: gone for good
        a = new Fixture();
        a.load();
        a.stage.dismiss();
        check(a.car.up.isEmpty() && a.car.log.contains("take FLOATING"), "dismissed: taken at once");
        a.car.log.clear();
        a.openApp();
        a.leaveApp();
        a.clock.advance(WINDOW);
        check(a.car.log.isEmpty(), "and nothing brings it back: " + a.car.log);
        a = new Fixture();
        ProfileLoader.Result undone = a.load();
        undone.undone = true;
        a.openApp();
        check(a.car.up.isEmpty(), "a Load undone elsewhere does not move with the driver: " + a.car.where());

        // a late problem brings it back, where the driver is looking
        a = new Fixture();
        ProfileLoader.Result r = a.load();
        a.clock.advance(WINDOW + 5_000);
        a.stage.late(r);
        check(a.car.where().equals("[FLOATING]") && !a.car.last.undo && a.car.last.stays == WINDOW,
                "late problem after the window: the bubble again, no Undo, long enough to read: " + a.car.where());
        a = new Fixture();
        r = a.load();
        a.car.app = true;
        a.stage.late(r);
        check(a.car.where().equals("[APP]"), "late problem with the app in front: the app's bubble, the floating one gone: " + a.car.where());
        a = new Fixture();
        r = a.load();
        a.car.parked = false;
        a.stage.late(r);
        check(a.car.up.isEmpty() && !a.car.log.contains("put SCREEN"), "late problem out of Park: the floating one goes and no screen starts: " + a.car.log);
        a = new Fixture();
        a.car.parked = false;
        r = a.load();
        a.car.log.clear();
        a.stage.late(r);
        check(a.car.log.equals(java.util.Collections.singletonList("put SCREEN")), "late problem while the bubble screen is up: drawn again in place: " + a.car.log);
        a.stage.screenClosed();
        a.car.up.clear();
        a.car.log.clear();
        a.stage.late(r);
        check(a.car.log.isEmpty(), "late problem out of Park once the screen was closed: nothing new goes up: " + a.car.log);
        a = new Fixture();
        a.car.parked = false;
        a.car.app = true;
        r = a.load();
        a.stage.late(r);
        check(a.car.where().equals("[APP]"), "late problem out of Park with the app in front: shown in the app");

        // a host that cannot draw: nothing is thought to be up
        a = new Fixture();
        a.car.putFails = true;
        a.load();
        a.car.putFails = false;
        a.car.log.clear();
        a.clock.advance(WINDOW);
        check(a.car.log.isEmpty(), "a bubble that could not be drawn is not taken away later: " + a.car.log);

        // nothing loaded yet: opening and leaving the app does nothing
        a = new Fixture();
        a.openApp();
        a.leaveApp();
        a.stage.leftPark();
        check(a.car.log.isEmpty(), "no Load yet: nothing happens");

        if (fails > 0) { System.out.println(fails + " FAILED"); System.exit(1); }
        System.out.println("all passed");
    }
}
