package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.LateReport;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * One setting written through the car's shell (Adaptive Brightness). A Load runs on the main thread, which must neither use the network nor wait for it,
 * so {@link #send} hands the write to a worker and returns; what went wrong is reported later, to the Load ({@link LateReport}). Only the latest write
 * counts: one overtaken before it starts is not sent, and nothing is said about one a later write replaced. A car that never answers is given up on
 * without saying the write failed, because it may still land. Pure Java, tested on the Mac (ShellWriteTest).
 *
 * THE INTERFACE: the constructor and {@link #send}.
 */
final class ShellWrite {
    /** How long the worker waits for the car before saying so. A car that answers does it in well under a second; one with ADB off refuses at once. */
    static final long WAIT_MS = 10_000;

    /** The language key of the driver's name for what is written. */
    private final String what;
    private final Executor worker;
    private final long waitMs;
    private final Consumer<String> failed, notKept;
    private final AtomicInteger latest = new AtomicInteger();

    /**
     * @param what the language key of the driver's name for what is written, the start of a failure's words
     * @param worker where writes run, one at a time and in order
     * @param failed told why a write did not go out
     * @param notKept told what the car says instead, when a write went out and did not stick
     */
    ShellWrite(String what, Executor worker, long waitMs, Consumer<String> failed, Consumer<String> notKept) {
        this.what = what; this.worker = worker; this.waitMs = waitMs; this.failed = failed; this.notKept = notKept;
    }

    /** Write, then ask {@code check} what is wrong with the result (null when the car has it). Returns at once. */
    void send(Callable<?> write, Callable<String> check) {
        final int mine = latest.incrementAndGet();
        worker.execute(() -> {
            if (mine != latest.get()) return;
            try {
                run(what, write, waitMs);
            } catch (CarBackend.CarException e) {
                if (mine == latest.get()) failed.accept(e.getMessage());
                return;
            }
            String wrong;
            try { wrong = check.call(); }
            catch (Exception e) { wrong = Lang.t("shell.write.unread", Lang.t(what)); }
            if (wrong != null && mine == latest.get()) notKept.accept(wrong);
        });
    }

    /** Run {@code write} on a thread of its own and wait up to {@code waitMs}; anything but success is a refusal in the driver's words, starting with {@code what}'s name. */
    static void run(String what, Callable<?> write, long waitMs) throws CarBackend.CarException {
        FutureTask<?> task = new FutureTask<>(write);
        Thread t = new Thread(task, "driverprofiles-shell-write");
        t.setDaemon(true);
        t.start();
        try {
            task.get(waitMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            task.cancel(true);
            throw refusal("shell.write.noanswer", what);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw refusal("shell.write.interrupted", what);
        } catch (ExecutionException e) {
            Throwable why = e.getCause();
            CarShell.Failure shell = why instanceof CarShell.Failure ? (CarShell.Failure) why : null;
            if (shell != null && shell.why == CarShell.Why.DEBUGGING_OFF) throw refusal("shell.write.noadb", what);
            if (shell != null && shell.why == CarShell.Why.NOT_ALLOWED) throw refusal("shell.write.notallowed", what);
            String reason = shell != null ? shell.reason() : why.getMessage() != null ? why.getMessage() : Lang.t("shell.noreason");
            throw new CarBackend.CarException(Lang.t("shell.write.failed", Lang.t(what), reason));
        }
    }

    private static CarBackend.CarException refusal(String key, String what) { return new CarBackend.CarException(Lang.t(key, Lang.t(what))); }
}
