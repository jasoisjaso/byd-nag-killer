package com.chrisfriday.driverprofiles.profiles;

import java.util.function.Consumer;

/**
 * Something that works on a thread of its own and that a screen shows. The screen showing it now asks to be told ({@link #watch}), so a screen that
 * was rebuilt while the work went on hears how it ends; the one that asked for the work may be gone. Pure Java, tested on the Mac (CardSwitchTest).
 */
public class Watched {
    private final Consumer<Runnable> post;
    private Runnable watcher;

    /** @param post runs a task on the screens' thread */
    public Watched(Consumer<Runnable> post) { this.post = post; }

    /** Tell {@code screen} of changes from now on, instead of whoever was told before. */
    public synchronized void watch(Runnable screen) { watcher = screen; }

    /** {@code screen} has gone. Does nothing if another has taken over since. */
    public synchronized void unwatch(Runnable screen) { if (watcher == screen) watcher = null; }

    /** Something to show has changed. Any thread. */
    public void changed() {
        post.accept(() -> {
            final Runnable now;
            synchronized (this) { now = watcher; }   // whoever is watching when the news arrives
            if (now != null) now.run();
        });
    }
}
