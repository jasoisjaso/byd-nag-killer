package com.chrisfriday.driverprofiles.profiles;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Mac-side tests for LoadHistory: the record of who is loaded and the Undo bookkeeping. Run by test/run.sh. */
public class LoadHistoryTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** Stands in for the app's preferences, kept alive across LoadHistory instances like a real restart. */
    static final class Mem implements LoadHistory.Storage {
        final Map<String, Object> m = new HashMap<>();
        public String string(String key) { return (String) m.get(key); }
        public long number(String key) { Object v = m.get(key); return v == null ? 0 : (Long) v; }
        public void write(Map<String, Object> changes) {
            for (Map.Entry<String, Object> e : changes.entrySet()) { if (e.getValue() == null) m.remove(e.getKey()); else m.put(e.getKey(), e.getValue()); }
        }
    }

    private static String names(ProfileStore s, int n) throws java.io.IOException {
        StringBuilder out = new StringBuilder();
        for (Profile p : s.recentlyUsed(n)) out.append(out.length() == 0 ? "" : ",").append(p.name);
        return out.toString();
    }

    public static void main(String[] args) throws Exception {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();
        ProfileStore store = new ProfileStore(Files.createTempDirectory("lh").toFile());
        store.create("Alex", null);
        store.create("Sam", null);
        String alex = store.list().get(0).id, sam = store.list().get(1).id;
        Mem mem = new Mem();
        List<String> warnings = new ArrayList<>();
        LoadHistory h = new LoadHistory(mem, store, warnings::add);

        check(h.activeId() == null && h.activeAt() == 0, "fresh: nobody is loaded");

        h.loaded(alex, 1000);
        check(alex.equals(h.activeId()) && h.activeAt() == 1000, "load: the profile becomes the loaded one");
        check(alex.equals(store.lastUsedId()), "load: it is also the last profile used");

        h.loaded(sam, 2000);
        check(sam.equals(h.activeId()), "second load: Sam replaces Alex");

        check(h.undo(sam), "undo: reverts the last load");
        check(alex.equals(h.activeId()) && h.activeAt() == 1000, "undo: Alex is the loaded profile again, as of when he was loaded");
        check(alex.equals(store.lastUsedId()), "undo: the last profile used is Alex again");
        check(!h.undo(sam), "undo: a second undo does nothing");

        // the two drivers the home screen card shows: the latest loaded first
        java.io.File dir = Files.createTempDirectory("recent").toFile();
        ProfileStore r = new ProfileStore(dir);
        String a = r.create("Alex", null).id, b = r.create("Sam", null).id, c = r.create("Kim", null).id;
        check(names(r, 2).equals("Alex,Sam"), "recent: before any load, the drivers' own order");
        LoadHistory rh = new LoadHistory(new Mem(), r, warnings::add);
        rh.loaded(c, 100);
        check(names(r, 2).equals("Kim,Alex"), "recent: one load leads, the rest follow in order");
        rh.loaded(b, 200);
        check(names(r, 2).equals("Sam,Kim"), "recent: the last two loaded, latest first");
        rh.loaded(b, 250);
        check(names(r, 2).equals("Sam,Kim"), "recent: loading the same driver again doesn't push the other out");
        rh.loaded(a, 300);
        check(rh.undo(a) && names(r, 3).equals("Sam,Kim,Alex"), "recent: undo puts the list back, not just the first of it");
        check(names(new ProfileStore(dir), 2).equals("Sam,Kim"), "recent: kept over a restart");
        r.delete(b);
        check(names(r, 2).equals("Kim,Alex"), "recent: a deleted driver drops out");
        check(names(r, 5).equals("Kim,Alex"), "recent: never more than there are");
        java.io.File index = new java.io.File(dir, "index.json");   // an index written before the list was kept
        Files.write(index.toPath(), ("{\"schema\":1,\"order\":[\"" + a + "\",\"" + c + "\"],\"lastUsed\":\"" + c + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        check(names(new ProfileStore(dir), 2).equals("Kim,Alex"), "recent: an older install starts from its last used driver");

        // nothing loaded before: undoing the first load leaves nobody loaded and no history
        Mem fresh = new Mem();
        LoadHistory f = new LoadHistory(fresh, store, warnings::add);
        f.loaded(alex, 500);
        check(f.undo(alex) && f.activeId() == null && f.activeAt() == 0,
                "undo of the very first load: nobody is loaded");

        // another profile was loaded since: undo must not wipe it out
        Mem guard = new Mem();
        LoadHistory g = new LoadHistory(guard, store, warnings::add);
        g.loaded(alex, 100);
        g.loaded(sam, 200);
        check(!g.undo(alex) && sam.equals(g.activeId()), "undo of a load that is no longer the latest is refused");

        // a restart keeps the records but not the Undo
        LoadHistory restarted = new LoadHistory(guard, store, warnings::add);
        check(sam.equals(restarted.activeId()), "restart: who is loaded survives");
        check(!restarted.undo(sam), "restart: but there is nothing to undo any more");

        // setActive
        h.setActive(null, 3000);
        check(h.activeId() == null && h.activeAt() == 3000, "setActive(null): nobody is loaded, and when that happened is recorded");
        h.setActive(sam, 4000);
        check(sam.equals(h.activeId()) && h.activeAt() == 4000, "setActive: a profile can be marked loaded without it being a load");
        check(!h.undo(sam), "setActive: it isn't a load, so it can't be undone");

        // a switch-off is remembered, over a restart too, until the switch-on is answered by a picker or a load
        Mem power = new Mem();
        LoadHistory s = new LoadHistory(power, store, warnings::add);
        s.loaded(alex, 100);
        check(!s.isSwitchedOff(), "switch-off: none since a load");
        s.switchedOff();
        check(s.isSwitchedOff() && new LoadHistory(power, store, warnings::add).isSwitchedOff(), "switch-off: remembered, over a restart too");
        s.switchOnAnswered();
        check(!s.isSwitchedOff() && alex.equals(s.activeId()), "switch-on answered: forgotten, the loaded driver stays");
        s.switchedOff();
        s.loaded(sam, 200);
        check(!s.isSwitchedOff(), "a load answers it too");

        check(warnings.isEmpty(), "no warnings on the happy path");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
