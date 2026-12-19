package au.jaso.naglab;

/**
 * BYD's pull-down panel (Wi-Fi, Bluetooth, brightness...) and the mini window (#53, pama84
 * 19 Dec: the mini window sat over it). The car's SystemUI says when the panel has opened and
 * closed with a broadcast anyone may receive (StatusBar.sendBroadcastPanelState, from its
 * drawer's onDrawerOpened / onDrawerClosed): ACTION with a boolean EXPANDED. While it's down
 * the mini window steps aside.
 *
 * If the "closed" never comes (SystemUI restarting with the panel open, say) the mini window
 * comes back after MAX_MS rather than staying hidden for good. Only listens: sends nothing.
 */
final class PanelCover {
    static final String ACTION = "com.byd.action.panel.state.change";
    static final String EXPANDED = "expanded";
    static final long MAX_MS = 120_000;

    private volatile boolean expanded;
    private volatile long at = -1;

    /** The panel opened (true) or closed, at elapsed ms. */
    void panel(boolean open, long nowMs) {
        expanded = open;
        at = nowMs;
    }

    /** Is the panel down now, as far as the app can tell. */
    boolean down(long nowMs) {
        return expanded && at >= 0 && nowMs - at < MAX_MS;
    }
}
