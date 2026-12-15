package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** The per-field validation store and the wrapper that shows the app only validated fields (#20). Run from app/ by test/run.sh. */
public class ValidationTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    /** A car that holds a HUD setting and records every write. */
    static final class Car implements CarBackend.Capability {
        final Map<String, Object> value = new LinkedHashMap<>();
        final java.util.List<Map<String, Object>> writes = new java.util.ArrayList<>();
        Set<String> has = null;
        CarBackend.SettingListener listener;
        Car() { value.put("on", true); value.put("brightness", 6); value.put("height", 11); }
        public Setting setting() { return Setting.HUD; }
        public boolean isSupported() { return true; }
        public Map<String, Object> read() { return new LinkedHashMap<>(value); }
        public void write(Map<String, Object> v) { writes.add(new LinkedHashMap<>(v)); value.putAll(v); }
        public void addListener(CarBackend.SettingListener l) { listener = l; }
        public void removeListener(CarBackend.SettingListener l) { if (listener == l) listener = null; }
        public Set<String> fields() { return has; }
    }

    public static void main(String[] args) throws Exception {
        File f = File.createTempFile("validation", ".json");
        f.delete();
        ValidationStore st = new ValidationStore(f);
        check(st.visibleFields(Setting.HUD).isEmpty() && !st.visible(Setting.HUD, "on"), "nothing is validated at first: every field is hidden");
        st.mark(Setting.HUD, "on", ValidationStore.State.READ_OK, "exact", 0, "", 1L);
        st.mark(Setting.HUD, "brightness", ValidationStore.State.VALIDATED, "sampled", 1, "low, middle, high", 2L);
        st.mark(Setting.HUD, "height", ValidationStore.State.FAILED, "exact", 0, "car shows 3, app says 5", 3L);
        check(st.visible(Setting.HUD, "on") && st.visible(Setting.HUD, "brightness") && !st.visible(Setting.HUD, "height"),
                "read-ok and validated fields are visible, a failed one is not");
        check(new java.util.ArrayList<>(st.visibleFields(Setting.HUD)).equals(Arrays.asList("on", "brightness", "autoBrightness", "autoMinimum", "autoMaximum")),
                "the visible set follows the setting's field order (the app's own three come with Brightness)");
        check("sampled".equals(st.get(Setting.HUD, "brightness").how) && st.get(Setting.HUD, "brightness").tolerance == 1, "how and tolerance are kept");
        boolean bad = false;
        try { st.mark(Setting.HUD, "nope", ValidationStore.State.READ_OK, "exact", 0, "", 0L); } catch (IllegalArgumentException e) { bad = true; }
        check(bad, "a field the setting does not have is refused");

        ValidationStore again = new ValidationStore(f);
        check(again.visible(Setting.HUD, "on") && again.get(Setting.HUD, "height").state == ValidationStore.State.FAILED
                && "car shows 3, app says 5".equals(again.get(Setting.HUD, "height").note), "it survives a restart");
        java.nio.file.Files.write(f.toPath(), "{ not json".getBytes("UTF-8"));
        check(new ValidationStore(f).visibleFields(Setting.HUD).isEmpty(), "an unreadable file leaves everything hidden");
        f.delete();

        ValidationStore mem = new ValidationStore(null);
        Car car = new Car();
        GatedCapability g = new GatedCapability(car, mem);
        check(!g.isSupported(), "a setting with no validated field is not supported (hidden everywhere)");
        mem.mark(Setting.HUD, "on", ValidationStore.State.READ_OK, "exact", 0, "", 1L);
        mem.mark(Setting.HUD, "brightness", ValidationStore.State.VALIDATED, "exact", 0, "", 1L);
        check(g.isSupported(), "one validated field makes it supported");
        check(g.fields().equals(new LinkedHashSet<>(Arrays.asList("on", "brightness", "autoBrightness", "autoMinimum", "autoMaximum"))), "the editor is offered only the validated fields (and what follows them)");
        check(g.read().keySet().equals(new LinkedHashSet<>(Arrays.asList("on", "brightness"))), "a read shows only the validated fields");
        Map<String, Object> w = new LinkedHashMap<>();
        w.put("on", false); w.put("brightness", 9); w.put("height", 20);
        g.write(w);
        check(car.writes.size() == 1 && !car.writes.get(0).containsKey("height") && car.writes.get(0).get("brightness").equals(9),
                "a write carries only the validated fields; height is never sent");
        check(Integer.valueOf(11).equals(car.value.get("height")), "the hidden field on the car is untouched");
        Map<String, Object> only = new LinkedHashMap<>();
        only.put("height", 20);
        g.write(only);
        check(car.writes.size() == 1, "a value with no validated field writes nothing at all");
        Map<String, Object> mixed = new LinkedHashMap<>();
        mixed.put("brightness", 5); mixed.put("recallSlot", 2);
        g.write(mixed);
        check(car.writes.get(1).containsKey("recallSlot"), "keys that are not fields (a memory recall) pass through");

        car.has = new LinkedHashSet<>(Arrays.asList("on", "height"));
        check(g.fields().equals(new LinkedHashSet<>(Arrays.asList("on"))), "fields: what the car has AND the owner validated");
        car.has = null;

        final Map<String, Object>[] heard = new Map[1];
        CarBackend.SettingListener l = (s, v, ext) -> heard[0] = v;
        g.addListener(l);
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("on", true); change.put("height", 15);
        car.listener.onSettingChanged(Setting.HUD, change, true);
        check(heard[0] != null && !heard[0].containsKey("height") && heard[0].containsKey("on"), "a change the driver made on the car reaches the app without the hidden field");
        g.removeListener(l);
        check(car.listener == null, "a listener can be removed again");

        mem.mark(Setting.HUD, "on", ValidationStore.State.FAILED, "exact", 0, "write did not change the car", 4L);
        mem.mark(Setting.HUD, "brightness", ValidationStore.State.FAILED, "exact", 0, "", 4L);
        check(!g.isSupported(), "when the write test fails, the field goes back to hidden and so does the setting");
        // the HUD's Automatic brightness, Minimum and Maximum are the app's own choices: the car has no screen for them, so they follow Brightness
        ValidationStore own = new ValidationStore(null);
        String[] autos = {HudAutoBrightness.ON, HudAutoBrightness.MIN, HudAutoBrightness.MAX};
        for (String k : autos) check(!own.visible(Setting.HUD, k), "app's own: " + k + " is hidden while Brightness is unchecked");
        own.mark(Setting.HUD, "brightness", ValidationStore.State.READ_OK, "exact", 0, "", 1L);
        for (String k : autos) check(own.visible(Setting.HUD, k), "app's own: " + k + " shows once Brightness is read ok");
        check(own.visibleFields(Setting.HUD).containsAll(Arrays.asList(autos)), "app's own: and they are in the visible fields");
        check(own.get(Setting.HUD, HudAutoBrightness.ON) == own.get(Setting.HUD, "brightness"), "app's own: their state reads as Brightness's");
        own.mark(Setting.HUD, HudAutoBrightness.ON, ValidationStore.State.FAILED, "exact", 0, "an earlier run asked the car", 2L);
        check(own.visible(Setting.HUD, HudAutoBrightness.ON), "app's own: a mark left on one of them does not hide it");
        own.mark(Setting.HUD, "brightness", ValidationStore.State.FAILED, "exact", 0, "", 3L);
        for (String k : autos) check(!own.visible(Setting.HUD, k), "app's own: " + k + " goes when Brightness fails");
        check(HudAutoBrightness.follows(Setting.HUD, "height") == null && HudAutoBrightness.follows(Setting.CLIMATE, HudAutoBrightness.ON) == null,
                "app's own: only those three fields of the HUD follow another");

        // what the Car report carries of Check settings
        ValidationStore found = new ValidationStore(null);
        found.mark(Setting.HUD, "on", ValidationStore.State.VALIDATED, "exact", 0, "", 1L);
        found.mark(Setting.HUD, "height", ValidationStore.State.FAILED, "exact", 0, "car shows 3,\napp says 5", 2L);
        String said = CheckExport.summary(found);
        check(said.equals("Check settings: 1 passed, 1 failed, 0 not on this car\n  failed  cabin.hud.height  car shows 3, app says 5\n"),
                "report: the counts, and each failure on one line");
        check(CheckExport.log(Arrays.asList("{\"a\":1}", "{\"b\":2}")).equals("Check panel log (2 lines):\n{\"a\":1}\n{\"b\":2}\nEnd of check panel log\n"),
                "report: the log between its two lines");
        java.util.List<String> many = new java.util.ArrayList<>();
        for (int i = 0; i < CheckExport.MAX_LINES + 3; i++) many.add("line " + i);
        String cut = CheckExport.log(many);
        check(cut.startsWith("Check panel log (" + CheckExport.MAX_LINES + " lines, the earliest left out):\nline 3\n"), "report: a very long log keeps the latest");

        // a car update: marks made on the car's earlier software still count, and are asked about again
        File g2 = File.createTempFile("validation", ".json");
        g2.delete();
        ValidationStore before = new ValidationStore(g2);
        before.mark(Setting.HUD, "on", ValidationStore.State.VALIDATED, "exact", 0, "", 1L);
        ValidationStore first = new ValidationStore(g2, "build 1");
        check(!first.stale(first.get(Setting.HUD, "on")) && "build 1".equals(first.get(Setting.HUD, "on").software),
                "software: a mark from before it was recorded is taken to be from the software there now");
        first.mark(Setting.HUD, "height", ValidationStore.State.NOT_ON_CAR, "exact", 0, "", 2L);
        first.mark(Setting.HUD, "rotation", ValidationStore.State.FAILED, "exact", 0, "", 2L);
        Map<Setting, java.util.List<String>> has = new LinkedHashMap<>();
        has.put(Setting.HUD, Arrays.asList("on", "height", "rotation", "brightness"));
        check(CheckList.left(has, first, new java.util.HashSet<String>()).size() == 2 && first.staleCount() == 0,
                "software: unchanged, only the failed and the untested are left");
        ValidationStore updated = new ValidationStore(g2, "build 2");
        check(updated.visible(Setting.HUD, "on"), "software: changed, a pass still counts");
        check(updated.staleCount() == 2, "software: changed, the passed and the not-on-car marks want repeating");
        java.util.List<CheckList.Item> due = CheckList.left(has, updated, new java.util.HashSet<String>());
        check(due.size() == 4 && "brightness".equals(due.get(0).field), "software: changed, they come back, behind what was never tried");
        check(CheckExport.summary(updated).contains("  2 of these were marked before the car's software changed\n"), "software: the report says so");
        updated.mark(Setting.HUD, "on", ValidationStore.State.VALIDATED, "exact", 0, "", 3L);
        check(updated.staleCount() == 1 && !new ValidationStore(g2, "build 2").stale(new ValidationStore(g2, "build 2").get(Setting.HUD, "on")),
                "software: passing it again settles it, and that is kept");
        g2.delete();

        // rows the app no longer has are not kept as results
        File old = File.createTempFile("validation-old", ".json");
        java.nio.file.Files.write(old.toPath(), ("{\"fields\":{"
                + "\"cabin.welcome|ceremony\":{\"state\":\"FAILED\",\"note\":\"x\"},"
                + "\"body.tailgateheight|percent\":{\"state\":\"FAILED\",\"note\":\"x\"},"
                + "\"cabin.instrument|notAField\":{\"state\":\"FAILED\",\"note\":\"x\"},"
                + "\"cabin.hud|on\":{\"state\":\"VALIDATED\",\"note\":\"y\"}}}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ValidationStore kept = new ValidationStore(old);
        check(kept.count(ValidationStore.State.FAILED) == 0, "rows taken out of the app (a field or a setting) no longer count as failed");
        check(kept.count(ValidationStore.State.VALIDATED) == 1, "...and a row still checked is kept");
        check(new ValidationStore(old).count(ValidationStore.State.FAILED) == 0, "...and that is what was saved");
        old.delete();

        {
            // fields proven on a real car of this model are shown to every owner of it, with no check of their own
            ValidationStore ship = new ValidationStore(null, "build 1");
            check(!ship.visible(Setting.HUD, "on"), "no shipped list: nothing shown without a check");
            ship.shipped(() -> new LinkedHashSet<>(Arrays.asList("cabin.hud|on", "cabin.hud|height")));
            check(ship.visible(Setting.HUD, "on") && ship.visible(Setting.HUD, "height") && !ship.visible(Setting.HUD, "brightness"), "a shipped field is shown, an unlisted one is not");
            ship.mark(Setting.HUD, "height", ValidationStore.State.FAILED, "exact", 0, "this car does not do it", 1L);
            check(ship.visible(Setting.HUD, "on") && !ship.visible(Setting.HUD, "height"), "the owner's own failed check hides a shipped field on their car");
            ValidationStore later = new ValidationStore(null, "build 2");
            later.shipped(() -> new LinkedHashSet<>(Arrays.asList("cabin.hud|on")));
            later.mark(Setting.HUD, "brightness", ValidationStore.State.VALIDATED, "exact", 0, "", 1L);
            ValidationStore fresh = new ValidationStore(null, "build 3");
            check(!fresh.visible(Setting.HUD, "brightness"), "a new store has no marks of its own (sanity)");
            VehicleDef d = VehicleDef.parse("{\"schema\":1,\"id\":\"x\",\"name\":\"x\",\"status\":\"x\",\"identity\":{\"autoType\":[1]},\"validated\":[\"cabin.hud|on\"]}");
            check(d.validated.contains("cabin.hud|on") && d.validated.size() == 1, "the vehicle file's validated list is read");
        }
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
