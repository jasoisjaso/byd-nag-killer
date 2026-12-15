package com.chrisfriday.driverprofiles.profiles;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The rules about who is on the roster of Profiles, kept out of the screens that show it: which Profile may be deleted and
 * what goes with it, that a phone belongs to one Profile, what to do with a key the car has just reported, how a new
 * Profile starts, in what order they are listed, and which colour the next one gets. Over {@link ProfileStore}, with the
 * three things that are not pure Java (a Profile's photo, which Profile is the active one, the clock) behind
 * {@link Effects}. Callers (the screens) ask, then draw the answer.
 */
public final class Roster {

    /** What the rules reach for outside the store. The adapter is the app (Photos, Cars); tests record. */
    public interface Effects {
        /** Remove the files of this Profile's photo. */
        void deletePhoto(Profile p);
        /** The id of the Profile the app counts as loaded, or null. */
        String activeId();
        /** Nobody is the loaded Profile any more. */
        void clearActive();
        long now();
    }

    /** Avatar colours: no orange or amber, which read as warnings; muted enough to sit on graphite. */
    public static final int[] SWATCHES = {
            // Apple's twelve system colours as tuned for dark backgrounds (red, orange, yellow, green, mint, teal, cyan, blue, indigo, purple, pink, brown),
            // which were designed to sit on graphite
            0xFFFF453A, 0xFFFF9F0A, 0xFFFFD60A, 0xFF30D158, 0xFF63E6E2, 0xFF40C8E0,
            0xFF64D2FF, 0xFF0A84FF, 0xFF5E5CE6, 0xFFBF5AF2, 0xFFFF375F, 0xFFAC8E68,
            // hues the top row lacks, from the Tailwind palette: deep 700 shades (crimson, burnt orange, forest, ocean, plum) and 500 shades that fall
            // between Apple's (rose, amber, lime, emerald, violet, fuchsia), plus slate
            0xFFB91C1C, 0xFFF43F5E, 0xFFC2410C, 0xFFF59E0B, 0xFF84CC16, 0xFF15803D,
            0xFF10B981, 0xFF1D4ED8, 0xFF8B5CF6, 0xFF7E22CE, 0xFFD946EF, 0xFF64748B};

    private final ProfileStore store;
    private final Effects effects;

    public Roster(ProfileStore store, Effects effects) {
        this.store = store;
        this.effects = effects;
    }

    // ---- new Profiles -------------------------------------------------------------------------------

    /** A name a new Profile may have: not blank. */
    public static boolean nameOk(String name) { return name != null && !name.trim().isEmpty(); }

    /** The tab the editor opens on for a new Profile: the car settings for a blank one (0), the preferences for a copy (2), since a copy already has its settings. */
    public static int firstTab(boolean copied) { return copied ? 2 : 0; }

    /**
     * Make a Profile, blank or as a copy of another, in the colour the driver was shown.
     * @throws IllegalArgumentException for a blank name (the screen asks for one first)
     * @throws IOException when the roster is full or the store cannot write
     */
    public Profile create(String name, Profile copyFrom, int color) throws IOException {
        if (!nameOk(name)) throw new IllegalArgumentException("a Profile needs a name");
        Profile np = store.create(name.trim(), copyFrom);
        np.color = color & 0x00FFFFFF | 0xFF000000;
        store.save(np);
        return np;
    }

    /** The colour a new driver starts with: blue first, yellow and orange last, and one nobody here has if possible. */
    public static int nextColour(List<Profile> existing) {
        int[] order = {7, 8, 3, 9, 5, 10, 4, 0, 6, 11, 1, 2};   // indexes into the vivid row
        Set<Integer> used = new HashSet<>();
        for (Profile q : existing) used.add(nearestSwatch(q.color | 0xFF000000));
        for (int i : order) if (!used.contains(i)) return SWATCHES[i];
        return SWATCHES[order[existing.size() % order.length]];
    }

    /** Which swatch shows as chosen: the exact colour if it is there, otherwise the nearest (older profiles used a smaller palette). */
    public static int nearestSwatch(int color) {
        int best = 0;
        long bestD = Long.MAX_VALUE;
        for (int i = 0; i < SWATCHES.length; i++) {
            long dr = ((color >> 16) & 255) - ((SWATCHES[i] >> 16) & 255), dg = ((color >> 8) & 255) - ((SWATCHES[i] >> 8) & 255), db = (color & 255) - (SWATCHES[i] & 255);
            long d = dr * dr + dg * dg + db * db;
            if (d < bestD) { bestD = d; best = i; }
        }
        return best;
    }

    // ---- deleting and ordering ----------------------------------------------------------------------

    /** The last Profile cannot be deleted. */
    public boolean canDelete() { return store.count() > 1; }

    /** Delete a Profile and its photo; when it was the loaded one, nobody is. */
    public void delete(Profile p) throws IOException {
        if (!canDelete()) throw new IOException("Can't delete the last profile.");
        store.delete(p.id);
        effects.deletePhoto(p);
        if (p.id.equals(effects.activeId())) effects.clearActive();
    }

    /** Move a Profile up (-1) or down (+1) the list; at either end it stays. @return true if it moved */
    public boolean reorder(Profile p, int delta) throws IOException {
        List<String> ids = new ArrayList<>();
        for (Profile x : store.list()) ids.add(x.id);
        int i = ids.indexOf(p.id), j = i + delta;
        if (i < 0 || j < 0 || j >= ids.size()) return false;
        ids.remove(i);
        ids.add(j, p.id);
        store.reorder(ids);
        return true;
    }

    // ---- a Profile's phone ----------------------------------------------------------------------------

    /** The phones other Profiles have, for the "your phone" screen to warn before {@link #assignPhone} moves one: upper-case address to the owner's name. */
    public java.util.Map<String, String> phoneOwners(Profile p) throws IOException {
        java.util.Map<String, String> m = new java.util.HashMap<>();
        for (Profile o : store.list()) if (o.phoneMac != null && !o.id.equals(p.id)) m.put(o.phoneMac.toUpperCase(java.util.Locale.ROOT), o.name);
        return m;
    }

    /**
     * Set or clear the phone a Profile connects. A phone belongs to one Profile, so choosing it takes it from whoever had it.
     * @param mac the phone's Bluetooth address, or null for none
     * @param name what to call it, or null to keep the name the Profile has
     */
    public void assignPhone(Profile p, String mac, String name) throws IOException {
        if (mac != null) {
            Profile other = store.findByPhone(mac);
            if (other != null && !other.id.equals(p.id)) store.change(other.id, o -> { o.phoneMac = null; o.phoneName = ""; });
        }
        Profile saved = store.change(p.id, x -> {
            x.phoneMac = mac;
            if (mac == null) x.phoneName = "";
            else if (name != null) x.phoneName = name;
        });
        if (saved != null) p.takeOn(saved);
    }

    // ---- what the cards say ---------------------------------------------------------------------------

    /** How many of a Profile's settings are ticked, i.e. will be applied when it loads. */
    public static int settingCount(Profile p) {
        int n = 0;
        for (Profile.Entry e : p.settings.values()) if (e.ticked) n++;
        return n;
    }

    /** "3 settings" or "1 setting", in the language in use. */
    public static String settingsPhrase(int n) { return n == 1 ? Lang.t("card.summary.setting.one") : Lang.t("card.summary.setting.many", n); }

    /** The second line of a driver's card: how many settings it applies ("3 settings"). */
    public static String summary(Profile p) { return settingsPhrase(settingCount(p)); }
}
