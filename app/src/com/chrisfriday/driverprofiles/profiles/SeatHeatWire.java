package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class SeatHeatWire {
    private SeatHeatWire() {}

    private static final String DRIVER = "setting:getSeatHeatingStateDriver", PASSENGER = "setting:getSeatHeatingNotL1PState",
            PASSENGER_OTHER = "getSeatHeatingStatePassenger";

    /** The fitment gates the seat heating rules ask; profiles/Gates derives what a vehicle file must list from these, so the two cannot drift apart. */
    public static List<String> gates() { return java.util.Arrays.asList(DRIVER, PASSENGER); }

    /** Every getter {@link #state} asks, for the Car report: the two gates, then the passenger's second family. */
    static List<CarReads.Read> reads() { return java.util.Arrays.asList(CarReads.Read.of(DRIVER), CarReads.Read.of(PASSENGER), CarReads.Read.value("setting", PASSENGER_OTHER)); }

    /** The car's heating state for a seat, 1 off / 2 low / 3 high, or -1 when this car has no heating there (BYD's own gate). */
    public static int state(Gates.Reader r, boolean driver) {
        int v = Gates.read(driver ? DRIVER : PASSENGER, r);
        if (!driver && (v < 1 || v > 3)) v = r.read("setting", PASSENGER_OTHER);
        return v >= 1 && v <= 3 ? v : -1;
    }

    /** The Setting value's word for a state 1..3. */
    public static String name(int state) { return SeatFans.name(SeatFans.fromRead(state)); }

    /** The calls for the heat fields of {@code v}: a seat the profile does not mention, or that has no heating, gets none. */
    public static List<WireCall> plan(Map<String, Object> v, Gates.Reader r) {
        List<WireCall> out = new ArrayList<>();
        for (boolean driver : new boolean[]{true, false}) {
            Object want = v.get(driver ? "driverHeat" : "passengerHeat");
            if (want == null || state(r, driver) < 0) continue;
            int raw = SeatFans.toWrite(SeatFans.level(want));
            out.add(new WireCall("setting", driver ? "setSeatHeatingStateDriver" : "setSeatHeatingStatePassenger", "seat heating", raw));
        }
        return out;
    }
}
