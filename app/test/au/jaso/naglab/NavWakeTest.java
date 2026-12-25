package au.jaso.naglab;

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.List;

/**
 * Open BYD navigation at start, against a pretend car: its debugging answers or refuses the way
 * the cars in the reports did (25 Dec: refused at every start after a screen restart).
 */
public class NavWakeTest {
    private static int pass, failed;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    static final String LAUNCHER = "com.android.launcher3/com.android.launcher3.home.MainActivity";
    static final String CARPLAY = "com.ts.carplay.app/com.ts.carplay.app.ui.display.view.CarPlayDisplayActivity";
    static final String SPOTIFY = "com.spotify.music/com.spotify.music.MainActivity";

    /** A pretend head unit. Time only moves when the plan sleeps. */
    static final class FakeCar implements NavWake.Car, AutoOpener.Clock {
        long now;                      // ms since the screen booted
        int debugging = NavWake.DEBUG_ON;
        private int turnsTo;
        private long turnsAt = Long.MAX_VALUE;
        boolean keeps;                 // Keep debugging on is on and allowed: the app switches it back on itself
        long answersFrom;              // debugging answers from this moment on
        long refusedFrom = Long.MAX_VALUE;   // ...and stops answering again from this one
        Exception refusal;             // what a connection that doesn't answer throws (null: refused)
        long offFrom = Long.MAX_VALUE; // the car is switched off from this moment on
        String front = LAUNCHER;
        String home = "com.android.launcher3";   // the car's home screen app, null when it can't be told
        boolean refusesMap;            // am start comes back with an error
        String overMap;                // this app takes the front as soon as the map is asked for
        private String frontNext;      // what comes to the front by itself, and when
        private long frontNextAt = Long.MAX_VALUE;
        int dropOn = -1;               // the connection is lost on this command (counted over the run), before it takes
        int dropAfter = -1;            // ...or on this one after the car took it: only the answer is lost
        boolean losesAsks;             // every ask for the map loses its connection before the car takes it
        boolean losesAnswers;          // every ask for the map is taken, and its answer lost
        int connects, closes;
        final List<Long> triedAt = new ArrayList<>();
        final List<String> cmds = new ArrayList<>();
        final List<String> notes = new ArrayList<>();

        FakeCar(long sinceBootMs) {
            now = sinceBootMs;
        }

        @Override
        public NavWake.Link connect() throws Exception {
            triedAt.add(now);
            if (now < answersFrom || now >= refusedFrom) throw refusal != null ? refusal : new ConnectException("Connection refused");
            connects++;
            return new NavWake.Link() {
                @Override
                public String run(String cmd) throws java.io.IOException {
                    cmds.add(cmd);
                    if (cmds.size() == dropOn) throw new java.io.IOException("Broken pipe");
                    if (now >= frontNextAt) {
                        front = frontNext;
                        frontNextAt = Long.MAX_VALUE;
                    }
                    if (cmd.equals(AutoOpen.RESUMED)) return "  mResumedActivity: ActivityRecord{7a9 u0 " + front + " t9}\n";
                    if (cmd.contains("-n " + NavWake.BYD_NAV_MAIN)) {
                        if (losesAsks) throw new java.io.IOException("Broken pipe");
                        if (refusesMap) return "Error: Activity class {" + NavWake.BYD_NAV_MAIN + "} does not exist.";
                        front = overMap != null ? overMap : NavWake.BYD_NAV_MAIN;
                        if (losesAnswers || cmds.size() == dropAfter) throw new java.io.IOException("Broken pipe");
                        return "Starting: Intent { cmp=" + NavWake.BYD_NAV_MAIN + " }";
                    }
                    if (cmd.startsWith("am start")) {
                        front = cmd.equals(AutoOpen.HOME) ? LAUNCHER : cmd.replaceAll(".*-n (\\S+).*", "$1");
                        if (cmds.size() == dropAfter) throw new java.io.IOException("Broken pipe");
                        return "Starting: Intent { }";
                    }
                    if (cmds.size() == dropAfter) throw new java.io.IOException("Broken pipe");
                    return "";
                }

                @Override
                public void close() {
                    closes++;
                }
            };
        }

        @Override
        public int debugging() {
            return now >= turnsAt ? turnsTo : debugging;
        }

        /** This app comes to the front by itself at that moment. */
        void frontTurns(String to, long at) {
            frontNext = to;
            frontNextAt = at;
        }

        /** The setting reads this from then on. */
        void debugTurns(int to, long at) {
            turnsTo = to;
            turnsAt = at;
        }

        @Override
        public boolean switchingDebuggingOn() {
            return keeps;
        }

        @Override
        public String home() {
            return home;
        }

        @Override
        public long sinceBootMs() {
            return now;
        }

        @Override
        public boolean over() {
            return now >= offFrom;
        }

        @Override
        public void note(String s) {
            notes.add(s);
        }

        @Override
        public void sleep(long ms) {
            now += ms;
        }

        int asks() {
            int n = 0;
            for (String c : cmds) if (c.contains("-n " + NavWake.BYD_NAV_MAIN)) n++;
            return n;
        }
    }

    static final long HOUR = 3_600_000L;

    /** The gap between tries when it's the same every time, else -1. */
    static long everyMs(List<Long> at) {
        long gap = at.size() < 2 ? -1 : at.get(1) - at.get(0);
        for (int i = 2; i < at.size(); i++) if (at.get(i) - at.get(i - 1) != gap) return -1;
        return gap;
    }

    public static void main(String[] args) throws Exception {
        // Debugging answers: one try, the map comes up for a moment, back to what was in front
        FakeCar car = new FakeCar(9 * HOUR);
        String said = new NavWake(car, car).run();
        check(said.equals("opened after 1 try, back to " + LAUNCHER), "debugging answers: opened and put back (" + said + ")");
        check(car.triedAt.size() == 1 && car.asks() == 1 && car.front.equals(LAUNCHER), "...in one try, the home screen in front again");

        // The check before the map goes up, as it always was
        car = new FakeCar(9 * HOUR);
        car.front = CARPLAY;
        said = new NavWake(car, car).run();
        check(said.equals("left it, CarPlay / Android Auto on screen") && car.asks() == 0, "CarPlay on screen: left alone (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.front = NavWake.BYD_NAV_MAIN;
        said = new NavWake(car, car).run();
        check(said.equals("already in front") && car.asks() == 0, "the map already in front: nothing to do (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.refusesMap = true;
        said = new NavWake(car, car).run();
        check(said.equals("the car didn't open it") && car.front.equals(LAUNCHER), "am refuses: says so (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.overMap = SPOTIFY;   // Open at start gets there inside the 3 s
        said = new NavWake(car, car).run();
        check(said.equals("opened after 1 try, " + SPOTIFY + " came up over it") && car.front.equals(SPOTIFY),
                "another app came up over the map: left in front (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.front = "odd/.In$ner";   // not a name the shell can take
        said = new NavWake(car, car).run();
        check(said.equals("opened after 1 try, back to the home screen") && car.front.equals(LAUNCHER),
                "can't read what was in front: back to the home screen (" + said + ")");

        // Debugging doesn't answer, hours after the screen booted (the car slept since its 02:30
        // restart): three tries over about 15 s, then one line
        car = new FakeCar(9 * HOUR);
        car.answersFrom = Long.MAX_VALUE;
        said = new NavWake(car, car).run();
        check(said.equals("couldn't after 3 tries (ConnectException)"), "never answers: gives up after three (" + said + ")");
        long took = car.now - 9 * HOUR;
        check(car.triedAt.size() == 3 && took >= 12_000 && took <= 18_000, "...three tries over about 15 s (" + car.triedAt.size() + " in " + took + " ms)");
        check(car.asks() == 0, "...and nothing sent to the car");
        car = new FakeCar(9 * HOUR);
        car.answersFrom = 9 * HOUR + 5_000;
        said = new NavWake(car, car).run();
        check(said.equals("opened after 2 tries, back to " + LAUNCHER) && car.asks() == 1, "answers on the second try: opened (" + said + ")");
        check(car.notes.size() == 1 && car.notes.get(0).contains("ConnectException"), "the try that failed goes to logcat only " + car.notes);

        // The screen has just booted and debugging isn't up yet (one car, 19 Dec: refused 18 s
        // after the boot, answering two minutes in): a try every 5 s until the boot is 2 min old
        car = new FakeCar(20_000);
        car.answersFrom = 60_000;
        said = new NavWake(car, car).run();
        check(said.equals("opened after 9 tries, back to " + LAUNCHER), "just booted, answers a minute in: opened (" + said + ")");
        check(everyMs(car.triedAt) == 5_000 && car.asks() == 1, "...a try every 5 s, the map asked for once " + car.triedAt);
        check(car.notes.size() == 8, "...eight lines for logcat, one line for the event log");
        car = new FakeCar(20_000);
        car.answersFrom = Long.MAX_VALUE;
        said = new NavWake(car, car).run();
        check(said.equals("couldn't after 21 tries (ConnectException)") && everyMs(car.triedAt) == 5_000,
                "just booted, never answers: every 5 s, then gives up (" + said + ")");
        check(car.triedAt.get(car.triedAt.size() - 1) == 120_000, "...the last try when the boot is 2 min old " + car.triedAt);
        car = new FakeCar(118_000);
        car.answersFrom = Long.MAX_VALUE;
        said = new NavWake(car, car).run();
        check(said.equals("couldn't after 3 tries (ConnectException)"), "the 2 min run out after one try: still three tries (" + said + ")");

        // The car's debugging setting reads off (what the cars in the reports come back from a
        // screen restart with): no tries at all, and the line says why
        car = new FakeCar(9 * HOUR);
        car.debugging = NavWake.DEBUG_OFF;
        said = new NavWake(car, car).run();
        check(said.equals("debugging off") && car.triedAt.isEmpty() && car.now == 9 * HOUR, "debugging reads off: no tries, no waiting (" + said + ")");
        // Unknown is not off
        car = new FakeCar(9 * HOUR);
        car.debugging = NavWake.DEBUG_UNKNOWN;
        said = new NavWake(car, car).run();
        check(said.equals("opened after 1 try, back to " + LAUNCHER), "the setting can't be read: tried all the same (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.debugging = NavWake.DEBUG_UNKNOWN;
        car.answersFrom = Long.MAX_VALUE;
        said = new NavWake(car, car).run();
        check(said.equals("couldn't after 3 tries (ConnectException)"), "...and its three tries when nothing answers (" + said + ")");
        // Off while the screen is still booting may not be the last word: no tries, but it looks
        // again every 5 s until the boot is 2 min old
        car = new FakeCar(20_000);
        car.debugging = NavWake.DEBUG_OFF;
        car.debugTurns(NavWake.DEBUG_ON, 40_000);
        said = new NavWake(car, car).run();
        check(said.equals("opened after 1 try, back to " + LAUNCHER) && car.triedAt.size() == 1 && car.triedAt.get(0) == 40_000,
                "off just after a boot, on 20 s later: one try, then (" + said + " " + car.triedAt + ")");
        car = new FakeCar(20_000);
        car.debugging = NavWake.DEBUG_OFF;
        said = new NavWake(car, car).run();
        check(said.equals("debugging off") && car.triedAt.isEmpty() && car.now == 120_000, "off for the boot's whole 2 min: no tries (" + said + " at " + car.now + ")");
        // Debugging reads off but the app is switching it back on itself (Keep debugging on):
        // it waits for that instead of giving up at the first look
        car = new FakeCar(9 * HOUR);
        car.debugging = NavWake.DEBUG_OFF;
        car.keeps = true;
        car.debugTurns(NavWake.DEBUG_ON, 9 * HOUR + 2_000);
        said = new NavWake(car, car).run();
        check(said.equals("opened after 1 try, back to " + LAUNCHER) && car.triedAt.size() == 1 && car.triedAt.get(0) == 9 * HOUR + 7_000,
                "off, the app is switching it on, on 2 s later: waits, then opens (" + said + " " + car.triedAt + ")");
        car = new FakeCar(9 * HOUR);
        car.debugging = NavWake.DEBUG_OFF;
        car.keeps = true;
        said = new NavWake(car, car).run();
        check(said.equals("debugging off") && car.triedAt.isEmpty() && car.now == 9 * HOUR + 14_000,
                "off, the app can't get it back on: three looks over 14 s, no tries (" + said + " after " + (car.now - 9 * HOUR) + " ms)");
        // Switched off while it was trying
        car = new FakeCar(9 * HOUR);
        car.answersFrom = Long.MAX_VALUE;
        car.debugTurns(NavWake.DEBUG_OFF, 9 * HOUR + 1_000);
        said = new NavWake(car, car).run();
        check(said.equals("couldn't after 1 try (ConnectException), debugging off now") && car.triedAt.size() == 1,
                "debugging switched off between tries: no more tries (" + said + ")");

        // The car is switched off while it waits for its next try: it stops there
        car = new FakeCar(20_000);
        car.answersFrom = Long.MAX_VALUE;
        car.offFrom = 31_000;
        said = new NavWake(car, car).run();
        check(said.equals("couldn't after 3 tries (ConnectException), car off") && car.triedAt.size() == 3,
                "car switched off between tries: stops (" + said + " " + car.triedAt + ")");
        car = new FakeCar(9 * HOUR);
        car.offFrom = 0;
        said = new NavWake(car, car).run();
        check(said.equals("not tried, car off") && car.triedAt.isEmpty(), "car already off: nothing tried (" + said + ")");
        car = new FakeCar(20_000);
        car.debugging = NavWake.DEBUG_OFF;
        car.offFrom = 31_000;
        said = new NavWake(car, car).run();
        check(said.equals("debugging off") && car.now < 40_000, "car switched off while debugging read off: stops looking (" + said + " at " + car.now + ")");

        // The car has never been told to always allow this app: trying again can't change that
        car = new FakeCar(20_000);
        car.answersFrom = Long.MAX_VALUE;
        car.refusal = new AdbLocal.KeyNotTrustedException();
        said = new NavWake(car, car).run();
        check(said.equals("couldn't after 1 try (KeyNotTrustedException)") && car.triedAt.size() == 1, "app not allowed by the car: one try (" + said + ")");

        // Every try is the whole check again on a connection of its own: what came up while it
        // waited is seen, never covered
        car = new FakeCar(9 * HOUR);
        car.answersFrom = 9 * HOUR + 5_000;
        car.frontTurns(CARPLAY, 9 * HOUR + 3_000);
        said = new NavWake(car, car).run();
        check(said.equals("left it, CarPlay / Android Auto on screen, try 2") && car.asks() == 0, "CarPlay came up between tries: left alone (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.answersFrom = 9 * HOUR + 5_000;
        car.frontTurns(NavWake.BYD_NAV_MAIN, 9 * HOUR + 3_000);
        said = new NavWake(car, car).run();
        check(said.equals("already in front, try 2") && car.asks() == 0, "the driver opened the map between tries: nothing to do (" + said + ")");
        check(car.connects == 1 && car.closes == 1, "...and the connection closed");

        // A try that comes after a wait only goes up over the home screen: an app that came to
        // the front while debugging wasn't answering is the driver's (or Open at start's), and
        // the map never goes over it
        car = new FakeCar(20_000);
        car.answersFrom = 60_000;
        car.frontTurns(SPOTIFY, 30_000);
        said = new NavWake(car, car).run();
        check(said.equals("left it, " + SPOTIFY + " in front, try 9") && car.asks() == 0 && car.front.equals(SPOTIFY),
                "just booted, an app opened before debugging answered: left alone (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.answersFrom = 9 * HOUR + 5_000;
        car.frontTurns(SPOTIFY, 9 * HOUR + 3_000);
        said = new NavWake(car, car).run();
        check(said.equals("left it, " + SPOTIFY + " in front, try 2") && car.asks() == 0, "an app opened between tries: left alone (" + said + ")");
        car = new FakeCar(20_000);
        car.debugging = NavWake.DEBUG_OFF;
        car.debugTurns(NavWake.DEBUG_ON, 40_000);
        car.frontTurns(SPOTIFY, 30_000);
        said = new NavWake(car, car).run();
        check(said.equals("left it, " + SPOTIFY + " in front") && car.asks() == 0, "an app opened while debugging read off: left alone (" + said + ")");
        // Which app is the home screen can't be told: after a wait that is not taken for yes
        car = new FakeCar(9 * HOUR);
        car.home = null;
        car.answersFrom = 9 * HOUR + 5_000;
        said = new NavWake(car, car).run();
        check(said.equals("left it, can't tell the home screen, try 2") && car.asks() == 0, "home screen unknown, after a wait: left alone (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.home = null;
        said = new NavWake(car, car).run();
        check(said.equals("opened after 1 try, back to " + LAUNCHER), "home screen unknown, first try at once: as before (" + said + ")");

        // A try that lost its connection with the map up: the next one puts back what was in
        // front and never asks for the map a second time
        car = new FakeCar(9 * HOUR);
        car.dropOn = 3;   // in front? / the map / in front now? <- lost here
        said = new NavWake(car, car).run();
        check(said.equals("opened after 2 tries, back to " + LAUNCHER) && car.asks() == 1 && car.front.equals(LAUNCHER),
                "connection lost with the map up: the next try puts things back (" + said + ")");
        check(car.connects == 2 && car.closes == 2, "...each try on its own connection, both closed");
        car = new FakeCar(9 * HOUR);
        car.dropOn = 3;
        car.frontTurns(SPOTIFY, 9 * HOUR + 5_000);
        said = new NavWake(car, car).run();
        check(said.equals("opened after 2 tries, " + SPOTIFY + " came up over it") && car.asks() == 1 && car.front.equals(SPOTIFY),
                "...and another app came up meanwhile: left in front, the map not asked for again (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.dropOn = 3;
        car.frontTurns(CARPLAY, 9 * HOUR + 5_000);
        said = new NavWake(car, car).run();
        check(said.equals("opened after 2 tries, CarPlay / Android Auto came up over it") && car.asks() == 1 && car.front.equals(CARPLAY),
                "...or CarPlay did: left alone, and the line still says the map went up (" + said + ")");

        // An ask is spent once it is sent. The connection can go before the car took it or
        // after: from here those look the same, so the map is never asked for a second time
        // (review 25 Dec: it was, when the same thing was in front again). A later try only
        // tidies up: the map still up is put back, anything else is left as it is, and the line
        // says the ask got no answer.
        car = new FakeCar(9 * HOUR);
        car.dropOn = 2;   // in front? / the map <- lost here, before the car took it
        said = new NavWake(car, car).run();
        check(car.asks() == 1, "ask lost before the car took it, the home screen still in front: not asked again (" + car.asks() + " asks)");
        check(said.equals("the ask got no answer, left it, " + LAUNCHER + " in front, try 2") && car.front.equals(LAUNCHER), "...and the line says so (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.dropAfter = 2;   // in front? / the map <- the car took it, the answer was lost
        said = new NavWake(car, car).run();
        check(said.equals("opened after 2 tries, back to " + LAUNCHER) && car.asks() == 1 && car.front.equals(LAUNCHER),
                "answer lost with the map up: the next try puts things back (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.dropAfter = 2;
        car.frontTurns(LAUNCHER, 9 * HOUR + 5_000);   // the driver went back home before the next try
        said = new NavWake(car, car).run();
        check(car.asks() == 1 && car.front.equals(LAUNCHER), "answer lost, the map went up, driver back home before the next try: the map doesn't pop up twice (" + car.asks() + " asks)");
        check(said.equals("the ask got no answer, left it, " + LAUNCHER + " in front, try 2"), "...and the line says so (" + said + ")");
        // a first look may go over any app, as before; a second ask over it never follows
        car = new FakeCar(9 * HOUR);
        car.front = SPOTIFY;
        car.dropOn = 2;
        said = new NavWake(car, car).run();
        check(car.asks() == 1 && car.front.equals(SPOTIFY), "ask lost over another app, still in front at the next try: not asked again over it (" + car.asks() + " asks)");
        car = new FakeCar(9 * HOUR);
        car.home = null;
        car.front = SPOTIFY;
        car.losesAsks = true;
        said = new NavWake(car, car).run();
        check(car.asks() == 1, "every ask lost, the home screen unknown: still one ask (" + car.asks() + " asks, " + said + ")");
        // just after a screen boot it tries every 5 s for 2 min: one ask among them, not one a try
        car = new FakeCar(20_000);
        car.losesAsks = true;
        said = new NavWake(car, car).run();
        check(car.asks() == 1 && car.triedAt.size() == 2, "just booted, the ask lost: one ask, and the next try ends it (" + car.asks() + " asks in " + car.triedAt.size() + " tries)");
        check(said.equals("the ask got no answer, left it, " + LAUNCHER + " in front, try 2"), "...with one line (" + said + ")");
        car = new FakeCar(20_000);
        car.losesAnswers = true;
        said = new NavWake(car, car).run();
        check(said.equals("opened after 2 tries, back to " + LAUNCHER) && car.asks() == 1, "just booted, the answer lost with the map up: put back at the next try (" + said + ")");

        // The ask was lost and something else is in front by the next try: the map isn't asked
        // for again, and the line doesn't claim it opened
        car = new FakeCar(9 * HOUR);
        car.dropOn = 2;
        car.frontTurns(SPOTIFY, 9 * HOUR + 5_000);
        said = new NavWake(car, car).run();
        check(said.equals("the ask got no answer, left it, " + SPOTIFY + " in front, try 2") && car.asks() == 1 && car.front.equals(SPOTIFY),
                "ask lost, another app in front since: left alone, not called opened (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.dropOn = 2;
        car.frontTurns(CARPLAY, 9 * HOUR + 5_000);
        said = new NavWake(car, car).run();
        check(said.equals("the ask got no answer, left it, CarPlay / Android Auto on screen, try 2") && car.asks() == 1,
                "ask lost, CarPlay up since: left alone (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.front = "odd/.In$ner";
        car.dropOn = 2;
        said = new NavWake(car, car).run();
        check(said.equals("the ask got no answer, left it, can't tell what's in front, try 2") && car.asks() == 1,
                "ask lost, what's in front can't be read either time: not asked again (" + said + ")");
        // The map did go up, the connection went, and the driver was back on the home screen
        // before the next try: it has had its moment, it is never asked for twice
        car = new FakeCar(9 * HOUR);
        car.dropOn = 3;
        car.frontTurns(LAUNCHER, 9 * HOUR + 5_000);
        said = new NavWake(car, car).run();
        check(said.equals("opened after 2 tries, back to " + LAUNCHER) && car.asks() == 1 && car.front.equals(LAUNCHER),
                "map went up, driver back home before the next try: not asked for twice (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.dropOn = 3;
        car.frontTurns("odd/.In$ner", 9 * HOUR + 5_000);
        said = new NavWake(car, car).run();
        check(said.equals("opened after 2 tries, can't tell what's in front now") && car.asks() == 1,
                "map went up, what's in front now can't be read: left alone (" + said + ")");

        // Debugging went away with the map up and never came back: the line says the map
        // opened and wasn't put back, not that nothing happened
        car = new FakeCar(9 * HOUR);
        car.dropOn = 3;
        car.refusedFrom = 9 * HOUR + 1;
        said = new NavWake(car, car).run();
        check(said.equals("opened after 3 tries, couldn't put back (ConnectException)") && car.asks() == 1 && car.front.equals(NavWake.BYD_NAV_MAIN),
                "map up, debugging gone for good: says the map wasn't put back (" + said + ")");
        car = new FakeCar(9 * HOUR);
        car.dropOn = 2;
        car.refusedFrom = 9 * HOUR + 1;
        said = new NavWake(car, car).run();
        check(said.equals("couldn't after 3 tries (ConnectException), the map may be up") && car.asks() == 1,
                "ask lost, debugging gone for good: says the map may be up (" + said + ")");

        // The "is BYD navigation running" look a few seconds into a start fails the same way:
        // with debugging off it says so instead of naming the error
        ConnectException refused = new ConnectException("Connection refused");
        check(NavWake.cantTell(NavWake.DEBUG_OFF, refused).equals("debugging off"), "running check, debugging off: says so");
        check(NavWake.cantTell(NavWake.DEBUG_ON, refused).equals("can't tell (ConnectException)"), "running check, debugging on: names the error as before");
        check(NavWake.cantTell(NavWake.DEBUG_UNKNOWN, refused).equals("can't tell (ConnectException)"), "running check, setting unreadable: not called off");

        // Android's adb_enabled: only a plain 0 is off
        check(NavWake.debuggingOf(0) == NavWake.DEBUG_OFF && NavWake.debuggingOf(1) == NavWake.DEBUG_ON, "the car's setting: 1 on, 0 off");
        check(NavWake.debuggingOf(Integer.MIN_VALUE) == NavWake.DEBUG_UNKNOWN && NavWake.debuggingOf(-1) == NavWake.DEBUG_UNKNOWN
                && NavWake.debuggingOf(2) == NavWake.DEBUG_UNKNOWN, "...anything else, or no setting: unknown, never off");

        System.out.println("NavWakeTest: " + pass + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
