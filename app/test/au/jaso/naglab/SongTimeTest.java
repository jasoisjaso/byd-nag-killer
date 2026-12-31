package au.jaso.naglab;

/**
 * The song's running time under Now Playing on the dash (owner's pick, 31 Dec: layout B shows
 * "1:42 / 3:58"). Only when the source gives a length and a position; nothing made up.
 */
public final class SongTimeTest {
    private static int fails;

    public static void main(String[] a) {
        eq(SongTime.clock(0), "0:00", "zero");
        eq(SongTime.clock(5_000), "0:05", "5 s");
        eq(SongTime.clock(102_400), "1:42", "1:42, part seconds dropped");
        eq(SongTime.clock(238_999), "3:58", "3:58.999 is still 3:58");
        eq(SongTime.clock(3_600_000), "1:00:00", "an hour");
        eq(SongTime.clock(3_725_000), "1:02:05", "an hour and a bit");
        eq(SongTime.line(0.43f, 238_000), "1:42 / 3:58", "43% of 3:58");
        eq(SongTime.line(0f, 238_000), "0:00 / 3:58", "the start");
        eq(SongTime.line(1f, 238_000), "3:58 / 3:58", "the end");
        eq(SongTime.line(1.4f, 238_000), "3:58 / 3:58", "past the end: held at the end");
        // what a source doesn't give: no line at all
        eq(SongTime.line(-1f, 238_000), "", "no position");
        eq(SongTime.line(0.5f, -1), "", "no length");
        eq(SongTime.line(0.5f, 0), "", "length 0");
        eq(SongTime.line(Float.NaN, 238_000), "", "position NaN");
        if (fails > 0) {
            System.out.println("SongTimeTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("SongTimeTest: all passed");
    }

    private static void eq(String got, String want, String what) {
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL " + what + ": got \"" + got + "\", want \"" + want + "\"");
        }
    }
}
