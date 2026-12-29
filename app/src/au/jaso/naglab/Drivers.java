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
            KEY_AMBIENT_SYNC = "driver_ambient_sync", KEY_AMBIENT_BEFORE = "driver_ambient_before",
            KEY_HUD_SYNC = "driver_hud_sync", KEY_HUD_HEIGHT = "driver_hud_height_",
            KEY_HUD_BRIGHT = "driver_hud_bright_", KEY_HUD_POWER = "driver_hud_power_",
            KEY_TEMP_SYNC = "driver_temp_sync",
            KEY_TEMP = "driver_temp_", KEY_AMBIENT_BRIGHT = "driver_ambient_bright_",
            KEY_AMBIENT_COLOUR = "driver_ambient_colour_", KEY_AMBIENT_FX = "driver_ambient_fx_";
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

    /** Up to 0.10.25-exp1 each driver had a colour of their own (index into DriverKeys.COLOURS),
     *  and with the cabin light following the driver a switch showed its nearest shade until
     *  a light was kept for them. Drivers are told apart by their initials now; the colour is
     *  only still read for that one thing, on a car that picked one back then. */
    static boolean hadColour(Context c, int n) {
        return prefs(c).contains(KEY_COLOUR + n);
    }

    static int colourIndex(Context c, int n) {
        int i = prefs(c).getInt(KEY_COLOUR + n, n == 2 ? 3 : 0);
        return i >= 0 && i < DriverKeys.COLOURS.length ? i : 0;
    }

    /** The badge behind a driver's initials: the same plain tone for everyone. */
    static int colour(Context c, int n) {
        if (n == 1 && !two(c) && !named(c, 1)) return DriverKeys.UNNAMED;
        return DriverKeys.BADGE;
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

    /** Driver n's regen (NagService.KEY_REGEN, DriverKeys.REGEN_WORDS) or drive mode
     *  (KEY_DRIVE_MODE, DRIVE_WORDS) pick: live for the current driver, else their copy. */
    static int drivePick(Context c, int n, String key) {
        Object v = settings(c, n).get(key);
        int i = v instanceof Integer ? (Integer) v : DriverKeys.LEAVE;
        return i >= 0 && i < DriverKeys.pickCount(key) ? i : DriverKeys.LEAVE;
    }

    /** Save driver n's regen or drive mode pick. True when it changed the current driver's: the
     *  caller then tells the service once (NagService.drivePicksSaved) so it reaches the car now
     *  (in Park) or at the next Park. The other driver's waits until they're switched to. */
    static boolean setDrivePick(Context c, int n, String key, int v) {
        if (drivePick(c, n, key) == v) return false;
        if (n == current(c)) {
            NagService.setDrivePick(c, key, v);
            return true;
        }
        c.getSharedPreferences(STORE + n, Context.MODE_PRIVATE).edit().putInt(key, v).apply();
        return false;
    }

    static boolean phoneAway(Context c, int n) {
        return prefs(c).getBoolean(KEY_PHONE_AWAY + n, false);
    }

    static void setPhoneAway(Context c, int n, boolean away) {
        if (away == phoneAway(c, n)) return;
        if (away) prefs(c).edit().putBoolean(KEY_PHONE_AWAY + n, true).apply();
        else prefs(c).edit().remove(KEY_PHONE_AWAY + n).apply();
    }

    /** The cabin's ambient lights take the current driver's colour. One switch for the car,
     *  off by default. */
    static boolean ambientSync(Context c) {
        return prefs(c).getBoolean(KEY_AMBIENT_SYNC, false);
    }

    static void setAmbientSync(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_AMBIENT_SYNC, on).apply();
    }

    /** The HUD's height and brightness follow the driver (issue #42). One switch for the car,
     *  off by default. */
    static boolean hudSync(Context c) {
        return prefs(c).getBoolean(KEY_HUD_SYNC, false);
    }

    static void setHudSync(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HUD_SYNC, on).apply();
    }

    /** Driver n's HUD {height, brightness} as it was when they last drove, or null. */
    static int[] hud(Context c, int n) {
        int h = prefs(c).getInt(KEY_HUD_HEIGHT + n, 0), b = prefs(c).getInt(KEY_HUD_BRIGHT + n, 0);
        return DriverKeys.hudOk(h, b) ? new int[]{h, b} : null;
    }

    /** Keep driver n's HUD; a reading the car didn't really give is ignored. */
    static void saveHud(Context c, int n, int[] v) {
        if (v == null || !DriverKeys.hudOk(v[0], v[1])) return;
        prefs(c).edit().putInt(KEY_HUD_HEIGHT + n, v[0]).putInt(KEY_HUD_BRIGHT + n, v[1]).apply();
    }

    /** Driver n's HUD power (DriverKeys.HUD_POWER_OFF / HUD_POWER_ON), or 0 when never kept (#100). */
    static int hudPower(Context c, int n) {
        int v = prefs(c).getInt(KEY_HUD_POWER + n, 0);
        return DriverKeys.hudPowerOk(v) ? v : 0;
    }

    /** Keep driver n's HUD power; a reading the car didn't really give is ignored. */
    static void saveHudPower(Context c, int n, int v) {
        if (!DriverKeys.hudPowerOk(v)) return;
        prefs(c).edit().putInt(KEY_HUD_POWER + n, v).apply();
    }

    static final String KEY_PHONE_SYNC = "driver_phone_sync", KEY_PHONE_MAC = "driver_phone_mac_",
            KEY_PHONE_NAME = "driver_phone_name_",
            /** Asked for while it wasn't connected, and it never came (PhoneFollow). */
            KEY_PHONE_AWAY = "driver_phone_away_";

    /** The car's Bluetooth goes to the driver's phone (issue #50): at a switch and once per start,
     *  in Park. One switch for the car, off by default. */
    static boolean phoneSync(Context c) {
        return prefs(c).getBoolean(KEY_PHONE_SYNC, false);
    }

    static void setPhoneSync(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_PHONE_SYNC, on).apply();
    }

    /** Driver n's phone, by its Bluetooth address, or null. Kept on the car only. */
    static String phoneMac(Context c, int n) {
        String s = prefs(c).getString(KEY_PHONE_MAC + n, null);
        return s == null || s.isEmpty() ? null : s;
    }

    static String phoneName(Context c, int n) {
        return prefs(c).getString(KEY_PHONE_NAME + n, "");
    }

    /** mac null = no phone for this driver. */
    static void setPhone(Context c, int n, String mac, String name) {
        SharedPreferences.Editor e = prefs(c).edit();
        e.remove(KEY_PHONE_AWAY + n);
        if (mac == null) e.remove(KEY_PHONE_MAC + n).remove(KEY_PHONE_NAME + n);
        else e.putString(KEY_PHONE_MAC + n, mac).putString(KEY_PHONE_NAME + n, name == null ? "" : name);
        e.apply();
    }

    /** The driver's set temperature follows the driver. One switch for the car, off by default. */
    static boolean tempSync(Context c) {
        return prefs(c).getBoolean(KEY_TEMP_SYNC, false);
    }

    static void setTempSync(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_TEMP_SYNC, on).apply();
    }

    /** Driver n's temperature as it was when they last drove (C), or 0 = not kept. */
    static int temp(Context c, int n) {
        int t = prefs(c).getInt(KEY_TEMP + n, 0);
        return DriverKeys.tempOk(t) ? t : 0;
    }

    static void saveTemp(Context c, int n, int t) {
        if (DriverKeys.tempOk(t)) prefs(c).edit().putInt(KEY_TEMP + n, t).apply();
    }

    /** Driver n's ambient light brightness (1-6) when they last drove, or 0. Goes with the
     *  ambient colour switch. */
    static int ambientBright(Context c, int n) {
        int b = prefs(c).getInt(KEY_AMBIENT_BRIGHT + n, 0);
        return DriverKeys.ambientBrightOk(b) ? b : 0;
    }

    static void saveAmbientBright(Context c, int n, int b) {
        if (DriverKeys.ambientBrightOk(b)) prefs(c).edit().putInt(KEY_AMBIENT_BRIGHT + n, b).apply();
    }

    /** BYD's own light effects as driver n last had them (CabinLight.fx), 0 = not known. */
    static int ambientFx(Context c, int n) {
        int v = prefs(c).getInt(KEY_AMBIENT_FX + n, 0);
        return CabinLight.fxOk(v) ? v : 0;
    }

    static void saveAmbientFx(Context c, int n, int fx) {
        if (CabinLight.fxOk(fx)) prefs(c).edit().putInt(KEY_AMBIENT_FX + n, fx).apply();
    }

    /** Driver n's ambient light colour as the car numbers it (1-127), kept when they last drove
     *  or set on their page (#67), or 0 = not kept (a switch then sends their profile colour's
     *  nearest shade). A reading the car didn't give is never kept. */
    static int ambientColour(Context c, int n) {
        int v = prefs(c).getInt(KEY_AMBIENT_COLOUR + n, 0);
        return DriverPage.colourOk(v) ? v : 0;
    }

    static void saveAmbientColour(Context c, int n, int raw) {
        if (DriverPage.colourOk(raw)) prefs(c).edit().putInt(KEY_AMBIENT_COLOUR + n, raw).apply();
    }

    /** The colour the car had before the lights first followed a driver (raw 1-127), or 0. */
    static int ambientBefore(Context c) {
        return prefs(c).getInt(KEY_AMBIENT_BEFORE, 0);
    }

    static void setAmbientBefore(Context c, int raw) {
        if (raw > 0) prefs(c).edit().putInt(KEY_AMBIENT_BEFORE, raw).apply();
        else prefs(c).edit().remove(KEY_AMBIENT_BEFORE).apply();
    }

    /** At a car start: the Who's driving box instead of the "Driving: name" bar (issue #38). */
    static final String KEY_START_BOX = "driver_start_box";

    static boolean startBox(Context c) {
        return prefs(c).getBoolean(KEY_START_BOX, false);
    }

    /** How long the box at start waits for a tap before it closes by itself (issue #66). */
    static final String KEY_START_BOX_SECS = "driver_start_box_secs";
    static final int[] START_BOX_SECS = {10, 20, 30, 60};

    /** How long the Who's driving box waits at a start, 0 = no box (DriverStart.BOX_SECS). */
    static int boxSecs(Context c) {
        return DriverStart.boxSecs(startBox(c), prefs(c).getInt(KEY_START_BOX_SECS, START_BOX_SECS[0]));
    }

    static void setBoxSecs(Context c, int secs) {
        SharedPreferences.Editor e = prefs(c).edit().putBoolean(KEY_START_BOX, secs > 0);
        if (secs > 0) e.putInt(KEY_START_BOX_SECS, secs);
        e.apply();
    }

    /** Where the driver button floats, since 0.10.25: KEY_BUTTON stays its on/off switch. */
    static final String KEY_BUTTON_WHERE = "driver_button_where";

    /** DriverStart.BUTTON_OFF / _HOME / _ALWAYS. Off with one driver. */
    static int buttonMode(Context c) {
        if (!two(c)) return DriverStart.BUTTON_OFF;
        return DriverStart.button(prefs(c).getBoolean(KEY_BUTTON, true), prefs(c).getInt(KEY_BUTTON_WHERE, Integer.MIN_VALUE));
    }

    static void setButtonMode(Context c, int mode) {
        boolean on = mode != DriverStart.BUTTON_OFF;
        SharedPreferences.Editor e = prefs(c).edit().putBoolean(KEY_BUTTON, on);
        if (on) e.putInt(KEY_BUTTON_WHERE, mode);
        // Discussion #76: a button dragged under the car's bottom bar can't be touched again.
        // Switching it off forgets the saved spot, so on again puts it back beside the quick button.
        else e.remove(DriverOverlay.KEY_X).remove(DriverOverlay.KEY_Y);
        e.apply();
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
     *  systems (those stay on until driver 2 confirms them: docs/adr/0002). Names for both:
     *  until now the only driver had none. */
    static synchronized void add(Context c, String name1, String name2) {
        if (two(c)) return;
        write(c.getSharedPreferences(STORE + 2, Context.MODE_PRIVATE), DriverKeys.forNewDriver(prefs(c).getAll()));
        prefs(c).edit()
                .putString(KEY_NAME + 1, DriverKeys.clean(name1, 1)).putString(KEY_NAME + 2, DriverKeys.clean(name2, 2))
                .putInt(KEY_CURRENT, 1).putBoolean(KEY_BUTTON, true).putBoolean(KEY_SEAT_SAVED + 2, false)
                // From 0.10.25 a new second driver gets the Who's driving box at each start, and
                // the driver button on the home screen only. Cars that already had two drivers
                // keep the box as they had it.
                .putBoolean(KEY_START_BOX, true).putInt(KEY_START_BOX_SECS, DriverStart.NEW_BOX_SECS)
                .putInt(KEY_BUTTON_WHERE, DriverStart.BUTTON_HOME)
                // Driver page (#67): a driver added from now on has their own lights, HUD and
                // temperature. Cars that already had two drivers keep what they had.
                .putBoolean(KEY_AMBIENT_SYNC, true).putBoolean(KEY_HUD_SYNC, true).putBoolean(KEY_TEMP_SYNC, true)
                .putInt(KEY_COUNT, 2).commit();
        Log.w(NagService.TAG, "drivers: second driver added");
        NagService.send(c, NagService.ACTION_SYNC);
    }

    static void rename(Context c, int n, String name) {
        prefs(c).edit().putString(KEY_NAME + n, DriverKeys.clean(name, n)).commit();
        NagService.send(c, NagService.ACTION_SYNC);
    }

    /** Back to one driver: driver 1 stays (switched to first if driver 2 was driving). Trips keep
     *  their tags; they just aren't shown. Driver 2's phone goes with them: whoever is added next
     *  must not get it. */
    static synchronized void removeSecond(Context c) {
        if (!two(c)) return;
        if (current(c) == 2) swapTo(c, 1);
        c.getSharedPreferences(STORE + 2, Context.MODE_PRIVATE).edit().clear().commit();
        prefs(c).edit().putInt(KEY_COUNT, 1).putInt(KEY_CURRENT, 1).remove(KEY_NAME + 2).remove(KEY_COLOUR + 2).remove(KEY_SEAT_SAVED + 2)
                .remove(KEY_PHONE_MAC + 2).remove(KEY_PHONE_NAME + 2).remove(KEY_PHONE_AWAY + 2)
                .remove(KEY_AMBIENT_COLOUR + 2).remove(KEY_AMBIENT_BRIGHT + 2).remove(KEY_AMBIENT_FX + 2).remove(KEY_TEMP + 2)
                .remove(KEY_HUD_HEIGHT + 2).remove(KEY_HUD_BRIGHT + 2).commit();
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
