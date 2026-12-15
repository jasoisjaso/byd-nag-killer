package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.util.Log;

import com.chrisfriday.driverprofiles.profiles.FakeCarBackend;
import com.chrisfriday.driverprofiles.profiles.MiniJson;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.ProfileLoader;
import com.chrisfriday.driverprofiles.profiles.Setting;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The debug DUMP: what the app is doing, for the scenario scripts to assert on. Reads only; what the screens are showing comes from {@link DriverState}. */
final class DebugDump {
    private DebugDump() {}

    /** Everything a scenario script asserts on, as one JSON line in logcat and as files/dump.json. */
    static String dump(Context c) {
        Map<String, Object> m = new LinkedHashMap<>();
        Profile a = Cars.active(c);
        Map<String, Object> ap = new LinkedHashMap<>();
        ap.put("id", a == null ? null : a.id);
        ap.put("name", a == null ? null : a.name);
        ap.put("at", Cars.loadHistory(c).activeAt());
        m.put("activeProfile", ap);
        ProfileLoader ld = Cars.loader(c);
        List<Object> q = new ArrayList<>();
        for (Setting s : ld.queued()) q.add(s.key);
        m.put("queuedMovement", q);
        m.put("notApplied", a == null ? null : ld.notAppliedNotice(a.id));
        ProfileLoader.Result r = ld.current();
        if (r != null) {
            Map<String, Object> lr = new LinkedHashMap<>();
            lr.put("profile", r.profileName);
            lr.put("bubble", r.bubble());
            List<Object> ap2 = new ArrayList<>(), mm = new ArrayList<>(), sk = new ArrayList<>();
            for (Setting s : r.applied) ap2.add(s.key);
            for (Setting s : r.mismatches.keySet()) mm.add(s.key);
            for (Setting s : r.skippedForMode) sk.add(s.key);
            lr.put("applied", ap2);
            lr.put("mismatches", mm);
            lr.put("skippedForMode", sk);
            m.put("lastLoad", lr);
        }
        m.put("picker", DriverState.picker());
        m.put("screen", DriverState.screen());
        m.put("startupPicker", DriverState.startupPicker());
        m.put("vehicle", VehicleDefs.describe(c));
        m.put("language", com.chrisfriday.driverprofiles.profiles.Lang.code());
        if (Cars.car(c) instanceof BydCarBackend) { List<Object> sup = new ArrayList<>(); for (Setting s : Cars.car(c).supported()) sup.add(s.key); m.put("supported", sup); List<Object> all = new ArrayList<>(); for (Setting s : ((BydCarBackend) Cars.car(c)).supportedIgnoringModel()) all.add(s.key); m.put("supportedIgnoringModel", all); }
        m.put("startup", Cars.startupDecision());
        m.put("backend", Cars.car(c).name());
        if (Cars.car(c) instanceof BydCarBackend) {
            m.put("movement", new LinkedHashMap<String, Object>(((BydCarBackend) Cars.car(c)).lastMovement));
            m.put("carState", String.valueOf(Cars.car(c).state()));
            if (r != null) { Map<String, Object> mm2 = new LinkedHashMap<>(); for (Map.Entry<Setting, String> e : r.mismatches.entrySet()) mm2.put(e.getKey().key, e.getValue()); m.put("mismatchText", mm2); }
        }
        FakeCarBackend f = Cars.fake(c);
        if (f != null) m.put("fakeCar", f.dump());
        String json = MiniJson.write(m);
        try (FileOutputStream o = new FileOutputStream(new File(c.getFilesDir(), "dump.json"))) {
            o.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(Cars.TAG, "dump file: " + e);
        }
        Log.i("DriverProfilesDump", json.replace("\n", " ").replaceAll("\\s+", " "));
        return json;
    }
}
