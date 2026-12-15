package com.chrisfriday.driverprofiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The phone side of a car probe, turned into plain readings for {@link ProbeLog} (SPEC 9.12). The probe file gets shared, so a phone is only ever
 * "phone 1", "phone 2" in the order the car first listed it: no names, no addresses, no ids. The states are the car's own numbers, kept as they
 * come, because which of them follows a phone leaving the car is what the probe is there to find out. Pure Java (ProbeLogTest).
 */
final class ProbePhones {
    /** Reading names: "phone<n>." then one of these. */
    static final String CONNECTED = "connected_list", STATE = "state", LINKS = "links", PROFILES = "bt_profiles", PROJECTION = "projection",
            PAIRED = "paired", FAVOURITE = "favourite";
    /** The reading that names the phone the CarPlay service says is on wireless CarPlay. */
    static final String ACTIVE = "carplay.active";
    /** In {@link #PROJECTION}: capability 512 (wireless CarPlay) in state 4 (connected). */
    static final String WIRELESS_ON = "512=4";

    /** One phone as the car's connection manager listed it. {@code id} and {@code mac} stay in memory only. */
    static final class Phone {
        final String id, mac;
        final boolean connected, paired, favourite;
        final int state;
        final Map<?, ?> links, projection, profiles;

        Phone(String id, String mac, boolean connected, boolean paired, boolean favourite, int state, Map<?, ?> links, Map<?, ?> projection, Map<?, ?> profiles) {
            this.id = id; this.mac = mac; this.connected = connected; this.paired = paired; this.favourite = favourite; this.state = state;
            this.links = links; this.projection = projection; this.profiles = profiles;
        }
    }

    private final Map<String, Integer> numbers = new LinkedHashMap<>();
    private final Map<String, Integer> byMac = new LinkedHashMap<>();

    /** {name, value} for every phone seen so far; one the car no longer lists reads as not connected. */
    synchronized List<String[]> readings(List<Phone> list) {
        List<String[]> out = new ArrayList<>();
        List<Integer> here = new ArrayList<>();
        for (Phone p : list) {
            Integer n = numbers.get(p.id);
            if (n == null) numbers.put(p.id, n = numbers.size() + 1);
            if (p.mac != null) byMac.put(p.mac.toUpperCase(Locale.ROOT), n);
            here.add(n);
            add(out, n, CONNECTED, yes(p.connected));
            add(out, n, STATE, String.valueOf(p.state));
            add(out, n, LINKS, pairs(p.links));
            add(out, n, PROFILES, pairs(p.profiles));
            add(out, n, PROJECTION, pairs(p.projection));
            add(out, n, PAIRED, yes(p.paired));
            add(out, n, FAVOURITE, yes(p.favourite));
        }
        for (Integer n : numbers.values()) {
            if (here.contains(n)) continue;
            add(out, n, CONNECTED, "no");
            add(out, n, STATE, "not listed");
            add(out, n, LINKS, "-");
            add(out, n, PROFILES, "-");
            add(out, n, PROJECTION, "-");
        }
        return out;
    }

    /** "phone 2" for a listed phone's Bluetooth address, "none" for no address. */
    synchronized String name(String mac) {
        if (mac == null || mac.isEmpty()) return "none";
        Integer n = byMac.get(mac.toUpperCase(Locale.ROOT));
        return n == null ? "a phone not in the list" : "phone " + n;
    }

    private static void add(List<String[]> out, int n, String what, String value) { out.add(new String[]{"phone" + n + "." + what, value}); }

    private static String yes(boolean b) { return b ? "yes" : "no"; }

    /** "2=3, 16=2" in key order, "-" for nothing. Only number pairs are written, so nothing else the car puts there can reach the file. */
    private static String pairs(Map<?, ?> m) {
        Map<Integer, Integer> sorted = new TreeMap<>();
        if (m != null) for (Map.Entry<?, ?> e : m.entrySet())
            if (e.getKey() instanceof Integer && e.getValue() instanceof Integer) sorted.put((Integer) e.getKey(), (Integer) e.getValue());
        StringBuilder b = new StringBuilder();
        for (Map.Entry<Integer, Integer> e : sorted.entrySet()) b.append(b.length() == 0 ? "" : ", ").append(e.getKey()).append('=').append(e.getValue());
        return b.length() == 0 ? "-" : b.toString();
    }
}
