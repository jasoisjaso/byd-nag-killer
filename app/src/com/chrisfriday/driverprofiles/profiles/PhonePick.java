package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the "your phone" screen (spec 9.12) shows for a choice: the button's words, each phone row's title and sub-line, the note under the list and the
 * row to start on. A pure function of the screen's state, so the screen keeps only that state (the chosen address, the listing, whether it is loading)
 * and redraws from the result. Finished strings through {@link Lang}. {@link Phones} is where the phones come from; this is how a choice among them reads.
 *
 * THE INTERFACE: {@link #view}. Owners come from {@code Roster.phoneOwners}, the same rule {@code Roster.assignPhone} enforces when the button is pressed.
 */
public final class PhonePick {
    private PhonePick() {}

    /** One row: {@code mac} null is "No phone". */
    public static final class Row {
        public final String mac, title, sub;
        Row(String mac, String title, String sub) { this.mac = mac; this.title = title; this.sub = sub; }
    }

    public static final class Screen {
        /** "No phone" first, then the phones; empty while loading. */
        public final List<Row> rows;
        /** The row of the chosen phone, 0 (No phone) when none is chosen or it is not listed. */
        public final int start;
        public final String goLabel, note;
        Screen(List<Row> rows, int start, String goLabel, String note) { this.rows = rows; this.start = start; this.goLabel = goLabel; this.note = note; }
    }

    /**
     * @param p       the Profile the phone is for (its saved phone decides "Done" against "Use ...")
     * @param fresh   a driver being added, so nothing is saved yet
     * @param found   the listing; {@code fromCar} says whether the car answered
     * @param chosen  the chosen address, null for no phone
     * @param owners  upper-case address to the name of the other Profile that has it
     */
    public static Screen view(Profile p, boolean fresh, List<Phones.Choice> found, boolean fromCar, boolean loading, String chosen, Map<String, String> owners) {
        List<Row> rows = new ArrayList<>();
        int start = 0;
        String note = "";
        if (!loading) {
            rows.add(new Row(null, Lang.t("phone.nophone"), Lang.t("phone.nophone.hint")));
            for (int i = 0; i < found.size(); i++) {
                Phones.Choice c = found.get(i);
                if (c.mac.equalsIgnoreCase(chosen)) start = i + 1;
                String owner = owners.get(c.mac.toUpperCase(Locale.ROOT));
                rows.add(new Row(c.mac, c.name.isEmpty() ? c.mac : c.name, c.status + (owner == null ? "" : Lang.t("phone.owned", owner, p.name))));
            }
            note = found.isEmpty() ? Lang.t("phone.empty") : fromCar ? "" : Lang.t("phone.nocar");
        }
        return new Screen(rows, start, goLabel(p, fresh, found, chosen), note);
    }

    private static String goLabel(Profile p, boolean fresh, List<Phones.Choice> found, String chosen) {
        boolean same = chosen == null ? p.phoneMac == null : chosen.equalsIgnoreCase(p.phoneMac);
        if (chosen == null) return fresh ? Lang.t("phone.skip") : p.phoneMac == null ? Lang.t("common.done") : Lang.t("phone.none");
        if (same && !fresh) return Lang.t("common.done");
        Phones.Choice now = Phones.find(found, chosen);
        String name = now == null ? null : now.name.isEmpty() ? now.mac : now.name;
        if (name == null) name = p.phoneName.isEmpty() ? Lang.t("phone.thisphone") : p.phoneName;
        return Lang.t("phone.use", name);
    }
}
