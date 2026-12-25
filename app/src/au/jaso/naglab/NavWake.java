package au.jaso.naglab;

/**
 * "Open BYD navigation at start" (Live settings, #53): opens BYD's navigation for a moment and
 * puts back what was in front, over the car's debugging in the app. No Android in here: tested
 * on the Mac by NavWakeTest against a pretend car.
 *
 * The car's debugging often doesn't answer at a start (car reports 25 Dec: refused on 110 of 398
 * starts, nearly always the first start after a screen restart), so it tries again: see pause.
 * What a later try may do is narrower than the first:
 *
 *   every try:    a fresh connection and the whole check. CarPlay / Android Auto in front: left
 *                 alone. The map in front already: nothing to do.
 *   a late try:   (anything after a wait) the map only goes up over the home screen. Another
 *                 app in front came up while this waited and stays there.
 *   after an ask: the map is never asked for twice, whether the car answered the ask or the
 *                 connection went first. A try that follows only puts back what was in front,
 *                 and only if the map is still up.
 */
final class NavWake {
    /** One debugging connection, for one try. */
    interface Link extends AutoOpener.Shell {
        void close();
    }

    /** The car as this needs it (NagService on the car, a pretend one in the tests). */
    interface Car {
        /** A fresh connection to the car's debugging; throws when it doesn't answer. */
        Link connect() throws Exception;

        /** The car's debugging setting: DEBUG_ON, DEBUG_OFF, or DEBUG_UNKNOWN when it can't be read. */
        int debugging();

        /** The app is switching the car's debugging back on itself (Keep debugging on, with
         *  its permission): a setting that reads off is worth another look. */
        boolean switchingDebuggingOn();

        /** The package of the car's home screen app, null when it can't be told. */
        String home();

        /** How long the screen has been up since it last booted. */
        long sinceBootMs();

        /** This start is over: the car has been switched off since this began, or the app's
         *  service has stopped. */
        boolean over();

        /** For logcat: what each try did. Never the event log. */
        void note(String s);
    }

    static final int DEBUG_UNKNOWN = -1, DEBUG_OFF = 0, DEBUG_ON = 1;

    /** BYD's own navigation app (its map is what the dash shows by default). */
    static final String BYD_NAV = "com.neusoft.na.navigation";
    /** BYD navigation's own screen (as Open at start picks it on the EU cars). */
    static final String BYD_NAV_MAIN = BYD_NAV + "/com.neusoft.na.mots.MainActivity";

    /** How long the map stays up before what was in front is put back. */
    static final long SHOWN_MS = 3_000;
    /** Debugging that doesn't answer gets this many tries, this far apart: about 15 s in all. */
    static final int TRIES = 3;
    static final long EVERY_MS = 7_000;
    /** A screen that booted less than this ago may not have its debugging up yet: until the
     *  boot is this old, a try every BOOT_EVERY_MS however many that makes. */
    static final long BOOT_MS = 120_000, BOOT_EVERY_MS = 5_000;
    static final long GIVE_UP = -1;

    /** After a try that failed, or a look that found debugging off: how long to wait before
     *  the next look, or GIVE_UP. looks = tries so far, or looks that found debugging off.
     *  hopeless = debugging reads off and nothing is switching it back on: no tries, and no
     *  waiting either, except while the screen is still booting (the setting may not have
     *  settled). Off with the app switching it back on (Keep debugging on) waits like a try. */
    static long pause(long sinceBootMs, boolean hopeless, int looks) {
        if (sinceBootMs + BOOT_EVERY_MS <= BOOT_MS) return BOOT_EVERY_MS;
        return !hopeless && looks < TRIES ? EVERY_MS : GIVE_UP;
    }

    /** Android's own name for the debugging switch (Settings.Global). */
    static final String DEBUG_SETTING = "adb_enabled";

    /** What that setting's number means. Only a plain 0 is off: no setting, or a value
     *  Android doesn't write, is unknown, and unknown still gets its tries. */
    static int debuggingOf(int setting) {
        return setting == 0 ? DEBUG_OFF : setting == 1 ? DEBUG_ON : DEBUG_UNKNOWN;
    }

    /** The event line's words when nothing was tried because the car's debugging reads off. */
    static final String DEBUGGING_OFF = "debugging off";

    /** Why the start's "is BYD navigation running" look (same connection) has no answer. */
    static String cantTell(int debugging, Throwable t) {
        return debugging == DEBUG_OFF ? DEBUGGING_OFF : "can't tell (" + t.getClass().getSimpleName() + ")";
    }

    private final Car car;
    private final AutoOpener.Clock clock;
    private int tries;
    /** A try has asked the car for the map (prev is what was in front just before it did),
     *  and the car said it opened it: an ask can be lost before the answer comes. */
    private boolean asked, took;
    private String prev;
    /** This run has waited at least once: a try from here on isn't the start's first look. */
    private boolean waited;

    NavWake(Car car, AutoOpener.Clock clock) {
        this.car = car;
        this.clock = clock;
    }

    /** Does it, with as many tries as the plan allows. Returns the one line for the event log
     *  (after "dash at start: BYD navigation "). Not on the main thread: it sleeps. */
    String run() throws InterruptedException {
        String why = null;
        boolean debugOff = false;
        int offLooks = 0;
        while (true) {
            if (car.over()) {
                if (tries > 0) return couldnt(why) + ", car off";
                return debugOff ? DEBUGGING_OFF : "not tried, car off";
            }
            debugOff = car.debugging() == DEBUG_OFF;   // unknown is not off: it still tries
            boolean again = true;
            if (!debugOff) {
                tries++;
                Link link = null;
                try {
                    link = car.connect();
                    return once(link);
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    why = e.getClass().getSimpleName();
                    car.note("try " + tries + " couldn't (" + why + ")");
                    // a car that was never told to always allow this app won't change its mind
                    again = !(e instanceof AdbLocal.KeyNotTrustedException);
                } finally {
                    if (link != null) link.close();
                }
            }
            if (debugOff) offLooks++;
            long wait = !again ? GIVE_UP
                    : debugOff ? pause(car.sinceBootMs(), !car.switchingDebuggingOn(), offLooks)
                    : pause(car.sinceBootMs(), false, tries);
            if (wait == GIVE_UP) return tries == 0 ? DEBUGGING_OFF : couldnt(why) + (debugOff ? ", debugging off now" : "");
            clock.sleep(wait);
            waited = true;
        }
    }

    /** It ends without an answer. With the map asked for, the line says where that left it. */
    private String couldnt(String why) {
        if (took) return opened() + "couldn't put back (" + why + ")";
        return "couldn't after " + triesSaid() + " (" + why + ")" + (asked ? ", the map may be up" : "");
    }

    /** One try on a connection that answered: the whole check from the top, then the map and
     *  back. What an earlier try saw is never taken for what's in front now. */
    private String once(Link sh) throws Exception {
        String before = sh.run(AutoOpen.RESUMED);
        String front = AutoOpen.resumedComponent(before);
        boolean phone = AutoOpen.phoneOnScreen(before);
        if (took) {
            // An earlier try got the map up and lost its connection. Still up: put back what
            // was in front. Anything else: the map has had its moment and is never asked for twice.
            if (phone) return opened() + "CarPlay / Android Auto came up over it";
            if (isNav(front)) return back(sh);
            if (front == null) return opened() + "can't tell what's in front now";
            return opened() + (front.equals(prev) ? "back to " + front : front + " came up over it");
        }
        if (asked) {
            // An earlier try asked for the map and lost its connection before the car answered.
            // The car may have taken the ask or not: from here those look the same, so the ask
            // is spent. The map still up is put back; anything else is left as it is.
            if (!phone && isNav(front)) return back(sh);
            return "the ask got no answer, " + (phone ? PHONE_UP + nth() : leftIt(front));
        }
        if (phone) return PHONE_UP + nth();
        if (isNav(front)) return "already in front" + nth();
        if (waited) {
            // Not the first look of this start: whatever is in front may have come up while
            // this waited, so the map only goes up over the home screen.
            String home = car.home();
            if (home == null) return "left it, can't tell the home screen" + nth();
            if (front == null || !front.startsWith(home + "/")) return leftIt(front);
        }
        prev = front;
        asked = true;
        if (AutoOpen.amFailed(sh.run(AutoOpen.start(BYD_NAV_MAIN, AutoOpen.FULLSCREEN)))) return "the car didn't open it" + nth();
        took = true;
        clock.sleep(SHOWN_MS);
        String now = AutoOpen.resumedComponent(sh.run(AutoOpen.RESUMED));
        if (now != null && !isNav(now)) return opened() + now + " came up over it";   // Open at start got there first
        return back(sh);
    }

    private static final String PHONE_UP = "left it, CarPlay / Android Auto on screen";

    /** The map has had its moment: back to what was in front before it. */
    private String back(Link sh) throws Exception {
        if (prev != null && !AutoOpen.amFailed(sh.run(AutoOpen.start(prev, AutoOpen.FULLSCREEN)))) return opened() + "back to " + prev;
        sh.run(AutoOpen.HOME);
        return opened() + "back to the home screen";
    }

    private String leftIt(String front) {
        return "left it, " + (front == null ? "can't tell what's" : front) + " in front" + nth();
    }

    private String opened() {
        return "opened after " + triesSaid() + ", ";
    }

    /** Which try it was, said only when it wasn't the first. */
    private String nth() {
        return tries == 1 ? "" : ", try " + tries;
    }

    private String triesSaid() {
        return tries == 1 ? "1 try" : tries + " tries";
    }

    private static boolean isNav(String component) {
        return component != null && component.startsWith(BYD_NAV + "/");
    }
}
