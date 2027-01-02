package au.jaso.naglab;

/** Side camera on the dash (#101): when the cameras run and what shows. */
public class SideCamPlanTest {
    private static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** Does the app take a tool that answers its hello with this? */
    private static boolean greets(String answer, String want) {
        try {
            SideCamPlan.greet(new java.io.ByteArrayInputStream(answer.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)),
                    new java.io.ByteArrayOutputStream(), "hello111", want);
            return true;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    public static void main(String[] a) {
        final int L = SideCamPlan.LEFT, R = SideCamPlan.RIGHT, N = SideCamPlan.NONE, NO = Integer.MIN_VALUE;
        SideCamPlan p = new SideCamPlan();
        check(!p.cameras(1, 0) && !p.cameras(4, 100) && !p.cameras(4, 900), "P, then just into D: not yet");
        check(p.cameras(4, 1_100), "a second in D: cameras on");
        check(p.cameras(NO, 1_200) && p.cameras(-1, 1_600), "a reading that comes back empty doesn't drop them");
        check(!p.cameras(NO, 1_800), "no gear for over half a second: let go");
        check(!p.cameras(4, 1_900) && p.cameras(4, 2_900), "D again: a second again");
        check(!p.cameras(2, 3_000), "R: let go at once, BYD's reverse view needs them");
        check(!p.cameras(3, 3_100) && !p.cameras(1, 3_200), "N and P: off");
        check(!new SideCamPlan().cameras(NO, 5_000), "gear never read: off");

        // the owner's drive, 1 Jan: right arrow lit on the dash, car read 4, left panel came up
        check(SideCamPlan.side(4) == R && SideCamPlan.side(5) == R, "4 and 5 are the right indicator");
        check(SideCamPlan.side(2) == L && SideCamPlan.side(3) == L, "2 and 3 are the left indicator");
        check(SideCamPlan.side(0) == N && SideCamPlan.side(1) == N && SideCamPlan.side(6) == N && SideCamPlan.side(7) == N,
                "none, off, hazards, emergency: no side");
        p = new SideCamPlan();
        check(p.show(1, true, 10_000) == N, "no indicator: nothing");
        check(p.show(2, true, 10_100) == L, "left");
        check(p.show(1, true, 11_500) == L, "just off: stays up for a look");
        check(p.show(1, true, 11_700) == N, "1.5 s later: gone");
        check(p.show(4, true, 12_000) == R && p.show(2, true, 12_100) == L, "right, then left: changes at once");
        check(p.show(NO, true, 12_200) == L && p.show(NO, true, 13_700) == N, "no reading: runs out like an indicator that stopped");
        check(p.show(4, true, 14_000) == R && p.show(6, true, 14_100) == N, "hazards or anything unknown: gone at once");
        check(p.show(4, true, 15_000) == R && p.show(4, false, 15_100) == N, "cameras off (out of D): nothing, still indicating");
        check(new SideCamPlan().show(1, true, 100) == N, "just started, clock near zero: nothing shows by itself");

        check(SideCamPlan.input(L) == 3 && SideCamPlan.input(R) == 1 && SideCamPlan.input(N) == -1, "which camera");
        // the parked look (MainActivity "sidecam"): any app on the car can ask for it
        check(SideCamPlan.preview(true, L, 1, 5_000, 20_000) && !SideCamPlan.preview(true, R, 1, 20_000, 20_000), "parked look: in P, for as long as asked");
        check(!SideCamPlan.preview(false, L, 1, 5_000, 20_000), "parked look with the switch off: the cameras stay off");
        check(!SideCamPlan.preview(true, L, 4, 5_000, 20_000) && !SideCamPlan.preview(true, L, 2, 5_000, 20_000) && !SideCamPlan.preview(true, L, NO, 5_000, 20_000),
                "parked look in D, in R or with no gear reading: not a parked look");
        check(!SideCamPlan.preview(true, N, 1, 5_000, 20_000), "parked look at no side: the cameras stay off");
        check(SideCamPlan.previewSide(1) == L && SideCamPlan.previewSide(2) == R, "parked look: 1 left, 2 right");
        check(SideCamPlan.previewSide(0) == N && SideCamPlan.previewSide(7) == N && SideCamPlan.previewSide(-1) == N, "parked look: any other number shows nothing");
        check(SideCamPlan.fresh(1_000, 1_300) && !SideCamPlan.fresh(1_000, 1_301) && !SideCamPlan.fresh(0, 100), "over 300 ms old is not live");
        // a picture is as old as the tool says it was taken, not as new as its arrival: one that
        // waited in the line while the app was held up must not pass as live
        check(SideCamPlan.takenAt(10_000, 5_000, 4_990) == 9_990, "taken 10 ms before it arrived");
        check(!SideCamPlan.fresh(SideCamPlan.takenAt(10_000, 5_000, 4_600), 10_000), "arrived now, taken 400 ms ago: not live");
        check(SideCamPlan.takenAt(10_000, 0x100000010L, 0xFFFFFFF0) == 9_968, "the tool's clock is 32 bits: counts across its turn-over");
        check(SideCamPlan.takenAt(10_000, 5_000, 5_003) == 10_000, "a hair in the future: taken now");
        check(SideCamPlan.takenAt(10_000, 5_000, 9_000) == 0 && !SideCamPlan.fresh(SideCamPlan.takenAt(10_000, 5_000, 9_000), 10_000),
                "a time that can't be right: never shown");
        check(SideCamPlan.takenAt(200, 50_000, 10_000) == 0, "older than the clock itself: never shown");
        // the tool must say who it is before any picture: any app on the car can listen on its port
        check(greets("itsme222", "itsme222") && greets("itsme222NKCF", "itsme222"), "the tool answers right: taken");
        check(!greets("someone1", "itsme222") && !greets("itsme", "itsme222") && !greets("", "itsme222"), "a wrong, short or missing answer: refused");
        check(!greets("FCKN\1\0\0\0", "itsme222"), "pictures with no answer first: refused");
        java.io.ByteArrayOutputStream said = new java.io.ByteArrayOutputStream();
        try {
            SideCamPlan.greet(new java.io.ByteArrayInputStream("itsme222".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)), said, "hello111", "itsme222");
        } catch (java.io.IOException e) {
            said.reset();
        }
        check(said.toString().equals("hello111"), "says its own half and nothing else");
        // the app speaks to the port only once the tool it started holds it
        String cmd = SideCamPlan.startCommand("/data/local/tmp/naglab_nkcam", "naglab_nkcam", 5590, 576, 390, "aa:bb", "49,4,74,27", "/data/local/tmp/naglab_nkcam.log");
        check(cmd.contains("pidof naglab_nkcam") && cmd.contains("/data/local/tmp/naglab_nkcam serve 5590 1,3 576 390 aa:bb 49,4,74,27 >/data/local/tmp/naglab_nkcam.log"),
                "start: waits for an old one, then the tool with its port, cameras, size, token and view");
        check(cmd.indexOf(": >/data/local/tmp/naglab_nkcam.log") >= 0 && cmd.indexOf(": >/data/local/tmp/naglab_nkcam.log") < cmd.indexOf(" serve "),
                "start: the old log is emptied first, so an old line can't say this one is up");
        check(cmd.contains("grep -q 'nkcam: serving' /data/local/tmp/naglab_nkcam.log && echo " + SideCamPlan.UP) && !cmd.contains("; echo " + SideCamPlan.UP),
                "start: says up only when the tool's own log says it is serving");
        check(SideCamPlan.started("NKCAM_UP\n") && !SideCamPlan.started("") && !SideCamPlan.started("nkcam: port 5590 busy\n") && !SideCamPlan.started(null),
                "started: only on the tool's word");
        check(SideCamPlan.retryAfter(1) == 5_000 && SideCamPlan.retryAfter(3) == 60_000, "three quick goes");
        check(SideCamPlan.retryAfter(4) == 5 * 60_000 && SideCamPlan.retryAfter(14) == 5 * 60_000 && SideCamPlan.retryAfter(15) == -1,
                "then every 5 min, so cameras another app lets go of are picked up in the same drive, and an end to it");
        int lines = 0;
        for (int i = 1; i <= 15; i++) if (SideCamPlan.saysSo(i)) lines++;
        check(lines == 5 && SideCamPlan.saysSo(4) && !SideCamPlan.saysSo(5) && SideCamPlan.saysSo(15), "the slow goes don't fill the event log (" + lines + " lines)");
        // 7DC324, a Thai car on 0.10.29-exp1: the cameras opened and would not start
        check(SideCamPlan.hint(" (cam 1: start rc=1; cam 3: start rc=1)").contains("another app may"), "7DC324: points at another app");
        check(SideCamPlan.hint(" (nkcam: port 5590 busy)").isEmpty() && SideCamPlan.hint("").isEmpty() && SideCamPlan.hint(null).isEmpty(), "other failures: no guess");
        if (fails > 0) {
            System.out.println("SideCamPlanTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("SideCamPlanTest: all passed");
    }
}
