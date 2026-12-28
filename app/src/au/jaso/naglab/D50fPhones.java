package au.jaso.naglab;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The D50F car report's phone section (discussion #63): kosmos5457 has two iPhones and a wired
 * CarPlay box, and asked whether the app could pick which phone is on CarPlay without a restart.
 * On the Sealion 7 that goes through the car's phone service (PhoneClient, #50), which his report
 * couldn't reach. This lists what his car has instead, to see whether there is a way in at all.
 *
 * Reads only, and never anything about the phones themselves: no names, no addresses (the
 * report gets shared). The car's own (system) apps by package name with their services, the system's service names,
 * and BYD's settings named after phones, CarPlay or Bluetooth with their value.
 */
final class D50fPhones {
    private D50fPhones() {
    }

    /** PhoneClient.PKG (not referenced, so the D50F tests don't pull the phone client in). */
    static final String S7_PHONE = "com.ts.car.dcm.dccontroller";
    static final Pattern APPS = Pattern.compile(
            "(?i)carplay|androidauto|projection|mirror|bluetooth|btsetting|btcall|\\.bt|phone|dcm|carlink|hicar|carlife");
    static final Pattern IDS = Pattern.compile(
            "(?i)CARPLAY|CAR_PLAY|ANDROID_?AUTO|PHONE|BLUETOOTH|(^|_)BT(_|$)|PROJECTION|MIRROR|HICAR|CARLIFE");
    private static final Pattern FIRST = Pattern.compile("(?i)CARPLAY|CAR_PLAY|PHONE|PROJECTION");
    private static final int MAX_APPS = 14, MAX_SERVICES = 8, MAX_IDS = 40, MAX_CHARS = 4 * 1024;

    static String report(Context c) {
        D50fCar.exempt();
        StringBuilder sb = new StringBuilder("Phones on this car (D50F, read only, nothing was changed):\n");
        sb.append("  Sealion 7 phone service (").append(S7_PHONE).append("): ")
                .append(installed(c, S7_PHONE) ? "on this car" : "not on this car").append('\n');
        // the readings first: the size cut takes the long lists, never a reading
        D50fLights.ids(c, sb, IDS, FIRST, "phone/carplay/bluetooth/projection", MAX_IDS);
        services(sb);
        apps(c, sb);
        if (sb.length() <= MAX_CHARS) return sb.toString();
        String cut = "    (cut here to keep the report small)\n";
        return sb.substring(0, sb.lastIndexOf("\n", MAX_CHARS - cut.length()) + 1) + cut;
    }

    private static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void apps(Context c, StringBuilder sb) {
        PackageManager pm = c.getPackageManager();
        List<PackageInfo> all;
        try {
            all = pm.getInstalledPackages(PackageManager.GET_SERVICES);
        } catch (Throwable t) {
            sb.append("  apps: ").append(D50fCar.cause(t).getClass().getSimpleName()).append('\n');
            return;
        }
        List<PackageInfo> hits = new ArrayList<>();
        for (PackageInfo p : all) {
            // the car's own apps only: what the owner installed is their business
            boolean system = p.applicationInfo != null && (p.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
            if (system && p.packageName != null && APPS.matcher(p.packageName).find()) hits.add(p);
        }
        Collections.sort(hits, (a, b) -> a.packageName.compareTo(b.packageName));
        sb.append("  the car's own phone/CarPlay/Bluetooth apps: ").append(hits.size()).append('\n');
        for (int i = 0; i < hits.size() && i < MAX_APPS; i++) {
            PackageInfo p = hits.get(i);
            sb.append("    ").append(p.packageName).append(' ').append(p.versionName).append('\n');
            ServiceInfo[] ss = p.services;
            if (ss == null) continue;
            for (int k = 0; k < ss.length && k < MAX_SERVICES; k++) {
                sb.append("      service ").append(ss[k].name).append(ss[k].exported ? " (exported)" : "").append('\n');
            }
            if (ss.length > MAX_SERVICES) sb.append("      (").append(ss.length - MAX_SERVICES).append(" more services)\n");
        }
        if (hits.size() > MAX_APPS) sb.append("    (").append(hits.size() - MAX_APPS).append(" more not listed)\n");
    }

    /** Android's own list of system services, the ones named like a phone or CarPlay. */
    private static void services(StringBuilder sb) {
        List<String> hits = new ArrayList<>();
        try {
            Object[] names = (Object[]) Class.forName("android.os.ServiceManager").getMethod("listServices").invoke(null);
            if (names != null) for (Object n : names) if (n != null && APPS.matcher(n.toString()).find()) hits.add(n.toString());
        } catch (Throwable t) {
            sb.append("  system services: ").append(D50fCar.cause(t).getClass().getSimpleName()).append('\n');
            return;
        }
        Collections.sort(hits);
        sb.append("  system services named like a phone/CarPlay/Bluetooth: ").append(hits.isEmpty() ? "none" : hits.toString()).append('\n');
    }
}
