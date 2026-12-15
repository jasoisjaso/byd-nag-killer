package com.chrisfriday.driverprofiles.profiles;

import java.util.Map;

/** Mac-side tests for SettingFacts: what each backend knows about a Setting reads the same way, and no table names a field that is not there. Run by test/run.sh. */
public class SettingFactsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static boolean hasField(Setting s, String key) {
        for (Setting.Field f : s.fields) if (f.key.equals(key)) return true;
        return false;
    }

    public static void main(String[] a) {
        // no table names a field the schema does not have (a rename would leave a dead entry that nothing reads)
        int deadWire = 0;
        for (String k : Wire.all().keySet()) {
            int dot = k.indexOf('.');
            Setting s = Setting.valueOf(k.substring(0, dot));
            if (!hasField(s, k.substring(dot + 1))) { deadWire++; System.out.println("  dead Sealion codec " + k); }
        }
        check(deadWire == 0, "Sealion: every codec is for a field the Setting has");
        int deadEvo = 0;
        for (Setting s : EvoWire.settings()) for (EvoWire.Part p : EvoWire.parts(s)) if (!hasField(s, p.field)) { deadEvo++; System.out.println("  dead Evo part " + s + "." + p.field); }
        check(deadEvo == 0, "Evo: every part is for a field the Setting has");

        int badStatus = 0, wrongSource = 0, rowsOff = 0, evoGateOff = 0;
        for (Setting s : Setting.values()) {
            SettingFacts sea = SettingFacts.sealion(s), evo = SettingFacts.evo(s);
            for (Setting.Field f : s.fields) {
                for (SettingFacts x : new SettingFacts[] {sea, evo}) {
                    boolean has = x.codec(f.key) != null;
                    if (!has && !x.wireStatus(f.key).equals("NONE")) badStatus++;
                    if (has && !x.wireStatus(f.key).equals(x.codec(f.key).status.name())) badStatus++;
                    if (has != !x.wireSource(f.key).isEmpty()) wrongSource++;
                }
            }
            if (sea.gateRows().size() != Gates.readsAll(s).size()) rowsOff++;
            int parts = 0; for (EvoWire.Part p : EvoWire.parts(s)) parts += p.gates.size();
            if (evo.gates().size() != parts) evoGateOff++;
            for (Object o : evo.gateRows()) {
                Map<?, ?> m = (Map<?, ?>) o;
                if (!m.keySet().toString().equals("[id, kind, status, source]")) rowsOff++;
            }
        }
        check(badStatus == 0, "wire status: NONE exactly where there is no codec, the codec's own status otherwise, on both backends");
        check(wrongSource == 0, "wire source: given exactly where there is a codec, on both backends");
        check(rowsOff == 0, "gate rows: the Sealion's are Gates.readsAll, every row has id, kind, status and source");
        check(evoGateOff == 0, "gates: the Evo's are one per gate a part names");

        // the Android settings count too: without a codec, validate-car.py --wire leaves a field out and it can never be marked proven
        for (Setting s : new Setting[]{Setting.SCREEN_BRIGHTNESS, Setting.TIME_FORMAT, Setting.DISPLAY_MODE, Setting.SCREENSAVER, Setting.ADAPTIVE_BRIGHTNESS})
            for (Setting.Field f : s.fields) check(!SettingFacts.sealion(s).wireStatus(f.key).equals("NONE") && !SettingFacts.sealion(s).wireSource(f.key).isEmpty(), "wire: " + s.key + "." + f.key + " is listed with its numbers' status");

        Setting alerts = Setting.values()[0];
        check(SettingFacts.sealion(alerts).codec("no-such-field") == null && SettingFacts.sealion(alerts).wireStatus("no-such-field").equals("NONE") && SettingFacts.evo(alerts).wireSource("no-such-field").isEmpty(), "a field nobody knows reads NONE and no source");

        int withEvoGates = 0, withSeaGates = 0, withSeaCodec = 0, withEvoCodec = 0;
        for (Setting s : Setting.values()) {
            if (!SettingFacts.evo(s).gates().isEmpty()) withEvoGates++;
            if (!SettingFacts.sealion(s).gates().isEmpty()) withSeaGates++;
            if (!SettingFacts.sealion(s).codecFields().isEmpty()) withSeaCodec++;
            if (!SettingFacts.evo(s).codecFields().isEmpty()) withEvoCodec++;
        }
        check(withEvoGates > 0 && withSeaGates > 0 && withSeaCodec > 0 && withEvoCodec > 0, "both backends know something (" + withSeaCodec + "/" + withEvoCodec + " Settings with codecs, " + withSeaGates + "/" + withEvoGates + " with gates)");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
