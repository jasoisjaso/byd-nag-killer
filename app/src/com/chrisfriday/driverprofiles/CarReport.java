package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarReads;
import com.chrisfriday.driverprofiles.profiles.CheckExport;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class CarReport {
    static final String FILE = "car-report.txt";

    private static final Pattern PROP_KEEP = Pattern.compile(
            "^(ro\\.build\\.|ro\\.product\\.|ro\\.board\\.|ro\\.hardware|ro\\.vendor\\.build\\.)"
                    + "|version|region|country|market|area|sw|hw|carconfig|car_type|cartype");
    private static final Pattern PROP_DROP = Pattern.compile(
            "serial|vin|imei|iccid|imsi|mac|addr|bt\\.name|ssid|phone|token|key|password|user");

    private CarReport() {
    }

    /** Builds the report (blocking, up to ~10 s), saves it, returns {summary, path or error}. */
    static String[] make(Context c) {
        StringBuilder top = new StringBuilder(), rest = new StringBuilder();
        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date());

        top.append("Driver Profiles car report\n");
        top.append("app      ").append(version(c, c.getPackageName())).append('\n');
        top.append("time     ").append(now).append('\n');
        top.append("model    ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" / ").append(Build.PRODUCT).append(" / ").append(Build.DEVICE).append('\n');
        top.append("build    ").append(Build.DISPLAY).append('\n');
        top.append("android  ").append(Build.VERSION.RELEASE).append(" (API ")
                .append(Build.VERSION.SDK_INT).append("), patch ")
                .append(Build.VERSION.SECURITY_PATCH).append('\n');
        top.append("adapter  ").append(version(c, "com.ts.appservice.caradapter")).append('\n');
        File jar = new File(Codes.JAR);
        top.append("library  ").append(Codes.JAR).append(jar.canRead() ? "  " + jar.length() + " bytes, "
                + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(jar.lastModified()))
                : "  NOT READABLE").append('\n');

        Codes codes = Codes.get();
        top.append("\nCommand numbers: ").append("car".equals(codes.source)
                ? "read from this car (" + codes.assist.size() + " commands)"
                : "BUILT-IN AU numbers, couldn't read the car's list: " + codes.error).append('\n');
        int moved = 0;
        for (String[] p : AdasClient.BUILT_IN) {
            int here = codes.code(p[0]), au = codes.builtIn(p[0]);
            String mark = here < 0 ? "  MISSING on this car" : here != au ? "  moved (AU car: " + au + ")" : "";
            if (here != au) moved++;
            top.append(String.format(Locale.US, "  %-40s %4s%s%n", p[0], here < 0 ? "-" : String.valueOf(here), mark));
        }
        top.append(moved == 0 ? "  same as the AU car\n" : "  " + moved + " differ from the AU car\n");

        top.append("\nReadings (raw values from the car, nothing is changed):\n");
        AdasClient adas = new AdasClient(c);
        adas.connect();
        long until = SystemClock.uptimeMillis() + 8000;
        while (!adas.isReady() && SystemClock.uptimeMillis() < until) SystemClock.sleep(100);
        if (!adas.isReady()) {
            top.append("  can't reach the car's ADAS service (CarAdapterService)\n");
        } else {
            top.append(CarReads.top(adas::read));   // read() falls back to the built-in numbers; the CAR READS below do not
        }
        String navi = Settings.Global.getString(c.getContentResolver(), "moet_extension_navi_display_mode");
        top.append("  Navigation display as BYD's page reads it (a stored value; 1 off, 2 simple, 3 small, 4 full)  ").append(navi == null ? "not set" : navi).append('\n');
        // what the app asks the car and what it answers (profiles/CarReads): the short list goes on screen, everything into the file
        String detail = "";
        String reads = "";
        if (adas.isReady()) {
            int model = VehicleDefs.readCode(adas);
            CarReads.Report asked = CarReads.report(adas, CarReads.answersFile(VehicleDefs.all(c), model), model);
            reads = "\n" + asked.summary;
            detail = asked.detail;
        }
        adas.disconnect();
        top.append("  DMS (driver monitoring) master/fatigue/attention  ")
                .append(Cars.link.alerts.readings.dms).append('/').append(Cars.link.alerts.readings.fatigue).append('/')
                .append(Cars.link.alerts.readings.attention).append(Cars.link.connected ? "" : "  (not connected)")
                .append('\n');

        top.append("\nApp state:\n");
        StringBuilder off = new StringBuilder();
        for (com.chrisfriday.driverprofiles.profiles.Setting n : com.chrisfriday.driverprofiles.profiles.Alerts.ALL) if (ProfileService.wantedOff(c, n)) off.append(n.key).append(' ');
        top.append("  profile has off ").append(off.length() == 0 ? "nothing" : off.toString().trim()).append('\n');
        top.append("  service        ").append(ProfileService.running ? "running" : "not running").append('\n');
        top.append("  helper         ").append(HelperPing.isAlive(c) ? "alive" : "not seen").append('\n');
        String listeners = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        top.append("  revive grant   ").append(listeners != null && listeners.contains(c.getPackageName())
                ? "yes" : "no").append('\n');

        top.append(reads);
        // Android settings the app reads or writes beside the car's own calls (the raw number, "never set" when the car has not stored one)
        top.append("\nAndroid settings:\n");
        for (String key : new String[]{"moet_extension_navi_display_mode", "moet_extension_navi_focus_map"}) {
            int v = Settings.Global.getInt(c.getContentResolver(), key, Integer.MIN_VALUE);
            top.append(String.format(Locale.US, "  global %-40s %s%n", key, v == Integer.MIN_VALUE ? "never set" : String.valueOf(v)));
        }
        top.append("  write grant    ").append(c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == android.content.pm.PackageManager.PERMISSION_GRANTED ? "yes" : "no").append('\n');
        top.append('\n').append(CheckExport.summary(Cars.validation(c)));

        rest.append(detail);
        rest.append('\n').append(CheckExport.log(checkLog(c)));
        rest.append("\nBYD / TS app versions:\n");
        List<String> pk = new ArrayList<>();
        for (PackageInfo p : c.getPackageManager().getInstalledPackages(0)) {
            if (p.packageName.startsWith("com.byd.") || p.packageName.startsWith("com.ts.")) {
                pk.add(String.format(Locale.US, "  %-45s %s (%d)", p.packageName, p.versionName,
                        p.getLongVersionCode()));
            }
        }
        Collections.sort(pk);
        for (String s : pk) rest.append(s).append('\n');

        rest.append("\nSystem properties (filtered, no serials or addresses):\n");
        rest.append(props());

        rest.append("\nAll assist commands on this car:\n");
        for (Map.Entry<String, Integer> e : codes.assist.entrySet()) {
            rest.append("  ").append(e.getValue()).append(' ').append(e.getKey()).append('\n');
        }

        String summary = top.toString(), full = summary + rest;
        String where;
        try {
            File dir = c.getExternalFilesDir(null);
            if (dir == null) throw new IllegalStateException("no app storage");
            File f = new File(dir, FILE);
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(full.getBytes(StandardCharsets.UTF_8));
            }
            where = f.getAbsolutePath();
        } catch (Exception e) {
            where = "couldn't save: " + e;
        }
        for (String line : summary.split("\n")) Log.w(DmsClient.TAG, "report: " + line);
        return new String[]{summary, where};
    }

    /** The check panel's log; empty when nothing has been checked. */
    private static List<String> checkLog(Context c) {
        File f = new File(c.getFilesDir(), CheckPanel.LOG);
        try {
            return f.exists() ? Files.readAllLines(f.toPath(), StandardCharsets.UTF_8) : Collections.<String>emptyList();
        } catch (Exception e) {
            return Collections.singletonList("couldn't read it: " + e);
        }
    }

    private static String version(Context c, String pkg) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(pkg, 0);
            return p.versionName + " (" + p.getLongVersionCode() + ")";
        } catch (Exception e) {
            return "not installed";
        }
    }

    private static String props() {
        StringBuilder sb = new StringBuilder();
        try {
            Process p = new ProcessBuilder("getprop").redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    int end = line.indexOf(']');
                    if (!line.startsWith("[") || end < 0) continue;
                    String key = line.substring(1, end).toLowerCase(Locale.US);
                    if (PROP_KEEP.matcher(key).find() && !PROP_DROP.matcher(key).find()) {
                        sb.append("  ").append(line).append('\n');
                    }
                }
            }
            p.waitFor();
        } catch (Exception e) {
            sb.append("  getprop failed: ").append(e).append('\n');
        }
        return sb.toString();
    }
}
