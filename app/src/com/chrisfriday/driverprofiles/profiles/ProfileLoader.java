package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads a profile onto the car (spec 7.1) under the safety rules (4.4) and special-mode rules (7.4).
 * Pure Java; time is passed in so tests don't sleep.
 */
public final class ProfileLoader implements LateReport {

    /** Non-movement settings go first, in this order (spec 7.1), then seat and mirror movement. The sunshade applies at once, in any gear (spec 4.4). */
    /** How long a value that reads back wrong is given to arrive: this many looks, this far apart. */
    private static final int LATE_LOOKS = 15, LATE_LOOK_MS = 100;

    static final List<Setting> LOAD_ORDER = Arrays.asList(
            Setting.DRIVE_MODE, Setting.CREEP, Setting.REGEN, Setting.STEERING_FEEL, Setting.BRAKE_FEEL, Setting.CRUISE_ASSIST,
            // sign recognition before the chime and speed control, which BYD's page only offers while it is on
            Setting.ADAS_DMS, Setting.ADAS_FATIGUE, Setting.ADAS_DISTRACTION, Setting.ADAS_LANE, Setting.LANE_ALERT, Setting.SIGN_RECOGNITION, Setting.ADAS_CHIME, Setting.SPEED_CONTROL, Setting.ADAS_SPEED_WARN,
            Setting.ADAS_CPD, Setting.ADAS_AEB, Setting.ADAS_FCTB, Setting.ADAS_ELKA, Setting.ADAS_BSD, Setting.ADAS_DOW,
            Setting.ADAS_RCW, Setting.ADAS_FCW, Setting.ADAS_FCTA, Setting.ADAS_RCTA, Setting.ADAS_RCTB,
            Setting.HUD, Setting.SCREEN_BRIGHTNESS, Setting.AMBIENT, Setting.CLIMATE, Setting.SEAT_CLIMATE, Setting.WHEEL_HEAT,
            Setting.MEDIA_VOLUME, Setting.NAV_VOLUME, Setting.EQUALIZER, Setting.SOUND_EFFECT, Setting.PROMPT_SOUND, Setting.KEY_SOUND, Setting.SPOKEN_ALERTS,
            Setting.CLUSTER_THEME, Setting.CLUSTER_CENTRE,
            Setting.AUTO_WIPER, Setting.MIRROR_FOLD, Setting.LOCK_BEHAVIOUR, Setting.WELCOME, Setting.EASY_ENTRY, Setting.HEADLIGHT_HEIGHT, Setting.ADAPTIVE_LIGHT,
            Setting.WINDOW_SHORTCUTS, Setting.HOME_LIGHTS, Setting.COMFORT_PARKING, Setting.AC_EXTRAS, Setting.RANGE_DISPLAY, Setting.INSTRUMENT, Setting.CLUSTER_BRIGHTNESS, Setting.DISPLAY_MODE, Setting.SCREENSAVER, Setting.ADAPTIVE_BRIGHTNESS, Setting.TIME_FORMAT,
            Setting.SUNSHADE, Setting.SEAT_POSITION, Setting.MIRROR_POSITION);

    /** Motors stop a little short or long; a read-back this close counts as a match. */
    public static final int MOVEMENT_TOLERANCE = Setting.MOVEMENT_TOLERANCE;
    public static final long QUEUE_TTL_MS = 10 * 60 * 1000L;
    public static final long UNDO_WINDOW_MS = 10_000L;

    /** What happened in one load. The profile screen and the "Loaded" bubble are built from this. */
    public static final class Result {
        public final String profileId, profileName;
        /** The driver's own colour, as loaded: what is said about this Load wears it, whatever screen it is on. */
        public final int colour;
        public final long at;
        /** Value of every touched setting before we wrote, for Undo (spec 7.1). */
        public final Map<Setting, Map<String, Object>> snapshot = new java.util.EnumMap<>(Setting.class);
        public final List<Setting> applied = new ArrayList<>();
        public final List<Setting> queued = new ArrayList<>();
        /** Movement settings deliberately not applied (load asked for no movement). */
        public final List<Setting> movementSkipped = new ArrayList<>();
        /** Skipped because a special mode controls it. */
        public final List<Setting> skippedForMode = new ArrayList<>();
        /** Skipped because the car doesn't support it any more. */
        public final List<Setting> unsupported = new ArrayList<>();
        public final Map<Setting, String> mismatches = new LinkedHashMap<>();
        public final Map<Setting, String> failures = new LinkedHashMap<>();
        /** The Settings among {@link #mismatches} and {@link #failures} whose problem came in after the Load, so nothing shown then says so. */
        public final java.util.Set<Setting> late = java.util.EnumSet.noneOf(Setting.class);
        /** Safety systems this load turned off, by name, e.g. "AEB off". */
        public final List<String> safetyOff = new ArrayList<>();
        public SpecialMode mode;
        public boolean undone;
        /** Nobody has been loaded since (Guest): problems that come in late are still recorded, and no longer announced. */
        private boolean silenced;

        Result(Profile p, long at) { this.profileId = p.id; this.profileName = p.name; this.colour = p.color; this.at = at; }

        /** Text for the "Loaded [name]" bubble, including any safety system turned off. */
        public String bubble() {
            StringBuilder sb = new StringBuilder(Lang.t("loader.loaded", profileName));
            if (!safetyOff.isEmpty()) sb.append(" (").append(join(safetyOff)).append(")");
            return sb.toString();
        }

        public boolean undoAvailable(long now) { return !undone && now - at <= UNDO_WINDOW_MS; }

        static String join(List<String> l) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < l.size(); i++) { if (i > 0) sb.append(", "); sb.append(l.get(i)); }
            return sb.toString();
        }
    }

    private final CarBackend car;

    // queued movement for the current load only (spec 4.4)
    private Result current;
    private Profile currentProfile;
    private List<Setting> queue = new ArrayList<>();
    private long queueStart;
    private String notApplied;   // "Seat/mirrors not applied"; belongs to notAppliedFor's profile
    private String notAppliedFor;

    public ProfileLoader(CarBackend car) {
        this.car = car;
    }

    public synchronized Result current() { return current; }

    /** Non-null when that profile's load was cleared with items unapplied; its profile screen shows it. */
    public synchronized String notAppliedNotice(String profileId) {
        return profileId != null && profileId.equals(notAppliedFor) ? notApplied : null;
    }

    public synchronized List<Setting> queued() { return new ArrayList<>(queue); }

    /**
     * Load a profile. Non-movement settings are always applied (unless a special mode controls them);
     * movement settings are applied only if the car is parked, otherwise queued for the next stop in P.
     */
    public synchronized Result load(Profile p, long now) { return load(p, now, true); }

    /**
     * @param allowMovement false = never move the seat or mirrors (the driver wasn't clearly
     *        identified, or the car already moved them itself after a memory-slot recall)
     */
    public synchronized Result load(Profile p, long now, boolean allowMovement) {
        clearQueue("another profile loaded", true);
        Result r = new Result(p, now);
        if (p.id.equals(notAppliedFor)) { notApplied = null; notAppliedFor = null; }
        current = r;
        currentProfile = p;
        CarState st = car.state();
        r.mode = st.mode;

        // plan: which settings are ticked, supported, and not owned by a special mode
        List<Setting> plan = new ArrayList<>();
        for (Setting s : LOAD_ORDER) {
            Profile.Entry e = p.settings.get(s.key);
            if (e == null || !e.ticked) continue;
            if (!car.capability(s).isSupported()) { r.unsupported.add(s); continue; }
            if (st.mode != null && st.mode.controls(s)) { r.skippedForMode.add(s); continue; }
            plan.add(s);
        }

        // snapshot before touching anything (every setting the profile will touch)
        for (Setting s : plan) {
            try { r.snapshot.put(s, car.capability(s).read()); }
            catch (CarBackend.CarException ex) { r.failures.put(s, "couldn't read before applying: " + ex.getMessage()); }
        }


        List<Setting> movement = new ArrayList<>();
        for (Setting s : plan) {
            if (r.failures.containsKey(s)) continue;
            if (s.movement) {
                if (allowMovement) movement.add(s); else r.movementSkipped.add(s);
                continue;
            }
            writeOne(p, s, r);
        }
        if (!movement.isEmpty()) {
            queue.addAll(movement);
            queueStart = now;
            r.queued.addAll(movement);
            drain(now);
        }
        return r;
    }

    /** Call when the car state changes or periodically; applies queued movement as soon as it is allowed. */
    public synchronized void tick(long now) {
        if (queue.isEmpty()) return;
        if (now - queueStart > QUEUE_TTL_MS) { clearQueue("10 minutes passed", true); return; }
        if (car.state().power == CarState.Power.OFF) { clearQueue("car switched off", true); return; }
        drain(now);
    }

    public synchronized void onPowerOff() { clearQueue("car switched off", true); }

    /** Nobody is the loaded driver any more: moves still waiting for Park are dropped (that driver's page says so), and the load goes quiet. */
    synchronized void nobody() {
        clearQueue("nobody is loaded", true);
        if (current != null) current.silenced = true;
    }

    private void drain(long now) {
        // Each setting re-checks the rules first, so a switch press / gear change / door open
        // between two moves stops everything that is left (spec 4.4 "abort immediately").
        while (!queue.isEmpty()) {
            CarState st = car.freshState();   // read now: nothing moves on a reading that is seconds old
            if (!st.movementAllowed()) return;
            Setting s = queue.get(0);
            if (st.mode != null && st.mode.controls(s)) {
                queue.remove(0);
                current.queued.remove(s);
                current.skippedForMode.add(s);
                continue;
            }
            queue.remove(0);
            current.queued.remove(s);
            writeOne(currentProfile, s, current);
        }
    }

    private java.util.function.Consumer<Result> lateListener = r -> { };

    /**
     * Who shows a Load, to be told when a problem comes in after it ({@link LateReport}). Called with the loader's lock held and on the reporter's
     * thread, so it should only pass the news on. Nothing is announced about a Load that was undone.
     */
    public synchronized void onLateProblem(java.util.function.Consumer<Result> listener) { lateListener = listener; }

    /** A movement the car carries out over some seconds has ended elsewhere than asked ("Stopped. The car left Park."), or a late write did not stick. */
    @Override public synchronized void lateMismatch(Setting s, String problem) {
        if (current == null || problem == null || !current.applied.contains(s)) return;
        current.mismatches.put(s, problem);
        announce(s);
    }

    /** A late write did not go out: the Setting counts as failed, not applied, so an Undo leaves it alone. */
    @Override public synchronized void lateFailure(Setting s, String problem) {
        if (current == null || problem == null || !current.applied.remove(s)) return;
        current.failures.put(s, problem);
        announce(s);
    }

    private void announce(Setting s) {
        current.late.add(s);
        if (!current.undone && !current.silenced) lateListener.accept(current);
    }

    /** @param notify remember "Seat/mirrors not applied" for the profile screen (not wanted after an Undo) */
    private void clearQueue(String why, boolean notify) {
        if (notify && !queue.isEmpty()) {
            notApplied = Lang.t("loader.notapplied", movementLabel(queue));
            notAppliedFor = current == null ? null : current.profileId;
        }
        queue = new ArrayList<>();
    }

    static String movementLabel(List<Setting> l) {
        boolean seat = l.contains(Setting.SEAT_POSITION), mir = l.contains(Setting.MIRROR_POSITION);
        List<String> parts = new ArrayList<>();
        if (seat) parts.add(Lang.t("loader.seat"));
        if (mir) parts.add(Lang.t("loader.mirrors"));
        if (parts.isEmpty()) return Lang.t("loader.movement");
        String s = Result.join(parts).replace(", ", "/");
        return s;
    }

    private void writeOne(Profile p, Setting s, Result r) {
        Profile.Entry e = p.settings.get(s.key);
        CarBackend.Capability cap = car.capability(s);
        try {
            cap.write(new LinkedHashMap<>(e.config));
        } catch (CarBackend.CarException ex) {
            r.failures.put(s, ex.getMessage());
            return;
        }
        r.applied.add(s);
        if (cap.asyncWrite()) {   // applied by the service a moment later: nothing to read back yet
            if (s.switchesSafetyOff(e.config)) r.safetyOff.add(Lang.t("loader.safetyoff", shortName(s)));
            return;
        }
        try {
            Map<String, Object> back = cap.read();
            Map<String, Object> wanted = new LinkedHashMap<>(e.config);
            wanted.keySet().removeAll(cap.notCompared(e.config));
            String diff = diff(wanted, back, s.tolerance());
            // a real Sealion 7 reports some changes a moment late (the HUD's switch, 2026-12-07): look again before saying it was not kept
            for (int i = 0; diff != null && i < LATE_LOOKS; i++) {
                try { Thread.sleep(LATE_LOOK_MS); } catch (InterruptedException stop) { Thread.currentThread().interrupt(); break; }
                diff = diff(wanted, cap.read(), s.tolerance());
            }
            if (diff != null) r.mismatches.put(s, diff);
        } catch (CarBackend.CarException ex) {
            r.mismatches.put(s, "couldn't read back: " + ex.getMessage());
        }
        if (s.switchesSafetyOff(e.config)) {
            r.safetyOff.add(Lang.t("loader.safetyoff", shortName(s)));
        }
    }

    static String shortName(Setting s) {
        switch (s) {
            case ADAS_AEB: return "AEB";
            case ADAS_FCTB: return "FCTB";
            case ADAS_ELKA: return "ELKA";
            case ADAS_CPD: return Lang.t("alert.cpd");
            default: return s.label();
        }
    }

    /** null when every written key reads back (within tolerance for numbers), else a description. */
    static String diff(Map<String, Object> wanted, Map<String, Object> got, int tol) {
        if (Setting.recallSlot(wanted) > 0) return null;   // the car's own memory decides the positions: there is nothing to compare them with
        for (Map.Entry<String, Object> w : wanted.entrySet()) {
            if (!got.containsKey(w.getKey())) continue;   // the car has no such value to read (a part of the setting this car lacks): nothing to compare
            Object g = got.get(w.getKey());
            Object x = w.getValue();
            boolean same;
            if (x instanceof Number && g instanceof Number) {
                same = Math.abs(((Number) x).doubleValue() - ((Number) g).doubleValue()) <= tol;
            } else {
                same = x == null ? g == null : x.equals(g);
            }
            if (!same) return w.getKey() + ": Wrote " + x + ", car says " + g;
        }
        return null;
    }

    /**
     * Undo the last load: write the snapshot back (spec 7.1). Movement settings are not undone
     * unless parked. Returns the settings written back.
     */
    public synchronized List<Setting> undo(Result r, long now) { return undo(r, java.util.Collections.singletonList(r), now); }

    /**
     * Undo one Load that took more than one try (a second one when the car connected late). Each Setting that any try applied goes back to what the
     * earliest try that read it found, and no try's queued movement is left to run.
     * @param asked the result Undo was pressed on: it decides whether there is still time
     * @param tries every try of that Load, oldest first, {@code asked} among them
     */
    public synchronized List<Setting> undo(Result asked, List<Result> tries, long now) {
        List<Setting> done = new ArrayList<>();
        if (!asked.undoAvailable(now)) return done;
        Map<Setting, Map<String, Object>> before = new java.util.EnumMap<>(Setting.class);
        java.util.Set<Setting> applied = java.util.EnumSet.noneOf(Setting.class);
        for (Result t : tries) {
            t.undone = true;
            if (t == current) clearQueue("undone", false);
            for (Map.Entry<Setting, Map<String, Object>> e : t.snapshot.entrySet()) before.putIfAbsent(e.getKey(), e.getValue());
            applied.addAll(t.applied);
        }
        CarState st = car.freshState();
        for (Map.Entry<Setting, Map<String, Object>> e : before.entrySet()) {
            Setting s = e.getKey();
            if (!applied.contains(s)) continue;            // never touched, nothing to undo
            if (s.movement && !st.movementAllowed()) continue;
            try { car.capability(s).write(new LinkedHashMap<>(e.getValue())); done.add(s); }
            catch (CarBackend.CarException ex) { asked.failures.put(s, "undo failed: " + ex.getMessage()); }
        }
        return done;
    }
}
