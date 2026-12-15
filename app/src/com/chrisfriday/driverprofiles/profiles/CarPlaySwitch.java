package com.chrisfriday.driverprofiles.profiles;

import java.util.List;

/**
 * When it is safe to ask the car to move wireless CarPlay to another phone (SPEC 9.12). Asking for a phone that is not there drops the phone that is on
 * CarPlay and wipes the car's memory of it, so a request goes out only for a phone the car lists as connected and able to do wireless CarPlay, and
 * only when it is known which phone is on CarPlay now. Pure Java.
 */
public final class CarPlaySwitch {
    /** One phone as the car's connection manager lists it. {@code id} is the car's own name for it; {@code mac} is its Bluetooth address. */
    public static final class Phone {
        public final String id, mac, name;
        public final boolean connected, wireless;
        public Phone(String id, String mac, String name, boolean connected, boolean wireless) {
            this.id = id; this.mac = mac; this.name = name; this.connected = connected; this.wireless = wireless;
        }
        public boolean is(String address) { return mac != null && address != null && mac.equalsIgnoreCase(address); }
        /** Connected, and able to do wireless CarPlay. */
        public boolean ready() { return connected && wireless; }
    }

    public enum Step {
        /** Ask the car to move CarPlay. */
        GO,
        /** CarPlay is on that phone already: nothing to ask. */
        ALREADY_ON,
        /** The phone is not connected to the car now, or cannot do wireless CarPlay: asking would drop the phone that is on it. */
        NOT_HERE,
        /** The car did not say which phone is on CarPlay: not asked blind. */
        UNKNOWN
    }

    private CarPlaySwitch() {}

    /**
     * @param activeKnown whether the car answered the question of which phone is on wireless CarPlay
     * @param activeMac   the Bluetooth address of that phone, or null for none
     */
    public static Step decide(List<Phone> phones, String wantMac, boolean activeKnown, String activeMac) {
        if (!activeKnown) return Step.UNKNOWN;
        for (Phone p : phones) {
            if (!p.is(wantMac)) continue;
            if (p.is(activeMac)) return Step.ALREADY_ON;
            return p.ready() ? Step.GO : Step.NOT_HERE;
        }
        return Step.NOT_HERE;
    }

    /** The phone to try CarPlay on: one that is ready and is not the one on CarPlay now. Null when there is none. */
    public static Phone other(List<Phone> phones, String activeMac) {
        for (Phone p : phones) if (p.ready() && !p.is(activeMac)) return p;
        return null;
    }

    /** The phone with this address, or null. */
    public static Phone find(List<Phone> phones, String mac) {
        for (Phone p : phones) if (p.is(mac)) return p;
        return null;
    }

    /** How many phones are ready. */
    public static int ready(List<Phone> phones) {
        int n = 0;
        for (Phone p : phones) if (p.ready()) n++;
        return n;
    }

    /** What happened to a request, in plain words, once the wait is over; null when CarPlay is where it was asked to go. */
    public static String miss(String wantMac, String activeMac) {
        if (activeMac != null && activeMac.equalsIgnoreCase(wantMac)) return null;
        return activeMac == null ? "CarPlay ended and no phone is on it" : "CarPlay stayed on another phone";
    }
}
