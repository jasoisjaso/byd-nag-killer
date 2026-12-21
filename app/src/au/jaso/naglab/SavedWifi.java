package au.jaso.naglab;

import android.content.Context;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Join a saved network at start (#74): idea, design and code by Mitch (@MBj1703), from his own
 *  build; location access is asked for from the picker only.
 *  Uses Android's existing saved credentials, never reads or sends a password. targetSdk 28. */
final class SavedWifi {
    private final WifiManager wifi;
    SavedWifi(Context c) {
        wifi = (WifiManager)c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }
    /** Android lists saved networks only with location access (granted from the picker). */
    static boolean allowed(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    boolean enabled() { return wifi != null && wifi.isWifiEnabled(); }
    List<String> names() {
        TreeSet<String> names = new TreeSet<>();
        List<WifiConfiguration> saved = wifi == null ? null : wifi.getConfiguredNetworks();
        if (saved != null) for (WifiConfiguration n : saved) {
            String name = StartupWifi.unquote(n.SSID);
            if (StartupWifi.matches(name, n.SSID)) names.add(name);
        }
        return new ArrayList<>(names);
    }
    boolean connected(String name) {
        WifiInfo info = wifi == null ? null : wifi.getConnectionInfo();
        return info != null && StartupWifi.matches(name, info.getSSID())
                && info.getSupplicantState() == SupplicantState.COMPLETED;
    }
    /** No new configurations, credentials or persistent priority changes. */
    String request(String name) {
        if (connected(name)) return "already connected";
        List<WifiConfiguration> saved = wifi == null ? null : wifi.getConfiguredNetworks();
        if (saved != null) for (WifiConfiguration n : saved) {
            if (StartupWifi.matches(name, n.SSID))
                return wifi.enableNetwork(n.networkId, true) ? "connection requested" : "connection refused";
        }
        return "selected saved network unavailable (save it in the car and check Wi-Fi permissions)";
    }
}
