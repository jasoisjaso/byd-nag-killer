package au.jaso.naglab;

/**
 * Seats: what each front seat is switched to at a car start (fan or heat), and the driver's
 * seat memory. Plain Java, no Android, so the Mac tests cover it.
 *
 * One choice per seat. The car runs a seat's fan or its heater, never both: seen on the owner's
 * car 26 Nov 2026, switching the heat on switched the fan off and the other way round.
 */
final class Seats {
    private Seats() {
    }

    /** A seat's choice, as saved. 0 to 2 are what 0.8.4 to 0.9.1 saved for the fans. */
    static final int OFF = 0, FAN_LOW = 1, FAN_HIGH = 2, HEAT_LOW = 3, HEAT_HIGH = 4, AUTO = 5;
    static final String[] WORDS = {"Off", "Fan low", "Fan high", "Heat low", "Heat high", "Auto"};
    /** Rear seats have heaters only (no fans), reusing the same saved constants. */
    static final int[] REAR_PICKS = {OFF, HEAT_LOW, HEAT_HIGH, AUTO};

    /** Heated steering wheel choice, as saved (Off / Low / Med / High / Auto). */
    static final int WHEEL_OFF = 0, WHEEL_LOW = 1, WHEEL_MED = 2, WHEEL_HIGH = 3, WHEEL_AUTO = 4;
    static final String[] WHEEL_WORDS = {"Off", "Low", "Med", "High", "Auto"};

    /** The wheel choice as 0.10.0-exp3 saved it (0 Off, 1 On, 2 Auto) in today's numbers. That
     *  build only ever sent the car a 2 for On, which is Low now; its Auto was 2, which is Med
     *  now, so the old saved number can't be read as it stands. */
    static int wheelFromExp3(int old) {
        return old == 1 ? WHEEL_LOW : old == 2 ? WHEEL_AUTO : WHEEL_OFF;
    }

    /** Auto mode defaults and bounds (°C). Below heatBelow -> heat, above fanAbove -> fan,
     *  between them -> off. autoLevel is 1 (low) or 2 (high). */
    static final int DEFAULT_HEAT_BELOW = 16, DEFAULT_FAN_ABOVE = 24;
    static final int MIN_TEMP = 5, MAX_TEMP = 35;
    static final int DEFAULT_AUTO_LEVEL = 1;

    static boolean valid(int pick) {
        return pick >= OFF && pick <= AUTO;
    }

    static boolean validRear(int pick) {
        return pick == OFF || pick == HEAT_LOW || pick == HEAT_HIGH || pick == AUTO;
    }

    static boolean validWheel(int pick) {
        return pick >= WHEEL_OFF && pick <= WHEEL_AUTO;
    }

    static boolean isAuto(int pick) {
        return pick == AUTO;
    }

    static boolean isWheelAuto(int pick) {
        return pick == WHEEL_AUTO;
    }

    static boolean heat(int pick) {
        return pick == HEAT_LOW || pick == HEAT_HIGH;
    }

    static int clampTemp(int temp) {
        return Math.max(MIN_TEMP, Math.min(MAX_TEMP, temp));
    }

    static int clampAutoLevel(int level) {
        return level == 2 ? 2 : 1;
    }

    /** Turn a saved choice into what the car should do now (OFF / FAN_* / HEAT_*).
     *  For AUTO: heat below heatBelow, fan above fanAbove, OFF between them, or -1 if
     *  outsideTemp isn't known (NaN). */
    static int resolve(int pick, float outsideTemp, int heatBelow, int fanAbove, int autoLevel) {
        if (!valid(pick)) return OFF;
        if (pick != AUTO) return pick;
        if (Float.isNaN(outsideTemp)) return -1;
        int lvl = clampAutoLevel(autoLevel);
        if (outsideTemp < heatBelow) return lvl == 2 ? HEAT_HIGH : HEAT_LOW;
        if (outsideTemp > fanAbove) return lvl == 2 ? FAN_HIGH : FAN_LOW;
        return OFF;
    }

    /** Rear seat choice resolved for heat only (no fan above fanAbove). -1 if outsideTemp is NaN. */
    static int resolveRear(int pick, float outsideTemp, int heatBelow, int autoLevel) {
        if (!validRear(pick)) return OFF;
        if (pick != AUTO) return pick;
        if (Float.isNaN(outsideTemp)) return -1;
        if (outsideTemp < heatBelow) return clampAutoLevel(autoLevel) == 2 ? HEAT_HIGH : HEAT_LOW;
        return OFF;
    }

    /** Steering wheel choice resolved: WHEEL_OFF / WHEEL_LOW / WHEEL_MED / WHEEL_HIGH, or -1 if
     *  outsideTemp is NaN. Auto heats at the Auto seats' strength (autoLevel 1 low, 2 high). */
    static int resolveWheel(int pick, float outsideTemp, int heatBelow, int autoLevel) {
        if (!validWheel(pick)) return WHEEL_OFF;
        if (pick != WHEEL_AUTO) return pick;
        if (Float.isNaN(outsideTemp)) return -1;
        return outsideTemp < heatBelow ? (clampAutoLevel(autoLevel) == 2 ? WHEEL_HIGH : WHEEL_LOW) : WHEEL_OFF;
    }

    /** Whether the car has the part, from what its heater getter answers: 0 = not fitted (it
     *  answers 0 for the rear seats and the wheel on a car without them, and 1 = off on a car
     *  with them), anything it can't answer = not known yet. 1 fitted, -1 not, 0 not known. */
    static int fitted(int raw, int highest) {
        if (raw == 0) return -1;
        return raw >= 1 && raw <= highest ? 1 : 0;
    }

    /** The row on the Start-up page that opens the rear seats and steering wheel box: named for
     *  what the car has. null = the car has neither, no row. */
    static String extrasTitle(boolean rear, boolean wheel) {
        return rear && wheel ? Words.t("pure_seats_extras_both") : rear ? Words.t("pure_seats_extras_rear")
                : wheel ? Words.t("pure_seats_extras_wheel") : null;
    }

    /** What is set for them, for that row. */
    static String extrasSummary(boolean rear, boolean wheel, int rearLeft, int rearRight, int wheelPick) {
        StringBuilder s = new StringBuilder();
        if (rear && validRear(rearLeft) && rearLeft != OFF) appendPart(s, Words.f("pure_seats_part_left", inWord(rearLeft)));
        if (rear && validRear(rearRight) && rearRight != OFF) appendPart(s, Words.f("pure_seats_part_right", inWord(rearRight)));
        if (wheel && validWheel(wheelPick) && wheelPick != WHEEL_OFF) appendPart(s, Words.f("pure_seats_part_wheel", inWheelWord(wheelPick)));
        return s.length() == 0 ? Words.t("off") : s.toString();
    }

    // WORDS and WHEEL_WORDS stay English (the logs use them, and they're built when the class
    // loads, before the app has picked a language). On screen, use these.

    /** A seat choice as a button says it ("Fan low"). */
    static String word(int pick) {
        switch (pick) {
            case FAN_LOW: return Words.t("pure_seats_fan_low");
            case FAN_HIGH: return Words.t("pure_seats_fan_high");
            case HEAT_LOW: return Words.t("pure_seats_heat_low");
            case HEAT_HIGH: return Words.t("pure_seats_heat_high");
            case AUTO: return Words.t("pure_seats_auto");
            default: return Words.t("off");
        }
    }

    /** A wheel choice as a button says it ("Med"). */
    static String wheelWord(int pick) {
        switch (pick) {
            case WHEEL_LOW: return Words.t("pure_wheel_low");
            case WHEEL_MED: return Words.t("pure_wheel_med");
            case WHEEL_HIGH: return Words.t("pure_wheel_high");
            case WHEEL_AUTO: return Words.t("pure_seats_auto");
            default: return Words.t("off");
        }
    }

    /** A seat choice inside a sentence ("Driver fan low"). Never Off: an off seat isn't listed. */
    private static String inWord(int pick) {
        switch (pick) {
            case FAN_LOW: return Words.t("pure_seats_in_fan_low");
            case FAN_HIGH: return Words.t("pure_seats_in_fan_high");
            case HEAT_LOW: return Words.t("pure_seats_in_heat_low");
            case HEAT_HIGH: return Words.t("pure_seats_in_heat_high");
            default: return Words.t("pure_seats_in_auto");
        }
    }

    private static String inWheelWord(int pick) {
        switch (pick) {
            case WHEEL_LOW: return Words.t("pure_wheel_in_low");
            case WHEEL_MED: return Words.t("pure_wheel_in_med");
            case WHEEL_HIGH: return Words.t("pure_wheel_in_high");
            default: return Words.t("pure_seats_in_auto");
        }
    }

    /** Steering wheel heating reading from the car: state (1 off, 2 on) and gear (1 low, 2 med, 3 high).
     *  Returns WHEEL_OFF..WHEEL_HIGH, or -1 if no reading. */
    static int wheelState(int stateRaw, int gearRaw) {
        if (stateRaw == 1) return WHEEL_OFF;
        if (stateRaw == 2) {
            if (gearRaw >= 1 && gearRaw <= 3) return gearRaw;
            return WHEEL_HIGH;   // on, car without 3-level gear defaults to high/on
        }
        return -1;
    }

    /** What the car wants written to setSteeringWheelHeatingState: 1 off, 2 on. */
    static int wheelWriteState(int level) {
        return level == WHEEL_OFF ? 1 : 2;
    }

    /** What the car wants written to setSteeringWheelHeatingGear: 1 low, 2 med, 3 high (0 = don't send). */
    static int wheelWriteGear(int level) {
        if (level == WHEEL_LOW) return 1;
        if (level == WHEEL_MED) return 2;
        if (level == WHEEL_HIGH) return 3;
        return 0;
    }

    /** The level inside a choice: 0 off, 1 low, 2 high. */
    static int pickLevel(int pick) {
        if (pick == FAN_LOW || pick == HEAT_LOW) return 1;
        if (pick == FAN_HIGH || pick == HEAT_HIGH) return 2;
        return 0;
    }

    /** A fan or heat reading from the car (1 off, 2 low, 3 high) as a level 0 to 2, -1 = no reading. */
    static int level(int raw) {
        return raw >= 1 && raw <= 3 ? raw - 1 : -1;
    }

    /** What the car wants written for a level: 1 high, 2 low, 3 off (the reverse of its reading). */
    static int write(int level) {
        return level == 2 ? 1 : level == 1 ? 2 : 3;
    }

    /** What a seat is doing now, as a choice, from its fan level and heat level (-1 = no
     *  reading). -1 only when neither could be read. */
    static int now(int fan, int heat) {
        if (heat > 0) return heat == 2 ? HEAT_HIGH : HEAT_LOW;
        if (fan > 0) return fan == 2 ? FAN_HIGH : FAN_LOW;
        return fan < 0 && heat < 0 ? -1 : OFF;
    }

    /** The line under "Seats" on the main screen. */
    static String summary(int driver, int passenger) {
        return summary(driver, passenger, DEFAULT_HEAT_BELOW, DEFAULT_FAN_ABOVE);
    }

    /** What Auto does right now, for the Seats box: the outside reading and the outcome in words. */
    static String autoNow(float outside, int heatBelow, int fanAbove, int autoLevel) {
        if (Float.isNaN(outside)) return Words.t("pure_no_outside_temp");
        int t = Math.round(outside);
        int want = resolve(AUTO, outside, heatBelow, fanAbove, autoLevel);
        boolean high = clampAutoLevel(autoLevel) == 2;
        if (heat(want)) return high ? Words.f("pure_seats_auto_heat_high", t) : Words.f("pure_seats_auto_heat_low", t);
        if (want != OFF) return high ? Words.f("pure_seats_auto_fan_high", t) : Words.f("pure_seats_auto_fan_low", t);
        return Words.f("pure_seats_auto_between", t);
    }

    /** The line under "Seats" on the main screen, with the auto temperature thresholds when Auto is picked. */
    static String summary(int driver, int passenger, int heatBelow, int fanAbove) {
        return summary(driver, passenger, OFF, OFF, WHEEL_OFF, heatBelow, fanAbove);
    }

    /** Full summary including rear heated seats and heated steering wheel when picked. */
    static String summary(int driver, int passenger, int rearLeft, int rearRight, int wheel,
                          int heatBelow, int fanAbove) {
        boolean d = valid(driver) && driver != OFF, p = valid(passenger) && passenger != OFF;
        boolean rl = validRear(rearLeft) && rearLeft != OFF, rr = validRear(rearRight) && rearRight != OFF;
        boolean w = validWheel(wheel) && wheel != WHEEL_OFF;
        if (!d && !p && !rl && !rr && !w) return Words.t("pure_seats_none");
        StringBuilder s = new StringBuilder();
        if (d) appendPart(s, Words.f("pure_seats_part_driver", inWord(driver)));
        if (p) appendPart(s, Words.f("pure_seats_part_passenger", inWord(passenger)));
        if (rl) appendPart(s, Words.f("pure_seats_part_rear_left", inWord(rearLeft)));
        if (rr) appendPart(s, Words.f("pure_seats_part_rear_right", inWord(rearRight)));
        if (w) appendPart(s, Words.f("pure_seats_part_wheel", inWheelWord(wheel)));
        boolean frontAuto = driver == AUTO || passenger == AUTO;
        boolean heatOnlyAuto = rearLeft == AUTO || rearRight == AUTO || wheel == WHEEL_AUTO;
        if (frontAuto) return Words.f("pure_seats_summary_auto", s.toString(), heatBelow, fanAbove);
        if (heatOnlyAuto) return Words.f("pure_seats_summary_heat_auto", s.toString(), heatBelow);
        return Words.f("pure_seats_summary", s.toString());
    }

    private static void appendPart(StringBuilder s, String part) {
        if (s.length() > 0) s.append(" · ");
        s.append(part);
    }

    // ---- Seat memory: the car's own saved positions for the driver's seat.

    /** The car's Position 1 and Position 2. */
    static boolean slot(int slot) {
        return slot == 1 || slot == 2;
    }

    static final int GEAR_PARK = 1;

    /** The seat is only moved with the car in Park and standing still. */
    static boolean mayMove(int gear, float speed) {
        return gear == GEAR_PARK && !(speed > 0.5f);
    }

    /** A second recall STOPS a moving seat (the car treats it like touching a seat switch, seen
     *  8 Dec), so none within this of the last one. */
    static final long RECALL_GAP_MS = 2_000;
    static final int RECALL_GO = 0, RECALL_TOO_SOON = 1, RECALL_MOVING = 2;

    /** May a recall go now? lastSent = when the last went (elapsedRealtime, 0 none); a and b =
     *  the seat's position read twice, a moment apart (NaN = the car didn't say). Changing
     *  positions = still moving (ours or the seat switch), so wait. Unreadable positions leave
     *  only the gap. */
    static int recallGate(long now, long lastSent, float a, float b) {
        if (lastSent > 0 && now >= lastSent && now - lastSent < RECALL_GAP_MS) return RECALL_TOO_SOON;
        if (!Float.isNaN(a) && !Float.isNaN(b) && a != b) return RECALL_MOVING;
        return RECALL_GO;
    }

    static final int MOVED = 0, STAYED = 1, MOVE_UNKNOWN = 2;

    /** What the positions read back say, before the recall and once it has had time to run. */
    static int moveResult(float before, float after) {
        if (Float.isNaN(before) || Float.isNaN(after)) return MOVE_UNKNOWN;
        return before != after ? MOVED : STAYED;
    }

    // ---- "Only when someone's sitting there" (issue #17, PR #16) ----

    static final int SEAT_PASSENGER = 0, SEAT_REAR_LEFT = 1, SEAT_REAR_RIGHT = 2;

    /** "Only when someone's in it" is on and the car last said this seat is empty: whatever asks
     *  for the seat (a pick, new Auto temperatures, a car start) gets Off. Unknown = no hold. */
    static boolean holdOff(boolean occOnly, int known) {
        return occOnly && known == 0;
    }

    /** What a car start does with a passenger or rear seat that has a pick. */
    static final int START_GO = 0, START_SKIP = 1, START_WAIT = 2;
    /** Looks a start waits for the car to say whether someone is in the seat. */
    static final int START_WAIT_LOOKS = 3;

    /** With "Only when someone's in it" on: an empty seat is skipped (someone sitting down
     *  switches it on later), and while the car hasn't said yet the start waits a few looks
     *  rather than heat an empty seat. A car that never says gets the seat switched on, the
     *  same as with the switch off. */
    static int startHold(boolean occOnly, int known, int looksSoFar) {
        if (!occOnly || known == 1) return START_GO;
        if (known == 0) return START_SKIP;
        return looksSoFar < START_WAIT_LOOKS ? START_WAIT : START_GO;
    }

    /** The car's seat answer (setting 75/76/77) as 1 someone there, 0 empty, -1 unknown. */
    static int taken(int raw) {
        if (raw == 2) return 1;
        if (raw == 1) return 0;
        return -1;
    }

    /** What to do with a seat from its "someone there?" answer: the pick (someone sat down),
     *  OFF (empty), or -1 = leave the seat alone.
     *  On: only a real empty -> taken change. The first reading after a start or an app restart
     *  is not someone sitting down, so a seat switched off by hand stays off.
     *  Off: someone got out, or the FIRST known reading says empty (prev -1), so a fan or heat
     *  left running from before the app started goes off too (#17, CRCinAU after an update).
     *  An unknown reading never switches anything. */
    static int occupancyAction(int prevOcc, int curOcc, int resolvedPick) {
        if (curOcc == 1 && prevOcc == 0) {
            return resolvedPick > OFF ? resolvedPick : -1;
        }
        if (curOcc == 0 && prevOcc != 0) {
            return OFF;
        }
        return -1;
    }
}
