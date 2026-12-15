package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;

import com.chrisfriday.driverprofiles.profiles.BubbleStage;
import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.PickerDismissal;

/**
 * The "Loaded" bubble as a floating window, over whatever is on screen ({@link Bubbles}). Not a screen of its own: BYD's home screen hides its card
 * strip whenever another screen is in front, and a floating window leaves it showing. It sits above the strip, and touches outside it go through. A
 * floating window is drawn above other screens, the reverse camera among them, so it reports the car leaving Park (spec 4.4, the picker's rule).
 */
final class LoadedBubbleWindow {
    /** From the bottom of the screen's app area to the bottom of the pill: clear of the home screen's cards. */
    private static final int ABOVE_CARDS_DP = 136;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static LoadedBubbleView open;   // main thread
    private static WindowManager manager;
    private static CarBackend car;
    private static PickerDismissal leaving;

    private LoadedBubbleWindow() {}

    /** Draw the bubble, in place of one already up. Main thread. @return false when the window could not be added */
    static boolean put(Context app, BubbleStage.Bubble b) {
        take();
        Theme.refresh(app);
        LoadedBubbleView v = LoadedBubbleView.build(app, b);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = Kit.dp(app, ABOVE_CARDS_DP) - LoadedBubbleView.shadowRoom(app);
        lp.setTitle("LoadedBubble");   // so dumpsys, and the scenarios, can find it
        try {
            Ui.direction(v.holder);
            manager = app.getSystemService(WindowManager.class);
            manager.addView(v.holder, lp);
        } catch (RuntimeException e) {
            Log.w(Cars.TAG, "loaded bubble: cannot add: " + e);
            return false;
        }
        open = v;
        car = Cars.car(app);
        leaving = new PickerDismissal(why -> main.post(() -> Bubbles.leftPark(app)));
        car.addCarListener(leaving);
        Ui.keepShadows(v.holder);
        v.slideIn();
        return true;
    }

    /** Slide away. Main thread. */
    static void leave() {
        final LoadedBubbleView v = open;
        if (v != null) v.slideOut(() -> { if (open == v) take(); });
    }

    /** Take it away at once. Main thread. */
    static void take() {
        LoadedBubbleView v = open;
        open = null;
        if (v == null) return;
        car.removeCarListener(leaving);
        try { manager.removeView(v.holder); } catch (RuntimeException ignored) { }
    }
}
