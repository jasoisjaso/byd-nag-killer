package com.chrisfriday.driverprofiles;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.chrisfriday.driverprofiles.profiles.Alerts;
import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.CarPlayCheck;
import com.chrisfriday.driverprofiles.profiles.CheckLog;
import com.chrisfriday.driverprofiles.profiles.CarReads;
import com.chrisfriday.driverprofiles.profiles.CheckList;
import com.chrisfriday.driverprofiles.profiles.CheckRun;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.MiniJson;
import com.chrisfriday.driverprofiles.profiles.Movement;
import com.chrisfriday.driverprofiles.profiles.PickerDismissal;
import com.chrisfriday.driverprofiles.profiles.Setting;
import com.chrisfriday.driverprofiles.profiles.ValidationStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;

/**
 * Checking the settings at the car without a Mac: a small floating panel over BYD's own Settings that opens the page it is on, takes that page's settings
 * together, asks as little as it can ({@link CheckRun}) and remembers what is done (the app's {@link ValidationStore}). It drags by its title, shrinks to a dot, and stays where it
 * was put. Results are also appended to files/validation-panel.jsonl, in the Mac tool's form, for apply-validation.py. Leaving Park closes it.
 */
final class CheckPanel implements CheckRun.Owner {
    static final String LOG = "validation-panel.jsonl";
    private static final String PREFS = "checkpanel";
    private static final String SHOTS = "/sdcard/DriverProfiles/check";
    private static final int WIDTH_DP = 440;
    /** Prefs keys of what is still to be put right by hand, and what parts the heading from the rest of it. */
    private static final String OWED = "owed.", SPLIT = "\u001f";
    /** The name of the last picture the Mac said it took (debug builds, tools/car-check.sh). */
    static volatile String shotTaken;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static CheckPanel open;   // main thread

    private final Context c;
    private final WindowManager wm;
    private final CarBackend car;
    private final SharedPreferences prefs;
    private final Set<String> skipped = new HashSet<>();
    private final PickerDismissal leaving;
    private final boolean gateBefore;

    private LinearLayout panel;
    private WindowManager.LayoutParams lp;
    private LinearLayout body, buttons;
    private TextView title;
    private boolean small, added;

    private List<CheckList.Item> list = new ArrayList<>();
    /** The ones on the panel now. */
    private List<CheckList.Item> at = new ArrayList<>();
    private volatile boolean busy, gaveUp, unseen, closing;
    /** The page BYD's Settings was last sent to. */
    private String opened = "";
    private boolean movingNow;   // main thread: the app has a move under way, so the panel offers Stop
    /** What a wait is about, and which of its rows have happened. Main thread. */
    private List<CheckRun.Row> waited = new ArrayList<>();
    private final Set<String> ticked = new HashSet<>();
    private String waitHead = "";
    private final SynchronousQueue<List<CheckRun.Answer>> reviews = new SynchronousQueue<>();
    /** The car's own numbers, for what a failure saves beside it. */
    private final AdasClient numbers;
    private final SynchronousQueue<Object> picks = new SynchronousQueue<>();
    private static final Object CANNOT_SAY = new Object();
    private final SynchronousQueue<CheckRun.Answer> answers = new SynchronousQueue<>();
    /** What the body and buttons show now, so that shrinking and growing keeps it. */
    private String headline = "", detail = "";
    /** What the last drawing said: a new message eases in, a redraw of the same one (a button added, the window resized) does not. */
    private String drawnWords = "";
    private final List<Object[]> choices = new ArrayList<>();   // {label, ButtonSpec.Role, Runnable}
    /** Buttons that take a whole line each, above the others: one for each row under review. */
    private final List<Object[]> lines = new ArrayList<>();

    /** Whether the panel is up or still putting something back: nobody is arriving then. Main thread. */
    static boolean isOpen() { return open != null; }

    /** Put the panel up, or say why not. Main thread. */
    static void show(Context context) {
        if (open != null) { open.setSmall(false); return; }
        Context app = context.getApplicationContext();
        if (!(Cars.car(app) instanceof RawCapabilities)) { Toast.makeText(app, Lang.t("check.fake"), Toast.LENGTH_LONG).show(); return; }
        CheckPanel p = new CheckPanel(app);
        if (!p.add()) { Toast.makeText(app, Lang.t("check.nowindow"), Toast.LENGTH_LONG).show(); return; }
        open = p;
        StartupOverlay.dismiss("check settings");   // a picker still waiting would sit over the car's page, and a tap on it would load mid-check
        p.start();
    }

    private CheckPanel(Context app) {
        c = app;
        wm = app.getSystemService(WindowManager.class);
        car = Cars.car(app);
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        gateBefore = Cars.validationGate(app);
        numbers = new AdasClient(app);
        leaving = new PickerDismissal(why -> main.post(this::close));
    }

    private void start() {
        Cars.settings(c).setValidationGate(true);   // the app writes only what has been let through, as in an ordinary build
        if (!ProfileService.running) c.startForegroundService(new Intent(c, ProfileService.class));   // the driver-assistance readings come from it
        car.addCarListener(leaving);
        numbers.connect();
        Intent byd = c.getPackageManager().getLaunchIntentForPackage("com.byd.carsettings");
        if (byd != null) c.startActivity(byd.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        say(Lang.t("check.loading"), "");
        new Thread(() -> {
            final List<CheckList.Item> got = read();
            main.post(() -> {
                list = got;
                begin();
            });
        }, "driverprofiles-check-list").start();
    }

    /** The fields the car offers that are still to check. The car connection can come up a few seconds late. */
    private List<CheckList.Item> read() {
        RawCapabilities raw = (RawCapabilities) car;
        Map<Setting, List<String>> has = new LinkedHashMap<>();
        String last = null;
        // a car half connected, or not yet polled, offers only part of its settings: read until three readings a moment apart offer the same
        for (int attempt = 0, same = 0; attempt < 20 && !closing && (has.isEmpty() || same < 2 || attempt < 6); attempt++) {
            if (attempt > 0) sleep(1500);
            ProfileService.refreshNow(2_000);   // the driver-assistance settings are offered once they have been read
            has.clear();
            for (Setting s : Setting.values()) {
                try {
                    CarBackend.Capability cap = raw.rawCapability(s);
                    // the seat and mirrors are listed with the movement switch off too: the panel asks for it when it gets to them
                    if (!(cap instanceof Movement ? ((Movement) cap).present() : cap.isSupported())) continue;
                    Set<String> some = cap.fields();
                    List<String> fields = new ArrayList<>();
                    for (Setting.Field f : s.fields) if (some == null || some.contains(f.key)) fields.add(f.key);
                    has.put(s, fields);
                } catch (RuntimeException e) { Log.w(Cars.TAG, "check panel: " + s.key + ": " + e); }
            }
            same = has.toString().equals(last) ? same + 1 : 0;
            last = has.toString();
        }
        Log.w(Cars.TAG, "check panel: offered " + has.keySet());
        return CheckList.left(has, Cars.validation(c), skipped);
    }

    // ---- one group --------------------------------------------------------------------------------------

    private void next() {
        if (closing) return;
        at = CheckList.group(list);
        if (at.isEmpty()) {
            say(Lang.t("check.alldone"), "");
            button(Lang.t("common.close"), ButtonSpec.Role.PRIMARY, this::close);
            return;
        }
        CheckList.Item first = at.get(0);
        if (!first.page.equals(opened)) openPage(first);
        StringBuilder more = new StringBuilder();
        if (at.size() == 1) more.append(where(first)).append('\n');
        String under = null;   // the car's own heading the rows sit under, said once where it changes
        for (CheckList.Item i : at) {
            String section = CheckList.section(i);
            if (section != null && !section.equals(under)) more.append(Lang.t("check.under", section)).append('\n');
            under = section;
            if (at.size() > 1) more.append(name(i)).append('\n');
        }
        boolean safety = false, moves = first.moves(), parked = false;
        for (CheckList.Item i : at) { safety |= i.setting.isSafety(); parked |= i.setting == Setting.DRIVE_MODE; }
        for (CheckList.Item i : at) {
            ValidationStore.Entry mark = Cars.validation(c).get(i.setting, i.field);
            if (mark != null && mark.state != ValidationStore.State.FAILED && Cars.validation(c).stale(mark)) { more.append(Lang.t("check.updated")).append('\n'); break; }
        }
        for (CheckList.Item i : at) if (CheckList.retest(i, Cars.validation(c))) { more.append(Lang.t("check.retest")).append('\n'); break; }
        for (CheckList.Item i : at) if (CheckList.needsSignRecognition(i.setting)) { more.append(Lang.t("check.needtsr")); break; }
        if (safety) more.append(Lang.t("check.safety"));
        if (parked) more.append(Lang.t("check.parked"));
        if (moves && first.setting.movement) more.append(Lang.t("check.moves"));
        say(at.size() > 1 ? where(first) : name(first), more.toString().trim());
        button(at.size() > 1 ? Lang.t("check.testgroup", at.size()) : Lang.t("check.test"), ButtonSpec.Role.PRIMARY, this::test);
        button(Lang.t("check.skip"), ButtonSpec.Role.SECONDARY, () -> done(at, null));
        if (CheckList.openAt(first.page) != null) button(Lang.t("check.openpage"), ButtonSpec.Role.SECONDARY, () -> { openPage(first); next(); });
        button(Lang.t("common.close"), ButtonSpec.Role.SECONDARY, this::close);
    }

    /** Send BYD's Settings to the page an item is on, when its numbers are known. */
    private void openPage(CheckList.Item i) {
        int[] to = CheckList.openAt(i.page);
        if (to == null) return;
        opened = i.page;
        Intent go = new Intent("action_main").setClassName("com.byd.carsettings", "com.byd.carsettings.MainActivity")
                .putExtra("main_from", "DialogService").putExtra("main_intdex_0", to[0]).putExtra("main_intdex_1", to[1])
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(go); }
        catch (RuntimeException e) { Log.w(Cars.TAG, "check panel: cannot open " + i.page + ": " + e); }
    }

    /** Take these off the list; those in {@code later} (all of them when null, which is a skip) go to the back. */
    private void done(List<CheckList.Item> these, List<CheckList.Item> later) {
        int before = CheckList.priorities(list, skipped);
        list.removeAll(these);
        for (CheckList.Item i : later == null ? these : later) { skipped.add(i.tag()); list.add(i); }
        if (before > 0 && CheckList.priorities(list, skipped) == 0 && !list.isEmpty()) {
            int missed = 0;
            for (CheckList.Item i : list) if (i.priority()) missed++;
            say(Lang.t("check.firstdone"), missed == 0 ? "" : Lang.t("check.firstmissed", missed));
            button(Lang.t("check.carryon"), ButtonSpec.Role.PRIMARY, this::next);
            button(Lang.t("common.close"), ButtonSpec.Role.SECONDARY, this::close);
            return;
        }
        next();
    }

    private void test() {
        if (busy) return;
        final List<CheckList.Item> group = new ArrayList<>(at);
        busy = true;
        gaveUp = false;
        unseen = false;
        movingNow = false;
        say(where(group.get(0)), Lang.t("check.reading"));
        new Thread(() -> {
            List<CheckRun.Result> results;
            try {
                results = run(group);
            } catch (RuntimeException e) {
                Log.w(Cars.TAG, "check panel: " + group.get(0).tag() + ": " + e);
                main.post(() -> {
                    busy = false;
                    say(Lang.t("check.held"), String.valueOf(e.getMessage()));
                    button(Lang.t("check.next"), ButtonSpec.Role.PRIMARY, () -> done(group, null));
                });
                return;
            }
            final List<CheckRun.Result> got = results;
            for (int i = 0; i < got.size(); i++) {
                Log.w(Cars.TAG, "check panel: " + group.get(i).tag() + " " + got.get(i).outcome + " " + got.get(i).note);
                checkLog.result(group.get(i).tag(), String.valueOf(got.get(i).outcome), got.get(i).note);   // held and skipped rows leave no mark: the log says what became of each one
            }
            main.post(() -> { busy = false; movingNow = false; if (!closing) results(group, got); });
        }, "driverprofiles-check").start();
    }

    /** The test's thread. */
    /** The car's numbers behind a Setting as they are now, for the check's evidence; the time format lives in a system setting, so that is added by hand. */
    private Map<String, String> carNumbers(Setting s) {
        Map<String, String> out = numbers.isReady() ? CarReads.numbers(numbers, s) : new LinkedHashMap<String, String>();
        if (s == Setting.TIME_FORMAT) out.put("system.time_12_24", String.valueOf(android.provider.Settings.System.getString(c.getContentResolver(), "time_12_24")));
        return out;
    }

    private List<CheckRun.Result> run(List<CheckList.Item> group) {
        RawCapabilities raw = (RawCapabilities) car;
        boolean poll = false;
        for (CheckList.Item i : group) poll |= Alerts.is(i.setting) || i.setting == Setting.SEAT_CLIMATE;
        final boolean slow = poll;
        CheckRun run = new CheckRun(Cars.loader(c), Cars.validation(c), this, CLOCK, new CheckRun.Record() {
            @Override public void mark(Setting s, String field, ValidationStore.State state, String note) { record(s, field, state, note); }
            @Override public void detail(Setting s, String field, Map<String, Object> found) { keep(s, field, found); }
        }, () -> { if (slow) ProfileService.refreshNow(2_000); },
                this::carNumbers);
        List<CheckRun.Subject> subjects = new ArrayList<>();
        StringBuilder testing = new StringBuilder();
        for (CheckList.Item i : group) {
            subjects.add(new CheckRun.Subject(i.setting, i.field, raw.rawCapability(i.setting), raw.offOnly(i.setting)));
            testing.append(name(i)).append('\n');
        }
        prefs.edit().putString("testing", testing.toString().trim()).apply();
        List<CheckRun.Result> out;
        if (group.get(0).moves()) {
            final CarBackend.Capability cap = raw.rawCapability(group.get(0).setting);
            out = Collections.singletonList(run.move(subjects.get(0), () -> { if (cap instanceof Movement) ((Movement) cap).halt(); }));
        } else out = run.run(subjects);
        prefs.edit().remove("testing").apply();
        return out;
    }

    private void results(List<CheckList.Item> group, List<CheckRun.Result> got) {
        List<CheckList.Item> later = new ArrayList<>();
        boolean allSkipped = true;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < got.size(); i++) {
            CheckRun.Result r = got.get(i);
            allSkipped &= r.outcome == CheckRun.Outcome.SKIPPED;
            if (r.outcome == CheckRun.Outcome.SKIPPED || r.outcome == CheckRun.Outcome.HELD) later.add(group.get(i));
            String word = Lang.t(r.outcome == CheckRun.Outcome.PASSED ? "check.passed" : r.outcome == CheckRun.Outcome.FAILED ? "check.failed"
                    : r.outcome == CheckRun.Outcome.NOT_ON_CAR ? "check.noton" : "check.held");
            text.append(name(group.get(i))).append(": ").append(word);
            // a group's notes are in the log; one thing's fits on the panel
            if (got.size() == 1 && !r.note.isEmpty()) text.append('\n').append(r.note.length() > 160 ? r.note.substring(0, 160) + "…" : r.note);
            else if (r.outcome == CheckRun.Outcome.HELD) text.append(' ').append(r.note.length() > 70 ? r.note.substring(0, 70) + "…" : r.note);
            text.append('\n');
        }
        if (allSkipped) { done(group, null); return; }
        say("", text.toString().trim());
        button(Lang.t("check.next"), ButtonSpec.Role.PRIMARY, () -> done(group, later));
        button(Lang.t("check.again"), ButtonSpec.Role.SECONDARY, this::test);
    }

    // ---- CheckRun.Owner (the test's thread) -------------------------------------------------------------

    @Override public List<CheckRun.Answer> review(CheckRun.Ask what, List<CheckRun.Row> rows) {
        final CheckRun.Answer[] ticks = new CheckRun.Answer[rows.size()];
        Arrays.fill(ticks, CheckRun.Answer.YES);
        main.post(() -> {
            movingNow = false;
            if (rows.size() == 1) ask(what, rows.get(0));
            else askAll(what, rows, ticks);
        });
        List<CheckRun.Answer> got = await(reviews);
        return got != null ? got : Collections.nCopies(rows.size(), CheckRun.Answer.SKIP);
    }

    private void ask(CheckRun.Ask what, CheckRun.Row row) {
        CheckList.Item item = item(row);
        String q = what == CheckRun.Ask.MOVED ? Lang.t("check.didmove")
                : Lang.t(what == CheckRun.Ask.SHOWS ? "check.shows" : what == CheckRun.Ask.WROTE ? "check.wrote" : "check.back", word(item, row.value));
        say(q, name(item) + "\n" + where(item));
        button(Lang.t("check.yes"), ButtonSpec.Role.PRIMARY, () -> reply(CheckRun.Answer.YES));
        button(Lang.t("check.no"), ButtonSpec.Role.SECONDARY, () -> reply(CheckRun.Answer.NO));
        if (what == CheckRun.Ask.SHOWS) button(Lang.t("check.missing"), ButtonSpec.Role.SECONDARY, () -> reply(CheckRun.Answer.NOT_ON_CAR));
        if (what != CheckRun.Ask.BACK) button(Lang.t("check.skip"), ButtonSpec.Role.SECONDARY, () -> reply(CheckRun.Answer.SKIP));
    }

    private void reply(CheckRun.Answer a) {
        if (reviews.offer(Collections.singletonList(a))) working();
    }

    /** Several at once: each row is a button that is tapped when it is wrong; one tap confirms the lot. */
    private void askAll(CheckRun.Ask what, List<CheckRun.Row> rows, CheckRun.Answer[] ticks) {
        say(Lang.t(what == CheckRun.Ask.SHOWS ? "check.showsall" : what == CheckRun.Ask.WROTE ? "check.wroteall" : "check.backall"), "");
        for (int i = 0; i < rows.size(); i++) {
            final int n = i;
            CheckList.Item item = item(rows.get(i));
            String text = name(item) + ": " + word(item, rows.get(i).value);
            String label = Lang.t(ticks[i] == CheckRun.Answer.YES ? "check.right" : ticks[i] == CheckRun.Answer.NO ? "check.wrong" : "check.absent", text);
            line(label, ticks[i] == CheckRun.Answer.YES ? ButtonSpec.Role.SECONDARY : ButtonSpec.Role.DANGER, () -> {
                ticks[n] = ticks[n] == CheckRun.Answer.YES ? CheckRun.Answer.NO
                        : ticks[n] == CheckRun.Answer.NO && what == CheckRun.Ask.SHOWS ? CheckRun.Answer.NOT_ON_CAR : CheckRun.Answer.YES;
                askAll(what, rows, ticks);
            });
        }
        button(Lang.t("check.confirm"), ButtonSpec.Role.PRIMARY, () -> { if (reviews.offer(new ArrayList<>(Arrays.asList(ticks)))) working(); });
        if (what != CheckRun.Ask.BACK) button(Lang.t("check.skip"), ButtonSpec.Role.SECONDARY,
                () -> { if (reviews.offer(Collections.nCopies(rows.size(), CheckRun.Answer.SKIP))) working(); });
    }

    @Override public void waiting(CheckRun.Wait what, List<CheckRun.Row> rows) {
        unseen = false;   // "I changed it" belongs to the wait it was tapped in
        main.post(() -> {
            waited = what == CheckRun.Wait.CAR ? new ArrayList<>() : rows;
            ticked.clear();
            CheckList.Item first = item(rows.get(0));
            if (what == CheckRun.Wait.CAR) {
                if (first.moves()) {
                    movingNow = true;
                    say(Lang.t("check.moving"), name(first));
                    button(Lang.t("check.movestop"), ButtonSpec.Role.DANGER, () -> gaveUp = true);
                } else working();
                return;
            }
            boolean many = rows.size() > 1;
            waitHead = what == CheckRun.Wait.NUDGE ? Lang.t("check.nudge")
                    : many ? Lang.t(what == CheckRun.Wait.CHANGE ? "check.changeall" : "check.returnall")
                    : Lang.t(what == CheckRun.Wait.CHANGE ? "check.change" : "check.return", word(first, rows.get(0).value));
            showWait(what);
        });
    }

    private void showWait(CheckRun.Wait what) {
        CheckList.Item first = item(waited.get(0));
        StringBuilder more = new StringBuilder();
        if (waited.size() == 1) more.append(name(first)).append('\n').append(where(first));
        else {
            for (CheckRun.Row r : waited) {
                CheckList.Item i = item(r);
                more.append(ticked.contains(i.tag()) ? "✓ " : "○ ").append(name(i));
                // before the change: what it shows now; on the way back: what it should end at
                more.append(": ").append(word(i, r.value)).append('\n');
            }
        }
        say(waitHead, more.toString().trim());
        if (what != CheckRun.Wait.RETURN) button(Lang.t(what == CheckRun.Wait.NUDGE ? "check.moved" : waited.size() > 1 ? "check.changed" : "check.unseen"),
                ButtonSpec.Role.SECONDARY, () -> { unseen = true; working(); });
        button(Lang.t("check.skip"), ButtonSpec.Role.SECONDARY, () -> gaveUp = true);
        shownWait = what;
    }

    private CheckRun.Wait shownWait;

    @Override public void seen(CheckRun.Row row) {
        main.post(() -> {
            if (waited.size() > 1 && ticked.add(item(row).tag())) showWait(shownWait);
        });
    }

    @Override public boolean allowMove(CheckRun.Row row, int from, int to) {
        main.post(() -> {
            CheckList.Item item = item(row);
            say(Lang.t("check.allow", from, to), name(item) + (item.setting.movement ? "\n" + Lang.t("check.moves") : ""));
            button(Lang.t("check.move"), ButtonSpec.Role.PRIMARY, () -> answer(CheckRun.Answer.YES));
            button(Lang.t("check.skip"), ButtonSpec.Role.SECONDARY, () -> answer(CheckRun.Answer.SKIP));
        });
        return take() == CheckRun.Answer.YES;
    }

    @Override public boolean skipped() { return gaveUp || closing; }

    @Override public boolean changedUnseen() { return unseen; }

    @Override public Object shows(CheckRun.Row row, List<Object> options) {
        final CheckList.Item item = item(row);
        main.post(() -> {
            say(Lang.t("check.whatshows"), name(item) + "\n" + where(item));
            for (Object o : options) button(word(item, o), ButtonSpec.Role.SECONDARY, () -> pick(o));
            button(Lang.t("check.cannot"), ButtonSpec.Role.SECONDARY, () -> pick(CANNOT_SAY));
        });
        Object o = await(picks);
        if (o != CANNOT_SAY) return o;
        screenshot(item);   // none of the app's words fit: keep a picture of what the car shows
        return null;
    }

    /**
     * A picture of the car's screen without the panel on it, taken by the car's own shell (an ordinary app may not), and named in the log. Needs the helper
     * to have been allowed; the log says so when it could not be taken. The test's thread.
     */
    private void screenshot(CheckList.Item item) {
        String name = item.tag() + "-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".png";
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("what", "screenshot");
        try {
            main.post(() -> panel.setVisibility(View.INVISIBLE));
            sleep(500);
            // a Mac that is following the log (tools/car-check.sh) takes it and says so: that needs nothing set up on the car
            if (Cars.debug(c)) {
                shotTaken = null;
                Log.w(Cars.TAG, "check panel: shot " + name);
                for (int i = 0; i < 40 && !name.equals(shotTaken) && !closing; i++) sleep(200);
            }
            if (name.equals(shotTaken)) m.put("file", "mac: screenshots/" + name);
            else {
                CarShell shell = Cars.shell(c);
                if (!shell.allowed()) throw new IllegalStateException("the helper has not been allowed (Settings > Start the helper)");
                String path = SHOTS + "/" + name;
                String said = shell.run("mkdir -p " + SHOTS + " && screencap -p " + CarShell.quote(path) + " && test -s " + CarShell.quote(path) + " && echo SAVED");
                if (!said.contains("SAVED")) throw new IllegalStateException("the car's shell did not save it: " + said.trim());
                m.put("file", path);
            }
        } catch (CarShell.Failure | RuntimeException e) {
            Log.w(Cars.TAG, "check panel: screenshot: " + e);
            m.put("failed", String.valueOf(e.getMessage()));
        } finally {
            main.post(() -> panel.setVisibility(View.VISIBLE));
        }
        keep(item.setting, item.field, m);
        main.post(() -> Toast.makeText(c, Lang.t(m.containsKey("file") ? "check.shot" : "check.noshot"), Toast.LENGTH_LONG).show());
    }

    @Override public boolean setOnCar(CheckRun.Row row, Object value) {
        final CheckList.Item item = item(row);
        main.post(() -> {
            say(Lang.t("check.setit", word(item, value)), name(item) + "\n" + where(item));
            button(Lang.t("check.done"), ButtonSpec.Role.PRIMARY, () -> answer(CheckRun.Answer.YES));
            button(Lang.t("check.stop"), ButtonSpec.Role.SECONDARY, () -> answer(CheckRun.Answer.SKIP));
        });
        return take() == CheckRun.Answer.YES;
    }

    private void pick(Object o) {
        if (picks.offer(o)) working();
    }

    @Override public void putRight(Setting setting, String field, Object value) {
        final CheckList.Item item = CheckList.item(setting, field);
        final String head = item.moves() ? Lang.t("check.moveback") : Lang.t("check.putright", word(item, value));
        final String more = name(item) + "\n" + where(item);
        // kept until it is tapped Done: a panel that closes (leaving Park) shows it first next time
        final String key = OWED + item.tag();
        prefs.edit().putString(key, head + SPLIT + more).commit();
        main.post(() -> {
            movingNow = false;
            say(head, more);
            button(Lang.t("check.done"), ButtonSpec.Role.PRIMARY, () -> answer(CheckRun.Answer.YES));
        });
        if (take() == CheckRun.Answer.YES) prefs.edit().remove(key).apply();
    }

    /** The first thing still to be put right by hand, or null: its key and what to say. */
    private String[] owed() {
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            if (!e.getKey().startsWith(OWED)) continue;
            String[] text = String.valueOf(e.getValue()).split(SPLIT, 2);
            return new String[]{e.getKey(), text[0], text.length > 1 ? text[1] : ""};
        }
        return null;
    }

    /** What was left owing first, then a check that stopped part way, then the list. */
    private void begin() {
        if (closing) return;
        final String[] owing = owed();
        if (owing != null) {
            say(owing[1], owing[2]);
            button(Lang.t("check.done"), ButtonSpec.Role.PRIMARY, () -> { prefs.edit().remove(owing[0]).apply(); begin(); });
            return;
        }
        String broken = prefs.getString("testing", null);
        if (broken != null) {
            say(Lang.t("check.broken"), broken);
            button(Lang.t("check.done"), ButtonSpec.Role.PRIMARY, () -> { prefs.edit().remove("testing").apply(); begin(); });
            return;
        }
        if (carPlayDue()) { carPlayRun(); return; }
        next();
    }

    // ---- the CarPlay phone (SPEC 9.12): CarPlay is moved to the other phone and back ---------------------------------

    private static final String CP = "carplay", CP_PASSED = "carplayPassed";
    private boolean carPlaySkipped;

    /** Still to do: not passed (or marked not on this car) on the car's present software, and not skipped now. */
    private boolean carPlayDue() { return !carPlaySkipped && !Cars.carSoftware(c).equals(prefs.getString(CP, null)); }

    private int carPlayCount() { return carPlayDue() ? 1 : 0; }

    /** The CarPlay move has been seen to work on this car (a pass, on whatever software): the profiles' "Move CarPlay" lights up. */
    static boolean carPlayProven(Context c) { return !c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CP_PASSED, "").isEmpty(); }

    /** The CarPlay check ({@link CarPlayCheck}) on its own thread; this panel draws what it says and carries its answers back. */
    private void carPlayRun() {
        if (busy || closing) return;
        busy = true;
        new Thread(() -> {
            CarPlayCheck.Exit exit = new CarPlayCheck(() -> {
                CarPlayLink link = new CarPlayLink(c);
                link.stopWhen(() -> closing);
                return link;
            }, carPlayOwner).run();
            busy = false;
            main.post(() -> {
                if (closing) return;
                if (exit == CarPlayCheck.Exit.CLOSED) { close(); return; }
                if (exit == CarPlayCheck.Exit.SKIPPED) carPlaySkipped = true;
                begin();
            });
        }, "driverprofiles-check-carplay").start();
    }

    private final SynchronousQueue<CarPlayCheck.Choice> carPlayTaps = new SynchronousQueue<>();

    private final CarPlayCheck.Owner carPlayOwner = new CarPlayCheck.Owner() {
        @Override public CarPlayCheck.Choice ask(String head, String more, CarPlayCheck.Choice... options) {
            main.post(() -> {
                if (closing) return;
                CheckPanel.this.say(head, more);
                for (int i = 0; i < options.length; i++) {
                    final CarPlayCheck.Choice choice = options[i];
                    button(Lang.t(choice.key), i == 0 ? ButtonSpec.Role.PRIMARY : ButtonSpec.Role.SECONDARY, () -> carPlayTaps.offer(choice));
                }
            });
            return await(carPlayTaps);
        }
        @Override public void say(String head, String more) { main.post(() -> { if (!closing) CheckPanel.this.say(head, more); }); }
        @Override public boolean stopped() { return closing; }
        @Override public void owe(String head) { prefs.edit().putString(OWED + CP, head + SPLIT).commit(); }
        @Override public void owedPaid() { prefs.edit().remove(OWED + CP).apply(); }
        @Override public void log(String line) { CarPlayLog.write(c, line); }
        @Override public void result(CarPlayCheck.Verdict v) {
            checkLog.carPlay(v.status.name(), v.note, v.phones);
            if (v.status == CarPlayCheck.Status.VALIDATED) prefs.edit().putString(CP, Cars.carSoftware(c)).putString(CP_PASSED, Cars.carSoftware(c)).apply();
            if (v.status == CarPlayCheck.Status.NOT_ON_CAR) prefs.edit().putString(CP, Cars.carSoftware(c)).apply();
        }
    };

    private void answer(CheckRun.Answer a) {
        if (answers.offer(a)) working();
    }

    private void working() { say(Lang.t("check.working"), ""); }

    private static CheckList.Item item(CheckRun.Row r) { return CheckList.item(r.setting, r.field); }

    /** The next tap. A panel that is closing answers "skip", so that the test puts the setting back and ends. */
    private CheckRun.Answer take() {
        CheckRun.Answer a = await(answers);
        return a == null ? CheckRun.Answer.SKIP : a;
    }

    /** The next tap on this queue; null once the panel is closing. */
    private <T> T await(SynchronousQueue<T> queue) {
        while (!closing) {
            try {
                T got = queue.poll(200, TimeUnit.MILLISECONDS);
                if (got != null) return got;
            } catch (InterruptedException e) { break; }
        }
        return null;
    }

    private static final CheckRun.Clock CLOCK = new CheckRun.Clock() {
        @Override public long now() { return System.currentTimeMillis(); }
        @Override public boolean sleep(long ms) { return CheckPanel.sleep(ms); }
    };

    private static boolean sleep(long ms) {
        try { Thread.sleep(ms); return true; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    /** One line in the Mac tool's log form. */
    private void record(Setting s, String field, ValidationStore.State state, String note) {
        checkLog.mark(s.key, field, state, note, ((RawCapabilities) car).facts(s).wireStatus(field));
    }

    private void keep(Setting s, String field, Map<String, Object> found) { checkLog.detail(s.key, field, found); }

    private final CheckLog checkLog = new CheckLog(new CheckLog.Sink() {
        @Override public void line(String json) {
            try (FileOutputStream f = new FileOutputStream(new File(c.getFilesDir(), LOG), true)) {
                f.write((json + "\n").getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) { Log.w(Cars.TAG, "check panel: log: " + e); }
        }
        @Override public String time() { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()); }
        @Override public String software() { return Cars.carSoftware(c); }
    });

    // ---- words ------------------------------------------------------------------------------------------

    private static String name(CheckList.Item i) {
        if (i.name != null) return i.name;
        return i.setting.fields.length == 1 ? i.setting.label() : i.setting.label() + " • " + Lang.t("field." + i.field);
    }

    private static String where(CheckList.Item i) { return i.page.isEmpty() ? Lang.t("check.nopage") : i.page; }

    private static String word(CheckList.Item i, Object value) {
        Setting.Field f = i.setting.field(i.field);
        if (value instanceof Boolean) return Lang.t((Boolean) value ? "check.on" : "check.off");
        if (f.kind == Setting.Field.Kind.RANGE && value instanceof Number) return f.show(((Number) value).intValue());
        String car = CheckList.carWord(i.setting, value);
        return car != null ? car : Lang.t("value." + value);
    }

    // ---- the window -------------------------------------------------------------------------------------

    private boolean add() {
        Theme.refresh(c);
        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        lp.x = prefs.getInt("x", Kit.dp(c, 24));
        lp.y = prefs.getInt("y", dm.heightPixels / 2);   // low on the left: clear of BYD's tabs and sidebar
        lp.setTitle("CheckPanel");
        draw();
        try {
            Ui.direction(panel);
            wm.addView(panel, lp);
        } catch (RuntimeException e) {
            Log.w(Cars.TAG, "check panel: cannot add: " + e);
            return false;
        }
        added = true;
        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol || b - t != ob - ot) v.post(this::keepOnScreen); });
        return true;
    }

    private void close() {
        if (closing) return;
        closing = true;
        car.removeCarListener(leaving);
        if (!busy) { numbers.disconnect(); }
        if (added) try { wm.removeView(panel); } catch (RuntimeException ignored) { }
        added = false;
        // a test under way puts its setting back first; the gate goes back to how it was once that is over
        new Thread(() -> {
            for (int i = 0; i < 100 && busy; i++) sleep(200);
            main.post(() -> {
                numbers.disconnect();
                Cars.settings(c).setValidationGate(gateBefore);
                if (owed() != null) Toast.makeText(c, Lang.t("check.owing"), Toast.LENGTH_LONG).show();
                if (open == this) open = null;
            });
        }, "driverprofiles-check-close").start();
    }

    private void say(String head, String more) {
        headline = head;
        detail = more;
        choices.clear();
        lines.clear();
        draw();
    }

    private void line(String label, ButtonSpec.Role role, Runnable then) {
        lines.add(new Object[]{label, role, then});
        draw();
    }

    private void button(String label, ButtonSpec.Role role, Runnable then) {
        choices.add(new Object[]{label, role, then});
        draw();
    }

    private void setSmall(boolean now) {
        small = now;
        draw();
        // the panel gives a little as it changes size: it starts a touch under or over its new size and settles, with a small overshoot
        panel.animate().cancel();
        panel.setScaleX(now ? 1.12f : 0.94f);
        panel.setScaleY(now ? 1.12f : 0.94f);
        panel.setAlpha(0.6f);
        panel.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(0).setDuration(Motion.MOVE_MS)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f));
    }

    private void draw() {
        if (closing) return;
        panel.removeAllViews();
        panel.setBackground(Ui.card(c, small ? 32 : 24));
        int pad = Kit.dp(c, small ? 4 : 16);
        panel.setPadding(pad, pad, pad, pad);
        if (small) {
            int priorities = CheckList.priorities(list, skipped) + carPlayCount();
            TextView dot = Kit.text(c, list.isEmpty() && carPlayCount() == 0 ? "✓" : String.valueOf(priorities > 0 ? priorities : list.size()), 20, Colors.TEXT, true);
            dot.setGravity(Gravity.CENTER);
            dot.setContentDescription(Lang.t("check.grow"));
            panel.addView(dot, new LinearLayout.LayoutParams(Kit.dp(c, 56), Kit.dp(c, 56)));
            drag(dot, () -> setSmall(false));
            return;
        }
        int width = Kit.dp(c, WIDTH_DP);
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int first = CheckList.priorities(list, skipped) + carPlayCount(), all = list.size() + carPlayCount();
        title = Kit.text(c, "☰  " + (first > 0 ? Lang.t("check.titlefirst", first, all) : Lang.t("check.title", all)), 16, Colors.SUB, true);
        title.setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 8));
        drag(title, null);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        top.addView(Controls.small(c, ButtonSpec.Role.SECONDARY, Lang.t("check.shrink"), v -> setSmall(true)));
        panel.addView(top, new LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT));
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView head = Kit.text(c, headline, 22, Colors.TEXT, true);
        head.setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 4));
        if (!headline.isEmpty()) body.addView(head);
        if (!detail.isEmpty()) body.addView(Kit.text(c, detail, 17, Colors.SUB, false));
        panel.addView(body, new LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT));
        for (Object[] l : lines) {
            TextView row = Controls.small(c, (ButtonSpec.Role) l[1], (String) l[0], v -> ((Runnable) l[2]).run());
            LinearLayout.LayoutParams each = new LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT);
            each.topMargin = Kit.dp(c, 10);
            panel.addView(row, each);
        }
        for (int i = 0; i < choices.size(); i += 2) {   // two to a row
            buttons = new LinearLayout(c);
            buttons.setPadding(0, Kit.dp(c, 10), 0, 0);
            for (int j = i; j < i + 2; j++) {
                LinearLayout.LayoutParams each = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
                each.setMarginStart(j == i ? 0 : Kit.dp(c, 10));
                if (j >= choices.size()) { each.height = 0; buttons.addView(new View(c), each); continue; }   // a plain View would otherwise fill the screen
                final Object[] ch = choices.get(j);
                buttons.addView(Controls.small(c, (ButtonSpec.Role) ch[1], (String) ch[0], v -> ((Runnable) ch[2]).run()), each);
            }
            panel.addView(buttons, new LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        Ui.spillShadows(panel);   // rows and the header would otherwise cut the buttons' shadows off square
        String words = headline + "\n" + detail;
        if (!words.equals(drawnWords)) {
            drawnWords = words;
            if (panel.getChildCount() > 1) {   // the message and what follows it settle in one after another, the title bar staying put
                java.util.List<View> arriving = new java.util.ArrayList<>();
                for (int i = 1; i < panel.getChildCount(); i++) arriving.add(panel.getChildAt(i));
                Motion.stagger(arriving, 0);
            }
        }
    }

    /** Dragging this view moves the window; a tap that did not move runs {@code tap}. */
    @SuppressLint("ClickableViewAccessibility")
    private void drag(View handle, Runnable tap) {
        final int slop = ViewConfiguration.get(c).getScaledTouchSlop();
        final float[] from = new float[2];
        final int[] start = new int[2];
        final boolean[] moved = new boolean[1];
        handle.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    from[0] = e.getRawX(); from[1] = e.getRawY();
                    start[0] = lp.x; start[1] = lp.y;
                    moved[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - from[0], dy = e.getRawY() - from[1];
                    if (Math.abs(dx) > slop || Math.abs(dy) > slop) moved[0] = true;
                    if (moved[0]) { lp.x = start[0] + Math.round(dx); lp.y = start[1] + Math.round(dy); keepOnScreen(); }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (moved[0]) prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply();
                    else if (tap != null) tap.run();
                    return true;
                default:
                    return true;
            }
        });
    }

    private void keepOnScreen() {
        if (!added) return;
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        lp.x = Math.max(0, Math.min(lp.x, dm.widthPixels - panel.getWidth()));
        lp.y = Math.max(0, Math.min(lp.y, dm.heightPixels - panel.getHeight()));
        try { wm.updateViewLayout(panel, lp); } catch (RuntimeException ignored) { }
    }
}
