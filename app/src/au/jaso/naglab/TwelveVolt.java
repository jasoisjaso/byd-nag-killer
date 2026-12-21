package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The 12 V check (21 Dec 2026, owner: honest, not a feature, one line in Live).
 *
 * The car gives the 12 V battery's voltage only in whole volts, cut not rounded (the update
 * service's getBatteryVoltage(0), car property 0x2140460C, an int: Peter's Shark read 13 with
 * his meter on 13.7 V). That can't tell a healthy battery from a tired one, so this never says
 * "health". What it can tell: while driving, the car charges the 12 V battery, and a battery
 * being charged sits at about 13.5-14.6 V whether it's lithium (Sealion 7, Seal) or lead-acid.
 * So while driving:
 * - 13 or 14: normal.
 * - 12 (12.0-12.99 V) for 3 readings in a row (2 minutes or more): a low drive. One low drive
 *   isn't flagged; 3 low drives in 30 days are (not being charged right, or a weak battery).
 * - 11 or less (under 12 V) twice in a row: flagged at once.
 * - 15 or more twice in a row: flagged (overcharging).
 * Read about once a minute, only while driving (not in P, or rolling), so the car's own
 * charging is known to be on. Research: nag-killer-private/explore/12v-check-2026-12-21.md.
 *
 * Pure: the service feeds it readings and keeps what save() returns.
 */
final class TwelveVolt {
    static final int OK_MIN = 13, HIGH = 15, VERY_LOW = 11;
    /** Readings outside this aren't a 12 V figure (Yoldas takes 8-16.5 for the same read). */
    static final int VALID_MIN = 8, VALID_MAX = 17;
    static final int LOW_RUN = 3, BAD_RUN = 2, LOW_DRIVES = 3;
    static final long WINDOW_MS = 30L * 24 * 3_600_000L;
    /** A gap this long between readings = the car was off: a new drive. */
    static final long NEW_DRIVE_MS = 10 * 60_000L;

    static final int NONE = 0, NORMAL = 1, WATCH = 2, LOW = 3, VERY = 4, OVER = 5;

    /** When each low drive was seen, very low / high last seen (0 = never). */
    final List<Long> lowDrives = new ArrayList<>();
    long veryLowAt, highAt;
    int lastVolts = Integer.MIN_VALUE;
    long lastAt;
    private int lowRun, veryRun, highRun;
    private boolean driveCounted;
    boolean changed;

    static boolean valid(int v) {
        return v >= VALID_MIN && v <= VALID_MAX;
    }

    /** One reading, while driving. */
    synchronized void add(long now, int volts) {
        if (!valid(volts)) return;
        if (lastAt == 0 || now - lastAt > NEW_DRIVE_MS || now < lastAt) {
            lowRun = veryRun = highRun = 0;
            driveCounted = false;
        }
        lastAt = now;
        lastVolts = volts;
        lowRun = volts < OK_MIN ? lowRun + 1 : 0;
        veryRun = volts <= VERY_LOW ? veryRun + 1 : 0;
        highRun = volts >= HIGH ? highRun + 1 : 0;
        if (lowRun >= LOW_RUN && !driveCounted) {
            driveCounted = true;
            lowDrives.add(now);
            changed = true;
        }
        if (veryRun >= BAD_RUN && veryLowAt != now) {
            veryLowAt = now;
            changed = true;
        }
        if (highRun >= BAD_RUN && highAt != now) {
            highAt = now;
            changed = true;
        }
        while (!lowDrives.isEmpty() && now - lowDrives.get(0) > WINDOW_MS) {
            lowDrives.remove(0);
            changed = true;
        }
    }

    synchronized int lowDrives(long now) {
        int n = 0;
        for (long t : lowDrives) if (now - t <= WINDOW_MS && t <= now) n++;
        return n;
    }

    /** NONE before any reading. */
    synchronized int status(long now) {
        if (lastVolts == Integer.MIN_VALUE) return NONE;
        if (veryLowAt > 0 && now - veryLowAt <= WINDOW_MS) return VERY;
        if (highAt > 0 && now - highAt <= WINDOW_MS) return OVER;
        int n = lowDrives(now);
        if (n >= LOW_DRIVES) return LOW;
        if (n > 0) return WATCH;
        return NORMAL;
    }

    /** The word key for Live's line, null = no line. */
    static String key(int status) {
        switch (status) {
            case NORMAL: return "live_12v_normal";
            case WATCH: return "live_12v_watch";
            case LOW: return "live_12v_low";
            case VERY: return "live_12v_very_low";
            case OVER: return "live_12v_high";
            default: return null;
        }
    }

    /** Needs looking at (the line takes the warning colour). */
    static boolean warn(int status) {
        return status == LOW || status == VERY || status == OVER;
    }

    synchronized String save() {
        StringBuilder b = new StringBuilder();
        b.append(lastVolts == Integer.MIN_VALUE ? "" : String.valueOf(lastVolts)).append('|').append(lastAt)
                .append('|').append(veryLowAt).append('|').append(highAt).append('|');
        for (int i = 0; i < lowDrives.size(); i++) {
            if (i > 0) b.append(',');
            b.append(lowDrives.get(i));
        }
        changed = false;
        return b.toString();
    }

    static TwelveVolt load(String s) {
        TwelveVolt t = new TwelveVolt();
        if (s == null) return t;
        String[] f = s.split("\\|", -1);
        if (f.length != 5) return t;
        try {
            if (!f[0].isEmpty()) t.lastVolts = Integer.parseInt(f[0]);
            t.lastAt = Long.parseLong(f[1]);
            t.veryLowAt = Long.parseLong(f[2]);
            t.highAt = Long.parseLong(f[3]);
            if (!f[4].isEmpty()) for (String x : f[4].split(",")) t.lowDrives.add(Long.parseLong(x));
        } catch (NumberFormatException e) {
            return new TwelveVolt();
        }
        return t;
    }

    /** For the car report. */
    synchronized String line(long now) {
        return String.format(Locale.US, "status %d, last %s V, low drives in 30 days %d, very low %s, high %s",
                status(now), lastVolts == Integer.MIN_VALUE ? "-" : String.valueOf(lastVolts), lowDrives(now),
                veryLowAt > 0 ? (now - veryLowAt) / 3_600_000L + " h ago" : "never",
                highAt > 0 ? (now - highAt) / 3_600_000L + " h ago" : "never");
    }
}
