package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.chrisfriday.driverprofiles.profiles.BubbleStage;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.ProfileLoader;
import com.chrisfriday.driverprofiles.profiles.Scheduler;

import java.util.function.Consumer;

/**
 * The "Loaded [name] / Undo" bubble on this head unit. Callers say what happened; {@link BubbleStage} decides where the bubble is, and this carries it
 * out in the app's screen ({@link ProfilesActivity}), the floating window ({@link LoadedBubbleWindow}) or the bubble screen
 * ({@link LoadedBubbleActivity}), all drawn by {@link LoadedBubbleView}. Any thread may report; the work is done on the main one.
 */
final class Bubbles implements BubbleStage.Hosts {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static BubbleStage stage;   // main thread, as is everything below
    /** The app's screen while it is showing, and the one the bubble was last drawn in. */
    private static ProfilesActivity visible, holding;

    private final Context app;

    private Bubbles(Context app) { this.app = app; }

    /** A Load: show its bubble. */
    static void show(Context c, ProfileLoader.Result r) { onMain(c, s -> s.show(r)); }

    /** A problem came in after a Load: show its bubble again. */
    static void late(Context c, ProfileLoader.Result r) { onMain(c, s -> s.late(r)); }

    static void appShown(ProfilesActivity a) {
        visible = a;
        stage(a).appShown();
    }

    static void appHidden(ProfilesActivity a) {
        if (visible != a) return;
        visible = null;
        stage(a).appHidden();
    }

    static void leftPark(Context c) { onMain(c, BubbleStage::leftPark); }

    static void screenClosed(Context c) { onMain(c, BubbleStage::screenClosed); }

    /** Undo was pressed, in whichever place: undo the Load, take the bubble away and say whether anything changed. Main thread. */
    static void undo(Context c, ProfileLoader.Result r) {
        boolean undone = Cars.undoLoad(c, r);
        stage(c).dismiss();
        Toast.makeText(c.getApplicationContext(), Lang.t(undone ? "load.undone" : "load.nothing.undo"), Toast.LENGTH_SHORT).show();
        if (ProfilesActivity.front != null) ProfilesActivity.front.loadedChanged();
    }

    private static void onMain(Context c, Consumer<BubbleStage> what) {
        final Context app = c.getApplicationContext();
        if (main.getLooper().isCurrentThread()) what.accept(stage(app));
        else main.post(() -> what.accept(stage(app)));
    }

    private static BubbleStage stage(Context c) {
        if (stage == null) {
            stage = new BubbleStage(new Bubbles(c.getApplicationContext()), new Scheduler() {
                @Override public long now() { return Cars.now(); }
                @Override public void after(long delayMs, Runnable r) { main.postDelayed(r, delayMs); }
            });
        }
        return stage;
    }

    // ---- BubbleStage.Hosts ------------------------------------------------------------------------------

    @Override public boolean appVisible() { return visible != null; }

    @Override public boolean mayFloat() { return Cars.canOverlay(app); }

    @Override public boolean parked() { return Cars.car(app).freshState().isParked(); }

    @Override public boolean put(BubbleStage.Place at, BubbleStage.Bubble b) {
        switch (at) {
            case APP:
                if (visible == null) return false;
                holding = visible;
                holding.putBubble(b);
                return true;
            case FLOATING: return LoadedBubbleWindow.put(app, b);
            default: LoadedBubbleActivity.put(app, b); return true;
        }
    }

    @Override public void take(BubbleStage.Place at) {
        switch (at) {
            case APP: if (holding != null) holding.takeBubble(); holding = null; break;
            case FLOATING: LoadedBubbleWindow.take(); break;
            default: LoadedBubbleActivity.take();
        }
    }

    @Override public void leave(BubbleStage.Place at) {
        switch (at) {
            case APP: if (holding != null) holding.leaveBubble(); break;
            case FLOATING: LoadedBubbleWindow.leave(); break;
            default: LoadedBubbleActivity.leave();
        }
    }
}
