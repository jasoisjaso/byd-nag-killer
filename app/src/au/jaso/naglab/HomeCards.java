package au.jaso.naglab;

/**
 * When the cards on the car's home screen (mini window, comfort buttons) step aside, and how often
 * to look (#116, pama84: about 3 s to go and come back; the owner's car the same, 31 Dec). They
 * used to decide this behind their own car readings, on the thread that does all the app's other
 * work, twice a second. Now NagService.frontLoop looks at the app in front on a thread of its own.
 *
 * No Android in here, for the tests. Any thread.
 */
final class HomeCards {
    /** Going from one of the app's own pages to another: not back up in between. */
    static final long OWN_MS = 1_000;
    /** The usual look, and right after a touch on the screen, when an app may be opening. */
    static final long LOOK_MS = 300, QUICK_MS = 100, QUICK_FOR_MS = 2_000;

    private String front, home;
    private long ownAt = -OWN_MS, quickUntil, lookedAt = -OWN_MS;

    /** What was in front at `at` (null = can't be known). Returns whether that's news. */
    synchronized boolean look(String front, String home, long at) {
        lookedAt = at;
        boolean news = !java.util.Objects.equals(front, this.front) || !java.util.Objects.equals(home, this.home);
        this.front = front;
        this.home = home;
        return news;
    }

    synchronized String front() {
        return front;
    }

    synchronized String home() {
        return home;
    }

    /** A finger came down outside the cards. */
    synchronized void touched(long now) {
        quickUntil = now + QUICK_FOR_MS;
    }

    synchronized long next(long now) {
        return now < quickUntil ? QUICK_MS : LOOK_MS;
    }

    /** @param own the app's own pages are open; panelDown BYD's panel or a pop-up is (PanelCover) */
    synchronized boolean hidden(boolean homeOnly, boolean own, boolean panelDown, long now) {
        if (own) ownAt = now;
        if (own || panelDown) return true;
        if (homeOnly && front != null && home != null) {
            if (!front.equals(home)) return true;
            // the home screen was seen in front since the app's pages closed: no second to wait. An
            // older look may be from before they opened (from the main page to Live)
            if (lookedAt > ownAt) return false;
        }
        return now - ownAt < OWN_MS;
    }
}
