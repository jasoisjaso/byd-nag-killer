package au.jaso.naglab;

import java.io.File;
import java.nio.file.Files;

public final class EventLogTest {
    private static int fails;

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("nk-eventlog").toFile();
        long t = 1_765_400_000_000L;

        check(EventLog.tail(dir, 10).isEmpty(), "no log yet: empty");
        check(EventLog.lastCrash(dir, 10) == null, "no crash yet: none");

        EventLog.add(dir, t, "start: watchdog");
        EventLog.add(dir, t + 1000, "two\nlines");
        String tail = EventLog.tail(dir, 10);
        check(tail.split("\n").length == 2, "two events, two lines (a newline inside one is flattened)");
        check(tail.contains("start: watchdog") && tail.contains("two lines"), "both there");

        // Grows past MAX: trimmed to about KEEP, whole lines, newest kept.
        for (int i = 0; i < 3000; i++) EventLog.add(dir, t + i, "event number " + i + " padding padding padding");
        File f = new File(dir, EventLog.FILE);
        check(f.length() <= EventLog.MAX, "never above MAX (" + f.length() + ")");
        String all = new String(Files.readAllBytes(f.toPath()), "UTF-8");
        check(all.startsWith("20"), "starts at a whole line");
        check(all.contains("event number 2999 "), "newest kept");
        check(!all.contains("event number 5 "), "oldest dropped");
        check(EventLog.tail(dir, 3).trim().endsWith("event number 2999 padding padding padding"), "tail ends with the newest");
        check(!new File(dir, EventLog.FILE + ".tmp").exists(), "no temp file left behind");

        // Crash: written, and noted in the event log.
        try {
            throw new IllegalStateException("boom");
        } catch (IllegalStateException e) {
            EventLog.crash(dir, t, "0.10.5-test (99)", "naglab", e);
        }
        String crash = EventLog.lastCrash(dir, 40);
        check(crash != null && crash.contains("0.10.5-test (99)") && crash.contains("IllegalStateException: boom"),
                "last crash has the version and the exception");
        check(crash != null && crash.contains("EventLogTest"), "and the stack");
        check(EventLog.tail(dir, 1).contains("crash: java.lang.IllegalStateException on naglab"), "event log notes it");

        // #50: the phone lines have their own section in the car report and don't push events out of it
        File split = Files.createTempDirectory("nk-eventlog-split").toFile();
        EventLog.add(split, t, "app started: SYNC");
        for (int i = 0; i < 100; i++) EventLog.add(split, t + i, "phone log #1 8s: line " + i);
        String phones = EventLog.tail(split, 80, "phone log #", true);
        String rest = EventLog.tail(split, 40, "phone log #", false);
        check(phones.split("\n").length == 80 && phones.trim().endsWith("line 99") && !phones.contains("app started"),
                "only the phone lines, newest kept");
        check(rest.contains("app started: SYNC") && !rest.contains("phone log"), "the others without them");

        // exp20's phone lines had names in them: drop takes just those out
        EventLog.add(split, t, "phone log #3 0s: Alex's Pixel 3303 connected y favourite y");
        EventLog.drop(split, "phone log #");
        String left = EventLog.tail(split, 500);
        check(!left.contains("phone log #") && !left.contains("Alex") && left.contains("app started: SYNC"),
                "drop: old phone lines gone, the rest kept");
        EventLog.drop(split, "phone log #");
        check(EventLog.tail(split, 500).equals(left), "drop: nothing to drop changes nothing");

        // A folder that can't be written: no exception.
        EventLog.add(new File(dir, "missing/sub"), t, "x");
        EventLog.crash(new File(dir, "missing/sub"), t, "v", "th", new RuntimeException());
        check(true, "unwritable folder doesn't throw");

        System.out.println(fails == 0 ? "EventLogTest: all passed" : "EventLogTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }
}
