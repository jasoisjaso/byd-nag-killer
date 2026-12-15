package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;

/**
 * "Move now": send one Setting's stored value to the car this instant, from the edit screen. The seat and mirrors only move on a reading of the car taken
 * now that says Park, still, door shut; the sunshade is not under that rule (SPEC 4.4). Returns what to tell the driver, in the language in use.
 */
public final class MoveNow {
    private MoveNow() {}

    public static String run(CarBackend car, Setting s, Profile.Entry e) {
        CarState st = car.freshState();
        if (s.movement && !st.movementAllowed()) return Lang.t("panel.move.blocked");   // the sunshade is not under this rule
        try {
            CarBackend.Capability cap = car.capability(s);
            cap.write(new LinkedHashMap<>(e.config));
            return cap.asyncWrite() ? (s.movement ? Lang.t("panel.move.moving.stop") : Lang.t("panel.move.moving")) : Lang.t("panel.move.done");
        } catch (CarBackend.CarException ex) {
            String m = ex.getMessage() == null ? "" : ex.getMessage();
            return Lang.t("panel.move.failed") + (m.isEmpty() ? m : " " + Lang.sentence(Character.toUpperCase(m.charAt(0)) + m.substring(1)));
        }
    }
}
