package com.chrisfriday.driverprofiles.profiles;

import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;

/** A clock the test moves by hand; tasks run in time order as it passes them. Shared by the tests of the modules that take a Scheduler. */
final class ManualScheduler implements Scheduler {
    long t;
    private long seq = 0;
    private final PriorityQueue<long[]> due = new PriorityQueue<>((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]));
    private final Map<Long, Runnable> tasks = new HashMap<>();

    ManualScheduler(long start) { t = start; }

    public long now() { return t; }

    public void after(long delayMs, Runnable r) { long id = seq++; tasks.put(id, r); due.add(new long[] {t + delayMs, id}); }

    int pending() { return due.size(); }

    void advance(long ms) {
        long end = t + ms;
        while (!due.isEmpty() && due.peek()[0] <= end) { long[] d = due.poll(); t = d[0]; tasks.remove(d[1]).run(); }
        t = end;
    }
}
