package com.chrisfriday.driverprofiles;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import com.chrisfriday.driverprofiles.profiles.FakeCarBackend;

import java.util.HashMap;
import java.util.Map;

/**
 * Debug-only control surface for the fake car (spec 4.2):
 *   adb shell am broadcast -a com.chrisfriday.driverprofiles.FAKE --es event gear --es value D
 *   adb shell am broadcast -a com.chrisfriday.driverprofiles.DUMP
 * Extra string extras: key, json, keyid, name, mac, state. Does nothing in release builds.
 */
public class FakeReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Cars.debug(c) && "phones".equals(i.getStringExtra("event"))) {   // debug: probe the car's phone connection service; --es mac X also prefers that phone
            final String mac = i.getStringExtra("mac");
            final boolean drop = "drop".equals(i.getStringExtra("value"));
            final Context app = c.getApplicationContext();
            new Thread(() -> {
                DcmClient dcm = new DcmClient(app);
                try {
                    for (String line : dcm.probe()) Log.w(Cars.TAG, "phones probe: " + line);
                    java.util.List<DcmClient.Phone> ph = dcm.phones();
                    if (ph != null) for (DcmClient.Phone x : ph)
                        Log.w(Cars.TAG, "phones: " + x.devId + " " + x.name + " " + x.mac + " online=" + x.online + " fav=" + x.favorite + " paired=" + x.paired + " cap=" + x.capability);
                    if (mac != null) Log.w(Cars.TAG, "phones prefer: " + dcm.preferPhone(mac, true, drop).text);
                } finally { dcm.disconnect(); }
            }, "driverprofiles-phones-debug").start();
            setResultData("phones: see logcat");
            return;
        }
        if (!Cars.debug(c)) return;
        if ("lang".equals(i.getStringExtra("event"))) {   // works with either backend: the Settings > Language choice: a code, or "system"
            String v = i.getStringExtra("value");
            LangLoader.choose(c, v == null || v.equals("system") ? "" : v);
            setResultData("lang " + v);
            return;
        }
        if ("helperkey".equals(i.getStringExtra("event"))) {   // debug: as if the car had accepted the helper's key (see CarShell.allowForDebug)
            boolean ok = true;
            try { Cars.shell(c).allowForDebug(); } catch (CarShell.Failure e) { ok = false; }
            setResultData("helperkey " + ok);
            return;
        }
        if ("backend".equals(i.getStringExtra("event"))) {
            Cars.settings(c).setDevRealCar("real".equals(i.getStringExtra("value")));
            setResultData("backend " + i.getStringExtra("value") + ", restarting");
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 300);
            return;
        }
        if ("com.chrisfriday.driverprofiles.DUMP".equals(i.getAction())) {   // works with either backend
            Cars.store(c);   // make sure migration has run
            Cars.startup(c);
            DebugDump.dump(c);
            setResultData("dumped");
            return;
        }
        if ("load".equals(i.getStringExtra("event"))) {   // debug: load a profile by id, as a tap on its card does (either backend)
            try {
                final String id = i.getStringExtra("value");
                com.chrisfriday.driverprofiles.profiles.ProfileLoader.Result r = Cars.loadProfile(c, id, true);
                if (r == null) { setResultData("no such profile"); return; }
                Log.w(Cars.TAG, "debug load " + id + ": applied " + r.applied + " mismatches " + r.mismatches + " failures " + r.failures);
                setResultData("loaded " + id);
            } catch (java.io.IOException e) { setResultData("ERROR " + e); }
            return;
        }
        if ("guest".equals(i.getStringExtra("event"))) {   // debug: as a tap on Guest (either backend)
            Cars.loadNobody(c);
            setResultData("guest");
            return;
        }
        if ("clearguard".equals(i.getStringExtra("event"))) {   // debug (either backend): the next screen wake or switch-on is checked afresh, as if nobody had been loaded recently
            Cars.startup(c).clearGuard();
            setResultData("start-up guard cleared");
            return;
        }
        if ("tick".equals(i.getStringExtra("event"))) {   // debug: let the loader look at its movement queue as if --es value <minutes> had passed (the 10-minute rule without the wait)
            long later = Cars.now() + Long.parseLong(i.getStringExtra("value")) * 60_000L;
            Cars.loader(c).tick(later);
            setResultData("ticked");
            return;
        }
        if ("move".equals(i.getStringExtra("event"))) {   // debug: the editor's "Move now" for the loaded profile's saved values, --es value <setting key>
            com.chrisfriday.driverprofiles.profiles.Setting st = com.chrisfriday.driverprofiles.profiles.Setting.byKey(i.getStringExtra("value"));
            com.chrisfriday.driverprofiles.profiles.Profile p = Cars.active(c);
            com.chrisfriday.driverprofiles.profiles.Profile.Entry e = st == null || p == null ? null : p.settings.get(st.key);
            if (e == null) { setResultData("no such setting in the loaded profile"); return; }
            Log.w(Cars.TAG, "debug move " + st.key + ": " + com.chrisfriday.driverprofiles.profiles.MoveNow.run(Cars.car(c), st, e));
            setResultData("move: see logcat");
            return;
        }
        if ("tips".equals(i.getStringExtra("event"))) {
            final String v = i.getStringExtra("value");
            final android.content.Context ctx = c;
            new Thread(() -> {
                SettingsClient sc = new SettingsClient(ctx);
                String r = sc.connect(8000);
                Log.w(Cars.TAG, "debug tips connect: " + r);
                if (r.equals("ok")) {
                    if (v != null && v.startsWith("set:")) Log.w(Cars.TAG, "debug tips set -> " + sc.setType(Integer.parseInt(v.substring(4))));
                    Log.w(Cars.TAG, "debug tips get -> " + sc.getType());
                }
                sc.disconnect();
            }, "debug-tips").start();
            setResultData("tips: see logcat");
            return;
        }
        if ("read".equals(i.getStringExtra("event"))) {   // debug: what the editor's "Save current" would store for a setting (either backend), --es value <setting key>
            com.chrisfriday.driverprofiles.profiles.Setting st = com.chrisfriday.driverprofiles.profiles.Setting.byKey(i.getStringExtra("value"));
            if (st == null) { setResultData("no such setting"); return; }
            com.chrisfriday.driverprofiles.profiles.CarBackend.Capability cap = Cars.car(c).capability(st);
            try { Log.w(Cars.TAG, "debug read " + st.key + ": supported " + cap.isSupported() + " fields " + cap.fields() + " value " + (cap.isSupported() ? cap.read() : null)); }
            catch (com.chrisfriday.driverprofiles.profiles.CarBackend.CarException e) { Log.w(Cars.TAG, "debug read " + st.key + ": FAILED " + e.getMessage()); }
            setResultData("read: see logcat");
            return;
        }
        // events that do not depend on which backend is in use (detection sources, validation, keys), before the fake-car-only ones below
        if (Cars.debug(c) && "validate".equals(i.getStringExtra("event"))) {   // debug: the validation tool's commands, see ValidateEvents
            setResultData("validate " + ValidateEvents.run(c, i));
            return;
        }
        if (Cars.debug(c) && "carreport".equals(i.getStringExtra("event"))) {   // debug: the Car report, for tools/car-check.sh; the result is where it was saved
            final PendingResult pending = goAsync();
            final Context app = c.getApplicationContext();
            new Thread(() -> {
                String[] r = CarReport.make(app);
                pending.setResultData("carreport " + r[1]);
                pending.finish();
            }, "driverprofiles-carreport").start();
            return;
        }
        if (Cars.debug(c) && "shotdone".equals(i.getStringExtra("event"))) {   // debug: tools/car-check.sh took the picture the check panel asked for, --es value <name>
            CheckPanel.shotTaken = i.getStringExtra("value");
            setResultData("shotdone");
            return;
        }
        if (Cars.debug(c) && "seatpulse".equals(i.getStringExtra("event"))) {   // debug: --es value <horizontal|backrest|height>:<1|2>, one 300 ms press
            final String[] v = String.valueOf(i.getStringExtra("value")).split(":");
            if (v.length != 2 || !(Cars.car(c) instanceof BydCarBackend)) { setResultData("seatpulse: needs the real car and part:direction"); return; }
            final PendingResult pending = goAsync();
            final BydCarBackend byd = (BydCarBackend) Cars.car(c);
            new Thread(() -> {
                String r = byd.seatPulse(v[0], "1".equals(v[1]) ? 1 : "2".equals(v[1]) ? 2 : 0, 300);
                Log.w(Cars.TAG, "seatpulse " + r);
                pending.setResultData("seatpulse " + r);
                pending.finish();
            }, "driverprofiles-seatpulse").start();
            return;
        }
        if (Cars.debug(c) && "mirrorpulse".equals(i.getStringExtra("event"))) {   // debug: --es value <1..8>, one 300 ms press
            if (!(Cars.car(c) instanceof BydCarBackend)) { setResultData("mirrorpulse: needs the real car"); return; }
            final int code;
            try { code = Integer.parseInt(i.getStringExtra("value")); }
            catch (NumberFormatException e) { setResultData("mirrorpulse: bad number"); return; }
            final PendingResult pending = goAsync();
            final BydCarBackend byd = (BydCarBackend) Cars.car(c);
            new Thread(() -> {
                String r = byd.mirrorPulse(code);
                Log.w(Cars.TAG, "mirrorpulse " + r);
                pending.setResultData("mirrorpulse " + r);
                pending.finish();
            }, "driverprofiles-mirrorpulse").start();
            return;
        }
        if (Cars.debug(c) && "checkpanel".equals(i.getStringExtra("event"))) {   // debug: put the floating check panel up
            CheckPanel.show(c);
            setResultData("checkpanel");
            return;
        }
        if (Cars.debug(c) && "capture".equals(i.getStringExtra("event"))) {
            try {
                com.chrisfriday.driverprofiles.profiles.Profile p = Cars.store(c).get(i.getStringExtra("value"));
                if (p == null) { setResultData("no such profile"); return; }
                java.util.List<com.chrisfriday.driverprofiles.profiles.Setting> asked = Cars.car(c).supported();
                int n = com.chrisfriday.driverprofiles.profiles.Capture.all(Cars.car(c), p);
                Cars.store(c).change(p.id, x -> { for (com.chrisfriday.driverprofiles.profiles.Setting s : asked) x.entry(s.key).takeOn(p.entry(s.key)); });
                setResultData("captured " + n);
            } catch (java.io.IOException e) { setResultData("ERROR " + e); }
            return;
        }
        if (Cars.debug(c) && "vehicleforget".equals(i.getStringExtra("event"))) {   // read the car's model code and the definition files again (the scenarios change the code)
            VehicleDefs.forget();
            setResultData("vehicleforget");
            return;
        }
        FakeCarBackend car = Cars.fake(c);
        if (car == null) return;
        String result;
        Cars.startup(c);   // also sets up the loader, which listens for gear/power events
        if ("wake".equals(i.getStringExtra("event"))) {   // the screen woke (what the service reports on SCREEN_ON)
            Cars.startup(c).onScreenWake();
            setResultData("wake");
            return;
        }
        if ("undo".equals(i.getStringExtra("event"))) {   // as if the driver tapped Undo on the "Loaded" bubble
            com.chrisfriday.driverprofiles.profiles.ProfileLoader.Result last = Cars.lastResult(c);
            boolean did = last != null && Cars.undoLoad(c, last);
            setResultData(did ? "undone" : "nothing to undo");
            return;
        }
        Map<String, String> args = new HashMap<>();
        Bundle b = i.getExtras();
        if (b != null) for (String k : b.keySet()) {
            Object o = b.get(k);
            if (o instanceof String) args.put(k, (String) o);
        }
        try {
            result = car.command(args.containsKey("event") ? args.get("event") : "", args);
        } catch (RuntimeException e) {
            result = "ERROR " + e.getMessage();
        }
        Log.i(Cars.TAG, "fake: " + result);
        setResultData(result);
    }
}
