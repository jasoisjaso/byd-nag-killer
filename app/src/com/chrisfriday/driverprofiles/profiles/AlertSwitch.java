package com.chrisfriday.driverprofiles.profiles;

import java.util.function.Consumer;

/**
 * Switching an Alert off and putting it back (see GLOSSARY: Alert, Restore, Remembered mode). One place knows which write each
 * switch-off and each Restore sends, what to remember about an Alert before it is switched off, and what a Restore uses when
 * nothing was remembered. Behind three calls, the callers never see the car's write numbers ({@link AlertWire} has them) or that the speed-limit chime is two halves remembered separately.
 *
 * The car is behind {@link AlertTick.Car}; the Remembered mode is behind {@link Memory} (SharedPreferences in the app, a map in
 * the tests). Pure Java. Call it on the service's handler thread.
 *
 * A switch-off at a Drive start ({@link #kill}) remembers nothing, so a Restore after it falls back to Both and Standard rather
 * than the mode the car had. That is how the app has always behaved; it needs a car check before it changes.
 *
 * Driver monitoring has its own service and its own switch-off path in the app, so {@link #kill} sends nothing for it; only
 * {@link #restore} does, and only when that service is ready (false means "send it when it connects").
 */
public final class AlertSwitch {

    /** Where the Remembered mode is kept. The key names are already on installed cars and must not change. */
    public interface Memory {
        int getInt(String key, int def);
        boolean getBoolean(String key, boolean def);
        void putInt(String key, int value);
        void putBoolean(String key, boolean value);
    }

    private static final String LANE = "snap_lane", CPD = "snap_cpd";

    private final AlertTick.Car car;
    private final AlertState state;
    private final Memory memory;
    private final Consumer<String> log;

    public AlertSwitch(AlertTick.Car car, AlertState state, Memory memory, Consumer<String> log) {
        this.car = car;
        this.state = state;
        this.memory = memory;
        this.log = log;
    }

    /** Switch one non-DMS Alert off if the car has it on, remembering nothing (the Drive-start path). True if a write was sent. */
    public boolean kill(Setting alert) {
        Alerts.Readings r = state.readings;
        switch (alert) {
            case ADAS_LANE:
                if (Alerts.state(alert, r) != Alerts.ON) return false;
                log.accept(AlertWire.label(AlertTick.Line.LANE) + " " + r.lane + " -> off: " + car.write(AlertTick.Line.LANE, AlertWire.off(AlertTick.Line.LANE)));
                return true;
            case ADAS_CHIME: return offIfOn(alert, AlertTick.Line.TONE);
            case ADAS_CPD: return offIfOn(alert, AlertTick.Line.CPD);
            case ADAS_FCTB: return offIfOn(alert, AlertTick.Line.FCTB);
            case ADAS_ELKA: return offIfOn(alert, AlertTick.Line.ELKA);
            case ADAS_AEB: return offIfOn(alert, AlertTick.Line.AEB);
            default:
                return false;
        }
    }

    private boolean offIfOn(Setting alert, AlertTick.Line line) {
        if (Alerts.state(alert, state.readings) != Alerts.ON) return false;
        off(line);
        return true;
    }

    private void off(AlertTick.Line line) { log.accept(AlertWire.label(line) + " -> off: " + car.write(line, AlertWire.off(line))); }

    private void on(AlertTick.Line line) { log.accept(AlertWire.label(line) + " -> on: " + car.write(line, AlertWire.on(line))); }

    /** Remember how the Alert is set now, then switch it off (the driver's own tap). False when the car is not connected. */
    public boolean killAndRemember(Setting alert) {
        if (!car.ready()) return false;
        remember(alert);
        return kill(alert);
    }

    /**
     * Put an Alert back on in its Remembered mode. False when nothing was sent: the car is not connected, or, for driver
     * monitoring, its own service is not ready yet.
     */
    public boolean restore(Setting alert) {
        if (alert == Setting.ADAS_DMS) {
            return car.dmsReady() && car.setDms(1);
        }
        if (!car.ready()) return false;
        switch (alert) {
            case ADAS_LANE: {
                int w = AlertWire.laneOn(memory.getInt(LANE, 3));
                log.accept(AlertWire.label(AlertTick.Line.LANE) + " -> on (write " + w + "): " + car.write(AlertTick.Line.LANE, w));
                break;
            }
            case ADAS_CHIME: on(AlertTick.Line.TONE); break;
            case ADAS_FCTB: on(AlertTick.Line.FCTB); break;
            case ADAS_ELKA: on(AlertTick.Line.ELKA); break;
            case ADAS_AEB: on(AlertTick.Line.AEB); break;
            default: {   // ADAS_CPD
                int m = memory.getInt(CPD, Alerts.CPD_ON);
                log.accept(AlertWire.label(AlertTick.Line.CPD) + " -> on (" + (m == Alerts.CPD_DELAY ? "Delay" : "Standard") + "): " + car.write(AlertTick.Line.CPD, m));
                break;
            }
        }
        return true;
    }

    /**
     * How the Alert was set before it is switched off. A mode is only overwritten by another real mode.
     */
    private void remember(Setting alert) {
        Alerts.Readings r = state.readings;
        if (alert == Setting.ADAS_LANE && r.lane >= 1 && r.lane <= 3) memory.putInt(LANE, r.lane);
        if (alert == Setting.ADAS_CPD && (r.cpd == Alerts.CPD_ON || r.cpd == Alerts.CPD_DELAY)) memory.putInt(CPD, r.cpd);
    }
}
