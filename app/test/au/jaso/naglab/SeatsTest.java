package au.jaso.naglab;

/** Seat fans, seat heat and the seat memory: the values come from the owner's car, 8 and 26 Nov 2026. */
public class SeatsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        // What the car reads: 1 off, 2 low, 3 high (fans 354/462, heat 346/459).
        check(Seats.level(1) == 0 && Seats.level(2) == 1 && Seats.level(3) == 2, "the car reads 1 off, 2 low, 3 high");
        check(Seats.level(0) == -1 && Seats.level(4) == -1 && Seats.level(Integer.MIN_VALUE) == -1,
                "anything else is no reading");
        // What the car wants written: the reverse, 1 high, 2 low, 3 off (fans 358/359, heat 350/351).
        check(Seats.write(2) == 1 && Seats.write(1) == 2 && Seats.write(0) == 3, "the car is written 1 high, 2 low, 3 off");

        // One choice per seat: the car runs the fan or the heater, never both (26 Nov: heat low
        // switched the fan off, fan low switched the heat off).
        check(!Seats.heat(Seats.OFF) && !Seats.heat(Seats.FAN_LOW) && !Seats.heat(Seats.FAN_HIGH)
                && Seats.heat(Seats.HEAT_LOW) && Seats.heat(Seats.HEAT_HIGH), "which choices are heat");
        check(Seats.pickLevel(Seats.OFF) == 0 && Seats.pickLevel(Seats.FAN_LOW) == 1 && Seats.pickLevel(Seats.FAN_HIGH) == 2
                && Seats.pickLevel(Seats.HEAT_LOW) == 1 && Seats.pickLevel(Seats.HEAT_HIGH) == 2, "the level inside a choice");
        // Choices saved by 0.8.4 to 0.9.1 (0 off, 1 low, 2 high, fans only) mean the same thing now.
        check(Seats.OFF == 0 && Seats.FAN_LOW == 1 && Seats.FAN_HIGH == 2, "an older version's saved fan choice still means the same");
        check(Seats.valid(0) && Seats.valid(4) && Seats.valid(Seats.AUTO) && !Seats.valid(6) && !Seats.valid(-1),
                "only the six choices are valid");
        check(Seats.isAuto(Seats.AUTO) && !Seats.isAuto(Seats.OFF) && !Seats.isAuto(Seats.HEAT_LOW), "isAuto");

        // Auto mode: below heatBelow -> heat, above fanAbove -> fan, between -> off, NaN -> -1.
        check(Seats.resolve(Seats.FAN_HIGH, 10f, 16, 24, 1) == Seats.FAN_HIGH, "non-auto passes through");
        check(Seats.resolve(Seats.OFF, 10f, 16, 24, 1) == Seats.OFF, "off passes through");
        check(Seats.resolve(99, 10f, 16, 24, 1) == Seats.OFF, "invalid choice resolves to off");
        check(Seats.resolve(Seats.AUTO, Float.NaN, 16, 24, 1) == -1, "auto with no temp reading waits");
        check(Seats.resolve(Seats.AUTO, 15.5f, 16, 24, 1) == Seats.HEAT_LOW, "below heatBelow -> heat low");
        check(Seats.resolve(Seats.AUTO, 12.0f, 16, 24, 2) == Seats.HEAT_HIGH, "below heatBelow (high) -> heat high");
        check(Seats.resolve(Seats.AUTO, 24.5f, 16, 24, 1) == Seats.FAN_LOW, "above fanAbove -> fan low");
        check(Seats.resolve(Seats.AUTO, 30.0f, 16, 24, 2) == Seats.FAN_HIGH, "above fanAbove (high) -> fan high");
        check(Seats.resolve(Seats.AUTO, 16.0f, 16, 24, 1) == Seats.OFF, "at heatBelow -> off");
        check(Seats.resolve(Seats.AUTO, 20.0f, 16, 24, 2) == Seats.OFF, "between thresholds -> off");
        check(Seats.resolve(Seats.AUTO, 24.0f, 16, 24, 1) == Seats.OFF, "at fanAbove -> off");
        check(Seats.clampTemp(0) == Seats.MIN_TEMP && Seats.clampTemp(50) == Seats.MAX_TEMP
                && Seats.clampTemp(18) == 18, "clampTemp bounds");
        check(Seats.clampAutoLevel(1) == 1 && Seats.clampAutoLevel(2) == 2 && Seats.clampAutoLevel(9) == 1,
                "clampAutoLevel");

        // What a seat is doing now, from its fan reading and its heat reading.
        check(Seats.now(0, 0) == Seats.OFF, "fan off and heat off is Off");
        check(Seats.now(1, 0) == Seats.FAN_LOW && Seats.now(2, 0) == Seats.FAN_HIGH, "fan on");
        check(Seats.now(0, 1) == Seats.HEAT_LOW && Seats.now(0, 2) == Seats.HEAT_HIGH, "heat on");
        check(Seats.now(-1, -1) == -1, "no reading from either is unknown");
        check(Seats.now(2, -1) == Seats.FAN_HIGH && Seats.now(0, -1) == Seats.OFF,
                "a car with no heat reading still shows its fan");
        check(Seats.now(-1, 2) == Seats.HEAT_HIGH, "a car with no fan reading still shows its heat");

        // The row under "Seats" on the main screen.
        check("Not switched on at start.".equals(Seats.summary(Seats.OFF, Seats.OFF)), "nothing picked");
        check("Driver fan low · Passenger heat high, at every start."
                .equals(Seats.summary(Seats.FAN_LOW, Seats.HEAT_HIGH)), "both seats picked");
        check("Driver heat low, at every start.".equals(Seats.summary(Seats.HEAT_LOW, Seats.OFF)), "driver only");
        check("Passenger fan high, at every start.".equals(Seats.summary(Seats.OFF, Seats.FAN_HIGH)), "passenger only");
        // The "now" line in the Seats box (owner, 28 Nov: 24°C outside with Fan above 24 looked broken).
        check("It's 24°C outside, in between, so Auto seats stay off.".equals(Seats.autoNow(24f, 16, 24, 1)),
                "at the fan temperature exactly: says it stays off and why");
        check("It's 24°C outside, so Auto seats get the fan on high.".equals(Seats.autoNow(24f, 16, 22, 2)),
                "above Fan above: fan, with the level");
        check("It's 9°C outside, so Auto seats get the heat on low.".equals(Seats.autoNow(9f, 16, 24, 1)),
                "below Heat below: heat");
        check(Seats.autoNow(Float.NaN, 16, 24, 1).startsWith("The car hasn't given"), "no reading yet");
        check("Driver auto (heat below 16°C, fan above 24°C), at every start."
                .equals(Seats.summary(Seats.AUTO, Seats.OFF, 16, 24)), "driver auto summary");
        check("Driver auto · Passenger auto (heat below 15°C, fan above 25°C), at every start."
                .equals(Seats.summary(Seats.AUTO, Seats.AUTO, 15, 25)), "both auto summary");
        check("Not switched on at start.".equals(Seats.summary(9, -3)), "a rubbish saved value counts as Off");

        // Rear heated seats (heat only, no fans) and heated steering wheel (Off / On / Auto).
        check(Seats.validRear(Seats.OFF) && Seats.validRear(Seats.HEAT_LOW)
                && Seats.validRear(Seats.HEAT_HIGH) && Seats.validRear(Seats.AUTO)
                && !Seats.validRear(Seats.FAN_LOW) && !Seats.validRear(Seats.FAN_HIGH), "rear seat choices");
        check(Seats.resolveRear(Seats.AUTO, 12f, 16, 1) == Seats.HEAT_LOW, "rear auto cold -> heat low");
        check(Seats.resolveRear(Seats.AUTO, 12f, 16, 2) == Seats.HEAT_HIGH, "rear auto cold high -> heat high");
        check(Seats.resolveRear(Seats.AUTO, 30f, 16, 2) == Seats.OFF, "rear auto hot -> off (no fan)");
        check(Seats.resolveRear(Seats.AUTO, Float.NaN, 16, 1) == -1, "rear auto no temp -> wait");
        check(Seats.validWheel(Seats.WHEEL_OFF) && Seats.validWheel(Seats.WHEEL_LOW)
                && Seats.validWheel(Seats.WHEEL_MED) && Seats.validWheel(Seats.WHEEL_HIGH)
                && Seats.validWheel(Seats.WHEEL_AUTO) && !Seats.validWheel(5), "wheel choices");
        check(Seats.resolveWheel(Seats.WHEEL_MED, 30f, 16, 1) == Seats.WHEEL_MED, "wheel med passes through");
        check(Seats.wheelFromExp3(0) == Seats.WHEEL_OFF && Seats.wheelFromExp3(1) == Seats.WHEEL_LOW
                && Seats.wheelFromExp3(2) == Seats.WHEEL_AUTO && Seats.wheelFromExp3(9) == Seats.WHEEL_OFF,
                "a wheel choice saved by 0.10.0-exp3 (Off / On / Auto) keeps its meaning: On is Low, Auto stays Auto");
        check(Seats.resolveWheel(Seats.WHEEL_AUTO, 12f, 16, 1) == Seats.WHEEL_LOW, "wheel auto cold low -> low");
        check(Seats.resolveWheel(Seats.WHEEL_AUTO, 12f, 16, 2) == Seats.WHEEL_HIGH, "wheel auto cold high -> high");
        check(Seats.resolveWheel(Seats.WHEEL_AUTO, 16f, 16, 2) == Seats.WHEEL_OFF, "wheel auto at threshold -> off");
        check(Seats.resolveWheel(Seats.WHEEL_AUTO, Float.NaN, 16, 1) == -1, "wheel auto no temp -> wait");
        check(Seats.wheelState(1, -1) == Seats.WHEEL_OFF && Seats.wheelState(2, 1) == Seats.WHEEL_LOW
                && Seats.wheelState(2, 2) == Seats.WHEEL_MED && Seats.wheelState(2, 3) == Seats.WHEEL_HIGH
                && Seats.wheelState(2, -1) == Seats.WHEEL_HIGH && Seats.wheelState(0, -1) == -1, "wheelState mapping");
        check(Seats.wheelWriteState(Seats.WHEEL_OFF) == 1 && Seats.wheelWriteState(Seats.WHEEL_LOW) == 2
                && Seats.wheelWriteState(Seats.WHEEL_MED) == 2 && Seats.wheelWriteState(Seats.WHEEL_HIGH) == 2,
                "wheelWriteState mapping");
        check(Seats.wheelWriteGear(Seats.WHEEL_OFF) == 0 && Seats.wheelWriteGear(Seats.WHEEL_LOW) == 1
                && Seats.wheelWriteGear(Seats.WHEEL_MED) == 2 && Seats.wheelWriteGear(Seats.WHEEL_HIGH) == 3,
                "wheelWriteGear mapping");
        check("Rear left auto · Wheel auto (heat below 16°C), at every start."
                .equals(Seats.summary(Seats.OFF, Seats.OFF, Seats.AUTO, Seats.OFF, Seats.WHEEL_AUTO, 16, 24)),
                "heat-only auto summary omits fan threshold");
        check("Driver auto · Rear right heat low · Wheel med (heat below 16°C, fan above 24°C), at every start."
                .equals(Seats.summary(Seats.AUTO, Seats.OFF, Seats.OFF, Seats.HEAT_LOW, Seats.WHEEL_MED, 16, 24)),
                "combined front, rear, and wheel summary");

        // Which cars show them. The owner's AU Premium answers 0 for both rear seats and the wheel
        // (every snapshot, Nov 2026); a car with them answers 1 = off (@m1ckyb's, 29 Nov 2026).
        check(Seats.fitted(0, 3) == -1 && Seats.fitted(0, 4) == -1, "the car answers 0: not fitted");
        check(Seats.fitted(1, 3) == 1 && Seats.fitted(3, 3) == 1 && Seats.fitted(4, 4) == 1, "off, low, med, high: fitted");
        check(Seats.fitted(Integer.MIN_VALUE, 3) == 0 && Seats.fitted(-1, 4) == 0 && Seats.fitted(7, 3) == 0,
                "no answer or something odd: not known yet");
        check(Seats.extrasTitle(false, false) == null, "a car with neither gets no row");
        check("Rear seats and steering wheel".equals(Seats.extrasTitle(true, true))
                && "Rear seat heat".equals(Seats.extrasTitle(true, false))
                && "Steering wheel heat".equals(Seats.extrasTitle(false, true)), "the row is named for what the car has");
        check("Off".equals(Seats.extrasSummary(true, true, Seats.OFF, Seats.OFF, Seats.WHEEL_OFF)), "nothing picked: Off");
        check("Left heat low · Right auto · Wheel high".equals(
                Seats.extrasSummary(true, true, Seats.HEAT_LOW, Seats.AUTO, Seats.WHEEL_HIGH)), "what's picked, in a line");
        check("Wheel auto".equals(Seats.extrasSummary(false, true, Seats.HEAT_LOW, Seats.OFF, Seats.WHEEL_AUTO)),
                "a car with only the wheel doesn't mention the seats");

        // Seat memory: the car's Position 1 and Position 2. Only with the car in Park and standing still.
        check(Seats.slot(1) && Seats.slot(2) && !Seats.slot(0) && !Seats.slot(3), "positions 1 and 2 only");
        check(Seats.mayMove(1, 0f), "in Park and stopped: the seat may move");
        check(!Seats.mayMove(4, 0f) && !Seats.mayMove(2, 0f) && !Seats.mayMove(3, 0f), "not in Drive, Reverse or Neutral");
        check(!Seats.mayMove(1, 3f), "not while the car is rolling");
        check(!Seats.mayMove(-1, 0f), "not when the gear can't be read");
        check(Seats.mayMove(1, Float.NaN), "in Park with no speed reading is still Park");

        // A second recall stops a moving seat (seen on the car 8 Dec; the other project's #2018
        // too): none within 2 s of the last, none while the positions are still changing.
        long t = 100_000;
        check(Seats.recallGate(t, 0, 512f, 512f) == Seats.RECALL_GO, "first recall, seat still: go");
        check(Seats.recallGate(t + 1_999, t, 512f, 512f) == Seats.RECALL_TOO_SOON, "1.999 s after the last: not yet");
        check(Seats.recallGate(t + 2_000, t, 512f, 512f) == Seats.RECALL_GO, "2 s after the last, seat still: go");
        check(Seats.recallGate(t + 30_000, t, 512f, 518f) == Seats.RECALL_MOVING, "positions changing: the seat is moving, wait");
        check(Seats.recallGate(t + 30_000, 0, 500f, 498f) == Seats.RECALL_MOVING, "moving by hand, no recall of ours: still wait");
        check(Seats.recallGate(t + 30_000, t, Float.NaN, 512f) == Seats.RECALL_GO
                && Seats.recallGate(t + 30_000, t, 512f, Float.NaN) == Seats.RECALL_GO,
                "positions can't be read: only the 2 s gap holds it back");
        check(Seats.recallGate(t + 500, t, Float.NaN, Float.NaN) == Seats.RECALL_TOO_SOON, "unreadable and too soon: too soon");
        check(Seats.recallGate(5_000, 9_000, 512f, 512f) == Seats.RECALL_GO, "a last recall in the future (clock reset): go");

        // "Moved" only from positions read back, never from the car's reply to the command.
        check(Seats.moveResult(512f, 530f) == Seats.MOVED, "positions changed: moved");
        check(Seats.moveResult(512f, 512f) == Seats.STAYED, "same positions: didn't move");
        check(Seats.moveResult(Float.NaN, 530f) == Seats.MOVE_UNKNOWN && Seats.moveResult(512f, Float.NaN) == Seats.MOVE_UNKNOWN,
                "a position that can't be read: unknown, not moved");

        // Dynamic seat occupancy & seatbelt edge transitions
        check(Seats.taken(2) == 1 && Seats.taken(1) == 0 && Seats.taken(0) == -1
                && Seats.taken(Integer.MIN_VALUE) == -1, "taken: 2 someone, 1 empty, else unknown");
        check(Seats.occupancyAction(0, 1, Seats.FAN_HIGH) == Seats.FAN_HIGH,
                "someone sitting down turns the seat on");
        check(Seats.occupancyAction(-1, 1, Seats.FAN_HIGH) == -1,
                "first reading after a mid-drive restart is not someone sitting down");
        check(Seats.occupancyAction(0, 1, Seats.OFF) == -1 && Seats.occupancyAction(0, 1, -1) == -1,
                "Auto in its dead band or no temperature yet: leave it");
        check(Seats.occupancyAction(1, -1, Seats.FAN_HIGH) == -1,
                "an unknown reading never switches a seat off");
        check(Seats.holdOff(true, 0) && !Seats.holdOff(true, 1) && !Seats.holdOff(true, -1) && !Seats.holdOff(false, 0),
                "an empty seat is held off only with the switch on and a known empty reading (#17: new Auto temps)");
        check(Seats.occupancyAction(-1, 0, Seats.FAN_HIGH) == Seats.OFF,
                "first look says empty: a fan left running from before goes off (#17)");
        check(Seats.occupancyAction(0, 0, Seats.HEAT_LOW) == -1,
                "still empty: nothing more is sent");
        check(Seats.occupancyAction(1, 1, Seats.FAN_HIGH) == -1,
                "staying buckled leaves manual adjustments alone");
        check(Seats.occupancyAction(1, 0, Seats.FAN_HIGH) == Seats.OFF,
                "unplugging turns seat OFF");
        check(Seats.occupancyAction(0, 0, Seats.FAN_HIGH) == -1,
                "staying empty does nothing");
        // A car start with the switch on
        check(Seats.startHold(false, 0, 0) == Seats.START_GO && Seats.startHold(false, -1, 0) == Seats.START_GO,
                "switch off: a start never waits on who's sitting where");
        check(Seats.startHold(true, 1, 0) == Seats.START_GO, "someone in the seat at start: on");
        check(Seats.startHold(true, 0, 0) == Seats.START_SKIP && Seats.startHold(true, 0, 3) == Seats.START_SKIP,
                "empty at start: skipped, however many looks");
        check(Seats.startHold(true, -1, 0) == Seats.START_WAIT && Seats.startHold(true, -1, 2) == Seats.START_WAIT,
                "the car hasn't said yet: wait, don't heat a seat that may be empty");
        check(Seats.startHold(true, -1, Seats.START_WAIT_LOOKS) == Seats.START_GO,
                "a car that never says: on after a few looks, as with the switch off");

        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("SeatsTest: all passed");
    }
}
