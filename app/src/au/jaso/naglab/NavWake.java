package au.jaso.naglab;

/**
 * "Open BYD navigation at start" (Live settings, #53): opens BYD's navigation for a moment and
 * puts back what was in front, over the car's debugging in the app. No Android in here: tested
 * on the Mac by NavWakeTest against a pretend car.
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

        /** How long the screen has been up since it last booted. */
        long sinceBootMs();

        /** The car has been switched off since this began. */
        boolean off();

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
     *  the next look, or GIVE_UP. Debugging that reads off gets no tries, but while the screen
     *  is still booting the setting may not have settled, so it is looked at again. */
    static long pause(long sinceBootMs, boolean debugOff, int tries) {
        if (sinceBootMs + BOOT_EVERY_MS <= BOOT_MS) return BOOT_EVERY_MS;
        return !debugOff && tries < TRIES ? EVERY_MS : GIVE_UP;
    }

    /** Android's own name for the debugging switch (Settings.Global). */
    static final String DEBUG_SETTING = "adb_enabled";

    /** What that setting's number means. Only a plain 0 is off: no setting, or a value
     *  Android doesn't write, is unknown, and unknown still gets its tries. */
    static int debugging(int setting) {
        return setting == 0 ? DEBUG_OFF : setting == 1 ? DEBUG_ON : DEBUG_UNKNOWN;
    }

    /** Why the start's "is BYD navigation running" look (same connection) has no answer. */
    static String cantTell(int debugging, Throwable t) {
        return debugging == DEBUG_OFF ? "debugging off" : "can't tell (" + t.getClass().getSimpleName() + ")";
    }

    private final Car car;
    private final AutoOpener.Clock clock;
    private int tries;
    /** A try has asked the car for the map; prev is what was in front just before it did. */
    private boolean asked;
    private String prev;

    NavWake(Car car, AutoOpener.Clock clock) {
        this.car = car;
        this.clock = clock;
    }

    /** Does it, with as many tries as the plan allows. Returns the one line for the event log
     *  (after "dash at start: BYD navigation "). Not on the main thread: it sleeps. */
    String run() throws InterruptedException {
        String why = null;
        boolean debugOff = false;
        while (true) {
            if (car.off()) return tries > 0 ? couldnt(why) + ", car off" : debugOff ? "debugging off" : "not tried, car off";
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
            long wait = again ? pause(car.sinceBootMs(), debugOff, tries) : GIVE_UP;
            if (wait == GIVE_UP) return tries == 0 ? "debugging off" : couldnt(why) + (debugOff ? ", debugging off now" : "");
            clock.sleep(wait);
        }
    }

    private String couldnt(String why) {
        return "couldn't after " + tries() + " (" + why + ")";
    }

    /** One try on a connection that answered: the whole check from the top, then the map and
     *  back. What an earlier try saw is never taken for what's in front now. */
    private String once(Link sh) throws Exception {
        String before = sh.run(AutoOpen.RESUMED);
        String front = AutoOpen.resumedComponent(before);
        if (AutoOpen.phoneOnScreen(before)) return "left it, CarPlay / Android Auto on screen" + nth();
        if (asked) {
            // An earlier try asked for the map and lost its connection. Still up: put back what
            // was in front. Something else in front by now: it stays, the map is never asked
            // for over it. The same thing in front as before the ask: the ask never took.
            if (isNav(front)) return back(sh);
            if (front == null || !front.equals(prev)) return opened() + (front == null ? "something else" : front) + " came up over it";
        } else if (isNav(front)) {
            return "already in front" + nth();
        }
        prev = front;
        asked = true;
        if (AutoOpen.amFailed(sh.run(AutoOpen.start(BYD_NAV_MAIN, AutoOpen.FULLSCREEN)))) return "the car didn't open it" + nth();
        clock.sleep(SHOWN_MS);
        String now = AutoOpen.resumedComponent(sh.run(AutoOpen.RESUMED));
        if (now != null && !isNav(now)) return opened() + now + " came up over it";   // Open at start got there first
        return back(sh);
    }

    /** The map has had its moment: back to what was in front before it. */
    private String back(Link sh) throws Exception {
        if (prev != null && !AutoOpen.amFailed(sh.run(AutoOpen.start(prev, AutoOpen.FULLSCREEN)))) return opened() + "back to " + prev;
        sh.run(AutoOpen.HOME);
        return opened() + "back to the home screen";
    }

    private String opened() {
        return "opened after " + tries() + ", ";
    }

    /** Which try it was, said only when it wasn't the first. */
    private String nth() {
        return tries == 1 ? "" : ", try " + tries;
    }

    private String tries() {
        return tries == 1 ? "1 try" : tries + " tries";
    }

    private static boolean isNav(String component) {
        return component != null && component.startsWith(BYD_NAV + "/");
    }
}
