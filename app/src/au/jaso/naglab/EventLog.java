package au.jaso.naglab;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * A small log of what the app did, kept in the app's own files so it survives the head unit
 * rebooting (logcat doesn't), plus the last crash. Both go in the car report. No Android in here:
 * tested on the Mac by EventLogTest.
 *
 * Only app events go in: why the app was started, a crash, a setting the car undid, keep-off
 * backing off. Never names, places, VIN or readings that identify the car. The phone lines (#50,
 * PhoneFollow) name a phone by its role only ("driver 1's phone") plus the last 4 of its address.
 */
final class EventLog {
    static final String FILE = "events.log";
    static final String CRASH_FILE = "last-crash.txt";
    /** Trimmed to the newest KEEP bytes once it grows past MAX. */
    static final int MAX = 64 * 1024, KEEP = 32 * 1024;

    private EventLog() {
    }

    static String stamp(long wallMs) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(wallMs));
    }

    /** Appends one line. Never throws: a full disk must not take the app down. */
    static synchronized void add(File dir, long wallMs, String what) {
        try {
            File f = new File(dir, FILE);
            String line = stamp(wallMs) + "  " + what.replace('\n', ' ') + "\n";
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write(line.getBytes(StandardCharsets.UTF_8));
            }
            if (f.length() > MAX) trim(f);
        } catch (IOException | RuntimeException ignored) {
            // nothing useful to do
        }
    }

    /** Keeps the newest KEEP bytes, starting at a whole line, written via a temp file and a rename. */
    static void trim(File f) throws IOException {
        byte[] all = read(f);
        int from = Math.max(0, all.length - KEEP);
        while (from > 0 && from < all.length && all[from - 1] != '\n') from++;
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(all, from, all.length - from);
        }
        if (!tmp.renameTo(f)) {
            tmp.delete();
            throw new IOException("rename failed");
        }
    }

    /** The last n lines, oldest first, or "" if there is no log. */
    static String tail(File dir, int n) {
        return tail(dir, n, "", true);
    }

    /** The last n lines that do (wanted) or don't contain part, oldest first. */
    static String tail(File dir, int n, String part, boolean wanted) {
        try {
            File f = new File(dir, FILE);
            if (!f.isFile()) return "";
            List<String> lines = new ArrayList<>();
            for (String l : new String(read(f), StandardCharsets.UTF_8).split("\n")) {
                if (!l.isEmpty() && l.contains(part) == wanted) lines.add(l);
            }
            StringBuilder s = new StringBuilder();
            for (String l : lines.subList(Math.max(0, lines.size() - n), lines.size())) s.append(l).append('\n');
            return s.toString();
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /**
     * Takes every line containing part out of the log (rewritten via a temp file and a rename).
     * For exp20's phone lines, which had the phone's name in them. Never throws; does nothing
     * when no line matches.
     */
    static synchronized void drop(File dir, String part) {
        try {
            File f = new File(dir, FILE);
            if (!f.isFile()) return;
            String all = new String(read(f), StandardCharsets.UTF_8);
            if (!all.contains(part)) return;
            StringBuilder keep = new StringBuilder();
            for (String l : all.split("\n")) if (!l.isEmpty() && !l.contains(part)) keep.append(l).append('\n');
            File tmp = new File(f.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(keep.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(f)) {
                tmp.delete();
                f.delete();   // can't rewrite it: losing the log beats keeping a name in it
            }
        } catch (IOException | RuntimeException ignored) {
            // nothing useful to do
        }
    }

    /** Writes the crash (time, app version, thread, stack) over the last one. Never throws. */
    static void crash(File dir, long wallMs, String version, String thread, Throwable t) {
        try {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            String stack = sw.toString();
            if (stack.length() > 16 * 1024) stack = stack.substring(0, 16 * 1024) + "\n...";
            String body = "time     " + stamp(wallMs) + "\napp      " + version + "\nthread   " + thread
                    + "\n\n" + stack;
            try (FileOutputStream out = new FileOutputStream(new File(dir, CRASH_FILE))) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            add(dir, wallMs, "crash: " + t.getClass().getName() + " on " + thread + " (see last crash)");
        } catch (IOException | RuntimeException ignored) {
            // nothing useful to do
        }
    }

    /** The first maxLines of the last crash, or null if there is none. */
    static String lastCrash(File dir, int maxLines) {
        try {
            File f = new File(dir, CRASH_FILE);
            if (!f.isFile()) return null;
            String[] lines = new String(read(f), StandardCharsets.UTF_8).split("\n");
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < Math.min(maxLines, lines.length); i++) s.append(lines[i]).append('\n');
            return s.toString();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static byte[] read(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r < 0) break;
                off += r;
            }
            return off == b.length ? b : java.util.Arrays.copyOf(b, off);
        }
    }
}
