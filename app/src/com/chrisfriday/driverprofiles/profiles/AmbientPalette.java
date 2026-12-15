package com.chrisfriday.driverprofiles.profiles;

public final class AmbientPalette {
    private AmbientPalette() {}

    /** What this car's ambient lighting has. The fake car has everything; the real backend fills it in from the car. */
    public static final class Fit {
        /** Colour tier 3..6. */
        public final int tier;
        /** Brightness steps, the lit-area choice, Dynamic Colors and Rhythm Ambient: each only if the car has it. */
        public final boolean brightness, areas, dynamic, rhythm;

        public Fit(int tier, boolean brightness, boolean areas, boolean dynamic, boolean rhythm) {
            this.tier = tier;
            this.brightness = brightness;
            this.areas = areas;
            this.dynamic = dynamic;
            this.rhythm = rhythm;
        }
    }

    public static final Fit EVERYTHING = new Fit(6, true, true, true, true);
    public static boolean fitted(int tier) { return tier >= 3 && tier <= 6; }

    /** The palette for a tier, element 0 = the car's colour 1. An unknown tier gets the largest. */
    public static int[] colours(int tier) {
        switch (tier) {
            case 3: return T3;
            case 4: return T4;
            case 5: return T5;
            default: return T6;
        }
    }

    public static int count(int tier) { return colours(tier).length; }

    /** RGB (0xRRGGBB) the car's own screen shows for a colour index (1-based), clamped into the palette. */
    public static int rgb(int tier, int index) {
        int[] p = colours(tier);
        return p[Math.max(1, Math.min(p.length, index)) - 1];
    }

    /** The colour index (1-based) closest to an RGB value: how a profile saved with a free colour finds its place. */
    public static int nearest(int tier, int rgb) {
        int[] p = colours(tier);
        int best = 1;
        long bestD = Long.MAX_VALUE;
        for (int i = 0; i < p.length; i++) {
            int dr = ((p[i] >> 16) & 255) - ((rgb >> 16) & 255), dg = ((p[i] >> 8) & 255) - ((rgb >> 8) & 255), db = (p[i] & 255) - (rgb & 255);
            long d = (long) dr * dr + (long) dg * dg + (long) db * db;
            if (d < bestD) { bestD = d; best = i + 1; }
        }
        return best;
    }

    private static int[] parse(String hex) {
        String[] parts = hex.trim().split("\\s+");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) out[i] = Integer.parseInt(parts[i], 16);
        return out;
    }

    private static final int[] T3 = parse("B620E0 6236FF 0091FF 6DD400 F7B500 FA6400 E02020");
    private static final int[] T4 = parse("D038FF 8A20F9 0024EC 008BFE 02A7FF 0AB7F3 02DBFE 01FEFF 44FBFE A0FFF5 9DFFF9 A8FAD0 "
            + "6EEEA1 18E032 AAFB68 DFF974 FFFD9B FFE28C FEFC85 FCFE4F FFF654 F1C91E F9A845 FB864D FF724F FF0048 F7387A FD718A "
            + "FFFFFF EAFDFF AEF8FF");
    private static final int[] T5 = parse("DF85FF D038FF B123DD 8A20F9 7544D8 0024EC 193AFF 008BFE 3690FC 02A7FF 19ADFF 0AB7F3 "
            + "03C2EF 02DBFE 22DFFE 01FEFF 38FFFE 44FBFE 76FEFE A0FFF5 8BFFF9 9DFFF9 AAFFF0 A8FAD0 96F2C0 6EEEA1 32ED96 18E032 "
            + "53F204 AAFB68 C0F987 DFF974 E6FF74 FFFD9B FDFF96 FFE28C FEE687 FEFC85 FFFF82 FCFE4F FFFC4F FFF654 FEF200 F1C91E "
            + "F1BD29 F9A845 FBA04B FB864D FB7F4E FF724F FF6C4E FF0048 FF0C52 F7387A FA4B7A FD718A FF8599 FFFFFF FBFFFF EAFDFF "
            + "D9FAFF AEF8FF 97F5FF 65F0FF");
    private static final int[] T6 = parse("DF85FF D869FF D253FF D038FF B123DD A24DD7 8B4FE3 8A20F9 7544D8 5C39DB 4520E0 0024EC "
            + "193AFF 225CFE 0277F8 008BFE 3690FC 2A99FE 00A3FE 02A7FF 19ADFF 0CB2FC 04B4F2 0AB7F3 03C2EF 01CFF1 02D7F4 02DBFE "
            + "22DFFE 44E8FE 02F0FC 01FEFF 38FFFE 19FDFE 01FCFF 44FBFE 76FEFE 90FEFB 8FFFF4 A0FFF5 8BFFF9 75FFFC 85FFF6 9DFFF9 "
            + "AAFFF0 AAFFE6 AAFFDC A8FAD0 96F2C0 7EF6BA 6EEFB1 6EEEA1 32ED96 2BED7E 15E658 18E032 53F204 6AFB29 94FF43 AAFB68 "
            + "C0F987 C8FD8D D2FA78 DFF974 E6FF74 F2FF74 F8FF8D FFFD9B FDFF96 FFFC87 FFF596 FFE28C FEE687 FEF086 FCF588 FEFC85 "
            + "FFFF82 FCFA66 FCFC64 FCFE4F FFFC4F FCFC55 FCFA6D FFF654 FEF200 FAE800 F2D144 F1C91E F1BD29 F1B934 F3B34B F9A845 "
            + "FBA04B FB964B FB8B4B FB864D FB7F4E FC7B4F FB774F FF724F FF6C4E FF4B4E FF364E FF0048 FF0C52 FF2563 FA3871 F7387A "
            + "FA4B7A FF587D FC6587 FD718A FF8599 FF9FAF FFC9D2 FFFFFF FBFFFF F3FEFF EBFEFF EAFDFF D9FAFF C9F7FF B3FAFF AEF8FF "
            + "97F5FF 75F2FF 65F0FF");
}
