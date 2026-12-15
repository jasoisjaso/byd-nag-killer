package com.chrisfriday.driverprofiles.profiles;

import java.util.List;
import java.util.Map;

/**
 * Ambient lighting as one module (spec 9.9): what the car has (its Ambient fit), what the Setting reads as, and the calls a profile's value turns into.
 * No Android and no car in it. The answers come in through a {@link Gates.Reader}, which is null while the service is not there, and the calls go out
 * as a list of {@link WireCall} that the backend runs. The Ambient wire rules ({@link AmbientWire}) are inside it and only it uses them.
 *
 * THE INTERFACE: {@link #supported}, {@link #read}, {@link #write} (the calls for a value), {@link #editorFit} (for the editor), {@link #gates}.
 * It keeps the last fit the car reported, so a moment without the service does not make the Setting vanish, and the brightness step the light had
 * when it was last on. One capability holds one of these.
 * A refusal is a {@link Refused} whose message is the text the backend shows; the backend adds nothing to it.
 */
public final class AmbientFitment {
    /** Why a read or write could not go ahead. */
    public static final class Refused extends Exception {
        public enum Why { NOT_CONNECTED, NOT_FITTED, NO_ANSWER }
        public final Why why;
        Refused(Why why, String message) { super(message); this.why = why; }
    }

    private final AmbientWire wire = new AmbientWire();
    /** The last fitment the car reported, fitted or not. */
    private volatile AmbientPalette.Fit known;

    /** The fitment gates this module asks, for Gates to name what a vehicle file must list. */
    public static List<String> gates() { return AmbientWire.gates(); }

    private AmbientPalette.Fit fit(Gates.Reader r) {
        if (r != null) {
            AmbientPalette.Fit f = AmbientWire.fit(r);
            if (f != null) known = f;
        }
        return known;
    }

    /** Whether this car has ambient lighting. False until the car has answered once; after that a moment without the service keeps the last answer. */
    public boolean supported(Gates.Reader r) {
        AmbientPalette.Fit f = fit(r);
        return f != null && AmbientPalette.fitted(f.tier);
    }

    /** What the editor shows: the car's fit once it has reported a fitted one, else everything. */
    public AmbientPalette.Fit editorFit() {
        AmbientPalette.Fit f = known;
        return f != null && AmbientPalette.fitted(f.tier) ? f : AmbientPalette.EVERYTHING;
    }

    /** The Setting value as the car has it now. */
    public Map<String, Object> read(Gates.Reader r) throws Refused {
        AmbientPalette.Fit f = fit(r);
        if (r == null || f == null) throw notConnected();
        try { return wire.read(f, r); }
        catch (AmbientWire.NoAnswer e) { throw noAnswer(e); }
    }

    /** The calls that make the car show {@code v}. What {@code v} leaves out stays as the car has it, so this reads the car first. */
    public List<WireCall> write(Gates.Reader r, Map<String, Object> v) throws Refused {
        AmbientPalette.Fit f = fit(r);
        if (r == null || f == null) throw notConnected();
        if (!AmbientPalette.fitted(f.tier)) throw new Refused(Refused.Why.NOT_FITTED, "this car has no ambient lighting");
        return wire.plan(f, read(r), v);
    }

    private static Refused notConnected() { return new Refused(Refused.Why.NOT_CONNECTED, "the car isn't connected yet"); }

    private static Refused noAnswer(AmbientWire.NoAnswer e) { return new Refused(Refused.Why.NO_ANSWER, "the car didn't answer " + e.what); }
}
