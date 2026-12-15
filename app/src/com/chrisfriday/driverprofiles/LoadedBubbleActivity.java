package com.chrisfriday.driverprofiles;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;

import com.chrisfriday.driverprofiles.profiles.BubbleStage;

/**
 * The "Loaded" bubble as a small window of an activity, for when it may not float: out of Park, or without permission to draw over other apps. The
 * car's own screens can come over it. {@link Bubbles} puts it up and takes it away.
 */
public class LoadedBubbleActivity extends Activity {
    /** The bubble screen while it exists, and what it should be showing (main thread). */
    private static LoadedBubbleActivity open;
    private static BubbleStage.Bubble wanted;

    private LoadedBubbleView bubble;
    /** It is finishing because it was told to, not because something else closed it. */
    private boolean ended;

    /** Draw the bubble: in the screen that is up, or in a new one. */
    static void put(Context c, BubbleStage.Bubble b) {
        wanted = b;
        if (open != null && !open.isFinishing()) open.render();
        else c.startActivity(new Intent(c, LoadedBubbleActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** Slide away. */
    static void leave() {
        wanted = null;
        final LoadedBubbleActivity a = open;
        if (a == null || a.bubble == null) return;
        final LoadedBubbleView v = a.bubble;
        v.slideOut(() -> { if (v == a.bubble) a.end(); });
    }

    /** Take it away at once. */
    static void take() {
        wanted = null;
        if (open != null) open.end();
    }

    private void end() {
        ended = true;
        finish();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Window w = getWindow();
        w.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        w.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        w.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.y = Kit.dp(this, 32) - LoadedBubbleView.shadowRoom(this);
        w.setAttributes(lp);
        open = this;
        render();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        render();
    }

    private void render() {
        if (wanted == null) { end(); return; }   // taken away before this screen appeared
        bubble = LoadedBubbleView.build(this, wanted);
        setContentView(bubble.holder);
        Ui.direction(getWindow().getDecorView());
        Ui.keepShadows(bubble.holder);
        bubble.slideIn();
    }

    @Override protected void onDestroy() {
        if (open == this) {
            open = null;
            if (!ended && !isChangingConfigurations()) {
                wanted = null;
                Bubbles.screenClosed(this);
            }
        }
        super.onDestroy();
    }
}
