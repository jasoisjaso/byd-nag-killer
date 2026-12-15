package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;

public final class SpokenAlerts {
    private SpokenAlerts() {}

    private static final Map<String, String> KEYS = new LinkedHashMap<>();
    static {
        KEYS.put("safetyBroadcast", "byd_report_toggle");
        KEYS.put("powerFail", "byd_start_toggle");
        KEYS.put("parkingBrake", "byd_park_toggle");
        KEYS.put("doorUnlocked", "byd_door_toggle");
        KEYS.put("seatbelt", "byd_seatbelt_toggle");
        KEYS.put("leaveNotInP", "byd_leave_toggle");
        KEYS.put("keyBattery", "byd_key_power_toggle");
        KEYS.put("nightLight", "byd_night_run_toggle");
        KEYS.put("noKey", "byd_uncheck_key_toggle");
        KEYS.put("driverMonitor", "dms_waring_tips");
    }

    /** The system setting behind a field. */
    public static String key(String field) { return KEYS.get(field); }

    /** The value on the car, every field {@code get} (setting name to number, -1 for none) gives an answer the codec knows. Empty when the car has none of it. */
    public static Map<String, Object> read(ToIntFunction<String> get) {
        Map<String, Object> out = new LinkedHashMap<>();
        // the master switch is the sign this car has the page at all: without it nothing is offered, whatever the others default to
        if (Wire.codec(Setting.SPOKEN_ALERTS, "safetyBroadcast").decode(get.applyAsInt(KEYS.get("safetyBroadcast"))) == null) return out;
        for (Map.Entry<String, String> e : KEYS.entrySet()) {
            Object v = Wire.codec(Setting.SPOKEN_ALERTS, e.getKey()).decode(get.applyAsInt(e.getValue()));
            if (v != null) out.put(e.getKey(), v);
        }
        return out;
    }

    /** One shell line that writes every field the value holds, or null when it holds none. */
    public static String command(Map<String, Object> value) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : KEYS.entrySet()) {
            Integer n = value.containsKey(e.getKey()) ? Wire.codec(Setting.SPOKEN_ALERTS, e.getKey()).encode(value.get(e.getKey())) : null;
            if (n != null) b.append(b.length() == 0 ? "" : "; ").append("settings put system ").append(e.getValue()).append(' ').append(n);
        }
        return b.length() == 0 ? null : b.toString();
    }
}
