package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Elevation;
import android.animation.LayoutTransition;
import com.chrisfriday.driverprofiles.profiles.AppSettings;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.util.Log;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.CardSwitch;
import com.chrisfriday.driverprofiles.profiles.CarState;
import com.chrisfriday.driverprofiles.profiles.FakeCarBackend;
import com.chrisfriday.driverprofiles.profiles.LastUsedRecorder;
import com.chrisfriday.driverprofiles.profiles.HomeText;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.PhonePick;
import com.chrisfriday.driverprofiles.profiles.Phones;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.Navigation;
import com.chrisfriday.driverprofiles.profiles.Roster;
import com.chrisfriday.driverprofiles.profiles.BubbleStage;
import com.chrisfriday.driverprofiles.profiles.LoadedBubble;
import com.chrisfriday.driverprofiles.profiles.ProfileLoader;
import com.chrisfriday.driverprofiles.profiles.ProfileStore;
import com.chrisfriday.driverprofiles.profiles.Setting;
import com.chrisfriday.driverprofiles.profiles.SpecialMode;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The opening screen: the driver picker (spec 5.1), the create flow (5.2) and the profile edit
 * screen with its three tabs (5.3-5.5). Same look as the Alerts screen: graphite cards with hairline
 * dividers, 76 dp pill tabs in the header, left column for the headline and the big action,
 * right column for the list. Talks only to CarBackend / ProfileStore / ProfileLoader (via Cars).
 */
public class ProfilesActivity extends Activity implements ScreenHost {
    /** Avatar colours (see Roster.SWATCHES). */
    static final int[] COLORS = Roster.SWATCHES;

    private FrameLayout root;
    /** Where the "Loaded" bubble sits, over every page; empty without one. */
    private FrameLayout bubbleSlot;
    private LoadedBubbleView bubble;
    private final Handler h = new Handler(Looper.getMainLooper());
    private ProfileStore store;
    private Roster roster;
    private ProfileLoader loader;
    private CarBackend car;

    /** Which screen is showing, and what a car event, a resume, a new window shape and Back do to it. */
    private final Navigation nav = new Navigation();
    /** The driver loaded a moment ago: their ring draws itself in on the next build of the screen. */
    private String justLoaded;
    private ScrollView bodyScroll;
    private CarBackend.CarListener carListener;
    /** This screen while it is the one in front, else null (main thread). */
    static ProfilesActivity front;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.refresh(this);
        // transparent bars over a full-window Backdrop: the page background continues behind them (no hard line under the status bar)
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setBackgroundDrawable(new Ui.Backdrop());
        car = Cars.car(this);
        store = Cars.store(this);
        roster = new Roster(store, new Roster.Effects() {
            @Override public void deletePhoto(Profile p) { Photos.delete(ProfilesActivity.this, p); }
            @Override public String activeId() { return Cars.activeId(ProfilesActivity.this); }
            @Override public void clearActive() { Cars.loadNobody(ProfilesActivity.this); }
            @Override public long now() { return Cars.now(); }
        });
        loader = Cars.loader(this);
        Cars.startRecording(this);
        Cars.startup(this);
        int imported = Photos.importStaged(this);
        if (imported > 0) toast(imported == 1 ? Lang.t("photos.imported.one") : Lang.t("photos.imported.many", imported));

        root = new FrameLayout(this);
        root.setBackground(new Ui.Backdrop());
        buildBubble();
        setContentView(root);
        Ui.direction(getWindow().getDecorView());
        Ui.keepShadows(root);

        carListener = new CarBackend.CarListener() {
            @Override public void onGear(CarState.Gear g, int kph) { post(); }
            @Override public void onSpecialMode(SpecialMode m, boolean on) { post(); }
            @Override public void onSupportChanged(Setting s, boolean ok) { post(); }
            private void post() { h.post(nav::reload); }
        };
        car.addCarListener(carListener);
        showPicker();
        if (Cars.debug(this)) openForTest(getIntent().getStringExtra("screen"));
    }

    /** Debug builds only: open a screen by name so the layout scenarios need no taps that depend on the language: settings, new (new driver), phone (Alex's phone picker), edit0 (Car settings), edit1 (Keys), edit2 (Preferences). */
    private void openForTest(String screen) {
        if (screen == null) return;
        try {
            if (screen.equals("settings")) { settingsScreen().show(); return; }
            if (screen.equals("new")) { new NewDriverScreen(this).show(); return; }
            if (screen.equals("phone")) { Profile p = store.get("alex"); if (p != null) new PhonePickerScreen(this, p, false, () -> { }).show(); return; }
            if (screen.startsWith("edit")) { Profile p = store.get("alex"); if (p != null) showEdit(p, screen.charAt(4) - '0'); }
        } catch (IOException | RuntimeException e) { Log.w(Cars.TAG, "openForTest " + screen + ": " + e); }
    }


    @Override protected void onStart() {
        super.onStart();
        Bubbles.appShown(this);   // a "Loaded" bubble that is up moves in here
    }

    @Override protected void onStop() {
        if (!isChangingConfigurations()) {
            Bubbles.appHidden(this);   // ...and follows the driver out again
        }
        super.onStop();
    }

    @Override protected void onPause() {
        if (front == this) front = null;
        StartupOverlay.setHidden(false);
        ProfileService.sync(this);
        HomeCard.refresh(this);   // names, photos, drivers and the language may have changed while the app was open
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        front = this;
        Theme.refresh(this);
        StartupOverlay.setHidden(true);   // the main app is all you should see; the picker comes back when it closes
        ProfileService.sync(this);
        nav.reload();   // a start-up load may have happened while we were behind another window
        CarProbe.watch(probeScreen);
        showProbe();
        // Opening the app after a screen reboot: try to bring the helper back by itself, once.
        if (!autoTried && !HelperPing.isAlive(this)) {
            autoTried = true;
            h.postDelayed(() -> { if (!isFinishing() && !isDestroyed() && !HelperPing.isAlive(this)) settingsScreen().startHelper(); }, 4000);   // a running watchdog pings within ~2 s
        }
    }

    @Override protected void onDestroy() {
        CarProbe.unwatch(probeScreen);
        if (settings != null) settings.release();
        if (isFinishing()) HelperSetup.forget();
        if (probeDialog != null) probeDialog.dismiss();   // the next screen shows it again
        vehicleWatch.removeCallbacksAndMessages(null);
        car.removeCarListener(carListener);
        DriverState.screenClosed();
        super.onDestroy();
    }

    /**
     * The window is resized without recreating the activity (see configChanges in the manifest), so whatever screen is
     * showing, and what is half done on it, stays: the layout is just built again for the new size.
     */
    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        nav.rebuild();   // the window changed shape (rotation, or the car's split screen)
    }

    /** Below this many dp the two-pane screens stack (a phone-sized window: half of the screen, or the car turned upright). */
    private static final int COMPACT_BELOW_DP = 900;

    /** Width of this window in dp: the whole screen, half of it in split screen, the short side upright. */
    private int widthDp() { return getResources().getConfiguration().screenWidthDp; }

    @Override public boolean compact() { return widthDp() < COMPACT_BELOW_DP; }

    /** Margin at the sides of every screen. */
    private int sidePadDp() { return compact() ? 28 : 48; }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        // opening the app lands on the drivers screen, except over a dialog left open: its answer belongs to the screen under it (which it would crash without)
        if (!Kit.dialogOpen(this)) showPicker();
    }

    @Override public void onBackPressed() {
        if (!nav.back()) super.onBackPressed();
    }

    // ---- building blocks, same anatomy as MainActivity -------------------------------------

    private SettingsScreen settings;
    private SettingsScreen settingsScreen() { if (settings == null) settings = new SettingsScreen(this); return settings; }

    @Override public Activity activity() { return this; }
    @Override public boolean onSettings() { return nav.on(Navigation.SETTINGS); }
    @Override public int scrolledTo(ScrollView sv) { return scrolledToView(sv); }
    @Override public void keepScroll(ScrollView sv, int y) { keepScrollAt(sv, y); }
    @Override public Roster roster() { return roster; }
    @Override public ProfileStore store() { return store; }
    @Override public Runnable simulatedPanel() { return car.simulated() ? this::fakePanel : null; }
    private EditScreen edit;
    private EditScreen editScreen() { if (edit == null) edit = new EditScreen(this); return edit; }

    @Override public void leaveEdit() { bodyScroll = null; if (edit != null) edit.leave(); }
    @Override public void showEdit(Profile p, int tab) { editScreen().show(p, tab); }
    @Override public CarBackend car() { return car; }
    @Override public ProfileLoader loader() { return loader; }
    @Override public void reload() { nav.reload(); }
    @Override public View chip(String label) { return chipView(label); }
    @Override public String summary(Profile p) { return Roster.summary(p); }
    @Override public boolean takeJustLoaded(String id) {
        if (!id.equals(justLoaded)) return false;
        justLoaded = null;
        return true;
    }
    @Override public void deleted(Profile p, int at) {
        goneDriver = p;
        goneAt = at;
        showPicker();   // the driver's card is still drawn, in its place, and leaves from there
    }
    @Override public void post(Runnable r) { h.post(r); }
    @Override public int shadowPad() { return SHADOW_PAD; }
    @Override public ScrollView clippedScroll() { return new ClippedScroll(this); }

    @Override public int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    static GradientDrawable round(int color, float r) { return Ui.round(color, r); }

    @Override public TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Fonts.semibold(this) : Fonts.regular(this));
        return t;
    }

    /** A page title the way iOS sets a large title: heavy and tightly tracked. */
    @Override public TextView largeTitle(String s) {
        TextView t = text(s, 40, Colors.TEXT, false);
        t.setTypeface(Fonts.heavy(this));
        t.setLetterSpacing(-0.02f);
        return t;
    }

    private static final int SHADOW_PAD = 14;

    /** Layout params for a scroller whose content is padded by SHADOW_PAD: pulled out so cards still line up. */
    @Override public LinearLayout.LayoutParams scrollLp(int w, int h, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h, weight);
        lp.setMarginStart(-dp(SHADOW_PAD));
        lp.setMarginEnd(-dp(SHADOW_PAD));
        return lp;
    }

    /**
     * A ScrollView that clips what it draws to its own box. The layouts around it switch child clipping off so
     * card shadows can spill past the edges, and without this the scrolled cards draw over the buttons above.
     */
    private static final class ClippedScroll extends ScrollView {
        ClippedScroll(android.content.Context c) { super(c); }

        /** More content below what is showing? The padding that makes room for shadows doesn't count. */
        private boolean moreBelow() {
            View child = getChildAt(0);
            if (child == null) return false;
            int contentBottom = child.getHeight() - child.getPaddingBottom() - getScrollY();
            float slack = 28f * getResources().getDisplayMetrics().density;   // trailing spacing isn't content worth a hint
            return contentBottom > getHeight() - getPaddingBottom() + slack;
        }

        // The soft edge says "there is more this way", so it only shows when there is: nothing when it all fits, and
        // nothing at the very end of a long list.
        @Override protected float getBottomFadingEdgeStrength() { return moreBelow() ? super.getBottomFadingEdgeStrength() : 0f; }

        @Override protected float getTopFadingEdgeStrength() { return getScrollY() > 0 ? super.getTopFadingEdgeStrength() : 0f; }

        @Override protected void dispatchDraw(Canvas c) {
            c.save();
            c.clipRect(0, getScrollY(), getWidth(), getScrollY() + getHeight());
            super.dispatchDraw(c);
            c.restore();
        }
    }

    @Override public ScrollView scroller(View child) {
        ScrollView sv = new ClippedScroll(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(dp(40));
        // shadows need room: pad the content inside the scroller (the call sites pull the scroller out by the same amount)
        child.setPadding(dp(SHADOW_PAD), dp(10), dp(SHADOW_PAD), dp(96));
        sv.setClipToPadding(false);
        sv.addView(child, new FrameLayout.LayoutParams(-1, -2));
        return sv;
    }

    /** How far down a screen's scroller is, or is about to be if it was rebuilt a moment ago and has not been laid out yet. */
    private static int scrolledToView(ScrollView sv) {
        if (sv == null) return 0;
        return !sv.isLaidOut() && sv.getTag() instanceof Integer ? (Integer) sv.getTag() : sv.getScrollY();
    }

    /** Put a rebuilt screen's scroller where the old one was, as it is laid out and so before it is first drawn: a redraw keeps the place, without a flash. */
    private static void keepScrollAt(final ScrollView sv, final int y) {
        if (y <= 0) return;
        sv.setTag(y);
        sv.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                v.removeOnLayoutChangeListener(this);
                v.scrollTo(0, y);
            }
        });
    }


    @Override public void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override public void fail(IOException e) { toast(Lang.t("error.save", Lang.detail(e.getMessage()))); }

    @Override public AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, R.style.AppDialog);
    }

    @Override public AlertDialog show(AlertDialog.Builder b) {
        AlertDialog d = b.create();
        Ui.direction(d.getWindow().getDecorView());
        // A dialog with a text field is asking for typing: raise the keyboard with it rather than wait for a tap.
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        d.setOnShowListener(x -> {
            View f = d.findViewById(android.R.id.content);
            EditText et = f == null ? null : firstEdit(f);
            if (et == null) return;
            et.requestFocus();
            et.setSelection(et.getText().length());
        });
        d.show();
        styleDialog(d);   // straight away, so the entrance never shows the stock buttons
        return d;
    }

    private static EditText firstEdit(View v) {
        if (v instanceof EditText) return (EditText) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                EditText e = firstEdit(g.getChildAt(i));
                if (e != null) return e;
            }
        }
        return null;
    }

    /** The app's own look for a stock dialog (shared with the other screens that raise one). */
    private void styleDialog(AlertDialog d) { Kit.styleDialog(this, d); }

    @Override public EditText input(String hint, String value) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value);
        et.setSingleLine(true);
        et.setTextSize(20);
        et.setTextColor(Colors.TEXT);
        et.setHintTextColor(Colors.SUB);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        et.setBackground(Ui.recessed(this, 16));   // a visible box, not a hairline
        et.setPadding(dp(20), dp(14), dp(20), dp(14));
        et.setMinHeight(dp(60));
        return et;
    }

    // ---- screen chrome ---------------------------------------------------------------------------

    private View currentPage;
    private Runnable finishPush;

    /**
     * Put a screen up. The screens sit on a map, and every move shows where you are going on it:
     *   - Drivers is home, at the left. Edit driver and Settings are one step deeper, to its right. Going deeper, the
     *     new page slides in from the right over the old one (which drifts left a little); Back slides the top page
     *     away to the right, back to home. The Back button is named after where it goes.
     *   - Edit and Settings are siblings at the same depth, so moving between them is neither deeper nor back: the new
     *     page rises from below instead.
     *   - Sections within a screen (the tabs on Edit) are neighbours in a row, and only their own panel slides, in
     *     the direction of the tab you chose (see renderEdit): the scope of the motion is the scope of the change.
     * Depth is also stacked in height: pages, then cards, then the bubble, then dialogs, each casting a larger shadow.
     * The motion is a soft spring, and the page being covered dims as it recedes; every page is opaque at rest and carries its own backdrop.
     */
    /** How far a page dims as another slides over it (it brightens again coming back). */
    private static final float RECEDE = 0.55f;

    @Override public void screen(View v, Navigation.Screen next) {
        Navigation.Move move = nav.show(next);
        DriverState.shown(nav.kind(), nav.on(Navigation.PICKER));
        if (finishPush != null) finishPush.run();
        boolean push = move.direction != Navigation.Direction.NONE && currentPage != null && root.getWidth() > 0;
        final int dir = move.direction == Navigation.Direction.DEEPER ? 1 : move.direction == Navigation.Direction.BACK ? -1 : 0;
        final boolean deeper = dir > 0;
        v.setBackground(new Ui.Backdrop());
        if (!push) {
            screen(v);
            currentPage = v;
            return;
        }
        final View old = currentPage;
        final View neu = v;
        currentPage = neu;
        final float w = root.getWidth(), hgt = root.getHeight();
        root.removeView(bubbleSlot);
        if (dir >= 0) root.addView(neu, new FrameLayout.LayoutParams(-1, -1));
        else root.addView(neu, 0, new FrameLayout.LayoutParams(-1, -1));
        addBubbleSlot();
        final View mover = dir >= 0 ? neu : old;   // the page that slides is the one on top
        mover.setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS);
        mover.setElevation(dp(Elevation.PAGE_SLIDE));
        final int ms = 460;
        if (dir == 0) {   // siblings: rises from below over the old page, which sinks away a touch
            neu.setTranslationY(hgt);
            neu.animate().translationY(0).setDuration(ms).setInterpolator(Ui.SMOOTH);
            old.animate().translationY(-hgt * 0.06f).alpha(RECEDE).setDuration(ms).setInterpolator(Ui.SMOOTH);
        } else if (deeper) {
            neu.setTranslationX(w);
            neu.animate().translationX(0).setDuration(ms).setInterpolator(Ui.SMOOTH);
            old.animate().translationX(-w * 0.28f).alpha(RECEDE).setDuration(ms).setInterpolator(Ui.SMOOTH);
        } else {
            neu.setTranslationX(-w * 0.28f);
            neu.setAlpha(RECEDE);
            neu.animate().translationX(0).alpha(1f).setDuration(ms).setInterpolator(Ui.SMOOTH);
            old.animate().translationX(w).setDuration(ms).setInterpolator(Ui.SMOOTH);
        }
        finishPush = () -> {
            finishPush = null;
            old.animate().cancel();
            neu.animate().cancel();
            root.removeView(old);
            neu.setTranslationX(0);
            neu.setTranslationY(0);
            neu.setAlpha(1f);
            neu.setElevation(0);
        };
        neu.animate().withEndAction(() -> { if (finishPush != null) finishPush.run(); });
    }

    private void screen(View v) {
        root.removeAllViews();
        root.addView(v, new FrameLayout.LayoutParams(-1, -1));
        addBubbleSlot();
    }

    private void addBubbleSlot() {
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bp.bottomMargin = dp(32) - LoadedBubbleView.shadowRoom(this);
        root.addView(bubbleSlot, bp);
    }

    @Override public LinearLayout outer() {
        LinearLayout o = Panels.vertical(this);
        // transparent: the root draws the backdrop
        o.setPadding(dp(sidePadDp()), dp(20), dp(sidePadDp()), dp(0));
        o.setClipToPadding(false);
        o.setClipChildren(false);
        return o;
    }

    /** The shared header calls this: Drivers and Settings are the two screens of this activity. */
    void showTab(Nav.Tab tab) {
        if (tab == Nav.Tab.SETTINGS) settingsScreen().show(); else showPicker();
    }

    // ---- 5.1 picker ----------------------------------------------------------------------------------

    private final android.os.Handler vehicleWatch = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Once the car's model code has been read, draw the home screen again when it says "not listed" (the notice is part of its status line). */
    private void watchVehicle() {
        if (VehicleDefs.current(this) == null) { vehicleWatch.postDelayed(this::watchVehicle, 3000); return; }
        if (VehicleDefs.unknownCar(this) && nav.on(Navigation.PICKER)) nav.reload();
    }

    /** The Drivers screen's cards, and where they stood the last time it was laid out: a redraw that makes the line above them taller or shorter slides them. */
    private View pickerScroll;
    private int pickerScrollTop = -1;
    private String pickerStatus = "";

    @Override public void showPicker() {
        final int topBefore = pickerScroll != null && pickerScroll.isAttachedToWindow() ? pickerScrollTop : -1;
        final String statusBefore = pickerStatus;
        Theme.refresh(this);   // back to the loaded driver's colour
        leaveEdit();
        LinearLayout page = outer();

        page.addView(Nav.header(this, Nav.Tab.DRIVERS, car.simulated() ? this::fakePanel : null),
                new LinearLayout.LayoutParams(-1, dp(Nav.HEADER_H)));

        // headline + status, like "All set" on the Alerts screen
        TextView headline = text("", compact() ? 36 : 44, Colors.TEXT, false);
        headline.setText(greetingSpan());
        headline.setTypeface(Fonts.heavy(this));
        headline.setLetterSpacing(-0.02f);
        headline.setMaxLines(2);
        headline.setEllipsize(android.text.TextUtils.TruncateAt.END);
        headline.setPadding(0, dp(12), 0, 0);
        page.addView(headline);
        TextView status = text("", 19, Colors.SUB, false);
        status.setText(statusLine());
        if (VehicleDefs.current(this) == null) vehicleWatch.postDelayed(this::watchVehicle, 3000);   // the model code is not read yet: look again, to tell the driver if the car is not listed
        status.setPadding(0, dp(8), 0, dp(20));
        page.addView(status);

        LinearLayout grid = Panels.vertical(this);
        List<View> cards = new ArrayList<>();
        try {
            for (Profile p : store.list()) cards.add(profileCard(p));
        } catch (IOException e) { fail(e); }
        final Profile gone = goneDriver;
        goneDriver = null;
        View goneCard = null;
        if (gone != null) {   // a driver has just been deleted: their card stays a moment, then leaves and the others close up
            goneCard = profileCard(gone);
            goneCard.setClickable(false);
            goneCard.setOnClickListener(null);
            cards.add(Math.max(0, Math.min(goneAt, cards.size())), goneCard);
        }
        cards.add(guestCard());
        cards.add(addCard());
        // as many cards across as fit at a readable width (5 on the full screen, 3 in half of it); few drivers: the cards
        // share the whole width instead of leaving a gap on the right
        final int fit = (widthDp() - 2 * sidePadDp() + CARD_GAP_DP) / (MIN_CARD_DP + CARD_GAP_DP);
        final int perRow = Math.max(1, Math.min(Math.min(5, fit), cards.size()));
        LinearLayout rowL = null;
        for (int i = 0; i < cards.size(); i++) {
            if (i % perRow == 0) {
                rowL = new LinearLayout(this);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.bottomMargin = dp(CARD_GAP_DP);
                grid.addView(rowL, rp);
            }
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1f);
            cp.setMarginEnd((i % perRow == perRow - 1) ? 0 : dp(CARD_GAP_DP));
            rowL.addView(cards.get(i), cp);
        }
        while (rowL != null && rowL.getChildCount() < perRow) {
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 1, 1f);
            sp.setMarginEnd(rowL.getChildCount() == perRow - 1 ? 0 : dp(CARD_GAP_DP));
            rowL.addView(new View(this), sp);
        }
        ScrollView sv = scroller(grid);
        page.addView(sv, scrollLp(-1, 0, 1f));
        pickerScroll = sv;
        pickerStatus = status.getText().toString();
        sv.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> pickerScrollTop = t);
        if (topBefore >= 0) {
            // drawn again while the driver is looking at it (a load, Park, a notice): what changed above the cards eases, so nothing jumps
            if (!pickerStatus.equals(statusBefore)) { status.setAlpha(0f); status.animate().alpha(1f).setDuration(Motion.MOVE_MS).setInterpolator(Motion.MOVE); }
            sv.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    sv.getViewTreeObserver().removeOnPreDrawListener(this);
                    int shift = topBefore - sv.getTop();
                    if (shift != 0) {
                        sv.setTranslationY(shift);
                        sv.animate().translationY(0).setDuration(Motion.MOVE_MS).setInterpolator(Motion.MOVE);
                    }
                    return true;
                }
            });
        }
        boolean opening = nav.kind().isEmpty();   // only when the app opens: choosing a driver or a car event rebuilds this screen and must not replay it
        screen(page, Navigation.Screen.of(Navigation.PICKER, Navigation.Depth.HOME, this::showPicker, this::showPicker, null));
        if (opening) enterCards(cards);
        if (goneCard != null) leaveCard(goneCard, cards.indexOf(goneCard));
        if (slideInFrom >= 0) {   // closing the gap: the cards that were after the deleted one arrive from where they stood
            final float from = dp((widthDp() - 2 * sidePadDp() - CARD_GAP_DP * (perRow - 1)) / perRow + CARD_GAP_DP);   // one card along
            for (int i = slideInFrom; i < cards.size(); i++) {
                View c = cards.get(i);
                c.setTranslationX(from);
                c.setAlpha(0.4f);
                c.animate().translationX(0).alpha(1f).setStartDelay(35L * (i - slideInFrom)).setDuration(Motion.MOVE_MS).setInterpolator(Motion.MOVE);
            }
            slideInFrom = -1;
        }
    }

    private Profile goneDriver;
    private int goneAt;

    /** The deleted driver's card shrinks and fades where it stands; then the screen is drawn without it, the cards after it sliding up to the gap. */
    private void leaveCard(final View card, final int at) {
        card.animate().alpha(0f).scaleX(0.86f).scaleY(0.86f).setStartDelay(480).setDuration(MOTION_LEAVE_MS)
                .setInterpolator(new android.view.animation.AccelerateInterpolator(1.1f)).withEndAction(() -> {
            if (isDestroyed() || !nav.on(Navigation.PICKER)) return;
            slideInFrom = at;
            showPicker();
        });
    }

    private static final long MOTION_LEAVE_MS = 280;
    private int slideInFrom = -1;

    private static final int CARD_GAP_DP = 20, MIN_CARD_DP = 165;

    /** The cards settle in one after another when the app opens. */
    private void enterCards(List<View> cards) {
        for (int i = 0; i < cards.size(); i++) {
            View c = cards.get(i);
            c.setTranslationY(dp(46));
            c.setAlpha(0f);
            c.setScaleX(0.96f);
            c.setScaleY(0.96f);
            c.animate().translationY(0).alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(55L * i).setDuration(520).setInterpolator(Ui.SMOOTH);
        }
    }

    private String dayPart() { return HomeText.dayPart(System.currentTimeMillis(), java.util.TimeZone.getDefault()); }

    /** "Good morning, Alex" once someone is loaded (the name in their colour); otherwise "Morning. Who's driving?". */
    private CharSequence greetingSpan() {
        Profile a = Cars.active(this);
        if (a == null) return Lang.t("picker.head." + dayPart());
        String line = Lang.t("greet." + dayPart(), "\u0001");   // the name goes where the marker is, in the profile's colour
        int at = line.indexOf('\u0001');
        if (at < 0) return line;
        SpannableStringBuilder sb = new SpannableStringBuilder(line.substring(0, at));
        sb.append(a.name).append(line.substring(at + 1));
        sb.setSpan(new ForegroundColorSpan(Colors.ACCENT_TEXT), at, at + a.name.length(), 0);
        return sb;
    }

    private CharSequence statusLine() {
        Profile a = Cars.active(this);
        SpannableStringBuilder sb = new SpannableStringBuilder(HomeText.statusLead(a != null, System.currentTimeMillis(), java.util.TimeZone.getDefault()));
        ProfileLoader.Result last = loader.current();
        java.util.List<String> late = a != null && last != null && !last.undone && a.id.equals(last.profileId) ? LoadedBubble.lateLines(last) : java.util.Collections.<String>emptyList();
        for (String n : HomeText.homeNotices(car.state(), VehicleDefs.unknownCar(this), a != null, a == null ? null : loader.notAppliedNotice(a.id), late)) warn(sb, n);
        return sb;
    }

    private void warn(SpannableStringBuilder sb, String s) {
        sb.append("\n");   // each notice on its own line, so it never runs on mid-sentence or wraps awkwardly
        int start = sb.length();
        sb.append(s);
        sb.setSpan(new ForegroundColorSpan(Colors.WARN), start, sb.length(), 0);
    }


    /** Shared card frame so every card on the picker is the same height. */
    private LinearLayout pickerCard(boolean active) {
        LinearLayout c = Panels.vertical(this);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(16), dp(24), dp(16), dp(16));
        c.setMinimumHeight(dp(322));   // every card the same height, whatever it holds (with or without an Edit button)
        if (active) {
            c.setBackground(Ui.activeCard(this, 24));
            Ui.elevate(c, ACTIVE_ELEVATION, Colors.ACCENT);   // pushed in: lower than the raised cards beside it, with a faint glow
        } else {
            c.setBackground(Ui.card(this, 24));
            Ui.elevate(c, CARD_ELEVATION);
        }
        c.setClipToOutline(true);
        Motion.press(c);   // the whole card sinks under the finger and its shadow collapses (the click itself is untouched)
        return c;
    }

    private static final float ACTIVE_ELEVATION = Elevation.SUNK, CARD_ELEVATION = Elevation.CARD;

    /**
     * The card you just chose is pressed in like a button: it dips under the finger, springs back, and settles lower
     * than the cards beside it, which is how it stays when it is the loaded one.
     */
    private void pressIn(final View card) {
        card.setElevation(dp(CARD_ELEVATION));
        card.animate().scaleX(0.955f).scaleY(0.955f).setDuration(90).withEndAction(() ->
                card.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(Ui.SMOOTH));
        android.animation.ObjectAnimator sink = android.animation.ObjectAnimator.ofFloat(card, "elevation", dp(CARD_ELEVATION), dp(ACTIVE_ELEVATION));
        sink.setDuration(380);
        sink.setInterpolator(Ui.SMOOTH);
        sink.start();
    }

    /** Small tinted pill, like the "Kept off" pill on the Alerts screen. */
    private TextView chipView(String label) {
        TextView t = text(label, 16, Colors.ACCENT_TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(Colors.ACCENT_DEEP, dp(16)));
        t.setPadding(dp(14), dp(3), dp(14), dp(3));
        t.setMinHeight(dp(28));   // same height as a plain summary line, so the Edit buttons line up
        return t;
    }

    private View titleBlock(String name, String sub, int subColor) {
        LinearLayout b = Panels.vertical(this);
        b.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView n = text(name, 24, Colors.TEXT, true);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        n.setGravity(Gravity.CENTER);
        n.setPadding(0, dp(16), 0, dp(2));
        b.addView(n, new LinearLayout.LayoutParams(-1, -2));
        // the line under the name is always the same height, whether it is a "Loaded" tag or a summary, so
        // the Edit buttons across the cards line up
        FrameLayout slot = new FrameLayout(this);
        View line;
        if (subColor == Colors.ACCENT_TEXT) {
            line = chipView(sub);
            slot.addView(line, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        } else {
            TextView t = text(sub, 17, subColor, false);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            slot.addView(t, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        }
        b.addView(slot, new LinearLayout.LayoutParams(-1, dp(34)));
        return b;
    }

    private View profileCard(final Profile p) {
        boolean active = p.id.equals(Cars.activeId(this));
        LinearLayout c = pickerCard(active);
        c.setClickable(true);
        c.setContentDescription(active ? Lang.t("card.load.loaded.desc", p.name) : Lang.t("card.load.desc", p.name));
        c.setOnClickListener(v -> load(p));
        Ui.Avatar av = Ui.avatarFor(this, p, active);
        if (p.id.equals(justLoaded)) {
            justLoaded = null;
            av.playRing();
            pressIn(c);   // the card is pushed in, like a button
        }
        c.addView(av, new LinearLayout.LayoutParams(dp(120), dp(120)));
        c.addView(titleBlock(p.name, active ? Lang.t("card.loaded") : summary(p), active ? Colors.ACCENT_TEXT : Colors.SUB));

        // Edit is a plain labelled button, set well apart from the avatar so it isn't hit by mistake. It is the small size,
        // so it stays quiet next to the card's own big "load me" target, and the card keeps one fixed height.
        TextView edit = Controls.small(this, ButtonSpec.Role.SECONDARY, Lang.t("card.edit"), v -> showEdit(p, 0));
        edit.setContentDescription(Lang.t("card.edit.desc", p.name));
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, -2);
        ep.topMargin = dp(18);
        c.addView(edit, ep);
        return c;
    }

    @Override public View iconDisc(String type, boolean dashed) {
        FrameLayout f = new FrameLayout(this);
        if (dashed) {   // an empty slot: only a dashed outline printed on the card, no height
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(0);
            g.setStroke(dp(3), Colors.DIM, dp(8), dp(6));
            f.setBackground(g);
        } else {   // the guest disc is a solid object: it stands up like the avatars
            f.setBackground(Ui.control(this, Colors.RAISED, -1, 0, 0));
            Ui.elevate(f, Elevation.CONTROL);
        }
        View ic = new Ui.KeyIcon(this, type);
        f.addView(ic, new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER));
        return f;
    }

    private View guestCard() {
        boolean active = Cars.activeId(this) == null;
        LinearLayout c = pickerCard(active);
        c.setClickable(true);
        c.setContentDescription(Lang.t("guest.desc"));
        c.setOnClickListener(v -> {
            Cars.loadNobody(this);
            toast(Lang.t("guest.toast"));
        });
        c.addView(iconDisc("guest", false), new LinearLayout.LayoutParams(dp(120), dp(120)));
        c.addView(titleBlock(Lang.t("guest.title"), active ? Lang.t("guest.loaded") : Lang.t("guest.visiting"), active ? Colors.ACCENT_TEXT : Colors.SUB));
        return c;
    }

    private View addCard() {
        boolean can = store.canAdd();
        LinearLayout c = pickerCard(false);
        if (!can) Ui.disabled(c);
        c.setClickable(can);
        c.setContentDescription(can ? Lang.t("add.desc") : Lang.t("add.desc.unavailable", ProfileStore.capReason()));
        if (can) c.setOnClickListener(v -> new NewDriverScreen(this).show());
        c.addView(iconDisc("plus", true), new LinearLayout.LayoutParams(dp(120), dp(120)));
        c.addView(titleBlock(Lang.t("add.title"), can ? Lang.t("add.sub") : Lang.t("add.limit"), can ? Colors.SUB : Colors.WARN));
        return c;
    }

    // ---- loading a profile (7.1) ------------------------------------------------------------------

    @Override public void load(Profile p) {
        justLoaded = p.id;   // before the load: the screen is drawn again during it, and draws this driver's ring in
        final ProfileLoader.Result r;
        try { r = Cars.loadProfile(this, p.id, true); } catch (IOException e) { fail(e); return; }
        if (r == null) { showPicker(); return; }
        Bubbles.show(this, r);
    }

    /** Who is loaded has changed, here or elsewhere (an arrival, a picker, the home screen card): draw this screen again. */
    void loadedChanged() { nav.reload(); }

    private void buildBubble() {
        bubbleSlot = new FrameLayout(this);
        bubbleSlot.setClipChildren(false);
        bubbleSlot.setClipToPadding(false);
        bubbleSlot.setTranslationZ(dp(Elevation.OVERLAY));   // above the pages and cards, below a page that is sliding in
    }

    // the app's place for the "Loaded" bubble (Bubbles)

    void putBubble(BubbleStage.Bubble b) {
        bubble = LoadedBubbleView.build(this, b);
        bubbleSlot.removeAllViews();
        bubbleSlot.addView(bubble.holder, new FrameLayout.LayoutParams(-2, -2));
        bubble.slideIn();
    }

    void takeBubble() {
        bubble = null;
        bubbleSlot.removeAllViews();
    }

    void leaveBubble() {
        final LoadedBubbleView v = bubble;
        if (v != null) v.slideOut(() -> { if (v == bubble) takeBubble(); });
    }

    // ---- 5.2 create flow ---------------------------------------------------------------------------


    /**
     * Draw the screen again, fading from how it looked: for a change that recolours all of it. The picture of the old one is taken from the window as
     * it is shown, shadows and all, and lies over the new one while it fades.
     */
    @Override public void crossfade(final Runnable redraw) {
        final int w = root.getWidth(), height = root.getHeight();
        if (w == 0 || height == 0) { redraw.run(); return; }
        final android.graphics.Bitmap before = android.graphics.Bitmap.createBitmap(w, height, android.graphics.Bitmap.Config.ARGB_8888);
        int[] at = new int[2];
        root.getLocationInWindow(at);
        final View page = currentPage;
        try {
            android.view.PixelCopy.request(getWindow(), new android.graphics.Rect(at[0], at[1], at[0] + w, at[1] + height), before, result -> {
                if (isDestroyed() || currentPage != page) return;   // gone elsewhere meanwhile (Back): that screen is not drawn over
                redraw.run();
                if (result != android.view.PixelCopy.SUCCESS) return;
                final android.graphics.drawable.BitmapDrawable old = new android.graphics.drawable.BitmapDrawable(getResources(), before);
                old.setBounds(0, 0, w, height);
                root.getOverlay().add(old);
                android.animation.ValueAnimator fade = android.animation.ValueAnimator.ofInt(255, 0);
                fade.setDuration(360);
                fade.addUpdateListener(a -> { old.setAlpha((Integer) a.getAnimatedValue()); root.invalidate(); });
                fade.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(android.animation.Animator a) { root.getOverlay().remove(old); }
                });
                fade.start();
            }, h);
        } catch (IllegalArgumentException e) {   // the window has no picture to give yet
            redraw.run();
        }
    }

    private boolean reportBusy, autoTried;

    /** Builds the car report off the main thread, then shows it (people photograph it, or adb pull the file). */
    @Override public void runReport() {
        if (reportBusy) return;
        reportBusy = true;
        toast(Lang.t("report.making"));
        new Thread(() -> {
            final String[] r = CarReport.make(getApplicationContext());
            h.post(() -> {
                reportBusy = false;
                if (isFinishing()) return;
                TextView t = new TextView(this);
                t.setTypeface(Typeface.MONOSPACE);
                t.setTextSize(13);
                t.setTextColor(Colors.TEXT);
                t.setTextIsSelectable(true);
                t.setPadding(dp(24), dp(16), dp(24), dp(16));
                t.setText(r[0] + "\n" + Lang.t("report.saved", r[1]));
                ScrollView sv = new ScrollView(this);
                sv.addView(t);
                show(dialog().setTitle(Lang.t("sys.report")).setView(sv).setPositiveButton(Lang.t("common.close"), null));
            });
        }, "driverprofiles-report").start();
    }

    // ---- car probe (a guided read-only check at the car, see CarProbe) ---------------------------------

    private AlertDialog probeDialog;
    private String probeShown;
    private final Runnable probeScreen = this::showProbe;

    @Override public void runProbe() {
        probeShown = null;
        if (CarProbe.current() != null) { showProbe(); return; }
        final int stopped = CarProbe.unfinished(this);
        if (stopped < 0) { startProbe(false); return; }
        show(dialog().setTitle(Lang.t("sys.probe")).setMessage(Lang.t("probe.unfinished", stopped + 1, ProbeLog.STEPS.length))
                .setPositiveButton(Lang.t("probe.continue"), (d, w) -> startProbe(true))
                .setNeutralButton(Lang.t("probe.restart"), (d, w) -> startProbe(false))
                .setNegativeButton(Lang.t("common.cancel"), null));
    }

    private void startProbe(boolean carryOn) {
        CarProbe.start(getApplicationContext(), carryOn);
        showProbe();
    }

    /** Show the probe where it is: when it moves on, and whenever this screen is built or comes back while one is under way. */
    private void showProbe() {
        final CarProbe p = CarProbe.current();
        if (p == null || isFinishing() || isDestroyed()) return;
        final CarProbe.Stage stage = p.stage();
        final int i = p.index();
        String now = stage + " " + i;
        if (now.equals(probeShown) && (probeDialog == null || probeDialog.isShowing())) return;   // already on show, or already said
        if (probeDialog != null) probeDialog.dismiss();
        probeDialog = null;
        probeShown = now;
        switch (stage) {
            case CONNECTING: toast(Lang.t("probe.connecting")); break;
            case WRITING: toast(Lang.t("probe.writing")); break;
            case UNREACHABLE:
                probeDialog = show(dialog().setTitle(Lang.t("sys.probe")).setMessage(Lang.t("probe.unreachable"))
                        .setPositiveButton(Lang.t("common.close"), (d, w) -> p.close()).setOnCancelListener(d -> p.close()));
                break;
            case STEP: probeStep(p, i); break;
            case DONE: probeResult(p); break;
        }
    }

    private void probeStep(final CarProbe p, final int i) {
        final int n = ProbeLog.STEPS.length;
        probeDialog = show(dialog().setTitle(Lang.t("probe.step", i + 1, n))
                .setMessage(ProbeLog.STEPS[i].prompt() + "\n\n" + (i == p.carriedAt() ? Lang.t("probe.carried") + "\n\n" : "") + Lang.t("probe.doit"))
                .setCancelable(false)
                .setPositiveButton(i == n - 1 ? Lang.t("probe.finish") : Lang.t("probe.next"), (d, w) -> { p.next(); showProbe(); })
                .setNeutralButton(Lang.t("probe.skip"), (d, w) -> { p.skipCurrent(); showProbe(); })
                .setNegativeButton(Lang.t("probe.stop"), (d, w) -> { p.stop(); showProbe(); }));
    }

    private void probeResult(final CarProbe p) {
        final ProbeLog.Result r = p.result();
        TextView t = new TextView(this);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(12);
        t.setTextColor(Colors.TEXT);
        t.setTextIsSelectable(true);
        t.setPadding(dp(24), dp(16), dp(24), dp(16));
        t.setText(r.report + "\n" + Lang.t("probe.saved", r.savedTo));
        ScrollView sv = new ScrollView(this);
        sv.addView(t);
        AlertDialog.Builder b = dialog().setTitle(Lang.t("probe.result")).setView(sv)
                .setPositiveButton(Lang.t("common.close"), (d, w) -> p.close()).setOnCancelListener(d -> p.close());
        final String side = r.driverSide;
        if (r.offersSide(Cars.driverRight(this))) {
            b.setNeutralButton(Lang.t("probe.side", side), (d, w) -> { Cars.settings(this).setDriverSide(side); toast(Lang.t("probe.side.done", side)); p.close(); });
        }
        probeDialog = show(b);
    }

    // ---- debug: drive the fake car from the screen ----------------------------------------------

    private void fakePanel() {
        final FakeCarBackend f = Cars.fake(this);
        if (f == null) return;
        final String[] items = {"Power on", "Power off", "Gear P (stopped)", "Gear D at 40 km/h", "Driver door open",
                "Driver door closed", "Camping mode on", "Camping mode off", "Seat moved by driver",
                "Unlock with fob K1", "Unlock with fob K2", "Phone connects (Sam's phone)", "Wheel heat supported", "Reset fake car"};
        show(dialog().setTitle("Fake car").setItems(items, (d, w) -> {
            switch (w) {
                case 0: f.setPower(CarState.Power.ON); break;
                case 1: f.setPower(CarState.Power.OFF); break;
                case 2: f.setGear(CarState.Gear.P, 0); break;
                case 3: f.setGear(CarState.Gear.D, 40); break;
                case 4: f.setDoor(true); break;
                case 5: f.setDoor(false); break;
                case 6: f.setMode(SpecialMode.CAMPING, true); break;
                case 7: f.setMode(SpecialMode.CAMPING, false); break;
                case 8: f.externalSetting(Setting.SEAT_POSITION, "{\"horizontal\": 75, \"backrest\": 45}"); break;
                case 9: f.unlock("fob", "K1"); break;
                case 10: f.unlock("fob", "K2"); break;
                case 11: f.bluetooth(true, "Sam's phone", "AA:BB:CC:00:11:22"); break;
                case 12: f.support(Setting.WHEEL_HEAT, true); break;
                default: f.reset();
            }
            nav.reload();   // the screen the panel was opened on, drawn again
        }));
    }
}
