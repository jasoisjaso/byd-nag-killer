package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a backend knows about one Setting, apart from talking to the car: how far the numbers it sends for each field are trusted (the {@link Wire.Codec})
 * and the Fitment gates it asks the car about (the {@link Gates.Gate}), each with its status and source. The Sealion's come from {@link Wire} and
 * {@link Gates#readsAll}, the Atto 3 Evo's from {@link EvoWire}; the validation tool reads both the same way, through
 * {@code RawCapabilities.facts}, and never asks which backend it is looking at. Pure.
 */
public final class SettingFacts {
    private final Map<String, Wire.Codec> codecs;
    private final List<Gates.Gate> gates;

    private SettingFacts(Map<String, Wire.Codec> codecs, List<Gates.Gate> gates) { this.codecs = codecs; this.gates = gates; }

    /** The Sealion backend's facts for a Setting. */
    public static SettingFacts sealion(Setting s) {
        Map<String, Wire.Codec> c = new LinkedHashMap<>();
        for (Setting.Field f : s.fields) { Wire.Codec w = Wire.codec(s, f.key); if (w != null) c.put(f.key, w); }
        return new SettingFacts(c, Gates.readsAll(s));
    }

    /** The Atto 3 Evo backend's facts for a Setting: a gate is listed once per part that names it, as BYD's own page lists them. */
    public static SettingFacts evo(Setting s) {
        Map<String, Wire.Codec> c = new LinkedHashMap<>();
        List<Gates.Gate> g = new ArrayList<>();
        for (EvoWire.Part p : EvoWire.parts(s)) {
            c.put(p.field, p.codec);
            for (String id : p.gates) g.add(Gates.evo(id));
        }
        return new SettingFacts(c, g);
    }

    /** The codec of a field, or null when the backend has none for it. */
    public Wire.Codec codec(String field) { return codecs.get(field); }

    /** The trust in a field's numbers: a {@link Wire.Status} name, or "NONE" when the backend has no codec for the field. */
    public String wireStatus(String field) { Wire.Codec c = codecs.get(field); return c == null ? "NONE" : c.status.name(); }

    /** Where a field's numbers come from, or "" when there is no codec. */
    public String wireSource(String field) { Wire.Codec c = codecs.get(field); return c == null ? "" : c.source; }

    /** The fields this backend has a codec for. */
    public java.util.Set<String> codecFields() { return java.util.Collections.unmodifiableSet(codecs.keySet()); }

    public List<Gates.Gate> gates() { return java.util.Collections.unmodifiableList(gates); }

    /** The gates as the validation tool's JSON rows: id, kind, status, source. */
    public List<Object> gateRows() {
        List<Object> out = new ArrayList<>();
        for (Gates.Gate g : gates) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", g.id);
            m.put("kind", g.kind.name());
            m.put("status", g.status.name());
            m.put("source", g.source);
            out.add(m);
        }
        return out;
    }
}
