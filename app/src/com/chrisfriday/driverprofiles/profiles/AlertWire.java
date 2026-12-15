package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * The seven Alerts on the car's wire (see GLOSSARY: Alert): which call each line is, and which number a switch-off and a Restore send. One place
 * holds every setter name, every getter name and every write number; {@link Alerts} keeps what the read numbers mean, {@link AlertSwitch} decides
 * when to send which. No Android: the getters are asked through a function, the setters are only names for the car's adapter to send, so the Mac
 * tests pin each pairing.
 *
 * THE INTERFACE: {@link #setter}, {@link #off}, {@link #on}, {@link #laneOn} and {@link #label} for a {@link AlertTick.Line}; {@link #read} (every
 * getter into a {@link Alerts.Readings}); {@link #getters}. Proven on the owner's car for all seven. The write and read numbers differ on purpose, as
 * BYD's own software has them (tone reads 0 on and writes 2 on; lane assist reads 0 off and writes 1 off).
 * Driver monitoring has its own service and is not here.
 */
public final class AlertWire {
    private AlertWire() {}

    /** WRITE numbers for tone, speed-limit warning, cross traffic brake, emergency lane keeping and emergency braking, as the car's own buttons send them. */
    public static final int OFF = 1, ON = 2;
    /** Lane assist: the WRITE number for Off (the read number is 0). */
    public static final int LANE_OFF = 1;

    private static final class Entry {
        final String setter, label;
        final int off, on;
        Entry(String setter, String label, int off, int on) { this.setter = setter; this.label = label; this.off = off; this.on = on; }
    }

    private static final Map<AlertTick.Line, Entry> TABLE = new EnumMap<>(AlertTick.Line.class);
    static {
        // lane assist: Off writes 1; its Restore writes the mode's own number (laneOn), so "on" is Both, what the car came with
        TABLE.put(AlertTick.Line.LANE, new Entry("setLaneAssistType", "lane assist", LANE_OFF, 4));
        TABLE.put(AlertTick.Line.TONE, new Entry("setTsrLitSpdChgSwitchState", "speed-limit tone", OFF, ON));
        TABLE.put(AlertTick.Line.SLW, new Entry("setIntelligentSpeedLimitAlertState", "speed-limit warning", OFF, ON));
        // child detection writes the number it reads: 2 off, 1 Standard, 3 Delay
        TABLE.put(AlertTick.Line.CPD, new Entry("setCpdStatus", "child detection", Alerts.CPD_OFF, Alerts.CPD_ON));
        TABLE.put(AlertTick.Line.FCTB, new Entry("setFrontTrafficBrakeAlertState", "cross traffic brake", OFF, ON));
        TABLE.put(AlertTick.Line.ELKA, new Entry("setEmergencyLaneAssistanceState", "emergency lane keeping", OFF, ON));
        TABLE.put(AlertTick.Line.AEB, new Entry("setAiEmergencyBrakeState", "emergency braking", OFF, ON));
    }

    /** The adapter call that writes this line. */
    public static String setter(AlertTick.Line l) { return TABLE.get(l).setter; }

    /** The number that switches this line off. */
    public static int off(AlertTick.Line l) { return TABLE.get(l).off; }

    /** The number that puts this line back on when nothing says how it was (lane assist: Both, child detection: Standard). */
    public static int on(AlertTick.Line l) { return TABLE.get(l).on; }

    /** The short name the log uses for this line. */
    public static String label(AlertTick.Line l) { return TABLE.get(l).label; }

    /** Lane assist's WRITE number for a mode as it was READ (1 Warning, 2 Prevent, 3 Both): the car's own buttons send 2, 5 and 4. Anything else is Both. */
    public static int laneOn(int readMode) {
        switch (readMode) {
            case 1: return 2;
            case 2: return 5;
            default: return 4;
        }
    }

    /** The getter names, in the order {@link #read} asks them. */
    public static List<String> getters() {
        return Arrays.asList("getLaneAssistType", "getTsrLitSpdChgSwitchState", "getIntelligentSpeedLimitAlert2D5State", "getIntelligentSpeedLimitAlert2B4State",
                "getCpdStatus", "getFrontTrafficBrakeAlertState", "getEmergencyLaneAssistance32FState", "getEmergencyLaneAssistance2F0State", "getAiEmergencyBrakeState");
    }

    /** Ask every getter ({@code get} maps a getter name to the car's int answer, Integer.MIN_VALUE for none) and put each answer in its {@link Alerts.Readings} field. */
    public static void read(ToIntFunction<String> get, Alerts.Readings r) {
        r.lane = get.applyAsInt("getLaneAssistType");
        r.tone = get.applyAsInt("getTsrLitSpdChgSwitchState");
        r.slw2d5 = get.applyAsInt("getIntelligentSpeedLimitAlert2D5State");
        r.slw2b4 = get.applyAsInt("getIntelligentSpeedLimitAlert2B4State");
        r.cpd = get.applyAsInt("getCpdStatus");
        r.fctb = get.applyAsInt("getFrontTrafficBrakeAlertState");
        r.elka32f = get.applyAsInt("getEmergencyLaneAssistance32FState");
        r.elka2f0 = get.applyAsInt("getEmergencyLaneAssistance2F0State");
        r.aeb = get.applyAsInt("getAiEmergencyBrakeState");
    }
}
