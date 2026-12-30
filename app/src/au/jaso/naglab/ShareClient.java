package au.jaso.naglab;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sends a finished battery test result to the collector (see Share), once, and only after the
 * Health page has had its "this is shared" line on screen for a minute with nobody saying
 * "Don't share". On by default; the switch is in About and on the Health page. Switching it off
 * after a result has gone asks the collector to forget it.
 *
 * Apart from the update check and a car report the owner sends (sendReport, on their tap only)
 * this is the only time the app goes online. One small POST per
 * test (and one more if the charger's figure is typed in later). The car is often offline, so a
 * failed try is left for ten minutes and tried again from the service's normal poll.
 */
final class ShareClient {
    private ShareClient() {
    }

    private static volatile boolean busy;
    private static volatile long lastTry;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
    }

    static boolean on(Context c) {
        return prefs(c).getBoolean(Share.KEY_ON, true);
    }

    /** The test's result has gone (and nothing about it has changed since). */
    static boolean sent(Context c, Share.Result r) {
        return r != null && r.key().equals(prefs(c).getString(Share.KEY_SENT, null));
    }

    /** What the collector said last time, or null. */
    static Share.Baseline lastReply(Context c) {
        return Share.reply(prefs(c).getString(Share.KEY_REPLY, null));
    }

    /** The finished test as it would be sent, or null when there is no finished test. */
    static Share.Result build(Context c) {
        Trips.TestRun run = NagService.testRun(c);
        if (run.state != Trips.TestRun.DONE || Float.isNaN(run.fullKwh)) return null;
        SharedPreferences p = prefs(c);
        Share.Result r = new Share.Result();
        String id = p.getString(Share.KEY_ID, null);
        if (id == null) {
            id = Share.newId(new java.security.SecureRandom());
            p.edit().putString(Share.KEY_ID, id).apply();
        }
        r.id = id;
        // the battery size the Health page settled on when it showed the notice
        r.pack = p.getFloat(Share.KEY_PACK, Trips.PACK_KWH);
        r.full = run.fullKwh;
        r.lowPct = run.lowSoc;
        r.into = run.kwhIn();
        r.endWall = run.endWall;
        Trips.Reading live = NagService.live;
        r.odo = !Float.isNaN(run.lowOdo) ? run.lowOdo : live != null ? live.odo : Float.NaN;
        if (Float.isNaN(r.odo)) return null;   // can't be put in a band: wait until the car says
        r.charger = p.getFloat(BatteryScreen.KEY_TEST_KWH + run.endWall, Float.NaN);
        // the car's own average, as the dash shows it (the kWh counter over the km runs 7-9% high, #21)
        if (live != null && !Float.isNaN(live.odo) && live.odo >= 100) r.life100 = live.life100;
        try {
            List<Trips.Trip> done = Trips.load(new File(c.getFilesDir(), NagService.TRIPS_FILE));
            List<Trips.Charge> charges = Trips.charges(done, null);
            int dc = 0;
            for (Trips.Charge ch : charges) if (BatteryScreen.isDc(c, ch)) dc++;
            r.charges = charges.size();
            if (r.charges > 0) r.dcShare = dc / (float) r.charges;
            float[] d = Trips.driveAfter(done, run.endWall);
            if (d[1] >= Trips.DRIVE_MIN_KWH) {
                r.driveKwh = d[0];
                r.driveBat = d[1];
            }
        } catch (Exception e) {
            r.charges = -1;
        }
        r.model = (Build.MANUFACTURER + " " + Build.MODEL).trim();
        r.build = firmware();
        try {
            r.app = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            r.app = "?";
        }
        // The command numbers this firmware uses for what the app does: with these from a few
        // cars, a firmware that moves them can be supported without asking anyone for a report.
        Map<String, Integer> codes = new LinkedHashMap<>();
        try {
            Codes k = Codes.get();
            if ("car".equals(k.source)) {
                for (String[][] set : new String[][][]{AdasClient.BUILT_IN, AdasClient.BUILT_IN_SEAT, AdasClient.BUILT_IN_TRIP}) {
                    for (String[] e : set) codes.put(e[0], k.code(e[0]));
                }
            }
        } catch (Throwable t) {
            codes.clear();
        }
        r.codes = codes;
        return r;
    }

    /** BYD's own software version (CarModel.firmware), which is what tells one car's software
     *  from another's. Android's build name is the same on all of them (RQ3A.211001.001
     *  test-keys), so it is only the fallback. */
    private static String firmware() {
        String v = CarModel.firmware();
        return v.isEmpty() ? Build.DISPLAY : v;
    }

    /** The Health page has the "this is shared" line on screen for this result: from now the
     *  owner has a minute to say no. Remembers the battery size the page is using. */
    static void noticeShown(Context c, Share.Result r, float pack) {
        SharedPreferences p = prefs(c);
        if (r.endWall == p.getLong(Share.KEY_DUE_FOR, 0)) return;
        p.edit().putLong(Share.KEY_DUE_FOR, r.endWall).putLong(Share.KEY_DUE, System.currentTimeMillis() + Share.WAIT_MS)
                .putFloat(Share.KEY_PACK, pack).apply();
    }

    /** Seconds until it goes (0 = any moment now), or -1 when nothing is waiting to go. */
    static int secondsLeft(Context c, Share.Result r) {
        SharedPreferences p = prefs(c);
        if (r == null || !on(c) || sent(c, r) || r.endWall != p.getLong(Share.KEY_DUE_FOR, 0)) return -1;
        return (int) Math.max(0, (p.getLong(Share.KEY_DUE, 0) - System.currentTimeMillis() + 999) / 1000);
    }

    /** On or off. Off after a result has gone: the collector is asked to forget it (kept trying
     *  until it answers). On again: the notice and its minute start over. */
    static void setOn(Context c, boolean on) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit().putBoolean(Share.KEY_ON, on).remove(Share.KEY_DUE_FOR).remove(Share.KEY_DUE);
        if (!on) {
            if (p.getString(Share.KEY_SENT, null) != null) e.putBoolean(Share.KEY_FORGET, true);
            e.remove(Share.KEY_SENT).remove(Share.KEY_REPLY);
        } else {
            e.remove(Share.KEY_FORGET);
        }
        e.apply();
        lastTry = 0;
        tick(c);
    }

    /** Called from the service's normal poll and from the Health page: does whatever is due. */
    static void tick(Context ctx) {
        final Context c = ctx.getApplicationContext();
        final SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        if (busy || now - lastTry < Share.RETRY_MS) return;
        final String id = p.getString(Share.KEY_ID, null);
        if (!on(c)) {
            if (!p.getBoolean(Share.KEY_FORGET, false) || id == null) return;
            run(() -> {
                String reply = post("/v1/forget", "{\"id\":\"" + id + "\"}");
                if (reply != null && reply.contains("\"ok\":true")) {
                    p.edit().remove(Share.KEY_FORGET).apply();
                    Log.w(NagService.TAG, "share: result forgotten by the collector");
                }
            });
            return;
        }
        // the cheap checks first: this runs on every poll, and build() reads the trip log
        Trips.TestRun run = NagService.testRun(c);
        if (run.state != Trips.TestRun.DONE) return;
        if (run.endWall != p.getLong(Share.KEY_DUE_FOR, 0) || now < p.getLong(Share.KEY_DUE, 0)) return;
        float charger = p.getFloat(BatteryScreen.KEY_TEST_KWH + run.endWall, Float.NaN);
        String key = Share.key(run.endWall, charger, driveReady(c, run.endWall));
        // Sent before the collector gave out report codes: send it once more to get its code
        // (the collector knows it's the same test and keeps it once).
        boolean noCode = Share.verifyCode(p.getString(Share.KEY_REPLY, null)) == null
                && !key.equals(p.getString(KEY_CODE_TRY, null));
        if (key.equals(p.getString(Share.KEY_SENT, null)) && !noCode) return;
        final Share.Result r = build(c);
        if (r == null || (sent(c, r) && !noCode)) return;
        if (noCode) p.edit().putString(KEY_CODE_TRY, key).apply();
        final String body = Share.json(r, Calendar.getInstance());
        run(() -> {
            String reply = post("/v1/result", body);
            if (Share.reply(reply) == null) {
                Log.w(NagService.TAG, "share: not sent (" + (reply == null ? "no answer" : reply) + ")");
                return;
            }
            if (!on(c)) {
                // Switched off while it was on its way. setOn only asks for a forget when a
                // result is marked as sent, and this one wasn't yet, so ask here: otherwise
                // "Don't share" tapped in that second would leave the result with the collector.
                p.edit().putBoolean(Share.KEY_FORGET, true).apply();
                lastTry = 0;   // the next poll sends the forget, no ten-minute wait
                Log.w(NagService.TAG, "share: switched off while sending, asking the collector to forget it");
                return;
            }
            p.edit().putString(Share.KEY_SENT, r.key()).putString(Share.KEY_REPLY, reply).apply();
            NagService.testVersion++;   // the Health page redraws
            Log.w(NagService.TAG, "share: battery test result sent");
        });
    }

    /** The result key last sent again only to get its report code: once, not every poll. */
    private static final String KEY_CODE_TRY = "share_code_try";
    private static long driveFor = -1, driveMtime = -1;
    private static boolean driveDone;

    /** Has the driving check for this test been driven yet? Read from the trip log only when the
     *  log has changed: this is asked on every poll. */
    static synchronized boolean driveReady(Context c, long endWall) {
        File f = new File(c.getFilesDir(), NagService.TRIPS_FILE);
        long m = f.lastModified();
        if (endWall != driveFor || m != driveMtime) {
            driveFor = endWall;
            driveMtime = m;
            try {
                driveDone = Trips.driveAfter(Trips.load(f), endWall)[1] >= Trips.DRIVE_MIN_KWH;
            } catch (Exception e) {
                driveDone = false;
            }
        }
        return driveDone;
    }

    /** The code the collector gave this test (its public report page), or null when this test
     *  hasn't been shared. A resend with the driving check keeps the same code. */
    static String verifyCode(Context c, long endWall) {
        String sent = prefs(c).getString(Share.KEY_SENT, null);
        if (!on(c) || sent == null || !sent.startsWith(endWall + ":")) return null;
        return Share.verifyCode(prefs(c).getString(Share.KEY_REPLY, null));
    }

    private static void run(final Runnable job) {
        busy = true;
        lastTry = System.currentTimeMillis();
        new Thread(() -> {
            try {
                job.run();
            } catch (Throwable t) {
                Log.w(NagService.TAG, "share: " + t);
            } finally {
                busy = false;
            }
        }, "naglab-share").start();
    }

    /** About > Car report > Send: the report the owner has just been shown goes to the
     *  collector, once, on their tap. Blocking: call it off the main thread. Returns the code to
     *  post, "" when the collector was reached but didn't take it, null when it couldn't be
     *  reached (the car is offline). Nothing is kept to try again later. */
    static String sendReport(Context c, String report) {
        String app;
        try {
            app = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            app = "";
        }
        String body = Share.reportJson(report, app, CarModel.firmware(), Trips.CAR.name);
        // some cars keep the app off their SIM, and put that back minutes after it's lifted (#103)
        String lift = LIFT.ask(c);
        String reply = post("/v1/report", body);
        if (reply == null && "lifted".equals(lift)) {   // only just let through: once more
            android.os.SystemClock.sleep(3_000);
            reply = post("/v1/report", body);
        }
        if (reply == null) return null;
        String code = Share.reportCode(reply);
        Log.w(DmsClient.TAG, "car report: sent, " + (code != null ? "code " + code : "not taken: " + reply));
        return code == null ? "" : code;
    }

    // ---- Daily car report (DailyReport): only after the owner turned it on, for 7 days.

    private static volatile boolean dailyBusy;
    private static volatile long dailyTry;
    /** elapsedRealtime of the first poll in this run of the app (BYD stops it at every car off). */
    private static long dailyUpSince;

    static boolean dailyOn(Context c) {
        return DailyReport.on(prefs(c).getLong(DailyReport.KEY_UNTIL, 0), System.currentTimeMillis());
    }

    /** Switch it on to the end of the 7th day (a new tester id each time), or off now. */
    static void setDaily(Context c, boolean on) {
        long now = System.currentTimeMillis();
        SharedPreferences.Editor e = prefs(c).edit().putBoolean(DailyReport.KEY_ASKED, true);
        if (on) {
            e.putLong(DailyReport.KEY_START, now)
                    .putLong(DailyReport.KEY_UNTIL, DailyReport.untilFor(now, java.util.TimeZone.getDefault()))
                    .putString(DailyReport.KEY_ID, DailyReport.newId(new java.util.Random()))
                    .putInt(DailyReport.KEY_PER_DAY, DailyReport.PER_DAY)   // said yes to "up to 4 a day"
                    .remove(DailyReport.KEY_DAY).remove(DailyReport.KEY_COUNT).remove(DailyReport.KEY_LAST)
                    .remove(DailyReport.KEY_CODES);
            dailyTry = 0;
        } else {
            e.remove(DailyReport.KEY_UNTIL);
        }
        e.commit();
        Log.w(NagService.TAG, "daily report: " + (on ? "on for " + DailyReport.DAYS + " days" : "off"));
    }

    /** {until, last code or null} for the screen. */
    static Object[] dailyState(Context c) {
        SharedPreferences p = prefs(c);
        return new Object[]{p.getLong(DailyReport.KEY_UNTIL, 0), DailyReport.lastCode(p.getString(DailyReport.KEY_CODES, ""))};
    }

    /** From the service's poll: sends a report when one is due. Cheap when off. */
    static void dailyTick(Context ctx) {
        long up = android.os.SystemClock.elapsedRealtime();
        if (dailyUpSince == 0) dailyUpSince = up;
        final Context c = ctx.getApplicationContext();
        final SharedPreferences p = prefs(c);
        final long now = System.currentTimeMillis();
        final java.util.TimeZone tz = java.util.TimeZone.getDefault();
        // driven, or charging: when the battery heats for a charge is what #69 wants to see.
        // Charging as the car says it (state 1), not the plug alone: a car left plugged in
        // after its charge, screen awake, was a parked car sending.
        boolean driven = DailyReport.active(NagService.drivenAt, NagService.chargingAt, up);
        final int day = p.getInt(DailyReport.KEY_DAY, 0), count = p.getInt(DailyReport.KEY_COUNT, 0);
        final long last = p.getLong(DailyReport.KEY_LAST, 0);
        if (!DailyReport.due(p.getLong(DailyReport.KEY_UNTIL, 0), day, count, last,
                p.getInt(DailyReport.KEY_PER_DAY, DailyReport.PER_DAY_OLD), now, tz,
                up - dailyUpSince, now - dailyTry, dailyBusy, driven)) return;
        dailyBusy = true;
        dailyTry = now;
        final int nth = DailyReport.sentToday(day, count, now, tz) + 1;
        // Booked first, written now: if BYD stops the app mid-send, the next start won't send it again.
        p.edit().putInt(DailyReport.KEY_DAY, DailyReport.dayKey(now, tz)).putInt(DailyReport.KEY_COUNT, nth)
                .putLong(DailyReport.KEY_LAST, now).commit();
        new Thread(() -> {
            boolean sent = false;
            try {
                String[] r = CarReport.make(c);
                String full = r.length > 2 ? r[2] : r[0];
                full = DailyReport.mark(full, DailyReport.line(p.getString(DailyReport.KEY_ID, "?"),
                        p.getLong(DailyReport.KEY_START, now), now, tz, nth));
                if (!dailyOn(c)) return;   // switched off while the report was being made
                String code = sendReport(c, full);
                if (code == null || code.isEmpty()) {
                    Log.w(NagService.TAG, "daily report: not sent (" + (code == null ? "offline" : "refused") + "), trying later");
                    return;
                }
                sent = true;
                p.edit().putString(DailyReport.KEY_CODES, DailyReport.addCode(p.getString(DailyReport.KEY_CODES, ""), code)).commit();
                EventLog.add(c.getFilesDir(), now, "daily report sent: " + code + " (no. " + nth + " today)");
                Log.w(NagService.TAG, "daily report: sent, code " + code);
            } catch (Throwable t) {
                Log.w(NagService.TAG, "daily report: " + t);
            } finally {
                if (!sent) {   // hand the booking back
                    p.edit().putInt(DailyReport.KEY_DAY, day).putInt(DailyReport.KEY_COUNT, count)
                            .putLong(DailyReport.KEY_LAST, last).commit();
                }
                dailyBusy = false;
            }
        }, "naglab-daily").start();
    }

    /** Asks the car to let the app onto its mobile data; a test's own stand-in. Blocking. */
    interface Lift {
        String ask(Context c);
    }

    static volatile Lift LIFT = c -> NagService.liftDataBlockFor(c, "car report");

    /** Where the collector is: Share.URL, or a test's own server. */
    static volatile String base = Share.URL;

    /** The collector's answer to a GET as text (also for 4xx), or null if it couldn't be
     *  reached. Blocking. */
    static String get(String path, int max) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(base + path).openConnection();
            h.setConnectTimeout(10_000);
            h.setReadTimeout(20_000);
            int code = h.getResponseCode();
            InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            if (in == null) return "";
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0 && buf.size() < max) buf.write(b, 0, n);
            in.close();
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    /** The collector's answer as text, or null if it couldn't be reached. */
    static String post(String path, String body) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(base + path).openConnection();
            h.setConnectTimeout(10_000);
            h.setReadTimeout(15_000);
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            h.setFixedLengthStreamingMode(out.length);
            try (OutputStream o = h.getOutputStream()) {
                o.write(out);
            }
            int code = h.getResponseCode();
            InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            if (in == null) return "";
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[2048];
            int n;
            while ((n = in.read(b)) > 0 && buf.size() < 32_768) buf.write(b, 0, n);
            in.close();
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (h != null) h.disconnect();
        }
    }
}
