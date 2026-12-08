package au.jaso.naglab;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Driver profiles on the car (see DriverKeys for how they're kept). One or two drivers; with
 * one, the app looks and behaves as it did before profiles.
 *
 * Switching is a plain method, never a service action: the service is exported, and a switch
 * can turn safety systems off for a person (docs/adr/0002), so only the app's own taps do it.
 */
final class Drivers {
    private Drivers() {
    }

    static final String KEY_COUNT = "drivers", KEY_CURRENT = "driver_current",
            KEY_NAME = "driver_name_", KEY_COLOUR = "driver_colour_",
            KEY_BUTTON = "driver_button", KEY_SEAT_SAVED = "driver_seat_saved_",
            KEY_BT_ADDR = "driver_bt_addr_", KEY_BT_NAME = "driver_bt_name_",
            KEY_AMBIENT_SYNC = "driver_ambient_sync";
    static final String STORE = "naglab_driver_";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
    }

    static int count(Context c) {
        int n = prefs(c).getInt(KEY_COUNT, 1);
        return n == 2 ? 2 : 1;
    }

    static boolean two(Context c) {
        return count(c) == 2;
    }

    static int current(Context c) {
        int n = prefs(c).getInt(KEY_CURRENT, 1);
        return n == 2 && two(c) ? 2 : 1;
    }

    static String name(Context c, int n) {
        String s = prefs(c).getString(KEY_NAME + n, null);
        return s == null || s.trim().isEmpty() ? DriverKeys.defaultName(n) : s;
    }

    static boolean named(Context c, int n) {
        String s = prefs(c).getString(KEY_NAME + n, null);
        return s != null && !s.trim().isEmpty();
    }

    /** Index into DriverKeys.COLOURS. */
    static int colourIndex(Context c, int n) {
        int i = prefs(c).getInt(KEY_COLOUR + n, n == 2 ? 3 : 0);
        return i >= 0 && i < DriverKeys.COLOURS.length ? i : 0;
    }

    static int colour(Context c, int n) {
        if (n == 1 && !two(c) && !named(c, 1)) return DriverKeys.UNNAMED;
        return DriverKeys.COLOURS[colourIndex(c, n)];
    }

    static String initials(Context c, int n) {
        return DriverKeys.initials(name(c, n), two(c) ? name(c, 3 - n) : null);
    }

    /** Has this driver's seat been saved from the app? Driver 1 = yes until told otherwise
     *  (Position 1 is usually the owner's own saved seat); a new driver 2 = no. */
    static boolean seatSaved(Context c, int n) {
        return prefs(c).getBoolean(KEY_SEAT_SAVED + n, n == 1);
    }

    static void markSeatSaved(Context c, int n) {
        prefs(c).edit().putBoolean(KEY_SEAT_SAVED + n, true).apply();
    }

    static String btAddr(Context c, int n) {
        String s = prefs(c).getString(KEY_BT_ADDR + n, null);
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    static String btName(Context c, int n) {
        String s = prefs(c).getString(KEY_BT_NAME + n, null);
        if (s != null && !s.trim().isEmpty()) return s.trim();
        return btAddr(c, n);
    }

    static void setBt(Context c, int n, String addr, String name) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (addr == null || addr.trim().isEmpty()) {
            e.remove(KEY_BT_ADDR + n).remove(KEY_BT_NAME + n);
        } else {
            String cleanAddr = addr.trim();
            String cleanName = (name == null || name.trim().isEmpty()) ? cleanAddr : name.trim();
            e.putString(KEY_BT_ADDR + n, cleanAddr).putString(KEY_BT_NAME + n, cleanName);
            int other = 3 - n;
            String otherAddr = btAddr(c, other);
            if (otherAddr != null && otherAddr.equalsIgnoreCase(cleanAddr)) {
                e.remove(KEY_BT_ADDR + other).remove(KEY_BT_NAME + other);
            }
        }
        e.apply();
    }

    /** Driver n's regen braking (DriverKeys.REGEN_*), live for the current one, else their copy. */
    static int regen(Context c, int n) {
        Object v = settings(c, n).get(NagService.KEY_REGEN);
        int i = v instanceof Integer ? (Integer) v : DriverKeys.REGEN_LEAVE;
        return i >= 0 && i < DriverKeys.REGEN_WORDS.length ? i : DriverKeys.REGEN_LEAVE;
    }

    /** Set driver n's regen braking. The current driver's takes effect now (in Park) or at the
     *  next Park; the other's is used when they're switched to. */
    static void setRegen(Context c, int n, int v) {
        if (regen(c, n) == v) return;
        if (n == current(c)) NagService.setRegenPick(c, v);
        else c.getSharedPreferences(STORE + n, Context.MODE_PRIVATE).edit().putInt(NagService.KEY_REGEN, v).apply();
    }

    /** A phone is set for at least one driver, so connecting phones can pick the driver. */
    static boolean hasAnyBt(Context c) {
        return two(c) && (btAddr(c, 1) != null || btAddr(c, 2) != null);
    }

    /** The cabin's ambient lights take the current driver's colour. One switch for the car,
     *  off by default. */
    static boolean ambientSync(Context c) {
        return prefs(c).getBoolean(KEY_AMBIENT_SYNC, false);
    }

    static void setAmbientSync(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_AMBIENT_SYNC, on).apply();
    }

    /** Currently connected bonded Bluetooth device MAC addresses (uses hidden isConnected() on API 30). */
    static Set<String> connectedBtAddrs() {
        Set<String> out = new java.util.HashSet<>();
        try {
            android.bluetooth.BluetoothAdapter ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ad == null || !ad.isEnabled()) return out;
            Set<android.bluetooth.BluetoothDevice> bonded = ad.getBondedDevices();
            if (bonded == null) return out;
            java.lang.reflect.Method isConn = android.bluetooth.BluetoothDevice.class.getMethod("isConnected");
            for (android.bluetooth.BluetoothDevice d : bonded) {
                if (Boolean.TRUE.equals(isConn.invoke(d)) && d.getAddress() != null) {
                    out.add(d.getAddress());
                }
            }
        } catch (Throwable t) {
            Log.w(NagService.TAG, "drivers: bt query failed: " + t);
        }
        return out;
    }

    /** Bonded Bluetooth devices for the picker UI: each entry is {name, address, connected}. */
    static List<Object[]> pairedBtDevices() {
        List<Object[]> out = new java.util.ArrayList<>();
        Set<String> conn = connectedBtAddrs();
        try {
            android.bluetooth.BluetoothAdapter ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ad == null) return out;
            Set<android.bluetooth.BluetoothDevice> bonded = ad.getBondedDevices();
            if (bonded == null) return out;
            for (android.bluetooth.BluetoothDevice d : bonded) {
                String addr = d.getAddress();
                if (addr == null || addr.isEmpty()) continue;
                String name = d.getName();
                if (name == null || name.trim().isEmpty()) name = addr;
                out.add(new Object[]{name.trim(), addr, conn.contains(addr)});
            }
            java.util.Collections.sort(out, (a, b) -> {
                boolean ca = (Boolean) a[2], cb = (Boolean) b[2];
                if (ca != cb) return ca ? -1 : 1;
                return ((String) a[0]).compareToIgnoreCase((String) b[0]);
            });
        } catch (Throwable t) {
            Log.w(NagService.TAG, "drivers: bt list failed: " + t);
        }
        return out;
    }

    /** The driver button floats over other apps: on when a second driver is added. */
    static boolean buttonWanted(Context c) {
        return two(c) && prefs(c).getBoolean(KEY_BUTTON, true);
    }

    static void setButton(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_BUTTON, on).apply();
        NagService.send(c, NagService.ACTION_SYNC);
    }

    /** The settings of driver n as they stand: live for the current one, else their copy. */
    static Map<String, ?> settings(Context c, int n) {
        if (n == current(c)) return DriverKeys.pick(prefs(c).getAll());
        return c.getSharedPreferences(STORE + n, Context.MODE_PRIVATE).getAll();
    }

    static List<String> safetyOff(Context c, int n) {
        return DriverKeys.safetyOff(settings(c, n));
    }

    /** Add the second driver, starting from a copy of the current settings except the safety
     *  systems (those stay on until driver 2 confirms them: docs/adr/0002). Names and colours
     *  for both: until now the only driver had none. */
    static synchronized void add(Context c, String name1, int colour1, String name2, int colour2) {
        if (two(c)) return;
        write(c.getSharedPreferences(STORE + 2, Context.MODE_PRIVATE), DriverKeys.forNewDriver(prefs(c).getAll()));
        prefs(c).edit()
                .putString(KEY_NAME + 1, DriverKeys.clean(name1, 1)).putInt(KEY_COLOUR + 1, colour1)
                .putString(KEY_NAME + 2, DriverKeys.clean(name2, 2)).putInt(KEY_COLOUR + 2, colour2)
                .putInt(KEY_CURRENT, 1).putBoolean(KEY_BUTTON, true).putBoolean(KEY_SEAT_SAVED + 2, false)
                .putInt(KEY_COUNT, 2).commit();
        Log.w(NagService.TAG, "drivers: second driver added");
        NagService.send(c, NagService.ACTION_SYNC);
    }

    static void rename(Context c, int n, String name, int colour) {
        prefs(c).edit().putString(KEY_NAME + n, DriverKeys.clean(name, n)).putInt(KEY_COLOUR + n, colour).commit();
        NagService.send(c, NagService.ACTION_SYNC);
    }

    /** Back to one driver: driver 1 stays (switched to first if driver 2 was driving). Trips keep
     *  their tags; they just aren't shown. */
    static synchronized void removeSecond(Context c) {
        if (!two(c)) return;
        if (current(c) == 2) swapTo(c, 1);
        c.getSharedPreferences(STORE + 2, Context.MODE_PRIVATE).edit().clear().commit();
        prefs(c).edit().putInt(KEY_COUNT, 1).putInt(KEY_CURRENT, 1).remove(KEY_NAME + 2).remove(KEY_COLOUR + 2).remove(KEY_SEAT_SAVED + 2)
                .remove(KEY_BT_ADDR + 2).remove(KEY_BT_NAME + 2).commit();
        Log.w(NagService.TAG, "drivers: second driver removed");
        NagService.send(c, NagService.ACTION_SYNC);
    }

    /** Make driver n current: swap the settings. Returns false if nothing changed. The caller
     *  (NagService.switchDriver) puts the new settings into effect. */
    static synchronized boolean swapTo(Context c, int n) {
        if (n < 1 || n > count(c) || n == current(c)) return false;
        int from = current(c);
        SharedPreferences live = prefs(c);
        SharedPreferences out = c.getSharedPreferences(STORE + from, Context.MODE_PRIVATE);
        SharedPreferences in = c.getSharedPreferences(STORE + n, Context.MODE_PRIVATE);
        Map<String, Object> liveMap = new HashMap<>(live.getAll());
        Map<String, Object> outMap = new HashMap<>();
        Map<String, ?> inMap = in.getAll();
        Map<String, Object> before = DriverKeys.pick(liveMap);
        DriverKeys.swap(liveMap, outMap, inMap);
        write(out, outMap);
        SharedPreferences.Editor e = live.edit();
        for (String k : before.keySet()) e.remove(k);
        put(e, DriverKeys.pick(inMap));
        e.putInt(KEY_CURRENT, n).commit();
        Log.w(NagService.TAG, "drivers: switched " + from + " -> " + n);
        return true;
    }

    private static void write(SharedPreferences p, Map<String, ?> m) {
        SharedPreferences.Editor e = p.edit().clear();
        put(e, m);
        e.commit();
    }

    @SuppressWarnings("unchecked")
    private static void put(SharedPreferences.Editor e, Map<String, ?> m) {
        for (Map.Entry<String, ?> en : m.entrySet()) {
            Object v = en.getValue();
            String k = en.getKey();
            if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) e.putInt(k, (Integer) v);
            else if (v instanceof Long) e.putLong(k, (Long) v);
            else if (v instanceof Float) e.putFloat(k, (Float) v);
            else if (v instanceof String) e.putString(k, (String) v);
            else if (v instanceof Set) e.putStringSet(k, (Set<String>) v);
        }
    }
}
