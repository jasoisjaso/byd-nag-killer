package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;

/**
 * The phones offered on the "your phone" screen (spec 9.12): the phones the car knows, or, when the car's service does not answer, the ones paired with
 * this device; each with a status in words; and the phone a Profile already has, kept in the list even when the car no longer lists it. Behind
 * {@link #load}, the screen never sees which source answered or how a status is chosen.
 *
 * The two sources are behind {@link Source} (the car's connection manager and Bluetooth in the app, a script in the tests). Pure Java. Both sources block, so
 * call {@link #load} off the main thread.
 */
public final class Phones {
    private Phones() {}

    /** One phone as a source knows it. */
    public static final class Known {
        public final String mac, name;
        public final boolean online, paired;
        public Known(String mac, String name, boolean online, boolean paired) { this.mac = mac; this.name = name == null ? "" : name; this.online = online; this.paired = paired; }
    }

    /** One phone on the screen: its address, its name, and a status in the language in use. */
    public static final class Choice {
        public final String mac, name, status;
        public Choice(String mac, String name, String status) { this.mac = mac; this.name = name == null ? "" : name; this.status = status; }
    }

    /** Where phones come from. */
    public interface Source {
        /** The phones the car knows, or null when its service did not answer. */
        List<Known> car();
        /** The phones paired with this device; empty when Bluetooth is off or not allowed. */
        List<Known> paired();
    }

    /** The phones to offer, and whether they came from the car (the screen tells the driver when they did not). */
    public static final class Listing {
        public final List<Choice> choices;
        public final boolean fromCar;
        Listing(List<Choice> choices, boolean fromCar) { this.choices = choices; this.fromCar = fromCar; }
    }

    /**
     * @param savedMac the phone the Profile already has, or null
     * @param savedName the name stored with it
     */
    public static Listing load(Source source, String savedMac, String savedName) {
        List<Choice> found = new ArrayList<>();
        List<Known> car = source.car();
        boolean fromCar = car != null;
        if (fromCar) {
            for (Known k : car) found.add(new Choice(k.mac, k.name, k.online ? Lang.t("phone.status.connected") : k.paired ? Lang.t("phone.status.paired") : Lang.t("phone.status.known")));
        } else {
            for (Known k : source.paired()) found.add(new Choice(k.mac, k.name, Lang.t("phone.status.paired")));
        }
        if (savedMac != null && find(found, savedMac) == null) found.add(0, new Choice(savedMac, savedName, Lang.t("phone.status.unlisted")));   // the saved choice stays visible
        return new Listing(found, fromCar);
    }

    /** The phone with this address (case does not matter), or null. */
    public static Choice find(List<Choice> list, String mac) {
        if (mac == null) return null;
        for (Choice c : list) if (c.mac != null && c.mac.equalsIgnoreCase(mac)) return c;
        return null;
    }
}
