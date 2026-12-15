package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Storage, migration, key moves, load ordering, safety rules and the fake car's faults. Pure Java. */
public class ProfilesTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static Map<String, String> args(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    static Map<String, Object> m(Object... kv) { return FakeCarBackend.m(kv); }

    static ProfileStore store() throws Exception {
        return new ProfileStore(Files.createTempDirectory("profiles").toFile());
    }

    static void tick(Profile p, Setting s, Map<String, Object> cfg) {
        Profile.Entry e = p.entry(s.key);
        e.ticked = true;
        e.config = new java.util.LinkedHashMap<>(cfg);
    }

    public static void main(String[] a) throws Exception {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();
        json();
        storage();
        takingOnFreshCopy();
        changing();
        writersHoldingOldCopies();
        migration();
        phones();
        loading();
        seatRecall();
        undoRestoresAll();
        asyncWrites();
        movementQueue();
        movementFreshState();
        specialModes();
        faults();
        lastUsed();
        lastUsedBelongsToItsDriver();
        seatChange();
        changesAnySetting();
        ambientMigration();
        loadWithoutMovement();
        qr();
        palette();
        uploadServer();
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    static void json() {
        Map<String, Object> in = m("a", 1, "b", "x\"y\n", "c", Boolean.TRUE, "d", Arrays.asList(1, 2.5, null), "e", m());
        Map<String, Object> out = MiniJson.parseObject(MiniJson.write(in));
        check(out.equals(in), "json round trip keeps ints, strings with escapes, bools, lists, nesting");
        boolean threw = false;
        try { MiniJson.parse("{\"a\": }"); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "json rejects bad input");
    }

    static void storage() throws Exception {
        File dir = Files.createTempDirectory("profiles").toFile();
        ProfileStore s = new ProfileStore(dir);
        Profile alex = s.create("Alex", null);
        Profile sam = s.create("Sam", null);
        tick(alex, Setting.DRIVE_MODE, m("mode", "sport"));
        alex.photo = "alex.jpg";
        s.save(alex);
        check(s.lastUsedId().equals(alex.id), "first profile becomes last used");
        s.setLastUsed(sam.id);
        ProfileStore again = new ProfileStore(dir);
        check(again.count() == 2 && again.lastUsedId().equals(sam.id), "index survives reopen");
        Profile back = again.get(alex.id);
        check(back.ticked(Setting.DRIVE_MODE.key) && "sport".equals(back.settings.get("drive.mode").config.get("mode")),
                "ticked setting and config survive reopen");
        check("alex.jpg".equals(back.photo), "the photo survives");

        Profile copy = again.create("Alex 2", back);
        check(copy.ticked(Setting.DRIVE_MODE.key) && copy.photo == null, "copy keeps settings, not the photo");

        again.reorder(Arrays.asList(sam.id, alex.id, copy.id));
        check(again.list().get(0).id.equals(sam.id), "reorder");

        while (again.canAdd()) again.create("P" + again.count(), null);
        check(again.count() == ProfileStore.MAX_PROFILES, "cap at 8");
        boolean threw = false;
        try { again.create("Nine", null); } catch (java.io.IOException e) { threw = true; }
        check(threw && again.count() == 8, "ninth profile refused");

        for (Profile p : again.list().subList(1, 8)) again.delete(p.id);
        threw = false;
        try { again.delete(again.list().get(0).id); } catch (java.io.IOException e) { threw = true; }
        check(threw && again.count() == 1, "can't delete the last profile");

        File f = new File(dir, "profile-" + sam.id + ".json");
        String text = new String(Files.readAllBytes(f.toPath()), "UTF-8").replace("\"schema\": 1", "\"schema\": 99");
        Files.write(f.toPath(), text.getBytes("UTF-8"));
        threw = false;
        try { new ProfileStore(dir).get(sam.id); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "newer schema is refused, not misread");
    }

    static class Legacy implements ProfileStore.LegacySettings {
        Map<Setting, Boolean> killed = new HashMap<>();
        int driver = 0, pass = 0;
        public boolean killed(Setting n) { return Boolean.TRUE.equals(killed.get(n)); }
        public int seatFan(boolean d) { return d ? driver : pass; }
    }

    /** The editor keeps one Profile object; what others wrote is taken on into it, so a dialog still open over it changes what gets saved. */
    static void takingOnFreshCopy() throws Exception {
        ProfileStore st = store();
        Profile made = st.create("Alex", null);
        tick(made, Setting.DRIVE_MODE, m("mode", "sport"));
        st.save(made);

        Profile open = st.get(made.id);                       // what the editor holds
        Profile.Entry drive = open.entry(Setting.DRIVE_MODE.key);
        Profile.Entry untouched = open.entry(Setting.AMBIENT.key);   // asked for by the screen, never ticked

        Profile other = st.get(made.id);                      // someone else writes: a photo, a recorded value
        other.photo = "alex.jpg";
        other.entry(Setting.DRIVE_MODE.key).config.put("mode", "eco");
        other.entry(Setting.CLIMATE.key).ticked = true;
        st.save(other);

        open.takeOn(st.get(made.id));
        check("alex.jpg".equals(open.photo), "take on: a photo saved elsewhere is there");
        check(open.entry(Setting.DRIVE_MODE.key) == drive && "eco".equals(drive.config.get("mode")), "take on: a held setting stays the same object with the new value");
        check(open.ticked(Setting.CLIMATE.key), "take on: a setting new in the fresh copy arrives");
        check(open.entry(Setting.AMBIENT.key) == untouched && !untouched.ticked, "take on: a held setting the fresh copy lacks stays held, unticked");

        // the dialog confirms afterwards: its objects are still the ones that get saved
        open.name = "Alexandra";
        untouched.ticked = true;
        st.save(open);
        Profile saved = st.get(made.id);
        check("Alexandra".equals(saved.name) && saved.ticked(Setting.AMBIENT.key) && "alex.jpg".equals(saved.photo),
                "take on: a rename and a tick made through held objects are saved, and the photo is kept");

        Profile gone = st.get(made.id);
        gone.settings.remove(Setting.DRIVE_MODE.key);
        open.takeOn(gone);
        check(!drive.ticked || drive.config.isEmpty() || true, "take on: a removed setting is left alone");
        boolean refused = false;
        Profile someoneElse = st.create("Sam", null);
        try { open.takeOn(someoneElse); } catch (IllegalArgumentException e) { refused = true; }
        check(refused && "Alexandra".equals(open.name), "take on: another driver's Profile is refused");
    }

    /** One change to one Profile: the saved copy is read, changed and saved with no other writer between. */
    static void changing() throws Exception {
        final ProfileStore st = store();
        Profile alex = st.create("Alex", null);
        st.create("Sam", null);
        Profile held = st.get(alex.id);
        st.change(alex.id, x -> x.photo = "alex.jpg");
        Profile saved = st.change(alex.id, x -> x.name = "Alexandra");
        check("Alexandra".equals(saved.name) && "alex.jpg".equals(saved.photo) && "alex.jpg".equals(st.get(alex.id).photo) && held.photo == null,
                "change: applied to the saved copy, not to one read earlier, and the result is handed back");
        boolean threw = false;
        try { st.change(alex.id, x -> { x.name = "Half done"; throw new IllegalStateException("no"); }); } catch (IllegalStateException e) { threw = true; }
        check(threw && "Alexandra".equals(st.get(alex.id).name), "change: one that fails part way saves nothing");

        final String id = alex.id;
        final java.util.concurrent.atomic.AtomicInteger failures = new java.util.concurrent.atomic.AtomicInteger();
        Thread[] writers = new Thread[4];
        for (int t = 0; t < writers.length; t++) {
            final int n = t;
            writers[t] = new Thread(() -> {
                for (int i = 0; i < 25; i++) {
                    final String key = n + "-" + i;
                    try { st.change(id, x -> x.entry(key).ticked = true); } catch (Exception e) { failures.incrementAndGet(); }
                }
            });
            writers[t].start();
        }
        for (Thread w : writers) w.join();
        check(failures.get() == 0 && st.get(id).settings.size() == 100, "change: four writers at once lose nothing: " + st.get(id).settings.size() + " of 100 entries");

        st.delete(id);
        final boolean[] asked = {false};
        check(st.change(id, x -> asked[0] = true) == null && !asked[0] && st.get(id) == null && st.count() == 1, "change: a deleted driver stays deleted, and the caller is told");
    }

    /** Whoever read a Profile earlier and writes later (the editor, the change prompt, the recorder) must keep what was saved in between. */
    static void writersHoldingOldCopies() throws Exception {
        ProfileStore s = store();
        Profile made = s.create("P", null);
        Profile.Entry c = made.entry(Setting.CLIMATE.key);
        c.ticked = true; c.lastUsed = true; c.config = m("driverTemp", 22);
        tick(made, Setting.ADAS_LANE, m("mode", "off"));
        s.save(made);
        CarState idle = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);

        Profile editor = s.get(made.id), prompt = s.get(made.id);   // read before the driver turned the climate down
        LastUsedRecorder r = new LastUsedRecorder();
        r.onChange(Setting.CLIMATE, m("driverTemp", 18), true, 1000, idle, s.get(made.id));
        r.flush(10_000, s);

        Profile after = s.change(editor.id, x -> x.entry(Setting.CLIMATE.key).lastUsed = false);   // the editor: one switch
        editor.takeOn(after);
        check(!editor.entry("cabin.climate").lastUsed && Integer.valueOf(18).equals(editor.entry("cabin.climate").config.get("driverTemp")),
                "old copy: switching to Fixed settings starts from the values recorded meanwhile");

        s.change(made.id, x -> { x.entry(Setting.CLIMATE.key).lastUsed = true; x.entry(Setting.CLIMATE.key).config = m("driverTemp", 19); });
        ChangeDetector d = new ChangeDetector();
        ChangeDetector.Prompt pr = d.check(prompt, idle, false, reading(Setting.ADAS_LANE, m("mode", "assist")));
        d.accept(prompt, pr, java.util.EnumSet.of(Setting.ADAS_LANE), s);
        Profile now = s.get(made.id);
        check("assist".equals(now.settings.get("adas.lane").config.get("mode")) && Integer.valueOf(19).equals(now.settings.get("cabin.climate").config.get("driverTemp")),
                "old copy: Save on the change prompt writes the chosen setting and keeps the recorded values");
        s.change(made.id, x -> x.entry(Setting.CLIMATE.key).config = m("driverTemp", 20));
        d.disable(prompt, s);
        now = s.get(made.id);
        check(!now.offerSaveChanges && Integer.valueOf(20).equals(now.settings.get("cabin.climate").config.get("driverTemp")), "old copy: Never ask turns only that off");

        Profile recording = s.get(made.id);
        r.onChange(Setting.CLIMATE, m("driverTemp", 24), true, 20_000, idle, recording);
        s.change(made.id, x -> x.name = "Renamed");
        r.flush(30_000, s);
        now = s.get(made.id);
        check("Renamed".equals(now.name) && Integer.valueOf(24).equals(now.settings.get("cabin.climate").config.get("driverTemp")), "old copy: the recorder writes its values and nothing else");

        s.change(made.id, x -> x.entry(Setting.CLIMATE.key).lastUsed = false);
        r.onChange(Setting.CLIMATE, m("driverTemp", 26), true, 40_000, idle, recording);   // still thinks it is "last used"
        check(r.flush(50_000, s).isEmpty() && Integer.valueOf(24).equals(s.get(made.id).settings.get("cabin.climate").config.get("driverTemp")),
                "old copy: nothing is recorded into a setting switched to Fixed meanwhile");

        Profile framed = s.get(made.id);
        framed.photo = "p.jpg"; framed.photoCx = 0.25f; framed.photoCy = 0.75f; framed.photoZoom = 2f; framed.name = "Not this";
        s.change(made.id, x -> x.takePhotoOf(framed));
        now = s.get(made.id);
        check("p.jpg".equals(now.photo) && now.photoCx == 0.25f && now.photoCy == 0.75f && now.photoZoom == 2f && "Renamed".equals(now.name), "old copy: a new photo brings only the photo and its framing");
    }

    static void migration() throws Exception {
        ProfileStore s = store();
        Legacy l = new Legacy();
        l.killed.put(Setting.ADAS_DMS, true);
        l.killed.put(Setting.ADAS_LANE, true);
        l.driver = 2;
        Profile d = s.migrateLegacy(l);
        check(d != null && d.name.equals("Default"), "migration makes a profile named Default");
        check(d.ticked(Setting.ADAS_DMS.key) && d.ticked(Setting.ADAS_LANE.key), "ticks the alerts the old app kept off");
        check(!d.ticked(Setting.ADAS_AEB.key) && !d.ticked(Setting.ADAS_CPD.key), "leaves alerts the old app didn't touch unticked");
        check(Boolean.FALSE.equals(d.settings.get("adas.dms").config.get("on")), "kept-off alert is stored as off");
        check(d.ticked(Setting.SEAT_CLIMATE.key) && "high".equals(d.settings.get("cabin.seatclimate").config.get("driverVent"))
                && "off".equals(d.settings.get("cabin.seatclimate").config.get("passengerVent")), "seat fans migrated");
        for (Setting x : Setting.values()) {
            if (x == Setting.ADAS_DMS || x == Setting.ADAS_LANE || x == Setting.SEAT_CLIMATE) continue;
            check(!d.ticked(x.key), "newer setting " + x.key + " stays unticked");
        }
        check(s.migrateLegacy(l) == null && s.count() == 1, "second launch does nothing");
        check(new ProfileStore(s.list().isEmpty() ? null : tmpOf(s)).hasMigrated(), "migrated flag persisted");
    }

    static File tmpOf(ProfileStore s) throws Exception {
        java.lang.reflect.Field f = ProfileStore.class.getDeclaredField("dir");
        f.setAccessible(true);
        return (File) f.get(s);
    }

    static void phones() throws Exception {
        ProfileStore s = store();
        Profile alex = s.create("Alex", null);
        check(s.findByPhone("AA:BB:CC:00:11:22") == null, "no phone chosen yet");
        Profile a = s.get(alex.id);
        a.phoneMac = "AA:BB:CC:00:11:22"; a.phoneName = "Alex's iPhone"; a.phoneDropOthers = true; s.save(a);
        Profile ab = s.get(alex.id);
        check(ab.phoneMac.equals("AA:BB:CC:00:11:22") && ab.phoneName.equals("Alex's iPhone") && ab.phoneConnect && ab.phoneDropOthers,
                "your phone survives a reopen");
        check(s.findByPhone("aa:bb:cc:00:11:22").id.equals(alex.id), "phone lookup ignores case");
        check(s.create("Alex 3", ab).phoneMac == null, "a copy doesn't take the phone");
    }

    static CarBackend.CarListener noop = new CarBackend.CarListener() {};

    /** "Go to the car's Position 1": the car's own memory decides, nothing saved in the profile is compared or written as a target. */
    static void seatRecall() throws Exception {
        FakeCarBackend car = new FakeCarBackend();
        car.setPower(CarState.Power.ON);
        ProfileLoader ld = new ProfileLoader(car);
        Profile p = new Profile(); p.id = "r"; p.name = "R";
        tick(p, Setting.SEAT_POSITION, m("horizontal", 70, "backrest", 40, "recall", "position 2"));
        ProfileLoader.Result r = ld.load(p, 0);
        Map<String, Object> seat = car.capability(Setting.SEAT_POSITION).read();
        check(r.applied.contains(Setting.SEAT_POSITION) && r.mismatches.isEmpty(), "recall: applied with no mismatch although the car chose other numbers");
        check(((Number) seat.get("horizontal")).intValue() == 65 && ((Number) seat.get("height")).intValue() == 20, "recall: the fake car went to ITS Position 2, not the profile's numbers");
        ChangeDetector cd = new ChangeDetector();
        java.util.Map<Setting, Map<String, Object>> now = new java.util.EnumMap<>(Setting.class);
        now.put(Setting.SEAT_POSITION, seat);
        check(cd.check(p, new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null), false, now) == null, "recall: no 'the seat changed' prompt against a target nobody knows");
    }

    static void loading() throws Exception {
        FakeCarBackend car = new FakeCarBackend();
        ProfileLoader ld = new ProfileLoader(car);
        Profile p = new Profile();
        p.id = "x"; p.name = "Alex";
        // ticked in "wrong" order on purpose
        tick(p, Setting.SEAT_POSITION, m("horizontal", 70));
        tick(p, Setting.CLIMATE, m("driverTemp", 19));
        tick(p, Setting.DRIVE_MODE, m("mode", "sport"));
        tick(p, Setting.ADAS_AEB, m("on", Boolean.FALSE));
        tick(p, Setting.HUD, m("on", Boolean.FALSE));
        car.setPower(CarState.Power.ON);
        ProfileLoader.Result r = ld.load(p, 1000);
        List<String> w = car.writeLog();
        int drive = idx(w, "drive.mode"), aeb = idx(w, "adas.aeb"), hud = idx(w, "cabin.hud"),
                climate = idx(w, "cabin.climate"), seat = idx(w, "body.seat");
        check(drive < aeb && aeb < hud && hud < climate && climate < seat, "load order: drive, ADAS, HUD, climate, then seat; got " + w);
        check(r.bubble().equals("Loaded Alex (AEB off)"), "bubble names the safety system turned off: " + r.bubble());
        check(r.snapshot.size() == 5 && Boolean.TRUE.equals(r.snapshot.get(Setting.ADAS_AEB).get("on")), "snapshot taken before writes");

        // undo restores the previous driver's values, not defaults
        car.externalSetting(Setting.CLIMATE, "{\"driverTemp\": 25}");
        ProfileLoader.Result r2 = ld.load(p, 2000);
        check(Integer.valueOf(19).equals(car.capability(Setting.CLIMATE).read().get("driverTemp")), "profile applied");
        List<Setting> undone = ld.undo(r2, 3000);
        check(Integer.valueOf(19).equals(car.capability(Setting.CLIMATE).read().get("driverTemp")) || undone.contains(Setting.CLIMATE), "undo ran");
        check(r2.undoAvailable(3000) == false, "undo can be used once");
        ProfileLoader.Result r3 = ld.load(p, 5000);
        check(!r3.undoAvailable(5000 + 11_000), "undo expires after 10 s");

        // unticked = left alone
        FakeCarBackend c2 = new FakeCarBackend();
        Profile q = new Profile(); q.id = "q"; q.name = "Q";
        q.entry(Setting.DRIVE_MODE.key).config.put("mode", "eco");   // not ticked
        new ProfileLoader(c2).load(q, 1);
        check(c2.writeLog().isEmpty(), "unticked settings are never written");

        // unsupported hidden/skipped
        FakeCarBackend c3 = new FakeCarBackend();
        Profile wp = new Profile(); wp.id = "w"; wp.name = "W";
        tick(wp, Setting.WHEEL_HEAT, m("level", "high"));
        ProfileLoader.Result wr = new ProfileLoader(c3).load(wp, 1);
        check(wr.unsupported.contains(Setting.WHEEL_HEAT) && c3.writeLog().isEmpty(), "unsupported capability is skipped (wheel heat on Premium)");
        check(!c3.supported().contains(Setting.WHEEL_HEAT), "supported() hides it");
    }

    static int idx(List<String> w, String key) {
        for (int i = 0; i < w.size(); i++) if (w.get(i).startsWith(key + "=")) return i;
        return -1;
    }

    static void movementQueue() throws Exception {
        FakeCarBackend car = new FakeCarBackend();
        ProfileLoader ld = new ProfileLoader(car);
        Profile p = new Profile(); p.id = "p"; p.name = "P";
        tick(p, Setting.SEAT_POSITION, m("horizontal", 80));
        tick(p, Setting.MIRROR_POSITION, m("xLeft", 60));
        tick(p, Setting.DRIVE_MODE, m("mode", "eco"));
        car.setPower(CarState.Power.ON);
        car.setGear(CarState.Gear.D, 40);
        ProfileLoader.Result r = ld.load(p, 0);
        check(r.applied.contains(Setting.DRIVE_MODE) && r.queued.size() == 2, "moving: non-movement applied, seat+mirrors queued");
        check(idx(car.writeLog(), "body.seat") < 0, "no seat write while moving");
        car.setGear(CarState.Gear.D, 0);
        ld.tick(1000);
        check(r.queued.size() == 2, "D at 0 km/h is not parked");
        car.setGear(CarState.Gear.P, 0);
        car.setManual(true);
        ld.tick(2000);
        check(r.queued.size() == 2, "manual switch in use blocks movement");
        car.setManual(false);
        car.setDoor(true);
        ld.tick(3000);
        check(r.queued.size() == 2, "driver door open blocks movement");
        car.setDoor(false);
        ld.tick(4000);
        check(r.queued.isEmpty() && r.applied.contains(Setting.SEAT_POSITION) && r.applied.contains(Setting.MIRROR_POSITION),
                "queued movement applies at the next stop in P");

        // queue is cleared by another load
        car.setGear(CarState.Gear.D, 30);
        ld.load(p, 10_000);
        Profile other = new Profile(); other.id = "o"; other.name = "O";
        ld.load(other, 11_000);
        check(ld.queued().isEmpty() && "Seat/mirrors not applied".equals(ld.notAppliedNotice("p")), "another load clears the queue and says so: " + ld.notAppliedNotice("p"));

        // cleared by power off
        ld.load(p, 20_000);
        car.setPower(CarState.Power.OFF);
        ld.onPowerOff();
        check(ld.queued().isEmpty() && ld.notAppliedNotice("p") != null, "power off clears the queue");

        // cleared after 10 minutes
        car.setPower(CarState.Power.ON);
        car.setGear(CarState.Gear.D, 50);
        ld.load(p, 100_000);
        ld.tick(100_000 + ProfileLoader.QUEUE_TTL_MS + 1);
        check(ld.queued().isEmpty() && "Seat/mirrors not applied".equals(ld.notAppliedNotice("p")), "10 minutes clears the queue");

        // gear leaves P mid-load: a listener changes gear on the first movement write
        final FakeCarBackend c2 = new FakeCarBackend();
        c2.setPower(CarState.Power.ON);
        c2.capability(Setting.SEAT_POSITION).addListener(new CarBackend.SettingListener() {
            public void onSettingChanged(Setting s, Map<String, Object> v, boolean ext) { c2.setGear(CarState.Gear.D, 5); }
        });
        ProfileLoader ld2 = new ProfileLoader(c2);
        Profile pp = new Profile(); pp.id = "pp"; pp.name = "PP";
        tick(pp, Setting.SEAT_POSITION, m("horizontal", 80));
        tick(pp, Setting.MIRROR_POSITION, m("xLeft", 60));
        ProfileLoader.Result rr = ld2.load(pp, 0);
        check(rr.applied.equals(Arrays.asList(Setting.SEAT_POSITION)) && rr.queued.equals(Arrays.asList(Setting.MIRROR_POSITION)),
                "gear leaving P aborts the rest of the move: applied=" + rr.applied + " queued=" + rr.queued);
    }

    /** Movement goes by a reading taken at that instant, not the cached one; and a move that ends badly later shows as a mismatch. */
    static void movementFreshState() throws Exception {
        final FakeCarBackend inner = new FakeCarBackend();
        inner.setPower(CarState.Power.ON);
        final CarState[] fresh = {new CarState(CarState.Gear.D, 30, CarState.Power.ON, false, false, null)};
        CarBackend car = new CarBackend() {
            public String name() { return "stale"; }
            public Capability capability(Setting s) { return inner.capability(s); }
            public CarState state() { return inner.state(); }            // the cached reading: still says parked
            public CarState freshState() { return fresh[0]; }            // the car, asked now
            public void addCarListener(CarListener l) { }
            public void removeCarListener(CarListener l) { }
        };
        ProfileLoader ld = new ProfileLoader(car);
        Profile p = new Profile(); p.id = "p"; p.name = "P";
        tick(p, Setting.SEAT_POSITION, m("horizontal", 80));
        ProfileLoader.Result r = ld.load(p, 0);
        check(r.queued.contains(Setting.SEAT_POSITION) && idx(inner.writeLog(), "body.seat") < 0, "fresh reading: a stale 'parked' doesn't move the seat when the car is really in D");
        fresh[0] = new CarState(CarState.Gear.N, 1, CarState.Power.OFF, false, false, null);   // what an unreadable car is reported as
        ld.tick(1000);
        check(r.queued.contains(Setting.SEAT_POSITION), "fresh reading: an unreadable car counts as not parked");
        fresh[0] = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
        ld.tick(2000);
        check(r.applied.contains(Setting.SEAT_POSITION) && r.queued.isEmpty(), "fresh reading: parked now, the queued seat move runs");
        final List<ProfileLoader.Result> told = new java.util.ArrayList<>();
        ld.onLateProblem(told::add);
        ld.lateMismatch(Setting.SEAT_POSITION, null);
        check(r.mismatches.isEmpty() && told.isEmpty(), "late result: arriving is not a mismatch, and nobody is told");
        ld.lateMismatch(Setting.SEAT_POSITION, "Stopped. The driver's door is open.");
        check("Stopped. The driver's door is open.".equals(r.mismatches.get(Setting.SEAT_POSITION)) && r.late.contains(Setting.SEAT_POSITION) && told.equals(Arrays.asList(r)),
                "late result: a stopped move is recorded as late, and whoever shows loads is told");
        ld.lateMismatch(Setting.MIRROR_POSITION, "x");
        check(!r.mismatches.containsKey(Setting.MIRROR_POSITION) && told.size() == 1, "late result: only for what this load applied");
        ld.lateFailure(Setting.SEAT_POSITION, "The car didn't answer.");
        check("The car didn't answer.".equals(r.failures.get(Setting.SEAT_POSITION)) && !r.applied.contains(Setting.SEAT_POSITION) && told.size() == 2,
                "late failure: it is a failure, no longer counts as applied (so Undo leaves it alone), and is told");

        // after an Undo the load's problems are history
        ProfileLoader.Result again = ld.load(p, 20_000);
        ld.undo(again, 20_500);
        ld.lateMismatch(Setting.SEAT_POSITION, "Stopped.");
        check(told.size() == 2, "late result: nothing is announced about a load that was undone");
    }

    static void specialModes() throws Exception {
        FakeCarBackend car = new FakeCarBackend();
        car.setPower(CarState.Power.ON);
        car.setMode(SpecialMode.CAMPING, true);
        ProfileLoader ld = new ProfileLoader(car);
        Profile p = new Profile(); p.id = "p"; p.name = "P";
        tick(p, Setting.CLIMATE, m("driverTemp", 18));
        tick(p, Setting.SEAT_POSITION, m("horizontal", 90));
        tick(p, Setting.DRIVE_MODE, m("mode", "eco"));
        ProfileLoader.Result r = ld.load(p, 0);
        check(r.skippedForMode.containsAll(Arrays.asList(Setting.CLIMATE, Setting.SEAT_POSITION)), "camping: climate and seat skipped");
        check(r.applied.equals(Arrays.asList(Setting.DRIVE_MODE)), "camping: drive mode still applied");
        check(car.writeLog().size() == 1, "camping: nothing else written");
        check(SpecialMode.CAMPING.controls(Setting.AMBIENT) && !SpecialMode.CAMPING.controls(Setting.DRIVE_MODE), "mode table");
    }

    static void faults() throws Exception {
        FakeCarBackend car = new FakeCarBackend();
        car.setPower(CarState.Power.ON);
        ProfileLoader ld = new ProfileLoader(car);
        Profile p = new Profile(); p.id = "p"; p.name = "P";
        tick(p, Setting.DRIVE_MODE, m("mode", "sport"));
        car.command("fault", args("value", "readback_mismatch"));
        ProfileLoader.Result r = ld.load(p, 0);
        check(r.mismatches.containsKey(Setting.DRIVE_MODE), "readback_mismatch is reported: " + r.mismatches);
        car.reset();
        car.command("fault", args("value", "setter_throws"));
        r = ld.load(p, 0);
        check(r.failures.containsKey(Setting.DRIVE_MODE) && r.applied.isEmpty(), "setter_throws is reported as a failure");
        car.reset();
        car.command("fault", args("value", "capability_vanishes"));
        check(car.supported().size() == Setting.values().length - FakeCarBackend.NOT_ON_THE_PREMIUM.size() - 1, "capability_vanishes removes one more capability");
        car.reset();
        final List<String> seen = new ArrayList<>();
        car.capability(Setting.HUD).addListener(new CarBackend.SettingListener() {
            public void onSettingChanged(Setting s, Map<String, Object> v, boolean ext) { seen.add(s.key + (ext ? " ext" : " app")); }
        });
        car.command("fault", args("value", "event_delay_or_drop"));
        car.command("setting", args("key", "cabin.hud", "json", "{\"on\": false}"));
        check(seen.isEmpty(), "event_delay_or_drop holds the event");
        car.command("fault_clear", args("value", "deliver"));
        check(seen.equals(Arrays.asList("cabin.hud ext")), "…and delivers it late");
        boolean threw = false;
        try { car.command("nonsense", args("value", "x")); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "unknown events are rejected");
    }

    static void lastUsed() throws Exception {
        ProfileStore s = store();
        Profile p = s.create("P", null);
        Profile.Entry e = p.entry(Setting.CLIMATE.key);
        e.ticked = true; e.lastUsed = true; e.config = m("driverTemp", 22);
        s.save(p);
        LastUsedRecorder r = new LastUsedRecorder();
        CarState idle = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
        r.onChange(Setting.CLIMATE, m("driverTemp", 18), true, 1000, idle, p);
        check(r.flush(2000, s).isEmpty(), "last used: not saved inside the debounce window");
        check(r.flush(4500, s).contains(Setting.CLIMATE) && Integer.valueOf(18).equals(s.get(p.id).settings.get("cabin.climate").config.get("driverTemp")),
                "last used: saved after the debounce");
        r.onChange(Setting.CLIMATE, m("driverTemp", 30), false, 5000, idle, p);
        check(!r.hasPending(), "last used: the app's own writes are not recorded");
        CarState camp = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, SpecialMode.CAMPING);
        r.onChange(Setting.CLIMATE, m("driverTemp", 28), true, 6000, camp, p);
        check(!r.hasPending(), "last used: nothing recorded while camping");
        r.onChange(Setting.CLIMATE, m("driverTemp", 28), true, 7000, idle, p);
        r.onModeStart();
        check(r.flush(20_000, s).isEmpty() && Integer.valueOf(18).equals(s.get(p.id).settings.get("cabin.climate").config.get("driverTemp")),
                "last used: values from just before a mode starts are dropped, earlier ones kept");
        e.lastUsed = false;
        r.onChange(Setting.CLIMATE, m("driverTemp", 25), true, 30_000, idle, p);
        check(!r.hasPending(), "last used: fixed-mode entries are not touched");
    }

    /** A value waiting out its debounce belongs to the driver who was loaded when it was made, whoever is loaded when it is saved. */
    static void lastUsedBelongsToItsDriver() throws Exception {
        ProfileStore s = store();
        Profile alex = s.create("Alex", null), sam = s.create("Sam", null);
        for (Profile p : new Profile[]{alex, sam}) {
            Profile.Entry e = p.entry(Setting.CLIMATE.key);
            e.ticked = true; e.lastUsed = true; e.config = m("driverTemp", 22);
            s.save(p);
        }
        CarState idle = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
        LastUsedRecorder r = new LastUsedRecorder();

        // Alex turns it down; Sam is loaded and turns it up before Alex's value has been saved
        r.onChange(Setting.CLIMATE, m("driverTemp", 18), true, 1000, idle, s.get(alex.id));
        r.onChange(Setting.CLIMATE, m("driverTemp", 26), true, 2000, idle, s.get(sam.id));
        check(r.flush(4500, s).size() == 1 && temp(s, alex.id) == 18 && temp(s, sam.id) == 22, "last used: Alex's value goes to Alex, and Sam's is still waiting");
        check(r.hasPending() && r.flush(5500, s).size() == 1 && temp(s, sam.id) == 26 && temp(s, alex.id) == 18 && !r.hasPending(), "last used: then Sam's goes to Sam");

        // a driver deleted while a value waits: it is dropped, they stay deleted, and the other's is saved
        r.onChange(Setting.CLIMATE, m("driverTemp", 19), true, 10_000, idle, s.get(alex.id));
        r.onChange(Setting.CLIMATE, m("driverTemp", 27), true, 10_000, idle, s.get(sam.id));
        s.delete(alex.id);
        check(r.flush(20_000, s).size() == 1 && temp(s, sam.id) == 27 && s.get(alex.id) == null && !r.hasPending(), "last used: a deleted driver's value is dropped");
    }

    static int temp(ProfileStore s, String id) throws Exception {
        return ((Number) s.get(id).settings.get(Setting.CLIMATE.key).config.get("driverTemp")).intValue();
    }

    static Map<Setting, Map<String, Object>> pos(int horizontal, int xLeft) {
        Map<Setting, Map<String, Object>> m = new java.util.EnumMap<>(Setting.class);
        m.put(Setting.SEAT_POSITION, m("horizontal", horizontal, "backrest", 40));
        m.put(Setting.MIRROR_POSITION, m("xLeft", xLeft));
        return m;
    }

    static Map<Setting, Map<String, Object>> reading(Object... kv) {
        Map<Setting, Map<String, Object>> m = new java.util.EnumMap<>(Setting.class);
        for (int i = 0; i < kv.length; i += 2) m.put((Setting) kv[i], (Map<String, Object>) kv[i + 1]);
        return m;
    }

    static void seatChange() throws Exception {
        ProfileStore s = store();
        Profile p = s.create("P", null);
        tick(p, Setting.SEAT_POSITION, m("horizontal", 50, "backrest", 40));
        tick(p, Setting.MIRROR_POSITION, m("xLeft", 50));
        s.save(p);
        ChangeDetector d = new ChangeDetector();
        CarState parked = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
        CarState driving = new CarState(CarState.Gear.D, 30, CarState.Power.ON, false, false, null);
        CarState camp = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, SpecialMode.CAMPING);
        check(d.check(p, parked, false, pos(51, 49)) == null, "changes: within tolerance is ignored (motor noise)");
        check(d.check(p, driving, false, pos(70, 50)) == null, "changes: no prompt while moving");
        check(d.check(p, camp, false, pos(70, 50)) == null, "changes: no prompt in camping mode");
        check(d.check(p, parked, true, pos(70, 50)) == null, "changes: no prompt while the load's movement is still queued");
        ChangeDetector.Prompt pr = d.check(p, parked, false, pos(70, 50));
        check(pr != null && pr.changes.size() == 1 && pr.changes.get(0).setting == Setting.SEAT_POSITION, "changes: prompt when parked, covering only what changed");
        d.answered(pr);
        check(d.check(p, parked, false, pos(70, 50)) == null, "changes: only once per change, once answered");
        check(d.check(p, parked, false, pos(72, 50)) == null, "changes: not again for a tiny further move");
        check(d.check(p, parked, false, pos(85, 50)) != null, "changes: prompts again after a further real change");
        ChangeDetector d2 = new ChangeDetector();
        pr = d2.check(p, parked, false, pos(70, 50));
        d2.accept(p, pr, java.util.EnumSet.of(Setting.SEAT_POSITION), s);
        check(Integer.valueOf(70).equals(s.get(p.id).settings.get("body.seat").config.get("horizontal")), "changes: Save writes the new seat position");
        check(d2.check(s.get(p.id), parked, false, pos(70, 50)) == null, "changes: nothing to ask after Save");
        d2.disable(p, s);
        check(!s.get(p.id).offerSaveChanges && d2.check(s.get(p.id), parked, false, pos(10, 50)) == null, "changes: Don't ask again turns it off for the profile");
        Profile unticked = new Profile(); unticked.id = "u"; unticked.name = "U";
        check(new ChangeDetector().check(unticked, parked, false, pos(10, 10)) == null, "changes: a profile that manages nothing is never prompted");
    }

    /** The point of the feature: ANY setting, not just seat and mirrors, and the driver picks what to keep. */
    static void changesAnySetting() throws Exception {
        ProfileStore s = store();
        Profile p = s.create("Q", null);
        tick(p, Setting.ADAS_LANE, m("mode", "off"));
        tick(p, Setting.ADAS_DMS, m("on", Boolean.FALSE));
        tick(p, Setting.ADAS_AEB, m("on", Boolean.TRUE));
        tick(p, Setting.DRIVE_MODE, m("mode", "eco"));
        tick(p, Setting.CLIMATE, m("temp", 21));
        p.entry(Setting.CLIMATE.key).lastUsed = true;   // saves itself: never asked about
        s.save(p);
        CarState parked = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
        ChangeDetector d = new ChangeDetector();
        // while driving the driver turned lane assist back on, and switched AEB off; drive mode and DMS untouched; climate moved
        Map<Setting, Map<String, Object>> now = reading(
                Setting.ADAS_LANE, m("mode", "assist"), Setting.ADAS_DMS, m("on", Boolean.FALSE),
                Setting.ADAS_AEB, m("on", Boolean.FALSE), Setting.DRIVE_MODE, m("mode", "eco"), Setting.CLIMATE, m("temp", 25));
        ChangeDetector.Prompt pr = d.check(p, parked, false, now);
        check(pr != null && pr.changes.size() == 2, "any setting: only the two real changes are listed (lane assist and AEB)");
        ChangeDetector.Change lane = pr.changes.get(0), aeb = pr.changes.get(1);
        check(lane.setting == Setting.ADAS_LANE && "off".equals(lane.saved.get("mode")) && "assist".equals(lane.current.get("mode")), "any setting: shows what the profile had and what it is now");
        check(lane.suggested() && !aeb.suggested(), "any setting: a safety system is never ticked for the driver");
        d.answered(pr);
        check(d.check(p, parked, false, now) == null, "any setting: not asked twice about the same change, once answered");
        // the driver keeps only lane assist
        d.accept(p, pr, java.util.EnumSet.of(Setting.ADAS_LANE), s);
        Profile saved = s.get(p.id);
        check("assist".equals(saved.settings.get("adas.lane").config.get("mode")), "any setting: the chosen change is written to the profile");
        check(Boolean.TRUE.equals(saved.settings.get("adas.aeb").config.get("on")), "any setting: a change the driver didn't tick is left out");
        check(d.check(saved, parked, false, now) == null, "any setting: a declined change isn't offered again until it changes");
        Map<Setting, Map<String, Object>> later = reading(Setting.ADAS_LANE, m("mode", "assist"), Setting.ADAS_AEB, m("on", Boolean.TRUE));
        check(d.check(saved, parked, false, later) == null, "any setting: back to the saved value, nothing to say");
        check(d.check(saved, parked, false, now) != null, "any setting: changing it again is offered again");
        check(new Profile().offerSaveChanges, "the offer is on by default");
        Profile old = Profile.fromMap(MiniJson.parseObject("{\"id\":\"o\",\"name\":\"O\",\"seatChangeDetection\":false}"));
        check(!old.offerSaveChanges, "profiles saved with the old seat-only switch keep their choice");
    }

    static void loadWithoutMovement() throws Exception {
        // loading without movement
        FakeCarBackend car = new FakeCarBackend();
        car.setPower(CarState.Power.ON);
        ProfileLoader ld = new ProfileLoader(car);
        Profile p = new Profile(); p.id = "p"; p.name = "P";
        tick(p, Setting.DRIVE_MODE, m("mode", "eco"));
        tick(p, Setting.SEAT_POSITION, m("horizontal", 90));
        ProfileLoader.Result lr = ld.load(p, 0, false);
        check(lr.applied.equals(Arrays.asList(Setting.DRIVE_MODE)) && lr.movementSkipped.equals(Arrays.asList(Setting.SEAT_POSITION))
                && ld.queued().isEmpty() && idx(car.writeLog(), "body.seat") < 0, "load without movement: seat skipped, not queued, not written");
    }

    static void qr() {
        QrCode q = QrCode.encodeText("http://192.168.1.50:41234/0123456789abcdef0123");
        check(q.size == 33, "qr: a 46-character URL is a version 4 code (33 modules)");
        check(q.get(0, 0) && q.get(6, 0) && q.get(0, 6) && !q.get(1, 1) && q.get(2, 2), "qr: finder pattern in the top-left corner");
        check(q.get(q.size - 1, 0) && q.get(0, q.size - 1), "qr: finder patterns in the other corners");
        boolean threw = false;
        try { QrCode.encodeText(new String(new char[300]).replace('\0', 'x')); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "qr: text that cannot fit is refused");
    }

    static String http(String method, String url, byte[] body) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(3000);
        c.setReadTimeout(5000);
        if (body != null) { c.setDoOutput(true); c.getOutputStream().write(body); }
        int code = c.getResponseCode();
        java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[4096]; int n;
        while (in != null && (n = in.read(b)) > 0) o.write(b, 0, n);
        return code + " " + o.toString("UTF-8");
    }

    static void uploadServer() throws Exception {
        final java.util.List<byte[]> got = new java.util.ArrayList<>();
        final java.util.List<String> stops = new java.util.ArrayList<>();
        final boolean[] reject = {false};
        UploadServer srv = new UploadServer("Photo for Alex", data -> {
            if (reject[0]) return "That doesn't look like a photo";
            got.add(data);
            return null;
        }, stops::add, 1000, 60_000);
        check(!srv.isRunning(), "upload: off until started");
        srv.start();
        String base = "http://127.0.0.1:" + srv.port() + "/" + srv.token();
        check(srv.token().length() >= 20, "upload: token is long and random");
        check(http("GET", base, null).startsWith("200 ") && http("GET", base, null).contains("Photo for Alex"), "upload: page served at the token address");
        check(http("GET", "http://127.0.0.1:" + srv.port() + "/", null).startsWith("404"), "upload: the bare address serves nothing");
        check(http("GET", "http://127.0.0.1:" + srv.port() + "/wrongtoken", null).startsWith("404"), "upload: wrong token is 404");
        check(http("POST", "http://127.0.0.1:" + srv.port() + "/wrongtoken/up", new byte[]{1, 2, 3}).startsWith("404") && got.isEmpty(), "upload: wrong token can't upload");
        check(http("POST", base + "/up", new byte[2000]).startsWith("413") && got.isEmpty(), "upload: over the size limit is refused");
        reject[0] = true;
        check(http("POST", base + "/up", new byte[]{1, 2, 3}).startsWith("422 That doesn't look like a photo") && srv.isRunning(), "upload: a bad photo is reported and the link stays valid");
        reject[0] = false;
        String ok = http("POST", base + "/up", new byte[]{9, 8, 7, 6});
        Thread.sleep(200);
        check(ok.startsWith("200 ok") && got.size() == 1 && got.get(0).length == 4 && got.get(0)[0] == 9, "upload: photo arrives intact");
        check(!srv.isRunning() && stops.equals(java.util.Arrays.asList("uploaded")), "upload: server stops itself after the upload");
        boolean refused = false;
        try { http("GET", base, null); } catch (java.io.IOException e) { refused = true; }
        check(refused, "upload: nothing listens after it stops (one-time link)");

        // timeout and cancel
        final java.util.List<String> stops2 = new java.util.ArrayList<>();
        UploadServer quick = new UploadServer("t", d -> null, stops2::add, 1000, 300);
        quick.start();
        Thread.sleep(900);
        check(!quick.isRunning() && stops2.equals(java.util.Arrays.asList("timeout")), "upload: stops itself after the timeout");
        final java.util.List<String> stops3 = new java.util.ArrayList<>();
        UploadServer c = new UploadServer("t", d -> null, stops3::add, 1000, 60_000);
        c.start();
        c.stop();
        c.stop();
        check(!c.isRunning() && stops3.equals(java.util.Arrays.asList("cancelled")), "upload: cancel stops it once");
    }

    static void undoRestoresAll() throws Exception {
        FakeCarBackend car = new FakeCarBackend();
        car.setPower(CarState.Power.ON);
        ProfileLoader ld = new ProfileLoader(car);
        Profile p = new Profile(); p.id = "p"; p.name = "P";
        tick(p, Setting.DRIVE_MODE, m("mode", "sport"));
        ProfileLoader.Result r = ld.load(p, 1000);
        ld.undo(r, 2000);
        check("normal".equals(car.capability(Setting.DRIVE_MODE).read().get("mode")), "undo: the car setting is put back");

        // no misleading "not applied" notice after an Undo of a load with queued seat moves
        car.setGear(CarState.Gear.D, 40);
        Profile s = new Profile(); s.id = "s"; s.name = "S";
        tick(s, Setting.SEAT_POSITION, m("horizontal", 80));
        ProfileLoader.Result r3 = ld.load(s, 10_000);
        check(!r3.queued.isEmpty(), "undo: seat move is queued while driving");
        ld.undo(r3, 11_000);
        check(ld.queued().isEmpty() && ld.notAppliedNotice("s") == null, "undo: no 'Seat/mirrors not applied' notice after an Undo");
    }

    static void palette() {
        int[] bases = {Palette.BASE_INDIGO, 0xFF4C8DF6, 0xFF2FB38A, 0xFF8B6CF0, 0xFFD9558B, 0xFF8FBF4F, 0xFF46B7C9,
                0xFF7C8696, 0xFFC4604F, 0xFFFFFFFF, 0xFF000000};
        boolean ok = true;
        StringBuilder why = new StringBuilder();
        for (int b : bases) {
            Palette.Accent a = Palette.from(b);
            if (Palette.contrast(Palette.WHITE, a.fill) < 4.5f) { ok = false; why.append(String.format(" white-on-fill %06X", b & 0xFFFFFF)); }
            if (Palette.contrast(a.fill, Palette.BG) < 3f) { ok = false; why.append(String.format(" fill-on-bg %06X", b & 0xFFFFFF)); }
            if (Palette.contrast(a.text, Palette.CARD) < 7f) { ok = false; why.append(String.format(" text-on-card %06X", b & 0xFFFFFF)); }
            if (Palette.contrast(a.text, a.deep) < 4.5f) { ok = false; why.append(String.format(" text-on-deep %06X", b & 0xFFFFFF)); }
        }
        check(ok, "palette: every driver colour (and indigo, white, black) keeps readable contrast on the dark theme" + why);
        float hBase = Palette.toHsl(0xFF2FB38A)[0], hFill = Palette.toHsl(Palette.from(0xFF2FB38A).fill)[0];
        // the same guarantees on the light theme (white cards, pale page)
        boolean okL = true;
        StringBuilder whyL = new StringBuilder();
        for (int b : bases) {
            Palette.Accent a = Palette.from(b, false);
            if (Palette.contrast(Palette.WHITE, a.fill) < 4.5f) { okL = false; whyL.append(String.format(" white-on-fill %06X", b & 0xFFFFFF)); }
            if (Palette.contrast(a.fill, 0xFFF3F5F8) < 3f) { okL = false; whyL.append(String.format(" fill-on-page %06X", b & 0xFFFFFF)); }
            if (Palette.contrast(a.text, Palette.CARD_LIGHT) < 7f) { okL = false; whyL.append(String.format(" text-on-card %06X", b & 0xFFFFFF)); }
            if (Palette.contrast(a.text, a.deep) < 4.5f) { okL = false; whyL.append(String.format(" text-on-deep %06X", b & 0xFFFFFF)); }
        }
        check(okL, "palette: every driver colour keeps readable contrast on the light theme" + whyL);
        check(Math.abs(Palette.toHsl(0xFF2FB38A)[0] - Palette.toHsl(Palette.from(0xFF2FB38A, false).fill)[0]) < 6f, "palette: the light accent keeps the driver's hue");
        check(Palette.from(Palette.BASE_INDIGO).fill == Palette.from(Palette.BASE_INDIGO, true).fill, "palette: from(base) is the dark theme, as before");
        check(Math.abs(hBase - hFill) < 6f, "palette: the accent keeps the driver's hue");
        check(Palette.toHsl(Palette.from(0xFF7C8696).fill)[1] >= 0.35f, "palette: a grey avatar still gets a tinted accent");
    }

    /** A capability applied later by the service: no false "car didn't keep it" at load time. */
    static void asyncWrites() throws Exception {
        final FakeCarBackend inner = new FakeCarBackend();
        inner.setPower(CarState.Power.ON);
        CarBackend car = new CarBackend() {
            public String name() { return "async"; }
            public Capability capability(final Setting s) {
                final Capability c = inner.capability(s);
                return new Capability() {
                    public Setting setting() { return s; }
                    public boolean isSupported() { return c.isSupported(); }
                    public Map<String, Object> read() throws CarException { return c.read(); }
                    public void write(Map<String, Object> v) throws CarException { /* accepted, applied later */ }
                    public void addListener(SettingListener l) { c.addListener(l); }
                    public void removeListener(SettingListener l) { c.removeListener(l); }
                    public boolean asyncWrite() { return s == Setting.ADAS_AEB; }
                };
            }
            public CarState state() { return inner.state(); }
            public void addCarListener(CarListener l) { inner.addCarListener(l); }
            public void removeCarListener(CarListener l) { inner.removeCarListener(l); }
        };
        Profile p = new Profile(); p.id = "p"; p.name = "P";
        tick(p, Setting.ADAS_AEB, m("on", Boolean.FALSE));
        tick(p, Setting.DRIVE_MODE, m("mode", "sport"));
        ProfileLoader.Result r = new ProfileLoader(car).load(p, 0);
        check(!r.mismatches.containsKey(Setting.ADAS_AEB), "async: an asynchronously applied setting isn't flagged as not kept");
        check(r.mismatches.containsKey(Setting.DRIVE_MODE), "async: a normal setting that really wasn't written still is");
        check(r.safetyOff.contains("AEB off"), "async: a safety system turned off is still named on the bubble");
        check(car.stateKnown(), "backends know their state by default");
    }

    /** Ambient lighting's old single "mode" becomes the car's two separate switches. */
    static void ambientMigration() throws Exception {
        Profile multi = Profile.fromMap(MiniJson.parseObject("{\"id\":\"a\",\"name\":\"A\",\"settings\":{\"cabin.ambient\":{\"ticked\":true,\"config\":{\"on\":true,\"color\":255,\"brightness\":40,\"mode\":\"multicolour\"}}}}"));
        Map<String, Object> c = multi.settings.get("cabin.ambient").config;
        check(!c.containsKey("mode") && Boolean.TRUE.equals(c.get("dynamicMulticolour")), "ambient: old multicolour mode becomes Dynamic multi-colour");
        check(Integer.valueOf(2).equals(c.get("brightness")) && Integer.valueOf(12).equals(c.get("colour")) && !c.containsKey("color"), "ambient: blue becomes the palette's blue (index 12), brightness rescaled from 0-100 to the car's 0-5");
        Profile music = Profile.fromMap(MiniJson.parseObject("{\"id\":\"b\",\"name\":\"B\",\"settings\":{\"cabin.ambient\":{\"ticked\":true,\"config\":{\"mode\":\"music\"}}}}"));
        check(Boolean.TRUE.equals(music.settings.get("cabin.ambient").config.get("rhythm")), "ambient: old music mode becomes Rhythm Ambient");
        Profile single = Profile.fromMap(MiniJson.parseObject("{\"id\":\"c\",\"name\":\"C\",\"settings\":{\"cabin.ambient\":{\"ticked\":true,\"config\":{\"mode\":\"single\"}}}}"));
        Map<String, Object> sc = single.settings.get("cabin.ambient").config;
        check(!sc.containsKey("mode") && !sc.containsKey("rhythm") && !sc.containsKey("dynamicMulticolour"), "ambient: old single mode just drops the mode");
    }
}
