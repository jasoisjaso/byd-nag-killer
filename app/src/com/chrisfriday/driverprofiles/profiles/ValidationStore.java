package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Which parts of which settings have been checked on THIS car, by the owner (the validation flow, twentieth pass). Per field, because a setting is
 * several values and one of them may be hard to check while the rest work. Nothing is offered to the driver until a field has at least been READ
 * correctly and its changes seen ({@link State#READ_OK}); the write test then runs through the app itself, and only after that is the field
 * {@link State#VALIDATED}. A failed field goes back to hidden. A field that is the app's own choice and no call on the car
 * ({@link HudAutoBrightness#follows}) is not checked by itself: it reads as the field it follows. Stored in the app's own files; not shared, and not part of any vehicle definition.
 * Each mark keeps the car software it was made on. After a car update an older mark still counts (a profile must not stop working overnight), but it is
 * {@link #stale}: Check settings asks about it again.
 * Pure Java (MiniJson) so the Mac tests run it.
 */
public final class ValidationStore {
    /** READ_OK: the app reads it right and sees the car's changes (visible, the app's write is still to be tested). VALIDATED: the app's own write
     *  was seen to change the car. FAILED: something did not match (hidden). NOT_ON_CAR: the car refused or does not have it (hidden). */
    public enum State { READ_OK, VALIDATED, FAILED, NOT_ON_CAR }

    public static final class Entry {
        public State state;
        /** "exact", or "sampled" for values that cannot be told apart exactly (seat angle, colour index): checked at a few points, within {@link #tolerance}. */
        public String how = "exact";
        public int tolerance;
        public String note = "";
        public long at;
        /** The car's software when the mark was made, or "" when the store was not told it. */
        public String software = "";

        public boolean visible() { return state == State.READ_OK || state == State.VALIDATED; }
    }

    private final File file;
    private final String software;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    /** @param file where to keep it, or null to keep it in memory only (tests). */
    public ValidationStore(File file) { this(file, ""); }

    /** @param software what names the car's software now, or "" to leave that out. Marks kept from before this was recorded are taken to be from it. */
    public ValidationStore(File file, String software) {
        this.file = file;
        this.software = software;
        load();
        boolean adopted = false;
        if (!software.isEmpty()) for (Entry e : entries.values()) if (e.software.isEmpty()) { e.software = software; adopted = true; }
        if (adopted) save();
    }

    /** The car's software has changed since this mark was made. */
    public boolean stale(Entry e) { return !software.isEmpty() && !e.software.isEmpty() && !e.software.equals(software); }

    /** How many marks that would otherwise be finished with (passed, read right, not on this car) were made on other car software. */
    public synchronized int staleCount() {
        int n = 0;
        for (Entry e : entries.values()) if (e.state != State.FAILED && stale(e)) n++;
        return n;
    }

    private static String key(Setting s, String field) { return s.key + "|" + field; }

    /** The mark that counts for this field: its own, or for an app's own field the mark of the field it follows. Null when unchecked. */
    public synchronized Entry get(Setting s, String field) {
        String followed = HudAutoBrightness.follows(s, field);
        return entries.get(key(s, followed == null ? field : followed));
    }

    /** True when this part of the setting may be shown and written by the app. */
    public synchronized boolean visible(Setting s, String field) {
        Entry e = get(s, field);
        if (e != null) return e.visible();   // the owner's own check on this car wins: a field that failed here stays hidden
        return shipped.get().contains(key(s, field));
    }

    /** Fields proven on a real car of this model (the vehicle file's "validated" list); empty until the car's model is known. */
    private volatile java.util.function.Supplier<java.util.Set<String>> shipped = java.util.Collections::emptySet;

    public void shipped(java.util.function.Supplier<java.util.Set<String>> fields) { shipped = fields; }

    /** The parts of {@code s} the app may show and write. */
    public synchronized Set<String> visibleFields(Setting s) {
        Set<String> out = new LinkedHashSet<>();
        for (Setting.Field f : s.fields) if (visible(s, f.key)) out.add(f.key);
        return out;
    }

    public synchronized void mark(Setting s, String field, State state, String how, int tolerance, String note, long now) {
        if (s.field(field) == null) throw new IllegalArgumentException(s.key + " has no field '" + field + "'");
        Entry e = new Entry();
        e.state = state;
        e.how = how == null || how.isEmpty() ? "exact" : how;
        e.tolerance = tolerance;
        e.note = note == null ? "" : note;
        e.at = now;
        e.software = software;
        entries.put(key(s, field), e);
        save();
    }

    public synchronized void remove(Setting s, String field) { entries.remove(key(s, field)); save(); }

    public synchronized void clear() { entries.clear(); save(); }

    public synchronized int count(State st) {
        int n = 0;
        for (Entry e : entries.values()) if (e.state == st) n++;
        return n;
    }

    /** For the dump and the Mac tool: "setting|field" to its state, how, tolerance and note. */
    public synchronized Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> e : entries.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("state", e.getValue().state.name());
            m.put("how", e.getValue().how);
            m.put("tolerance", e.getValue().tolerance);
            m.put("note", e.getValue().note);
            m.put("at", e.getValue().at);
            m.put("software", e.getValue().software);
            out.put(e.getKey(), m);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    /** Marks for rows the app no longer has or no longer checks (a setting or field taken out) are not kept: they would be counted as results. */
    static boolean retired(String key) {
        int bar = key.indexOf('|');
        if (bar < 0) return true;
        Setting s = Setting.byKey(key.substring(0, bar));
        return s == null || s.field(key.substring(bar + 1)) == null;
    }

    private void load() {
        boolean dropped = false;
        if (file == null || !file.exists()) return;
        try {
            Map<String, Object> root = MiniJson.parseObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            Object fields = root.get("fields");
            if (!(fields instanceof Map)) return;
            for (Map.Entry<String, Object> e : ((Map<String, Object>) fields).entrySet()) {
                if (!(e.getValue() instanceof Map)) continue;
                Map<String, Object> m = (Map<String, Object>) e.getValue();
                Entry en = new Entry();
                try { en.state = State.valueOf(String.valueOf(m.get("state"))); } catch (IllegalArgumentException bad) { continue; }
                en.how = m.get("how") == null ? "exact" : String.valueOf(m.get("how"));
                en.tolerance = m.get("tolerance") instanceof Number ? ((Number) m.get("tolerance")).intValue() : 0;
                en.note = m.get("note") == null ? "" : String.valueOf(m.get("note"));
                en.at = m.get("at") instanceof Number ? ((Number) m.get("at")).longValue() : 0;
                en.software = m.get("software") == null ? "" : String.valueOf(m.get("software"));
                if (retired(e.getKey())) { dropped = true; continue; }
                entries.put(e.getKey(), en);
            }
            if (dropped) save();
        } catch (IOException | RuntimeException ignored) { }   // an unreadable file means nothing is validated: everything stays hidden
    }

    private void save() {
        if (file == null) return;
        try {
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("schema", 1);
            root.put("fields", toMap());
            File tmp = new File(file.getPath() + ".tmp");
            Files.write(tmp.toPath(), MiniJson.write(root).getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) { }
    }
}
