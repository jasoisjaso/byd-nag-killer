package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class VehicleDef {
    public final String id, name, status, market, driveSide;
    public final List<Integer> autoTypes = new ArrayList<>();
    public final List<int[]> screens = new ArrayList<>();   // width, height, dpi
    public final List<Boolean> screensChecked = new ArrayList<>();
    public final Map<String, String> settings = new LinkedHashMap<>();
    public final Map<String, List<String>> settingGates = new LinkedHashMap<>();
    public final List<String> seatAxes = new ArrayList<>();
    /** Settings this car physically lacks, for the in-app fake car (a setting the file simply does not list may only be "not built yet"). */
    public final List<String> notFitted = new ArrayList<>();
    /** Fields ("setting.key|field") a person validated on a real car of this model: shown to every owner of the model without their own check. */
    public final java.util.Set<String> validated = new java.util.LinkedHashSet<>();
    public final boolean mirrors, sunshade;
    public final Map<String, Integer> gates = new LinkedHashMap<>();
    private final List<String> problems = new ArrayList<>();

    @SuppressWarnings("unchecked")
    private VehicleDef(Map<String, Object> m) {
        id = str(m.get("id"));
        name = str(m.get("name"));
        status = str(m.get("status"));
        Map<String, Object> ident = map(m.get("identity"));
        market = str(ident.get("market"));
        driveSide = str(ident.get("driveSide"));
        for (Object o : list(ident.get("autoType"))) autoTypes.add(((Number) o).intValue());
        for (Object o : list(m.get("screens"))) {
            Map<String, Object> s = map(o);
            screens.add(new int[]{num(s.get("width")), num(s.get("height")), num(s.get("densityDpi"))});
            screensChecked.add(Boolean.TRUE.equals(s.get("checked")));
        }
        for (Map.Entry<String, Object> e : map(m.get("settings")).entrySet()) {
            Map<String, Object> s = map(e.getValue());
            settings.put(e.getKey(), str(s.get("status")));
            List<String> g = new ArrayList<>();
            for (Object x : list(s.get("gates"))) g.add(String.valueOf(x));
            settingGates.put(e.getKey(), g);
        }
        for (Object x : list(m.get("notFitted"))) notFitted.add(String.valueOf(x));
        for (Object x : list(m.get("validated"))) validated.add(String.valueOf(x));
        Map<String, Object> mv = map(m.get("movement"));
        for (Object o : list(mv.get("seat"))) seatAxes.add(String.valueOf(o));
        mirrors = Boolean.TRUE.equals(mv.get("mirrors"));
        sunshade = Boolean.TRUE.equals(mv.get("sunshade"));
        for (Map.Entry<String, Object> e : map(m.get("gates")).entrySet()) {
            if (e.getValue() instanceof Number) gates.put(e.getKey(), ((Number) e.getValue()).intValue());
            else problems.add("gate " + e.getKey() + " is not a whole number");
        }
        if (!(m.get("schema") instanceof Number) || ((Number) m.get("schema")).intValue() != 1) problems.add("schema must be 1");
    }

    /** Parse a definition from JSON text. */
    public static VehicleDef parse(String json) {
        Object o = MiniJson.parse(json);
        if (!(o instanceof Map)) throw new IllegalArgumentException("not a JSON object");
        @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
        return new VehicleDef(m);
    }

    /** The fitment questions this app asks for the settings the car has: the gates their {@code gates} lists name, each once, in file order. */
    public List<String> appGates() {
        List<String> out = new ArrayList<>();
        for (List<String> g : settingGates.values()) for (String id : g) if (!out.contains(id)) out.add(id);
        return out;
    }

    public List<String> extraAnswers() {
        List<String> named = appGates(), out = new ArrayList<>();
        for (String id : gates.keySet()) if (!named.contains(id)) out.add(id);
        return out;
    }

    /** What a fitment question is called: the service, a colon, the getter, and optionally its ints in brackets ("selfstudy:getCreepConfig", "body:hasMessage(156)"). */
    static final String GATE_ID = "[a-z]+:[A-Za-z0-9]+(?:\\([0-9, ]+\\))?";

    /** True when this car has the setting (listed in the file). */
    public boolean has(Setting s) { return settings.containsKey(s.key); }

    /** Does this definition match the model code the car reports? */
    public boolean matches(int autoType) { return autoTypes.contains(autoType); }

    /** The definition for a model code: the one that lists it, else the one called "unknown" (only what was proven on the original car), else null. */
    public static VehicleDef pick(List<VehicleDef> all, int autoType) {
        VehicleDef fallback = null;
        for (VehicleDef d : all) { if (d.matches(autoType)) return d; if (d.id.equals(UNKNOWN)) fallback = d; }
        return fallback;
    }

    public static final String UNKNOWN = "unknown";

    /** The screen entry that matches a display (width and height in either order, density within 8 dpi), or null when the definition does not list it. */
    public int[] screenFor(int w, int h, int dpi) {
        for (int[] s : screens) if (((s[0] == w && s[1] == h) || (s[0] == h && s[1] == w)) && Math.abs(s[2] - dpi) <= 8) return s;
        return null;
    }

    /** Everything wrong with the file; empty when it is good. */
    public List<String> validate() {
        List<String> out = new ArrayList<>(problems);
        if (id.isEmpty()) out.add("id is missing");
        else if (!id.matches("[a-z0-9][a-z0-9-]*")) out.add("id '" + id + "' must be lower-case letters, digits and dashes");
        if (name.isEmpty()) out.add("name is missing");
        if (status.isEmpty()) out.add("status is missing (say what is proven and what is assumed)");
        for (Map.Entry<String, String> e : settings.entrySet()) {
            boolean known = false;
            for (Setting s : Setting.values()) if (s.key.equals(e.getKey())) known = true;
            if (!known) out.add("unknown setting '" + e.getKey() + "'");
            if (!e.getValue().equals("proven") && !e.getValue().equals("seen") && !e.getValue().equals("assumed"))
                out.add("setting " + e.getKey() + ": status must be proven, seen or assumed (is '" + e.getValue() + "')");
            for (String g : settingGates.get(e.getKey())) if (!gates.containsKey(g)) out.add("setting " + e.getKey() + " needs gate '" + g + "' but gates does not have it");
        }
        for (String id : gates.keySet()) if (!id.matches(GATE_ID)) out.add("gate '" + id + "' is not a fitment question (service:getter or service:getter(1, 2))");
        for (String k : notFitted) {
            boolean known = false;
            for (Setting s : Setting.values()) if (s.key.equals(k)) known = true;
            if (!known) out.add("notFitted: unknown setting '" + k + "'");
            if (settings.containsKey(k)) out.add("notFitted: '" + k + "' is also listed in settings");
        }
        for (String a : seatAxes) if (!a.equals("horizontal") && !a.equals("backrest") && !a.equals("height")) out.add("unknown seat axis '" + a + "'");
        if (!seatAxes.isEmpty() && !settings.containsKey(Setting.SEAT_POSITION.key)) out.add("movement.seat is set but the car has no body.seat setting");
        if (mirrors && !settings.containsKey(Setting.MIRROR_POSITION.key)) out.add("movement.mirrors is true but the car has no body.mirrors setting");
        if (sunshade && !settings.containsKey(Setting.SUNSHADE.key)) out.add("movement.sunshade is true but the car has no body.sunshade setting");
        for (int i = 0; i < screens.size(); i++) {
            int[] s = screens.get(i);
            if (s[0] < 320 || s[1] < 240 || s[2] < 80) out.add("screens[" + i + "] has an impossible size or density");
        }
        if (!autoTypes.isEmpty() && market.isEmpty()) out.add("identity.market is missing");
        return out;
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private static int num(Object o) { return o instanceof Number ? ((Number) o).intValue() : 0; }
    @SuppressWarnings("unchecked") private static Map<String, Object> map(Object o) { return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<String, Object>(); }
    @SuppressWarnings("unchecked") private static List<Object> list(Object o) { return o instanceof List ? (List<Object>) o : new ArrayList<Object>(); }
}
