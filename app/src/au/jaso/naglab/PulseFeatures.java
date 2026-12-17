package au.jaso.naglab;

import java.util.List;
import java.util.Locale;

/**
 * Pure-Java logic for BYD Pulse-exclusive in-car features:
 * - Regenerative braking level at car start (Off / Standard / High)
 * - Live telemetry formatting (TPMS tyre pressures, drive mode, regen, 12V)
 */
final class PulseFeatures {
    private PulseFeatures() {
    }

    /** Saved "Regen at start" choices: 0 = leave alone, 1 = Standard, 2 = High. */
    static final int REGEN_OFF = 0, REGEN_STANDARD = 1, REGEN_HIGH = 2;
    static final String[] REGEN_WORDS = {"Off", "Standard", "High"};

    /** Tailgate voiceCtlBackDoor codes (proven on Sealion 7 DiLink 5). */
    static final int TAILGATE_OPEN = 1, TAILGATE_STOP = 2, TAILGATE_CLOSE = 3;

    /** Sunshade quick actions. */
    static final int SHADE_OPEN = 1, SHADE_CLOSE = 2, SHADE_HALF = 3, SHADE_STOP = 4;

    /** Tailgate Open and Close only go to the car in Park. Stop always goes: a moving tailgate
     *  has to be stoppable in any gear. */
    static boolean parkOnlyTailgate(int code) {
        return code != TAILGATE_STOP;
    }

    /** What the car reads after a write, against what was asked. The car's reply to a write
     *  doesn't say whether it took it, so the reading is the only answer there is. */
    static final int UNREAD = -1, NOT_TAKEN = 0, TOOK = 1;

    /** Windows: asked for closed (0) or open (anything above), against the percent read back. */
    static int windowsTook(int askedPct, int readPct) {
        if (readPct < 0) return UNREAD;
        return (askedPct > 0) == (readPct > 0) ? TOOK : NOT_TAKEN;
    }

    /** Tailgate: Open or Close against the state read back (1 open, 0 closed, -1 unknown).
     *  Stop has no state to check. */
    static int tailgateTook(int code, int readState) {
        if (code == TAILGATE_STOP || readState < 0) return UNREAD;
        return (code == TAILGATE_OPEN) == (readState == 1) ? TOOK : NOT_TAKEN;
    }

    /** Drive mode (0 Normal .. 3 Snow) against the mode read back. */
    static int driveModeTook(int asked, int read) {
        if (read < 0) return UNREAD;
        return asked == read ? TOOK : NOT_TAKEN;
    }

    static boolean validRegen(int pick) {
        return pick >= REGEN_OFF && pick <= REGEN_HIGH;
    }

    static String regenLabel(int raw) {
        if (raw == 1) return "Standard";
        if (raw == 2) return "High";
        return "—";
    }

    static String driveModeLabel(int raw) {
        switch (raw) {
            case 0: return "Normal";
            case 1: return "Eco";
            case 2: return "Sport";
            case 3: return "Snow";
            default: return "—";
        }
    }

    /** Cycle Drive Mode: Normal (0) -> Eco (1) -> Sport (2) -> Snow (3) -> Normal (0). */
    static int nextDriveMode(int cur) {
        if (cur < 0 || cur > 3) return 0;
        return (cur + 1) % 4;
    }

    /** Convert BYD TPMS raw float (tenths of PSI 330..650, kPa 100..329, PSI 15..99, bar 0.8..6.0) to PSI. */
    static float tyrePsi(float raw) {
        if (Float.isNaN(raw) || raw <= 0f || raw > 650f) return Float.NaN;
        if (raw >= 330f) return raw / 10f;
        if (raw >= 100f) return raw * 0.145038f;
        if (raw >= 15f) return raw;
        if (raw >= 0.8f && raw <= 6.0f) return raw * 14.5038f;
        return Float.NaN;
    }

    /** Tyre alert level: 0 = normal, 1 = amber warning (<36 PSI or >3 PSI below highest tyre),
     *  2 = red critical (<32 PSI or >6 PSI below highest tyre). */
    static int tyreAlertLevel(float psi, float[] allPsi) {
        if (Float.isNaN(psi) || psi <= 0f) return 0;
        float maxOther = Float.NaN;
        if (allPsi != null) {
            for (float p : allPsi) {
                if (!Float.isNaN(p) && p > 0f && (Float.isNaN(maxOther) || p > maxOther)) {
                    maxOther = p;
                }
            }
        }
        float drop = Float.isNaN(maxOther) ? 0f : (maxOther - psi);
        if (psi < 32f || drop >= 6f) return 2;
        if (psi < 36f || drop >= 3f) return 1;
        return 0;
    }

    /** Format charging ETA minutes ("1h 25m", "38 min", or ""). */
    static String formatEta(int minutes) {
        if (minutes <= 0) return "";
        if (minutes < 60) return minutes + " min";
        int h = minutes / 60, m = minutes % 60;
        return m == 0 ? (h + "h") : (h + "h " + m + "m");
    }

    /** Compact single-line summary for the Launcher Current Trip strip. */
    static String formatTripStrip(Trips.Trip t) {
        if (t == null || t.km < 0.1f) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "TRIP  ·  %.1f km", t.km));
        if (t.kwh > 0.05f && t.km >= 0.5f) {
            float eff = t.kwh * 100f / t.km;
            if (eff > 3f && eff < 80f) {
                sb.append(String.format(Locale.US, "  ·  %.1f kWh/100km", eff));
            }
        }
        if (t.min > 0) sb.append("  ·  ").append(t.min).append(" min");
        return sb.toString();
    }

    /** Format a TPMS float reading (tenths of PSI 330..650, kPa 100..329, PSI 15..99, or bar 0.8..6.0) as PSI. */
    static String tyreText(float raw) {
        if (Float.isNaN(raw) || raw <= 0f || raw > 650f) return "—";
        if (raw >= 330f) {
            return String.format(Locale.US, "%.1f PSI", raw / 10f);
        }
        if (raw >= 100f) {
            int psi = Math.round(raw * 0.145038f);
            return psi + " PSI";
        }
        if (raw >= 15f) {
            return Math.round(raw) + " PSI";
        }
        if (raw >= 0.8f && raw <= 6.0f) {
            int psi = Math.round(raw * 14.5038f);
            return psi + " PSI";
        }
        return "—";
    }

    static String voltage12vLabel(int raw) {
        return voltage12vLabel(raw, 0);
    }

    static String voltage12vLabel(int raw, int undervoltage) {
        if (undervoltage == 2) return "Low";
        if (raw == 0) return "Low";
        if (raw == 1) return "Normal";
        if (raw == 2) return "High";
        return raw > 0 ? String.valueOf(raw) : "—";
    }

    /** Sanitize BYD ICarBodyService.getEnginePower raw kW (-250..+450); filler sentinels become NaN. */
    static float sanitizePowerKw(int raw) {
        if (raw < -250 || raw > 450) return Float.NaN;
        return raw;
    }

    /** Format live traction/regen kW for the cockpit meter (negative = regen, positive = usage). */
    static String powerKwText(float kw) {
        if (Float.isNaN(kw)) return "— kW";
        int r = Math.round(kw);
        if (r > 0) return "+" + r + " kW";
        if (r < 0) return r + " kW";
        return "0 kW";
    }

    /** Immutable-style snapshot of live DiLink 5 telemetry for the Pulse tab & Launcher. */
    static final class Telemetry {
        float fl = Float.NaN, fr = Float.NaN, rl = Float.NaN, rr = Float.NaN;
        int sunshadePct = -1;
        int regen = -1;
        int driveMode = -1;
        int battery12v = -1;
        int undervoltage12v = 0;
        int tailgateState = -1;   // 1 = open, 0 = closed, -1 = unknown
        int windowOpenPct = -1;   // 0..100 or -1 = unknown
        float outsideTemp = Float.NaN;
        float livePowerKw = Float.NaN;
        int mainTemp = -1, deputyTemp = -1;
    }

    /** Real-world range estimate computed from actual logged trips + live BMS remaining kWh. */
    static final class RealRange {
        int realKm = -1;       // remaining km at recent mixed efficiency
        int fullKm = -1;       // 100% charge km at recent mixed efficiency
        float recentEff = Float.NaN;   // kWh/100km
        int cityKm = -1;       // remaining km at city (<60 km/h) efficiency
        float cityEff = Float.NaN;
        int hwyKm = -1;        // remaining km at highway (>=80 km/h) efficiency
        float hwyEff = Float.NaN;
        float sampleKm;
    }

    /** Calculate real-world range from logged trips (oldest->newest) + current live reading. */
    static RealRange calcRealRange(List<Trips.Trip> trips, Trips.Reading live) {
        RealRange out = new RealRange();
        if (live == null) return out;

        // 1. Remaining & full-pack kWh from live BMS reading (or fallback from trips + SoC)
        float remKwh = Float.NaN;
        float fullKwh = Float.NaN;
        if (!Float.isNaN(live.bat) && live.bat > 0f) {
            remKwh = live.bat;
            if (live.soc >= 5) fullKwh = live.bat * 100f / live.soc;
        }
        if (Float.isNaN(fullKwh) && trips != null) {
            for (int i = trips.size() - 1; i >= 0; i--) {
                Trips.Trip t = trips.get(i);
                if (!Float.isNaN(t.batEnd) && t.batEnd > 0f && t.socEnd >= 10) {
                    fullKwh = t.batEnd * 100f / t.socEnd;
                    break;
                }
            }
        }
        if (Float.isNaN(remKwh) && !Float.isNaN(fullKwh) && live.soc >= 0) {
            remKwh = fullKwh * live.soc / 100f;
        }
        if (Float.isNaN(remKwh) || remKwh <= 0f) return out;

        // 2. Sample recent trips (newest -> oldest) up to 500 km each for mixed, city, and highway
        float recKm = 0f, recKwh = 0f;
        float cityKm = 0f, cityKwh = 0f;
        float hwyKm = 0f, hwyKwh = 0f;
        if (trips != null) {
            for (int i = trips.size() - 1; i >= 0; i--) {
                Trips.Trip t = trips.get(i);
                if (t == null || t.km < 1f || Float.isNaN(t.kwh) || t.kwh <= 0f) continue;
                float eff = t.kwh / t.km * 100f;
                if (eff < 5f || eff > 60f) continue;

                if (recKm < 500f) {
                    recKm += t.km;
                    recKwh += t.kwh;
                }
                if (t.min >= 3) {
                    float avgKmh = t.km / (t.min / 60f);
                    if (avgKmh < 60f && cityKm < 500f) {
                        cityKm += t.km;
                        cityKwh += t.kwh;
                    } else if (avgKmh >= 80f && hwyKm < 500f) {
                        hwyKm += t.km;
                        hwyKwh += t.kwh;
                    }
                }
                if (recKm >= 500f && cityKm >= 500f && hwyKm >= 500f) break;
            }
        }

        // 3. Recent mixed efficiency (fallback to car lifetime counter if < 10 km of logged trips)
        if (recKm >= 10f && recKwh > 0f) {
            out.recentEff = recKwh / recKm * 100f;
            out.sampleKm = recKm;
        } else if (!Float.isNaN(live.life) && !Float.isNaN(live.odo) && live.odo >= 100f && live.life > 0f) {
            float lifeEff = live.life / live.odo * 100f;
            if (lifeEff >= 8f && lifeEff <= 45f) {
                out.recentEff = lifeEff;
                out.sampleKm = live.odo;
            }
        }

        if (!Float.isNaN(out.recentEff) && out.recentEff > 0f) {
            out.realKm = Math.round(remKwh / out.recentEff * 100f);
            if (!Float.isNaN(fullKwh) && fullKwh > 0f) {
                out.fullKm = Math.round(fullKwh / out.recentEff * 100f);
            }
        }
        if (cityKm >= 10f && cityKwh > 0f) {
            out.cityEff = cityKwh / cityKm * 100f;
            out.cityKm = Math.round(remKwh / out.cityEff * 100f);
        }
        if (hwyKm >= 10f && hwyKwh > 0f) {
            out.hwyEff = hwyKwh / hwyKm * 100f;
            out.hwyKm = Math.round(remKwh / out.hwyEff * 100f);
        }
        return out;
    }

    static String effText(float kwhPer100) {
        if (Float.isNaN(kwhPer100) || kwhPer100 <= 0f) return "—";
        return String.format(Locale.US, "%.1f kWh/100km", kwhPer100);
    }
}
