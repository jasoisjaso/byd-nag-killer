package com.chrisfriday.driverprofiles.profiles;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Mac-side tests for the roster rules, over a real ProfileStore in a temporary folder. Run by test/run.sh. */
public class RosterTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final class Fx implements Roster.Effects {
        final List<String> calls = new ArrayList<>();
        String active;
        public void deletePhoto(Profile p) { calls.add("photo:" + p.name); }
        public String activeId() { return active; }
        public void clearActive() { calls.add("clear"); active = null; }
        public long now() { return 4242; }
    }

    static final class Rig {
        final ProfileStore store;
        final Fx fx = new Fx();
        final Roster roster;
        Rig() throws IOException {
            store = new ProfileStore(Files.createTempDirectory("roster").toFile());
            roster = new Roster(store, fx);
        }
    }

    static List<String> names(ProfileStore s) throws IOException { List<String> n = new ArrayList<>(); for (Profile p : s.list()) n.add(p.name); return n; }

    public static void main(String[] args) throws Exception {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();

        // creating: a name is needed, it is trimmed, the colour is made opaque, a copy keeps the settings
        Rig a = new Rig();
        check(!Roster.nameOk("  ") && !Roster.nameOk(null) && Roster.nameOk(" Al "), "names: blank is not a name");
        boolean refused = false;
        try { a.roster.create("   ", null, 0xFF0A84FF); } catch (IllegalArgumentException e) { refused = true; }
        check(refused && a.store.count() == 0, "create: a blank name is refused and nothing is made");
        Profile alex = a.roster.create("  Alex ", null, 0x0A84FF);
        check("Alex".equals(alex.name) && alex.color == 0xFF0A84FF && a.store.get(alex.id).color == 0xFF0A84FF, "create: name trimmed, colour made opaque and saved");
        alex.entry(Setting.DRIVE_MODE.key).ticked = true;
        a.store.save(alex);
        Profile copy = a.roster.create("Sam", a.store.get(alex.id), 0xFF30D158);
        check(copy.entry(Setting.DRIVE_MODE.key).ticked && !copy.id.equals(alex.id), "create: a copy has the other's settings");
        check(Roster.firstTab(false) == 0 && Roster.firstTab(true) == 2, "create: a blank starts on the settings tab, a copy on the preferences tab");
        check(Roster.settingCount(alex) == 1 && Roster.settingCount(new Profile()) == 0, "count: ticked settings only");
        check(Roster.settingsPhrase(1).equals("1 setting") && Roster.settingsPhrase(0).equals("0 settings") && Roster.settingsPhrase(7).equals("7 settings"), "summary: settings, one and many");
        Profile two = new Profile();
        two.entry(Setting.DRIVE_MODE.key).ticked = true;
        check(Roster.summary(two).equals("1 setting"), "summary: the card's second line counts settings: " + Roster.summary(two));

        // colours
        List<Profile> none = new ArrayList<>();
        check(Roster.nextColour(none) == Roster.SWATCHES[7], "colour: the first driver is blue");
        Profile blue = new Profile(); blue.color = Roster.SWATCHES[7];
        check(Roster.nextColour(Arrays.asList(blue)) == Roster.SWATCHES[8], "colour: the second gets the next, not the same");
        List<Profile> all = new ArrayList<>();
        for (int i = 0; i < Roster.SWATCHES.length; i++) { Profile q = new Profile(); q.color = Roster.SWATCHES[i]; all.add(q); }
        check(Roster.nextColour(all) != 0, "colour: when every swatch is taken one is still given");
        check(Roster.nearestSwatch(Roster.SWATCHES[5]) == 5 && Roster.nearestSwatch(Roster.SWATCHES[5] + 3) == 5, "colour: the exact swatch, or the nearest to an older colour");

        // delete: the last one stays; the photo goes; the active one is cleared only if it was the deleted one
        Rig d = new Rig();
        Profile only = d.roster.create("Only", null, 0xFF0A84FF);
        check(!d.roster.canDelete(), "delete: the last Profile cannot be deleted");
        boolean cant = false;
        try { d.roster.delete(only); } catch (IOException e) { cant = true; }
        check(cant && d.store.count() == 1 && d.fx.calls.isEmpty(), "delete: the last one is refused, nothing removed");
        Profile second = d.roster.create("Second", null, 0xFF30D158);
        d.fx.active = only.id;
        d.roster.delete(second);
        check(d.store.count() == 1 && d.fx.calls.equals(Arrays.asList("photo:Second")), "delete: the photo goes, and the loaded one stays loaded: " + d.fx.calls);
        Profile third = d.roster.create("Third", null, 0xFFBF5AF2);
        d.fx.calls.clear();
        d.fx.active = third.id;
        d.roster.delete(third);
        check(d.fx.calls.equals(Arrays.asList("photo:Third", "clear")) && d.fx.active == null, "delete: deleting the loaded Profile clears it: " + d.fx.calls);

        // reorder
        Rig r = new Rig();
        Profile p1 = r.roster.create("A", null, 0xFF0A84FF), p2 = r.roster.create("B", null, 0xFF0A84FF), p3 = r.roster.create("C", null, 0xFF0A84FF);
        check(!r.roster.reorder(p1, -1) && !r.roster.reorder(p3, 1), "reorder: the first cannot go up, the last cannot go down");
        check(r.roster.reorder(p3, -1) && names(r.store).equals(Arrays.asList("A", "C", "B")), "reorder: up one: " + names(r.store));
        check(r.roster.reorder(p1, 1) && names(r.store).equals(Arrays.asList("C", "A", "B")), "reorder: down one: " + names(r.store));

        // a phone belongs to one Profile
        Rig ph = new Rig();
        Profile x = ph.roster.create("X", null, 0xFF0A84FF), y = ph.roster.create("Y", null, 0xFF0A84FF);
        ph.roster.assignPhone(x, "AA:BB:CC", "Pixel");
        check("AA:BB:CC".equals(ph.store.get(x.id).phoneMac) && "Pixel".equals(ph.store.get(x.id).phoneName), "phone: set, with its name");
        ph.roster.assignPhone(y, "aa:bb:cc", "Pixel 8");
        check("aa:bb:cc".equals(ph.store.get(y.id).phoneMac) && ph.store.get(x.id).phoneMac == null && "".equals(ph.store.get(x.id).phoneName), "phone: choosing it for Y takes it from X (addresses compared without case)");
        ph.roster.assignPhone(y, "aa:bb:cc", null);
        check("Pixel 8".equals(ph.store.get(y.id).phoneName), "phone: no new name keeps the one it had");
        java.util.Map<String, String> owners = ph.roster.phoneOwners(x);
        check(owners.size() == 1 && "Y".equals(owners.get("AA:BB:CC")), "phone owners: the other Profiles' phones by upper-case address, not the asker's own");
        check(ph.roster.phoneOwners(y).isEmpty(), "phone owners: a Profile does not see its own phone as taken");
        ph.roster.assignPhone(y, null, null);
        check(ph.store.get(y.id).phoneMac == null && "".equals(ph.store.get(y.id).phoneName), "phone: cleared");

        // the phone screen holds the Profile it opened with
        Profile old = ph.store.get(x.id);
        ph.store.change(x.id, z -> z.name = "X renamed");
        ph.roster.assignPhone(old, "DD:EE:FF", "Other");
        check("X renamed".equals(ph.store.get(x.id).name) && "DD:EE:FF".equals(ph.store.get(x.id).phoneMac) && "DD:EE:FF".equals(old.phoneMac) && "X renamed".equals(old.name),
                "phone: choosing one keeps what was saved since the screen opened, and the held copy is brought up to date");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
