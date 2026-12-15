package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Lang;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * The record of a car probe session, and the comparison of what the car did against what the app ASSUMES (CarEvents, CarReading, SPEC).
 * Pure Java, tested on the Mac (ProbeLogTest). A probe is read-only: it only records readings and the change events the car sends.
 *
 * Steps are things the person does at the car; readings are sampled continuously and a CHANGE is attributed to the step that was current.
 * Every input can also be kept as one line of a journal ({@link #record}), from which a probe the car stopped is built again ({@link #replay}).
 */
final class ProbeLog {
    /** What a finished probe hands back: the report, where it was saved (or why not), and the driving side the car showed. */
    static final class Result {
        final String report, savedTo;
        /** "left" or "right" as the car showed it, or "" when the probe did not see. */
        final String driverSide;

        Result(String report, String savedTo, String driverSide) {
            this.report = report; this.savedTo = savedTo; this.driverSide = driverSide == null ? "" : driverSide;
        }

        /** The probe saw a driving side that differs from the one the app uses now: offer to adopt it. */
        boolean offersSide(boolean appDriverRight) {
            return !driverSide.isEmpty() && ("right".equals(driverSide) != appDriverRight);
        }
    }

    static final class Step {
        final String key;
        Step(String key) { this.key = key; }
        /** What to do at the car, in the language in use. */
        String prompt() { return Lang.t("probe.step." + key); }
    }

    /** What to do at the car. Everything is safe in Park, no driving. */
    static final Step[] STEPS = {
            new Step("baseline"),
            new Step("unlock"),
            new Step("driver_open"),
            new Step("driver_close"),
            new Step("passenger_open"),
            new Step("passenger_close"),
            new Step("lock"),
            new Step("gear"),
            new Step("seat"),
            new Step("recall_empty"),
            new Step("comfort"),
            new Step("sunshade"),
            new Step("light"),
            new Step("mode"),
            new Step("phone_away"),
            new Step("phone_back"),
            // last: switching the car off can make it stop the app (BYD force-stops third-party apps), and by then everything else is recorded
            new Step("power"),
    };

    /** The assumptions this checks: raw values in the car's adapter. {name, expectation}. */
    static final String LOCK = "cabin.getDoorLockStatusAreaLeftFront", GEAR = "cabin.getGear", POWER = "body.getPowerLevel",
            DOOR_LF = "body.getDoorStateLeftFront", DOOR_RF = "body.getDoorStateRightFront", MEMORY = "body.getMainSaveOrRecoverState",
            SPEED = "sensor.getCurrentSpeed", LIGHT = "sensor.getLightIntensity", LUX = "android.TYPE_LIGHT", DAYNIGHT = "cabin.getDayNightMode", HUD_LEVEL = "setting.getHudBrightness";
    /** The readings that carry a position (seat, mirrors, sunshade): the scale verdict reads all of them. */
    static final String[] POSITIONS = {"setting.getSeatHorizationDriver", "setting.getSeatbackrestPostionDriver", "setting.getSeatTurnHeightDriver",
            "body.getDriverSeatHorizontalPosition", "body.getDriverSeatBackrestPosition", "body.getDriverSeatHeightPosition",
            "body.getDriverSeatHeadrestHorizontalPosition", "body.getDriverSeatHeadrestVerticalPosition", "body.getDriverSeatLegholderPosition",
            "body.getDriverSeatSitpointPosition", "body.getRearviewMirrorXLeft", "body.getRearviewMirrorYLeft", "body.getRearviewMirrorXRight",
            "body.getRearviewMirrorYRight", "body.getWindowOpenPercentPanel"};
    /** Readings that can show a seat heating / ventilation change made with the car's own control. */
    static final String[] COMFORT = {"setting.getSeatHeatingStateDriver", "setting.getSeatHeatingStatePassenger", "setting.getSeatHeatingNotL1PState",
            "setting.getSeatVentilatingState", "setting.getDriverSeatVentilating437State", "setting.getDriverSeatHeating437State"};
    static final String SUNSHADE_POS = "body.getSunroofWindowblindPosition";
    /** The most key or seat memory events the report lists one by one; a car that repeats them for ever must not bury the rest. */
    private static final int EVENT_LINES = 200;
    /** Readings that might reveal a special mode (none is known to): any change during the "mode" step is listed. */
    static final String[] MODE_CANDIDATES = {"setting.getCampingBlanceState", "setting.getCampingBlanceAction", "setting.getCampingBlanceSupported",
            "setting.getWashElectricPedal", "setting.getCreepModeState", "setting.getLiftModeState", "cabin.getSportModeState", "cabin.getTransportModeStateHint"};
    /** Event ids the app listens for, and what each should fire on. */
    static final Object[][] WATCHED = {
            {"cabin", new int[]{557856514}, "unlock"}, {"cabin", new int[]{557856514}, "lock"}, {"cabin", new int[]{557857290}, "gear"},
            {"body", new int[]{557862943, 557862944}, "driver_open"}, {"body", new int[]{557862943, 557862944}, "passenger_open"},
            {"body", new int[]{557862927}, "power"}};

    /** "null", or "len 12 shape 00ppxx... crc 1a2b3c4d" (the shape is cut at 48 bytes). */
    static String shapeOf(byte[] b) {
        if (b == null) return "null";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length && i < 48; i++) sb.append(b[i] == 0 ? '0' : b[i] >= 32 && b[i] < 127 ? 'p' : 'x');
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(b);
        return "len " + b.length + " shape " + (b.length == 0 ? "-" : sb) + (b.length > 48 ? "..." : "") + " crc " + Long.toHexString(crc.getValue());
    }

    static final class Change {
        final long t; final int step; final String name, from, to;
        Change(long t, int step, String name, String from, String to) { this.t = t; this.step = step; this.name = name; this.from = from; this.to = to; }
    }

    /** An event with the value its packet carried: a digital key's or a seat memory one. */
    private static final class Heard {
        final long t; final int step, id; final String value;
        Heard(long t, int step, int id, String value) { this.t = t; this.step = step; this.id = id; this.value = value; }
    }

    private final List<Heard> keys = new ArrayList<>(), memory = new ArrayList<>();
    /** When a phone's Bluetooth joined or left, and in which step. No name or address: only that it happened. */
    private final List<Heard> bluetooth = new ArrayList<>();
    private final Map<String, String> last = new LinkedHashMap<>();
    private final List<Change> changes = new ArrayList<>();
    /** step -> "svc:id" -> count */
    private final Map<Integer, Map<String, Integer>> events = new TreeMap<>();
    private final Map<String, String> unavailable = new LinkedHashMap<>();
    private final Map<Integer, Long> stepStart = new TreeMap<>();
    private int step = -1;
    private long t0 = -1;

    // ---- the journal ----------------------------------------------------------------------------

    /** What ends a whole journal line. A value is always written after "=" or as "-", so none can look like it. */
    private static final String LINE_END = ".";
    private Consumer<String> journal;   // null = nothing is kept
    private long lastT, shift;          // the latest time recorded, and what is added to the clock after carrying on
    private final List<String> carried = new ArrayList<>();   // the steps during which the app was stopped and the probe carried on

    /** From now on hand every input to {@code out} as one line ending in a newline; null stops. */
    void record(Consumer<String> out) { journal = out; }

    /** The probe a journal holds. A line cut off when the app was stopped is left out, as is one this version doesn't understand. */
    static ProbeLog replay(String text) {
        ProbeLog p = new ProbeLog();
        for (String line : text.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 4 || !f[f.length - 1].equals(LINE_END)) continue;
            try {
                long t = Long.parseLong(f[1]);
                String a = decode(f[2]), b = f.length > 4 ? decode(f[3]) : null;
                switch (f[0]) {
                    case "S": if (p.idx(a) >= 0) p.startStep(t, p.idx(a)); break;
                    case "U": if (p.idx(a) >= 0) p.unstart(p.idx(a)); break;
                    case "R": p.sample(t, a, b); break;
                    case "E": p.event(t, a, Integer.parseInt(b)); break;
                    case "K": p.key(t, Integer.parseInt(a), b); break;
                    case "M": p.memory(t, Integer.parseInt(a), b); break;
                    case "B": p.bluetooth(t, "1".equals(a)); break;
                    case "G": p.at(t); p.carried.add(a); break;
                    default: break;
                }
            } catch (RuntimeException ignored) { }
        }
        return p;
    }

    /**
     * The app was stopped and this probe, built from its journal, is going on at {@code now}. Later times follow on from the record, also when the
     * clock started again because the screen restarted.
     */
    void carryOn(long now) {
        if (now + shift < lastT) shift = lastT - now;
        String during = step >= 0 ? STEPS[step].key : "-";
        carried.add(during);
        note("G", at(now), during);
    }

    private long at(long t) {
        t += shift;
        if (t > lastT) lastT = t;
        return t;
    }

    private void note(String kind, long t, String... values) {
        if (journal == null) return;
        StringBuilder b = new StringBuilder(kind).append('\t').append(t);
        for (String v : values) b.append('\t').append(encode(v));
        journal.accept(b.append('\t').append(LINE_END).append('\n').toString());
    }

    private static String encode(String v) {
        return v == null ? "-" : "=" + v.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String decode(String s) {
        if (s.equals("-")) return null;
        if (!s.startsWith("=")) throw new IllegalArgumentException("not a value: " + s);
        StringBuilder b = new StringBuilder();
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                c = s.charAt(++i);
                c = c == 't' ? '\t' : c == 'n' ? '\n' : c == 'r' ? '\r' : c;
            }
            b.append(c);
        }
        return b.toString();
    }

    // ---- what is recorded -----------------------------------------------------------------------

    void startStep(long t, int index) {
        t = at(t);
        if (t0 < 0) t0 = t;
        step = index;
        stepStart.put(index, t);
        note("S", t, STEPS[index].key);
    }

    /** The person skipped the step they were on: it is reported NOT TESTED whatever happened meanwhile. */
    void unstart(int index) {
        stepStart.remove(index);
        note("U", lastT, STEPS[index].key);
    }

    int step() { return step; }

    /** The step was started and not skipped. */
    boolean started(int index) { return stepStart.containsKey(index); }

    void sample(long t, String name, String value) {
        t = at(t);
        if (t0 < 0) t0 = t;
        if (value == null) { if (!last.containsKey(name) && unavailable.put(name, "no answer") == null) note("R", t, name, null); return; }
        String prev = last.put(name, value);
        if (value.equals(prev)) return;   // nothing new: nothing to keep either
        note("R", t, name, value);
        if (prev != null) changes.add(new Change(t, step, name, prev, value));
    }

    void event(long t, String svc, int id) {
        note("E", at(t), svc, String.valueOf(id));
        Map<String, Integer> m = events.get(step);
        if (m == null) events.put(step, m = new TreeMap<>());
        String k = svc + ":" + id;
        Integer c = m.get(k);
        m.put(k, c == null ? 1 : c + 1);
    }

    /** A digital key event (KeyEvents): {@code value} is what the packet carried for that property, null when it carries none or can't be read. */
    void key(long t, int propertyId, String value) {
        t = at(t);
        if (t0 < 0) t0 = t;
        keys.add(new Heard(t, step, propertyId, value));
        note("K", t, String.valueOf(propertyId), value);
    }

    /** A seat memory event (MemoryEvents), with the value its packet carried, null when it can't be read. */
    void memory(long t, int propertyId, String value) {
        t = at(t);
        if (t0 < 0) t0 = t;
        memory.add(new Heard(t, step, propertyId, value));
        note("M", t, String.valueOf(propertyId), value);
    }

    /** A phone's Bluetooth joined ({@code connected}) or left, as the app hears it. Only the fact and the time are kept. */
    void bluetooth(long t, boolean connected) {
        t = at(t);
        if (t0 < 0) t0 = t;
        bluetooth.add(new Heard(t, step, connected ? 1 : 0, null));
        note("B", t, connected ? "1" : "0");
    }

    List<Change> changes() { return changes; }

    /** Distinct values the reading took during the step, in order of first appearance, including the value it started the step with. */
    List<String> valuesInStep(String name, int stepIndex) {
        List<String> out = new ArrayList<>();
        for (Change c : changes) if (c.step == stepIndex && c.name.equals(name)) { if (out.isEmpty()) out.add(c.from); out.add(c.to); }
        return out;
    }

    private int idx(String key) { for (int i = 0; i < STEPS.length; i++) if (STEPS[i].key.equals(key)) return i; return -1; }

    private static boolean has(List<String> seq, String from, String to) {
        for (int i = 0; i + 1 < seq.size(); i++) if (seq.get(i).equals(from) && seq.get(i + 1).equals(to)) return true;
        return false;
    }

    private boolean fired(String key, String svc, int id) {
        Map<String, Integer> m = events.get(idx(key));
        return m != null && m.containsKey(svc + ":" + id);
    }

    /** Which front door the driver's is, from the evidence: "left", "right" or null. */
    String driverSide() {
        int s = idx("driver_open");
        boolean l = valuesInStep(DOOR_LF, s).contains("2"), r = valuesInStep(DOOR_RF, s).contains("2");
        return l && !r ? "left" : r && !l ? "right" : null;
    }

    /** Verdicts, one line each: OK / MISMATCH / NO CHANGE / NOT TESTED. These are the assumptions the app is built on. */
    List<String> verdicts(boolean appDriverRight) {
        List<String> v = new ArrayList<>();
        // unlock / lock
        for (String[] t : new String[][]{{"unlock", "2", "1"}, {"lock", "1", "2"}}) {
            int s = idx(t[0]); List<String> seq = valuesInStep(LOCK, s);
            String what = t[0] + ": left-front lock " + LOCK + " should go " + t[1] + " -> " + t[2];
            if (!stepStarted(s)) v.add("NOT TESTED  " + what);
            else if (has(seq, t[1], t[2])) v.add("OK           " + what);
            else if (seq.isEmpty()) v.add("NO CHANGE   " + what + " (stayed " + last.get(LOCK) + ")");
            else v.add("MISMATCH    " + what + " but it went " + join(seq));
        }
        // doors
        int dopen = idx("driver_open"), dclose = idx("driver_close");
        if (!stepStarted(dopen)) v.add("NOT TESTED  driver door");
        else {
            String side = driverSide();
            if (side == null) v.add("NO CHANGE   driver door: neither " + DOOR_LF + " nor " + DOOR_RF + " reached 2 (open); left " + join(valuesInStep(DOOR_LF, dopen)) + ", right " + join(valuesInStep(DOOR_RF, dopen)));
            else {
                v.add("OK           driver door opening reads 2 on the " + side + " front door (closed is 1)");
                boolean appRight = appDriverRight;
                v.add((side.equals("right") == appRight ? "OK           " : "MISMATCH    ") + "driver's door: the app watches the " + (appRight ? "right" : "left") + " front one, the car moved the " + side
                        + (side.equals("right") == appRight ? "" : "  -> set driver_side to " + side));
                String sv = side.equals("left") ? DOOR_LF : DOOR_RF;
                v.add(has(valuesInStep(sv, dclose), "2", "1") ? "OK           closing the driver's door reads 2 -> 1" : "MISMATCH    closing the driver's door: " + sv + " went " + join(valuesInStep(sv, dclose)));
            }
        }
        // gear
        int g = idx("gear"); List<String> gs = valuesInStep(GEAR, g);
        if (!stepStarted(g)) v.add("NOT TESTED  gear");
        else if (gs.isEmpty()) v.add("NO CHANGE   gear: " + GEAR + " stayed " + last.get(GEAR));
        else v.add((gs.contains("4") && gs.contains("2") && gs.contains("3") && gs.get(gs.size() - 1).equals("1") ? "OK           " : "MISMATCH    ")
                + "gear: expected D 4, R 2, N 3, P 1 ending in 1; seen " + join(gs));
        // memory
        movementVerdicts(v);
        phoneVerdicts(v);
        // modes
        int md = idx("mode"); List<String> mc = new ArrayList<>();
        for (String n : MODE_CANDIDATES) { List<String> x = valuesInStep(n, md); if (!x.isEmpty()) mc.add(n + " " + join(x)); }
        v.add(!stepStarted(md) ? "NOT TESTED  special mode" : mc.isEmpty() ? "NO CHANGE   special mode: none of the " + MODE_CANDIDATES.length + " candidate readings moved (no known signal)"
                : "INFO         special mode: these readings moved: " + String.join("; ", mc));
        // power
        int p = idx("power"); List<String> ps = valuesInStep(POWER, p);
        if (!stepStarted(p)) v.add("NOT TESTED  power");
        else if (ps.isEmpty()) v.add("NO CHANGE   power: " + POWER + " stayed " + last.get(POWER));
        else v.add(powerVerdict(ps, p));
        // events
        for (Object[] w : WATCHED) {
            String key = (String) w[2]; int st = idx(key);
            if (!stepStarted(st)) continue;
            boolean f = false; StringBuilder ids = new StringBuilder();
            for (int id : (int[]) w[1]) { f |= fired(key, (String) w[0], id); ids.append(ids.length() == 0 ? "" : " or ").append(id); }
            v.add((f ? "OK           " : "NOT SEEN    ") + "event " + w[0] + " " + ids + " during '" + key + "'" + (f ? "" : " (the app then relies on polling for this)"));
        }
        return v;
    }


    /** What a reading did in a step, for the report: the values it went through, or the one it stayed at. */
    private String during(String name, int stepIndex) {
        List<String> x = valuesInStep(name, stepIndex);
        return x.isEmpty() ? String.valueOf(valueAt(name, stepIndex)) : join(x);
    }

    /** The values a reading took in a step between the one it began with and the one it ended at (a pulse that came and went). */
    private TreeSet<String> passing(String name, int stepIndex) {
        List<String> x = valuesInStep(name, stepIndex);
        TreeSet<String> out = new TreeSet<>();
        if (x.size() > 2) out.addAll(x.subList(1, x.size() - 1));
        return out;
    }

    /** Every event of a step as "service:id", and for a digital key event also its value, so the same property with another number counts. */
    private TreeSet<String> eventsOf(int stepIndex) {
        TreeSet<String> out = new TreeSet<>();
        Map<String, Integer> m = events.get(stepIndex);
        if (m != null) out.addAll(m.keySet());
        for (Heard e : keys) {
            PacketField f = KeyEvents.field(e.id);
            if (e.step == stepIndex && (f == null || f.answers != 'L')) out.add(KeyEvents.describe(e.id, e.value));
        }
        for (Heard e : memory) if (e.step == stepIndex) out.add(MemoryEvents.describe(e.id, e.value));
        return out;
    }

    /** Every value the reading took during the whole session, as numbers (readings that are not numbers are left out). */
    private List<Double> numbersSeen(String name) {
        List<Double> out = new ArrayList<>();
        for (Change c : changes) if (c.name.equals(name)) { addNum(out, c.from); addNum(out, c.to); }
        addNum(out, last.get(name));
        return out;
    }

    private static void addNum(List<Double> out, String s) { try { if (s != null) out.add(Double.valueOf(s)); } catch (NumberFormatException e) { /* not a number */ } }

    /** Names (of the given readings) that moved during the step. */
    private List<String> movedIn(String stepKey, String[] names) {
        List<String> out = new ArrayList<>();
        for (String n : names) { List<String> x = valuesInStep(n, idx(stepKey)); if (!x.isEmpty()) out.add(n + " " + join(x)); }
        return out;
    }

    /** Every event id the car sent on the given service during the step, as "id xN". */
    private String idsIn(String stepKey, String svc) {
        Map<String, Integer> m = events.get(idx(stepKey));
        StringBuilder b = new StringBuilder();
        if (m != null) for (Map.Entry<String, Integer> e : m.entrySet()) if (e.getKey().startsWith(svc + ":")) b.append(b.length() == 0 ? "" : ", ").append(e.getKey().substring(svc.length() + 1)).append('x').append(e.getValue());
        return b.toString();
    }

    /**
     * The movement questions (SPEC 4.4, 9.13): the scale of every position reading, whether recalling an EMPTY slot looks different from
     * recalling a saved one, what the seat comfort callback sends, and the sunshade's readings. All read-only; INFO lines are for us to decide on.
     */
    private void movementVerdicts(List<String> v) {
        // 1. scale: decides whether "Let profiles move the seat, mirrors and sunshade" may ever become the default
        int answered = 0, outside = 0; double max = -1e9, min = 1e9; StringBuilder per = new StringBuilder();
        for (String n : POSITIONS) {
            List<Double> x = numbersSeen(n);
            if (x.isEmpty()) continue;
            answered++; double lo = 1e9, hi = -1e9;
            for (double d : x) { lo = Math.min(lo, d); hi = Math.max(hi, d); if (d < 0 || d > 100) outside++; }
            min = Math.min(min, lo); max = Math.max(max, hi);
            per.append(per.length() == 0 ? "" : "; ").append(n.substring(n.indexOf('.') + 1)).append(' ').append(fmt(lo)).append("..").append(fmt(hi));
        }
        boolean moved = false;
        for (String n : POSITIONS) if (numbersSeen(n).size() > 2) { moved = true; break; }
        if (answered == 0) v.add("NO CHANGE   position scale: none of the seat / mirror / sunshade position readings answered (no movement can be done on this car)");
        else if (outside > 0) v.add("MISMATCH    position scale: a position read outside 0..100 (" + per + "): the app refuses to move that axis; the scale must be understood first");
        else if (max <= 1.0 && moved) v.add("MISMATCH    position scale: every position stayed within 0..1 (" + per + "): the readings look like fractions, not percent; the axis table must change before movement can be used");
        else if (!moved) v.add("INFO         position scale: the readings did not move, so the scale is not known (" + per + "); move the seat end to end with its own switch");
        else v.add("OK           position scale: positions run within 0..100 as the app assumes (" + per + ")");
        // 2. memory recall of a saved slot and of an empty one
        int re = idx("recall_empty");
        if (!stepStarted(re)) v.add("NOT TESTED  recall of an empty slot");
        else {
            List<String> mv = movedIn("recall_empty", POSITIONS);
            List<String> st = valuesInStep(MEMORY, re);
            v.add("INFO         recall of an EMPTY slot: " + MEMORY + " " + (st.isEmpty() ? "stayed " + last.get(MEMORY) : "went " + join(st)) + "; position readings that moved: " + (mv.isEmpty() ? "none" : String.join("; ", mv))
                    + (mv.isEmpty() && st.isEmpty() ? " (looks the same as 'already there': the app cannot tell them apart)" : mv.isEmpty() ? " (the state reading differs from a saved recall: the app could tell an empty slot)" : " (the car moved the seat on an empty slot: unexpected)"));
        }
        // 3. seat comfort callback
        int ce = idx("comfort");
        if (!stepStarted(ce)) v.add("NOT TESTED  seat comfort events");
        else {
            String ids = idsIn("comfort", "setting"); List<String> cm = movedIn("comfort", COMFORT);
            v.add((ids.isEmpty() ? "NOT SEEN    " : "INFO         ") + "seat comfort events: setting callback ids " + (ids.isEmpty() ? "none" : ids) + "; readings that moved: " + (cm.isEmpty() ? "none" : String.join("; ", cm))
                    + (ids.isEmpty() ? " (the app's 'last used' for seat heating then relies on the poll)" : " (match the ids to the readings: the app takes ANY setting event today)"));
        }
        // 4. sunshade
        int se = idx("sunshade");
        if (!stepStarted(se)) v.add("NOT TESTED  sunshade");
        else {
            List<String> pc = valuesInStep("body.getWindowOpenPercentPanel", se), ps = valuesInStep(SUNSHADE_POS, se);
            v.add("INFO         sunshade: body.getWindowOpenPercentPanel went " + join(pc) + "; " + SUNSHADE_POS + " went " + join(ps) + " (1 open / 2 closed assumed from My Car's code)");
        }
        // 5. outside light: does the car give a reading that moves with real light
        lightVerdicts(v);
    }

    /** The light step: the car's level (SDK says 1..5), Android's lux if the head unit has that sensor, the day/night mode, and the HUD level. */
    private void lightVerdicts(List<String> v) {
        int li = idx("light");
        if (!stepStarted(li)) { v.add("NOT TESTED  light sensor"); return; }
        List<String> lv = valuesInStep(LIGHT, li), lx = valuesInStep(LUX, li), dn = valuesInStep(DAYNIGHT, li);
        boolean carAnswered = last.containsKey(LIGHT), luxAnswered = last.containsKey(LUX);
        String extra = "; day/night mode " + (last.containsKey(DAYNIGHT) ? join(dn.isEmpty() ? java.util.Collections.singletonList(last.get(DAYNIGHT)) : dn) : "no answer")
                + "; HUD level " + (last.containsKey(HUD_LEVEL) ? last.get(HUD_LEVEL) : "no answer");
        if (!carAnswered && !luxAnswered) {
            v.add("NO CHANGE   light sensor: neither " + LIGHT + " nor Android's light sensor answered, so automatic HUD brightness can only follow the sun's height" + extra);
            return;
        }
        if (carAnswered) {
            boolean range = true;
            for (String s : lv) { try { double d = Double.parseDouble(s); if (d < 1 || d > 5) range = false; } catch (NumberFormatException e) { range = false; } }
            if (!lv.isEmpty() && !range) v.add("MISMATCH    light sensor: " + LIGHT + " went " + join(lv) + ", outside the 1..5 the SDK names (LIGHT_INTENSITY_LEVEL1..5)" + extra);
            else if (lv.isEmpty()) v.add("NO CHANGE   light sensor: " + LIGHT + " stayed " + last.get(LIGHT) + " while the light changed; it may not be filled in (0 would mean no reading)" + extra);
            else v.add("OK           light sensor: " + LIGHT + " went " + join(lv) + " as the light changed (levels 1..5)" + extra);
        } else {
            v.add("NOT SEEN    light sensor: " + LIGHT + " gave no answer on this car" + extra);
        }
        // no reading is not "no sensor": the log only sees readings, and the report's header names the sensor when there is one
        v.add("INFO         Android light sensor: " + (luxAnswered ? "lux went " + join(lx) : "no reading (the report's \"light\" line says whether this head unit has one)"));
    }

    /**
     * The phone questions (SPEC 9.12): which phone the car has on wireless CarPlay, and whether its list of connected phones follows one leaving.
     * Switching CarPlay to a phone that isn't there drops the phone that is, so the app may only switch on a signal that tracks this.
     */
    private void phoneVerdicts(List<String> v) {
        TreeSet<Integer> listed = new TreeSet<>();
        for (String k : last.keySet()) if (k.startsWith("phone") && k.endsWith("." + ProbePhones.CONNECTED)) listed.add(Integer.valueOf(k.substring(5, k.indexOf('.'))));
        if (listed.isEmpty()) { v.add("NOT SEEN    phone presence: the car listed no phones to this app"); return; }
        if (!last.containsKey(ProbePhones.ACTIVE)) v.add("NOT SEEN    CarPlay: the car did not say which phone is on CarPlay (see 'phone connection' above)");
        else {
            List<String> seen = new ArrayList<>();
            for (Change c : changes) if (c.name.equals(ProbePhones.ACTIVE)) { if (seen.isEmpty()) seen.add(c.from); seen.add(c.to); }
            v.add("INFO         CarPlay: the phone on wireless CarPlay " + (seen.isEmpty() ? "stayed " + last.get(ProbePhones.ACTIVE) : "went " + join(seen)));
        }
        int away = idx("phone_away"), back = idx("phone_back");
        if (!stepStarted(away)) { v.add("NOT TESTED  phone presence"); return; }
        String active = valueAt(ProbePhones.ACTIVE, away - 1);
        int subject = 0;
        for (int n : listed) if (wireless(valueAt("phone" + n + "." + ProbePhones.PROJECTION, away - 1))) { subject = n; break; }
        if (subject == 0) for (int n : listed) if (("phone " + n).equals(active)) subject = n;
        if (subject == 0) { v.add("INFO         phone presence: no phone was on wireless CarPlay when the step began, so nothing can be said; connect one and run the probe again"); return; }
        String phone = "phone " + subject, key = "phone" + subject + ".";
        String list = key + ProbePhones.CONNECTED, projection = key + ProbePhones.PROJECTION;
        boolean listedBefore = "yes".equals(valueAt(list, away - 1));
        boolean dropped = valuesInStep(list, away).contains("no");
        boolean ended = (wireless(valueAt(projection, away - 1)) && !wireless(valueAt(projection, away)))
                || (phone.equals(active) && !phone.equals(valueAt(ProbePhones.ACTIVE, away)));
        if (!listedBefore) v.add("MISMATCH    phone presence: the connected list said no for " + phone + " while it was on CarPlay, so it can't show that a phone is there");
        else if (dropped) v.add("OK           phone presence: the connected list dropped " + phone + " when it left, so the app can check it before switching CarPlay");
        else if (ended) v.add("MISMATCH    phone presence: CarPlay ended but the connected list still said " + phone + " was connected: the app must not switch CarPlay on this list alone");
        else v.add("NO CHANGE   phone presence: " + phone + " never left (still on CarPlay and listed): turn Bluetooth and Wi-Fi off in the phone's own Settings and run the probe again");
        List<String> moved = new ArrayList<>();
        for (String what : new String[]{ProbePhones.STATE, ProbePhones.LINKS, ProbePhones.PROFILES, ProbePhones.PROJECTION}) {
            List<String> x = valuesInStep(key + what, away);
            if (!x.isEmpty()) moved.add(what + " " + join(x));
        }
        v.add("INFO         phone presence: other states of " + phone + " that moved while it was away: " + (moved.isEmpty() ? "none" : String.join("; ", moved)));
        if (!stepStarted(back)) { v.add("NOT TESTED  phone return"); return; }
        boolean returned = wireless(valueAt(projection, back)) || phone.equals(valueAt(ProbePhones.ACTIVE, back));
        v.add((returned ? "OK           phone return: CarPlay came back to " : "INFO         phone return: CarPlay had not come back to ") + phone
                + "; connected list " + join(valuesInStep(list, back)));
    }

    private static boolean wireless(String projection) { return projection != null && projection.contains(ProbePhones.WIRELESS_ON); }

    /** What the reading was when the step ended (or when the last step done before it did). */
    private String valueAt(String name, int stepIndex) {
        String v = null;
        boolean changed = false;
        for (Change c : changes) {
            if (!c.name.equals(name)) continue;
            if (!changed) { v = c.from; changed = true; }
            if (c.step <= stepIndex) v = c.to;
        }
        return changed ? v : last.get(name);
    }

    private static String fmt(double d) { return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.US, "%.2f", d); }

    private boolean stepStarted(int s) { return stepStart.containsKey(s); }

    /**
     * The app counts a reading of 3 as on, 2 as accessory and anything else as off; it learns of a switch-off, which ends the drive, only from
     * the reading going to a value that is neither. A car that rests at 2 when switched off would never end the drive.
     */
    private String powerVerdict(List<String> ps, int step) {
        String off = null;
        int offAt = -1;
        for (int i = 0; i < ps.size(); i++) if (!ps.get(i).equals("2") && !ps.get(i).equals("3")) { off = ps.get(i); offAt = i; break; }
        Map<String, Integer> ev = events.get(step);
        Integer sent = ev == null ? null : ev.get("body:557862927");
        String events = sent == null ? "the car sent no power event, so the app learns of it from its poll" : "the car sent " + sent + " power event" + (sent == 1 ? "" : "s");
        if (off == null) return "MISMATCH    power: " + POWER + " went " + join(ps) + " and never showed an off value. The app counts only a reading that is not 2 or 3 as off (2 is accessory), so a switch-off like this one would never end the drive.";
        boolean back = ps.subList(offAt + 1, ps.size()).contains("3");
        if (!back) return "MISMATCH    power: " + POWER + " went " + join(ps) + ": off (" + off + ") but never back to 3, which the app counts as on, so the next drive would not start.";
        return "OK           power: " + POWER + " went " + join(ps) + ": off (" + off + ") and on (3), as the app assumes (" + events + ").";
    }

    private static String join(List<String> l) { return l.isEmpty() ? "(no change)" : String.join(" -> ", l); }

    /** Every event id that fired in each step, and ids that fired but are not watched: candidates to add. */
    String eventsText() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, Map<String, Integer>> e : events.entrySet()) {
            String name = e.getKey() >= 0 && e.getKey() < STEPS.length ? STEPS[e.getKey()].key : "before start";
            sb.append(String.format(Locale.US, "  %-16s", name));
            for (Map.Entry<String, Integer> x : e.getValue().entrySet()) sb.append(' ').append(x.getKey()).append('x').append(x.getValue());
            sb.append('\n');
        }
        return sb.length() == 0 ? "  (no change events arrived from the car)\n" : sb.toString();
    }

    /** Every digital key event in order, with the step it came in. */
    String keysText() { return heardText(keys, true, "  (no digital key events arrived from the car)\n"); }

    /** The same for the seat memory events. */
    String memoryText() { return heardText(memory, false, "  (no seat memory events arrived from the car)\n"); }

    private String heardText(List<Heard> list, boolean key, String none) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size() && i < EVENT_LINES; i++) {
            Heard e = list.get(i);
            String name = e.step >= 0 && e.step < STEPS.length ? STEPS[e.step].key : "-";
            String what = key ? KeyEvents.describe(e.id, e.value) : MemoryEvents.describe(e.id, e.value);
            sb.append(String.format(Locale.US, "  +%6.1fs  %-16s %s  (%d)%n", (e.t - t0) / 1000.0, name, what, e.id));
        }
        if (list.size() > EVENT_LINES) sb.append("  ... and ").append(list.size() - EVENT_LINES).append(" more\n");
        return sb.length() == 0 ? none : sb.toString();
    }

    String timeline() {
        StringBuilder sb = new StringBuilder();
        for (Change c : changes) {
            String name = c.step >= 0 && c.step < STEPS.length ? STEPS[c.step].key : "-";
            sb.append(String.format(Locale.US, "  +%6.1fs  %-16s %-44s %s -> %s%n", (c.t - t0) / 1000.0, name, c.name, c.from, c.to));
        }
        return sb.length() == 0 ? "  (nothing changed)\n" : sb.toString();
    }

    String unavailableText() {
        if (unavailable.isEmpty()) return "";
        return "No answer from: " + String.join(", ", new TreeSet<>(unavailable.keySet())) + "\n";
    }

    String report(boolean appDriverRight) {
        StringBuilder sb = new StringBuilder();
        if (!carried.isEmpty()) sb.append("CARRIED ON: the app was stopped during ").append(String.join(", ", carried))
                .append(" and the probe carried on from its saved record. Changes and events from that time may be missing, and phone numbers may not match across the break.\n\n");
        sb.append("VERDICTS (what the app assumes vs what this car did)\n");
        for (String s : verdicts(appDriverRight)) sb.append("  ").append(s).append('\n');
        sb.append("\nCHANGE EVENTS THE CAR SENT (service:property id x count), by step\n").append(eventsText());
        sb.append("\nDIGITAL KEY EVENTS, in order\n").append(keysText());
        sb.append("\nSEAT MEMORY EVENTS, in order\n").append(memoryText());
        sb.append("\nTIMELINE OF READING CHANGES\n").append(timeline());
        sb.append('\n').append(unavailableText());
        sb.append("Final readings:\n");
        for (Map.Entry<String, String> e : last.entrySet()) sb.append(String.format(Locale.US, "  %-48s %s%n", e.getKey(), e.getValue()));
        return sb.toString();
    }
}
