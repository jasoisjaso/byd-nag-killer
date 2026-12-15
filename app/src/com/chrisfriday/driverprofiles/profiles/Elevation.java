package com.chrisfriday.driverprofiles.profiles;

/**
 * How high things stand, in dp, as one physical hierarchy. The rules:
 * <ol>
 * <li>A height is how far a thing stands above whatever it sits on. The light comes from above, so every raised thing casts its shadow down, and the
 *     shadow is bigger the higher the thing stands. Nothing else makes depth: no outline, no second shadow.</li>
 * <li>Things on the same layer stand the same height: every card is {@link #CARD}, every button or key is {@link #CONTROL}.</li>
 * <li>The main action of a group stands higher than the controls beside it ({@link #MAIN_ACTION}).</li>
 * <li>A thing that is latched on or settled sits lower than its neighbours ({@link #SUNK}): the loaded driver's card, the current tab, a note.
 *     A thing that is offered and picked out stands higher ({@link #FEATURED}).</li>
 * <li>Anything floating over the page stands above every card on it ({@link #OVERLAY}); a page sliding over another is above even that ({@link #PAGE_SLIDE}).</li>
 * <li>Motion follows height. Taller things are heavier: they are squeezed less by a press ({@link #pressScale}), spring back less ({@link #overshoot})
 *     and take longer to settle ({@link #settleMs}). A thing that arrives from nowhere (a bubble, a floating card) rises to its height as it appears and
 *     lowers to the floor as it leaves; it never pops its shadow in. Whatever moves across the screen moves above what it passes: a slide uses
 *     {@link #PAGE_SLIDE}, a floating bubble {@link #OVERLAY}. Nothing animates a height except through these levels.</li>
 * <li>Pressing pushes a raised thing down toward what it sits on: it keeps {@link #PRESSED_FRACTION} of its height, never less than the surface and
 *     never more than it had, and it moves down by the height it lost, up to {@link #MAX_TRAVEL}. A thing that is not raised does not move.</li>
 * </ol>
 * Pure Java: the views read these numbers.
 */
public final class Elevation {
    private Elevation() {}

    public static final float FLOOR = 0f;
    public static final float SUNK = 2f;
    public static final float CONTROL = 4f;
    public static final float MAIN_ACTION = 7f;
    public static final float CARD = 8f;
    public static final float FEATURED = 9f;
    public static final float OVERLAY = 16f;
    public static final float PAGE_SLIDE = 30f;

    /** What is left of a pressed thing's height. */
    public static final float PRESSED_FRACTION = 0.15f;
    /** The most a pressed thing moves down, in dp. */
    public static final float MAX_TRAVEL = 3f;

    /** The most a press squeezes anything, as a fraction of its size. */
    static final float MAX_SQUEEZE = 0.05f;

    /** The scale of a pressed thing: a control gives about 3.5%, a card under 2%, a floating card hardly at all; something not raised gives like a control. */
    public static float pressScale(float height) { return 1f - (height <= 0 ? 0.035f : Math.min(MAX_SQUEEZE, 0.14f / height)); }

    /** The overshoot of the spring that releases a press: lightest things spring most. 2.2 for a control, down to about 1.1 for a floating card. */
    public static float overshoot(float height) { return height <= 0 ? 2.2f : Math.max(0.8f, Math.min(2.4f, 2.2f * (float) Math.sqrt(CONTROL / height))); }

    /** How long a released thing takes to settle, in ms: longer for a taller thing. */
    public static long settleMs(float height) { return height <= 0 ? 300L : Math.round(270 + 6 * height); }

    /** The height of a thing while it is pressed. */
    public static float pressed(float height) { return height <= 0 ? height : height * PRESSED_FRACTION; }

    /** How far down, in dp, a pressed thing of this height moves: the height it lost, up to {@link #MAX_TRAVEL}; none when it is not raised. */
    public static float travel(float height) { return height <= 0 ? 0f : Math.min(MAX_TRAVEL, height - pressed(height)); }
}
