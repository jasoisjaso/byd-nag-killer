package com.chrisfriday.driverprofiles.profiles;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Mac-side tests for StagedPhotos: which staged file goes to which profile, and when a file is left, set aside or never taken twice. Run by test/run.sh. */
public class StagedPhotosTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** A staging folder in memory. {@code canDelete} false is a folder the app can read but not write to. */
    static final class MemFolder implements StagedPhotos.Folder {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        final Map<String, Long> modified = new LinkedHashMap<>();
        boolean canDelete = true;
        final List<String> failed = new ArrayList<>();
        void put(String name, int len, long mod) { files.put(name, new byte[len]); modified.put(name, mod); }
        public List<StagedPhotos.Entry> list() {
            List<StagedPhotos.Entry> out = new ArrayList<>();
            for (String n : files.keySet()) out.add(new StagedPhotos.Entry(n, files.get(n).length, modified.get(n)));
            return out;
        }
        public byte[] read(String name) { return files.get(name); }
        public void delete(String name) { if (canDelete) files.remove(name); }
        public void markFailed(String name) { failed.add(name); files.put(name + ".failed", files.remove(name)); modified.put(name + ".failed", modified.get(name)); }
    }

    static final class Seen implements StagedPhotos.Seen {
        final Set<String> s = new HashSet<>();
        public boolean has(String stamp) { return s.contains(stamp); }
        public void add(String stamp) { s.add(stamp); }
    }

    /** Saves "<profile id>.jpg", or throws when told to. */
    static final class Saver implements StagedPhotos.Saver {
        final List<String> saved = new ArrayList<>();
        boolean fail;
        public String save(Profile p, byte[] data) throws IOException {
            if (fail) throw new IOException("That doesn't look like a photo");
            saved.add(p.name + ":" + data.length);
            return p.id + ".jpg";
        }
    }

    static int run(MemFolder f, ProfileStore st, Seen seen, Saver sv, List<String> log) {
        return StagedPhotos.importAll(f, st, seen, sv, log::add);
    }

    public static void main(String[] args) throws Exception {
        ProfileStore st = new ProfileStore(Files.createTempDirectory("staged").toFile());
        st.create("Alex", null);
        st.create("Sam Jones", null);
        Profile alex = st.list().get(0), sam = st.list().get(1);
        List<String> log = new ArrayList<>();

        // matched by name (case and extension ignored), by id, and with no extension at all
        MemFolder f = new MemFolder();
        f.put("ALEX.JPG", 10, 1); f.put(sam.id + ".png", 20, 1);
        Seen seen = new Seen(); Saver sv = new Saver();
        check(run(f, st, seen, sv, log) == 2, "match: two staged photos are adopted");
        check(sv.saved.contains("Alex:10") && sv.saved.contains("Sam Jones:20"), "match: by name ignoring case and extension, and by id");
        check((alex.id + ".jpg").equals(st.get(alex.id).photo) && (sam.id + ".jpg").equals(st.get(sam.id).photo), "match: the profile is saved with its photo");
        check(f.files.isEmpty() && seen.s.size() == 2, "match: the files are removed and remembered");
        f.put("Sam Jones", 5, 2);
        check(run(f, st, seen, sv, log) == 1, "match: a name with no extension matches (spaces and all)");

        // no profile: left alone, taken later
        f = new MemFolder(); f.put("Robin.jpg", 7, 1); seen = new Seen(); sv = new Saver();
        check(run(f, st, seen, sv, log) == 0 && f.files.containsKey("Robin.jpg") && f.failed.isEmpty() && seen.s.isEmpty(), "no profile: the file is left alone, not failed, not remembered");
        st.create("Robin", null);
        check(run(f, st, seen, sv, log) == 1 && f.files.isEmpty(), "no profile: taken once a profile with that name exists");

        // a folder that cannot be written to: adopted once, then never again
        f = new MemFolder(); f.canDelete = false; f.put("Alex.jpg", 10, 1); seen = new Seen(); sv = new Saver();
        run(f, st, seen, sv, log);
        Profile a = st.get(alex.id); a.photo = "phone-upload.jpg"; st.save(a);   // a later upload from a phone
        check(run(f, st, seen, sv, log) == 0 && sv.saved.size() == 1, "read-only folder: the same file is not adopted again");
        check("phone-upload.jpg".equals(st.get(alex.id).photo), "read-only folder: it cannot overwrite a photo uploaded later from a phone");
        f.put("Alex.jpg", 11, 2);   // a new file with the same name is a new photo
        check(run(f, st, seen, sv, log) == 1, "read-only folder: a changed file with the same name is adopted");

        // a file that fails is set aside, and not tried again
        f = new MemFolder(); f.put("Alex.jpg", 10, 1); seen = new Seen(); sv = new Saver(); sv.fail = true;
        List<String> log2 = new ArrayList<>();
        String before = st.get(alex.id).photo;
        check(run(f, st, seen, sv, log2) == 0 && f.failed.contains("Alex.jpg") && f.files.containsKey("Alex.jpg.failed"), "failure: the file is renamed .failed");
        check(log2.size() == 1 && log2.get(0).contains("Alex.jpg") && log2.get(0).contains("doesn't look like a photo"), "failure: the reason is logged with the file name");
        check(before.equals(st.get(alex.id).photo) && seen.s.isEmpty(), "failure: the profile's photo is untouched and nothing is remembered");
        sv.fail = false;
        check(run(f, st, seen, sv, log2) == 0 && sv.saved.isEmpty(), "failure: a .failed file is skipped from then on");

        // nothing to do
        check(run(new MemFolder(), st, new Seen(), new Saver(), log) == 0, "empty or unreadable folder: nothing happens");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
