package com.chrisfriday.driverprofiles;

import android.content.Context;

import com.chrisfriday.driverprofiles.profiles.Alerts;
import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.MiniJson;
import com.chrisfriday.driverprofiles.profiles.ProfileLoader;
import com.chrisfriday.driverprofiles.profiles.Setting;
import com.chrisfriday.driverprofiles.profiles.ValidationStore;
import com.chrisfriday.driverprofiles.profiles.ValidationWrite;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Debug-only commands for the validation tool on the Mac (tools/validation/validate-car.py). Each answers with a JSON file,
 * files/validate-out.json, because a broadcast result is too small and too awkward for a list of every setting. They talk to the real backend's
 * UNGATED capabilities, so the owner can try any setting, including ones the vehicle file does not list.
 *   list                                     every setting, its fields, their state, the status and source of their Wire values, and its Fitment gates
 *   read   --es setting K                    the car's raw answer for one setting
 *   write  --es setting K --es field F --es to V    write ONE field straight to the car (the car-side check)
 *   begin  --es setting K --es field F       start the app-side check of one field (ValidationWrite): remembers the whole setting; says "held" and why
 *                                            when the car decides the field itself at the moment
 *   apply  --es setting K --es field F --es to V    make the app write it: that one field through the real loader and the gate (the app-side check)
 *   restore --es setting K --es field F      send the original value back the same way
 *   check  --es setting K --es field F [--es tol N]   is the field back as it was, and what else changed since "begin"
 *   mark   --es setting K --es field F --es status S [--es how exact|sampled] [--es tol N] [--es note T]
 *   gate   --es to on|off                    turn the validated-fields-only gate on or off
 *   gated  --es setting K                    what the APP sees for one setting: supported, its fields, and the keys a read returns (through the gate)
 *   service                                  start the app's background service (the driver-assistance readings come from it) and say whether it runs
 *   status                                   the gate and every mark, whether the background service runs, and the seat and mirror movement switch
 *   clear                                    forget every mark
 */
final class ValidateEvents {
    private ValidateEvents() {}

    static String run(Context c, android.content.Intent i) {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            String cmd = i.getStringExtra("value");
            ValidationStore st = Cars.validation(c);
            if (cmd == null) throw new IllegalArgumentException("no command");
            if (cmd.equals("read") || cmd.equals("begin") || cmd.equals("apply") || cmd.equals("restore") || cmd.equals("check")) fresh(setting(i));
            switch (cmd) {
                case "list": out.put("settings", list(c, st)); break;
                case "status": out.put("gate", Cars.validationGate(c)); out.put("service", ProfileService.running); out.put("movement", true); out.put("marks", st.toMap()); break;
                case "gated": gated(c, setting(i), out); break;
                case "service":
                    if (!ProfileService.running) c.startForegroundService(new android.content.Intent(c, ProfileService.class));   // the same start the boot receiver makes
                    out.put("service", ProfileService.running);
                    break;
                case "gate": Cars.settings(c).setValidationGate(!"off".equals(i.getStringExtra("to"))); out.put("gate", Cars.validationGate(c)); break;
                case "shipped": Cars.shippedOn(c, !"off".equals(i.getStringExtra("to"))); out.put("shipped", !"off".equals(i.getStringExtra("to"))); break;
                case "clear": st.clear(); out.put("cleared", true); break;
                case "mark": mark(i, st, out); break;
                case "read": read(c, setting(i), out); break;
                case "write": write(c, i, out); break;
                case "begin": begin(c, i, out); break;
                case "apply": apply(c, i, out); break;
                case "restore": restore(c, i, out); break;
                case "check": check(i, out); break;
                default: throw new IllegalArgumentException("unknown command " + cmd);
            }
            out.put("ok", true);
        } catch (RuntimeException e) {
            out.put("ok", false);
            out.put("error", String.valueOf(e.getMessage() == null ? e : e.getMessage()));
        }
        try (FileOutputStream f = new FileOutputStream(new File(c.getFilesDir(), "validate-out.json"))) {
            f.write(MiniJson.write(out).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) { }
        return String.valueOf(out.get("ok"));
    }

    /** The driver-assistance and seat-fan readings come from the service's last poll, up to a minute old: have it read the car again first. */
    private static void fresh(Setting s) {
        if (Alerts.is(s) || s == Setting.SEAT_CLIMATE) ProfileService.refreshNow(2_000);
    }

    private static Setting setting(android.content.Intent i) {
        String k = i.getStringExtra("setting");
        for (Setting s : Setting.values()) if (s.key.equals(k)) return s;
        throw new IllegalArgumentException("no such setting '" + k + "'");
    }

    private static RawCapabilities raw(Context c) {
        final CarBackend b = Cars.car(c);
        if (b instanceof RawCapabilities) return (RawCapabilities) b;
        throw new IllegalArgumentException("the app is on the fake car: send --es event backend --es value real first");
    }

    private static List<Object> list(Context c, ValidationStore st) {
        RawCapabilities b = raw(c);
        List<Object> all = new ArrayList<>();
        for (Setting s : Setting.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", s.key);
            m.put("label", s.label());
            m.put("group", s.group.name());
            m.put("movement", s.movement);
            m.put("safety", s.isSafety());
            m.put("tolerance", s.tolerance());
            CarBackend.Capability cap = b.rawCapability(s);
            boolean sup = false;
            try { sup = cap.isSupported(); } catch (RuntimeException ignored) { }
            m.put("backend", sup);
            m.put("offOnly", b.offOnly(s));
            com.chrisfriday.driverprofiles.profiles.SettingFacts facts = b.facts(s);
            List<Object> fs = new ArrayList<>();
            for (Setting.Field f : s.fields) {
                Map<String, Object> fm = new LinkedHashMap<>();
                fm.put("key", f.key);
                fm.put("kind", f.kind.name());
                fm.put("def", f.def);
                if (f.choices != null) fm.put("choices", java.util.Arrays.asList(f.choices));
                if (f.kind == Setting.Field.Kind.RANGE) { fm.put("min", f.min); fm.put("max", f.max); fm.put("shownMin", f.show(f.min)); fm.put("shownMax", f.show(f.max)); }
                ValidationStore.Entry e = st.get(s, f.key);
                fm.put("state", e == null ? "NONE" : e.state.name());
                fm.put("how", e == null ? "" : e.how);
                String followed = com.chrisfriday.driverprofiles.profiles.HudAutoBrightness.follows(s, f.key);
                if (followed != null) fm.put("follows", followed);   // the app's own choice: the tool asks the car nothing about it
                if (ValidationWrite.writeOnly(s, f.key)) fm.put("writeOnly", true);   // nothing to read: the tool goes straight to the app's write
                fm.put("wire", facts.wireStatus(f.key));   // how far the numbers the backend sends for this field are trusted, and where they came from
                fm.put("wireSource", facts.wireSource(f.key));
                fs.add(fm);
            }
            m.put("gates", facts.gateRows());   // the questions the backend asks the car about this setting, with how far each test is trusted
            m.put("fields", fs);
            all.add(m);
        }
        return all;
    }

    private static void gated(Context c, Setting s, Map<String, Object> out) {
        CarBackend.Capability cap = Cars.car(c).capability(s);   // the one the app and the loader use
        out.put("setting", s.key);
        out.put("supported", cap.isSupported());
        java.util.Set<String> f = cap.fields();
        out.put("fields", f == null ? "all" : new ArrayList<>(f));
        try { out.put("keys", cap.isSupported() ? new ArrayList<>(cap.read().keySet()) : new ArrayList<String>()); }
        catch (CarBackend.CarException e) { out.put("readError", e.getMessage()); }
    }

    private static void read(Context c, Setting s, Map<String, Object> out) {
        CarBackend.Capability cap = raw(c).rawCapability(s);
        out.put("setting", s.key);
        boolean sup = cap.isSupported();
        out.put("supported", sup);
        java.util.Set<String> has = cap.fields();
        out.put("fields", has == null ? "all" : new ArrayList<>(has));
        if (!sup) return;
        try { out.put("value", cap.read()); } catch (CarBackend.CarException e) { out.put("readError", e.getMessage()); }
    }

    /** The value as the field wants it: a switch is true/false, a range an integer, a choice one of its words. */
    private static Object parse(Setting.Field f, String to) {
        if (to == null) throw new IllegalArgumentException("no value (--es to)");
        switch (f.kind) {
            case SWITCH: return to.equals("true") || to.equals("on");
            case RANGE: return Integer.parseInt(to);
            default:
                for (String ch : f.choices) if (ch.equals(to)) return ch;
                throw new IllegalArgumentException("'" + to + "' is not one of " + java.util.Arrays.asList(f.choices));
        }
    }

    private static Setting.Field field(Setting s, android.content.Intent i) {
        Setting.Field f = s.field(i.getStringExtra("field"));
        if (f == null) throw new IllegalArgumentException(s.key + " has no field '" + i.getStringExtra("field") + "'");
        return f;
    }

    private static void write(Context c, android.content.Intent i, Map<String, Object> out) {
        Setting s = setting(i);
        Setting.Field f = field(s, i);
        CarBackend.Capability cap = raw(c).rawCapability(s);
        Map<String, Object> one = new LinkedHashMap<>();
        one.put(f.key, parse(f, i.getStringExtra("to")));
        try {
            cap.write(one);
            out.put("wrote", one);
            Thread.sleep(1500);   // the car takes a moment to apply it; some settings are applied by a service
            out.put("back", cap.read());
        } catch (CarBackend.CarException e) { out.put("writeError", e.getMessage()); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    /** The field being tested, from "begin" until the next one. Lost with the app's process: "restore" then says so, and the owner is told what to put back. */
    private static ValidationWrite open;

    private static void begin(Context c, android.content.Intent i, Map<String, Object> out) {
        Setting s = setting(i);
        Setting.Field f = field(s, i);
        open = null;
        try {
            open = ValidationWrite.begin(Cars.loader(c), raw(c).rawCapability(s), Cars.validation(c), s, f.key);
            out.put("held", open.carDecides());
        } catch (CarBackend.CarException e) { throw new IllegalStateException(e.getMessage()); }
    }

    private static ValidationWrite open(android.content.Intent i) {
        Setting s = setting(i);
        Setting.Field f = field(s, i);
        if (open == null || open.setting != s || !open.field.equals(f.key))
            throw new IllegalStateException("no test of " + s.key + "." + f.key + " is open (did the app restart?)");
        return open;
    }

    private static void apply(Context c, android.content.Intent i, Map<String, Object> out) {
        ValidationWrite w = open(i);
        Setting.Field f = field(w.setting, i);
        try {
            ValidationWrite.Sent sent = w.send(parse(f, i.getStringExtra("to")), Cars.now());
            if (sent.held != null) { out.put("held", sent.held); return; }
            out.put("gate", Cars.validationGate(c));
            outcome(c, w.setting, sent.load, out);
        } catch (CarBackend.CarException e) { throw new IllegalStateException(e.getMessage()); }
    }

    private static void restore(Context c, android.content.Intent i, Map<String, Object> out) {
        ValidationWrite w = open(i);
        ProfileLoader.Result r = w.restore(Cars.now());
        out.put("sent", r != null);
        if (r != null) outcome(c, w.setting, r, out);
    }

    /** What the Load that carried a value says of it, and the car's reading afterwards. */
    private static void outcome(Context c, Setting s, ProfileLoader.Result r, Map<String, Object> out) {
        try { Thread.sleep(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        synchronized (Cars.loader(c)) {   // after the wait, so a write that finishes late (Adaptive Brightness) is included
            out.put("applied", r.applied.contains(s));
            out.put("mismatch", r.mismatches.get(s));
            out.put("failure", r.failures.get(s));
        }
        try { out.put("back", Cars.car(c).capability(s).read()); }
        catch (CarBackend.CarException e) { out.put("readError", e.getMessage()); }
    }

    private static void check(android.content.Intent i, Map<String, Object> out) {
        ValidationWrite w = open(i);
        int tol = 0;
        try { String t = i.getStringExtra("tol"); if (t != null) tol = Integer.parseInt(t); } catch (NumberFormatException ignored) { }
        try {
            ValidationWrite.Check now = w.check(tol);
            out.put("back", now.back);
            out.put("was", now.was);
            out.put("is", now.is);
            out.put("changed", now.changed);
        } catch (CarBackend.CarException e) { throw new IllegalStateException(e.getMessage()); }
    }

    private static void mark(android.content.Intent i, ValidationStore st, Map<String, Object> out) {
        Setting s = setting(i);
        Setting.Field f = field(s, i);
        ValidationStore.State state = ValidationStore.State.valueOf(String.valueOf(i.getStringExtra("status")).toUpperCase(java.util.Locale.ROOT));
        int tol = 0;
        try { String t = i.getStringExtra("tol"); if (t != null) tol = Integer.parseInt(t); } catch (NumberFormatException ignored) { }
        st.mark(s, f.key, state, i.getStringExtra("how"), tol, i.getStringExtra("note"), Cars.now());
        out.put("marked", s.key + "|" + f.key + " " + state);
    }
}
