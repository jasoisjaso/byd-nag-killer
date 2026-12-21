package au.jaso.naglab;

/**
 * BYD's pull-down panel (Wi-Fi, Bluetooth, brightness...) and the mini window (#53, pama84
 * 19 Dec: the mini window sat over it). The car's SystemUI says when the panel has opened and
 * closed with a broadcast anyone may receive (StatusBar.sendBroadcastPanelState, from its
 * drawer's onDrawerOpened / onDrawerClosed): ACTION with a boolean EXPANDED. While it's down
 * the mini window steps aside.
 *
 * BYD's pop-ups (#53, pama84 21 Dec): tapping Wi-Fi in the panel closes the panel and opens a
 * full-screen Wi-Fi pop-up. It's a system window, not an app, so the app-in-front check never
 * sees it, and a plain app's window can't go under it. Each of the four pop-ups says when it
 * shows and goes with its own broadcast and a boolean SHOW (BYD's OldApiReceiver reads them that
 * way). On the owner's car (22 Dec) the pop-up's show came half a second before the panel's
 * closed. While any of them is up the mini window steps aside as well.
 *
 * If a "closed" never comes (SystemUI restarting with the panel open, say) the mini window
 * comes back after MAX_MS for the panel, POPUP_MAX_MS for a pop-up, rather than staying hidden
 * for good. Only listens: sends nothing.
 */
final class PanelCover {
    static final String ACTION = "com.byd.action.panel.state.change";
    static final String EXPANDED = "expanded";
    static final String SHOW = "show";
    static final String[] POPUPS = {
            "com.byd.carsettings.wifi.dialog.state.change",
            "com.byd.carsettings.bt.dialog.state.change",
            "com.byd.carsettings.hotspot.dialog.state.change",
            "com.byd.carsettings.connect_device.dialog.state.change",
    };
    static final long MAX_MS = 120_000;
    /** A pop-up can be left open for minutes (owner's car 22 Dec: 2 min 44 s and counting, and a
     *  2 min limit brought the mini window back over it), and every close so far sent its 'gone'.
     *  So a pop-up only times out after this backstop. */
    static final long POPUP_MAX_MS = 30 * 60_000L;

    private volatile boolean expanded;
    private volatile long at = -1;
    private final boolean[] shown = new boolean[POPUPS.length];
    private final long[] shownAt = new long[POPUPS.length];

    /** The panel opened (true) or closed, at elapsed ms. */
    void panel(boolean open, long nowMs) {
        expanded = open;
        at = nowMs;
    }

    /** Is this broadcast one of BYD's pop-ups? */
    static boolean popup(String action) {
        return index(action) >= 0;
    }

    /** A pop-up showed (true) or went, at elapsed ms. Anything else is ignored. */
    synchronized void popup(String action, boolean show, long nowMs) {
        int i = index(action);
        if (i < 0) return;
        shown[i] = show;
        shownAt[i] = nowMs;
    }

    /** Is the panel down, or a pop-up up, now, as far as the app can tell. */
    synchronized boolean down(long nowMs) {
        if (expanded && at >= 0 && nowMs - at < MAX_MS) return true;
        for (int i = 0; i < POPUPS.length; i++) {
            if (shown[i] && nowMs - shownAt[i] < POPUP_MAX_MS) return true;
        }
        return false;
    }

    private static int index(String action) {
        if (action == null) return -1;
        for (int i = 0; i < POPUPS.length; i++) if (POPUPS[i].equals(action)) return i;
        return -1;
    }
}
