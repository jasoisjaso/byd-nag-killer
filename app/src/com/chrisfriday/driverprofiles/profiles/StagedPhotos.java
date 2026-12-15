package com.chrisfriday.driverprofiles.profiles;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/**
 * Install-time photos (spec 6, option 2): photos pushed into a staging folder with adb are adopted as the matching profile's photo.
 * The file name without its extension is the profile's name or id. This module holds the rules; the folder, the record of what was
 * already taken and the saving of a photo are behind {@link Folder}, {@link Seen} and {@link Saver}.
 */
public final class StagedPhotos {
    private StagedPhotos() {}

    /** One file in the staging folder. */
    public static final class Entry {
        public final String name;
        public final long length, modified;
        public Entry(String name, long length, long modified) { this.name = name; this.length = length; this.modified = modified; }
    }

    public interface Folder {
        /** The files, or an empty list when the folder is missing or cannot be read yet. */
        List<Entry> list();
        byte[] read(String name) throws IOException;
        /** Remove it. This may fail without saying so (no write access): {@link Seen} is the safeguard. */
        void delete(String name);
        /** Keep it out of the way for good: renamed with ".failed" added. */
        void markFailed(String name);
    }

    /** Which staged files were already adopted, by stamp. */
    public interface Seen {
        boolean has(String stamp);
        void add(String stamp);
    }

    /** Saves the photo as this profile's and returns the photo file name. */
    public interface Saver {
        String save(Profile p, byte[] data) throws IOException;
    }

    /**
     * Adopt every staged photo that has a profile. A file with no profile is left for one created later; a file that fails is set
     * aside; a file that was adopted is never adopted again, even when it could not be removed, so it cannot overwrite a photo
     * uploaded later from a phone. Returns how many were adopted.
     */
    public static int importAll(Folder folder, ProfileStore store, Seen seen, Saver saver, Consumer<String> log) {
        int n = 0;
        for (Entry f : folder.list()) {
            if (f.name.endsWith(".failed")) continue;
            String stamp = f.name + ":" + f.length + ":" + f.modified;
            if (seen.has(stamp)) continue;
            String base = f.name;
            int dot = base.lastIndexOf('.');
            if (dot > 0) base = base.substring(0, dot);
            try {
                Profile match = null;
                for (Profile p : store.list()) {
                    if (p.id.equalsIgnoreCase(base) || p.name.equalsIgnoreCase(base)) { match = p; break; }
                }
                if (match == null) continue;   // leave it for a profile created later
                final Profile framed = match;
                framed.photo = saver.save(framed, folder.read(f.name));
                if (store.change(framed.id, x -> x.takePhotoOf(framed)) == null) continue;   // deleted meanwhile: leave the file
                seen.add(stamp);
                folder.delete(f.name);
                n++;
            } catch (IOException e) {
                log.accept("photo import " + f.name + ": " + e.getMessage());
                folder.markFailed(f.name);
            }
        }
        return n;
    }
}
