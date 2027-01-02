package au.jaso.naglab;

/**
 * Side camera on the dash (#101): the rules, no Android in here. Which side's camera shows, when
 * the cameras run at all, and when a picture is too old to show.
 *
 * The cameras only run in D, so BYD's own reverse and parking views always find them free.
 * getTurnLightState reads 1 off, 2 or 3 left, 4 or 5 right, 6 hazards (BYD's own
 * BYDAutoLightDevice.TURN_LIGHT_*; seen on the owner's car, 1 Jan). Anything else (both sides:
 * hazards) shows nothing. One thread uses an instance: the dash loop.
 */
final class SideCamPlan {
    static final int NONE = 0, LEFT = 1, RIGHT = 2;
    static final int GEAR_D = 4, GEAR_P = 1;
    /** Stays up this long after the indicator stops, so a three-flash tap still gives a look. */
    static final long LINGER_MS = 1_500;
    /** A picture older than this is taken down: a frozen one looks live. */
    static final long FRESH_MS = 300;
    /** In D this long before the cameras start (not while passing through D). */
    static final long SETTLE_MS = 1_000;
    /** A gear or indicator reading that comes back empty counts as the last one for this long. */
    static final long BLIND_MS = 500;

    private int shown = NONE;
    private long litAt, dSince = -1, gearAt = -1;

    /** The side a turn light reading means. */
    static int side(int turn) {
        return turn == 2 || turn == 3 ? LEFT : turn == 4 || turn == 5 ? RIGHT : NONE;
    }

    /** Should the cameras be running? gear < 0 = no reading. */
    boolean cameras(int gear, long now) {
        if (gear >= 0) {
            gearAt = now;
            if (gear != GEAR_D) dSince = -1;
            else if (dSince < 0) dSince = now;
        } else if (gearAt < 0 || now - gearAt > BLIND_MS) {
            dSince = -1;   // not known to be in D any more
        }
        return dSince >= 0 && now - dSince >= SETTLE_MS;
    }

    /** The side to show now. turn < 0 = no reading. running = what cameras() said. */
    int show(int turn, boolean running, long now) {
        if (!running) return shown = NONE;
        int s = side(turn);
        if (s != NONE) {
            shown = s;   // the other side at once, no wait for the first to run out
            litAt = now;
        } else if (turn > 1 || now - litAt > LINGER_MS) {
            shown = NONE;   // hazards at once, off after a moment
        }
        return shown;
    }

    /** The camera input for a side: 1 right, 3 left (seen on the owner's car, 1 Jan). Fixed in
     *  the code on purpose: a setting for it is one more thing that could show the wrong side. */
    static int input(int side) {
        return side == NONE ? -1 : side == LEFT ? 3 : 1;
    }

    /** The parked look at one side (MainActivity "sidecam", for checking which camera is which).
     *  Any app on the car can ask for it, so it only counts with the owner's own switch on, in P
     *  and until its time is up. */
    static boolean preview(boolean switchOn, int side, int gear, long now, long until) {
        return switchOn && side != NONE && gear == GEAR_P && now < until;
    }

    /** The side a parked look asks for: 1 left, 2 right, anything else none. */
    static int previewSide(int asked) {
        return asked == LEFT || asked == RIGHT ? asked : NONE;
    }

    static boolean fresh(long frameAt, long now) {
        return frameAt > 0 && now - frameAt <= FRESH_MS;
    }

    /** When a picture was taken, on the clock arrivedAt is on. The tool stamps each picture with
     *  its own clock (ms, 32 bits; the same one as uptimeNow), so a picture that waited in the
     *  line while this side was held up counts as old as it is, not as new as its arrival.
     *  0 = never to be shown: a stamp that can't be right. */
    static long takenAt(long arrivedAt, long uptimeNow, int tookMs) {
        int age = (int) uptimeNow - tookMs;   // 32-bit on purpose: right across the stamp's turn-over
        if (age < -AHEAD_MS) return 0;
        return Math.max(0, arrivedAt - Math.max(0, age));
    }

    /** A stamp this little ahead of our own clock reading is the same moment. */
    static final int AHEAD_MS = 50;

    static final String STRANGER = "something else is on the camera tool's port";

    /** Hello to the camera tool: says the app's half of the token and takes only a tool that
     *  answers with the other half. Any app on the car can listen on the tool's port before the
     *  tool does; without the answer it never learned, none of its pictures are read. */
    static void greet(java.io.InputStream in, java.io.OutputStream out, String ask, String answer) throws java.io.IOException {
        out.write(ask.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        out.flush();
        byte[] want = answer.getBytes(java.nio.charset.StandardCharsets.US_ASCII), got = new byte[want.length];
        int n = 0;
        try {
            while (n < got.length) {
                int k = in.read(got, n, got.length - n);
                if (k < 0) break;
                n += k;
            }
        } catch (java.io.IOException e) {
            n = -1;   // it said nothing in time, or hung up
        }
        if (n != got.length || !java.util.Arrays.equals(got, want)) throw new java.io.IOException(STRANGER);
    }

    /** The start command's word for "the tool holds its port". */
    static final String UP = "NKCAM_UP";

    /** The shell command that starts the camera tool (name = what pidof knows it by). One still
     *  running from before gets 6 s to let go (left alone it goes after 5); then a new one, cut
     *  loose from this link. token = the app's half, ":", the tool's half.
     *
     *  It ends with UP only once the tool's own log says it is serving, which the tool prints
     *  after it has taken the port (up to 3 s for that). The app must not speak to the port
     *  before: a program that took the port first would be told the app's half, could step
     *  aside, get the tool's answer with it and pass that on with pictures of its own. With
     *  the tool on the port nothing else can be there. */
    static String startCommand(String tool, String name, int port, int w, int h, String token, String view, String log) {
        String serving = "grep -q 'nkcam: serving' " + log;
        return "i=0; while pidof " + name + " >/dev/null && [ $i -lt 30 ]; do sleep 0.2; i=$((i+1)); done; "
                + ": >" + log + "; "
                + "setsid nohup " + tool + " serve " + port + " 1,3 " + w + " " + h + " " + token + " " + view
                + " >" + log + " 2>&1 </dev/null & "
                + "i=0; while [ $i -lt 30 ] && ! " + serving + "; do sleep 0.1; i=$((i+1)); done; "
                + serving + " && echo " + UP;
    }

    /** What the start command said: is the tool up and on its port? */
    static boolean started(String out) {
        return out != null && out.contains(UP);
    }

    /** From the fourth failure on, a go this often: another app that has the cameras may let go
     *  of them during the drive. MAX_FAILS = about an hour in D. */
    static final long SLOW_MS = 5 * 60_000;
    static final int QUICK_FAILS = 3, MAX_FAILS = 15;

    /** After this many failures in a row, how long to wait before the next go; -1 = no more until
     *  the car, the service or the switch starts again. */
    static long retryAfter(int fails) {
        return fails <= 0 ? 0 : fails == 1 ? 5_000 : fails == 2 ? 20_000 : fails == QUICK_FAILS ? 60_000 : fails < MAX_FAILS ? SLOW_MS : -1;
    }

    /** Is this failure worth a line in the event log? The slow ones in between all say the same. */
    static boolean saysSo(int fails) {
        return fails <= QUICK_FAILS + 1 || fails >= MAX_FAILS;
    }

    /** What the tool's own words point to, for the event line. The car opened the cameras and
     *  refused to start them (7DC324, and an owner whose sentry app keeps them to itself): a
     *  guess, so it says "may". "" = nothing to add. */
    static String hint(String toolSaid) {
        return toolSaid != null && toolSaid.contains("start rc=") ? "; another app may be using the cameras" : "";
    }
}
