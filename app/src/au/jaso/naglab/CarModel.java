package au.jaso.naglab;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Which BYD this is, as far as its battery goes. The cars the app runs on share one software
 * family (CarFamily) and Android says the same thing on all of them ("BYD AUTO", DX_BYD_AUTO),
 * so the model is read off BYD's own software version, whose first number is the model's line:
 * 51 on every Sealion 7 seen (Australia 51.1.4.2604130.1 and 51.1.4.2609200.1, Europe
 * 51.1.4.2606030.1 and 51.1.4.2602270.1), 56 on the Shark 6 (56.1.2.2608110.1, discussion #57).
 * Anything else is taken for the Sealion 7 the app was built on. Pure: no Android, unit-tested.
 */
final class CarModel {
    /** As it's written in the battery report's heading, after "BYD". */
    final String name;
    /** The batteries it was sold with, kWh new. The first is the one most cars have. */
    final float[] packs;
    /** A plug-in hybrid: its engine can hold the battery level, or charge it, on the move. */
    final boolean hybrid;
    /** The car's own seat memory (Position 1 / 2) is there to recall and save. The Shark 6 has
     *  none: its owner says so (discussion #57) and a recall on another Shark didn't move the
     *  seat ("seat didn't move (765.0)" in its car report, 16 Dec). */
    final boolean seatMemory;
    /** getOperationMode / setOperationMode use the Sealion 7's numbers (read 0 Normal, 1 Eco,
     *  2 Sport, 3 Snow; write one more). Not on the Shark 6: it reads 3 in Normal (photos and car
     *  report U6S454, discussion #57, 18 Dec), so these numbers don't name its mode. */
    final boolean driveModes;
    /** Drive mode per driver (setOperationMode 1 Normal, 2 Eco, 3 Sport). The Shark 6 too: only
     *  its getOperationMode reads differ; Peter set Normal, Eco and Sport from driver profiles on
     *  16 Dec and they took (discussion #57), and its setting.getDriveMode reads back exactly the
     *  numbers written (1 Normal, 2 Eco, 3 Sport). It was switched off on 18 Dec by mistake. */
    final boolean setsDriveMode;

    /** The Sealion 7's two batteries, kWh new: most cars, and the European Excellence AWD. */
    static final float SEALION_STD = 82.56f, SEALION_BIG = 91.3f;
    static final CarModel SEALION_7 = new CarModel("Sealion 7", false, true, true, true, SEALION_STD, SEALION_BIG);
    /** BYD Australia's figure, and the owner's in discussion #57: 29.58 kWh. */
    static final CarModel SHARK_6 = new CarModel("Shark 6", true, false, false, true, 29.58f);

    private CarModel(String name, boolean hybrid, boolean seatMemory, boolean driveModes, boolean setsDriveMode,
            float... packs) {
        this.name = name;
        this.hybrid = hybrid;
        this.seatMemory = seatMemory;
        this.driveModes = driveModes;
        this.setsDriveMode = setsDriveMode;
        this.packs = packs;
    }

    /** firmware = BYD's software version (ro.product.version.soc.name), "" or null when unknown. */
    static CarModel of(String firmware) {
        return firmware != null && firmware.startsWith("56.") ? SHARK_6 : SEALION_7;
    }

    float pack() {
        return packs[0];
    }

    float biggestPack() {
        float max = packs[0];
        for (float p : packs) max = Math.max(max, p);
        return max;
    }

    /** Sold with one battery only: nothing to work out, nothing for the owner to pick. */
    boolean onePack() {
        return packs.length == 1;
    }

    /** The batteries it was sold with, as the car report writes them: "82.56 or 91.3", "29.58". */
    String sizes() {
        StringBuilder sb = new StringBuilder();
        for (float p : packs) sb.append(sb.length() > 0 ? " or " : "").append(p);
        return sb.toString();
    }

    @Override
    public String toString() {
        return name;
    }

    private static String firmware;

    /** BYD's own software version (51.1.4.2604130.1 on the owner's car, 29 Nov 2026), which is
     *  what tells one car's software from another's: Android's build name is the same on all of
     *  them. "" when the car won't say. Asked once per process. */
    static synchronized String firmware() {
        if (firmware != null) return firmware;
        String v = null;
        try {
            Process p = new ProcessBuilder("getprop", "ro.product.version.soc.name").redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                v = r.readLine();
            }
            p.destroy();
        } catch (Exception e) {
            v = null;
        }
        v = v == null ? "" : v.trim();
        firmware = v.matches("[\\w.-]{3,40}") ? v : "";
        return firmware;
    }

    /** The car the app is running on. */
    static CarModel now() {
        return of(firmware());
    }
}
