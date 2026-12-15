package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * An Alert round (see GLOSSARY): switching a set of Alerts off, or putting them back (Restore), once, and then finding out what really happened.
 * It acts on each Alert, reads the car again at +1.2 s and acts once more on any non-DMS Alert that is still wrong (the first write can go out
 * before the car's service is bound), and at +2.6 s reads the final state and calls back with one outcome per Alert. Nothing keeps an Alert that way
 * afterwards; that is AlertTick's job at a Drive start. Driver monitoring is written through its own service, which may not be bound yet: such a
 * write waits and is sent, once, by {@link #dmsConnected}.
 *
 * THE INTERFACE: {@link #run} and {@link #dmsConnected}. Not thread-safe; the owner calls both on the thread whose Scheduler it passed. Pure Java.
 */
public final class AlertRound {
    /** One Alert's result: its state before and after the round (1 on, 0 off, -1 unknown). The words for it are the app's Report. */
    public static final class Outcome {
        public final Setting alert;
        public final int before, after;
        public Outcome(Setting alert, int before, int after) { this.alert = alert; this.before = before; this.after = after; }
    }

    public interface Done { void finished(List<Outcome> outcomes); }

    static final long RETRY_MS = 1_200, REPORT_MS = 2_600;

    private final AlertTick.Car car;
    private final AlertSwitch alertSwitch;
    private final AlertTick alertTick;
    private final AlertState state;
    private final Scheduler scheduler;
    private final Consumer<String> log;
    private int pendingDms = -1;   // a DMS write asked for before its service was bound: -1 none, else the value to send

    public AlertRound(AlertTick.Car car, AlertSwitch alertSwitch, AlertTick alertTick, AlertState state, Scheduler scheduler,
                      Consumer<String> log) {
        this.car = car;
        this.alertSwitch = alertSwitch;
        this.alertTick = alertTick;
        this.state = state;
        this.scheduler = scheduler;
        this.log = log;
    }

    private int stateOf(Setting s) { return Alerts.state(s, state.readings); }

    /** An empty set answers at once and touches nothing. {@code kill} true = switch off, false = Restore. */
    public void run(final List<Setting> set, final boolean kill, String why, final Done done) {
        if (set.isEmpty()) {
            done.finished(new ArrayList<Outcome>());
            return;
        }
        log.accept((kill ? "kill " : "restore ") + set + " (" + why + ")");
        if (!car.ready()) car.connect();
        else alertTick.readAlerts();
        final Map<Setting, Integer> before = new HashMap<>();
        for (Setting n : set) before.put(n, stateOf(n));
        final Set<Setting> sent = EnumSet.noneOf(Setting.class);   // switched off by the first write, so already remembered as they were
        for (Setting n : set) if (act(n, kill, false)) sent.add(n);
        scheduler.after(RETRY_MS, new Runnable() {
            @Override public void run() {
                if (car.dmsReady()) car.queryDms();
                if (!car.ready()) return;
                alertTick.readAlerts();
                boolean again = false;   // the first write could not go out yet: DMS is never tried twice
                for (Setting n : set) {
                    if (n != Setting.ADAS_DMS && stateOf(n) == (kill ? Alerts.ON : Alerts.OFF)) {
                        act(n, kill, sent.contains(n));
                        again = true;
                    }
                }
                if (again) alertTick.readAlerts();
            }
        });
        scheduler.after(REPORT_MS, new Runnable() {
            @Override public void run() {
                List<Outcome> out = new ArrayList<>();
                for (Setting n : set) out.add(new Outcome(n, before.get(n), stateOf(n)));
                done.finished(out);
            }
        });
    }

    /** Driver monitoring's service has bound: send the write that was waiting, once, and ask for its switches. */
    public void dmsConnected() {
        if (pendingDms >= 0) {
            log.accept("late DMS write " + pendingDms + ": " + car.setDms(pendingDms));
            pendingDms = -1;
        }
        car.queryDms();
    }

    /**
     * Send one Alert's switch-off or Restore. {@code again}: a switch-off already went out in this round, so what is remembered stays (by now half of
     * the chime may be off). @return true when a switch-off of a non-DMS Alert was sent
     */
    private boolean act(Setting n, boolean kill, boolean again) {
        if (n == Setting.ADAS_DMS) {
            if (!kill) {
                if (!alertSwitch.restore(n)) {
                    pendingDms = 1;
                    car.connectDms();
                }
            } else if (car.dmsReady() && car.setDms(0)) {
                if (stateOf(n) == Alerts.ON) alertTick.noteFix();
            } else {
                pendingDms = 0;
                car.connectDms();
            }
        } else if (car.ready()) {
            if (kill) return again ? alertSwitch.kill(n) : alertSwitch.killAndRemember(n);
            alertSwitch.restore(n);
        }
        return false;
    }
}
