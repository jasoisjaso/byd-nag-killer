package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * One JSON file per profile plus index.json (order, last used, recently used), all under one directory
 * (spec 4.3). Every write goes to a temp file then renames, so a power cut can't leave half a file.
 *
 * Outside this package a Profile is written with {@link #change}, never by saving a copy read earlier: a screen, a prompt or an upload holds its copy
 * for a while, and saving all of it would undo whatever else was saved in between.
 */
public final class ProfileStore {
    public static final int MAX_PROFILES = 8;
    public static final int INDEX_SCHEMA = 1;
    /** Why no more profiles can be added, in the language in use. */
    public static String capReason() { return Lang.t("profiles.limit", MAX_PROFILES); }

    private final File dir;
    private final List<String> order = new ArrayList<>();
    /** Drivers that have been loaded, the latest first. */
    private final List<String> recent = new ArrayList<>();
    private String lastUsed;
    private boolean migrated;

    public ProfileStore(File dir) throws IOException {
        this.dir = dir;
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("can't create " + dir);
        loadIndex();
    }

    private File indexFile() { return new File(dir, "index.json"); }
    private File profileFile(String id) { return new File(dir, "profile-" + id + ".json"); }

    private void loadIndex() throws IOException {
        File f = indexFile();
        order.clear();
        recent.clear();
        if (!f.exists()) return;
        Map<String, Object> m = MiniJson.parseObject(read(f));
        int schema = m.get("schema") instanceof Number ? ((Number) m.get("schema")).intValue() : 0;
        if (schema > INDEX_SCHEMA) throw new IOException("index schema " + schema + " is newer than this app");
        Object o = m.get("order");
        if (o instanceof List) for (Object id : (List<?>) o) {
            // an index entry whose file is gone is dropped, not fatal
            if (id instanceof String && profileFile((String) id).exists()) order.add((String) id);
        }
        lastUsed = (String) m.get("lastUsed");
        migrated = Boolean.TRUE.equals(m.get("migrated"));
        if (lastUsed != null && !order.contains(lastUsed)) lastUsed = null;
        Object r = m.get("recent");
        if (r instanceof List) for (Object id : (List<?>) r) {
            if (id instanceof String && order.contains(id) && !recent.contains(id)) recent.add((String) id);
        }
        else if (lastUsed != null) recent.add(lastUsed);   // saved before the list was kept
    }

    private void saveIndex() throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema", INDEX_SCHEMA);
        m.put("order", new ArrayList<Object>(order));
        m.put("lastUsed", lastUsed);
        m.put("recent", new ArrayList<Object>(recent));
        m.put("migrated", migrated);
        write(indexFile(), MiniJson.write(m));
    }

    public synchronized List<Profile> list() throws IOException {
        List<Profile> out = new ArrayList<>();
        for (String id : order) out.add(get(id));
        return out;
    }

    public synchronized int count() { return order.size(); }

    public synchronized boolean canAdd() { return order.size() < MAX_PROFILES; }

    public synchronized Profile get(String id) throws IOException {
        File f = profileFile(id);
        if (!f.exists()) return null;
        return Profile.fromMap(MiniJson.parseObject(read(f)));
    }

    /**
     * Change one Profile: the saved copy is read, {@code what} is applied to it and it is saved, with no other writer in between. {@code what} runs
     * while the store is held, so it only sets values: whatever has to be asked of the car or the driver is asked first. One that throws saves nothing.
     * @return the Profile as now saved, or null when there is no such driver any more (nothing is saved, and the driver does not come back)
     */
    public synchronized Profile change(String id, Consumer<Profile> what) throws IOException {
        Profile p = get(id);
        if (p == null) return null;
        what.accept(p);
        save(p);
        return p;
    }

    /** Write the whole of a Profile: for this package, where a new one is made or one read under the same lock is written back. */
    synchronized void save(Profile p) throws IOException {
        write(profileFile(p.id), MiniJson.write(p.toMap()));
        if (!order.contains(p.id)) {
            if (order.size() >= MAX_PROFILES) {
                profileFile(p.id).delete();
                throw new IOException(capReason());
            }
            order.add(p.id);
            saveIndex();
        }
    }

    /** New profile, blank or copied from {@code copyFrom} (car settings and preferences, not keys or photo). */
    public synchronized Profile create(String name, Profile copyFrom) throws IOException {
        if (!canAdd()) throw new IOException(capReason());
        String id = UUID.randomUUID().toString().substring(0, 8);
        Profile p = copyFrom == null ? blank(id, name) : copyFrom.copyOf(id, name);
        save(p);
        if (lastUsed == null) { lastUsed = id; saveIndex(); }
        return p;
    }

    private static Profile blank(String id, String name) {
        Profile p = new Profile();
        p.id = id;
        p.name = name;
        return p;
    }

    /** Delete a profile; the last one can't be deleted. */
    public synchronized void delete(String id) throws IOException {
        if (!order.contains(id)) return;
        if (order.size() <= 1) throw new IOException("Can't delete the last profile.");
        order.remove(id);
        recent.remove(id);
        profileFile(id).delete();
        if (id.equals(lastUsed)) lastUsed = order.isEmpty() ? null : order.get(0);
        saveIndex();
    }

    public synchronized void reorder(List<String> newOrder) throws IOException {
        if (newOrder.size() != order.size() || !order.containsAll(newOrder)) {
            throw new IllegalArgumentException("order must contain exactly the existing profile ids");
        }
        order.clear();
        order.addAll(newOrder);
        saveIndex();
    }

    public synchronized String lastUsedId() { return lastUsed; }

    public synchronized void setLastUsed(String id) throws IOException {
        if (!order.contains(id)) throw new IllegalArgumentException("no such profile " + id);
        lastUsed = id;
        recent.remove(id);
        recent.add(0, id);
        saveIndex();
    }

    /** Up to {@code n} drivers, the latest loaded first; when fewer than that have been loaded, the rest follow in the drivers' own order. */
    public synchronized List<Profile> recentlyUsed(int n) throws IOException {
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>(recent);
        ids.addAll(order);
        List<Profile> out = new ArrayList<>();
        for (String id : ids) {
            if (out.size() >= n) break;
            out.add(get(id));
        }
        return out;
    }

    /** What has been used, to put back with {@link #restoreUsed}. */
    synchronized List<String> recentIds() { return new ArrayList<>(recent); }

    /** Put "last used" and the recently used list back as they were (Undo). Drivers deleted since are left out. */
    synchronized void restoreUsed(String last, List<String> used) throws IOException {
        if (last != null && order.contains(last)) lastUsed = last;
        recent.clear();
        for (String id : used) if (order.contains(id)) recent.add(id);
        saveIndex();
    }

    // ---- phones ---------------------------------------------------------------------------------

    /** The profile whose "your phone" is this Bluetooth address, or null. */
    public synchronized Profile findByPhone(String mac) throws IOException {
        if (mac == null) return null;
        for (Profile p : list()) if (mac.equalsIgnoreCase(p.phoneMac)) return p;
        return null;
    }

    // ---- migration ----------------------------------------------------------------------------

    public synchronized boolean hasMigrated() { return migrated; }

    /**
     * First launch after upgrade: turn the old single-user settings into a profile called
     * "Default" (spec 4.3). It ticks only what the old app managed, so loading it changes nothing
     * the old app wasn't already doing. Safe to call every launch; does nothing after the first.
     * @return the Default profile if this call created it, else null
     */
    public synchronized Profile migrateLegacy(LegacySettings legacy) throws IOException {
        if (migrated || !order.isEmpty()) { 
            if (!migrated) { migrated = true; saveIndex(); }
            return null;
        }
        Profile p = create(Lang.t("profile.default"), null);
        p.photo = null;
        // ADAS: tick only the alerts the old app was keeping off; value off. Systems it left alone stay unticked.
        for (Setting a : Alerts.ALL) {
            if (!legacy.killed(a)) continue;
            Profile.Entry e = p.entry(a.key);
            e.ticked = true;
            if (a == Setting.ADAS_LANE) e.config.put("mode", "off"); else e.config.put("on", Boolean.FALSE);
        }
        // seat fans: old app only acted when either seat was set above Off
        if (legacy.seatFan(true) != 0 || legacy.seatFan(false) != 0) {
            Profile.Entry e = p.entry(Setting.SEAT_CLIMATE.key);
            e.ticked = true;
            e.config.put("driverVent", fanName(legacy.seatFan(true)));
            e.config.put("passengerVent", fanName(legacy.seatFan(false)));
        }
        save(p);
        lastUsed = p.id;
        migrated = true;
        saveIndex();
        return p;
    }

    private static String fanName(int level) { return level == 2 ? "high" : level == 1 ? "low" : "off"; }

    /** What the old single-user app had saved; the Android side fills this from SharedPreferences. */
    public interface LegacySettings {
        /** Was this Alert kept off? */
        boolean killed(Setting alert);
        /** Seat fan level: 0 off, 1 low, 2 high. */
        int seatFan(boolean driver);
    }

    // ---- file helpers -------------------------------------------------------------------------

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static void write(File f, String s) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        Files.write(tmp.toPath(), s.getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
