package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.TestLang;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** A write through the car's shell: it never holds the screen long, and says what went wrong. Run by test/run.sh. */
public class ShellWriteTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static String problem(Callable<?> write, long waitMs) {
        try { ShellWrite.run("shell.what.brightness", write, waitMs); return null; }
        catch (CarBackend.CarException e) { return e.getMessage(); }
    }

    /** Wait until everything handed to the worker has run. */
    static void settle(java.util.concurrent.ExecutorService worker) throws Exception { worker.submit(() -> { }).get(10, TimeUnit.SECONDS); }

    static Callable<Object> failing(Exception e) { return () -> { throw e; }; }

    public static void main(String[] args) throws Exception {
        TestLang.en();
        final Thread caller = Thread.currentThread();
        final Thread[] ran = {null};
        check(problem(() -> { ran[0] = Thread.currentThread(); return "ok"; }, 2000) == null && ran[0] != null && ran[0] != caller,
                "a write that works says nothing, and ran on a thread of its own (the system refuses network use on the main one)");

        String off = problem(failing(new CarShell.Failure(CarShell.Why.DEBUGGING_OFF, null)), 2000);
        check(off != null && off.startsWith("adaptive brightness needs the car's wireless ADB on"), "ADB off is said plainly: " + off);
        String untrusted = problem(failing(new CarShell.Failure(CarShell.Why.NOT_ALLOWED, null)), 2000);
        check(untrusted != null && untrusted.contains("allowed once"), "a key the car refuses says to allow the helper: " + untrusted);
        String other = problem(failing(new java.io.IOException("broken pipe")), 2000);
        check(other != null && other.contains("couldn't be written") && other.contains("broken pipe") && !other.contains("java."), "any other failure gives its reason, not a class name: " + other);
        String silent = problem(failing(new CarShell.Failure(CarShell.Why.NO_ANSWER, null)), 2000);
        check("adaptive brightness couldn't be written (adbd did not answer)".equals(silent), "a failure of the shell is given in its words: " + silent);

        // adbd accepts the connection and then says nothing
        final CountDownLatch interrupted = new CountDownLatch(1);
        long t0 = System.nanoTime();
        String hung = problem(() -> {
            try { Thread.sleep(20_000); } catch (InterruptedException e) { interrupted.countDown(); }
            return null;
        }, 200);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        check(hung != null && hung.contains("did not answer in time") && hung.contains("may not have changed"), "a car that does not answer is given up on, and the message does not claim either way: " + hung);
        check(ms < 2000, "...within the time allowed (" + ms + " ms for 200)");
        check(interrupted.await(1, TimeUnit.SECONDS), "...and the waiting thread is told to stop");

        // the way a Load uses it: handed over at once, the outcome reported later
        java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        final java.util.List<String> failed = java.util.Collections.synchronizedList(new java.util.ArrayList<>()), notKept = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        ShellWrite w = new ShellWrite("shell.what.brightness", worker, 300, failed::add, notKept::add);
        t0 = System.nanoTime();
        w.send(() -> { Thread.sleep(20_000); return null; }, () -> null);
        check((System.nanoTime() - t0) / 1_000_000 < 150, "send returns at once, whatever the car does");
        settle(worker);
        check(failed.size() == 1 && failed.get(0).contains("did not answer in time") && notKept.isEmpty(), "a car that never answers is reported as a failure: " + failed);
        failed.clear();
        w.send(() -> "ok", () -> null);
        settle(worker);
        check(failed.isEmpty() && notKept.isEmpty(), "a write that works and reads back reports nothing");
        w.send(() -> "ok", () -> "Wrote off, car says on");
        settle(worker);
        check(failed.isEmpty() && notKept.equals(java.util.Arrays.asList("Wrote off, car says on")), "a write the car did not keep is reported as that: " + notKept);
        notKept.clear();
        w.send(() -> { throw new CarShell.Failure(CarShell.Why.DEBUGGING_OFF, null); }, () -> "not asked");
        settle(worker);
        check(failed.size() == 1 && failed.get(0).contains("wireless ADB") && notKept.isEmpty(), "a failed write is not also read back: " + failed);
        failed.clear();

        // only the latest write matters
        final CountDownLatch release = new CountDownLatch(1), started = new CountDownLatch(1);
        final java.util.List<String> ran2 = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        ShellWrite slow = new ShellWrite("shell.what.brightness", worker, 5000, failed::add, notKept::add);
        slow.send(() -> { ran2.add("first"); started.countDown(); release.await(); throw new java.io.IOException("old news"); }, () -> null);
        started.await();
        slow.send(() -> { ran2.add("second"); return null; }, () -> null);
        slow.send(() -> { ran2.add("third"); return null; }, () -> null);
        release.countDown();
        settle(worker);
        check(ran2.equals(java.util.Arrays.asList("first", "third")), "a write overtaken before it started is not sent: " + ran2);
        check(failed.isEmpty() && notKept.isEmpty(), "and nothing is reported about a write that a later one replaced");
        worker.shutdownNow();

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
