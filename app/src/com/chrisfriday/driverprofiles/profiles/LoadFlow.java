package com.chrisfriday.driverprofiles.profiles;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/**
 * Who is loaded: a Load, from the moment a driver arrives or chooses a Profile to the moment it is Undone, and Guest ({@link #nobody}). It owns the
 * order of the steps, the second try when the car connects late, which load is the latest, what Undo may put back, and everything that has to follow
 * a change of loaded driver, so a caller only says who. Callers see three calls, {@link #load}, {@link #nobody} and {@link #undo}.
 *
 * Time, threads and Android sit behind two small seams: {@link Scheduler} and {@link Effects}. Pure Java, so the whole
 * flow runs in the Mac unit tests with a hand-stepped clock.
 */
public final class LoadFlow {

    /** How often the second try checks the car, and how long it keeps checking. */
    static final long RETRY_EVERY_MS = 400, GIVE_UP_AFTER_MS = 20_000;

    /** What a Load does to the rest of the app. Each call may be slow or fail; the flow does not care which. */
    public interface Effects {
        /**
         * Who is loaded, or what the app records about it, has changed: a Load, Guest, or an Undo that put the records back. Whatever shows or watches
         * the loaded driver starts again from the records as they are now.
         */
        void loadedChanged();
        /** A driver, or Guest, has been chosen: whatever is asking who is driving goes away. */
        void closePickers();
        /** Ask the car to prefer and connect this profile's phone, and (once that is proven on this car) move CarPlay to it. The adapter runs it off the calling thread, and
         * leaves off once {@code stillWanted} is false: a newer load, Guest or an Undo has taken over.
         */
        void preferPhone(Profile p, BooleanSupplier stillWanted);
        /** Switch automatic HUD brightness, the app's own choice, off. @return true when it was on */
        boolean stopHudAuto();
        /** Switch it on again, for an Undo. */
        void resumeHudAuto();
        void log(String line);
    }

    /** Reads a Profile as it is stored now. */
    public interface ProfileLookup {
        Profile get(String id) throws IOException;
    }

    private final ProfileLoader loader;
    private final CarBackend car;
    private final LoadHistory history;
    private final DriveStart driveStart;
    private final ProfileLookup lookup;
    private final Scheduler scheduler;
    private final Effects effects;

    /** The result of the latest load's most recent try, and of its first try (undo accepts either). */
    private ProfileLoader.Result latest, first;
    /** The latest load switched automatic HUD brightness off, so undoing it switches it on again. */
    private boolean hudAutoStopped;
    /** Bumped by every load, Guest and undo of the latest load, so a waiting second try or phone step knows it is out of date. */
    private volatile int generation;

    public LoadFlow(ProfileLoader loader, CarBackend car, LoadHistory history, DriveStart driveStart,
                    ProfileLookup lookup, Scheduler scheduler, Effects effects) {
        this.loader = loader;
        this.car = car;
        this.history = history;
        this.driveStart = driveStart;
        this.lookup = lookup;
        this.scheduler = scheduler;
        this.effects = effects;
    }

    /**
     * Load a Profile, as it is stored now, and make it the loaded one.
     * @param allowMovement false to leave the movement settings out; the second try keeps it
     * @return null when there is no such driver (any more); nothing at all happens then
     */
    public synchronized ProfileLoader.Result load(String profileId, boolean allowMovement) throws IOException {
        Profile p = profileId == null ? null : lookup.get(profileId);
        if (p == null) return null;
        generation++;
        driveStart.onProfileLoad();   // forget what the last profile applied; this load's requests follow
        boolean ready = car.ready();
        long now = scheduler.now();
        hudAutoStopped = leaveHudAuto(p);   // before the load: nothing of the last driver's keeps running beside it
        ProfileLoader.Result r = loader.load(p, now, allowMovement);
        if (!ready) tryAgainWhenReady(p.id, allowMovement, now + GIVE_UP_AFTER_MS, generation);
        history.loaded(p.id, now);
        latest = first = r;   // before anything is told: a screen drawn again reads this load
        effects.loadedChanged();
        effects.closePickers();
        if (p.phoneMac != null && (p.phoneConnect || p.phoneCarPlay)) {
            final int gen = generation;
            effects.preferPhone(p, () -> gen == generation);
        }
        return r;
    }

    /**
     * Undo a load: put the car's settings back and, when this is still the latest load, the app's records too, so the
     * picker shows who was loaded before. A waiting second try
     * for that load is cancelled.
     * @return true if anything was reverted
     */
    public synchronized boolean undo(ProfileLoader.Result r) {
        boolean isLatestLoad = r == latest || r == first;
        // the latest load may have been made in two tries: both are undone, whichever of them the button held
        java.util.List<ProfileLoader.Result> tries = isLatestLoad && first != latest ? java.util.Arrays.asList(first, latest) : java.util.Collections.singletonList(r);
        java.util.List<Setting> done = loader.undo(r, tries, scheduler.now());
        boolean any = !done.isEmpty();
        if (isLatestLoad) generation++;
        if (r.undone && isLatestLoad && hudAutoStopped) {
            hudAutoStopped = false;
            effects.resumeHudAuto();
            any = true;
        }
        // only if this is still the latest load: otherwise whatever was loaded since would be wiped out
        if (r.undone && isLatestLoad && history.undo(r.profileId)) {
            effects.loadedChanged();
            any = true;
        }
        return any;
    }

    /**
     * Nobody is the loaded driver any more (Guest was chosen, or that driver was deleted); nothing is written to the car. Nothing of the last driver's
     * load goes on: its moves waiting for Park are dropped, a waiting second try is cancelled, a problem arriving late is no longer announced, and
     * automatic HUD brightness, that driver's choice, stops. An Undo of the load still puts the car back, without starting the brightness again. A
     * seat already travelling finishes under the Park rules.
     */
    public synchronized void nobody() {
        generation++;
        hudAutoStopped = false;
        effects.stopHudAuto();
        loader.nobody();
        history.setActive(null, scheduler.now());
        effects.loadedChanged();
        effects.closePickers();
    }

    /**
     * Automatic HUD brightness is one choice for the whole app, so a Profile that doesn't set it must not leave the last driver's running: the HUD
     * unticked, or ticked but saved without the Automatic brightness switch (the editor shows that as off). A HUD that has the switch sets it
     * through the load.
     */
    private boolean leaveHudAuto(Profile p) {
        Profile.Entry hud = p.settings.get(Setting.HUD.key);
        return (hud == null || !hud.ticked || !hud.config.containsKey(HudAutoBrightness.ON)) && effects.stopHudAuto();
    }

    /** The most recent result of the latest load: its second try if there was one. Null before the first load. */
    public synchronized ProfileLoader.Result latest() { return latest; }

    /**
     * A load made before the app has its connection to the car (the first seconds after the car wakes the app, which is
     * exactly when a driver's profile loads) can only hand the driver-assistance switches to the service; every setting
     * that calls the car directly looks unsupported at that moment and would be skipped without a word. So the load is
     * made once more when the connection is up: within 20 s, only if that driver is still the loaded one and nothing
     * else was loaded or undone meanwhile. Writing the same values twice is harmless; movement settings stay under the
     * loader's own safety rules both times.
     */
    private void tryAgainWhenReady(final String profileId, final boolean allowMovement, final long giveUpAt, final int gen) {
        scheduler.after(RETRY_EVERY_MS, new Runnable() {
            @Override public void run() {
                synchronized (LoadFlow.this) {
                    if (gen != generation || !profileId.equals(history.activeId())) return;
                    if (!car.ready()) {
                        if (scheduler.now() < giveUpAt) tryAgainWhenReady(profileId, allowMovement, giveUpAt, gen);
                        else effects.log("load: the car never connected, the settings that need it were not applied");
                        return;
                    }
                    try {
                        Profile p = lookup.get(profileId);   // as stored now: an edit made while waiting counts
                        if (p == null) return;
                        hudAutoStopped |= leaveHudAuto(p);
                        ProfileLoader.Result r = loader.load(p, scheduler.now(), allowMovement);
                        latest = r;
                        effects.log("load: car connected, applied again: " + r.applied + " mismatches " + r.mismatches + " failures " + r.failures);
                    } catch (IOException e) {
                        effects.log("load again: " + e);
                    }
                }
            }
        });
    }
}
