package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One driver profile (spec 4.3 / 5). Plain data; ProfileStore does the file work. */
public final class Profile {
    public static final int SCHEMA = 1;

    /**
     * App-own per-profile settings (spec 9a). Same tick-box model as car settings. (Keeping alerts off and
     * re-applying them at every start are not separate switches: a ticked driver-assistance setting is
     * applied when the profile loads and kept applied at every start while that driver is loaded.)
     */


    /** One ticked/unticked setting. Unticked = the profile leaves that setting alone. */
    public static final class Entry {
        public boolean ticked;
        /** True: apply whatever was last used (climate, seat climate, wheel heat; spec 9.6). */
        public boolean lastUsed;
        public Map<String, Object> config = new LinkedHashMap<>();

        public Entry() {}
        public Entry(boolean ticked, Map<String, Object> config) {
            this.ticked = ticked;
            if (config != null) this.config = new LinkedHashMap<>(config);
        }

        /** Hold what {@code fresh} holds, staying the same object. */
        public void takeOn(Entry fresh) {
            ticked = fresh.ticked;
            lastUsed = fresh.lastUsed;
            config = fresh.config;
        }

        Entry copy() {
            Entry e = new Entry(ticked, config);
            e.lastUsed = lastUsed;
            return e;
        }
    }

    public int schema = SCHEMA;
    public String id;
    public String name;
    /** Built-in avatar id, used when there is no photo. */
    public String avatar = "";
    public int color = 0x4C8DF6;
    /** Photo file name inside the app's photo folder, or null. */
    public String photo;
    /** Where the photo was cut from its original (CropMath): the centre across and down (0 to 1) and the zoom (1 = the largest square). */
    public float photoCx = 0.5f, photoCy = 0.5f, photoZoom = 1f;
    public boolean autoLoad = true;
    /** After parking, offer to save any settings the driver changed during the drive (spec 7.2). */
    public boolean offerSaveChanges = true;
    /**
     * "Your phone" (spec 9.12): the Bluetooth address of the phone the car is asked to prefer and connect when this profile
     * loads. It does not move CarPlay, which goes back to the phone it used last. Null = not set. Not copied.
     */
    public String phoneMac;
    public String phoneName = "";
    /** Ask the car to connect {@link #phoneMac} when the profile loads. */
    public boolean phoneConnect = true;
    /** Also ask the car to drop any other phone that's connected. Off by default: it ends that phone's calls/audio too. */
    public boolean phoneDropOthers = false;
    /** Move CarPlay to {@link #phoneMac} when the profile loads. Only has an effect once Check settings has shown that works on this car. */
    public boolean phoneCarPlay = true;
    /** Car settings and 9a app settings by key; absent = unticked. */
    public final Map<String, Entry> settings = new LinkedHashMap<>();

    public Entry entry(String key) {
        Entry e = settings.get(key);
        if (e == null) { e = new Entry(); settings.put(key, e); }
        return e;
    }

    /**
     * Take on a freshly read copy of this Profile, for a screen that keeps one open: this object, and the {@link Entry} and {@link Key} objects it
     * already has, stay the same ones, so whoever holds one (a dialog still open over the editor) changes what will be saved. A setting the fresh copy
     * lacks is left alone (unticked, no values); a key it lacks goes.
     * @throws IllegalArgumentException for another driver's Profile
     */
    public void takeOn(Profile fresh) {
        if (!id.equals(fresh.id)) throw new IllegalArgumentException("that is " + fresh.id + ", this is " + id);
        schema = fresh.schema;
        name = fresh.name;
        avatar = fresh.avatar;
        color = fresh.color;
        takePhotoOf(fresh);
        autoLoad = fresh.autoLoad;
        offerSaveChanges = fresh.offerSaveChanges;
        phoneMac = fresh.phoneMac;
        phoneName = fresh.phoneName;
        phoneConnect = fresh.phoneConnect;
        phoneDropOthers = fresh.phoneDropOthers;
        phoneCarPlay = fresh.phoneCarPlay;
        for (Map.Entry<String, Entry> s : settings.entrySet()) if (!fresh.settings.containsKey(s.getKey())) s.getValue().takeOn(new Entry());
        for (Map.Entry<String, Entry> s : fresh.settings.entrySet()) {
            Entry mine = settings.get(s.getKey());
            if (mine == null) settings.put(s.getKey(), s.getValue()); else mine.takeOn(s.getValue());
        }
    }

    /** Take the photo another copy has, and how it is framed, and nothing else. */
    public void takePhotoOf(Profile framed) {
        photo = framed.photo;
        photoCx = framed.photoCx; photoCy = framed.photoCy; photoZoom = framed.photoZoom;
    }

    public boolean ticked(String key) {
        Entry e = settings.get(key);
        return e != null && e.ticked;
    }

    public Profile copyOf(String newId, String newName) {
        Profile p = new Profile();
        p.id = newId;
        p.name = newName;
        p.color = color;
        p.avatar = avatar;
        p.autoLoad = autoLoad;
        p.offerSaveChanges = offerSaveChanges;
        // car settings and preferences are copied; photo and phone are not
        for (Map.Entry<String, Entry> e : settings.entrySet()) p.settings.put(e.getKey(), e.getValue().copy());
        return p;
    }

    public String initials() {
        String[] parts = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String s : parts) {
            if (!s.isEmpty() && sb.length() < 2) sb.appendCodePoint(Character.toUpperCase(s.codePointAt(0)));
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }

    // ---- JSON ---------------------------------------------------------------------------------

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema", SCHEMA);
        m.put("id", id);
        m.put("name", name);
        m.put("avatar", avatar);
        m.put("color", color);
        m.put("photo", photo);
        if (photo != null) { m.put("photoCx", (double) photoCx); m.put("photoCy", (double) photoCy); m.put("photoZoom", (double) photoZoom); }
        m.put("autoLoad", autoLoad);
        m.put("offerSaveChanges", offerSaveChanges);
        m.put("phoneMac", phoneMac);
        m.put("phoneName", phoneName);
        m.put("phoneConnect", phoneConnect);
        m.put("phoneDropOthers", phoneDropOthers);
        m.put("phoneCarPlay", phoneCarPlay);
        Map<String, Object> ss = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> e : settings.entrySet()) {
            Map<String, Object> em = new LinkedHashMap<>();
            em.put("ticked", e.getValue().ticked);
            em.put("lastUsed", e.getValue().lastUsed);
            em.put("config", new LinkedHashMap<>(e.getValue().config));
            ss.put(e.getKey(), em);
        }
        m.put("settings", ss);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static Profile fromMap(Map<String, Object> m) {
        int schema = num(m.get("schema"), 0);
        if (schema > SCHEMA) throw new IllegalArgumentException("profile schema " + schema + " is newer than this app");
        // schema 0/1: current layout. Future versions migrate here, one step at a time.
        Profile p = new Profile();
        p.id = (String) m.get("id");
        p.name = (String) m.get("name");
        if (p.id == null || p.name == null) throw new IllegalArgumentException("profile has no id or name");
        p.avatar = str(m.get("avatar"), "");
        p.color = num(m.get("color"), p.color);
        p.photo = (String) m.get("photo");
        p.photoCx = CropMath.unit(dbl(m.get("photoCx"), 0.5f)); p.photoCy = CropMath.unit(dbl(m.get("photoCy"), 0.5f)); p.photoZoom = CropMath.zoom(dbl(m.get("photoZoom"), 1f));
        p.autoLoad = bool(m.get("autoLoad"), true);
        p.offerSaveChanges = bool(m.get("offerSaveChanges"), bool(m.get("seatChangeDetection"), true));   // older files used the seat-only name
        p.phoneMac = (String) m.get("phoneMac");
        p.phoneName = str(m.get("phoneName"), "");
        p.phoneConnect = bool(m.get("phoneConnect"), true);
        p.phoneDropOthers = bool(m.get("phoneDropOthers"), false);
        p.phoneCarPlay = bool(m.get("phoneCarPlay"), true);
        Object ss = m.get("settings");
        if (ss instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) ss).entrySet()) {
            Map<String, Object> em = (Map<String, Object>) e.getValue();
            Entry en = new Entry();
            en.ticked = bool(em.get("ticked"), false);
            en.lastUsed = bool(em.get("lastUsed"), false);
            Object c = em.get("config");
            if (c instanceof Map) en.config = new LinkedHashMap<>((Map<String, Object>) c);
            Setting known = Setting.byKey(e.getKey());
            if (known != null) known.migrate(en.config);
            p.settings.put(e.getKey(), en);
        }
        return p;
    }

    private static int num(Object o, int d) { return o instanceof Number ? ((Number) o).intValue() : d; }
    private static float dbl(Object o, float d) { return o instanceof Number ? ((Number) o).floatValue() : d; }
    private static boolean bool(Object o, boolean d) { return o instanceof Boolean ? (Boolean) o : d; }
    private static String str(Object o, String d) { return o instanceof String ? (String) o : d; }
}
