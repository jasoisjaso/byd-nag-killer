package au.jaso.naglab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.SystemClock;
import android.text.Layout;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.fail;

/**
 * Draws the app's real screens on a computer and checks the layout, so a screen that only goes
 * wrong with certain numbers (a 46.5 km trip, a drive of over an hour) is caught without the car.
 * Run with test/screens.sh; the pictures land in build/screens/.
 *
 * The screen is the car's: 1920 x 1080 at 240 dpi, less the car's own bars (84 px on top, 90 px
 * at the bottom, measured off a screenshot from the car), which leaves 1280 x 604 dp.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1280dp-h604dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreensTest {
    private final List<String> problems = new ArrayList<>();

    private static Context app() {
        return RuntimeEnvironment.getApplication();
    }

    @Before
    public void clean() throws Exception {
        // the one-time daily-report question (test builds) would pop up over every scene
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(DailyReport.KEY_ASKED, true).commit();
        batteryTest(null);
        NagService.live = null;
        NagService.tripNow = null;
        TripsScreen.auCar = false;   // an EU car unless a scene says otherwise: no region thread
        NagService.plugged = false;
        NagService.chargeKw = Float.NaN;
        NagService.chargeRestMin = -1;
        NagService.chargeDone = false;
        NagService.running = true;
        NagService.connected = true;
        NagService.tripsVersion++;
        NagService.outsideTemp = Float.NaN;
        NagService.fixCount = 0;
        NagService.dmsMode = DmsMode.ALL;
        // prices set, so the petrol line shows at its full length
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(BatteryScreen.KEY_PRICE, 31).putInt(BatteryScreen.KEY_PRICE_DC, 65)
                .putInt(BatteryScreen.KEY_PETROL, 250).putInt(BatteryScreen.KEY_L100, 120)
                .remove(NagService.KEY_HAS_REAR).remove(NagService.KEY_HAS_WHEEL).remove(NagService.KEY_SEAT_REAR_LEFT)
                .remove(NagService.KEY_SEAT_REAR_RIGHT).remove(NagService.KEY_WHEEL_HEAT)
                .remove(NagService.KEY_SUNSHADE).remove(NagService.KEY_SUNSHADE_BELOW).remove(Updater.KEY_PRERELEASE)
                .remove(Share.KEY_ON).remove(Share.KEY_SENT).remove(Share.KEY_REPLY).remove(Share.KEY_DUE)
                .remove(Share.KEY_DUE_FOR).remove(Share.KEY_FORGET).remove(BatteryScreen.KEY_PACK)
                .remove(Drivers.KEY_COUNT).remove(Drivers.KEY_CURRENT).remove(Drivers.KEY_BUTTON).remove(DmsMode.KEY)
                .remove(LaneMode.KEY).remove(LaneMode.ALERT_KEY)
                .remove(FbtYear.KEY_ON).remove(FbtYear.KEY_STATE).remove(FbtYear.KEY_TARGET)
                .remove(TripsScreen.KEY_SUM_TAB).remove(TripsScreen.KEY_RESET_START).remove(TripsScreen.KEY_RESET_CHARGE).remove(TripsScreen.KEY_RESET_LIFE)
                .remove(NagService.KEY_ROUTES)
                .remove(Drivers.KEY_NAME + 1).remove(Drivers.KEY_NAME + 2)
                .remove(Drivers.KEY_COLOUR + 1).remove(Drivers.KEY_COLOUR + 2)
                // the helper counts as running: the screen must not go looking for the car's adb
                .putLong(HelperPing.KEY_PING, Math.max(1, SystemClock.elapsedRealtime()))
                .putLong(HelperPing.KEY_BOOT, HelperPing.bootId())
                .commit();
    }

    // ---- A few days of trips of the usual sort (school run, shops, one longer drive), ending today.

    private static long at(int daysAgo, int h, int m) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, h);
        c.set(Calendar.MINUTE, m);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis() - daysAgo * 86_400_000L;
    }

    private static Trips.Trip trip(int daysAgo, int h, int m, int min, float km, float kwh,
                                   int soc0, int soc1, float odo0) {
        Trips.Trip t = new Trips.Trip();
        t.start = at(daysAgo, h, m);
        t.end = t.start + min * 60_000L;
        t.min = min;
        t.km = km;
        t.kwh = kwh;
        t.socStart = soc0;
        t.socEnd = soc1;
        t.odoStart = odo0;
        t.odoEnd = odo0 + km;
        return t;
    }

    private static List<Trips.Trip> history() {
        List<Trips.Trip> l = new ArrayList<>();
        l.add(trip(2, 14, 10, 26, 9.7f, 2.3f, 33, 32, 12009.8f));
        l.add(trip(2, 14, 36, 23, 7.6f, 1.8f, 32, 30, 12019.5f));
        l.add(trip(2, 17, 50, 37, 12.7f, 2.3f, 30, 27, 12027.1f));
        l.add(trip(1, 9, 5, 12, 6.4f, 0.7f, 27, 26, 12039.8f));
        l.add(trip(1, 9, 26, 8, 2.9f, 0.6f, 26, 25, 12046.2f));
        l.add(trip(1, 9, 39, 8, 5.1f, 1.2f, 25, 24, 12049.1f));
        l.add(trip(1, 12, 20, 12, 6.8f, 1.0f, 24, 54, 12054.2f));
        l.add(trip(1, 16, 15, 8, 3.1f, 0.6f, 54, 54, 12061.0f));
        l.add(trip(1, 17, 5, 5, 4.3f, 1.0f, 54, 52, 12064.2f));
        l.add(trip(0, 8, 20, 14, 6.9f, 0.9f, 57, 55, 12068.6f));
        l.add(trip(0, 8, 38, 23, 12.2f, 2.3f, 55, 52, 12075.4f));
        l.add(trip(0, 9, 2, 22, 9.7f, 1.5f, 52, 50, 12087.7f));
        l.add(trip(0, 9, 43, 8, 4.8f, 1.1f, 50, 49, 12097.3f));
        return l;
    }

    private static void store(List<Trips.Trip> trips) throws Exception {
        try (PrintWriter w = new PrintWriter(new File(app().getFilesDir(), NagService.TRIPS_FILE), "UTF-8")) {
            for (Trips.Trip t : trips) w.println(t.line());
        }
        NagService.tripsVersion++;   // the screens' cached trip list (realRangeKm) reloads
    }

    private static Trips.Reading car(boolean driving, float km, int min, float kwh, int soc, int range,
                                     float odo, float life) {
        Trips.Reading r = new Trips.Reading();
        r.wall = System.currentTimeMillis();
        r.km = km;
        r.min = min;
        r.kwh = kwh;
        r.soc = soc;
        r.range = range;
        r.bat = soc * 0.81f;   // the car's battery kWh (general 133): about 81 kWh at 100% on the owner's car
        r.odo = odo;
        r.life = life;
        r.life100 = Float.isNaN(life) ? Float.NaN : 16.9f;   // the car's own average (owner's car)
        r.gear = driving ? 4 : Trips.GEAR_P;
        r.speed = driving ? 72 : 0;
        return r;
    }

    /** On the road: the trip in progress, as the car's counters give it. */
    private static void driving(float km, int min, float kwh, int soc0, int soc, int range) {
        Trips.Trip t = new Trips.Trip();
        t.start = System.currentTimeMillis() - min * 60_000L;
        t.end = System.currentTimeMillis();
        t.km = km;
        t.min = min;
        t.kwh = kwh;
        t.socStart = soc0;
        t.socEnd = soc;
        NagService.tripNow = t;
        NagService.live = car(true, km, min, kwh, soc, range, 12114.8f + km, 2241.2f + kwh);
    }

    // ---- Scenes

    /** Parked after a short trip (4.8 km). This always looked fine and has to stay that way. */
    @Test
    public void tripsParkedShortTrip() throws Exception {
        store(history());
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        check("trips-parked-4.8km", MainActivity.TAB_TRIPS);
    }

    /** Parked after 46.5 km at 17.8 kWh/100km: on the car this read "46.517.8". */
    @Test
    public void tripsParkedAfter46km() throws Exception {
        tripsParkedAfter46kmScene();
        check("trips-parked-46.5km", MainActivity.TAB_TRIPS);
    }

    private static void tripsParkedAfter46kmScene() throws Exception {
        List<Trips.Trip> l = history();
        l.add(trip(0, 15, 30, 29, 12.7f, 2.1f, 49, 45, 12102.1f));
        l.add(trip(0, 17, 12, 59, 46.5f, 8.28f, 45, 34, 12114.8f));
        store(l);
        NagService.live = car(false, 0, 0, 0, 34, 170, 12163f, 2249f);
    }

    /** Driving, 10.8 km in: on the car this read "10.822.2". */
    @Test
    public void tripsDriving10km() throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        check("trips-driving-10.8km", MainActivity.TAB_TRIPS);
    }

    /** Driving, 32.2 km in: on the car this read "32.218.6". */
    @Test
    public void tripsDriving32km() throws Exception {
        store(history());
        driving(32.2f, 38, 6.0f, 45, 37, 199);
        check("trips-driving-32.2km", MainActivity.TAB_TRIPS);
    }

    /** A drive of over an hour: the time turns into 1:35. */
    @Test
    public void tripsDrivingOverAnHour() throws Exception {
        store(history());
        driving(88.4f, 95, 15.9f, 96, 76, 318);
        check("trips-driving-1h35", MainActivity.TAB_TRIPS);
    }

    /** A long run: three-figure km, a thirsty stretch, hours on the clock. */
    @Test
    public void tripsDrivingLong() throws Exception {
        store(history());
        driving(412f, 618, 101.2f, 100, 4, 12);
        List<TextView> shown = check("trips-driving-412km", MainActivity.TAB_TRIPS);
        // the five figures on the summary card keep clear of each other
        TextView kwh = null;
        for (TextView t : shown) if (t.getText().toString().equals("101.2")) kwh = t;
        if (kwh == null) {
            fail("trips-driving-412km: no kWh figure on the summary card");
        } else {
            LinearLayout cells = (LinearLayout) kwh.getParent().getParent();
            float gap = 10 * app().getResources().getDisplayMetrics().density;
            for (int i = 0; i < cells.getChildCount(); i++) {
                TextView v = (TextView) ((LinearLayout) cells.getChildAt(i)).getChildAt(0);
                float spare = cells.getChildAt(i).getWidth() - v.getPaint().measureText(v.getText().toString());
                if (spare < gap) fail("trips-driving-412km: \"" + v.getText() + "\" has " + spare + " px to the next figure");
            }
        }
    }

    /** #81: the car has just started and the last drive's counters are still up. The big figures
     *  say it's the last trip, not this one, and Since start is 0. */
    @Test
    public void tripsOldCountersAtCarStart() throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        NagService.tripNow.unseen = true;
        NagService.live.gear = Trips.GEAR_P;
        NagService.live.speed = 0;
        List<TextView> shown = check("trips-old-counters", MainActivity.TAB_TRIPS);
        if (exactly(shown, "This trip")) fail("trips-old-counters: the last drive is shown as this trip");
        if (!exactly(shown, "10.8") || !exactly(shown, "0.0")) fail("trips-old-counters: last trip 10.8 km and Since start 0.0 expected");
    }

    /** A 61 minute drive that an earlier build stored as two trips (cut at the hour, the second
     *  with the whole drive's km): it shows as one trip, 47.6 km in 1:01, not as 94.1 km. */
    @Test
    public void tripsParkedAfterADriveCutAtTheHour() throws Exception {
        List<Trips.Trip> l = history();
        l.add(trip(0, 17, 12, 59, 46.5f, 8.3f, 45, 34, 12114.9f));
        Trips.Trip second = trip(0, 18, 12, 1, 47.6f, 8.4f, 34, 34, 12114.9f);
        second.end = second.start + 2 * 60_000L;
        l.add(second);
        store(l);
        NagService.live = car(false, 0, 0, 0, 34, 168, 12162.5f, 2249f);
        List<TextView> shown = check("trips-parked-1h01", MainActivity.TAB_TRIPS);
        if (!shows(shown, "47.6") || !shows(shown, "1:01") || !shows(shown, "1 h 01 min") || shows(shown, "94.1")) {
            fail("the drive cut at the hour is not shown as one trip of 47.6 km in 1:01");
        }
    }

    /** Nothing recorded and the car not answering yet. */
    @Test
    public void tripsEmpty() throws Exception {
        check("trips-empty", MainActivity.TAB_TRIPS);
    }

    /** The screen turned upright, parked after the 46.5 km trip. */
    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightAfter46km() throws Exception {
        tripsParkedAfter46kmScene();
        check("trips-upright-46.5km", MainActivity.TAB_TRIPS);
    }

    /** Upright and driving for over an hour. */
    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightOverAnHour() throws Exception {
        store(history());
        driving(88.4f, 95, 15.9f, 96, 76, 318);
        check("trips-upright-1h35", MainActivity.TAB_TRIPS);
    }

    // ---- FBT year log (PR #97 rework): Australian cars only, off by default

    /** On, with the 1 April odometer typed in (4,500): 12,163 now = 7,663 km this FBT year. */
    private static void fbtScene(int target) {
        tripsParkedAfter46kmScene0();
        TripsScreen.auCar = true;
        FbtYear.State st = new FbtYear.State();
        long now = System.currentTimeMillis();
        FbtYear.look(st, now, 12163f, java.util.TimeZone.getDefault());
        FbtYear.typed(st, 4500f, now, java.util.TimeZone.getDefault());
        android.content.SharedPreferences.Editor e = app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(FbtYear.KEY_ON, true).putString(FbtYear.KEY_STATE, st.save()).putInt(TripsScreen.KEY_SUM_TAB, TripsScreen.FBT);
        if (target > 0) e.putInt(FbtYear.KEY_TARGET, target);
        e.commit();
    }

    private static void tripsParkedAfter46kmScene0() {
        try {
            tripsParkedAfter46kmScene();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    /** A European car: no switch, the card keeps its three tabs. */
    @Test
    public void tripsFbtEuropeanCar() throws Exception {
        tripsParkedAfter46kmScene();
        List<TextView> shown = check("trips-fbt-eu", MainActivity.TAB_TRIPS);
        if (shows(shown, "FBT year log") || shows(shown, "FBT year")) fail("trips-fbt-eu: the FBT year shows on a European car");
    }

    /** An Australian car, not switched on: the switch is there and off, the card has its three tabs. */
    @Test
    public void tripsFbtOff() throws Exception {
        tripsParkedAfter46kmScene();
        TripsScreen.auCar = true;
        List<TextView> shown = check("trips-fbt-off", MainActivity.TAB_TRIPS);
        must("trips-fbt-off", shown, "FBT year log", "Km since 1 April, for tax time.", "Record trips");
        if (exactly(shown, "FBT year") || shows(shown, "Tax time")) fail("trips-fbt-off: the tab shows before it's switched on");
        if (at(shown, "Record trips")[1] <= at(shown, "FBT year log")[1]) fail("trips-fbt-off: Record trips isn't under the FBT switch");
    }

    @Test
    public void tripsFbtLog() throws Exception {
        fbtScene(0);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        List<TextView> shown = look(a, "trips-fbt-log");
        must("trips-fbt-log", shown, "FBT year", "Tax time", "7,663", "12,163", "odometer", "days left", "Since 1 Apr · odometer 4,500");
        int s = at(shown, "Since start")[0], c = at(shown, "Since charge")[0], f = at(shown, "FBT year")[0];
        if (!(s < c && c < f)) fail("trips-fbt-log: FBT year isn't the fourth tab");
        if (resetButton(a) != null) fail("trips-fbt-log: nothing on the FBT year resets");
        if (shows(shown, "km left")) fail("trips-fbt-log: no estimate set, so no km left");
    }

    @Test
    public void tripsFbtEstimate() throws Exception {
        fbtScene(15_000);
        List<TextView> shown = check("trips-fbt-estimate", MainActivity.TAB_TRIPS);
        must("trips-fbt-estimate", shown, "7,663", "km left", "km a month", "days left", "Tax time");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsFbtUpright() throws Exception {
        fbtScene(15_000);
        List<TextView> shown = check("trips-fbt-upright", MainActivity.TAB_TRIPS);
        must("trips-fbt-upright", shown, "FBT year", "7,663", "km left", "km a month", "Tax time", "FBT year log");
    }

    /** Switched on today, after 1 April: counts from today and asks for the 1 April reading. */
    @Test
    public void tripsFbtSwitchedOnToday() throws Exception {
        tripsParkedAfter46kmScene();
        TripsScreen.auCar = true;
        FbtYear.State st = new FbtYear.State();
        FbtYear.look(st, System.currentTimeMillis(), 12163f, java.util.TimeZone.getDefault());
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(FbtYear.KEY_ON, true)
                .putString(FbtYear.KEY_STATE, st.save()).putInt(TripsScreen.KEY_SUM_TAB, TripsScreen.FBT).commit();
        List<TextView> shown = check("trips-fbt-today", MainActivity.TAB_TRIPS);
        if (st.source == FbtYear.INSTALL) must("trips-fbt-today", shown, "when you switched it on", "Add your 1 April reading in Tax time");
    }

    private TripsScreen tripsOf(MainActivity a) throws Exception {
        java.lang.reflect.Field f = MainActivity.class.getDeclaredField("trips");
        f.setAccessible(true);
        return (TripsScreen) f.get(a);
    }

    @Test
    public void tripsFbtTaxSheet() throws Exception {
        fbtScene(15_000);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        FbtYear.State st = FbtYear.State.load(app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .getString(FbtYear.KEY_STATE, null));
        FbtYear.Closed last = new FbtYear.Closed();
        last.year = FbtYear.yearStart(System.currentTimeMillis(), java.util.TimeZone.getDefault()) - 300 * FbtYear.DAY;
        last.year = FbtYear.yearStart(last.year, java.util.TimeZone.getDefault());
        last.fromAt = last.year;
        last.fromOdo = 100f;
        last.toOdo = 4490f;
        last.toAt = st.year - 3_600_000L;
        st.closed.add(last);
        FbtYear.View v = FbtYear.view(st, System.currentTimeMillis(), 12163f, 15_000, java.util.TimeZone.getDefault());
        java.util.List<String> ips = new java.util.ArrayList<>();
        ips.add("192.168.50.235");
        tripsOf(a).showTax(st, v, "fbt-2026-27", null, null, ips);
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> box = drawDialog("trips-fbt-tax");
        must("trips-fbt-tax", box, "Odometer on 1 Apr: 4,500 km (you entered it)", "Odometer now: 12,163 km", "Driven: 7,663 km",
                "4,390 km", "not an official record", "1 April reading", "Yearly km", "Done");
    }

    @Test
    public void tripsFbtAprilSheet() throws Exception {
        fbtScene(0);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        tripsOf(a).askApril();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> box = drawDialog("trips-fbt-april");
        must("trips-fbt-april", box, "Your odometer on 1 April", "4,500 km", "+100", "−1,000", "Count from today", "Save");
    }

    @Test
    public void tripsFbtTargetSheet() throws Exception {
        fbtScene(0);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        tripsOf(a).askTarget();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> box = drawDialog("trips-fbt-target");
        must("trips-fbt-target", box, "Yearly km estimate", "15,000 km", "No estimate", "Save");
    }

    // ---- #81 Since start | Since charge | Long term

    private static void sumTab(int tab) {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(TripsScreen.KEY_SUM_TAB, tab).commit();
    }

    /** Since charge after the 46.5 km trip: since the overnight 52% -> 57%, off the odometer like
     *  the Battery page: 12,163 now - 12,068.6 at the first drive after it = 94.4 km. */
    @Test
    public void tripsSinceCharge() throws Exception {
        tripsParkedAfter46kmScene();
        sumTab(TripSums.CHARGE);
        List<TextView> shown = check("trips-since-charge", MainActivity.TAB_TRIPS);
        if (!shows(shown, "94.4") || !shows(shown, "52% → 57%")) fail("trips-since-charge: 94.4 km since 52% → 57% isn't shown");
        // pama84: kWh on all three. Today's six trips: 0.9 + 2.3 + 1.5 + 1.1 + 2.1 + 8.28
        if (!exactly(shown, "16.2")) fail("trips-since-charge: the 16.2 kWh used since the charge isn't shown");
    }

    /** Long term (pama84, #81): a trip meter over the recorded trips, with Reset. The 15 trips
     *  of the 46.5 km scene: 151.4 km, 4 h 54 min, 27.68 kWh, 18.3 kWh/100km. Not the odometer. */
    private void longTermShown(String name) throws Exception {
        tripsParkedAfter46kmScene();
        sumTab(TripSums.LIFE);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        List<TextView> shown = look(a, name);
        if (!exactly(shown, "151") || !exactly(shown, "4:54") || !exactly(shown, "27.7") || !exactly(shown, "18.3")) {
            fail(name + ": 151 km, 4:54, 27.7 kWh, 18.3 kWh/100km of the recorded trips aren't all shown");
        }
        if (shows(shown, "12,163")) fail(name + ": Long term is the trips, not the odometer");
        if (resetButton(a) == null) fail(name + ": Long term resets by hand, so it has Reset");
        if (exactly(shown, "Reset")) fail(name + ": Reset is an icon now (pama84), not the word");
        // pama84's order: Since start, Long term, Since charge
        int s = at(shown, "Since start")[0], l = at(shown, "Long term")[0], c = at(shown, "Since charge")[0];
        if (!(s < l && l < c)) fail(name + ": tabs not in the order Since start, Long term, Since charge");
        // Record trips sits under the card (pama84: smaller, at the bottom)
        if (at(shown, "Record trips")[1] <= at(shown, "4:54")[1]) fail(name + ": Record trips isn't under the summaries");
    }

    /** The Reset icon on the Trips card: found by its words (what a screen reader says), shown,
     *  and big enough for a finger in a car. Null if it isn't there. */
    private static View resetButton(MainActivity a) {
        ArrayList<View> found = new ArrayList<>();
        a.getWindow().getDecorView().findViewsWithText(found, "Reset", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        float dp = app().getResources().getDisplayMetrics().density;
        for (View v : found) {
            if (v.isShown() && v.isClickable() && v.getWidth() >= 44 * dp && v.getHeight() >= 44 * dp) return v;
        }
        return null;
    }

    /** pama84 (#81, 24 Dec): Reset has to work while driving, e.g. a passenger resetting Long
     *  term mid-drive. It stays on screen and still asks first. */
    private void resetWhileDriving(String name) throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        sumTab(TripSums.LIFE);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        look(a, name);
        View reset = resetButton(a);
        if (reset == null) fail(name + ": no Reset while driving");
        reset.performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> box = draw(name + "-sheet");
        if (!shows(box, "Cancel") || !exactly(box, "Reset")) fail(name + ": Reset while driving doesn't ask first");
        if (app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).contains(TripsScreen.KEY_RESET_LIFE)) {
            fail(name + ": Long term was reset before the sheet's Reset was tapped");
        }
    }

    @Test
    public void tripsResetWhileDriving() throws Exception {
        resetWhileDriving("trips-reset-driving");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightResetWhileDriving() throws Exception {
        resetWhileDriving("trips-upright-reset-driving");
    }

    @Test
    public void tripsLongTerm() throws Exception {
        longTermShown("trips-long-term");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightLongTerm() throws Exception {
        longTermShown("trips-upright-long-term");
    }

    /** pama84: Since start is 0 at every car start. The car's just been started after the
     *  46.5 km trip: the big figures still show that trip, the card 0. */
    private void carJustStarted(String name) throws Exception {
        tripsParkedAfter46kmScene();
        Trips.Trip t = new Trips.Trip();
        t.start = System.currentTimeMillis() - 30_000L;
        t.end = System.currentTimeMillis();
        t.km = 0;
        t.min = 0;
        t.kwh = 0;
        t.socStart = t.socEnd = 34;
        t.odoStart = t.odoEnd = 12163f;
        NagService.tripNow = t;
        List<TextView> shown = check(name, MainActivity.TAB_TRIPS);
        if (!exactly(shown, "46.5")) fail(name + ": the big figures should still show the last trip");
        if (!exactly(shown, "0.0") || !exactly(shown, "0")) fail(name + ": Since start isn't 0 km 0 min at the car start");
    }

    @Test
    public void tripsSinceStartAtCarStart() throws Exception {
        carJustStarted("trips-since-start-car-start");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightSinceStartAtCarStart() throws Exception {
        carJustStarted("trips-upright-since-start-car-start");
    }

    /** pama84 (IMG_4576): Record trips hid while driving and the card under it jumped up. The
     *  same trip stopped at the lights (P) and moving off: the summaries, and upright the week
     *  card under them, stay where they were. */
    private void nothingJumps(String name) throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        NagService.live.gear = Trips.GEAR_P;
        NagService.live.speed = 0;
        List<TextView> stopped = check(name + "-stopped", MainActivity.TAB_TRIPS);
        int[] sumStopped = at(stopped, "Since start"), weekStopped = at(stopped, "Week");
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        List<TextView> moving = check(name + "-moving", MainActivity.TAB_TRIPS);
        int[] sumMoving = at(moving, "Since start"), weekMoving = at(moving, "Week");
        if (sumStopped[1] != sumMoving[1]) fail(name + ": the summaries move " + (sumStopped[1] - sumMoving[1]) + " px when the car moves off");
        if (weekStopped[1] != weekMoving[1]) fail(name + ": the week card moves " + (weekStopped[1] - weekMoving[1]) + " px when the car moves off");
    }

    /** pama84 (#81, IMG_4574, 22 Dec 22:05): Since start counted on while driving and the week
     *  line beside it stayed put until the tab was opened again. The page left open, the drive
     *  goes from 10.8 km (2.4 kWh) to 20.8 km (4.4 kWh): the week's 92.2 km and 17.3 kWh of
     *  history plus the drive = 113 km at 21.7 / 113 = 19.2 kWh/100km. */
    private void weekLineKeepsUp(String name) throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        if (!exactly(look(a, name + "-10.8km"), "103 km  ·  19.1 kWh/100km")) fail(name + ": week line at 10.8 km isn't 103 km at 19.1");
        driving(20.8f, 18, 4.4f, 45, 40, 220);
        ShadowLooper.idleMainLooper(2500, TimeUnit.MILLISECONDS);   // two refreshes
        List<TextView> shown = look(a, name + "-20.8km");
        if (!exactly(shown, "113 km  ·  19.2 kWh/100km")) fail(name + ": the week line didn't follow the drive to 113 km at 19.2");
        if (!exactly(shown, "20.8")) fail(name + ": the big figures didn't follow the drive to 20.8 km");
    }

    /** pama84 (#81, IMG_4576): Record trips small, at the very bottom with its map under it, shown while driving too.
     *  It's a setting, so while moving a tap doesn't change it (it stays On). */
    private void recordTripsAlwaysThere(String name, boolean atBottom) throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        List<TextView> shown = look(a, name);
        if (!exactly(shown, "Record trips") || !exactly(shown, "On")) fail(name + ": Record trips (On) isn't shown while driving");
        TextView rec = null, map = null;
        for (TextView t : shown) {
            if (t.getText().toString().equals("Record trips")) rec = t;
            if (t.getText().toString().equals("Map my trips")) map = t;
        }
        View row = (View) rec.getParent().getParent();
        if (at(shown, "Map my trips")[1] <= at(shown, "Record trips")[1]) fail(name + ": Map my trips isn't under Record trips");
        if (atBottom) {
            View last = (View) map.getParent().getParent();
            int[] xy = new int[2];
            last.getLocationInWindow(xy);
            int bottom = xy[1] + last.getHeight(), screen = a.getWindow().getDecorView().getHeight();
            int room = Math.round(32 * app().getResources().getDisplayMetrics().density);
            if (screen - bottom > room) fail(name + ": Map my trips ends " + (screen - bottom) + " px above the bottom of the screen");
        }
        row.performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        if (!exactly(look(a, name + "-tapped"), "On") || !NagService.tripsOn(app())) fail(name + ": a tap while driving turned Record trips off");
    }

    /** Map my trips: off until asked for, and switching it on asks first. Not now leaves it off. */
    private void mapAsksFirst(String name) throws Exception {
        store(history());
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        List<TextView> shown = look(a, name);
        if (!exactly(shown, "Off")) fail(name + ": Map my trips isn't off to begin with");
        if (shows(shown, "\u203A")) fail(name + ": a trip without a route has an arrow");
        tapRow(shown, "Map my trips");
        List<TextView> ask = drawDialog(name + "-ask");
        if (!exactly(look(a, name + "-asked"), "Off")) fail(name + ": Map my trips went on before the yes");
        for (TextView t : ask) if (t.getText().toString().equals("Not now")) t.performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        if (app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getBoolean(NagService.KEY_ROUTES, false)) {
            fail(name + ": Not now switched Map my trips on");
        }
    }

    private static void tapRow(List<TextView> shown, String label) {
        for (TextView t : shown) if (t.getText().toString().equals(label)) ((View) t.getParent().getParent()).performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
    }

    @Test
    public void tripsMapAsksFirst() throws Exception {
        mapAsksFirst("trips-map");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightMapAsksFirst() throws Exception {
        mapAsksFirst("trips-upright-map");
    }

    /** A trip with a route has an arrow. Tapping it makes the left side that trip: its
     *  figures, its map where the summaries sit, the row marked (#96, option C, owner 27 Dec).
     *  Full map opens the trip's own page; X goes back to the last trip. Driving too (#103,
     *  pama84 28 Dec: "it should also be possible to open the map while driving"). No
     *  internet here (the proxy leads nowhere): the route alone, and the page says so. */
    private void tripOpensItsMap(String name) throws Exception {
        List<Trips.Trip> l = history();
        store(l);
        Trips.Trip last = l.get(l.size() - 1);
        File dir = NagService.routesDir(app());
        dir.mkdirs();
        for (int i = 0; i <= 8; i++) {
            Routes.append(dir, new Routes.Point(last.start + i * 60_000L, -27.47 + i * 0.004, 153.02 + i * 0.002));
        }
        String host = System.getProperty("https.proxyHost"), port = System.getProperty("https.proxyPort");
        System.setProperty("https.proxyHost", "127.0.0.1");
        System.setProperty("https.proxyPort", "9");
        try {
            driving(10.8f, 9, 2.4f, 45, 42, 230);
            MainActivity a = openTab(MainActivity.TAB_TRIPS);
            tapArrow(a, name + "-moving");
            ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
            List<TextView> moving = look(a, name + "-moving-tapped");
            if (!exactly(moving, RouteMap.CREDIT)) fail(name + ": an earlier trip's map didn't open while driving");
            if (!shows(moving, "TRIP  ·  ")) fail(name + ": while driving the big figures don't say they're the picked trip");
            if (opened() != null) fail(name + ": tapping a trip while driving opened a page instead of showing it here");
            View fullMoving = described(a.getWindow().getDecorView(), "Full map");
            if (fullMoving == null) fail(name + ": no Full map button while driving");
            fullMoving.performClick();
            if (opened() == null) fail(name + ": Full map didn't open while driving");
            described(a.getWindow().getDecorView(), "Back to the last trip").performClick();
            ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
            if (shows(look(a, name + "-moving-closed"), RouteMap.CREDIT)) fail(name + ": X didn't close the map while driving");

            NagService.tripNow = null;
            NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
            a = openTab(MainActivity.TAB_TRIPS);
            tapArrow(a, name + "-list");
            ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
            List<TextView> shown = look(a, name + "-picked");
            if (!exactly(shown, RouteMap.CREDIT)) fail(name + ": the picked trip has no map (or OpenStreetMap isn't credited)");
            if (!shows(shown, "TRIP  ·  ")) fail(name + ": the big figures don't say they're the picked trip");
            if (exactly(shown, "Since start")) fail(name + ": the summaries are still there under the map");
            if (exactly(shown, "Record trips") || exactly(shown, "Map my trips")) fail(name + ": the switches still take the map's room");
            if (find(a.getWindow().getDecorView(), TripStrip.class) != null) fail(name + ": an energy strip on a drive saved without its power");
            if (opened() != null) fail(name + ": tapping a trip opened a page instead of showing it here");

            View root = a.getWindow().getDecorView();
            View full = described(root, "Full map");
            if (full == null) fail(name + ": no Full map button");
            full.performClick();
            android.content.Intent map = opened();
            if (map == null) fail(name + ": Full map didn't open the trip's page");
            RouteActivity ra = Robolectric.buildActivity(RouteActivity.class, map).setup().get();
            View decor = ra.getWindow().getDecorView();
            for (int i = 0; i < 50 && !offline(decor); i++) {
                decor.draw(new Canvas(Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888)));
                Thread.sleep(100);
                ShadowLooper.idleMainLooper();
            }
            List<TextView> page = look(ra, name + "-page");
            if (!exactly(page, RouteMap.CREDIT)) fail(name + ": OpenStreetMap isn't credited on the page");
            if (!offline(decor)) fail(name + ": the page doesn't say there's no internet");
            ra.finish();

            View x = described(root, "Back to the last trip");
            if (x == null) fail(name + ": no way back to the last trip");
            x.performClick();
            ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
            List<TextView> back = look(a, name + "-closed");
            if (shows(back, RouteMap.CREDIT)) fail(name + ": the map stayed after X");
            if (!exactly(back, "Since start")) fail(name + ": the summaries didn't come back after X");
            if (!exactly(back, "Record trips") || !exactly(back, "Map my trips")) fail(name + ": the switches didn't come back after X");
            if (!shows(back, "LAST TRIP")) fail(name + ": the big figures aren't the last trip again");
        } finally {
            property("https.proxyHost", host);
            property("https.proxyPort", port);
        }
    }

    private static Object field(Object o, String name) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static void tab(MainActivity a, int which) throws Exception {
        java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod("showTab", int.class);
        m.setAccessible(true);
        m.invoke(a, which);
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
    }

    /** Coming back to Trips shows the list that's there (#116, pama84: Trips was slow to open,
     *  Charging wasn't), and anything it shows that changed meanwhile is still picked up. */
    @Test
    public void tripsListIsKept() throws Exception {
        List<Trips.Trip> l = history();
        store(l);
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        ViewGroup list = (ViewGroup) field(field(a, "trips"), "list");
        View first = list.getChildAt(0);
        int rows = list.getChildCount();
        for (int i = 0; i < 3; i++) {
            tab(a, MainActivity.TAB_BATTERY);
            tab(a, MainActivity.TAB_TRIPS);
        }
        if (list.getChildAt(0) != first) fail("trips-kept: the list was built again for nothing");

        // the price on the Charging tab: the petrol line follows
        String was = ((TextView) field(field(a, "trips"), "saving")).getText().toString();
        tab(a, MainActivity.TAB_BATTERY);
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(BatteryScreen.KEY_PRICE, 60).commit();
        tab(a, MainActivity.TAB_TRIPS);
        if (((TextView) field(field(a, "trips"), "saving")).getText().toString().equals(was)) fail("trips-kept: a new price isn't in the petrol line");

        // a drive finished while another tab was open
        tab(a, MainActivity.TAB_BATTERY);
        l.add(trip(0, 10, 30, 9, 5.5f, 1.0f, 49, 48, 12102.1f));
        store(l);
        tab(a, MainActivity.TAB_TRIPS);
        if (list.getChildCount() != rows + 1) fail("trips-kept: the drive that just finished isn't in the list");

        // a second driver: their badge
        first = list.getChildAt(0);
        tab(a, MainActivity.TAB_BATTERY);
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(Drivers.KEY_COUNT, 2).commit();
        tab(a, MainActivity.TAB_TRIPS);
        if (list.getChildAt(0) == first) fail("trips-kept: the rows don't know about the second driver");
        look(a, "trips-kept");
    }

    /** What slowing put back on the drive below, kWh. */
    private static float REGEN;

    /** A winding drive over the trip's time, a point every 2 s, with its speed and power. */
    private static List<Routes.Point> powered(Trips.Trip t) throws Exception {
        File dir = NagService.routesDir(app());
        dir.mkdirs();
        double lat = -27.50, lon = 153.09, way = -1.2;
        for (long w = t.start; w <= t.end; w += 2000) {
            int i = (int) ((w - t.start) / 2000);
            way += Math.sin(i / 17.0) * 0.12 + (i % 60 == 0 ? 0.5 : 0);
            lat += Math.cos(way) * 0.00016;
            lon += Math.sin(way) * 0.00018;
            float kw = i % 60 < 42 ? 9 + 14 * (float) Math.abs(Math.sin(i / 9.0)) : -16;
            Routes.append(dir, new Routes.Point(w, lat, lon, i % 60 < 42 ? 58 : 34, kw));
        }
        List<Routes.Point> l = Routes.between(dir, t.start, t.end);
        REGEN = Routes.regenKwh(l);
        return l;
    }

    private static <T extends View> T find(View v, Class<T> what) {
        if (what.isInstance(v)) return what.cast(v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            T f = find(((ViewGroup) v).getChildAt(i), what);
            if (f != null) return f;
        }
        return null;
    }

    /** The drive's map and its power in one card: at rest the energy back, touched the moment
     *  under the finger. Two fingers 20 dp apart zoom it (#103, pama84). */
    private void mapWithPower(String name) throws Exception {
        List<Trips.Trip> l = history();
        store(l);
        powered(l.get(l.size() - 1));
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        tapArrow(a, name + "-list");
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> rest = look(a, name + "-rest");
        must(name, rest, "kWh back from slowing", "Full map", RouteMap.CREDIT);
        View root = a.getWindow().getDecorView();
        TripStrip strip = find(root, TripStrip.class);
        touch(strip, MotionEvent.ACTION_DOWN, strip.getWidth() * 0.4f, strip.getHeight() / 2f);
        List<TextView> on = look(a, name + "-touched");
        if (!shows(on, "km/h") || shows(on, "back from slowing")) fail(name + ": the strip doesn't read out the moment under the finger");

        RouteMap map = find(root, RouteMap.class);
        java.lang.reflect.Field z = RouteMap.class.getDeclaredField("zoom");
        z.setAccessible(true);
        double was = z.getDouble(map);
        float cx = map.getWidth() / 2f, cy = map.getHeight() / 2f, d = app().getResources().getDisplayMetrics().density;
        MotionEvent.PointerProperties[] pp = {new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()};
        pp[1].id = 1;
        for (int i = 0; i <= 5; i++) {
            float half = (20 + i * 4) * d;   // 40 dp apart to 80 dp: one zoom step
            MotionEvent.PointerCoords[] pc = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()};
            pc[0].x = cx - half;
            pc[1].x = cx + half;
            pc[0].y = pc[1].y = cy;
            MotionEvent e = MotionEvent.obtain(0, i * 16, i == 0 ? MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                    : MotionEvent.ACTION_MOVE, 2, pp, pc, 0, 0, 1, 1, 0, 0, 0, 0);
            map.onTouchEvent(e);
            e.recycle();
        }
        if (Math.abs(z.getDouble(map) - was - 1) > 0.02) fail(name + ": a pinch from 40 to 80 dp zoomed by " + (z.getDouble(map) - was) + ", not 1");
        look(a, name + "-zoomed");
    }

    @Test
    public void tripsMapWithPower() throws Exception {
        mapWithPower("trips-power");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightMapWithPower() throws Exception {
        mapWithPower("trips-upright-power");
    }

    /** The picked trip in every language: the label over the figures, Full map and the credit fit. */
    private void pickedEveryLanguage(String scene) throws Exception {
        Context c = app();
        try {
            for (String lang : new String[]{"de", "fr", "es", "it", "pl", "ms", "th"}) {
                Lang.pick(c, lang);
                Lang.apply(c);
                List<Trips.Trip> l = history();
                store(l);
                Trips.Trip last = l.get(l.size() - 1);
                powered(last);
                NagService.tripNow = null;
                NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
                MainActivity a = openTab(MainActivity.TAB_TRIPS);
                tapArrow(a, scene + "-list-" + lang);
                ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
                List<TextView> shown = look(a, scene + "-" + lang);
                must(scene + "-" + lang, shown, Words.t("route_full_map"), RouteMap.CREDIT, Words.f("trip_regen_back", Trips.one(REGEN)));
                TripStrip strip = find(a.getWindow().getDecorView(), TripStrip.class);
                touch(strip, MotionEvent.ACTION_DOWN, strip.getWidth() * 0.62f, strip.getHeight() / 2f);
                must(scene + "-touched-" + lang, look(a, scene + "-touched-" + lang), "kW");
            }
        } finally {
            Lang.pick(c, null);
            Lang.apply(c);
        }
    }

    @Test
    public void tripsPickedEveryLanguage() throws Exception {
        pickedEveryLanguage("trips-picked");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsPickedEveryLanguageUpright() throws Exception {
        pickedEveryLanguage("trips-picked-upright");
    }

    private static void property(String key, String was) {
        if (was == null) System.clearProperty(key);
        else System.setProperty(key, was);
    }

    private static boolean offline(View decor) {
        List<TextView> shown = new ArrayList<>();
        collect(decor, shown);
        return exactly(shown, "No internet, so only your route is shown");
    }

    private void tapArrow(MainActivity a, String name) throws Exception {
        TextView arrow = null;
        for (TextView t : look(a, name)) if (t.getText().toString().equals("\u203A")) arrow = t;
        if (arrow == null) fail(name + ": no arrow on the trip with a route");
        ((View) arrow.getParent()).performClick();
    }

    private static android.content.Intent opened() {
        return org.robolectric.Shadows.shadowOf((android.app.Application) app()).getNextStartedActivity();
    }

    @Test
    public void tripsTripOpensItsMap() throws Exception {
        tripOpensItsMap("trips-route");
    }

    /** An Australian car has the FBT year row too: the picked trip's map takes the
     *  place of all three switches. */
    @Test
    public void tripsAuTripOpensItsMap() throws Exception {
        TripsScreen.auCar = true;
        tripOpensItsMap("trips-au-route");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightTripOpensItsMap() throws Exception {
        tripOpensItsMap("trips-upright-route");
    }

    /** #103 (pama84): the drive in progress has a map too. Tapped while driving, its map opens in
     *  the same place as a finished trip's, follows the car (a finger stops that for 10 s) and grows as the drive
     *  goes on; the big figures stay this drive's. Full map follows too. When the drive is over
     *  the map stays, as a finished trip's, and can be moved again. */
    private void liveDriveMap(String name) throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        long t0 = NagService.tripNow.start;
        File dir = NagService.routesDir(app());
        dir.mkdirs();
        for (int i = 0; i <= 8; i++) Routes.append(dir, new Routes.Point(t0 + i * 60_000L, -27.47 + i * 0.002, 153.02 + i * 0.001));
        String host = System.getProperty("https.proxyHost"), port = System.getProperty("https.proxyPort");
        System.setProperty("https.proxyHost", "127.0.0.1");
        System.setProperty("https.proxyPort", "9");
        try {
            MainActivity a = openTab(MainActivity.TAB_TRIPS);
            TextView arrow = null;
            List<TextView> list = look(a, name + "-list");
            for (TextView t : list) if (t.getText().toString().equals("\u203A")) { arrow = t; break; }   // the newest row = this drive
            if (arrow == null) fail(name + ": the drive in progress has no arrow");
            ((View) arrow.getParent()).performClick();
            ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
            List<TextView> shown = look(a, name);
            if (!exactly(shown, RouteMap.CREDIT)) fail(name + ": this drive's map didn't open while driving");
            if (!shows(shown, "THIS TRIP")) fail(name + ": the big figures aren't this drive's any more");
            if (!exactly(shown, "10.8")) fail(name + ": the big figures don't show this drive's 10.8 km");
            if (!exactly(shown, "Full map")) fail(name + ": no Full map while driving");
            View root = a.getWindow().getDecorView();
            RouteMap map = find(root, RouteMap.class);
            java.lang.reflect.Field follow = RouteMap.class.getDeclaredField("follow");
            follow.setAccessible(true);
            if (!follow.getBoolean(map)) fail(name + ": this drive's map doesn't follow the car");
            if (find(root, TripStrip.class) != null) fail(name + ": a power strip under a drive still going");
            // #103 (pama84, 28 Dec): pinch did nothing on the drive's map. It zooms now, stops
            // following while the finger is on it, and follows again 10 s after, at that zoom.
            java.lang.reflect.Field z = RouteMap.class.getDeclaredField("zoom");
            z.setAccessible(true);
            double was = z.getDouble(map);
            float mx = map.getWidth() / 2f, my = map.getHeight() / 2f, d = app().getResources().getDisplayMetrics().density;
            MotionEvent.PointerProperties[] pp = {new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()};
            pp[1].id = 1;
            for (int i = 0; i <= 5; i++) {
                float half = (20 + i * 4) * d;   // 40 dp apart to 80 dp: one zoom step
                MotionEvent.PointerCoords[] pc = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()};
                pc[0].x = mx - half;
                pc[1].x = mx + half;
                pc[0].y = pc[1].y = my;
                MotionEvent e = MotionEvent.obtain(0, i * 16, i == 0 ? MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                        : MotionEvent.ACTION_MOVE, 2, pp, pc, 0, 0, 1, 1, 0, 0, 0, 0);
                map.onTouchEvent(e);
                e.recycle();
            }
            double zoomed = z.getDouble(map);
            if (Math.abs(zoomed - was - 1) > 0.02) fail(name + ": a pinch on the drive's map zoomed by " + (zoomed - was) + ", not 1");
            if (follow.getBoolean(map)) fail(name + ": the drive's map still follows with a finger on it");
            look(a, name + "-pinched");
            ShadowLooper.idleMainLooper(MapRules.Follow.BACK_MS - 2000, TimeUnit.MILLISECONDS);
            if (follow.getBoolean(map)) fail(name + ": the drive's map went back to following too soon");
            ShadowLooper.idleMainLooper(2500, TimeUnit.MILLISECONDS);
            if (!follow.getBoolean(map)) fail(name + ": the drive's map didn't follow the car again after the finger");
            if (Math.abs(z.getDouble(map) - zoomed) > 0.001) fail(name + ": following again lost the zoom the finger left");
            int had = map.route().size();
            for (int i = 9; i <= 10; i++) Routes.append(dir, new Routes.Point(System.currentTimeMillis() - (10 - i) * 1000L, -27.47 + i * 0.002, 153.02 + i * 0.001));
            for (int i = 0; i < 30 && map.route().size() == had; i++) {
                ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS);
                Thread.sleep(50);
                ShadowLooper.idleMainLooper();
            }
            if (map.route().size() <= had) fail(name + ": the map didn't grow with the drive (" + had + " points)");
            look(a, name + "-grown");

            described(root, "Full map").performClick();
            android.content.Intent page = opened();
            if (page == null) fail(name + ": Full map didn't open while driving");
            RouteActivity ra = Robolectric.buildActivity(RouteActivity.class, page).setup().get();
            RouteMap big = find(ra.getWindow().getDecorView(), RouteMap.class);
            if (!follow.getBoolean(big)) fail(name + ": the drive's Full map doesn't follow the car");
            if (big.route().size() != map.route().size()) fail(name + ": the Full map has " + big.route().size() + " points, the card " + map.route().size());
            look(ra, name + "-page");
            ra.finish();

            // parked, the drive over: the map stays as a finished trip's
            Trips.Trip over = NagService.tripNow;
            over.end = System.currentTimeMillis();
            List<Trips.Trip> l = history();
            l.add(over);
            store(l);
            NagService.tripNow = null;
            NagService.live = car(false, 0, 0, 0, 42, 230, 12125.6f, 2243.6f);
            ShadowLooper.idleMainLooper(2500, TimeUnit.MILLISECONDS);
            List<TextView> done = look(a, name + "-over");
            RouteMap after = find(root, RouteMap.class);
            if (after == null || !exactly(done, RouteMap.CREDIT)) fail(name + ": the map went when the drive ended");
            else if (follow.getBoolean(after)) fail(name + ": the finished drive's map still follows (and can't be moved)");
            if (!shows(done, "TRIP  ·  ")) fail(name + ": after the drive the figures don't say which trip they are");
        } finally {
            property("https.proxyHost", host);
            property("https.proxyPort", port);
        }
    }

    @Test
    public void tripsLiveDriveMap() throws Exception {
        liveDriveMap("trips-live-map");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightLiveDriveMap() throws Exception {
        liveDriveMap("trips-upright-live-map");
    }

    /** #104 (pama84): "36% → 11% = 25%" on each trip and in the card of the last trip. */
    private void percentUsed(String name) throws Exception {
        tripsParkedAfter46kmScene();
        List<TextView> shown = check(name, MainActivity.TAB_TRIPS);
        if (!shows(shown, "45% → 34%\u00A0=\u00A011%")) fail(name + ": the last trip's card doesn't say 45% → 34% = 11%");
        if (!shows(shown, "45%\u00A0→\u00A034%\u00A0=\u00A011%")) fail(name + ": the trip's row doesn't say 45% → 34% = 11%");
        if (!shows(shown, "8.3 kWh used")) fail(name + ": the last trip's kWh isn't in its card");
        oneLine(name, shown, "\u00A0=\u00A0");
    }

    /** Rows of drives under an hour keep time and battery on one line: a third line costs the list a row. */
    private static void oneLine(String name, List<TextView> shown, String part) {
        for (TextView t : shown) {
            String x = t.getText().toString();
            if (x.contains(part) && !x.contains("\n") && t.getLayout() != null && t.getLayout().getLineCount() > 1) {
                fail(name + ": \"" + x + "\" takes " + t.getLayout().getLineCount() + " lines");
            }
        }
    }

    @Test
    public void tripsPercentUsed() throws Exception {
        percentUsed("trips-used");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightPercentUsed() throws Exception {
        percentUsed("trips-upright-used");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanTripsPercentUsed() throws Exception {
        tripsParkedAfter46kmScene();
        List<TextView> shown = check("de-trips-used", MainActivity.TAB_TRIPS);
        if (!shows(shown, "34%\u00A0=\u00A011%")) fail("de-trips-used: no 34% = 11% in the row");
        oneLine("de-trips-used", shown, "\u00A0=\u00A0");
    }

    @Test
    public void tripsRecordAtTheBottomWhileDriving() throws Exception {
        recordTripsAlwaysThere("trips-record-driving", true);
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightRecordWhileDriving() throws Exception {
        recordTripsAlwaysThere("trips-upright-record-driving", false);
    }

    /** pama84 (#81, IMG_4574, 22 Dec 22:05): "both Since Start and the view on the far right show
     *  the mileage, but the value on the right does not update". That's the drive's own row at the
     *  top of the trip list (its km at the far right). Page left open, the drive goes from 10.8 km
     *  to 20.8 km: the row says 20.8 km, like Since start beside it. */
    private void tripRowKeepsUp(String name) throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        if (!exactly(look(a, name + "-10.8km"), "10.8 km")) fail(name + ": the drive's row doesn't show 10.8 km");
        driving(20.8f, 18, 4.4f, 45, 40, 220);
        ShadowLooper.idleMainLooper(2500, TimeUnit.MILLISECONDS);   // two refreshes
        List<TextView> shown = look(a, name + "-20.8km");
        if (!exactly(shown, "20.8 km")) fail(name + ": the drive's row in the list stayed at 10.8 km while Since start went on to 20.8");
        if (exactly(shown, "10.8 km")) fail(name + ": the old 10.8 km is still on screen");
    }

    @Test
    public void tripsTripRowKeepsUpWhileDriving() throws Exception {
        tripRowKeepsUp("trips-row-live");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightTripRowKeepsUpWhileDriving() throws Exception {
        tripRowKeepsUp("trips-upright-row-live");
    }

    @Test
    public void tripsWeekLineKeepsUpWhileDriving() throws Exception {
        weekLineKeepsUp("trips-week-live");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightWeekLineKeepsUpWhileDriving() throws Exception {
        weekLineKeepsUp("trips-upright-week-live");
    }

    @Test
    public void tripsNothingJumpsWhenDriving() throws Exception {
        nothingJumps("trips-jump");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void tripsUprightNothingJumpsWhenDriving() throws Exception {
        nothingJumps("trips-upright-jump");
    }

    /** pama84's language (Ab Start / Ab Laden / Langzeit), the longest words of the lot. */
    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanTripsSinceCharge() throws Exception {
        tripsParkedAfter46kmScene();
        sumTab(TripSums.CHARGE);
        check("de-trips-since-charge", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchTripsSinceStart() throws Exception {
        tripsParkedAfter46kmScene();
        check("fr-trips-since-start", MainActivity.TAB_TRIPS);
    }

    // ---- Health and Charging tabs

    /** The battery test file as the service would have left it, and the cached copy dropped. */
    private static void batteryTest(String line) throws Exception {
        File f = new File(app().getFilesDir(), NagService.TEST_FILE);
        if (line == null) f.delete();
        else try (PrintWriter w = new PrintWriter(f, "UTF-8")) {
            w.println(line);
        }
        java.lang.reflect.Field c = NagService.class.getDeclaredField("testRun");
        c.setAccessible(true);
        c.set(null, null);
    }

    /** Parked, a few days after the owner's real test (15 Nov 2026: 8% to 100%, 6.8 to 82.4 kWh). */
    private static void testedScene() throws Exception {
        long low = at(4, 20, 5), end = at(3, 7, 37);
        batteryTest(Trips.TestRun.DONE + "\t" + low + "\t" + low + "\t" + end + "\t8\t100\t6.8\t5560.0\t82.4\t82.6\t\t5560.0");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putFloat("test_kwh_" + end, 81.4f).commit();
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
    }

    @Test
    public void healthTested() throws Exception {
        testedScene();
        List<TextView> shown = check("health-tested", MainActivity.TAB_HEALTH);
        if (!exactly(shown, "100") || !shows(shown, "Healthy") || !shows(shown, "Tested")) {
            fail("health-tested: the figure, the verdict or the test date isn't on the screen");
        }
    }

    /** #88: one decimal, on the page and in the result box. 82.2 of 82.56 kWh is 99.6%. */
    @Test
    public void healthTestedDecimal() throws Exception {
        testedScene();
        long low = at(4, 20, 5), end = at(3, 7, 37);
        batteryTest(Trips.TestRun.DONE + "\t" + low + "\t" + low + "\t" + end + "\t8\t100\t6.8\t5560.0\t82.4\t82.2\t\t5560.0");
        List<TextView> shown = check("health-tested-decimal", MainActivity.TAB_HEALTH);
        if (!exactly(shown, "99.6")) fail("health-tested-decimal: the figure isn't 99.6");
        List<TextView> box = sheet("health-result-sheet", MainActivity.TAB_HEALTH, "testDialog");
        if (!shows(box, "99.6% of new")) fail("health-result-sheet: the box doesn't say 99.6% of new");
    }

    @Test
    public void healthNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        List<TextView> shown = check("health-no-test", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Not tested yet") || !shows(shown, "It's at 76% now")) fail("health-no-test: no steps");
    }

    @Test
    public void chargingParked() throws Exception {
        store(history());
        testedScene();
        List<TextView> shown = check("charging-parked", MainActivity.TAB_BATTERY);
        // The car keeps no record of when a charge ran: the row says it is the time parked (#39).
        if (!shows(shown, "Parked 5:10 pm – 8:20 am")) fail("charging-parked: the charge time isn't marked as parked");
    }

    /** history(), but yesterday's 12:20 drive ends at 23%, so the afternoon parked 12:32 - 4:15
     *  pm is a second charge (23% -> 54%): one to mark Free, the morning's left to sort. */
    private static List<Trips.Trip> freeHistory() {
        List<Trips.Trip> l = history();
        l.set(6, trip(1, 12, 20, 12, 6.8f, 1.0f, 24, 23, 12054.2f));
        return l;
    }

    /** #94: prices set, the older charge (yesterday) marked Free, the newest (this morning) not
     *  sorted yet, so it carries the one-tap buttons. */
    private static void freeScene(int period) throws Exception {
        store(freeHistory());
        testedScene();
        List<Trips.Charge> ch = Trips.charges(freeHistory(), null);
        if (ch.size() < 2) fail("free scene: the history has " + ch.size() + " charges, the scene needs two");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(BatteryScreen.KEY_PRICE, 31).putInt(BatteryScreen.KEY_PRICE_DC, 65)
                .putInt(BatteryScreen.KEY_PERIOD, period)
                .putInt(BatteryScreen.KEY_KIND + ch.get(ch.size() - 2).from, ChargeSums.FREE).commit();
    }

    private void freeShown(String name, List<TextView> shown) {
        must(name, shown, Words.t("batt_how_paid"), "AC 31c", Words.t("batt_other"));
        if (!exactly(shown, Words.t("batt_free"))) fail(name + ": no Free on the free charge's row or the buttons");
        if (!exactly(shown, Words.t("batt_free_cost"))) fail(name + ": the free charge's cost doesn't say free");
        if (!shows(shown, "saved about")) fail(name + ": the split doesn't say what free saved");
    }

    @Test
    public void chargingFree() throws Exception {
        freeScene(Trips.WEEK);
        freeShown("charging-free", check("charging-free", MainActivity.TAB_BATTERY));
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void chargingFreeUpright() throws Exception {
        freeScene(Trips.WEEK);
        freeShown("charging-free-upright", check("charging-free-upright", MainActivity.TAB_BATTERY));
    }

    @Test
    public void chargingFreeYear() throws Exception {
        freeScene(Trips.YEAR);
        List<TextView> shown = check("charging-free-year", MainActivity.TAB_BATTERY);
        if (!shows(shown, "Year")) fail("charging-free-year: no Year on the switch");
    }

    /** One tap on Free: saved, the buttons go, the row says Free. */
    @Test
    public void chargingFreeTap() throws Exception {
        freeScene(Trips.WEEK);
        MainActivity a = openTab(MainActivity.TAB_BATTERY);
        View chip = null;
        List<TextView> before = new ArrayList<>();
        collect(a.getWindow().getDecorView(), before);
        for (TextView t : before) {
            if (t.getText().toString().endsWith(" Free") && t.isClickable()) chip = t;
        }
        if (chip == null) fail("charging-free-tap: no Free button");
        chip.performClick();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        List<TextView> shown = look(a, "charging-free-tap");
        if (shows(shown, "How did you pay for this one?")) fail("charging-free-tap: the buttons are still there");
        List<Trips.Charge> ch = Trips.charges(freeHistory(), null);
        if (BatteryScreen.kind(app(), ch.get(ch.size() - 1)) != ChargeSums.FREE) fail("charging-free-tap: not saved as Free");
    }

    /** The charge's box with Free picked: the amount line asks for the grid part. */
    @Test
    public void chargeSheetFree() throws Exception {
        freeScene(Trips.WEEK);
        MainActivity a = openTab(MainActivity.TAB_BATTERY);
        java.lang.reflect.Field f = MainActivity.class.getDeclaredField("battery");
        f.setAccessible(true);
        List<Trips.Charge> ch = Trips.charges(freeHistory(), null);
        ((BatteryScreen) f.get(a)).kindDialog(ch.get(ch.size() - 2));
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> box = drawDialog("charge-sheet-free");
        must("charge-sheet-free", box, "AC charger", "DC fast charger", "Free",
                "Some of it from the grid? What that part cost you, in dollars", "Free: your own solar");
    }

    /** Every language, both ways up: the card with the split and the one-tap buttons fits. */
    @Test
    public void chargingFreeEveryLanguage() throws Exception {
        freeEveryLanguage("charging-free");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void chargingFreeEveryLanguageUpright() throws Exception {
        freeEveryLanguage("charging-free-upright");
    }

    private void freeEveryLanguage(String scene) throws Exception {
        Context c = app();
        try {
            for (String lang : new String[]{"de", "fr", "es", "it", "pl", "ms", "th"}) {
                Lang.pick(c, lang);
                Lang.apply(c);
                freeScene(Trips.MONTH);
                List<TextView> shown = check(scene + "-" + lang, MainActivity.TAB_BATTERY);
                must(scene + "-" + lang, shown, Words.t("batt_how_paid"), Words.t("batt_other"), Words.t("batt_avg_kwh"));
                MainActivity a = openTab(MainActivity.TAB_BATTERY);
                java.lang.reflect.Field f = MainActivity.class.getDeclaredField("battery");
                f.setAccessible(true);
                List<Trips.Charge> ch = Trips.charges(freeHistory(), null);
                ((BatteryScreen) f.get(a)).kindDialog(ch.get(ch.size() - 2));
                ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
                drawDialog(scene + "-sheet-" + lang);
            }
        } finally {
            Lang.pick(c, null);
            Lang.apply(c);
        }
    }

    /** Why the charge stopped, the car's word. The night's charge (parked 5:10 pm - 8:20 am) was
     *  done with the car off; at the 8:20 start the car said 5, the longest reason in every
     *  language. Any other charge row says nothing. */
    private static void chargeStopScene() throws Exception {
        store(history());
        testedScene();
        Trips.ChargeStops st = new Trips.ChargeStops();
        st.atStart(at(0, 8, 20) + 30_000, 5, new ArrayList<>());
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(Trips.KEY_CHARGE_STOPS, st.save()).commit();
    }

    private void chargeStopShown(String name, int tab, String words) throws Exception {
        List<TextView> shown = check(name, tab);
        if (words.startsWith("batt_")) words = Words.t(words);   // in the scene's language, once it is set
        int n = 0;
        for (TextView v : shown) if (v.getText().toString().startsWith(words.substring(0, 6))) n++;
        if (!shows(shown, words)) fail(name + ": the reason the charge stopped isn't shown (" + words + ")");
        if (n != 1) fail(name + ": a reason on " + n + " rows, only the night's charge has one");
    }

    @Test
    public void chargingStopReason() throws Exception {
        chargeStopScene();
        chargeStopShown("charging-stop-reason", MainActivity.TAB_BATTERY, "Car says: charging system fault");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void chargingStopReasonUpright() throws Exception {
        chargeStopScene();
        chargeStopShown("charging-stop-reason-upright", MainActivity.TAB_BATTERY, "Car says: charging system fault");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanChargingStopReason() throws Exception {
        chargeStopScene();
        chargeStopShown("de-charging-stop-reason", MainActivity.TAB_BATTERY, "batt_stop_5");
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchChargingStopReason() throws Exception {
        chargeStopScene();
        chargeStopShown("fr-charging-stop-reason", MainActivity.TAB_BATTERY, "batt_stop_5");
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishChargingStopReason() throws Exception {
        chargeStopScene();
        chargeStopShown("es-charging-stop-reason", MainActivity.TAB_BATTERY, "batt_stop_5");
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianChargingStopReason() throws Exception {
        chargeStopScene();
        chargeStopShown("it-charging-stop-reason", MainActivity.TAB_BATTERY, "batt_stop_5");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishChargingStopReason() throws Exception {
        chargeStopScene();
        chargeStopShown("pl-charging-stop-reason", MainActivity.TAB_BATTERY, "batt_stop_5");
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void polishChargingStopReasonUpright() throws Exception {
        chargeStopScene();
        chargeStopShown("pl-charging-stop-reason-upright", MainActivity.TAB_BATTERY, "batt_stop_5");
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayChargingStopReason() throws Exception {
        chargeStopScene();
        chargeStopShown("ms-charging-stop-reason", MainActivity.TAB_BATTERY, "batt_stop_5");
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiChargingStopReason() throws Exception {
        chargeStopScene();
        chargeStopShown("th-charging-stop-reason", MainActivity.TAB_BATTERY, "batt_stop_5");
    }

    /** A Shark 6 (discussion #57): a plug-in hybrid with a 29.58 kWh battery, whose car doesn't
     *  give the kWh in it. Its charges are worked out from its own battery on every page (they
     *  came out at the Sealion 7's 82.56: "about 34.7 kWh" for 57% to 99%), and no real range is
     *  made up from a reading the car never gave ("~501 km real" beside 37 km). */
    @Test
    public void sharkCharges() throws Exception {
        Trips.setCar(CarModel.SHARK_6);
        try {
            List<Trips.Trip> l = new ArrayList<>();
            l.add(trip(2, 17, 0, 70, 60.0f, 15.4f, 82, 30, 5000f));
            l.add(trip(1, 8, 0, 50, 43.0f, 11.2f, 100, 57, 5060f));   // charged 30 -> 100 overnight
            l.add(trip(0, 8, 0, 55, 48.9f, 12.5f, 99, 56, 5103f));    // charged 57 -> 99
            for (Trips.Trip t : l) t.batStart = t.batEnd = 131.07f;    // as 0.10.13 stored it: the car's "no data"
            store(l);
            sharkLive();
            for (int tab : new int[]{MainActivity.TAB_BATTERY, MainActivity.TAB_TRIPS}) {
                String name = tab == MainActivity.TAB_BATTERY ? "shark-charging" : "shark-trips";
                List<TextView> shown = check(name, tab);
                if (!shows(shown, "about 12.4 kWh")) fail(name + ": 57% to 99% isn't about 12.4 kWh");
                if (shows(shown, "34.7") || shows(shown, "57.8")) fail(name + ": a charge worked out from the Sealion 7's battery");
                if (shows(shown, "km real")) fail(name + ": a real range without the battery's kWh");
                // the fuel side beside the battery, as pvandenh's car gave it (#57, 18 Dec)
                if (!shows(shown, "Fuel 17% · 231 km in all")) fail(name + ": no fuel line in the menu");
            }
            // A plug-in hybrid keeps about 20% in reserve, so the test can't be reached (Peter,
            // Grugly84, 21 Dec): the page says so instead of the steps and the start button.
            List<TextView> health = check("shark-health", MainActivity.TAB_HEALTH);
            if (!shows(health, "Not on plug-in hybrids")) fail("shark-health: no plug-in hybrid note");
            if (shows(health, "Start test") || shows(health, "Run the battery down to 10%"))
                fail("shark-health: the test is still offered on a plug-in hybrid");
            // No seat memory on a Shark: the Start-up page doesn't offer to move the seat.
            List<TextView> start = check("shark-startup", MainActivity.TAB_START);
            if (shows(start, "Move the driver's seat")) fail("shark-startup: seat memory offered on a car without it");
            // Drive mode per driver on the Shark (Peter tested Normal/Eco/Sport, #57, 16 Dec): the row is back.
            twoDrivers();
            List<TextView> feel = sheet("shark-driving-feel-sheet", MainActivity.TAB_NAGS, "drivingFeelSheet");
            if (!shows(feel, "Drive mode")) fail("shark-driving-feel-sheet: no drive mode row on a Shark");
            if (!shows(feel, "Regen") || !shows(feel, "Brake feel")) fail("shark-driving-feel-sheet: rows missing");
        } finally {
            Trips.setCar(CarModel.SEALION_7);
        }
    }

    /** Parked Shark 6 as its car reports gave it: 55%, 37 km on battery, 17% fuel, 231 km in all. */
    private static void sharkLive() {
        NagService.live = car(false, 0f, 0, 0f, 55, 37, 5152f, Float.NaN);
        NagService.live.bat = Trips.Reading.bat(131.07f);
        NagService.live.grid = Trips.Reading.grid(98.8f);
        NagService.live.fuelKm = Trips.Reading.fuelKm(137);
        NagService.live.fuelPct = Trips.Reading.fuelPct(17);
        NagService.live.allKm = Trips.Reading.fuelKm(231);
    }

    /** The fuel line has to fit beside the battery in the longest languages, both ways up. */
    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void sharkMenuEs() throws Exception {
        sharkMenu("shark-menu-es");
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void sharkMenuFr() throws Exception {
        sharkMenu("shark-menu-fr");
    }

    @Test
    @Config(qualifiers = "fr-w720dp-h1164dp-port-hdpi")
    public void sharkMenuFrUpright() throws Exception {
        sharkMenu("shark-menu-fr-upright");
    }

    @Test
    @Config(qualifiers = "es-w720dp-h1164dp-port-hdpi")
    public void sharkMenuEsUpright() throws Exception {
        sharkMenu("shark-menu-es-upright");
    }

    /** The once-only daily-report question on a test build, and the switch on its own. */
    @Test
    public void dailyAsk() throws Exception {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(DailyReport.KEY_ASKED, false).commit();
        List<TextView> shown = sheet("daily-ask", MainActivity.TAB_NAGS, "askDaily");
        if (!shows(shown, "Yes, for 7 days") || !shows(shown, "No thanks")) fail("daily-ask: an answer button is missing");
        if (!app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getBoolean(DailyReport.KEY_ASKED, false)) {
            fail("daily-ask: asking didn't mark it asked");
        }
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void dailyAskFr() throws Exception {
        sheet("daily-ask-fr", MainActivity.TAB_NAGS, "askDaily");
    }

    @Test
    @Config(qualifiers = "es-w720dp-h1164dp-port-hdpi")
    public void dailyAskEsUpright() throws Exception {
        sheet("daily-ask-es-upright", MainActivity.TAB_NAGS, "askDaily");
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void dailyAskTh() throws Exception {
        sheet("daily-ask-th", MainActivity.TAB_NAGS, "askDaily");
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void dailyBoxOffPlUpright() throws Exception {
        sheet("daily-box-off-pl-upright", MainActivity.TAB_NAGS, "dailyBox");
    }

    @Test
    public void dailyBoxOff() throws Exception {
        List<TextView> shown = sheet("daily-box-off", MainActivity.TAB_NAGS, "dailyBox");
        if (!shows(shown, "Send up to 4 a day for a week")) fail("daily-box-off: no switch");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void dailyBoxOnDe() throws Exception {
        long now = System.currentTimeMillis();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putLong(DailyReport.KEY_START, now).putLong(DailyReport.KEY_UNTIL, now + 6 * DailyReport.DAY_MS)
                .putString(DailyReport.KEY_CODES, "ABC234,DEF567").commit();
        List<TextView> shown = sheet("daily-box-on-de", MainActivity.TAB_NAGS, "dailyBox");
        if (!shows(shown, "DEF567")) fail("daily-box-on-de: the last code isn't shown");
    }

    private void sharkMenu(String name) throws Exception {
        Trips.setCar(CarModel.SHARK_6);
        try {
            store(new ArrayList<>());
            sharkLive();
            List<TextView> shown = check(name, MainActivity.TAB_NAGS);
            if (!shows(shown, "231")) fail(name + ": no fuel line in the menu");
        } finally {
            Trips.setCar(CarModel.SEALION_7);
        }
    }

    /** Parked, a full charge five days ago: the line under the figures says when and how far. */
    @Test
    public void chargingSinceFull() throws Exception {
        List<Trips.Trip> l = new ArrayList<>();
        l.add(trip(6, 18, 0, 20, 10.2f, 2.0f, 50, 47, 11800.0f));
        l.add(trip(5, 8, 0, 30, 25.0f, 4.0f, 100, 95, 11810.2f));   // charged 47 -> 100 overnight
        l.addAll(history());
        store(l);
        testedScene();
        List<TextView> shown = check("charging-since-full", MainActivity.TAB_BATTERY);
        if (!shows(shown, "Last full charge: 5 days ago")) fail("charging-since-full: no line for the full charge 5 days ago");
    }

    /** Plugged in on the wallbox, car on: time to full and the power going in. */
    @Test
    public void chargingLive() throws Exception {
        List<Trips.Trip> l = history();
        l.get(l.size() - 1).batEnd = 39.7f;   // so the footer says kWh added, its longest form
        store(l);
        testedScene();
        NagService.live = car(false, 0f, 0, 0f, 62, 335, 5642.3f, 1012f);
        NagService.live.bat = 50.2f;
        NagService.plugged = true;
        NagService.chargeKw = 6.8f;
        NagService.chargeRestMin = 277;
        check("charging-live", MainActivity.TAB_BATTERY);
    }

    /** The battery bar while charging: white up to where it started, a gap, green for what was
     *  added; only the tip green when nothing is added yet or the start isn't known; and no green
     *  at all when nothing is going in. */
    @Test
    public void chargingBarColours() {
        int white = MainActivity.TEXT, green = MainActivity.GREEN, empty = MainActivity.RAISED, amber = MainActivity.WARN;
        bar("bar-added", 40, 80, true, false, white, white, green, empty);
        bar("bar-just-plugged-in", 80, 80, true, false, white, white, white, empty);
        bar("bar-start-unknown", -1, 80, true, false, white, white, white, empty);
        bar("bar-paused", -1, 80, false, false, white, white, white, empty);
        bar("bar-full", -1, 100, false, false, white, white, white, white);
        bar("bar-low", -1, 12, false, true, amber, empty, empty, empty);
        for (int from : new int[]{80, -1}) if (at(from, 80, true, false, 0.79f) != green) problems.add("charging from " + from + ": the tip isn't green");
        if (at(3, 4, true, false, 0.02f) != green) problems.add("charging at 4%: no green to see");
        if (at(40, 80, true, false, 0.3975f) == white || at(40, 80, true, false, 0.3975f) == green) problems.add("no gap where the charge started");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    private void bar(String name, int from, int to, boolean charging, boolean low, int... want) {
        float[] x = {0.05f, 0.3f, 0.6f, 0.9f};
        for (int i = 0; i < x.length; i++) {
            int got = at(from, to, charging, low, x[i]);
            if (got != want[i]) problems.add(name + " at " + x[i] + ": " + Integer.toHexString(got) + ", not " + Integer.toHexString(want[i]));
        }
    }

    /** The bar's colour at x (0 to 1), the band of light left out of it. */
    private int at(int from, int to, boolean charging, boolean low, float x) {
        BatteryViews.Bar b = new BatteryViews.Bar(app());
        float dens = app().getResources().getDisplayMetrics().density;
        int w = Math.round(400 * dens), h = Math.round(7 * dens);
        b.layout(0, 0, w, h);
        b.setLow(low);
        b.set(from, to, charging);
        ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS);
        int seen = 0, votes = 0;
        java.util.Map<Integer, Integer> n = new java.util.HashMap<>();
        for (int i = 0; i < 9; i++) {   // the band passes: the plain colour is the one seen most
            Bitmap m = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            b.draw(new android.graphics.Canvas(m));
            int px = m.getPixel(Math.min(w - 1, Math.round(w * x)), h / 2);
            int k = n.merge(px, 1, Integer::sum);
            if (k > votes) {
                votes = k;
                seen = px;
            }
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        }
        return seen;
    }

    /** Plugged in at the wallbox and full, or waiting for its time: nothing goes in, so no green. */
    @Test
    public void chargingPaused() throws Exception {
        store(history());
        testedScene();
        NagService.live = car(false, 0f, 0, 0f, 62, 335, 5642.3f, 1012f);
        NagService.plugged = true;
        NagService.chargeKw = 0f;
        check("charging-paused", MainActivity.TAB_BATTERY);
    }

    /** Nearly empty: the bar goes amber. */
    @Test
    public void chargingLow() throws Exception {
        store(history());
        testedScene();
        NagService.live = car(false, 0f, 0, 0f, 12, 58, 5642.3f, 1012f);
        check("charging-low", MainActivity.TAB_BATTERY);
    }

    /** Just finished charging: the widest the battery percent gets. */
    @Test
    public void chargingFull() throws Exception {
        store(history());
        testedScene();
        NagService.live = car(false, 0f, 0, 0f, 100, 540, 5642.3f, 1012f);
        check("charging-100", MainActivity.TAB_BATTERY);
    }

    // ---- Nags page

    private static void carSays(int dms, int lane, int tone, int cpd, int fctb, int elka, int aeb) {
        NagService.dms = dms;
        NagService.fatigue = dms;
        NagService.attention = dms;
        NagService.lane = lane;
        NagService.tone = tone;
        NagService.slw = tone;
        NagService.cpd = cpd;
        NagService.cpdRaw = cpd == 1 ? 1 : 2;
        NagService.fctb = fctb;
        NagService.elka = elka;
        NagService.aeb = aeb;
    }

    private static void keep(String... nags) {
        android.content.SharedPreferences.Editor e = app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit();
        for (String n : NagService.NAGS) e.putBoolean(NagService.killKey(n), false);
        for (String n : nags) e.putBoolean(NagService.killKey(n), true);
        e.commit();
    }

    /** The usual sight: two nags kept off and off, the rest as the car has them. */
    @Test
    public void nagsAllSet() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        List<TextView> shown = check("nags-all-set", MainActivity.TAB_NAGS);
        if (!shows(shown, "All set") || !shows(shown, "Emergency braking")) fail("nags-all-set: headline or last row missing");
        if (shows(shown, "Switch off now")) fail("nags-all-set: Switch off now shows with nothing back on");
    }

    /** A nag that is kept off has come back on: the one time the orange button shows. */
    @Test
    public void nagsBackOn() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        List<TextView> shown = check("nags-back-on", MainActivity.TAB_NAGS);
        if (!shows(shown, "2 back on") || !shows(shown, "Switch off now") || !shows(shown, "Back on")) {
            fail("nags-back-on: the headline, the button or the row's word is missing");
        }
    }

    /** #55: driver monitoring kept off as distraction only. The car reads 1 / 1 / 0 = done. */
    private void distractionOnlyScene() {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(DmsMode.KEY, DmsMode.DISTRACTION).commit();
        NagService.dmsMode = DmsMode.DISTRACTION;
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.dms = 1;
        NagService.fatigue = 1;
        NagService.attention = 0;
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
    }

    @Test
    public void nagsDistractionOnly() throws Exception {
        distractionOnlyScene();
        List<TextView> shown = check("nags-dms-distraction", MainActivity.TAB_NAGS);
        if (!shows(shown, "All set")) fail("nags-dms-distraction: 1/1/0 should count as done");
        if (!shows(shown, "Off: distraction only")) fail("nags-dms-distraction: the row doesn't say what it switches off");
    }

    /** #83: lane assist kept off as steering only. The car reads 1 (Warning) = done. */
    @Test
    public void nagsLaneSteeringOnly() throws Exception {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(LaneMode.KEY, LaneMode.WARNING).commit();
        NagService.laneMode = LaneMode.WARNING;
        keep(NagService.NAG_LANE, NagService.NAG_CPD);
        carSays(1, 1, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        try {
            List<TextView> shown = check("nags-lane-steering", MainActivity.TAB_NAGS);
            if (!shows(shown, "All set")) fail("nags-lane-steering: Warning should count as done");
            if (!shows(shown, "Off: steering only")) fail("nags-lane-steering: the row doesn't say what it switches off");
        } finally {
            NagService.laneMode = LaneMode.OFF;
        }
    }

    @Test
    public void laneSheet() throws Exception {
        NagService.alarm = 2;
        try {
            List<TextView> shown = sheet("lane-sheet", MainActivity.TAB_NAGS, "laneModeSheet");
            if (!shows(shown, "Completely") || !shows(shown, "Steering only") || !shows(shown, "Alert Mode")) {
                fail("lane-sheet: a choice is missing");
            }
        } finally {
            NagService.alarm = Integer.MIN_VALUE;
        }
    }

    @Test
    public void laneSheetNoAlertRow() throws Exception {
        NagService.alarm = Integer.MIN_VALUE;
        List<TextView> shown = sheet("lane-sheet-no-alert", MainActivity.TAB_NAGS, "laneModeSheet");
        if (shows(shown, "Alert Mode")) fail("lane-sheet-no-alert: a car without the Alert Mode row must not offer it");
    }

    @Test
    public void laneAlertSheet() throws Exception {
        List<TextView> shown = sheet("lane-alert-sheet", MainActivity.TAB_NAGS, "laneAlertSheet");
        if (!shows(shown, "Sound") || !shows(shown, "Vibration") || !shows(shown, "As the car has it")) {
            fail("lane-alert-sheet: a choice is missing");
        }
    }

    @Test
    public void dmsSheet() throws Exception {
        List<TextView> shown = sheet("dms-sheet", MainActivity.TAB_NAGS, "dmsModeSheet");
        if (!shows(shown, "Everything") || !shows(shown, "Distraction only")) fail("dms-sheet: a choice is missing");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishNagsDistractionOnly() throws Exception {
        distractionOnlyScene();
        check("pl-nags-dms-distraction", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void germanNagsDistractionOnlyUpright() throws Exception {
        distractionOnlyScene();
        check("de-upright-nags-dms-distraction", MainActivity.TAB_NAGS);
    }

    /** First run: nothing kept off, the car not answering yet. */
    @Test
    public void nagsNothingKept() throws Exception {
        keep();
        carSays(1, 3, 1, 1, 1, 1, 1);
        check("nags-nothing-kept", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void nagsUpright() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("nags-upright", MainActivity.TAB_NAGS);
    }

    /** The quick button's box: the switch and the seven nags to pick from. */
    @Test
    public void quickSheet() throws Exception {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        List<TextView> shown = sheet("quick-sheet", MainActivity.TAB_NAGS, "quickDialog");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        if (!shows(shown, "Show the quick button") || !shows(shown, "Child detection")) {
            fail("quick-sheet: the switch or the last nag isn't on the screen without scrolling");
        }
    }

    /** Shout me a coffee (About): both QR codes, what each is for, both links and Close, all on
     *  the screen without scrolling, so the owner can scan straight off the car. */
    @Test
    public void tipSheet() throws Exception {
        List<TextView> shown = sheet("tip-sheet", MainActivity.TAB_NAGS, "tip");
        if (!shows(shown, "Shout me a coffee")) fail("tip-sheet: not the usual title");
        for (String w : new String[] {"Card, Apple Pay, Google Pay", "PayPal", MainActivity.TIP_CARD_URL,
                MainActivity.TIP_PAYPAL_URL, "No account or login", "Close"}) {
            if (!shows(shown, w)) fail("tip-sheet: \"" + w + "\" isn't on the screen without scrolling");
        }
    }

    /** #64: "Already shouted? Hide this" takes the menu line away at once and About says thanks;
     *  the box can bring it back. */
    @Test
    public void tipHide() throws Exception {
        tipHideScene();
    }

    private void tipHideScene() throws Exception {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper();
        List<TextView> all = new ArrayList<>();
        collect(a.getWindow().getDecorView(), all);
        TextView line = null;
        for (TextView t : all) if (Words.t("tip_button").contentEquals(t.getText())) line = t;
        if (line == null || line.getVisibility() != View.VISIBLE) fail("tip-hide: no menu line to start with");
        List<TextView> box = sheet("tip-sheet-hide", MainActivity.TAB_NAGS, "tip");
        if (!shows(box, Words.t("tip_hide"))) fail("tip-hide: no Hide button in the box");
        a.setTipHidden(true);
        if (line.getVisibility() != View.GONE) fail("tip-hide: the menu line is still there");
        if (!MainActivity.tipHidden(a)) fail("tip-hide: not kept");
        List<TextView> about = sheet("about-thanked", MainActivity.TAB_NAGS, "about");
        if (!shows(about, Words.t("tip_thanks"))) fail("tip-hide: About doesn't say thanks");
        List<TextView> again = sheet("tip-sheet-unhide", MainActivity.TAB_NAGS, "tip");
        if (!shows(again, Words.t("tip_unhide"))) fail("tip-hide: no way to bring it back");
        a.setTipHidden(false);
        if (line.getVisibility() != View.VISIBLE) fail("tip-hide: the menu line didn't come back");
    }

    /** The same box before the permission is given: says how to set it up. */
    @Test
    public void quickSheetNotSetUp() throws Exception {
        List<TextView> shown = sheet("quick-sheet-not-set-up", MainActivity.TAB_NAGS, "quickDialog");
        if (!shows(shown, "Set up") || !shows(shown, "Child detection")) {
            fail("quick-sheet-not-set-up: Set up or the last nag isn't on the screen without scrolling");
        }
    }

    // ---- Start-up page: seats (PR #11 Auto) and open at start (issue #8)

    private static void autoSeats() {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, Seats.AUTO).putInt(NagService.KEY_SEAT_PASS, Seats.AUTO)
                .putInt(NagService.KEY_SEAT_HEAT_BELOW, 15).putInt(NagService.KEY_SEAT_FAN_ABOVE, 25).commit();
    }

    private static void twoApps() {
        installed("com.spotify.music/com.spotify.music.MainActivity", "Spotify");
        installed("com.mapfactor.navigator/com.mapfactor.navigator.Navigator", "Navigator");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(AutoOpen.KEY_FIRST, "com.spotify.music/com.spotify.music.MainActivity")
                .putString(AutoOpen.KEY_SECOND, "com.mapfactor.navigator/com.mapfactor.navigator.Navigator")
                .putString(AutoOpen.KEY_LAST, "both opened side by side").commit();
    }

    /** An app as the car has it: installed, with its name. (Not installed, its tile shows the
     *  package name, which is what these scenes used to draw and no car does.) */
    private static void installed(String component, String label) {
        android.content.ComponentName cn = android.content.ComponentName.unflattenFromString(component);
        android.content.pm.ActivityInfo ai = new android.content.pm.ActivityInfo();
        ai.packageName = cn.getPackageName();
        ai.name = cn.getClassName();
        ai.nonLocalizedLabel = label;
        ai.applicationInfo = new android.content.pm.ApplicationInfo();
        ai.applicationInfo.packageName = cn.getPackageName();
        ai.applicationInfo.nonLocalizedLabel = label;
        org.robolectric.Shadows.shadowOf(app().getPackageManager()).addOrUpdateActivity(ai);
    }

    /** Both seats on Auto and two apps picked: the fullest the page gets. */
    @Test
    public void startupFull() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        List<TextView> shown = check("startup-full", MainActivity.TAB_START);
        if (!shows(shown, "Heat below 15°C, fan above 25°C")) fail("startup-full: the Auto temperatures aren't shown");
        if (!shows(shown, "It's 21°C outside, in between, so Auto seats stay off.")) fail("startup-full: no line saying what Auto does now");
        if (!shows(shown, "Try it now")) fail("startup-full: no Try it now");
        if (!shows(shown, "Comfort buttons")) fail("startup-full: no Comfort buttons row");
        // the owner's car has no rear seat heat or heated wheel: nothing about them on the page
        if (shows(shown, "Rear seats and steering wheel") || shows(shown, "Rear seat heat") || shows(shown, "Steering wheel heat")) {
            fail("startup-full: shows rear seat or wheel heat on a car that hasn't got them");
        }
    }

    /** A car with rear seat heat and a heated steering wheel: one more row, and its box. */
    @Test
    public void startupWithRearAndWheel() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        List<TextView> shown = check("startup-rear-wheel", MainActivity.TAB_START);
        if (!shows(shown, "Rear seats and steering wheel") || !shows(shown, "Left heat low · Wheel auto")) {
            fail("startup-rear-wheel: the row or what's picked is missing");
        }
    }

    @Test
    public void extrasSheet() throws Exception {
        rearAndWheel();
        List<TextView> shown = sheet("rear-wheel-sheet", MainActivity.TAB_START, "extrasDialog");
        if (!shows(shown, "Rear left") || !shows(shown, "Rear right") || !shows(shown, "Wheel") || !shows(shown, "Heat high")
                || !shows(shown, "Auto switches the heat on") || !shows(shown, "Done")) {
            fail("rear-wheel-sheet: a row or Done is missing");
        }
        if (shows(shown, "Fan low")) fail("rear-wheel-sheet: offers a fan the rear seats don't have");
    }

    /** A car with a heated wheel but no rear seat heat. */
    @Test
    public void extrasSheetWheelOnly() throws Exception {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(NagService.KEY_HAS_WHEEL, true).commit();
        List<TextView> shown = sheet("wheel-only-sheet", MainActivity.TAB_START, "extrasDialog");
        if (shows(shown, "Rear left") || !shows(shown, "Wheel")) fail("wheel-only-sheet: wrong rows");
    }

    private void rearAndWheel() {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(NagService.KEY_HAS_REAR, true).putBoolean(NagService.KEY_HAS_WHEEL, true)
                .putInt(NagService.KEY_SEAT_REAR_LEFT, Seats.HEAT_LOW).putInt(NagService.KEY_WHEEL_HEAT, Seats.WHEEL_AUTO)
                .commit();
    }

    /** Nothing set: seats Off, no app picked. */
    @Test
    public void startupEmpty() throws Exception {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, 0).putInt(NagService.KEY_SEAT_PASS, 0)
                .remove(AutoOpen.KEY_FIRST).remove(AutoOpen.KEY_SECOND).remove(AutoOpen.KEY_LAST).commit();
        List<TextView> shown = check("startup-empty", MainActivity.TAB_START);
        if (!shows(shown, "Pick an app")) fail("startup-empty: no way to pick an app");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void startupUpright() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        check("startup-upright", MainActivity.TAB_START);
    }

    /** The Auto seats box: the temperatures and how strong. */
    @Test
    public void autoSheet() throws Exception {
        autoSeats();
        NagService.outsideTemp = 21f;
        List<TextView> shown = sheet("auto-sheet", MainActivity.TAB_START, "autoDialog");
        if (!shows(shown, "It's 21°C outside, in between, so Auto seats stay off.")) fail("auto-sheet: no line saying what Auto does now");
    }

    /** Comfort buttons box on Start-up: off hides the background slider, on shows it. */
    @Test
    public void comfortSheet() throws Exception {
        List<TextView> shown = sheet("comfort-sheet-off", MainActivity.TAB_START, "comfortDialog");
        if (!shows(shown, "Comfort buttons") || !shows(shown, "Done")) fail("comfort-sheet-off: a row or Done is missing");
        if (shows(shown, "Background")) fail("comfort-sheet-off: background slider shown while off");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(NagService.KEY_COMFORT, true).commit();
        shown = sheet("comfort-sheet-on", MainActivity.TAB_START, "comfortDialog");
        if (!shows(shown, "Background") || !shows(shown, Comfort.SOLID_DEFAULT + "%")) fail("comfort-sheet-on: no background slider");
    }

    /** #49 bike rack or trailer: the box, and the Nags page with it on for this drive (the link
     *  at the end of the Safety heading says so in orange), in the longer languages too. */
    private void rackOn() {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putLong(RackMode.KEY_ON, System.currentTimeMillis()).commit();
    }

    private void rackScenes(String lang) throws Exception {
        String pre = lang.isEmpty() ? "" : lang + "-";
        List<TextView> shown = sheet(pre + "rack-sheet-off", MainActivity.TAB_NAGS, "rackSheet");
        if (!shows(shown, Words.t("rack_switch")) || !shows(shown, Words.t("rack_quiet"))
                || !shows(shown, Words.t("rack_rct")) || !shows(shown, Words.t("btn_done"))) {
            fail(pre + "rack-sheet-off: a row or Done is missing");
        }
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        shown = check(pre + "nags-rack-off", MainActivity.TAB_NAGS);
        if (!shows(shown, Words.t("rack_title")) || !shows(shown, Words.t("rack_card_sub"))) fail(pre + "nags-rack-off: no Tow mode box");
        rackOn();
        shown = check(pre + "nags-rack-on", MainActivity.TAB_NAGS);
        if (!shows(shown, Words.t("rack_on_drive"))) fail(pre + "nags-rack-on: the Tow mode box doesn't say it's on");
        sheet(pre + "rack-sheet-on", MainActivity.TAB_NAGS, "rackSheet");
        // the switch and all three choices are the box: none may sit under the fold
        for (String s : new String[]{"rack-sheet-off", "rack-sheet-on"}) {
            String about = new String(java.nio.file.Files.readAllBytes(new File(System.getProperty("screens.out"), pre + s + ".txt").toPath()), "UTF-8");
            if (about.contains("the middle scrolls")) fail(pre + s + ": " + about.substring(about.indexOf("the middle scrolls")).split("\n")[0]);
        }
    }

    @Test
    public void rack() throws Exception {
        rackScenes("");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void rackUpright() throws Exception {
        rackScenes("upright");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void rackGerman() throws Exception {
        rackScenes("de");
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void rackFrench() throws Exception {
        rackScenes("fr");
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void rackPolishUpright() throws Exception {
        rackScenes("pl");
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void rackMalay() throws Exception {
        rackScenes("ms");
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void rackItalian() throws Exception {
        rackScenes("it");
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void rackSpanish() throws Exception {
        rackScenes("es");
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void rackThai() throws Exception {
        rackScenes("th");
    }

    @Test
    public void seatMemorySheet() throws Exception {
        sheet("seat-memory-sheet", MainActivity.TAB_START, "memoryDialog");
    }

    /** After a tap the line under the buttons says what the car did: each answer the box can
     *  give (the seat still moving, moved read back, didn't move) fits in the box. "Moved" only
     *  ever comes from the positions read back (NagService.MOVE_MOVED), never from sending. */
    private void seatMemorySaid(String name, boolean two) throws Exception {
        List<TextView> shown = open(name, MainActivity.TAB_START, "memoryDialog");
        String note = Words.t(two ? "start_memory_note_two" : "start_memory_note");
        TextView said = null;
        for (TextView v : shown) if (note.contentEquals(v.getText())) said = v;
        if (said == null) fail(name + ": no line under the buttons");
        // as the box names it (MainActivity.seatName)
        String whose = two ? Words.f("main_seat_name", Drivers.name(app(), 1)) : Words.f("start_position_n", 1);
        int[] answers = {NagService.MOVE_SENT, NagService.MOVE_MOVED, NagService.MOVE_STAYED, NagService.MOVE_BUSY};
        String[] tags = {"sent", "moved", "stayed", "busy"};
        for (int i = 0; i < answers.length; i++) {
            String words = StartupScreen.recallSaid(answers[i], two, whose, 1);
            said.setText(words);
            ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
            List<TextView> now = draw(name + "-" + tags[i]);
            if (!shows(now, words)) fail(name + "-" + tags[i] + ": the answer isn't on the screen (" + words + ")");
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
        if (!StartupScreen.recallSaid(NagService.MOVE_SENT, false, whose, 1).equals(Words.f("start_moving_to_position", 1))) {
            fail(name + ": sending says moved");
        }
    }

    @Test
    public void seatMemoryAnswers() throws Exception {
        seatMemorySaid("seat-memory-said", false);
        if (!"Moved to position 1.".equals(StartupScreen.recallSaid(NagService.MOVE_MOVED, false, "Position 1", 1))) {
            fail("seat-memory-said: read back moved doesn't say moved");
        }
    }

    @Test
    public void seatMemoryAnswersTwoDrivers() throws Exception {
        twoDrivers();
        seatMemorySaid("drivers-seat-memory-said", true);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanSeatMemoryAnswers() throws Exception {
        seatMemorySaid("de-seat-memory-said", false);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchSeatMemoryAnswers() throws Exception {
        seatMemorySaid("fr-seat-memory-said", false);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishSeatMemoryAnswers() throws Exception {
        seatMemorySaid("es-seat-memory-said", false);
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishSeatMemoryAnswers() throws Exception {
        twoDrivers();
        seatMemorySaid("pl-drivers-seat-memory-said", true);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malaySeatMemoryAnswers() throws Exception {
        seatMemorySaid("ms-seat-memory-said", false);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiSeatMemoryAnswers() throws Exception {
        seatMemorySaid("th-seat-memory-said", false);
    }

    // ---- Health: the other states

    // ---- Sharing the test result

    /** Shared, and enough owners have: the baseline line shows under the scale. */
    @Test
    public void healthShared() throws Exception {
        testedScene();
        long end = at(3, 7, 37);
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(Share.KEY_SENT, end + ":81.4")
                .putString(Share.KEY_REPLY, "{\"ok\":true,\"shared\":64,\"min_results\":20,\"band\":{\"pack_kwh\":82.56,"
                        + "\"from_km\":0,\"to_km\":20000,\"results\":31,\"enough\":true,\"low\":96.1,\"mid\":98,\"high\":99.6}}")
                .commit();
        List<TextView> shown = check("health-shared", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Most Sealion 7s between 0 and 20,000 km: 96 to 100% (31 cars)") || !shows(shown, "Stop sharing")) {
            fail("health-shared: the baseline line or Stop sharing is missing");
        }
    }

    /** Shared, with the charger figure and a week of driving after the test: both cross-checks
     *  and the report code under the scale. */
    @Test
    public void healthChecked() throws Exception {
        testedScene();
        long end = at(3, 7, 37);
        List<Trips.Trip> l = new ArrayList<>();
        float bat = 82.4f;
        int soc = 100;
        for (int i = 0; i < 9; i++) {
            Trips.Trip t = new Trips.Trip();
            t.start = at(2 - i / 3, 8 + (i % 3) * 4, 10);
            t.end = t.start + 25 * 60_000L;
            t.km = 17f;
            t.min = 25;
            t.kwh = 3.2f;
            t.batStart = bat;
            t.batEnd = bat - 3.4f;
            t.socStart = soc;
            t.socEnd = soc - 4;
            t.odoStart = 5560f + i * 17f;
            t.odoEnd = t.odoStart + 17f;
            bat -= 3.4f;
            soc -= 4;
            l.add(t);
        }
        store(l);
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(Share.KEY_ON, true)
                .putString(Share.KEY_SENT, end + ":81.4:d")
                .putString(Share.KEY_REPLY, "{\"ok\":true,\"shared\":7,\"min_results\":20,\"band\":{\"pack_kwh\":82.56,"
                        + "\"from_km\":0,\"to_km\":20000,\"results\":5,\"enough\":false},\"verify\":\"K7QM4RXT\","
                        + "\"verify_url\":\"https://nag-killer.tbsonline.workers.dev/v/K7QM4RXT\"}")
                .commit();
        List<TextView> shown = check("health-checked", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Driving check agrees: trip counter 94%") || !shows(shown, "Report code K7QM4RXT")) {
            fail("health-checked: the driving check or the report code is missing");
        }
        if (!shows(shown, "Checked two ways")) {
            fail("health-checked: the two-way verdict is missing");
        }
    }

    /** Before it goes: the line that says it is shared, and both ways out. */
    @Test
    public void healthAboutToShare() throws Exception {
        testedScene();
        List<TextView> shown = check("health-about-to-share", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Shared without your name or VIN") || !shows(shown, "Don't share") || !shows(shown, "See what's shared")) {
            fail("health-about-to-share: the notice or one of its links is missing");
        }
        if (app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(Share.KEY_SENT, null) != null) {
            fail("health-about-to-share: it went before the minute was up");
        }
    }

    @Test
    public void healthSharingOff() throws Exception {
        testedScene();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(Share.KEY_ON, false).commit();
        List<TextView> shown = check("health-sharing-off", MainActivity.TAB_HEALTH);
        if (!shows(shown, "This result isn't shared.") || !shows(shown, "Share it")) fail("health-sharing-off: doesn't say so");
    }

    /** The box listing every item that goes. */
    @Test
    public void shareSheet() throws Exception {
        testedScene();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(MainActivity.KEY_TAB, MainActivity.TAB_HEALTH).commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> page = new ArrayList<>();
        collect(a.getWindow().getDecorView(), page);
        for (TextView t : page) if ("See what's shared".contentEquals(t.getText())) t.performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> shown = drawDialog("share-sheet");
        if (!shows(shown, "about 6,000 km") || !shows(shown, "Never your VIN") || !shows(shown, "Don't share")) {
            fail("share-sheet: the odometer as sent, the never line or Don't share is missing");
        }
        if (shows(shown, "5,560")) fail("share-sheet: shows the exact odometer, which isn't what is sent");
    }

    /** D63: on a D50F the seat section comes right after the header, far inside the 98,304
     *  characters the collector keeps (his reports are cut there). */
    @Test
    public void carReportPutsTheD50fSeatSectionNearTheTop() throws Exception {
        String model = android.os.Build.MODEL;
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.class, "MODEL", "D50F_LC");
        try {
            String full = CarReport.make(app())[2];
            int seats = full.indexOf("Seats on this car (D50F");
            if (seats < 0 || seats > full.indexOf("Command numbers:")) {
                fail("car report: the seat section isn't near the top (at " + seats + ")");
            }
        } finally {
            org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.class, "MODEL", model);
        }
    }

    /** 0.10.23: every car report (the daily report is the same text) carries the anonymous car
     *  ID, the same one each time, until About > Car report > Anonymous ID makes a new one. The box
     *  shows the ID and says what it is; its buttons are on the screen. */
    @Test
    public void carReportCarriesTheAnonymousCarId() throws Exception {
        Context c = app();
        String id = carIdIn(CarReport.make(c)[2]);
        if (!CarId.valid(id)) fail("car report: no anonymous car id line (got " + id + ")");
        if (!id.equals(carIdIn(CarReport.make(c)[2]))) fail("car report: the car id changed between two reports");
        if (!id.equals(NagService.carId(c))) fail("car report: not the car's saved id");
        if (id.equals(c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(Share.KEY_ID, null))) {
            fail("car report: the car id is the battery-sharing id");
        }
        // About > Car report has the button
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(MainActivity.KEY_TAB, MainActivity.TAB_NAGS).commit();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        java.lang.reflect.Method run = MainActivity.class.getDeclaredMethod("runReport");
        run.setAccessible(true);
        run.invoke(act);
        for (int i = 0; i < 100 && org.robolectric.shadows.ShadowDialog.getLatestDialog() == null; i++) {
            Thread.sleep(100);
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        }
        List<TextView> report = drawDialog("car-report-car-id");
        if (!shows(report, "Anonymous ID")) fail("car report box: no Anonymous ID button on the screen");
        List<TextView> box = sheet("car-id-sheet", MainActivity.TAB_NAGS, "carIdSheet");
        if (!shows(box, id) || !shows(box, "Make a new ID") || !shows(box, "Cancel")) {
            fail("car-id-sheet: the id or a button isn't on the screen");
        }
        for (TextView t : box) if ("Make a new ID".contentEquals(t.getText())) t.performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        String fresh = carIdIn(CarReport.make(c)[2]);
        if (!CarId.valid(fresh) || fresh.equals(id)) fail("car id: Make a new ID left " + fresh + " (was " + id + ")");
        if (EventLog.tail(c.getFilesDir(), 40).indexOf(id) >= 0) fail("event log: the old id is written in it");
    }

    private static String carIdIn(String report) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^car id +(\\S+)").matcher(report);
        return m.find() ? m.group(1) : null;
    }

    /** 0.10.23: a BYD software update (OTA) is logged once, "BYD software changed: OLD -> NEW",
     *  survives the app being started again with the new one, and the car report shows it near
     *  the top. A start where the car didn't say its version is not a change. */
    @Test
    public void bydSoftwareChangeIsLoggedAndReported() throws Exception {
        Context c = app();
        java.io.File dir = c.getFilesDir();
        new java.io.File(dir, EventLog.FILE).delete();
        NagService.softwareCheck(c, "51.1.4.2604130.1");   // first start with this app: only remembered
        NagService.softwareCheck(c, "51.1.4.2604130.1");
        NagService.softwareCheck(c, "");                   // the car didn't say
        NagService.softwareCheck(c, "51.1.4.2611200.1");   // after the update
        NagService.softwareCheck(c, "51.1.4.2611200.1");   // the next start
        String log = new String(java.nio.file.Files.readAllBytes(new java.io.File(dir, EventLog.FILE).toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        String said = "BYD software changed: 51.1.4.2604130.1 -> 51.1.4.2611200.1";
        int n = log.split(java.util.regex.Pattern.quote(said), -1).length - 1;
        if (n != 1) fail("event log: the change is in it " + n + " times, want once: " + log);
        if (log.contains("BYD software changed: 51.1.4.2604130.1 -> \n") || log.contains("->  ")) fail("event log: a silent car logged as a change");
        String full = CarReport.make(c)[2];
        int at = full.indexOf(said);
        if (at < 0 || at > full.indexOf("Command numbers:")) fail("car report: the software change isn't near the top");
    }

    /** D63: the Sealion 5 test page and its lane assist page, every button on the screen. */
    @Test
    public void sealion5Sheets() throws Exception {
        String model = android.os.Build.MODEL;
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.class, "MODEL", "D50F_LC");
        try {
            List<TextView> main = sheet("d50f-sheet", MainActivity.TAB_NAGS, "d50fSheet");
            if (!shows(main, "Lane mode") || !shows(main, "Put warnings back") || !shows(main, "Read now")) {
                fail("d50f-sheet: a button is missing");
            }
            List<TextView> lane = sheet("d50f-lane-sheet", MainActivity.TAB_NAGS, "d50fLane");
            if (!shows(lane, "Try Off once") || !shows(lane, "Keep: Warning only")) {
                fail("d50f-lane-sheet: a button is missing");
            }
        } finally {
            org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.class, "MODEL", model);
        }
    }

    /** #50: the switch log is in the report's phone section, and doesn't push the app events out. */
    @Test
    public void carReportListsThePhoneLooksInThePhoneSection() throws Exception {
        java.io.File dir = app().getFilesDir();
        long t = System.currentTimeMillis();
        EventLog.add(dir, t, "app started: SYNC");
        for (int i = 0; i < 45; i++) EventLog.add(dir, t, "phone look #1 8s: driver 2's phone 2202 connected n " + i);
        String full = CarReport.make(app())[2];
        int head = full.indexOf("phone follows the driver (#50)"), looks = full.indexOf("phone look #1 8s:");
        int after = full.indexOf("DMS keep off switches off"), events = full.indexOf("App events");
        if (head < 0 || looks < head || looks > after) fail("car report: phone looks aren't in the phone section");
        if (full.indexOf("app started: SYNC", events) < 0) fail("car report: phone looks pushed the events out");
        if (full.indexOf("phone look #", events) >= 0) fail("car report: phone looks are listed twice");
    }

    /**
     * #50: reports carry no names. A phone switch with "Alex's Pixel" paired, run through the
     * app's own log path (logcat + event log), plus an exp20 line already in the event log: no
     * part of the name may be in the car report text or in the log file.
     */
    @Test
    public void phoneNamesNeverReachTheReportOrTheLog() throws Exception {
        android.content.Context c = app();
        java.io.File dir = c.getFilesDir();
        new java.io.File(dir, EventLog.FILE).delete();
        EventLog.add(dir, System.currentTimeMillis(), "phone log #1 0s: Alex's Pix 3303 connected y favourite y");
        final String alex = "AA:BB:CC:00:33:03", mine = "AA:BB:CC:00:22:02";
        final java.util.List<PhonePlan.Phone> before = java.util.Arrays.asList(
                new PhonePlan.Phone(alex, "Alex's Pixel", true, true), new PhonePlan.Phone(mine, "Phone Two", false, false));
        final java.util.List<PhonePlan.Phone> after = java.util.Arrays.asList(
                new PhonePlan.Phone(alex, "Alex's Pixel", true, false), new PhonePlan.Phone(mine, "Phone Two", true, true));
        PhoneFollow.Car car = new PhoneFollow.Car() {
            int looks;

            public String missing() {
                return null;
            }

            public java.util.List<PhonePlan.Phone> phones() {
                return looks++ == 0 ? before : after;
            }

            public boolean onlineKnown() {
                return true;
            }

            public boolean knows(PhonePlan.Phone p) {
                return true;
            }

            public PhoneFollow.Reply setFavorite(PhonePlan.Phone p) {
                return new PhoneFollow.Reply(true, "1");
            }

            public PhoneFollow.Reply connect(PhonePlan.Phone p) {
                return new PhoneFollow.Reply(false, "threw java.lang.IllegalStateException: Alex's Pixel holds the line");
            }

            public PhoneFollow.Reply letGo(PhonePlan.Phone p) {
                return new PhoneFollow.Reply(false, "threw java.lang.SecurityException: Alex's Pixel");
            }

            public PhoneFollow.Reply carPlay(PhonePlan.Phone p) {
                return new PhoneFollow.Reply(false, "0");
            }

            public PhoneFollow.Reply androidAuto(PhonePlan.Phone p) {
                return new PhoneFollow.Reply(false, "0");
            }

            public void disconnect() {
            }
        };
        Drivers.setPhone(c, 2, mine, "Phone Two");
        try {
            PhoneFollow.run(car, mine, null, mine, 2, "driver switch", PhoneFollow.ALWAYS, ms -> { }, line -> NagService.phoneLine(c, line), () -> { });
            String[] report = CarReport.make(c);
            String log = new String(java.nio.file.Files.readAllBytes(new java.io.File(dir, EventLog.FILE).toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            if (!log.contains("phone look #") || !log.contains("other phone 1 3303")) fail("phone log: the switch wasn't logged: " + log);
            if (String.join("\n", report).indexOf("other phone 1 3303") < 0) fail("car report: the phone section lost the looks");
            for (String part : new String[]{"Alex's Pixel", "Alex's", "Alex", "Pixel", "Pix"}) {
                String p = part.toLowerCase(java.util.Locale.ROOT);
                if (log.toLowerCase(java.util.Locale.ROOT).contains(p)) fail("phone log file has \"" + part + "\": " + log);
                for (String r : report) {
                    if (r != null && r.toLowerCase(java.util.Locale.ROOT).contains(p)) fail("car report has \"" + part + "\"");
                }
            }
        } finally {
            Drivers.setPhone(c, 2, null, null);
            new java.io.File(dir, EventLog.FILE).delete();
        }
    }

    /** #50: what the phone service sends back is kept as it came. */
    @Test
    public void phoneCommandsKeepTheCarsRawAnswer() throws Exception {
        PhoneClient pc = new PhoneClient(app());
        PhonePlan.Phone p = new PhonePlan.Phone("AA:BB:CC:00:22:02", "x", false, false);
        java.util.Map<String, Integer> codes = new java.util.HashMap<>();
        for (String u : PhoneClient.USED) codes.put(u, 1);
        org.robolectric.util.ReflectionHelpers.setStaticField(PhoneClient.class, "codes", codes);
        try {
            if (!"no service".equals(pc.setFavorite(p).raw)) fail("phone: no service isn't said");
            phoneAnswers(pc, (reply) -> {
                reply.writeNoException();
                reply.writeInt(0);
            });
            PhoneFollow.Reply r = pc.connect(p);
            if (r.ok || !"0".equals(r.raw)) fail("phone: a 0 answer came out as " + r.raw);
            phoneAnswers(pc, (reply) -> reply.writeException(new SecurityException("no AA:BB:CC:00:22:02")));
            r = pc.letGo(p);
            if (r.ok || !r.raw.startsWith("threw") || !r.raw.contains("SecurityException") || r.raw.contains("00:22")) {
                fail("phone: a refusal came out as " + r.raw);
            }
        } finally {
            org.robolectric.util.ReflectionHelpers.setStaticField(PhoneClient.class, "codes", null);
        }
    }

    private static void phoneAnswers(PhoneClient pc, java.util.function.Consumer<android.os.Parcel> answer) {
        org.robolectric.util.ReflectionHelpers.setField(pc, "svc", new android.os.Binder() {
            @Override
            protected boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply, int flags) {
                answer.accept(reply);
                return true;
            }
        });
    }

    /** About: six tiles and three buttons, all on the screen without scrolling in every language,
     *  both ways up (owner, 28 Dec: "it's getting big and wordy"). */
    private void aboutEveryLanguage(String scene) throws Exception {
        Context c = app();
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(c, lang);
                Lang.apply(c);
                List<TextView> shown = open(scene + "-" + lang, MainActivity.TAB_NAGS, "about");
                must(scene + "-" + lang, shown, Words.t("about_line"), Words.t("main_check_update"), Words.t("main_prereleases"),
                        Words.t("main_car_report"), Words.t("main_share_results"), Words.t("backup_title"), Words.t("lang_button"),
                        Words.t("about_licence"), Words.t("btn_close"));
                int below = hiddenBelow(org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView());
                if (below > 0) problems.add(scene + "-" + lang + ": " + below + " px of About is below the fold");
            }
        } finally {
            Lang.pick(c, null);
            Lang.apply(c);
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    public void aboutSheet() throws Exception {
        aboutEveryLanguage("about-sheet");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void aboutSheetUpright() throws Exception {
        aboutEveryLanguage("upright-about");
    }

    /** About's tiles do what they say: a switch flips and stays in the box, the others close it and
     *  open their own. The licence keeps the picture's credit. */
    @Test
    public void aboutTiles() throws Exception {
        sheet("about-tiles", MainActivity.TAB_NAGS, "about");
        android.app.Dialog about = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        boolean was = Updater.prereleases(app());
        tile(about, "Include pre-releases").performClick();
        if (Updater.prereleases(app()) == was || !about.isShowing()) fail("about-tiles: the pre-release tile didn't flip its switch in place");
        tile(about, "Include pre-releases").performClick();
        tile(about, "Language and units").performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        if (about.isShowing()) fail("about-tiles: About stayed under the language box");
        if (!shows(drawDialog("about-to-language"), "Distances in miles")) fail("about-tiles: Language and units didn't open");
        must("licence", sheet("licence", MainActivity.TAB_NAGS, "licence"), "GPL 3.0", "CC BY-SA 3.0", "github.com/jasoisjaso/byd-nag-killer");
    }

    private static View tile(android.app.Dialog d, String name) {
        List<TextView> all = new ArrayList<>();
        collect(d.getWindow().getDecorView(), all);
        for (TextView t : all) if (name.contentEquals(t.getText())) return (View) t.getParent().getParent();
        fail("no tile " + name);
        return null;
    }

    /** Back up to your phone (#106): the address, no network, and what went wrong, every language. */
    private void backupEveryLanguage(String scene) throws Exception {
        Context c = app();
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(c, lang);
                Lang.apply(c);
                c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                        .putString(BackupOnline.KEY_CODE, "K7Q2M9XTRV3HCPAW")
                        .putLong(BackupOnline.KEY_UNTIL, System.currentTimeMillis() + 9 * 86_400_000L).commit();
                BackupBox b = new BackupBox(Robolectric.buildActivity(MainActivity.class).setup().get());
                b.show("http://192.168.100.235:8765", null);
                ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
                must(scene, drawDialog(scene + "-" + lang), "http://192.168.100.235:8765", Words.t("backup_open"), Words.t("btn_done"),
                        Words.t("backup_online_save_btn"), Words.t("backup_online_restore_btn"), "K7Q2-M9XT-RV3H-CPAW");
                b.close();
                c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                        .remove(BackupOnline.KEY_CODE).remove(BackupOnline.KEY_UNTIL).commit();
                b.show(null, null);
                ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
                must(scene, drawDialog(scene + "-no-wifi-" + lang), Words.t("backup_no_wifi"), Words.t("backup_online_save_btn"));
                b.close();
                // #106 by code: the code once saved, typing one in, and the longest refusal
                BackupOnline.Result r = BackupOnline.Result.of(BackupOnline.Result.Kind.OK, null);
                r.code = "K7Q2M9XTRV3HCPAW";
                r.until = System.currentTimeMillis() + 14 * 86_400_000L;
                b.saved(r);
                ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
                must(scene, drawDialog(scene + "-online-saved-" + lang), "K7Q2-M9XT-RV3H-CPAW", Words.t("backup_online_private"));
                b.close();
                b.askCode();
                ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
                must(scene, drawDialog(scene + "-online-code-" + lang), Words.t("backup_online_restore_body"),
                        Words.t("backup_online_restore_go"), Words.t("btn_cancel"));
                b.close();
                b.saved(BackupOnline.Result.of(BackupOnline.Result.Kind.NOT_FOUND, null));
                ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
                must(scene, drawDialog(scene + "-online-none-" + lang), Words.t("backup_online_not_found"));
                b.close();
            }
        } finally {
            Lang.pick(c, null);
            Lang.apply(c);
        }
    }

    @Test
    public void backupBox() throws Exception {
        backupEveryLanguage("backup");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void backupBoxUpright() throws Exception {
        backupEveryLanguage("upright-backup");
    }

    /** #106 by code, the whole way round against a stand-in collector: saved, settings changed,
     *  put back from the code = as saved; another code gets nothing and changes nothing. */
    @Test
    public void backupByCodeRoundTrip() throws Exception {
        final java.util.Map<String, String> kept = new java.util.HashMap<>();
        com.sun.net.httpserver.HttpServer srv = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/v1/backup", ex -> {
            String path = ex.getRequestURI().getPath(), out;
            int status = 200;
            if ("POST".equals(ex.getRequestMethod())) {
                String body = new String(readAll(ex.getRequestBody()), java.nio.charset.StandardCharsets.UTF_8);
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{\"id\":\"([0-9a-f]{32})\",\"data\":\"([A-Za-z0-9+/=]+)\"\\}").matcher(body);
                if (m.matches()) {
                    kept.put(m.group(1), m.group(2));
                    out = "{\"ok\":true,\"days\":14}";
                } else {
                    status = 400;
                    out = "{\"ok\":false,\"error\":\"data\"}";
                }
            } else {
                String d = kept.get(path.substring("/v1/backup/".length()));
                if (d == null) {
                    status = 404;
                    out = "{\"ok\":false,\"error\":\"no such backup\"}";
                } else {
                    out = "{\"ok\":true,\"data\":\"" + d + "\",\"created\":\"2026-12-29T00:00:00.000Z\"}";
                }
            }
            byte[] b = out.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        srv.start();
        String was = ShareClient.base;
        ShareClient.base = "http://127.0.0.1:" + srv.getAddress().getPort();
        try {
            Context c = app();
            android.content.SharedPreferences p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
            p.edit().putString("driver_name_1", "Saved name").putInt("price_cents", 31).commit();
            BackupOnline.Result s = BackupOnline.save(c);
            if (s.kind != BackupOnline.Result.Kind.OK) fail("backup by code: not saved: " + s.kind + " " + s.why);
            if (kept.size() != 1) fail("backup by code: the collector got " + kept.size());
            String sent = new String(java.util.Base64.getDecoder().decode(kept.values().iterator().next()), java.nio.charset.StandardCharsets.ISO_8859_1);
            if (sent.contains("Saved name") || sent.contains("nag-killer-settings")) fail("backup by code: readable on the collector");
            if (!s.code.equals(BackupOnline.lastCode(c))) fail("backup by code: the car doesn't show its last code");

            p.edit().putString("driver_name_1", "Changed").putInt("price_cents", 99).commit();
            BackupOnline.Result bad = BackupOnline.restore(c, BackupCode.newCode());
            if (bad.kind != BackupOnline.Result.Kind.NOT_FOUND) fail("backup by code: another code got " + bad.kind);
            if (!"Changed".equals(p.getString("driver_name_1", null))) fail("backup by code: a failed try changed settings");

            BackupOnline.Result r = BackupOnline.restore(c, s.code);
            if (r.kind != BackupOnline.Result.Kind.OK) fail("backup by code: not put back: " + r.kind + " " + r.why);
            if (!"Saved name".equals(p.getString("driver_name_1", null)) || p.getInt("price_cents", 0) != 31) {
                fail("backup by code: settings not as saved: " + p.getString("driver_name_1", null) + " " + p.getInt("price_cents", 0));
            }
            if (!s.code.equals(BackupOnline.lastCode(c))) fail("backup by code: putting back lost this car's last code");
        } finally {
            ShareClient.base = was;
            srv.stop(0);
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        return o.toByteArray();
    }

    /** What the phone gets is the same file the remover saves, and the page stops with the box. */
    @Test
    public void backupServesTheFileOnlyWhileOpen() throws Exception {
        String text = SettingsBackup.saveNow(app());
        try (java.net.ServerSocket free = new java.net.ServerSocket(0)) {
            ReportServer.PORT = free.getLocalPort();
        }
        ReportServer s = new ReportServer("<p>page</p>", new byte[0]).file("/" + SettingsFile.NAME, "text/plain; charset=utf-8",
                text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (!s.start()) fail("backup: the page didn't start");
        java.net.URL u = new java.net.URL("http://127.0.0.1:" + ReportServer.PORT + "/" + SettingsFile.NAME);
        java.io.ByteArrayOutputStream got = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream in = u.openStream()) {
            for (int b; (b = in.read()) >= 0; ) got.write(b);
        }
        if (!text.equals(got.toString("UTF-8"))) fail("backup: the phone got something else");
        s.stop();
        try {
            u.openStream().close();
            fail("backup: still served after the box closed");
        } catch (java.io.IOException gone) {
            // as it should be
        }
    }

    /** Check for update, up to date and with a new version: both switches (at-start check and
     *  Keep debugging on) and the buttons on the screen without scrolling, with and without
     *  the grant. */
    @Test
    public void updateSheets() throws Exception {
        List<TextView> shown = sheet("update-uptodate", MainActivity.TAB_NAGS, "upToDate");
        if (!shows(shown, "Check at every start") || !shows(shown, "Keep debugging on")) {
            fail("update-uptodate: a switch isn't on the screen without scrolling");
        }
        // no notes in the feed (or none yet): the two switches are what's in the box
        shown = sheet("update-prompt", MainActivity.TAB_NAGS, "updatePromptPreview");
        if (!shows(shown, "Keep debugging on") || !shows(shown, "Install") || !shows(shown, "Debugging has to be on")) {
            fail("update-prompt: Keep debugging on, Install or what it needs isn't on the screen without scrolling");
        }
    }

    private static final String FEED_990 = entry("v9.9.9", "<p><strong>Your drives on a map</strong></p><ul><li>Tap a trip to see where it went, "
            + "with the time along the way &amp; green where slowing put energy back.</li><li>Slide along the strip under it to read any moment.</li></ul>"
            + "<p><strong>Charging by week, month or year</strong></p><p>Mark a charge as free, and it shows what you saved.</p>"
            + "<p><strong>Not tried on a car yet</strong></p><p>The phone backup. If something looks off, send a car report.</p>"
            + "<p><strong>Smaller things</strong></p><p>The Nags page has every switch beside its name.</p>");

    private static String entry(String tag, String html) {
        return "<entry><link rel=\"alternate\" href=\"https://github.com/x/y/releases/tag/" + tag + "\"/><content type=\"html\">"
                + html.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</content></entry>";
    }

    /** What's new, before the update (owner, 28 Dec): the notes from the feed in the box, the
     *  buttons and what it needs always in sight, the switches still under the notes. */
    private void updateNotes(String scene) throws Exception {
        Context c = app();
        Updater.lastFeed = FEED_990;
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(c, lang);
                Lang.apply(c);
                List<TextView> shown = sheet(scene + "-" + lang, MainActivity.TAB_NAGS, "updatePromptPreview");
                must(scene + "-" + lang, shown, "Your drives on a map", "with the time along the way & green", Words.t("update_hint"),
                        Words.t("main_install"), Words.t("btn_not_now"));
                if (!lang.equals("en")) must(scene + "-" + lang, shown, Words.t("update_english"));
                List<TextView> all = new ArrayList<>();
                collectAll(org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView(), all);
                must(scene + "-" + lang + " (scrolled)", all, Words.t("main_adb_keep"), Words.t("main_auto_check"));
            }
        } finally {
            Updater.lastFeed = null;
            Lang.pick(c, null);
            Lang.apply(c);
        }
    }

    /** Every text in a box, scrolled out of sight or not. */
    private static void collectAll(View v, List<TextView> out) {
        if (v instanceof TextView) out.add((TextView) v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collectAll(((ViewGroup) v).getChildAt(i), out);
    }

    @Test
    public void updateNotesEveryLanguage() throws Exception {
        updateNotes("update-notes");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void updateNotesEveryLanguageUpright() throws Exception {
        updateNotes("update-notes-upright");
    }

    /** #103 (pama84): notes with a "Deutsch" part come in German in the German app, without
     *  the "in English" line; every other language gets the English part and that line. */
    @Test
    public void updateNotesGerman() throws Exception {
        Context c = app();
        Updater.lastFeed = entry("v9.9.9", "<p><strong>Your drives on a map</strong></p><ul><li>Tap a trip.</li></ul>"
                + "<h2>Deutsch</h2><p><strong>Deine Fahrten auf der Karte</strong></p><ul><li>Tippe auf eine Fahrt.</li></ul>");
        try {
            Lang.pick(c, "de");
            Lang.apply(c);
            List<TextView> de = sheet("update-notes-german", MainActivity.TAB_NAGS, "updatePromptPreview");
            must("update-notes-german", de, "Deine Fahrten auf der Karte", "Tippe auf eine Fahrt.");
            if (shows(de, "Your drives on a map") || shows(de, Words.t("update_english"))) fail("update-notes-german: English (or the in-English line) in the German box");
            Lang.pick(c, "fr");
            Lang.apply(c);
            List<TextView> fr = sheet("update-notes-german-fr", MainActivity.TAB_NAGS, "updatePromptPreview");
            must("update-notes-german-fr", fr, "Your drives on a map", Words.t("update_english"));
            if (shows(fr, "Deine Fahrten")) fail("update-notes-german-fr: German in the French box");
        } finally {
            Updater.lastFeed = null;
            Lang.pick(c, null);
            Lang.apply(c);
        }
    }

    /** Nothing newer: What's new shows this version's own notes; without any there's no button. */
    @Test
    public void whatsNewInThisVersion() throws Exception {
        if (shows(sheet("update-uptodate-plain", MainActivity.TAB_NAGS, "upToDate"), "What's new")) fail("What's new offered with no notes");
        String have = app().getPackageManager().getPackageInfo(app().getPackageName(), 0).versionName;
        Updater.lastFeed = FEED_990.replace("v9.9.9", "v" + have);
        try {
            TextView b = null;
            for (TextView t : sheet("update-uptodate-notes", MainActivity.TAB_NAGS, "upToDate")) if ("What's new".contentEquals(t.getText())) b = t;
            if (b == null) fail("up to date: no What's new button");
            b.performClick();
            ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
            must("whats-new", drawDialog("whats-new"), "What's new", "Nag Killer " + have, "Your drives on a map", "Close");
        } finally {
            Updater.lastFeed = null;
        }
    }

    /** Nags, layout 1: every nag and the quick button on the page without scrolling, each word and
     *  switch in its own block, in every language, with one back on and both choices made. */
    private void nagsEveryLanguage(String scene) throws Exception {
        Context c = app();
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(c, lang);
                Lang.apply(c);
                NagService.dmsMode = DmsMode.DISTRACTION;
                app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(DmsMode.KEY, DmsMode.DISTRACTION).commit();
                keep(NagService.NAG_DMS, NagService.NAG_CHIME, NagService.NAG_ELKA);
                carSays(0, 3, 1, 1, 1, 1, 1);
                NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
                List<TextView> shown = check(scene + "-" + lang, MainActivity.TAB_NAGS);
                for (Nag n : Nag.ALL) must(scene + "-" + lang, shown, n.label());
                must(scene + "-" + lang, shown, Words.t("nags_everyday"), Words.t("nags_safety"), Words.t("main_quick_button"), Words.t("main_back_on"));
            }
        } finally {
            NagService.dmsMode = DmsMode.ALL;
            Lang.pick(c, null);
            Lang.apply(c);
        }
    }

    @Test
    public void nagsBlocksEveryLanguage() throws Exception {
        nagsEveryLanguage("nags-blocks");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void nagsBlocksEveryLanguageUpright() throws Exception {
        nagsEveryLanguage("nags-blocks-upright");
    }

    /** The sliders beside driver monitoring and lane assist open their choice and leave the switch alone. */
    @Test
    public void nagsOptions() throws Exception {
        keep(NagService.NAG_DMS);
        carSays(0, 3, 1, 0, 1, 1, 1);
        MainActivity a = openTab(MainActivity.TAB_NAGS);
        View o = described(a.getWindow().getDecorView(), "Lane assist, options");
        if (o == null) fail("nags-options: no options beside Lane assist");
        o.performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        must("nags-options", drawDialog("nags-options"), "Completely", "Steering only");
        if (NagService.killed(a, NagService.NAG_LANE)) fail("nags-options: the switch went with it");
        if (described(a.getWindow().getDecorView(), "Speed limit chime, options") != null) fail("nags-options: options on a nag that has none");
    }

    /** Check for update with the car offline (or GitHub not answering): the box that says so
     *  still has both switches. Keep debugging on has no other switch, and without this one
     *  it couldn't be switched off until a check got through (review 25 Dec). */
    @Test
    public void updateCheckFailedStillHasTheSwitches() throws Exception {
        List<TextView> shown = sheet("update-offline", MainActivity.TAB_NAGS, "updateErrorPreview");
        must("update-offline", shown, Words.t("svc_offline"), "Close");
        if (!shows(shown, "Keep debugging on") || !shows(shown, "Check at every start")) {
            fail("update-offline: no switches in the box, so Keep debugging on can't be switched off while the car is offline");
        }
    }

    /** Tap the menu's car: its colour box, every dot and both buttons on the screen. */
    @Test
    public void paintSheet() throws Exception {
        List<TextView> shown = sheet("paint-sheet", MainActivity.TAB_NAGS, "paintSheet");
        if (!shows(shown, "Car colour") || !shows(shown, "Save") || !shows(shown, "Cancel")) {
            fail("paint-sheet: title or buttons aren't on the screen without scrolling");
        }
    }

    /** A saved paint: the menu still draws (picture repainted, nothing else moves). */
    @Test
    public void menuPainted() throws Exception {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences(NagService.PREFS, 0)
                .edit().putInt(CarPaint.KEY, 0xFFC02828).commit();
        sheet("paint-sheet-red", MainActivity.TAB_NAGS, "paintSheet");
    }

    /** About > Language: the car's language, every language the app has, and how to report a
     *  wrong word, all on the screen. */
    @Test
    public void languageSheet() throws Exception {
        List<TextView> shown = sheet("language-sheet", MainActivity.TAB_NAGS, "languages");
        if (!shows(shown, "Car's language") || !shows(shown, "Polski") || !shows(shown, "English")) {
            fail("language-sheet: a language button isn't on the screen");
        }
        if (!shows(shown, "Distances in miles")) fail("language-sheet: the miles switch isn't on the screen");
        for (String own : new String[]{"Deutsch", "Français", "Español", "Italiano", "ไทย"}) {
            if (!shows(shown, own)) fail("language-sheet: " + own + " isn't in the list");
        }
        if (!shows(shown, "French") || !shows(shown, "Thai")) fail("language-sheet: no name in English under a language");
    }

    // ---- A car set to miles (issue #36): the car's numbers, mi for km, nothing cut off.

    private static void miles() {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(Units.KEY, true).commit();
    }

    @Test
    public void milesTripsParked() throws Exception {
        miles();
        tripsParkedAfter46kmScene();
        List<TextView> shown = check("mi-trips-parked", MainActivity.TAB_TRIPS);
        if (!shows(shown, "mi") || shows(shown, "km")) fail("mi-trips-parked: km left on the page or no mi");
    }

    @Test
    public void milesTripsDriving() throws Exception {
        miles();
        store(history());
        driving(32.2f, 38, 6.0f, 45, 37, 199);
        List<TextView> shown = check("mi-trips-driving", MainActivity.TAB_TRIPS);
        if (shows(shown, "km")) fail("mi-trips-driving: km left on the page");
    }

    @Test
    public void milesHealthShared() throws Exception {
        miles();
        testedScene();
        long end = at(3, 7, 37);
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(Share.KEY_SENT, end + ":81.4")
                .putString(Share.KEY_REPLY, "{\"ok\":true,\"shared\":64,\"min_results\":20,\"band\":{\"pack_kwh\":82.56,"
                        + "\"from_km\":0,\"to_km\":20000,\"results\":31,\"enough\":true,\"low\":96.1,\"mid\":98,\"high\":99.6}}")
                .commit();
        List<TextView> shown = check("mi-health-shared", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Most Sealion 7s between 0 and 12,400 mi: 96 to 100% (31 cars)")) {
            fail("mi-health-shared: the km band isn't said in miles");
        }
    }

    @Test
    public void milesCharging() throws Exception {
        miles();
        store(history());
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        List<TextView> shown = check("mi-charging", MainActivity.TAB_BATTERY);
        if (shows(shown, "km")) fail("mi-charging: km left on the page");
    }

    // ---- Every box, upright. The pages were always drawn upright too; the boxes weren't, and
    // that is where a fourth button in the row (About > Language) pushed Close off the side.

    /** Every box the app has, in the language and screen shape of the test that calls this.
     *  What's wrong is collected across all of them and reported together. */
    private void everySheet(String p) throws Exception {
        open(p + "about-sheet", MainActivity.TAB_NAGS, "about");
        open(p + "car-id-sheet", MainActivity.TAB_NAGS, "carIdSheet");
        open(p + "tip-sheet", MainActivity.TAB_NAGS, "tip");
        open(p + "dms-sheet", MainActivity.TAB_NAGS, "dmsModeSheet");
        open(p + "language-sheet", MainActivity.TAB_NAGS, "languages");
        open(p + "driver-sheet-one", MainActivity.TAB_NAGS, "driverSheet");
        open(p + "add-driver-sheet", MainActivity.TAB_NAGS, "addDriverSheet");
        open(p + "quick-sheet-not-set-up", MainActivity.TAB_NAGS, "quickDialog");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        open(p + "quick-sheet", MainActivity.TAB_NAGS, "quickDialog");
        autoSeats();
        NagService.outsideTemp = 21f;
        open(p + "auto-sheet", MainActivity.TAB_START, "autoDialog");
        rearAndWheel();
        open(p + "rear-wheel-sheet", MainActivity.TAB_START, "extrasDialog");
        open(p + "seat-memory-sheet", MainActivity.TAB_START, "memoryDialog");
        NagService.outsideTemp = 18f;
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20)
                .putInt(NagService.KEY_SUNSHADE_PCT, 50).commit();
        open(p + "sunshade-sheet", MainActivity.TAB_START, "sunshadeDialog");
        hotScene();
        open(p + "hot-sheet", MainActivity.TAB_START, "hotDialog");
        store(history());
        testedScene();
        open(p + "prices-sheet", MainActivity.TAB_BATTERY, "pricesDialog");
        open(p + "share-sheet", MainActivity.TAB_HEALTH, "shareDialog");
        restSheets(p);
        twoDrivers();
        // a third safety system off for Jess: the longest her tile's safety line gets on a car
        // without child detection kept off too
        app().getSharedPreferences(Drivers.STORE + 2, Context.MODE_PRIVATE).edit().putBoolean("fctb_off", true).commit();
        open(p + "driver-setup-sheet", MainActivity.TAB_NAGS, "driverSetupSheet");
        open(p + "driving-feel-sheet", MainActivity.TAB_NAGS, "drivingFeelSheet");
        open(p + "drivers-seat-memory", MainActivity.TAB_START, "memoryDialog");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    /** The Health page's boxes that had no scene of their own: which battery, and the battery
     *  test before, during and after. */
    private void restSheets(String p) throws Exception {
        testedScene();
        List<TextView> pack = open(p + "pack-sheet", MainActivity.TAB_HEALTH, "packDialog");
        if (p.isEmpty() && !shows(pack, "91.3 kWh")) problems.add("pack-sheet: the third choice isn't on the screen without scrolling");
        open(p + "test-result-sheet", MainActivity.TAB_HEALTH, "testDialog");
        long low = at(0, 6, 5);
        batteryTest(Trips.TestRun.CHARGE + "\t" + low + "\t" + low + "\t0\t8\t41\t6.8\t5560.0\tNaN\tNaN\t\t5560.0");
        NagService.live = car(false, 0f, 0, 0f, 41, 220, 5560.0f, 1012f);
        open(p + "test-running-sheet", MainActivity.TAB_HEALTH, "testDialog");
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 8, 31, 5642.3f, 1012f);
        NagService.live.bat = 6.8f;
        open(p + "test-ready-sheet", MainActivity.TAB_HEALTH, "testDialog");
        // stopped last time (the longest reason), and not low enough to start again
        batteryTest(Trips.TestRun.FAILED + "\t" + low + "\t" + low + "\t0\t8\t63\t6.8\t5560.0\tNaN\tNaN\t"
                + "It charged faster than an AC charger can (40.2 kWh in 1 h 05 min). The test needs an AC charger.\t5560.0");
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        open(p + "test-wait-sheet", MainActivity.TAB_HEALTH, "testDialog");
        batteryTest(null);
    }

    @Test
    public void healthSheets() throws Exception {
        restSheets("");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void sheetsUpright() throws Exception {
        everySheet("upright-");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishHealthSheets() throws Exception {
        restSheets("pl-");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void polishSheetsUpright() throws Exception {
        everySheet("pl-upright-");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanHealthSheets() throws Exception {
        restSheets("de-");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void germanSheetsUpright() throws Exception {
        everySheet("de-upright-");
    }

    // ---- Polish (issue #32). The longest words of any language so far: the page must still fit.

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishTripsParked() throws Exception {
        tripsParkedAfter46kmScene();
        check("pl-trips-parked-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishTripsDriving() throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        check("pl-trips-driving-10.8km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void polishTripsUpright() throws Exception {
        tripsParkedAfter46kmScene();
        check("pl-trips-upright-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishLanguageSheet() throws Exception {
        List<TextView> shown = sheet("pl-language-sheet", MainActivity.TAB_NAGS, "languages");
        if (!shows(shown, "Język samochodu")) fail("pl-language-sheet: not in Polish");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishNagsAllSet() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        List<TextView> shown = check("pl-nags-all-set", MainActivity.TAB_NAGS);
        if (!shows(shown, "Wszystko gotowe") || !shows(shown, "Hamowanie awaryjne")) fail("pl-nags-all-set: headline or last row missing");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishNagsBackOn() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        List<TextView> shown = check("pl-nags-back-on", MainActivity.TAB_NAGS);
        if (!shows(shown, "Znów włączone: 2") || !shows(shown, "Wyłącz teraz")) {
            fail("pl-nags-back-on: the headline or the button is missing");
        }
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishNagsNothingKept() throws Exception {
        keep();
        carSays(1, 3, 1, 1, 1, 1, 1);
        check("pl-nags-nothing-kept", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishDriversNags() throws Exception {
        twoDrivers();
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        List<TextView> shown = check("pl-drivers-nags", MainActivity.TAB_NAGS);
        if (!shows(shown, "USTAWIENIA: JASO")) fail("pl-drivers-nags: whose settings isn't shown");
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void polishNagsUpright() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("pl-nags-upright", MainActivity.TAB_NAGS);
    }

    /** Every Start-up row (seats on Auto, rear seats and wheel, sunshade, two apps). */
    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishStartupFull() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        List<TextView> shown = check("pl-startup-full", MainActivity.TAB_START);
        if (!shows(shown, "Roleta") || !shows(shown, "Otwiera poniżej 20°C")) fail("pl-startup-full: the sunshade row is missing");
        if (!shows(shown, "Wypróbuj teraz")) fail("pl-startup-full: no Try it now");
    }

    /** The longest words the Start-up page gets: the seat switch, a part-open sunshade, Keep Wi-Fi on. */
    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishStartupSeatSwitch() throws Exception {
        twoApps();
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, Seats.HEAT_HIGH).putInt(NagService.KEY_SEAT_PASS, Seats.FAN_LOW)
                .putBoolean(NagService.KEY_SEAT_OCCUPANCY, true).putBoolean(NagService.KEY_KEEP_WIFI, true)
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20)
                .putInt(NagService.KEY_SUNSHADE_PCT, 50).commit();
        List<TextView> shown = check("pl-startup-seat-switch", MainActivity.TAB_START);
        if (!shows(shown, "Nie wyłączaj Wi-Fi")) fail("pl-startup-seat-switch: Keep Wi-Fi on isn't on the screen without scrolling");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishDriversStartup() throws Exception {
        twoDrivers();
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        List<TextView> shown = check("pl-drivers-startup", MainActivity.TAB_START);
        if (!shows(shown, "WSZYSCY KIEROWCY")) fail("pl-drivers-startup: labels missing");
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void polishStartupUpright() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        check("pl-startup-upright", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishChargingParked() throws Exception {
        store(history());
        testedScene();
        check("pl-charging-parked", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishChargingLive() throws Exception {
        List<Trips.Trip> l = history();
        l.get(l.size() - 1).batEnd = 39.7f;
        store(l);
        testedScene();
        NagService.live = car(false, 0f, 0, 0f, 62, 335, 5642.3f, 1012f);
        NagService.live.bat = 50.2f;
        NagService.plugged = true;
        NagService.chargeKw = 6.8f;
        NagService.chargeRestMin = 277;
        check("pl-charging-live", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void polishChargingUpright() throws Exception {
        store(history());
        testedScene();
        check("pl-charging-upright", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishHealthTested() throws Exception {
        testedScene();
        List<TextView> shown = check("pl-health-tested", MainActivity.TAB_HEALTH);
        if (!shows(shown, "100") || !shows(shown, "Dobra kondycja") || !shows(shown, "Data testu")) {
            fail("pl-health-tested: the figure, the verdict or the test date isn't on the screen");
        }
        // the date's month and the grey line under the page were left in English ("8 Dec 2026", "Since new:")
        if (!matches(shown, "Data testu: \\d+ (sty|lut|mar|kwi|maj|cze|lip|sie|wrz|paź|lis|gru) \\d{4}.*")
                || !shows(shown, "Od nowości: ") || shows(shown, "Since new")) {
            fail("pl-health-tested: the test date or the since-new line isn't in Polish");
        }
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishHealthNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        List<TextView> shown = check("pl-health-no-test", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Jeszcze nie testowano") || !shows(shown, "Teraz 76%")) fail("pl-health-no-test: no steps");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishHealthShared() throws Exception {
        testedScene();
        long end = at(3, 7, 37);
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(Share.KEY_SENT, end + ":81.4")
                .putString(Share.KEY_REPLY, "{\"ok\":true,\"shared\":64,\"min_results\":20,\"band\":{\"pack_kwh\":82.56,"
                        + "\"from_km\":0,\"to_km\":20000,\"results\":31,\"enough\":true,\"low\":96.1,\"mid\":98,\"high\":99.6}}")
                .commit();
        List<TextView> shown = check("pl-health-shared", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Przestań udostępniać")) fail("pl-health-shared: Stop sharing is missing");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishHealthBelowWarranty() throws Exception {
        long low = at(4, 20, 5), end = at(3, 7, 37);
        batteryTest(Trips.TestRun.DONE + "\t" + low + "\t" + low + "\t" + end + "\t8\t100\t4.5\t148200.0\t56.0\t56.2\t\t148200.0");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(BatteryScreen.KEY_PACK, 1).commit();
        NagService.live = car(false, 0f, 0, 0f, 76, 240, 148260.3f, 27800f);
        List<TextView> shown = check("pl-health-below-warranty", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Poniżej poziomu gwarancyjnego BYD")) fail("pl-health-below-warranty: no verdict");
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void polishHealthUpright() throws Exception {
        testedScene();
        check("pl-health-upright", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void polishHealthUprightNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        check("pl-health-upright-no-test", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishAboutSheet() throws Exception {
        List<TextView> shown = sheet("pl-about-sheet", MainActivity.TAB_NAGS, "about");
        if (!shows(shown, "Udostępniaj wyniki testu akumulatora") || !shows(shown, "Sprawdź wersję")
                || !shows(shown, "Uwzględniaj wersje testowe")) {
            fail("pl-about-sheet: a switch or a button isn't on the screen without scrolling");
        }
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishQuickSheet() throws Exception {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        List<TextView> shown = sheet("pl-quick-sheet", MainActivity.TAB_NAGS, "quickDialog");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        if (!shows(shown, "Pokaż przycisk szybkiego działania") || !shows(shown, "Wykrywanie obecności dziecka")) {
            fail("pl-quick-sheet: the switch or the last nag isn't on the screen without scrolling");
        }
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishQuickSheetNotSetUp() throws Exception {
        List<TextView> shown = sheet("pl-quick-sheet-not-set-up", MainActivity.TAB_NAGS, "quickDialog");
        if (!shows(shown, "Skonfiguruj") || !shows(shown, "Wykrywanie obecności dziecka")) {
            fail("pl-quick-sheet-not-set-up: Set up or the last nag isn't on the screen without scrolling");
        }
    }

    /** The seats boxes: Auto seats, rear seats and wheel, and moving the driver's seat. */
    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishAutoSheet() throws Exception {
        autoSeats();
        NagService.outsideTemp = 21f;
        sheet("pl-auto-sheet", MainActivity.TAB_START, "autoDialog");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishExtrasSheet() throws Exception {
        rearAndWheel();
        List<TextView> shown = sheet("pl-rear-wheel-sheet", MainActivity.TAB_START, "extrasDialog");
        if (!shows(shown, "Tylny lewy") || !shows(shown, "Kierownica") || !shows(shown, "Gotowe")) {
            fail("pl-rear-wheel-sheet: a row or Done is missing");
        }
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishSeatMemorySheet() throws Exception {
        sheet("pl-seat-memory-sheet", MainActivity.TAB_START, "memoryDialog");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishDriversSeatMemory() throws Exception {
        twoDrivers();
        List<TextView> shown = sheet("pl-drivers-seat-memory", MainActivity.TAB_START, "memoryDialog");
        if (!shows(shown, "Fotel Jaso") || !shows(shown, "Fotel Jess")) fail("pl-drivers-seat-memory: whose seat isn't shown");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishSunshadeSheet() throws Exception {
        NagService.outsideTemp = 18f;
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        List<TextView> shown = sheet("pl-sunshade-sheet", MainActivity.TAB_START, "sunshadeDialog");
        if (!shows(shown, "Gdy chłodno") || !shows(shown, "Otwórz teraz")) fail("pl-sunshade-sheet: a choice or a button is missing");
        // the row this choice adds: it was wholly below the fold while a box that had to scroll
        // was made shorter than one that just fitted
        if (!shows(shown, "Otwieraj poniżej")) fail("pl-sunshade-sheet: the temperature row isn't on the screen without scrolling");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishDriverSheet() throws Exception {
        twoDrivers();
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        List<TextView> shown = sheet("pl-driver-sheet", MainActivity.TAB_NAGS, "driverSetupSheet");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        if (!shows(shown, "Jaso") || !shows(shown, "Jess") || !shows(shown, "POZYCJA 2") || !shows(shown, Words.t("main_start_box"))
                || !shows(shown, Words.t("main_driver_button")) || !shows(shown, Words.t("main_button_home"))) {
            fail("pl-driver-sheet: a driver, the box at start or the driver button row is missing");
        }
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishDriverSheetOne() throws Exception {
        List<TextView> shown = sheet("pl-driver-sheet-one", MainActivity.TAB_NAGS, "driverSheet");
        if (!shows(shown, "Dodaj kierowcę")) fail("pl-driver-sheet-one: no Add driver");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishAddDriverSheet() throws Exception {
        List<TextView> shown = sheet("pl-add-driver-sheet", MainActivity.TAB_NAGS, "addDriverSheet");
        if (!shows(shown, "NOWY KIEROWCA") || !shows(shown, "Dodaj kierowcę")) fail("pl-add-driver-sheet: field or button missing");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishEditDriversSheet() throws Exception {
        twoDrivers();
        List<TextView> shown = sheet("pl-driver-setup-sheet", MainActivity.TAB_NAGS, "driverSetupSheet");
        if (!shows(shown, "Usuń: Jess") || !shows(shown, "Zapisz")) fail("pl-driver-setup-sheet: buttons missing");
        if (shows(shown, "Charakter jazdy")) fail("pl-driver-setup-sheet: Driving feel is back (it's on the driver page)");
        shown = sheet("pl-driving-feel-sheet", MainActivity.TAB_NAGS, "drivingFeelSheet");
        if (!shows(shown, "Tryb jazdy") || !shows(shown, "Rekuperacja")) fail("pl-driving-feel-sheet: Drive mode or Regen missing");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishPricesSheet() throws Exception {
        store(history());
        testedScene();
        List<TextView> shown = sheet("pl-prices-sheet", MainActivity.TAB_BATTERY, "pricesDialog");
        if (!shows(shown, "Twoje ceny") || !shows(shown, "Zapisz")) fail("pl-prices-sheet: title or Save missing");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishShareSheet() throws Exception {
        testedScene();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(MainActivity.KEY_TAB, MainActivity.TAB_HEALTH).commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> page = new ArrayList<>();
        collect(a.getWindow().getDecorView(), page);
        for (TextView t : page) if ("Zobacz, co jest udostępniane".contentEquals(t.getText())) t.performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> shown = drawDialog("pl-share-sheet");
        if (!shows(shown, "Nie udostępniaj")) fail("pl-share-sheet: Don't share is missing");
        if (!shows(shown, "Kraj")) fail("pl-share-sheet: the last row (country) isn't on the screen without scrolling");
    }

    // ---- French: first go, long words (French, Spanish) and a script of its own (Thai).

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchNagsBackOn() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("fr-nags-back-on", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchNagsNothingKept() throws Exception {
        keep();
        carSays(1, 3, 1, 1, 1, 1, 1);
        check("fr-nags-nothing-kept", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchDriversNags() throws Exception {
        twoDrivers();
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("fr-drivers-nags", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "fr-w720dp-h1164dp-port-hdpi")
    public void frenchNagsUpright() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("fr-nags-upright", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchStartupFull() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        check("fr-startup-full", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchStartupSeatSwitch() throws Exception {
        twoApps();
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, Seats.HEAT_HIGH).putInt(NagService.KEY_SEAT_PASS, Seats.FAN_LOW)
                .putBoolean(NagService.KEY_SEAT_OCCUPANCY, true).putBoolean(NagService.KEY_KEEP_WIFI, true)
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20)
                .putInt(NagService.KEY_SUNSHADE_PCT, 50).commit();
        check("fr-startup-seat-switch", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchTripsParked() throws Exception {
        tripsParkedAfter46kmScene();
        check("fr-trips-parked-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchTripsDriving() throws Exception {
        store(history());
        driving(88.4f, 95, 15.9f, 96, 76, 318);
        check("fr-trips-driving-1h35", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "fr-w720dp-h1164dp-port-hdpi")
    public void frenchTripsUpright() throws Exception {
        tripsParkedAfter46kmScene();
        check("fr-trips-upright-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchCharging() throws Exception {
        store(history());
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        check("fr-charging", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchHealthTested() throws Exception {
        testedScene();
        check("fr-health-tested", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchHealthNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        check("fr-health-no-test", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchHealthSheets() throws Exception {
        restSheets("fr-");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    @Config(qualifiers = "fr-w720dp-h1164dp-port-hdpi")
    public void frenchSheetsUpright() throws Exception {
        everySheet("fr-upright-");
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void frenchLanguageSheet() throws Exception {
        List<TextView> shown = sheet("fr-language-sheet", MainActivity.TAB_NAGS, "languages");
        if (!shows(shown, "Langue de la voiture")) fail("fr-language-sheet: not in French");
        if (!shows(shown, "English") || !shows(shown, "Polski")) fail("fr-language-sheet: a language row is missing");
    }

    // ---- Spanish: first go, long words (French, Spanish) and a script of its own (Thai).

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishNagsBackOn() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("es-nags-back-on", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishNagsNothingKept() throws Exception {
        keep();
        carSays(1, 3, 1, 1, 1, 1, 1);
        check("es-nags-nothing-kept", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishDriversNags() throws Exception {
        twoDrivers();
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("es-drivers-nags", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "es-w720dp-h1164dp-port-hdpi")
    public void spanishNagsUpright() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("es-nags-upright", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishStartupFull() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        check("es-startup-full", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishStartupSeatSwitch() throws Exception {
        twoApps();
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, Seats.HEAT_HIGH).putInt(NagService.KEY_SEAT_PASS, Seats.FAN_LOW)
                .putBoolean(NagService.KEY_SEAT_OCCUPANCY, true).putBoolean(NagService.KEY_KEEP_WIFI, true)
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20)
                .putInt(NagService.KEY_SUNSHADE_PCT, 50).commit();
        check("es-startup-seat-switch", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishTripsParked() throws Exception {
        tripsParkedAfter46kmScene();
        check("es-trips-parked-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishTripsDriving() throws Exception {
        store(history());
        driving(88.4f, 95, 15.9f, 96, 76, 318);
        check("es-trips-driving-1h35", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "es-w720dp-h1164dp-port-hdpi")
    public void spanishTripsUpright() throws Exception {
        tripsParkedAfter46kmScene();
        check("es-trips-upright-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishCharging() throws Exception {
        store(history());
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        check("es-charging", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishHealthTested() throws Exception {
        testedScene();
        check("es-health-tested", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishHealthNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        check("es-health-no-test", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishHealthSheets() throws Exception {
        restSheets("es-");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    @Config(qualifiers = "es-w720dp-h1164dp-port-hdpi")
    public void spanishSheetsUpright() throws Exception {
        everySheet("es-upright-");
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void spanishLanguageSheet() throws Exception {
        List<TextView> shown = sheet("es-language-sheet", MainActivity.TAB_NAGS, "languages");
        if (!shows(shown, "Idioma del coche")) fail("es-language-sheet: not in Spanish");
        if (!shows(shown, "English") || !shows(shown, "Polski")) fail("es-language-sheet: a language row is missing");
    }

    // ---- Italian: first go, long words (French, Spanish) and a script of its own (Thai).

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianNagsBackOn() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("it-nags-back-on", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianNagsNothingKept() throws Exception {
        keep();
        carSays(1, 3, 1, 1, 1, 1, 1);
        check("it-nags-nothing-kept", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianDriversNags() throws Exception {
        twoDrivers();
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("it-drivers-nags", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "it-w720dp-h1164dp-port-hdpi")
    public void italianNagsUpright() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("it-nags-upright", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianStartupFull() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        check("it-startup-full", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianStartupSeatSwitch() throws Exception {
        twoApps();
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, Seats.HEAT_HIGH).putInt(NagService.KEY_SEAT_PASS, Seats.FAN_LOW)
                .putBoolean(NagService.KEY_SEAT_OCCUPANCY, true).putBoolean(NagService.KEY_KEEP_WIFI, true)
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20)
                .putInt(NagService.KEY_SUNSHADE_PCT, 50).commit();
        check("it-startup-seat-switch", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianTripsParked() throws Exception {
        tripsParkedAfter46kmScene();
        check("it-trips-parked-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianTripsDriving() throws Exception {
        store(history());
        driving(88.4f, 95, 15.9f, 96, 76, 318);
        check("it-trips-driving-1h35", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "it-w720dp-h1164dp-port-hdpi")
    public void italianTripsUpright() throws Exception {
        tripsParkedAfter46kmScene();
        check("it-trips-upright-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianCharging() throws Exception {
        store(history());
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        check("it-charging", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianHealthTested() throws Exception {
        testedScene();
        check("it-health-tested", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianHealthNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        check("it-health-no-test", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianHealthSheets() throws Exception {
        restSheets("it-");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    @Config(qualifiers = "it-w720dp-h1164dp-port-hdpi")
    public void italianSheetsUpright() throws Exception {
        everySheet("it-upright-");
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void italianLanguageSheet() throws Exception {
        List<TextView> shown = sheet("it-language-sheet", MainActivity.TAB_NAGS, "languages");
        if (!shows(shown, "Lingua dell'auto")) fail("it-language-sheet: not in Italian");
        if (!shows(shown, "English") || !shows(shown, "Polski")) fail("it-language-sheet: a language row is missing");
    }

    // ---- Malay: first go, long words (French, Spanish) and a script of its own (Thai).

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayNagsBackOn() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("ms-nags-back-on", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayNagsNothingKept() throws Exception {
        keep();
        carSays(1, 3, 1, 1, 1, 1, 1);
        check("ms-nags-nothing-kept", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayDriversNags() throws Exception {
        twoDrivers();
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("ms-drivers-nags", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "ms-w720dp-h1164dp-port-hdpi")
    public void malayNagsUpright() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("ms-nags-upright", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayStartupFull() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        check("ms-startup-full", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayStartupSeatSwitch() throws Exception {
        twoApps();
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, Seats.HEAT_HIGH).putInt(NagService.KEY_SEAT_PASS, Seats.FAN_LOW)
                .putBoolean(NagService.KEY_SEAT_OCCUPANCY, true).putBoolean(NagService.KEY_KEEP_WIFI, true)
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20)
                .putInt(NagService.KEY_SUNSHADE_PCT, 50).commit();
        check("ms-startup-seat-switch", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayTripsParked() throws Exception {
        tripsParkedAfter46kmScene();
        check("ms-trips-parked-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayTripsDriving() throws Exception {
        store(history());
        driving(88.4f, 95, 15.9f, 96, 76, 318);
        check("ms-trips-driving-1h35", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "ms-w720dp-h1164dp-port-hdpi")
    public void malayTripsUpright() throws Exception {
        tripsParkedAfter46kmScene();
        check("ms-trips-upright-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayCharging() throws Exception {
        store(history());
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        check("ms-charging", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayHealthTested() throws Exception {
        testedScene();
        check("ms-health-tested", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayHealthNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        check("ms-health-no-test", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayHealthSheets() throws Exception {
        restSheets("ms-");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    @Config(qualifiers = "ms-w720dp-h1164dp-port-hdpi")
    public void malaySheetsUpright() throws Exception {
        everySheet("ms-upright-");
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void malayLanguageSheet() throws Exception {
        List<TextView> shown = sheet("ms-language-sheet", MainActivity.TAB_NAGS, "languages");
        if (!shows(shown, "Bahasa kereta")) fail("ms-language-sheet: not in Malay");
        if (!shows(shown, "English") || !shows(shown, "Polski")) fail("ms-language-sheet: a language row is missing");
    }

    // ---- Thai: first go, long words (French, Spanish) and a script of its own (Thai).

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiNagsBackOn() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("th-nags-back-on", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiNagsNothingKept() throws Exception {
        keep();
        carSays(1, 3, 1, 1, 1, 1, 1);
        check("th-nags-nothing-kept", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiDriversNags() throws Exception {
        twoDrivers();
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("th-drivers-nags", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "th-w720dp-h1164dp-port-hdpi")
    public void thaiNagsUpright() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("th-nags-upright", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiStartupFull() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        check("th-startup-full", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiStartupSeatSwitch() throws Exception {
        twoApps();
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, Seats.HEAT_HIGH).putInt(NagService.KEY_SEAT_PASS, Seats.FAN_LOW)
                .putBoolean(NagService.KEY_SEAT_OCCUPANCY, true).putBoolean(NagService.KEY_KEEP_WIFI, true)
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20)
                .putInt(NagService.KEY_SUNSHADE_PCT, 50).commit();
        check("th-startup-seat-switch", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiTripsParked() throws Exception {
        tripsParkedAfter46kmScene();
        check("th-trips-parked-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiTripsDriving() throws Exception {
        store(history());
        driving(88.4f, 95, 15.9f, 96, 76, 318);
        check("th-trips-driving-1h35", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "th-w720dp-h1164dp-port-hdpi")
    public void thaiTripsUpright() throws Exception {
        tripsParkedAfter46kmScene();
        check("th-trips-upright-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiCharging() throws Exception {
        store(history());
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        check("th-charging", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiHealthTested() throws Exception {
        testedScene();
        check("th-health-tested", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiHealthNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        check("th-health-no-test", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiHealthSheets() throws Exception {
        restSheets("th-");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    @Config(qualifiers = "th-w720dp-h1164dp-port-hdpi")
    public void thaiSheetsUpright() throws Exception {
        everySheet("th-upright-");
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void thaiLanguageSheet() throws Exception {
        List<TextView> shown = sheet("th-language-sheet", MainActivity.TAB_NAGS, "languages");
        if (!shows(shown, "ภาษาของรถ")) fail("th-language-sheet: not in Thai");
        if (!shows(shown, "English") || !shows(shown, "Polski")) fail("th-language-sheet: a language row is missing");
    }

    // ---- German: long compound words, every page must still fit.

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanTripsParked() throws Exception {
        tripsParkedAfter46kmScene();
        check("de-trips-parked-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanTripsDriving() throws Exception {
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        check("de-trips-driving-10.8km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void germanTripsUpright() throws Exception {
        tripsParkedAfter46kmScene();
        check("de-trips-upright-46.5km", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanLanguageSheet() throws Exception {
        List<TextView> shown = sheet("de-language-sheet", MainActivity.TAB_NAGS, "languages");
        if (!shows(shown, "Sprache des Autos")) fail("de-language-sheet: not in German");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanNagsAllSet() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        List<TextView> shown = check("de-nags-all-set", MainActivity.TAB_NAGS);
        if (!shows(shown, "Alles erledigt") || !shows(shown, "Notbremsassistent")) fail("de-nags-all-set: headline or last row missing");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanNagsBackOn() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        List<TextView> shown = check("de-nags-back-on", MainActivity.TAB_NAGS);
        if (!shows(shown, "2 wieder an") || !shows(shown, "Jetzt ausschalten")) {
            fail("de-nags-back-on: the headline or the button is missing");
        }
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanNagsNothingKept() throws Exception {
        keep();
        carSays(1, 3, 1, 1, 1, 1, 1);
        check("de-nags-nothing-kept", MainActivity.TAB_NAGS);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanDriversNags() throws Exception {
        twoDrivers();
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        List<TextView> shown = check("de-drivers-nags", MainActivity.TAB_NAGS);
        if (!shows(shown, "EINSTELLUNGEN: JASO")) fail("de-drivers-nags: whose settings isn't shown");
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void germanNagsUpright() throws Exception {
        keep(NagService.NAG_DMS, NagService.NAG_CPD, NagService.NAG_ELKA);
        carSays(0, 3, 1, 1, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        check("de-nags-upright", MainActivity.TAB_NAGS);
    }

    /** Every Start-up row (seats on Auto, rear seats and wheel, sunshade, two apps). */
    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanStartupFull() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        List<TextView> shown = check("de-startup-full", MainActivity.TAB_START);
        if (!shows(shown, "Sonnenschutz") || !shows(shown, "Öffnet unter 20°C")) fail("de-startup-full: the sunshade row is missing");
        if (!shows(shown, "Jetzt testen")) fail("de-startup-full: no Try it now");
    }

    /** The longest words the Start-up page gets: the seat switch, a part-open sunshade, Keep Wi-Fi on. */
    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanStartupSeatSwitch() throws Exception {
        twoApps();
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, Seats.HEAT_HIGH).putInt(NagService.KEY_SEAT_PASS, Seats.FAN_LOW)
                .putBoolean(NagService.KEY_SEAT_OCCUPANCY, true).putBoolean(NagService.KEY_KEEP_WIFI, true)
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20)
                .putInt(NagService.KEY_SUNSHADE_PCT, 50).commit();
        List<TextView> shown = check("de-startup-seat-switch", MainActivity.TAB_START);
        if (!shows(shown, "WLAN anlassen")) fail("de-startup-seat-switch: Keep Wi-Fi on isn't on the screen without scrolling");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanDriversStartup() throws Exception {
        twoDrivers();
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        List<TextView> shown = check("de-drivers-startup", MainActivity.TAB_START);
        if (!shows(shown, "ALLE FAHRER")) fail("de-drivers-startup: labels missing");
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void germanStartupUpright() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        check("de-startup-upright", MainActivity.TAB_START);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanChargingParked() throws Exception {
        store(history());
        testedScene();
        check("de-charging-parked", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanChargingLive() throws Exception {
        List<Trips.Trip> l = history();
        l.get(l.size() - 1).batEnd = 39.7f;
        store(l);
        testedScene();
        NagService.live = car(false, 0f, 0, 0f, 62, 335, 5642.3f, 1012f);
        NagService.live.bat = 50.2f;
        NagService.plugged = true;
        NagService.chargeKw = 6.8f;
        NagService.chargeRestMin = 277;
        check("de-charging-live", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void germanChargingUpright() throws Exception {
        store(history());
        testedScene();
        check("de-charging-upright", MainActivity.TAB_BATTERY);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanHealthTested() throws Exception {
        testedScene();
        List<TextView> shown = check("de-health-tested", MainActivity.TAB_HEALTH);
        if (!exactly(shown, "SOH")) fail("de-health-tested: the heading isn't SOH (#88)");
        if (!exactly(shown, "100") || !shows(shown, "Gesund") || !shows(shown, "Getestet")) {
            fail("de-health-tested: the figure, the verdict or the test date isn't on the screen");
        }
        // the date and the grey line under the page were left in English ("8 Dec 2026", "Since new:")
        if (!matches(shown, "Getestet am \\d+\\. (Jan|Feb|Mär|Apr|Mai|Jun|Jul|Aug|Sep|Okt|Nov|Dez) \\d{4}.*")
                || !shows(shown, "Seit Neu: ") || shows(shown, "Since new")) {
            fail("de-health-tested: the test date or the since-new line isn't in German");
        }
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanHealthNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        List<TextView> shown = check("de-health-no-test", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Noch nicht getestet") || !shows(shown, "Jetzt bei 76%")) fail("de-health-no-test: no steps");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanHealthShared() throws Exception {
        testedScene();
        long end = at(3, 7, 37);
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(Share.KEY_SENT, end + ":81.4")
                .putString(Share.KEY_REPLY, "{\"ok\":true,\"shared\":64,\"min_results\":20,\"band\":{\"pack_kwh\":82.56,"
                        + "\"from_km\":0,\"to_km\":20000,\"results\":31,\"enough\":true,\"low\":96.1,\"mid\":98,\"high\":99.6}}")
                .commit();
        List<TextView> shown = check("de-health-shared", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Nicht mehr teilen")) fail("de-health-shared: Stop sharing is missing");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanHealthBelowWarranty() throws Exception {
        long low = at(4, 20, 5), end = at(3, 7, 37);
        batteryTest(Trips.TestRun.DONE + "\t" + low + "\t" + low + "\t" + end + "\t8\t100\t4.5\t148200.0\t56.0\t56.2\t\t148200.0");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(BatteryScreen.KEY_PACK, 1).commit();
        NagService.live = car(false, 0f, 0, 0f, 76, 240, 148260.3f, 27800f);
        List<TextView> shown = check("de-health-below-warranty", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Unter BYDs Garantiegrenze")) fail("de-health-below-warranty: no verdict");
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void germanHealthUpright() throws Exception {
        testedScene();
        check("de-health-upright", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void germanHealthUprightNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        check("de-health-upright-no-test", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanAboutSheet() throws Exception {
        List<TextView> shown = sheet("de-about-sheet", MainActivity.TAB_NAGS, "about");
        if (!shows(shown, "Akkutest-Ergebnisse teilen") || !shows(shown, "Update suchen")
                || !shows(shown, "Testversionen einbeziehen")) {
            fail("de-about-sheet: a switch or a button isn't on the screen without scrolling");
        }
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanQuickSheet() throws Exception {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        List<TextView> shown = sheet("de-quick-sheet", MainActivity.TAB_NAGS, "quickDialog");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        if (!shows(shown, "Schnelltaste anzeigen") || !shows(shown, "Kindererkennung")) {
            fail("de-quick-sheet: the switch or the last nag isn't on the screen without scrolling");
        }
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanQuickSheetNotSetUp() throws Exception {
        List<TextView> shown = sheet("de-quick-sheet-not-set-up", MainActivity.TAB_NAGS, "quickDialog");
        if (!shows(shown, "Einrichten") || !shows(shown, "Kindererkennung")) {
            fail("de-quick-sheet-not-set-up: Set up or the last nag isn't on the screen without scrolling");
        }
    }

    /** The seats boxes: Auto seats, rear seats and wheel, and moving the driver's seat. */
    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanAutoSheet() throws Exception {
        autoSeats();
        NagService.outsideTemp = 21f;
        sheet("de-auto-sheet", MainActivity.TAB_START, "autoDialog");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanExtrasSheet() throws Exception {
        rearAndWheel();
        List<TextView> shown = sheet("de-rear-wheel-sheet", MainActivity.TAB_START, "extrasDialog");
        if (!shows(shown, "Hinten links") || !shows(shown, "Lenkrad") || !shows(shown, "Fertig")) {
            fail("de-rear-wheel-sheet: a row or Done is missing");
        }
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanSeatMemorySheet() throws Exception {
        sheet("de-seat-memory-sheet", MainActivity.TAB_START, "memoryDialog");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanDriversSeatMemory() throws Exception {
        twoDrivers();
        List<TextView> shown = sheet("de-drivers-seat-memory", MainActivity.TAB_START, "memoryDialog");
        if (!shows(shown, "Sitz von Jaso") || !shows(shown, "Sitz von Jess")) fail("de-drivers-seat-memory: whose seat isn't shown");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanSunshadeSheet() throws Exception {
        NagService.outsideTemp = 18f;
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        List<TextView> shown = sheet("de-sunshade-sheet", MainActivity.TAB_START, "sunshadeDialog");
        if (!shows(shown, "Wenn kühl") || !shows(shown, "Jetzt öffnen")) fail("de-sunshade-sheet: a choice or a button is missing");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanDriverSheet() throws Exception {
        twoDrivers();
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        List<TextView> shown = sheet("de-driver-sheet", MainActivity.TAB_NAGS, "driverSetupSheet");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        if (!shows(shown, "Jaso") || !shows(shown, "Jess") || !shows(shown, "POSITION 2") || !shows(shown, Words.t("main_start_box"))
                || !shows(shown, Words.t("main_driver_button")) || !shows(shown, Words.t("main_button_home"))) {
            fail("de-driver-sheet: a driver, the box at start or the driver button row is missing");
        }
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanDriverSheetOne() throws Exception {
        List<TextView> shown = sheet("de-driver-sheet-one", MainActivity.TAB_NAGS, "driverSheet");
        if (!shows(shown, "Fahrer hinzufügen")) fail("de-driver-sheet-one: no Add driver");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanAddDriverSheet() throws Exception {
        List<TextView> shown = sheet("de-add-driver-sheet", MainActivity.TAB_NAGS, "addDriverSheet");
        if (!shows(shown, "NEUER FAHRER") || !shows(shown, "Fahrer hinzufügen")) fail("de-add-driver-sheet: field or button missing");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanEditDriversSheet() throws Exception {
        twoDrivers();
        List<TextView> shown = sheet("de-driver-setup-sheet", MainActivity.TAB_NAGS, "driverSetupSheet");
        if (!shows(shown, "Jess entfernen") || !shows(shown, "Speichern")) fail("de-driver-setup-sheet: buttons missing");
        if (shows(shown, "Fahrgefühl")) fail("de-driver-setup-sheet: Driving feel is back (it's on the driver page)");
        shown = sheet("de-driving-feel-sheet", MainActivity.TAB_NAGS, "drivingFeelSheet");
        if (!shows(shown, "Fahrmodus") || !shows(shown, "Rekuperation")) fail("de-driving-feel-sheet: Drive mode or Regen missing");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanPricesSheet() throws Exception {
        store(history());
        testedScene();
        List<TextView> shown = sheet("de-prices-sheet", MainActivity.TAB_BATTERY, "pricesDialog");
        if (!shows(shown, "Deine Preise") || !shows(shown, "Speichern")) fail("de-prices-sheet: title or Save missing");
        // Typed the way the hint shows it ("ca. 7,4"): the field used to drop the comma, so it
        // went in as 74 and was saved as 30 L/100 km. A second comma or point is still refused.
        android.widget.EditText l100 = field(org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView(), "12.0");
        if (l100 == null) fail("de-prices-sheet: the L/100 km field isn't there");
        l100.getText().clear();
        l100.getText().append("7,4").append(",").append(".5");
        if (!"7,4".contentEquals(l100.getText())) fail("de-prices-sheet: typing 7,4 left \"" + l100.getText() + "\" in the field");
        for (TextView t : shown) if ("Speichern".contentEquals(t.getText())) t.performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        int saved = app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getInt(BatteryScreen.KEY_L100, -1);
        if (saved != 74) fail("de-prices-sheet: 7,4 L/100 km was saved as " + saved / 10f);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanShareSheet() throws Exception {
        testedScene();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(MainActivity.KEY_TAB, MainActivity.TAB_HEALTH).commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> page = new ArrayList<>();
        collect(a.getWindow().getDecorView(), page);
        for (TextView t : page) if ("Sehen, was geteilt wird".contentEquals(t.getText())) t.performClick();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        List<TextView> shown = drawDialog("de-share-sheet");
        if (!shows(shown, "Nicht teilen")) fail("de-share-sheet: Don't share is missing");
    }

    /** Sunshade (issue #12, PR #15): the row on a car with every other row too, and its box. */
    @Test
    public void startupSunshade() throws Exception {
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        List<TextView> shown = check("startup-sunshade", MainActivity.TAB_START);
        if (!shows(shown, "Sunshade") || !shows(shown, "Opens below 20°C")) {
            fail("startup-sunshade: the row or what's picked isn't on the screen without scrolling");
        }
    }

    /** Hot day start on, 33°C outside, a hot start that aired the windows this morning. */
    private void hotScene() {
        NagService.outsideTemp = 33f;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY, 7);
        cal.set(java.util.Calendar.MINUTE, 42);
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(NagService.KEY_HOT, true).putInt(NagService.KEY_HOT_ABOVE, 28)
                .putLong(NagService.KEY_HOT_LAST_AT, cal.getTimeInMillis()).putInt(NagService.KEY_HOT_LAST_TEMP, 33)
                .putBoolean(NagService.KEY_HOT_LAST_AIRED, true).commit();
    }

    /** Hot day start (#41): the row and its box, on a car with a sunshade but no rear seat heat
     *  or heated wheel (the owner's AU Premium). A car with those too gets the row just below
     *  the fold (the page scrolls): the Seats card was full already. */
    @Test
    public void startupHot() throws Exception {
        autoSeats();
        twoApps();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        hotScene();
        List<TextView> shown = check("startup-hot", MainActivity.TAB_START);
        if (!shows(shown, "Hot day start") || !shows(shown, "Above 28°C")) {
            fail("startup-hot: the row or what's picked isn't on the screen without scrolling");
        }
        List<TextView> box = sheet("hot-sheet-on", MainActivity.TAB_START, "hotDialog");
        if (!shows(box, "Back to") || !shows(box, "25%") || !shows(box, "Leave open 1 min") || !shows(box, "When hot")) fail("hot-sheet-on: a control is missing");
        // the "Last ran" line sits just below the fold since the windows % and Back to choices
        // came in (14 Dec 2026, owner's ask); it's a scroll away, the controls are all on screen
        if (!shows(box, "Driving off")) fail("hot-sheet-on: the Driving off row is below the fold");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void polishHotSheet() throws Exception {
        hotScene();
        List<TextView> shown = sheet("pl-hot-sheet", MainActivity.TAB_START, "hotDialog");
        if (!shows(shown, "Gdy gorąco") || !shows(shown, "Potem") || !shows(shown, "Szyby")) fail("pl-hot-sheet: a control is missing");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void germanHotSheet() throws Exception {
        hotScene();
        List<TextView> shown = sheet("de-hot-sheet", MainActivity.TAB_START, "hotDialog");
        if (!shows(shown, "Wenn heiß") || !shows(shown, "Danach") || !shows(shown, "Fenster")) fail("de-hot-sheet: a control is missing");
    }

    /** #77 / PR #78: a background app set, and a second one: both rows, both names, fitting. */
    @Test
    public void startupTwoBackgroundApps() throws Exception { twoBackgroundApps("startup-two-background"); }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void startupTwoBackgroundAppsDe() throws Exception { twoBackgroundApps("de-startup-two-background"); }

    private void twoBackgroundApps(String scene) throws Exception {
        Lang.apply(app());
        installed("com.spotify.music/com.spotify.music.MainActivity", "Spotify");
        installed("com.mapfactor.navigator/com.mapfactor.navigator.Navigator", "Navigator");
        List<TextView> shown = check(scene + "-one", MainActivity.TAB_START);
        if (shows(shown, Words.t("start_background_app_2"))) fail(scene + ": a second background app row with no first one");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(AutoOpen.KEY_MEDIA, "com.spotify.music/com.spotify.music.MainActivity").commit();
        shown = check(scene + "-first", MainActivity.TAB_START);
        if (!shows(shown, Words.t("start_background_app_2"))) fail(scene + ": no second background app row with a first one set");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(AutoOpen.KEY_MEDIA_2, "com.mapfactor.navigator/com.mapfactor.navigator.Navigator").commit();
        shown = check(scene, MainActivity.TAB_START);
        if (!shows(shown, "Spotify") || !shows(shown, "Navigator")) fail(scene + ": the two background apps aren't both named");
    }

    /** "Only when someone's in it" on with plain picks (no Auto line), a part-open sunshade and
     *  Keep Wi-Fi on, on a car with every row: the longest words the page gets (#17, #18). */
    @Test
    public void startupSeatSwitch() throws Exception {
        twoApps();
        rearAndWheel();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SEAT_DRIVER, Seats.HEAT_HIGH).putInt(NagService.KEY_SEAT_PASS, Seats.FAN_LOW)
                .putBoolean(NagService.KEY_SEAT_OCCUPANCY, true).putBoolean(NagService.KEY_KEEP_WIFI, true)
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20)
                .putInt(NagService.KEY_SUNSHADE_PCT, 50).commit();
        List<TextView> shown = check("startup-seat-switch", MainActivity.TAB_START);
        if (!shows(shown, "Only when someone's in it")
                || !shows(shown, "Switched on at each start. The passenger's goes on and off with whoever's in it.")) {
            fail("startup-seat-switch: the switch or the line saying what it does isn't on the screen");
        }
        if (!shows(shown, "Opens to 50% below 20°C")) fail("startup-seat-switch: the sunshade row doesn't say how far");
        if (!shows(shown, "Keep Wi-Fi on") || !shows(shown, "Back on when CarPlay or Android Auto turns it off.")) {
            fail("startup-seat-switch: Keep Wi-Fi on isn't on the screen without scrolling");
        }
    }

    @Test
    public void sunshadeSheet() throws Exception {
        NagService.outsideTemp = 18f;
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(NagService.KEY_SUNSHADE, Sunshade.COOL).putInt(NagService.KEY_SUNSHADE_BELOW, 20).commit();
        List<TextView> shown = sheet("sunshade-sheet", MainActivity.TAB_START, "sunshadeDialog");
        if (!shows(shown, "Always") || !shows(shown, "When cool") || !shows(shown, "Open below") || !shows(shown, "20°C")
                || !shows(shown, "It's 18°C outside (under 20°C), so the sunshade opens at start.")
                || !shows(shown, "Open now") || !shows(shown, "Done")) {
            fail("sunshade-sheet: a choice, the temperature or a button is missing");
        }
    }

    @Test
    public void sunshadeSheetOff() throws Exception {
        List<TextView> shown = sheet("sunshade-sheet-off", MainActivity.TAB_START, "sunshadeDialog");
        if (!shows(shown, "Left alone at start.") || shows(shown, "Open below")) {
            fail("sunshade-sheet-off: wrong words for Off, or the temperature shows with nothing to set");
        }
    }

    /** A battery under BYD's warranty level: the widest verdict, the knob near the left. */
    @Test
    public void healthBelowWarranty() throws Exception {
        long low = at(4, 20, 5), end = at(3, 7, 37);
        batteryTest(Trips.TestRun.DONE + "\t" + low + "\t" + low + "\t" + end + "\t8\t100\t4.5\t148200.0\t56.0\t56.2\t\t148200.0");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(BatteryScreen.KEY_PACK, 1).commit();
        NagService.live = car(false, 0f, 0, 0f, 76, 240, 148260.3f, 27800f);
        List<TextView> shown = check("health-below-warranty", MainActivity.TAB_HEALTH);
        if (!shows(shown, "Below BYD's warranty level")) fail("health-below-warranty: no verdict");
    }

    /** Low enough to start: the Start button is live. */
    @Test
    public void healthReadyToTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 8, 31, 5642.3f, 1012f);
        NagService.live.bat = 6.8f;
        List<TextView> shown = check("health-ready", MainActivity.TAB_HEALTH);
        if (!shows(shown, "low enough")) fail("health-ready: doesn't say the battery is low enough");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void healthUpright() throws Exception {
        testedScene();
        check("health-upright", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void healthUprightNoTest() throws Exception {
        batteryTest(null);
        NagService.live = car(false, 0f, 0, 0f, 76, 412, 5642.3f, 1012f);
        check("health-upright-no-test", MainActivity.TAB_HEALTH);
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void chargingUpright() throws Exception {
        store(history());
        testedScene();
        check("charging-upright", MainActivity.TAB_BATTERY);
    }

    // ---- Driver profiles

    /** Two drivers set up, the second (Jess, two safety systems kept off) not driving. */
    private static void twoDrivers() {
        Drivers.add(app(), "Jaso", "Jess");
        app().getSharedPreferences(Drivers.STORE + 2, Context.MODE_PRIVATE).edit()
                .putBoolean("aeb_off", true).putBoolean("elka_off", true).commit();
    }

    /** Driver page (#67): a second driver added from this version on gets lights, HUD and
     *  temperature that follow the driver. A car that already had two drivers keeps what it had
     *  (off unless switched on): an update never changes the car by itself. */
    @Test
    public void newSecondDriverFollowsExistingSetupsDont() {
        Context c = app();
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(Drivers.KEY_COUNT, 2).commit();
        if (Drivers.ambientSync(c) || Drivers.hudSync(c) || Drivers.tempSync(c)) fail("an existing two-driver car was switched to following");
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(Drivers.KEY_COUNT, 1).commit();
        Drivers.add(c, "Jaso", "Jess");
        if (!Drivers.ambientSync(c) || !Drivers.hudSync(c) || !Drivers.tempSync(c)) {
            fail("a new second driver should follow: lights " + Drivers.ambientSync(c) + " hud " + Drivers.hudSync(c) + " temp " + Drivers.tempSync(c));
        }
    }

    /** Each driver's own light colour as the car numbers it. A reading the car didn't give (0,
     *  out of range) is never kept: it would send a made-up colour at the next switch. */
    @Test
    public void lightColourPerDriverKeepsOnlyRealReadings() {
        Context c = app();
        Drivers.add(c, "Jaso", "Jess");
        if (Drivers.ambientColour(c, 2) != 0) fail("a new driver has a light colour: " + Drivers.ambientColour(c, 2));
        Drivers.saveAmbientColour(c, 2, 36);
        Drivers.saveAmbientColour(c, 2, 0);
        Drivers.saveAmbientColour(c, 2, 200);
        Drivers.saveAmbientColour(c, 2, Integer.MIN_VALUE);
        if (Drivers.ambientColour(c, 2) != 36) fail("a non-reading replaced the kept colour: " + Drivers.ambientColour(c, 2));
    }

    /** Removing driver 2 forgets their lights, temperature and HUD too, so someone added later
     *  doesn't start with them. */
    @Test
    public void removedDriversLightsTempHudAreForgotten() {
        Context c = app();
        Drivers.add(c, "Jaso", "Jess");
        Drivers.saveAmbientColour(c, 2, 108);
        Drivers.saveAmbientBright(c, 2, 5);
        Drivers.saveTemp(c, 2, 25);
        Drivers.saveHud(c, 2, new int[]{14, 3});
        Drivers.saveAmbientColour(c, 1, 12);
        NagService.removeSecondDriver(c);
        Drivers.add(c, "Jaso", "Sam");
        if (Drivers.ambientColour(c, 2) != 0 || Drivers.ambientBright(c, 2) != 0 || Drivers.temp(c, 2) != 0 || Drivers.hud(c, 2) != null) {
            fail("the new driver 2 got the removed driver's: colour " + Drivers.ambientColour(c, 2) + " bright " + Drivers.ambientBright(c, 2)
                    + " temp " + Drivers.temp(c, 2) + " hud " + java.util.Arrays.toString(Drivers.hud(c, 2)));
        }
        if (Drivers.ambientColour(c, 1) != 12) fail("driver 1's light colour went with driver 2");
    }

    /** Driver page: a change on the other driver's page is kept for them and nothing is sent
     *  (the car is the driver at the wheel's). The answer says so. */
    @Test
    public void driverPageOtherDriversChangeIsKeptNotSent() {
        Context c = app();
        Drivers.add(c, "Jaso", "Jess");
        final int[] got = new int[4];
        NagService.driverTemp(c, 2, 24, r -> got[0] = r);
        NagService.driverHud(c, 2, 14, 3, r -> got[1] = r);
        NagService.driverLights(c, 2, 108, 0, r -> got[2] = r);
        NagService.driverLights(c, 2, 0, 5, r -> got[3] = r);
        ShadowLooper.idleMainLooper();
        for (int r : got) if (r != DriverPage.KEPT) fail("other driver's change: answer " + r + ", want KEPT");
        if (Drivers.temp(c, 2) != 24 || Drivers.ambientColour(c, 2) != 108 || Drivers.ambientBright(c, 2) != 5
                || Drivers.hud(c, 2) == null || Drivers.hud(c, 2)[0] != 14) fail("other driver's change wasn't kept");
    }

    /** The driver at the wheel's change with the car connection down: "no car", and nothing is
     *  kept as theirs (the car never had it). */
    @Test
    public void driverPageNoCarSaysSoAndKeepsNothing() {
        Context c = app();
        Drivers.add(c, "Jaso", "Jess");
        final int[] got = new int[3];
        NagService.driverTemp(c, 1, 24, r -> got[0] = r);
        NagService.driverHud(c, 1, 14, 3, r -> got[1] = r);
        NagService.driverLights(c, 1, 108, 0, r -> got[2] = r);
        ShadowLooper.idleMainLooper();
        for (int r : got) if (r != DriverPage.NO_CAR) fail("no car: answer " + r + ", want NO_CAR");
        if (Drivers.temp(c, 1) != 0 || Drivers.ambientColour(c, 1) != 0 || Drivers.hud(c, 1) != null) fail("kept a change the car never got");
    }

    // ---- The driver page (#67): one screen per driver, every control in its tile

    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void driverPage() throws Exception {
        driverPageScenes("driver-page", false);
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void driverPageUpright() throws Exception {
        driverPageScenes("driver-page-upright", false);
    }

    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void driverPageShark() throws Exception {
        Trips.setCar(CarModel.SHARK_6);
        try {
            driverPageScenes("driver-page-shark", false);
        } finally {
            Trips.setCar(CarModel.SEALION_7);
        }
    }

    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void driverPageEveryLanguage() throws Exception {
        driverPageScenes("driver-page", true);
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void driverPageUprightEveryLanguage() throws Exception {
        driverPageScenes("driver-page-upright", true);
    }

    private void driverPageScenes(String scene, boolean languages) throws Exception {
        twoDrivers();
        Context c = app();
        Drivers.saveTemp(c, 2, 23);
        Drivers.saveAmbientColour(c, 2, 108);
        Drivers.saveAmbientBright(c, 2, 6);
        Drivers.setDrivePick(c, 1, NagService.KEY_DRIVE_MODE, 2);
        Drivers.setDrivePick(c, 1, NagService.KEY_REGEN, 2);
        Drivers.setDrivePick(c, 2, NagService.KEY_DRIVE_MODE, 3);
        Drivers.setPhone(c, 1, "AA:BB:CC:00:11:01", "Pixel 8");
        Drivers.setPhoneSync(c, true);
        boolean shark = Trips.CAR == CarModel.SHARK_6;
        String[] langs = languages ? new String[]{"en", "de", "fr", "es", "it", "pl", "ms", "th"} : new String[]{"en"};
        try {
            for (String lang : langs) {
                Lang.pick(c, lang);
                String tag = scene + (languages ? "-" + lang : "");
                // Jaso at the wheel, the car read: its values show
                NagService.CarNow now = new NagService.CarNow();
                now.colour = 12;
                now.bright = 4;
                now.temp = 21;
                now.hud = new int[]{8, 11};
                List<TextView> shown = driverPageAt(tag + "-jaso", 1, now);
                if (lang.equals("en")) {
                    must(tag + "-jaso", shown, "Jaso's settings", "DRIVING NOW", "21°", "\u22123", "11", "Eco", "High", "Pixel 8",
                            "Cabin light", "More colours");
                    if (!shark) must(tag + "-jaso", shown, "Save seat");
                    if (shark && exactly(shown, "Seat")) fail(tag + ": a Seat tile on a car without seat memory");
                }
                // the car gave nothing: "No reading", never 0 or a kept value passed off as the car's
                shown = driverPageAt(tag + "-no-reading", 1, new NagService.CarNow());
                if (lang.equals("en")) {
                    if (count(shown, "No reading") < 3) fail(tag + "-no-reading: temperature, HUD and lights should each say No reading");
                    if (shows(shown, "0°")) fail(tag + "-no-reading: shows 0°");
                }
                // no car connection at all
                shown = driverPageAt(tag + "-no-car", 1, null);
                // Jess's page while Jaso drives: what's kept for her
                shown = driverPageAt(tag + "-jess", 2, now);
                if (lang.equals("en")) {
                    must(tag + "-jess", shown, "Jess's settings", "WHEN JESS DRIVES NEXT", "23°", "Not kept yet", "Sport", "No phone");
                    if (shows(shown, "21°")) fail(tag + "-jess: shows the car's temperature on Jess's page");
                    if (!shark) must(tag + "-jess", shown, "Jess saves it from the driver's seat");
                }
            }
            if (!problems.isEmpty()) fail(String.join("\n", problems));
        } finally {
            Lang.pick(c, null);
        }
    }

    /** Car test 25 Dec: taps felt slow and quick ones were lost (HUD 10, 10, 11). Two quick taps
     *  on Warmer show 23° at once, before the car has answered either. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void driverPageQuickTapsShowAtOnce() throws Exception {
        twoDrivers();
        NagService.CarNow now = new NagService.CarNow();
        now.temp = 21;
        now.hud = new int[]{10, 11};
        driverPageAt("driver-page-quick-taps-before", 1, now);
        View decor = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        View warmer = described(decor, "Warmer");
        if (warmer == null) fail("no Warmer button");
        warmer.performClick();
        described(decor, "Warmer").performClick();   // the page is redrawn after each tap
        List<TextView> shown = new ArrayList<>();
        layOut(decor);
        collect(decor, shown);
        if (!exactly(shown, "23°")) fail("two quick taps from 21° don't show 23° at once");
        described(decor, "Higher").performClick();
        described(decor, "Higher").performClick();
        shown.clear();
        layOut(decor);
        collect(decor, shown);
        if (!exactly(shown, "+1")) fail("two quick HUD taps from 0 don't show +1 at once");
    }

    /** Lay the window out now, without running the main looper (that would deliver answers). */
    private static void layOut(View decor) {
        decor.measure(View.MeasureSpec.makeMeasureSpec(decor.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(decor.getHeight(), View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, decor.getWidth(), decor.getHeight());
    }

    /** The view with this spoken name, wherever it is. */
    private static View described(View v, String name) {
        if (name.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = described(g.getChildAt(i), name);
                if (f != null) return f;
            }
        }
        return null;
    }

    /** Opens the page on driver n's tab with these car readings and draws it. */
    private List<TextView> driverPageAt(String name, int n, NagService.CarNow now) throws Exception {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(MainActivity.KEY_TAB, MainActivity.TAB_NAGS).commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        DriverScreen d = a.driverPage();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        d.show(n, now);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        driverPage = d;
        return draw(name);
    }

    /** The page driverPageAt opened last. */
    private DriverScreen driverPage;

    // ---- The header's line after a change (owner, 25 Dec: "The car took it" read as odd)

    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void driverPageSaysNothingWhenTheCarTookIt() throws Exception {
        driverPageAnswers("driver-page-answer");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void driverPageSaysNothingWhenTheCarTookItUpright() throws Exception {
        driverPageAnswers("driver-page-answer-upright");
    }

    /** A change the car took says nothing in the header, and the line an earlier change left
     *  there goes: the header is back to what it showed before (nothing, or the safety systems
     *  this driver keeps off). A change that didn't go in, that the car didn't read back, or
     *  that was kept for the other driver still says so. */
    private void driverPageAnswers(String scene) throws Exception {
        twoDrivers();
        NagService.CarNow now = new NagService.CarNow();
        now.colour = 12;
        now.bright = 4;
        now.temp = 21;
        now.hud = new int[]{8, 11};
        // in English, said outright: an earlier scene's language can still be in Words until a page is built
        String temp = "Temperature", hud = "Head-up display", safety = "Emergency lane keeping and emergency braking off";
        // Jaso at the wheel. There is no car in this test, so a real tap is answered "no car"
        List<TextView> shown = driverPageAt(scene + "-before", 1, now);
        if (headerLine(shown, temp, hud) != null) fail(scene + "-before: the header says \"" + headerLine(shown, temp, hud) + "\" before any change");
        View decor = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        described(decor, "Warmer").performClick();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        shown = draw(scene + "-no-car");
        must(scene + "-no-car", shown, temp + ": The car isn't answering yet. Try again in a moment");
        // the car's own answers, handed in
        driverPage.answered(hud, DriverPage.DIDNT_TAKE, new DriverPage.Pending());
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        shown = draw(scene + "-didnt-take");
        must(scene + "-didnt-take", shown, hud + ": The car didn't take it");
        if (shows(shown, temp + ":")) fail(scene + "-didnt-take: the line of the change before is still there");
        driverPage.answered(hud, DriverPage.NOT_READ, new DriverPage.Pending());
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        shown = draw(scene + "-not-read");
        must(scene + "-not-read", shown, hud + ": Sent. The car didn't say if it took it");
        driverPage.answered(hud, DriverPage.TOOK, new DriverPage.Pending());
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        shown = draw(scene + "-took");
        if (headerLine(shown, temp, hud) != null) fail(scene + "-took: the car took it and the header says \"" + headerLine(shown, temp, hud) + "\"");
        // Jess's page while Jaso drives: her change is kept, and says so; a shared setting the
        // car took brings back the line that names what she keeps off
        shown = driverPageAt(scene + "-jess-before", 2, now);
        must(scene + "-jess-before", shown, safety);
        decor = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        described(decor, "Warmer").performClick();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        shown = draw(scene + "-jess-kept");
        must(scene + "-jess-kept", shown, temp + ": Kept for Jess: set when Jess drives");
        if (shows(shown, safety)) fail(scene + "-jess-kept: two lines in the header at once");
        driverPage.answered(hud, DriverPage.TOOK, new DriverPage.Pending());
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        shown = draw(scene + "-jess-took");
        if (headerLine(shown, temp, hud) != null) fail(scene + "-jess-took: the car took it and the header says \"" + headerLine(shown, temp, hud) + "\"");
        must(scene + "-jess-took", shown, safety);
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    /** The header's line about a change ("Temperature: ...", "HUD: ..."), or null when there
     *  is none. Anything saying the car took it, or a null put into words, counts as one. */
    private static String headerLine(List<TextView> shown, String... whats) {
        for (TextView t : shown) {
            String s = t.getText().toString();
            for (String w : whats) if (s.startsWith(w + ":")) return s;
            if (s.contains("took it") || s.contains("null")) return s;
        }
        return null;
    }

    private static void must(String scene, List<TextView> shown, String... words) {
        for (String w : words) if (!shows(shown, w)) fail(scene + ": no \"" + w + "\"");
    }

    private static int count(List<TextView> shown, String text) {
        int n = 0;
        for (TextView t : shown) if (t.getText().toString().equals(text)) n++;
        return n;
    }

    /** #50: the second driver is removed and someone else is added later. The new driver 2 must
     *  not get the removed driver's phone (the car would connect a stranger's phone for them);
     *  driver 1's stays. */
    @Test
    public void removedDriversPhoneIsForgotten() {
        Context c = app();
        try {
            Drivers.add(c, "Jaso", "Jess");
            Drivers.setPhone(c, 1, "AA:BB:CC:00:11:01", "Phone One");
            Drivers.setPhone(c, 2, "AA:BB:CC:00:22:02", "Phone Two");
            NagService.removeSecondDriver(c);
            Drivers.add(c, "Jaso", "Sam");
            if (Drivers.phoneMac(c, 2) != null) fail("the new driver 2 got the removed driver's phone: " + Drivers.phoneMac(c, 2));
            if (!"".equals(Drivers.phoneName(c, 2))) fail("the new driver 2 got the removed driver's phone name: " + Drivers.phoneName(c, 2));
            if (!"AA:BB:CC:00:11:01".equals(Drivers.phoneMac(c, 1)) || !"Phone One".equals(Drivers.phoneName(c, 1))) {
                fail("driver 1's phone was lost with driver 2: " + Drivers.phoneMac(c, 1));
            }
        } finally {
            NagService.removeSecondDriver(c);
            Drivers.setPhone(c, 1, null, null);
            Drivers.setPhone(c, 2, null, null);
        }
    }

    @Test
    public void driversNags() throws Exception {
        twoDrivers();
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        NagService.live = car(false, 0f, 0, 0f, 76, 312, 5642.3f, 1012f);
        List<TextView> shown = check("drivers-nags", MainActivity.TAB_NAGS);
        if (!shows(shown, "JASO'S SETTINGS") || !shows(shown, "Jaso")) fail("drivers-nags: whose settings isn't shown");
    }

    @Test
    public void driversStartup() throws Exception {
        twoDrivers();
        autoSeats();
        twoApps();
        NagService.outsideTemp = 21f;
        List<TextView> shown = check("drivers-startup", MainActivity.TAB_START);
        if (!shows(shown, "ALL DRIVERS") || !shows(shown, "JASO'S SETTINGS")) fail("drivers-startup: labels missing");
    }

    @Test
    public void driversTrips() throws Exception {
        twoDrivers();
        List<Trips.Trip> l = history();
        for (int i = 0; i < l.size(); i++) l.get(i).driver = i % 3 == 0 ? 2 : 1;
        store(l);
        NagService.live = car(false, 0, 0, 0, 49, 262, 12102.1f, 2239f);
        check("drivers-trips", MainActivity.TAB_TRIPS);
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void driversUpright() throws Exception {
        twoDrivers();
        keep(NagService.NAG_DMS, NagService.NAG_CPD);
        carSays(0, 3, 1, 0, 1, 1, 1);
        check("drivers-upright", MainActivity.TAB_NAGS);
    }

    /** Owner, 25 Dec: too many steps. With two drivers there's one set-up box (from the gear on
     *  the driver page): both names and colours, the driver button, the box at start, each
     *  driver's own lights / HUD / temperature, and Remove. Nothing the page itself has. */
    @Test
    public void driverSetupSheet() throws Exception {
        twoDrivers();
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        List<TextView> shown = sheet("driver-setup-sheet", MainActivity.TAB_NAGS, "driverSetupSheet");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        // landscape: the names, the box at start and the driver button are on screen without
        // scrolling; each driver's own cabin light / HUD / temperature scroll into view under them
        // (driverSheetStartBox, upright, sees those)
        must("driver-setup-sheet", shown, "Driver set-up", "POSITION 1", "POSITION 2", "Remove Jess", "Save",
                "Who's driving box at start", "Driver button", "Home only", "Always");
        // a new second driver has the box at start for 20 s and the driver button on the home
        // screen only: each lit (white) in its row
        for (TextView t : shown) {
            String w = t.getText().toString();
            if ((w.equals("20 s") || w.equals("Home only")) && !t.isSelected()) {
                fail("driver-setup-sheet: " + w + " isn't lit for a new second driver");
            }
            if ((w.equals("Off") || w.equals("Always") || w.equals("10 s")) && t.isSelected()) fail("driver-setup-sheet: " + w + " is lit too");
        }
        // drivers have no colour of their own any more: no colour dots to pick from
        View decor = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        for (String colour : new String[]{"Blue", "Teal", "Purple", "Pink", "Blue, chosen", "Pink, chosen"}) {
            if (described(decor, colour) != null) fail("driver-setup-sheet: a colour dot (" + colour + ") is still there");
        }
        for (String gone : new String[]{"Driving feel", "Follow the driver", "Edit drivers", "Driver settings"}) {
            if (shows(shown, gone)) fail("driver-setup-sheet: \"" + gone + "\" is back (doubles up the driver page)");
        }
    }

    /** Driver set-up in every language, both ways up: the two choices (box at start, driver
     *  button) with every choice's word whole, on screen without scrolling. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void driverSetupSheetEveryLanguage() throws Exception {
        driverSetupEveryLanguage("driver-setup");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void driverSetupSheetEveryLanguageUpright() throws Exception {
        driverSetupEveryLanguage("driver-setup-upright");
    }

    private void driverSetupEveryLanguage(String scene) throws Exception {
        twoDrivers();
        Context c = app();
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(c, lang);
                String tag = scene + "-" + lang;
                List<TextView> shown = open(tag, MainActivity.TAB_NAGS, "driverSetupSheet");
                for (String w : new String[]{Words.t("main_start_box"), Words.t("main_start_box_sub"), Words.t("main_driver_button"),
                        Words.t("main_driver_button_sub"), Words.t("off"), Words.f("main_secs", 60), Words.t("main_button_home"),
                        Words.t("main_button_always")}) {
                    if (!shows(shown, w)) problems.add(tag + ": no \"" + w + "\"");
                }
            }
        } finally {
            Lang.pick(c, null);
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    /** A car that already had two drivers before this version: the box at start stays as it
     *  was (off unless it was switched on, with the time that was picked), a driver button that
     *  was switched off stays off, and one that was on still shows over every app (Always)
     *  until Home only is picked: an update never moves it by itself. */
    @Test
    public void startBoxAndButtonKeepWhatExistingSetupsHad() {
        Context c = app();
        android.content.SharedPreferences p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        p.edit().putInt(Drivers.KEY_COUNT, 2).commit();
        if (Drivers.boxSecs(c) != 0) fail("an existing two-driver car got the box at start: " + Drivers.boxSecs(c));
        if (Drivers.buttonMode(c) != DriverStart.BUTTON_ALWAYS) fail("an existing driver button moved with the update: it showed over every app, and now reads " + Drivers.buttonMode(c));
        Drivers.setButtonMode(c, DriverStart.BUTTON_HOME);
        if (Drivers.buttonMode(c) != DriverStart.BUTTON_HOME) fail("Home only wasn't kept");
        p.edit().remove(Drivers.KEY_BUTTON_WHERE).commit();
        p.edit().putBoolean(Drivers.KEY_START_BOX, true).putInt(Drivers.KEY_START_BOX_SECS, 30).putBoolean(Drivers.KEY_BUTTON, false).commit();
        if (Drivers.boxSecs(c) != 30) fail("the box's 30 s wasn't kept: " + Drivers.boxSecs(c));
        if (Drivers.buttonMode(c) != DriverStart.BUTTON_OFF) fail("a driver button that was switched off came back");
        Drivers.setBoxSecs(c, 0);
        if (Drivers.startBox(c) || Drivers.boxSecs(c) != 0) fail("Off didn't switch the box off");
        Drivers.setBoxSecs(c, 60);
        if (Drivers.boxSecs(c) != 60) fail("60 s wasn't kept");
        p.edit().putInt(DriverOverlay.KEY_X, 700).putInt(DriverOverlay.KEY_Y, 900).commit();
        Drivers.setButtonMode(c, DriverStart.BUTTON_ALWAYS);
        if (Drivers.buttonMode(c) != DriverStart.BUTTON_ALWAYS || !p.contains(DriverOverlay.KEY_X)) fail("Always wasn't kept, or it forgot the button's spot");
        Drivers.setButtonMode(c, DriverStart.BUTTON_OFF);
        if (Drivers.buttonMode(c) != DriverStart.BUTTON_OFF || p.contains(DriverOverlay.KEY_X)) fail("Off didn't forget the button's spot (#76)");
        p.edit().putInt(Drivers.KEY_COUNT, 1).commit();
        if (Drivers.buttonMode(c) != DriverStart.BUTTON_OFF) fail("a driver button with one driver");
    }

    // ---- The Who's driving box (owner's prototype 2, 25 Dec): top centre over the car's
    // screen, a 64 dp close button, a bar that runs out, tiles that say what switching brings.

    private DriverOverlay overlay(final int[] picked) {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        return new DriverOverlay(app(), n -> picked[0] = n);
    }

    /** The box laid out on the whole screen, drawn, and its words. */
    private List<TextView> boxDrawn(DriverOverlay o, String scene) throws Exception {
        List<TextView> shown = new ArrayList<>();
        View v = o.boxView();
        if (v == null) {
            problems.add(scene + ": no Who's driving box");
            return shown;
        }
        android.util.DisplayMetrics dm = app().getResources().getDisplayMetrics();
        v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, dm.widthPixels, dm.heightPixels);
        collect(v, shown);
        textFits(scene, shown);
        snapshot(v, scene);
        return shown;
    }

    /** The first view whose spoken name starts with this. */
    private static View describedFrom(View v, String start) {
        if (v.getContentDescription() != null && v.getContentDescription().toString().startsWith(start)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = describedFrom(g.getChildAt(i), start);
                if (f != null) return f;
            }
        }
        return null;
    }

    /** #49: the bike rack mode kept on across starts: the orange bar at every start, in every
     *  language, words whole, and a tap on it switches the mode off. */
    @Test
    public void rackWarning() throws Exception {
        Context c = app();
        final int[] picked = {0};
        DriverOverlay o = overlay(picked);
        final boolean[] off = {false};
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(c, lang);
                String words = Words.t("rack_warn_on") + ": " + Words.t("rack_warn_quiet") + ", " + Words.t("rack_warn_rct");
                // drawn at once: on the test's clock a view's delayed hide runs at the next idle
                o.rackNotice(words, Words.t("rack_switch_off"), () -> off[0] = true);
                View v = o.chipView();
                String tag = "rack-warning-" + lang;
                if (v == null) {
                    problems.add(tag + ": no bar");
                    continue;
                }
                v.animate().cancel();
                v.setAlpha(1f);   // the bar fades in: drawn as it ends up
                v.setTranslationY(0f);
                android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
                v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.AT_MOST),
                        View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST));
                v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
                // the bar isn't in a window the test can see, so its words are checked here:
                // each one laid out, on no more lines than it allows, nothing cut
                List<TextView> shown = new ArrayList<>();
                allText(v, shown);
                for (TextView w : shown) {
                    android.text.Layout l = w.getLayout();
                    if (l == null) problems.add(tag + ": \"" + w.getText() + "\" not laid out");
                    else if (l.getLineCount() > w.getMaxLines() || l.getEllipsisCount(l.getLineCount() - 1) > 0
                            || l.getLineWidth(l.getLineCount() - 1) > w.getWidth()) {
                        problems.add(tag + ": \"" + w.getText() + "\" doesn't fit");
                    }
                }
                snapshot(v, tag);
                if (!shows(shown, Words.t("rack_switch_off")) || !shows(shown, Words.t("rack_warn_rct"))) {
                    problems.add(tag + ": the warning or Switch off is missing");
                }
            }
            Lang.pick(c, "en");
            o.rackNotice(Words.t("rack_warn_on"), Words.t("rack_switch_off"), () -> off[0] = true);
            if (o.chipView() == null) problems.add("rack-warning: no bar to tap");
            else o.chipView().performClick();
            if (!off[0]) problems.add("rack-warning: a tap didn't switch it off");
        } finally {
            Lang.pick(c, "");
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void startBox() throws Exception {
        startBoxScenes("start-box");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void startBoxUpright() throws Exception {
        startBoxScenes("start-box-upright");
    }

    private void startBoxScenes(String scene) throws Exception {
        twoDrivers();
        Context c = app();
        Drivers.saveAmbientColour(c, 1, 36);
        Drivers.saveTemp(c, 1, 24);
        Drivers.saveAmbientColour(c, 2, 61);
        Drivers.saveTemp(c, 2, 22);
        Drivers.markSeatSaved(c, 2);
        final int[] picked = {0};
        DriverOverlay o = overlay(picked);
        float dn = c.getResources().getDisplayMetrics().density;
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(c, lang);
                String tag = scene + "-" + lang;
                o.notice();   // a second driver added now has the box at each start, for 20 s
                ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
                List<TextView> shown = boxDrawn(o, tag);
                View v = o.boxView();
                if (v == null) continue;
                // each tile says what switching brings: seat position, cabin light, temperature.
                // Jess's light is a colour nobody has matched on a car: its number, not a colour word
                for (String w : new String[]{Words.t("drv_box_title"), "Jaso", "Jess", Words.t("dp_driving_now"), Words.t("drv_box_tap"),
                        Words.f("drv_position", 1), Words.f("drv_position", 2), CabinLight.name(36), CabinLight.name(61), "24°", "22°",
                        DriverStart.stays("Jaso", 20)}) {
                    if (!shows(shown, w)) problems.add(tag + ": no \"" + w + "\"");
                }
                // Jess keeps two safety systems off: both named on her tile, none on Jaso's
                String safety = DriverStart.safety(false, Drivers.safetyOff(c, 2));
                if (count(shown, safety) != 1) problems.add(tag + ": Jess's safety systems aren't named once (\"" + safety + "\")");
                // top centre, inside the screen, with a close button of 64 dp
                View panel = ((ViewGroup) v).getChildAt(0);
                int w = v.getWidth(), h = v.getHeight();
                if (Math.abs(panel.getLeft() + panel.getRight() - w) > 2) problems.add(tag + ": the box isn't centred (" + panel.getLeft() + ".." + panel.getRight() + " of " + w + ")");
                if (panel.getTop() > h / 4 || panel.getTop() < QuickButton.topStrip(c)) problems.add(tag + ": the box isn't at the top, under the car's status bar (" + panel.getTop() + ")");
                if (panel.getBottom() > h || panel.getLeft() < 0) problems.add(tag + ": the box runs off the screen");
                View close = described(v, Words.f("drv_box_close_spoken", "Jaso"));
                if (close == null || close.getWidth() < Math.round(64 * dn) - 1 || close.getHeight() < Math.round(64 * dn) - 1) {
                    problems.add(tag + ": no 64 dp close button");
                }
                o.hide();
                if (o.boxView() != null) problems.add(tag + ": the box is still up after hide");
            }
        } finally {
            Lang.pick(c, null);
            o.hide();
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    /** What closes the box and what switches: a tap on the other driver switches; the close
     *  button, a tap outside, a tap on who's driving and the time running out all leave the
     *  driver as they are, with the short "Driving: Jaso" bar after. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void startBoxTaps() throws Exception {
        twoDrivers();
        Context c = app();
        final int[] picked = {0};
        DriverOverlay o = overlay(picked);
        try {
            o.notice();
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
            boxDrawn(o, "start-box-taps");
            View jess = describedFrom(o.boxView(), "Jess");
            if (jess == null) fail("no tile for Jess");
            jess.performClick();
            if (picked[0] != 2 || o.boxView() != null) fail("a tap on Jess: picked " + picked[0] + ", box " + (o.boxView() == null ? "gone" : "still up"));

            picked[0] = 0;
            o.notice();
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
            describedFrom(o.boxView(), Words.f("drv_tile_spoken_now", "Jaso")).performClick();
            if (picked[0] != 0 || o.boxView() != null) fail("a tap on who's already driving should only close: picked " + picked[0]);
            if (!o.chipShowing()) fail("no Driving: Jaso bar after the box closed");

            o.notice();
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
            described(o.boxView(), Words.f("drv_box_close_spoken", "Jaso")).performClick();
            if (picked[0] != 0 || o.boxView() != null) fail("the close button: picked " + picked[0] + ", box " + (o.boxView() == null ? "gone" : "still up"));

            o.notice();
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
            o.boxView().performClick();   // a tap outside the box
            if (picked[0] != 0 || o.boxView() != null) fail("a tap outside the box should close it: picked " + picked[0]);

            o.notice();
            ShadowLooper.idleMainLooper(5200, TimeUnit.MILLISECONDS);
            List<TextView> shown = boxDrawn(o, "start-box-15s");
            if (!shows(shown, DriverStart.stays("Jaso", 15))) fail("after 5 s the box doesn't say 15 s left");
            ShadowLooper.idleMainLooper(16, TimeUnit.SECONDS);
            if (picked[0] != 0 || o.boxView() != null) fail("the time ran out: picked " + picked[0] + ", box " + (o.boxView() == null ? "gone" : "still up"));
            if (Drivers.current(c) != 1) fail("who's driving changed without a tap on the other driver");

            // the box switched off: the name bar at a start, as before, and no box
            Drivers.setBoxSecs(c, 0);
            ShadowLooper.idleMainLooper(12, TimeUnit.SECONDS);
            o.notice();
            if (o.boxView() != null || !o.chipShowing()) fail("box off: " + (o.boxView() != null ? "the box came up" : "no name bar"));
        } finally {
            o.hide();
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    /** The driver button, Home only: there on the car's home screen, gone over CarPlay or a
     *  map, back on the home screen; and there when what's in front can't be told. */
    @Test
    public void driverButtonHomeOnly() {
        twoDrivers();
        Context c = app();
        final int[] picked = {0};
        DriverOverlay o = overlay(picked);
        String home = "com.android.launcher3";
        NagService.uiOpen = false;   // an app page left open by an earlier scene would hide it
        try {
            o.sync();
            if (!o.buttonShowing()) fail("Home only with nothing known about what's in front: the button should show");
            o.front("com.ts.carplay.app", home);
            if (o.buttonShowing()) fail("Home only: the button is over CarPlay");
            o.front(home, home);
            if (!o.buttonShowing()) fail("Home only: the button didn't come back on the home screen");
            o.front("com.neusoft.na.navigation", home);
            if (o.buttonShowing()) fail("Home only: the button is over the map");
            Drivers.setButtonMode(c, DriverStart.BUTTON_ALWAYS);
            o.sync();
            if (!o.buttonShowing()) fail("Always: the button isn't over the map");
            Drivers.setButtonMode(c, DriverStart.BUTTON_OFF);
            o.sync();
            if (o.buttonShowing()) fail("Off: the button is showing");
        } finally {
            o.hide();
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
    }

    /** Home only is the driver button's rule, not the box's. A Who's driving box that is up
     *  when another app comes to the front (CarPlay connecting a few seconds into a start, the
     *  app Open at start brings up, a tap on the car's own bar) stays until it's closed or its
     *  time runs out, and the "Driving: name" bar comes after it: that bar is where the driver
     *  is told which safety systems they keep off (docs/adr/0002). Only the button steps aside.
     *  In the builds before 0.10.25 the box went with the button, and no bar came. */
    @Test
    public void startBoxStaysWhenAnotherAppComesToTheFront() {
        twoDrivers();
        final int[] picked = {0};
        DriverOverlay o = overlay(picked);
        String home = "com.android.launcher3", carplay = "com.ts.carplay.app";
        NagService.uiOpen = false;   // an app page left open by an earlier scene would hide the button
        try {
            o.front(home, home);
            if (!o.buttonShowing()) fail("on the home screen: no driver button");
            o.notice();   // a second driver added now has the box at each start, for 20 s
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
            if (o.boxView() == null) fail("no Who's driving box at the start");
            o.front(carplay, home);   // CarPlay connects while the box is counting down
            if (o.buttonShowing()) fail("Home only: the button is over CarPlay");
            if (o.boxView() == null) fail("the box went with the button when CarPlay came to the front");
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
            if (o.boxView() == null) fail("the box didn't stay up over CarPlay for its time");
            // closed there, it leaves the bar (looked at straight away: the bar's own timer runs
            // out within one turn of the test's looper)
            described(o.boxView(), Words.f("drv_box_close_spoken", "Jaso")).performClick();
            if (o.boxView() != null) fail("the close button didn't close the box");
            if (!o.chipShowing()) fail("no Driving: Jaso bar after the box");
            if (picked[0] != 0) fail("who's driving changed without a tap: " + picked[0]);
            // and left alone over CarPlay, its time still runs out
            ShadowLooper.idleMainLooper(12, TimeUnit.SECONDS);
            o.notice();
            ShadowLooper.idleMainLooper(21, TimeUnit.SECONDS);
            if (o.boxView() != null) fail("the box is still up over CarPlay after its 20 s");

            // Back on the home screen with a box still up: the button comes back, over the box.
            // A tap on it closes the box the way its close button does, bar and all.
            ShadowLooper.idleMainLooper(12, TimeUnit.SECONDS);
            o.notice();
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
            o.front(home, home);
            if (!o.buttonShowing() || o.boxView() == null) fail("back on the home screen: button " + o.buttonShowing() + ", box " + (o.boxView() != null));
            if (o.chipShowing()) fail("the bar is up while the box is");
            long t = android.os.SystemClock.uptimeMillis();
            android.view.MotionEvent down = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 10, 10, 0);
            android.view.MotionEvent up = android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, 10, 10, 0);
            o.buttonView().dispatchTouchEvent(down);
            o.buttonView().dispatchTouchEvent(up);
            down.recycle();
            up.recycle();
            if (o.boxView() != null) fail("a tap on the button didn't close the box");
            if (!o.chipShowing()) fail("the button closed the box at a start and no Driving: Jaso bar came");
            if (picked[0] != 0) fail("who's driving changed without a tap on the other driver: " + picked[0]);
        } finally {
            o.hide();
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
    }

    /** The same when the app's own page comes to the front with a box up (Open at start set
     *  to Nag Killer, a tap on its notification): the button goes, as it always has behind the
     *  app's pages, and the box stays until it's closed or its time runs out. Up to here the
     *  box went with the button, and no bar came. Only when nothing may float any more does
     *  the box go with it. */
    @Test
    public void startBoxStaysWhenTheAppsOwnPageOpens() {
        twoDrivers();
        final int[] picked = {0};
        DriverOverlay o = overlay(picked);
        String home = "com.android.launcher3";
        NagService.uiOpen = false;   // an app page left open by an earlier scene would hide the button
        try {
            o.front(home, home);
            if (!o.buttonShowing()) fail("on the home screen: no driver button");
            o.notice();
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
            if (o.boxView() == null) fail("no Who's driving box at the start");
            NagService.uiOpen = true;   // the app's own page opens while the box is counting down
            o.sync();
            if (o.buttonShowing()) fail("the button is over the app's own page");
            if (o.boxView() == null) fail("the box went with the button when the app's own page opened");
            described(o.boxView(), Words.f("drv_box_close_spoken", "Jaso")).performClick();
            if (o.boxView() != null) fail("the close button didn't close the box");
            if (!o.chipShowing()) fail("no Driving: Jaso bar after the box");
            if (picked[0] != 0) fail("who's driving changed without a tap: " + picked[0]);

            NagService.uiOpen = false;
            o.sync();
            ShadowLooper.idleMainLooper(12, TimeUnit.SECONDS);
            o.notice();
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
            if (!o.buttonShowing() || o.boxView() == null) fail("back on the home screen: button " + o.buttonShowing() + ", box " + (o.boxView() != null));
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);   // the permission to float is taken away
            o.sync();
            if (o.buttonShowing() || o.boxView() != null) fail("nothing may float any more: button " + o.buttonShowing() + ", box " + (o.boxView() != null));
        } finally {
            NagService.uiOpen = false;
            o.hide();
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
    }

    // ---- The cabin light on the driver page: eight colours, More colours, brightness

    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void cabinLightMoreColours() throws Exception {
        cabinLightScenes("cabin-light");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void cabinLightMoreColoursUpright() throws Exception {
        cabinLightScenes("cabin-light-upright");
    }

    private void cabinLightScenes(String scene) throws Exception {
        twoDrivers();
        Context c = app();
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(c, lang);
                String tag = scene + "-" + lang;
                NagService.CarNow now = new NagService.CarNow();
                now.colour = 61;   // set in the car's own menu: none of the eight
                now.bright = 4;
                List<TextView> shown = driverPageAt(tag + "-page", 1, now);
                for (String w : new String[]{Words.t("dp_lights"), Words.t("dp_more_colours"), CabinLight.name(61)}) {
                    if (!shows(shown, w)) problems.add(tag + "-page: no \"" + w + "\"");
                }
                View page = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
                // eight colours to tap, none lit for a colour that's none of them
                for (int raw : CabinLight.PRESETS) {
                    View s = described(page, CabinLight.name(raw));
                    if (s == null) problems.add(tag + "-page: no swatch for car colour " + raw);
                    else if (s.isSelected()) problems.add(tag + "-page: the swatch for " + raw + " is lit, the car reads 61");
                    else if (s.getHeight() < Math.round(48 * c.getResources().getDisplayMetrics().density) - 1) {
                        problems.add(tag + "-page: the swatch for " + raw + " is under 48 dp tall");
                    }
                }
                // brightness: the car's 4 is step 3 of off, 1 to 5, and the first step is said as off
                View three = described(page, Words.t("dp_brightness") + " 3"), none = described(page, Words.t("dp_brightness") + " " + Words.t("off"));
                if (three == null || !three.isSelected()) problems.add(tag + "-page: the car reads brightness 4, step 3 isn't lit");
                // the word where it fits the button; Apagado and Désactivé don't, those pages say 0
                String offStep = lang.equals("es") || lang.equals("fr") ? "0" : Words.t("off");
                if (none == null || !offStep.contentEquals(((TextView) none).getText())) problems.add(tag + "-page: the lowest step isn't \"" + offStep + "\"");
                // the two lines about BYD's own effects fit the header
                for (int said : new int[]{DriverPage.EFFECTS_OFF, DriverPage.EFFECTS_ON}) {
                    driverPage.answered(Words.t("dp_lights"), said, new DriverPage.Pending());
                    ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
                    String line = DriverPage.line(Words.t("dp_lights"), said, "Jaso");
                    if (!shows(draw(tag + "-effects-" + (said == DriverPage.EFFECTS_OFF ? "off" : "on")), line)) problems.add(tag + ": no \"" + line + "\"");
                }
                page = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
                described(page, Words.t("dp_more_colours")).performClick();
                ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
                shown = draw(tag + "-more");
                for (String w : new String[]{Words.t("dp_colour_title"), CabinLight.name(61), Words.f("dp_colour_of", 61),
                        Words.f("dp_keep_for", "Jaso"), Words.t("dp_back")}) {
                    if (!shows(shown, w)) problems.add(tag + "-more: no \"" + w + "\"");
                }
                View box = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
                if (box == page) {
                    problems.add(tag + "-more: More colours didn't open a box");
                    continue;
                }
                described(box, Words.t("dp_step_on")).performClick();
                described(box, Words.t("dp_step_on")).performClick();
                described(box, Words.t("dp_step_back")).performClick();
                shown.clear();
                layOut(box);
                collect(box, shown);
                if (!shows(shown, CabinLight.name(62)) || !shows(shown, Words.f("dp_colour_of", 62))) problems.add(tag + "-more: + + - from 61 doesn't show 62");
                org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss();
                ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
            }
        } finally {
            Lang.pick(c, null);
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    /** A swatch lights for the colour the car reads; Keep on the other driver's page keeps the
     *  picked colour for them and sends nothing. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void cabinLightSwatchLitAndKeptForTheOtherDriver() throws Exception {
        twoDrivers();
        Context c = app();
        NagService.CarNow now = new NagService.CarNow();
        now.colour = 36;
        List<TextView> shown = driverPageAt("cabin-light-teal", 1, now);
        View page = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        if (!described(page, "Teal").isSelected() || described(page, "Blue").isSelected()) fail("the car reads teal (36): only Teal should be lit");
        if (shows(shown, "Car colour 36")) fail("a named colour is also shown as its number");
        driverPageAt("cabin-light-jess", 2, now);
        page = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        described(page, "More colours").performClick();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        View box = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        described(box, "One step on").performClick();   // nothing kept for Jess yet: starts from the cabin's 36
        shown = draw("cabin-light-jess-more");
        must("cabin-light-jess-more", shown, "Car colour 37", "Keep for Jess");
        for (TextView t : shown) if (t.getText().toString().equals("Keep for Jess")) t.performClick();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        if (Drivers.ambientColour(c, 2) != 37) fail("Keep for Jess kept " + Drivers.ambientColour(c, 2) + ", want 37");
        if (Drivers.ambientColour(c, 1) != 0) fail("Jess's colour was kept as Jaso's too");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    /** With two drivers, tapping who's driving opens the driver page straight away: no
     *  Who's driving box in between. */
    @Test
    public void whoPillOpensDriverPage() throws Exception {
        twoDrivers();
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(MainActivity.KEY_TAB, MainActivity.TAB_NAGS).commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        View pill = described(a.getWindow().getDecorView(), Words.f("main_who_spoken", "Jaso"));
        if (pill == null) fail("no who's driving pill");
        pill.performClick();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        List<TextView> shown = draw("who-pill-opens-page");
        must("who-pill-opens-page", shown, "Jaso's settings");
        if (shows(shown, "Who's driving")) fail("who-pill-opens-page: the Who's driving box is still in the way");
    }

    /** On the other driver's page: one tap switches to them, and their safety systems kept off
     *  are named before that tap (docs/adr/0002). The driver at the wheel's page has no switch. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void driverPageSwitchesInOneTap() throws Exception {
        twoDrivers();
        NagService.CarNow now = new NagService.CarNow();
        now.temp = 21;
        List<TextView> shown = driverPageAt("driver-page-switch-jaso", 1, now);
        if (shows(shown, "Switch to")) fail("driver-page-switch-jaso: a switch button on the driver at the wheel's page");
        shown = driverPageAt("driver-page-switch-jess", 2, now);
        must("driver-page-switch-jess", shown, "Switch to Jess", "Emergency lane keeping and emergency braking off");
        if (!problems.isEmpty()) fail(String.join("\n", problems));
        View decor = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        described(decor, "Switch to Jess").performClick();
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        if (Drivers.current(app()) != 2) fail("Switch to Jess didn't switch");
        shown.clear();
        collect(decor, shown);
        if (shows(shown, "Switch to")) fail("still offers a switch after switching");
    }

    /** Owner, 25 Dec: on a right-hand drive car the menu is too far from the driver. It sits on
     *  the driver's side: right on right-hand drive (the owner's AU car), left on left-hand drive,
     *  the Live settings "Driver sits on the left" switch winning. Upright keeps its bottom bar. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void menuOnTheDriversSide() throws Exception {
        String health = Words.t("main_tab_health");
        float right = menuX(Live.SIDE_RIGHT, "menu-right", health), left = menuX(Live.SIDE_LEFT, "menu-left", health);
        float auto = menuX(Live.SIDE_AUTO, "menu-auto-au", health);   // screens run in Australia/Brisbane
        int w = app().getResources().getDisplayMetrics().widthPixels;
        if (right < w / 2f) fail("right-hand drive: the menu isn't on the right (x " + right + ")");
        if (left > w / 2f) fail("left-hand drive: the menu isn't on the left (x " + left + ")");
        if (auto < w / 2f) fail("an Australian car should get the menu on the right (x " + auto + ")");
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().remove(Live.KEY_DRIVER_SIDE).commit();
    }

    private float menuX(int side, String scene, String entry) throws Exception {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(Live.KEY_DRIVER_SIDE, side).putInt(MainActivity.KEY_TAB, MainActivity.TAB_NAGS).commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        View root = a.getWindow().getDecorView();
        snapshot(root, scene);
        List<TextView> shown = new ArrayList<>();
        collect(root, shown);
        for (TextView t : shown) {
            if (t.getText().toString().equals(entry)) {
                int[] at = new int[2];
                t.getLocationInWindow(at);
                return at[0];
            }
        }
        fail(scene + ": no menu entry " + entry);
        return -1;
    }

    /** Issue #66: with the Who's driving box at start on, how long it waits for a tap. (Upright:
     *  in landscape the box scrolls and the choices sit just under the fold.) */
    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void driverSheetStartBox() throws Exception {
        twoDrivers();
        Drivers.setBoxSecs(app(), 30);
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        List<TextView> shown = sheet("driver-sheet-start-box", MainActivity.TAB_NAGS, "driverSetupSheet");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        must("driver-sheet-start-box", shown, "Driver button", "Who's driving box at start", "Each driver has their own",
                "Cabin light", "Head-up display", "Temperature");
        // a new second driver has all three as their own: lit (white) in the row
        for (TextView t : shown) {
            String w = t.getText().toString();
            if ((w.equals("Cabin light") || w.equals("Head-up display") || w.equals("Temperature")) && !t.isSelected()) {
                fail("driver-sheet-start-box: " + w + " isn't lit for a new second driver");
            }
        }
        if (!shows(shown, "Off") || !shows(shown, "10 s") || !shows(shown, "60 s")) fail("driver-sheet-start-box: the choices are missing");
        for (TextView t : shown) {
            if (t.getText().toString().equals("30 s") && !t.isSelected()) fail("driver-sheet-start-box: 30 s isn't lit");
            if (t.getText().toString().equals("10 s") && t.isSelected()) fail("driver-sheet-start-box: 10 s is lit too");
        }
    }

    @Test
    @Config(qualifiers = "th-w720dp-h1164dp-port-hdpi")
    public void thaiDriverSheetStartBoxUpright() throws Exception {
        twoDrivers();
        Drivers.setBoxSecs(app(), 10);
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        List<TextView> shown = sheet("th-driver-sheet-start-box-upright", MainActivity.TAB_NAGS, "driverSetupSheet");
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        if (!shows(shown, "60 วินาที")) fail("th-driver-sheet-start-box-upright: the choices are missing");
    }

    @Test
    public void driverSheetOne() throws Exception {
        List<TextView> shown = sheet("driver-sheet-one", MainActivity.TAB_NAGS, "driverSheet");
        if (!shows(shown, "Add driver")) fail("driver-sheet-one: no Add driver");
    }

    /** Phone follows the driver (#50): the switch, both phones and its long note, in the
     *  languages where the note is longest. */
    private void phoneBox(String p) throws Exception {
        twoDrivers();
        Drivers.setPhoneSync(app(), true);
        Drivers.setPhone(app(), 1, "AA:BB:CC:00:11:01", "Jaso's iPhone");
        List<TextView> shown = sheet(p + "phone-sheet", MainActivity.TAB_NAGS, "phoneSheet");
        if (!shows(shown, Words.t("main_phone_note")) || !shows(shown, Words.t("btn_save"))) fail(p + "phone-sheet: note or Save missing");
        // both drivers' rows are what the box is for: neither may sit under the fold
        String about = new String(java.nio.file.Files.readAllBytes(new File(System.getProperty("screens.out"), p + "phone-sheet.txt").toPath()), "UTF-8");
        if (about.contains("the middle scrolls")) fail(p + "phone-sheet: " + about.substring(about.indexOf("the middle scrolls")).split("\n")[0]);
    }

    @Test
    public void phoneSheet() throws Exception { phoneBox(""); }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void phoneSheetGerman() throws Exception { phoneBox("de-"); }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void phoneSheetSpanish() throws Exception { phoneBox("es-"); }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void phoneSheetFrench() throws Exception { phoneBox("fr-"); }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void phoneSheetThai() throws Exception { phoneBox("th-"); }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void phoneSheetPolish() throws Exception { phoneBox("pl-"); }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void phoneSheetItalian() throws Exception { phoneBox("it-"); }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void phoneSheetMalay() throws Exception { phoneBox("ms-"); }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void phoneSheetGermanUpright() throws Exception { phoneBox("de-upright-"); }

    @Test
    public void addDriverSheet() throws Exception {
        List<TextView> shown = sheet("add-driver-sheet", MainActivity.TAB_NAGS, "addDriverSheet");
        if (!shows(shown, "NEW DRIVER") || !shows(shown, "Add driver")) fail("add-driver-sheet: field or button missing");
    }

    @Test
    public void drivingFeelSheet() throws Exception {
        twoDrivers();
        List<TextView> shown = sheet("driving-feel-sheet", MainActivity.TAB_NAGS, "drivingFeelSheet");
        // A row each for drive mode, regen, steering and brake feel, both drivers named once,
        // all on screen without scrolling (checked in the .txt: no "below the fold" line)
        for (String w : new String[]{"Drive mode", "Regen", "Steering feel", "Brake feel", "Jaso", "Jess", "Save"}) {
            if (!shows(shown, w)) fail("driving-feel-sheet: " + w + " missing");
        }
        int dontSet = 0;
        for (TextView t : shown) if (t.getText().toString().equals("Don't set")) dontSet++;
        if (dontSet != 8) fail("driving-feel-sheet: expected 8 picks, saw " + dontSet);
    }

    @Test
    public void driversSeatMemory() throws Exception {
        twoDrivers();
        List<TextView> shown = sheet("drivers-seat-memory", MainActivity.TAB_START, "memoryDialog");
        if (!shows(shown, "Jaso's seat") || !shows(shown, "Jess's seat")) fail("drivers-seat-memory: whose seat isn't shown");
    }

    /** Opens one of the app's boxes over a page, draws it and checks its words fit. */
    private List<TextView> sheet(String name, int tab, String method) throws Exception {
        List<TextView> shown = open(name, tab, method);
        if (!problems.isEmpty()) fail(String.join("\n", problems));
        return shown;
    }

    /** The same, but what's wrong is only noted (in problems): for drawing many boxes in a row. */
    private List<TextView> open(String name, int tab, String method) throws Exception {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(MainActivity.KEY_TAB, tab).commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        // The Start-up page's boxes live with the page (StartupScreen), the Charging and Health
        // pages' with BatteryScreen, the rest in MainActivity.
        Object on = a;
        if (tab == MainActivity.TAB_START || tab == MainActivity.TAB_BATTERY || tab == MainActivity.TAB_HEALTH) {
            java.lang.reflect.Field f = MainActivity.class.getDeclaredField(tab == MainActivity.TAB_START ? "startup" : "battery");
            f.setAccessible(true);
            on = f.get(a);
        }
        java.lang.reflect.Method m = on.getClass().getDeclaredMethod(method);
        m.setAccessible(true);
        m.invoke(on);
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
        return draw(name);
    }

    /** Draws the box that is up now and checks its words fit. */
    private List<TextView> drawDialog(String name) throws Exception {
        List<TextView> shown = draw(name);
        if (!problems.isEmpty()) fail(String.join("\n", problems));
        return shown;
    }

    private List<TextView> draw(String name) throws Exception {
        android.app.Dialog d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        View decor = d.getWindow().getDecorView();
        File out = new File(System.getProperty("screens.out", "build/screens"));
        out.mkdirs();
        Bitmap b = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(b));
        try (FileOutputStream o = new FileOutputStream(new File(out, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
        List<TextView> shown = new ArrayList<>();
        collect(decor, shown);
        try (PrintWriter w = new PrintWriter(new File(out, name + ".txt"), "UTF-8")) {
            w.println(decor.getWidth() + " x " + decor.getHeight());
            for (TextView t : shown) {
                int[] at = new int[2];
                t.getLocationInWindow(at);
                w.println(at[0] + "," + at[1] + " " + t.getWidth() + "x" + t.getHeight() + " "
                        + Math.round(t.getTextSize()) + "px  " + t.getText());
            }
            int hidden = hiddenBelow(decor);
            if (hidden > 0) w.println("the middle scrolls: " + hidden + " px of it is below the fold");
        }
        textFits(name, shown);
        fixedPartsWhole(name, decor);
        return shown;
    }

    /** The field holding this, wherever it is in the box (scrolled out of sight counts). */
    private static android.widget.EditText field(View v, String holding) {
        if (v instanceof android.widget.EditText) {
            return holding.contentEquals(((android.widget.EditText) v).getText()) ? (android.widget.EditText) v : null;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.widget.EditText e = field(g.getChildAt(i), holding);
                if (e != null) return e;
            }
        }
        return null;
    }

    /** How much of a box's scrolling middle doesn't fit (0 = it all shows). */
    private static int hiddenBelow(View v) {
        if (v instanceof android.widget.ScrollView) {
            android.widget.ScrollView s = (android.widget.ScrollView) v;
            return s.getChildCount() == 0 ? 0 : Math.max(0, s.getChildAt(0).getHeight() - s.getHeight());
        }
        int most = 0;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) most = Math.max(most, hiddenBelow(g.getChildAt(i)));
        }
        return most;
    }

    /** A box's title and buttons don't scroll, so each one has to be on the screen, whole. (What's
     *  in the scrolling middle is checked by the scenes that care, with shows().) Four buttons in
     *  one row used to push the last one off the side with the screen upright: it had no width,
     *  so the other checks never saw it. */
    private void fixedPartsWhole(String scene, View v) {
        if (v.getVisibility() != View.VISIBLE || v instanceof android.widget.ScrollView) return;
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t.getText() == null || t.getText().toString().trim().isEmpty()) return;
            Rect seen = new Rect();
            boolean any = t.getWidth() > 0 && t.getGlobalVisibleRect(seen);
            if (!any || seen.width() < t.getWidth() || seen.height() < t.getHeight()) {
                problems.add(scene + ": \"" + t.getText() + "\" (title or button) isn't all on the screen: "
                        + (any ? seen.width() + " x " + seen.height() : "nothing") + " of " + t.getWidth() + " x "
                        + t.getHeight() + " px showing");
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) fixedPartsWhole(scene, g.getChildAt(i));
        }
    }

    /** Live on the dash (#53): the picture at the dash display's own size, with sample figures. */
    @Test
    public void liveDash() throws Exception {
        dashPicture("live-dash", 0, 3, 42f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("live-dash-regen", 2, 3, -28f, 0.6, 0.15, 0.04, 17.2f);
        dashPicture("live-dash-start", 1, 2, 0f, 0, 0, 0, Float.NaN);
    }

    /** The round instrument (19 Dec), each drive mode, hard power, regen, by day, and AWD. */
    @Test
    @Config(qualifiers = "en")
    public void liveGauge() throws Exception {
        dashPicture("gauge-1-normal", 0, 2, 48f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("gauge-2-eco", 1, 2, 34f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("gauge-3-sport", 2, 2, 96f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("gauge-4-sport-hard", 2, 2, 214f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("gauge-5-regen", 0, 3, -84f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("gauge-6-snow", 3, 2, 22f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("gauge-7-sport-day", 2, 2, 140f, 12.6, 3.1, 0.82, 18.5f, true);
    }

    @Test
    @Config(qualifiers = "de")
    public void liveGaugeDe() throws Exception {
        dashPicture("gauge-de-sport", 2, 2, 168f, 12.6, 3.1, 0.82, 18.5f);
    }

    /** The looks to choose from (DashStyle): the bar layout, a fixed colour, green regen, and
     *  every side panel on each side, by night and day. */
    @Test
    public void liveDashLooks() throws Exception {
        DashStyle bar = DashStyle.of(DashStyle.BAR, DashStyle.BY_MODE, DashStyle.R_ORANGE, DashStyle.T_DRIVE, DashStyle.T_RANGE);
        DashStyle red = DashStyle.of(DashStyle.BAR, DashStyle.RED, DashStyle.R_GREEN, DashStyle.T_BATTERY, DashStyle.T_PEAK);
        DashStyle arcRed = DashStyle.of(DashStyle.ARC, DashStyle.RED, DashStyle.R_GREEN, DashStyle.T_TRIP, DashStyle.T_BATTERY);
        DashStyle clean = DashStyle.of(DashStyle.BAR, DashStyle.WHITE, DashStyle.R_BLUE, DashStyle.T_NONE, DashStyle.T_NONE);
        look = bar;
        dashPicture("live-look-bar", 0, 3, 142f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("live-look-bar-regen", 2, 3, -68f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("live-look-bar-day", 1, 3, 96f, 31.4, 6.9, 1.4, 19.1f, true);
        look = red;
        dashPicture("live-look-red-bar", 1, 3, 288f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("live-look-red-bar-regen", 1, 3, -96f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("live-look-red-bar-day", 1, 3, 96f, 31.4, 6.9, 1.4, 19.1f, true);
        look = arcRed;
        dashPicture("live-look-red-arc", 1, 3, 142f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("live-look-red-arc-regen", 1, 3, -68f, 12.6, 3.1, 0.82, 18.5f);
        look = clean;
        dashPicture("live-look-clean", 0, 3, 64f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("live-look-clean-regen", 0, 3, -40f, 12.6, 3.1, 0.82, 18.5f);
        // every panel, both sides, both layouts: draws without trouble
        for (int lay = 0; lay < DashStyle.LAYOUTS; lay++) {
            for (int t = 0; t < DashStyle.TILES; t++) {
                look = DashStyle.of(lay, DashStyle.BY_MODE, DashStyle.R_ORANGE, t, (t + 1) % DashStyle.TILES);
                dashPicture("live-look-panels-" + lay + "-" + t, 0, 3, 42f, 128.6, 30.1, 8.2, 18.5f);
            }
        }
        look = DashStyle.DEFAULT;
    }

    @Test
    @Config(qualifiers = "de")
    public void liveDashLooksDe() throws Exception {
        for (int lay = 0; lay < DashStyle.LAYOUTS; lay++) {
            look = DashStyle.of(lay, DashStyle.BY_MODE, DashStyle.R_ORANGE, DashStyle.T_DRIVE, DashStyle.T_RANGE);
            dashPicture("live-look-de-" + lay, 0, 3, -68f, 12.6, 3.1, 0.82, 18.5f);
            look = DashStyle.of(lay, DashStyle.BY_MODE, DashStyle.R_ORANGE, DashStyle.T_TRIP, DashStyle.T_PEAK);
            dashPicture("live-look-de-b" + lay, 0, 3, 42f, 12.6, 3.1, 0.82, 18.5f);
        }
        look = DashStyle.DEFAULT;
    }

    /** Battery preheating (#69) in the instrument: the sign and word in the hub instead of the
     *  BYD name, parked and on the way to a charger; and the pill used when Live on the dash
     *  is off, its word inside the pill in the longest languages. */
    @Test
    @Config(qualifiers = "en")
    public void preheat() throws Exception {
        preheat = Preheat.WARMING;
        dashPicture("preheat-gauge-warming", 0, 2, 0f, 0, 0, 0, 18.5f);
        dashPicture("preheat-gauge-warming-driving", 2, 2, 64f, 12.6, 3.1, 0.82, 18.5f);
        dashPicture("preheat-gauge-warming-day", 0, 2, 0f, 0, 0, 0, 18.5f, true);
        preheat = Preheat.READY;
        dashPicture("preheat-gauge-ready", 0, 2, 0f, 0, 0, 0, 18.5f);
        preheat = Preheat.NONE;
        pillPicture("preheat-pill-warming", Preheat.WARMING);
        pillPicture("preheat-pill-ready", Preheat.READY);
    }

    @Test
    @Config(qualifiers = "de")
    public void preheatDe() throws Exception {
        preheat = Preheat.WARMING;
        dashPicture("preheat-gauge-de", 0, 2, 0f, 0, 0, 0, 18.5f);
        preheat = Preheat.NONE;
        pillPicture("preheat-pill-de", Preheat.WARMING);
        pillPicture("preheat-pill-de-ready", Preheat.READY);
    }

    @Test
    @Config(qualifiers = "fr")
    public void preheatFr() throws Exception {
        pillPicture("preheat-pill-fr", Preheat.WARMING);
    }

    @Test
    @Config(qualifiers = "th")
    public void preheatTh() throws Exception {
        preheat = Preheat.WARMING;
        dashPicture("preheat-gauge-th", 0, 2, 0f, 0, 0, 0, 18.5f);
        preheat = Preheat.NONE;
        pillPicture("preheat-pill-th", Preheat.WARMING);
    }

    private static java.util.function.Consumer<LiveDash.Data> song;

    private static java.util.function.Consumer<LiveDash.Data> song(String title, String artist, float progress, boolean cover) {
        return d -> {
            d.showMedia = true;
            d.mediaTitle = title;
            d.mediaArtist = artist;
            d.mediaPlaying = !title.isEmpty();
            d.mediaProgress = progress;
            d.mediaLengthMs = progress >= 0 ? 238_000 : -1;   // 3:58
            if (!cover) return;
            d.mediaArt = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(d.mediaArt);
            c.drawColor(0xFF274A6B);
            android.graphics.Paint p = new android.graphics.Paint();
            p.setColor(0xFFE0B354);
            c.drawCircle(190, 120, 70, p);
        };
    }

    /** Now Playing on the dash (#114, PR #117 by m1ckyb): the range and the use side by side over
     *  the song, in every language, by day, on the other side under 15%, and with what a source
     *  doesn't give: no cover, no length (no bar then), nothing playing. */
    @Test
    public void liveDashNowPlaying() throws Exception {
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(app(), lang);
                song = song("A song with a name that is far too long for it", "An artist and the orchestra", 0.4f, true);
                dashPicture("live-dash-song-" + lang, 0, 3, 42f, 12.6, 3.1, 0.82, 18.5f);
                dashLong = true;
                song = song("", "", -1f, false);
                dashPicture("live-dash-song-none-" + lang, 0, 3, 42f, 12.6, 3.1, 0.82, 18.5f);
                dashLong = false;
            }
            Lang.pick(app(), "en");
            song = song("Short", "Radio", -1f, false);
            Bitmap noLength = dashPicture("live-dash-song-no-length", 0, 3, 42f, 12.6, 3.1, 0.82, 18.5f, false);
            // the song's ring round the cover (centre 1701,308, radius 108): unlit without a length...
            for (int a = -80; a <= 260; a += 10) {
                int x = Math.round(1701 + 108 * (float) Math.cos(Math.toRadians(a)));
                int y = Math.round(308 + 108 * (float) Math.sin(Math.toRadians(a)));
                if ((noLength.getPixel(x, y) & 0xFF) > 0x60) fail("live-dash-song-no-length: the ring is lit at " + a + " deg for a song without a length");
            }
            // ...and lit from the top clockwise to how far in the song is (40%: past 3 o'clock, not 9)
            song = song("Short", "Band", 0.4f, true);
            Bitmap ring = dashPicture("live-dash-song-ring", 0, 3, 42f, 12.6, 3.1, 0.82, 18.5f, false);
            if ((ring.getPixel(1809, 308) & 0xFF) < 0xB0) fail("live-dash-song-ring: not lit at 3 o'clock at 40%");
            if ((ring.getPixel(1593, 308) & 0xFF) > 0x60) fail("live-dash-song-ring: lit at 9 o'clock at 40%");
            song = song("Short", "Band", 0.7f, true);
            dashPicture("live-dash-song-day", 0, 3, 42f, 12.6, 3.1, 0.82, 18.5f, true);
            dashSoc = 12;
            dashPicture("live-dash-song-low", 0, 3, 42f, 12.6, 3.1, 0.82, 18.5f);
        } finally {
            song = null;
            dashLong = false;
            dashSoc = 72;
            Lang.pick(app(), "en");
        }
    }

    /** The pill on a stand-in for BYD's day map, so its glass edge shows in the picture. */
    private void pillPicture(String name, int state) throws Exception {
        Lang.apply(app());
        PreheatChip.Pill p = new PreheatChip.Pill(app());
        p.state(state);
        p.measure(View.MeasureSpec.makeMeasureSpec(PreheatChip.W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(PreheatChip.H, View.MeasureSpec.EXACTLY));
        p.layout(0, 0, PreheatChip.W, PreheatChip.H);
        Bitmap b = Bitmap.createBitmap(PreheatChip.W, PreheatChip.H, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFFD9DCDF);
        p.draw(new Canvas(b));
        // the word fits inside the pill: nothing light on the glass in the last 30 px before its end
        for (int x = PreheatChip.W - 40; x < PreheatChip.W - 12; x++) {
            for (int y = 20; y < PreheatChip.H - 20; y++) {
                int c = b.getPixel(x, y);
                if (((c >> 16) & 255) > 120 && ((c >> 8) & 255) > 120) fail(name + ": the word runs to the end of the pill (" + x + "," + y + ")");
            }
        }
        if (Words.t(Preheat.word(state)).startsWith("preheat_")) fail(name + ": no words for " + Preheat.word(state));
        File dir = new File(System.getProperty("screens.out", "build/screens"));
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    /** The Live page's preheat button (#69) in each state: it fits the top bar (at most
     *  360 dp, so the title keeps room even upright) and its words are there. */
    @Test
    @Config(qualifiers = "en-w1280dp-h604dp-land-hdpi")
    public void preheatButton() throws Exception {
        buttonStrip("preheat-button");
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void preheatButtonDe() throws Exception {
        buttonStrip("preheat-button-de");
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void preheatButtonTh() throws Exception {
        buttonStrip("preheat-button-th");
    }

    private void buttonStrip(String name) throws Exception {
        Lang.apply(app());
        float dpx = app().getResources().getDisplayMetrics().density;
        int[][] states = {{PreheatControl.OFFER, 0}, {PreheatControl.OFFER, 1}, {PreheatControl.WARMING, 0},
                {PreheatControl.READY, 0}, {PreheatControl.NOT_NEEDED, 0}};
        int rowH = Math.round(60 * dpx), w = Math.round(420 * dpx);
        Bitmap strip = Bitmap.createBitmap(w, rowH * states.length, Bitmap.Config.ARGB_8888);
        strip.eraseColor(0xFF0B0C0E);
        Canvas sc = new Canvas(strip);
        for (int i = 0; i < states.length; i++) {
            PreheatButton b = new PreheatButton(app());
            b.set(states[i][0], states[i][1] == 1, false);
            b.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(Math.round(48 * dpx), View.MeasureSpec.EXACTLY));
            if (b.getMeasuredWidth() > 360 * dpx) fail(name + " state " + i + ": " + b.getMeasuredWidth() / dpx + " dp wide");
            if (b.getVisibility() != View.VISIBLE) fail(name + " state " + i + ": not shown");
            if (b.getContentDescription() == null || b.getContentDescription().toString().startsWith("preheat_")) {
                fail(name + " state " + i + ": no words");
            }
            b.layout(0, 0, b.getMeasuredWidth(), b.getMeasuredHeight());
            sc.save();
            sc.translate(6 * dpx, i * rowH + 6 * dpx);
            b.draw(sc);
            sc.restore();
        }
        PreheatButton gone = new PreheatButton(app());
        gone.set(PreheatControl.HIDDEN, false, false);
        if (gone.getVisibility() != View.GONE) fail(name + ": shown on a car that can't preheat");
        File dir = new File(System.getProperty("screens.out", "build/screens"));
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
            strip.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    /** What dashPicture says about battery preheating. */
    private int preheat = Preheat.NONE;

    /** The look dashPicture draws in. */
    private DashStyle look = DashStyle.DEFAULT;
    /** The car's trip counter the dash pictures get (#89); null = motor only, as before. */
    private Trips.Trip dashTrip;

    /** The Shark 6's own mode numbers (#57): 3 is Normal there, 0 any terrain mode. */
    @Test
    public void liveDashShark() throws Exception {
        Trips.setCar(CarModel.SHARK_6);
        try {
            dashPicture("live-dash-shark-normal", 3, 2, 42f, 12.6, 3.1, 0.82, 18.5f);
            dashPicture("live-dash-shark-terrain", 0, 2, 64f, 4.2, 1.9, 0.1, 18.5f);
        } finally {
            Trips.setCar(CarModel.SEALION_7);
        }
    }

    /** Live on the dash, the window itself: nothing without the dash display; an overlay first
     *  when the app may draw one, a presentation window when not; and when the dash display
     *  goes away the app knows its picture went with it (Android doesn't say), so it isn't
     *  left believing it is still up. */
    /** The cover of a song from the car's own music app (#114, its Spotify showed none): as a picture,
     *  or from a place on the car; an address on the internet is never asked for. */
    @Test
    public void songCoverFromTheCarsOwnApps() throws Exception {
        android.graphics.Bitmap pic = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888);
        pic.eraseColor(0xFF3366CC);
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        pic.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, png);
        android.net.Uri here = android.net.Uri.parse("content://com.spotify.music/cover/1");
        org.robolectric.Shadows.shadowOf(app().getContentResolver()).registerInputStream(here, new java.io.ByteArrayInputStream(png.toByteArray()));
        android.media.MediaMetadata onCar = new android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART_URI, here.toString()).build();
        android.graphics.Bitmap got = DashMedia.sessionCover(app(), onCar);
        if (got == null) fail("song cover: nothing from content://");
        if (DashMedia.sessionCover(app(), onCar) != got) fail("song cover: read again for the same song");
        if (DashMedia.sessionCover(app(), new android.media.MediaMetadata.Builder()
                .putBitmap(android.media.MediaMetadata.METADATA_KEY_DISPLAY_ICON, pic).build()) == null) fail("song cover: the display icon isn't used");
        if (DashMedia.sessionCover(app(), new android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_ART_URI, "https://i.scdn.co/image/1").build()) != null) fail("song cover: fetched from the internet");
        if (DashMedia.sessionCover(app(), new android.media.MediaMetadata.Builder().build()) != null) fail("song cover: last song's cover on a song without one");
    }

    @Test
    public void dashWindow() throws Exception {
        LiveDash dash = new LiveDash(app());
        try {
            if (dash.show() || dash.showing()) fail("dash: up with no dash display");
            if (!"no dash display".equals(dash.why)) fail("dash: no dash display, but it says: " + dash.why);
            int id = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w1920dp-h720dp-mdpi");
            if (id != LiveDash.DISPLAY) fail("the test's second display has number " + id + ", the dash is " + LiveDash.DISPLAY);

            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
            if (!dash.show()) fail("dash: not up with the overlay allowed: " + dash.why);
            if (!"overlay 2038".equals(dash.up()) || !dash.overlay() || dash.why != null) {
                fail("dash: overlay allowed, but up as " + dash.up() + " (why " + dash.why + ")");
            }
            dash.hide();
            if (dash.showing() || dash.up() != null || dash.overlay()) fail("dash: taken down, still thought up");

            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
            if (!dash.show()) fail("dash: not up as a presentation window: " + dash.why);
            if (dash.overlay() || dash.up() == null || !dash.up().endsWith(" 2037")) {
                fail("dash: no overlay allowed, but up as " + dash.up());
            }
            ShadowLooper.idleMainLooper();   // the window's first layout, while its display is there

            org.robolectric.shadows.ShadowDisplayManager.removeDisplay(id);
            ShadowLooper.idleMainLooper();
            if (dash.showing() || dash.up() != null) fail("dash: the dash display went away and the picture is still thought to be up");
            if (dash.show()) fail("dash: up again with the dash display gone");
        } finally {
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
            dash.close();
        }
    }

    /** The mini window (#53) with its widest figures, driving and charging: every figure fits
     *  (the first version cut the % off), and it draws. */
    @Test
    public void liveMini() throws Exception {
        miniCheck("live-mini");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void liveMiniDe() throws Exception {
        miniCheck("live-mini-de");
    }

    @Test
    @Config(qualifiers = "pl-w1280dp-h604dp-land-hdpi")
    public void liveMiniPl() throws Exception {
        miniCheck("live-mini-pl");
    }

    /** The Live page (#53): the top bar is only back, title and the settings button (Pama found
     *  the switches across the top distracting); the settings box holds the mini window, its
     *  two settings and Show on dash; this drive's top speed, peak and regen are figures. All
     *  of it fits, in the longest languages and Thai, landscape and upright. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void livePage() throws Exception {
        livePage("live-page");
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void livePageDe() throws Exception {
        livePage("live-page-de");
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void livePagePlUpright() throws Exception {
        livePage("live-page-pl-upright");
    }

    @Test
    @Config(qualifiers = "fr-w1280dp-h604dp-land-hdpi")
    public void livePageFr() throws Exception {
        livePage("live-page-fr");
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h604dp-land-hdpi")
    public void livePageEs() throws Exception {
        livePage("live-page-es");
    }

    @Test
    @Config(qualifiers = "it-w1280dp-h604dp-land-hdpi")
    public void livePageIt() throws Exception {
        livePage("live-page-it");
    }

    @Test
    @Config(qualifiers = "it-w720dp-h1164dp-port-hdpi")
    public void livePageItUpright() throws Exception {
        livePage("live-page-it-upright");
    }

    @Test
    @Config(qualifiers = "ms-w1280dp-h604dp-land-hdpi")
    public void livePageMs() throws Exception {
        livePage("live-page-ms");
    }

    @Test
    @Config(qualifiers = "th-w1280dp-h604dp-land-hdpi")
    public void livePageTh() throws Exception {
        livePage("live-page-th");
    }

    @Test
    @Config(qualifiers = "th-w720dp-h1164dp-port-hdpi")
    public void livePageThUpright() throws Exception {
        livePage("live-page-th-upright");
    }

    /** #53 (pama84): on a left-hand drive car the settings button sits bottom left and its box
     *  opens above it. Nothing may sit under the button, and the box has to fit. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void livePageLeft() throws Exception {
        livePage("live-page-left", true);
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void livePageDeLeft() throws Exception {
        livePage("live-page-de-left", true);
    }

    @Test
    @Config(qualifiers = "pl-w720dp-h1164dp-port-hdpi")
    public void livePagePlUprightLeft() throws Exception {
        livePage("live-page-pl-upright-left", true);
    }

    @Test
    @Config(qualifiers = "th-w720dp-h1164dp-port-hdpi")
    public void livePageThUprightLeft() throws Exception {
        livePage("live-page-th-upright-left", true);
    }

    private void livePage(String scene) throws Exception {
        livePage(scene, false);
    }

    /** #101: the side camera in the dash's side panel: the right side, the right camera, as the
     *  camera tool sent it, and never an old picture. */
    @Test
    public void sideCamera() throws Exception {
        Bitmap cam = Bitmap.createBitmap(SideCam.W, SideCam.H, Bitmap.Config.RGB_565);
        cam.eraseColor(0xFF0000FF);
        new Canvas(cam).drawRect(0, 0, SideCam.W / 2f, SideCam.H, fillOf(0xFFFF0000));   // left half red
        long now = android.os.SystemClock.elapsedRealtime();
        SideCam.Frame live = new SideCam.Frame(cam, 1, now);
        final int RED = 0xFFFF0000, BLUE = 0xFF0000FF;
        LiveDash.Data d = new LiveDash.Data();
        d.camSide = SideCamPlan.RIGHT;
        d.camInput = 1;
        Bitmap b = camera(d, live, now + 100);
        if (b.getPixel(1400, 390) != RED || b.getPixel(1800, 390) != BLUE) fail("right: not the camera's picture");
        if (b.getPixel(300, 390) != 0 || b.getPixel(960, 390) != 0) fail("right: it reached the other side or the gauge");
        if (b.getPixel(1280, 200) != 0 || b.getPixel(1600, 170) != 0) fail("right: outside its panel");
        if (camera(d, live, now + 400).getPixel(1400, 390) != 0) fail("a picture 400 ms old is still up");
        d.camInput = 3;
        if (camera(d, live, now + 100).getPixel(1400, 390) != 0) fail("the other camera's picture on this side");
        d.camInput = 1;
        d.camSide = SideCamPlan.LEFT;
        b = camera(d, live, now + 100);
        if (b.getPixel(300, 390) == 0 || b.getPixel(1600, 390) != 0) fail("left: wrong side");
        d.camSide = SideCamPlan.NONE;
        if (camera(d, live, now + 100).getPixel(300, 390) != 0) fail("not indicating and still up");
    }

    /** #101: any app on the car can open our main page with extras of its own. None of them may
     *  change which camera is which or turn the picture, and settings left by an earlier test
     *  build (or brought in by a backup) do nothing either. */
    @Test
    public void sideCameraNotSetFromOutside() throws Exception {
        android.content.SharedPreferences p = app().getSharedPreferences(NagService.PREFS, android.content.Context.MODE_PRIVATE);
        p.edit().remove("side_cam_swap").remove("side_cam_flip").commit();
        android.content.Intent i = new android.content.Intent(app(), MainActivity.class)
                .putExtra("camswap", true).putExtra("camflip", true);
        Robolectric.buildActivity(MainActivity.class, i).setup();
        ShadowLooper.idleMainLooper();
        if (p.contains("side_cam_swap") || p.contains("side_cam_flip")) fail("an app that opens the main page can swap or turn the side cameras");
        p.edit().putBoolean("side_cam_swap", true).putBoolean("side_cam_flip", true).commit();
        String line = NagService.sideCamLine(app());
        p.edit().remove("side_cam_swap").remove("side_cam_flip").commit();
        if (line.contains("swapped") || line.contains("mirrored")) fail("old swap and mirror settings still count: " + line);
    }

    private static Paint fillOf(int color) {
        Paint p = new Paint();
        p.setColor(color);
        return p;
    }

    private static Bitmap camera(LiveDash.Data d, SideCam.Frame f, long now) {
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        new LiveDash.Face(app()).drawCamera(new Canvas(b), d, f, now);
        return b;
    }

    /** #118: this drive against recent use on the Live page, every language and both ways up, in
     *  each state it can be in; not there while charging. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void liveCompare() throws Exception {
        liveCompare("live-compare");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void liveCompareUpright() throws Exception {
        liveCompare("live-compare-upright");
    }

    private void liveCompare(String name) throws Exception {
        // state, use, recent, lifetime, long-term, drive mode, plug
        Object[][] states = {{"", 17.3f, 18.5f, 17.9f, false, 0, 0}, {"-sport", 19.6f, 18.5f, 17.9f, false, 2, 0},
                {"-long", 17.3f, 18.5f, 17.9f, true, 1, 0}, {"-first-km", -1f, 18.5f, 17.9f, false, 0, 0},
                {"-no-recent", 17.3f, Float.NaN, Float.NaN, false, 0, 0}, {"-charging", 17.3f, 18.5f, 17.9f, false, 0, 1}};
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(app(), lang);
                LiveActivity a = Robolectric.buildActivity(LiveActivity.class).setup().get();
                liveField(LiveActivity.class, "running").setBoolean(a, false);   // no car here: keep its empty readings off the page
                Thread.sleep(300);
                ShadowLooper.idleMainLooper();
                Class<?> sc = Class.forName("au.jaso.naglab.LiveActivity$Snap");
                java.lang.reflect.Constructor<?> k = sc.getDeclaredConstructor();
                k.setAccessible(true);
                java.lang.reflect.Method show = LiveActivity.class.getDeclaredMethod("show", sc);
                show.setAccessible(true);
                View root = a.getWindow().getDecorView();
                LiveCompare row = (LiveCompare) liveField(LiveActivity.class, "compareRow").get(a);
                View panel = (View) liveField(LiveActivity.class, "drivePanel").get(a);
                for (Object[] st : states) {
                    String scene = name + (lang.equals("en") ? "" : "-" + lang) + st[0];
                    Object snap = k.newInstance();
                    float[] live = {42f, 5200f, (Float) st[2], 29f, 29f, 29f, 29f, 29f};
                    Object[][] set = {{"ok", true}, {"speed", 64f}, {"gear", 4}, {"plug", st[6]}, {"state", st[6]}, {"soc", 72}, {"kw", 6.8f}, {"rest", 277},
                            {"range", 328}, {"real", 308}, {"back", 23}, {"mode", st[5]}, {"regen", 2}, {"driveConfig", 1},
                            {"outKwh", 13.05}, {"inKwh", 10.7}, {"peakOut", 296f}, {"peakIn", 158f}, {"topSpeed", 111f}, {"live", live},
                            {"use", st[1]}, {"life100", st[3]}, {"longTerm", st[4]}};
                    for (Object[] f : set) liveField(sc, (String) f[0]).set(snap, f[1]);
                    show.invoke(a, snap);
                    ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
                    root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
                    root.layout(0, 0, root.getWidth(), root.getHeight());
                    snapshot(root, scene);
                    boolean charging = (Integer) st[6] == 1;
                    if ((row.getVisibility() == View.VISIBLE) == charging) fail(scene + ": the comparison row is " + (charging ? "still there" : "missing"));
                    if (charging) continue;
                    if (!row.over.isEmpty()) fail(scene + ": too long for the row: " + row.over);
                    int has = ((View) panel.getParent()).getHeight();
                    if (panel.getBottom() > has) fail(scene + ": this drive needs " + panel.getBottom() + " px, has " + has);
                    String said = String.valueOf(row.getContentDescription());
                    String want = st[0].equals("-first-km") ? Words.t("live_dash_after1") : st[0].equals("-sport") ? "+1.1"
                            : st[0].equals("-long") ? Words.t("live_dash_vs_long") + " −0.6" : st[0].equals("-no-recent") ? "17.3" : Words.t("live_dash_vs") + " −1.2";
                    if (!said.contains(want)) fail(scene + ": the row says \"" + said + "\", not " + want);
                    // each figure sits over its label
                    TextView[] num = (TextView[]) liveField(LiveActivity.class, "aNum").get(a), lab = (TextView[]) liveField(LiveActivity.class, "aLabel").get(a);
                    for (int i = 0; i < 3; i++) {
                        View figure = (View) num[i].getParent();
                        float off = Math.abs(figure.getLeft() + figure.getWidth() / 2f - (lab[i].getLeft() + lab[i].getWidth() / 2f));
                        if (off > 2) fail(scene + ": figure " + i + " is " + off + " px off its label");
                    }
                    List<TextView> shown = new ArrayList<>();
                    collect(root, shown);
                    textFits(scene, shown);
                }
            }
            if (!problems.isEmpty()) fail(String.join("\n", problems));
        } finally {
            Lang.pick(app(), null);
        }
    }

    private static java.lang.reflect.Field liveField(Class<?> c, String name) throws Exception {
        java.lang.reflect.Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /** #103: the map while driving, on the Live page (Car | Map in the middle), following the car. */
    private void liveMap(String scene) throws Exception {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(NagService.KEY_TRIPS, true)
                .putBoolean(NagService.KEY_ROUTES, true).putBoolean(LiveActivity.KEY_LIVE_MAP, true).commit();
        org.robolectric.Shadows.shadowOf((android.app.Application) app()).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION);
        store(history());
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        File dir = NagService.routesDir(app());
        dir.mkdirs();
        long t0 = NagService.tripNow.start;
        for (int i = 0; i <= 120; i++) {
            float kw = i % 40 < 25 ? 18f + (i % 7) * 4 : -12f;
            Routes.append(dir, new Routes.Point(t0 + i * 4000L, -27.47 + i * 0.0004, 153.02 + Math.sin(i / 15.0) * 0.003, 50f, kw));
        }
        String host = System.getProperty("https.proxyHost"), port = System.getProperty("https.proxyPort");
        System.setProperty("https.proxyHost", "127.0.0.1");
        System.setProperty("https.proxyPort", "9");
        try {
            LiveActivity a = Robolectric.buildActivity(LiveActivity.class).setup().get();
            java.lang.reflect.Method m = LiveActivity.class.getDeclaredMethod("showRoute", java.util.List.class);
            m.setAccessible(true);
            m.invoke(a, Routes.between(dir, t0, System.currentTimeMillis() + 60_000L));
            ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);
            List<TextView> shown = look(a, scene);
            must(scene, shown, Words.t("live_view_car"), Words.t("live_view_map"), RouteMap.CREDIT);
        } finally {
            property("https.proxyHost", host);
            property("https.proxyPort", port);
        }
    }

    @Test
    public void liveMapDriving() throws Exception {
        liveMap("live-map");
    }

    @Test
    @Config(qualifiers = "de-w720dp-h1164dp-port-hdpi")
    public void liveMapUprightDe() throws Exception {
        liveMap("live-map-de-upright");
    }

    private void livePage(String scene, boolean left) throws Exception {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(NagService.KEY_LIVE_MINI, true).putBoolean(NagService.KEY_MINI_HOME, true)
                .putInt(Live.KEY_DRIVER_SIDE, left ? Live.SIDE_LEFT : Live.SIDE_RIGHT).commit();
        synchronized (Live.drive) {
            Live.drive.reset();
            Live.drive.topSpeed = 168.4f;
            Live.drive.peakOut = 389.6f;
            Live.drive.peakIn = 148.2f;
            Live.drive.outKwh = 12.6;
            Live.drive.inKwh = 3.1;
        }
        try {
            LiveActivity a = Robolectric.buildActivity(LiveActivity.class).setup().get();
            ShadowLooper.idleMainLooper();
            // a reading as the page's worker would hand it over: driving, Sport, regen high
            Class<?> sc = Class.forName("au.jaso.naglab.LiveActivity$Snap");
            java.lang.reflect.Constructor<?> k = sc.getDeclaredConstructor();
            k.setAccessible(true);
            Object snap = k.newInstance();
            float[] live = {420f, 8191f, 18.5f, 3f, 2.9f, 2.9f, 3f, 3f};
            Object[][] set = {{"ok", true}, {"speed", 96f}, {"gear", 3}, {"plug", 0}, {"state", 0}, {"soc", 72},
                    {"range", 395}, {"real", 308}, {"back", 25}, {"mode", 3}, {"regen", 3}, {"driveConfig", 2},
                    {"outKwh", 12.6}, {"inKwh", 3.1}, {"peakOut", 389.6f}, {"peakIn", 148.2f}, {"topSpeed", 168.4f}, {"live", live}};
            for (Object[] f : set) {
                java.lang.reflect.Field fd = sc.getDeclaredField((String) f[0]);
                fd.setAccessible(true);
                fd.set(snap, f[1]);
            }
            java.lang.reflect.Method show = LiveActivity.class.getDeclaredMethod("show", sc);
            show.setAccessible(true);
            show.invoke(a, snap);
            ShadowLooper.idleMainLooper();
            View root = a.getWindow().getDecorView();
            List<TextView> shown = new ArrayList<>();
            collect(root, shown);
            if (!shows(shown, Words.t("live_title"))) fail(scene + ": the page title was squeezed out");
            if (shows(shown, Words.t("live_mini_home")) || shows(shown, Words.t("live_dash"))) {
                fail(scene + ": settings still across the top with the box closed");
            }
            for (String f : new String[]{"168", "390", "148"}) {
                boolean found = false;
                for (TextView t : shown) if (t.getText().toString().equals(f)) found = true;
                if (!found) fail(scene + ": this drive's figure " + f + " is missing");
            }
            if (!shows(shown, Words.t("live_top")) || !shows(shown, Words.t("live_peak"))) fail(scene + ": the peak labels are missing");
            textFits(scene, shown);
            settingsButtonPlace(scene, a, root, shown, left);
            snapshot(root, scene);

            // the 12 V check's line, every wording, under the tyres
            java.lang.reflect.Field tf = NagService.class.getDeclaredField("twelve");
            tf.setAccessible(true);
            java.lang.reflect.Field lf = LiveActivity.class.getDeclaredField("twelveLine");
            lf.setAccessible(true);
            TextView tl = (TextView) lf.get(a);
            String[] tn = {"normal", "watch", "low", "very-low", "high"};
            for (int st = 0; st < tn.length; st++) {
                tf.set(null, twelveAt(st));
                a.showTwelve();
                ShadowLooper.idleMainLooper();
                root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
                root.layout(0, 0, root.getWidth(), root.getHeight());
                if (tl.getVisibility() != View.VISIBLE || tl.getText().length() == 0) fail(scene + ": no 12 V line for " + tn[st]);
                List<TextView> one = new ArrayList<>();
                one.add(tl);
                textFits(scene + "-12v-" + tn[st], one);
                List<TextView> all = new ArrayList<>();
                collect(root, all);
                textFits(scene + "-12v-" + tn[st], all);
                if (st == 1 || st == 4) snapshot(root, scene + "-12v-" + tn[st]);
            }
            tf.set(null, new TwelveVolt());
            a.showTwelve();
            if (tl.getVisibility() != View.GONE) fail(scene + ": a 12 V line with no reading");
            tf.set(null, null);

            app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(NagService.KEY_LIVE_DASH, true).commit();
            java.lang.reflect.Method open = LiveActivity.class.getDeclaredMethod("settings", boolean.class);
            open.setAccessible(true);
            open.invoke(a, true);
            ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
            // on a slower computer the page has already looked for a car and found none: show the test reading again
            show.invoke(a, snap);
            root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
            root.layout(0, 0, root.getWidth(), root.getHeight());
            shown = new ArrayList<>();
            collect(root, shown);
            for (String w : new String[]{"live_settings", "live_mini", "live_mini_home", "live_mini_solid", "live_dash", "live_dash_nav_wake", "live_dash_nav_wake_note", "live_dash_over_phone",
                    NagService.adbPermitted(app()) ? "live_dash_over_phone_note" : "live_dash_over_phone_need", "live_dash_side_cam", "live_driver_left"}) {
                boolean found = false;
                for (TextView t : shown) if (t.getText().toString().equalsIgnoreCase(Words.t(w))) found = true;
                if (!found) fail(scene + ": settings box has no " + w);
            }
            // the comfort buttons moved to Start-up (25 Dec)
            for (TextView t : shown) if (t.getText().toString().equalsIgnoreCase(Words.t("comfort_card"))) fail(scene + ": comfort buttons still in Live settings");
            textFits(scene + "-settings", shown);
            boxInside(scene + "-settings", a, root);
            snapshot(root, scene + "-settings");

            if (!problems.isEmpty()) fail(String.join("\n", problems));
        } finally {
            synchronized (Live.drive) {
                Live.drive.reset();
            }
            app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    /** "Open BYD navigation at start" works through the car's debugging, and the switch never
     *  said so (car reports 25 Dec: it failed on 20 of the 43 cars using it). A short line
     *  under the switch's name says it, on one line, and the box still fits: every language,
     *  landscape and upright. */
    @Test
    @Config(qualifiers = "w1280dp-h604dp-land-hdpi")
    public void liveSettingsNavWakeNote() throws Exception {
        liveSettingsNavWakeNote("live-settings");
    }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void liveSettingsNavWakeNoteUpright() throws Exception {
        liveSettingsNavWakeNote("live-settings-upright");
    }

    private void liveSettingsNavWakeNote(String name) throws Exception {
        Context c = app();
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(NagService.KEY_LIVE_MINI, true).putBoolean(NagService.KEY_MINI_HOME, true)
                .putBoolean(NagService.KEY_LIVE_DASH, true).commit();
        try {
            for (String lang : Lang.CODES) {
                Lang.pick(c, lang);
                Lang.apply(c);
                String scene = name + "-" + lang;
                LiveActivity a = Robolectric.buildActivity(LiveActivity.class).setup().get();
                ShadowLooper.idleMainLooper();
                java.lang.reflect.Method open = LiveActivity.class.getDeclaredMethod("settings", boolean.class);
                open.setAccessible(true);
                open.invoke(a, true);
                ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
                View root = a.getWindow().getDecorView();
                root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
                root.layout(0, 0, root.getWidth(), root.getHeight());
                java.lang.reflect.Field bf = LiveActivity.class.getDeclaredField("settingsCard");
                bf.setAccessible(true);
                List<TextView> box = new ArrayList<>();
                collect((View) bf.get(a), box);
                TextView row = null, note = null;
                for (TextView t : box) {
                    if (t.getText().toString().equals(Words.t("live_dash_nav_wake"))) row = t;
                    if (t.getText().toString().equals(Words.t("live_dash_nav_wake_note"))) note = t;
                }
                snapshot(root, scene);
                if (row == null || note == null) {
                    problems.add(scene + ": " + (row == null ? "no Open BYD navigation at start switch" : "no line under the switch saying it needs debugging"));
                    continue;
                }
                if (note.getLayout().getLineCount() != 1) {
                    problems.add(scene + ": \"" + note.getText() + "\" runs to " + note.getLayout().getLineCount() + " lines (shorten the words)");
                }
                // Keep over phone maps (#95): its line too, and the one that says the permission is missing
                java.lang.reflect.Field of = LiveActivity.class.getDeclaredField("overNote");
                of.setAccessible(true);
                TextView over = (TextView) of.get(a);
                boolean granted = NagService.adbPermitted(c);
                if (!over.getText().toString().equals(Words.t(granted ? "live_dash_over_phone_note" : "live_dash_over_phone_need"))) {
                    problems.add(scene + ": the line under Keep over phone maps says \"" + over.getText() + "\" with the permission " + (granted ? "there" : "missing"));
                }
                for (String w : new String[]{"live_dash_over_phone_note", "live_dash_over_phone_need"}) {
                    float px = over.getPaint().measureText(Words.t(w));
                    if (px > over.getWidth() && px > ((View) over.getParent()).getWidth()) {
                        problems.add(scene + ": \"" + Words.t(w) + "\" doesn't fit on one line (" + Math.round(px) + " px, room for "
                                + ((View) over.getParent()).getWidth() + ")");
                    }
                }
                int[] rowAt = new int[2], noteAt = new int[2];
                row.getLocationInWindow(rowAt);
                note.getLocationInWindow(noteAt);
                if (noteAt[1] < rowAt[1] + row.getHeight() || noteAt[1] > rowAt[1] + row.getHeight() + 8 * root.getResources().getDisplayMetrics().density
                        || noteAt[0] != rowAt[0]) {
                    problems.add(scene + ": the debugging line isn't right under the switch's name (name at " + rowAt[0] + "," + rowAt[1]
                            + " " + row.getHeight() + " px tall, line at " + noteAt[0] + "," + noteAt[1] + ")");
                }
                textFits(scene, box);
                boxInside(scene, a, root);
            }
        } finally {
            Lang.pick(c, null);
            Lang.apply(c);
            c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    /** Where Live's settings button is (#53): top right for right-hand drive, bottom left for left,
     *  inside the screen, and on top of no text. */
    private void settingsButtonPlace(String scene, LiveActivity a, View root, List<TextView> shown, boolean left) throws Exception {
        java.lang.reflect.Field bf = LiveActivity.class.getDeclaredField("settingsBtn");
        bf.setAccessible(true);
        View b = (View) bf.get(a);
        if (b == null || !b.isShown()) {
            problems.add(scene + ": no settings button on screen");
            return;
        }
        int[] at = new int[2];
        b.getLocationInWindow(at);
        android.graphics.Rect br = new android.graphics.Rect(at[0], at[1], at[0] + b.getWidth(), at[1] + b.getHeight());
        int w = root.getWidth(), h = root.getHeight();
        if (br.left < 0 || br.top < 0 || br.right > w || br.bottom > h) problems.add(scene + ": settings button off the screen " + br);
        boolean inPlace = left ? br.right < w / 4 && br.top > h * 3 / 4 : br.left > w * 3 / 4 && br.bottom < h / 4;
        if (!inPlace) problems.add(scene + ": settings button not " + (left ? "bottom left" : "top right") + " " + br + " on " + w + "x" + h);
        for (TextView t : shown) {
            if (t.getText().length() == 0 || !t.isShown()) continue;
            int[] tl = new int[2];
            t.getLocationInWindow(tl);
            android.graphics.Rect tr = new android.graphics.Rect(tl[0] + t.getPaddingLeft(), tl[1] + t.getPaddingTop(),
                    tl[0] + t.getWidth() - t.getPaddingRight(), tl[1] + t.getHeight() - t.getPaddingBottom());
            if (android.graphics.Rect.intersects(br, tr)) problems.add(scene + ": settings button covers '" + t.getText() + "'");
        }
    }

    /** A 12 V check in each state, 0 normal .. 4 high, with readings up to now. */
    private static TwelveVolt twelveAt(int st) {
        TwelveVolt t = new TwelveVolt();
        long now = System.currentTimeMillis(), min = 60_000L, day = 86_400_000L;
        int[] v = {13, 12, 12, 11, 15};
        int drives = st == 2 ? 3 : 1;
        for (int d = drives - 1; d >= 0; d--) {
            for (int i = 4; i >= 0; i--) t.add(now - d * day - i * min, v[st]);
        }
        if (t.status(now) != new int[]{TwelveVolt.NORMAL, TwelveVolt.WATCH, TwelveVolt.LOW, TwelveVolt.VERY, TwelveVolt.OVER}[st]) {
            throw new AssertionError("12 V test state " + st + " came out " + t.status(now));
        }
        return t;
    }

    /** The Live page's settings box ends inside the screen (no row lost below the edge). */
    private void boxInside(String scene, LiveActivity a, View root) throws Exception {
        java.lang.reflect.Field f = LiveActivity.class.getDeclaredField("settingsCard");
        f.setAccessible(true);
        View box = (View) f.get(a);
        if (box == null) return;
        // Android ends the box at the screen's edge and squeezes its last rows (28 Dec, the eighth
        // row): as tall as it wants to be, or something in it is cut
        int has = box.getHeight();
        box.measure(View.MeasureSpec.makeMeasureSpec(box.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        if (box.getMeasuredHeight() > has) {
            problems.add(scene + ": the settings box needs " + box.getMeasuredHeight() + " px and has " + has + ": its last row is squeezed");
        }
        int[] at = new int[2];
        box.getLocationInWindow(at);
        if (at[1] + box.getHeight() > root.getHeight()) {
            problems.add(scene + ": the settings box runs " + (at[1] + box.getHeight() - root.getHeight())
                    + " px off the bottom");
        }
    }

    /** #73: with "Debugging is off" showing in the side menu, About went off the bottom of the
     *  1280 x 604 window and the menu didn't scroll. About must stay fully on screen. */
    @Test
    public void aboutReachableHelperOff() throws Exception { aboutReachable("about-helper-off"); }

    @Test
    @Config(qualifiers = "de-w1280dp-h604dp-land-hdpi")
    public void aboutReachableHelperOffDe() throws Exception { aboutReachable("about-helper-off-de"); }

    private void aboutReachable(String scene) throws Exception {
        Lang.apply(app());
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .remove(HelperPing.KEY_PING).remove(HelperPing.KEY_BOOT).commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        java.lang.reflect.Field msg = MainActivity.class.getDeclaredField("helperMsg");
        msg.setAccessible(true);
        msg.set(a, Words.t("svc_helper_debug_off"));
        java.lang.reflect.Method r = MainActivity.class.getDeclaredMethod("renderShell");
        r.setAccessible(true);
        r.invoke(a);
        ShadowLooper.idleMainLooper();
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
        root.layout(0, 0, root.getWidth(), root.getHeight());
        snapshot(root, scene);
        java.lang.reflect.Field f = MainActivity.class.getDeclaredField("menuAbout");
        f.setAccessible(true);
        TextView ab = (TextView) f.get(a);
        if (ab == null) { fail(scene + ": no About line in the menu"); return; }
        java.lang.reflect.Field h = MainActivity.class.getDeclaredField("helperLine");
        h.setAccessible(true);
        TextView line = (TextView) h.get(a);
        if (line.getVisibility() != View.VISIBLE) fail(scene + ": the debugging line isn't showing");
        int[] at = new int[2];
        ab.getLocationInWindow(at);
        if (ab.getVisibility() != View.VISIBLE || ab.getHeight() == 0 || at[1] + ab.getHeight() > root.getHeight()) {
            fail(scene + ": About runs " + (at[1] + ab.getHeight() - root.getHeight()) + " px off the bottom");
        }
        line.getLocationInWindow(at);
        if (at[1] + line.getHeight() > root.getHeight()) fail(scene + ": the debugging line is cut off");
    }

    /** D65: the helper runs (the installer started it) but the car never allowed the app's own
     *  key. The menu says so, all of it readable in every language, with About still on screen, and
     *  a tap asks the car. Allowed: the line is gone. */
    @Test
    public void keyLine() throws Exception { keyLineAll("key-line"); }

    @Test
    @Config(qualifiers = "w720dp-h1164dp-port-hdpi")
    public void keyLineUpright() throws Exception { keyLineAll("key-line-upright"); }

    private void keyLineAll(String name) throws Exception {
        java.lang.reflect.Method r = MainActivity.class.getDeclaredMethod("renderShell");
        r.setAccessible(true);
        java.lang.reflect.Field h = MainActivity.class.getDeclaredField("helperLine"),
                f = MainActivity.class.getDeclaredField("menuAbout"), tf = MainActivity.class.getDeclaredField("tipLine");
        h.setAccessible(true);
        f.setAccessible(true);
        tf.setAccessible(true);
        store(history());
        NagService.live = car(false, 0, 0, 0, 45, 240, 12114.8f, 2241.2f);
        try {
            for (String lang : Lang.CODES) {
                String scene = lang + "-" + name;
                Lang.pick(app(), lang);
                HelperSetup.keyRefused = true;
                HelperSetup.portClosed = false;   // an earlier scene's helper run found no adb here
                org.robolectric.android.controller.ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class).setup();
                MainActivity a = ac.get();
                r.invoke(a);
                ShadowLooper.idleMainLooper();
                View root = a.getWindow().getDecorView();
                root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
                root.layout(0, 0, root.getWidth(), root.getHeight());
                snapshot(root, scene);
                TextView line = (TextView) h.get(a), ab = (TextView) f.get(a);
                if (line.getVisibility() != View.VISIBLE) { problems.add(scene + ": the key line isn't showing"); ac.pause().stop().destroy(); continue; }
                if (!line.getText().toString().equals(Words.t("main_helper_key"))) problems.add(scene + ": the line says " + line.getText());
                if (line.getLineCount() > line.getMaxLines()) problems.add(scene + ": the key line needs " + line.getLineCount() + " lines");
                int[] at = new int[2];
                for (TextView v : new TextView[]{line, ab}) {
                    if (v == null) continue;
                    v.getLocationInWindow(at);
                    if (v.getHeight() == 0 || at[1] + v.getHeight() > root.getHeight()) problems.add(scene + ": off the bottom: " + v.getText());
                }
                if (!line.hasOnClickListeners()) problems.add(scene + ": a tap does nothing");
                TextView tip = (TextView) tf.get(a);
                if (tip != null) {   // the side menu: the coffee line stays, and no menu row is pushed out of sight
                    if (tip.getVisibility() != View.VISIBLE || tip.getHeight() == 0 || !Words.t("tip_button").contentEquals(tip.getText())) {
                        problems.add(scene + ": no coffee line beside the key line");
                    }
                    View up = (View) ((View) tip.getParent()).getParent();
                    android.widget.ScrollView menu = (android.widget.ScrollView) ((android.view.ViewGroup) up).getChildAt(0);
                    int over = menu.getChildAt(0).getHeight() - menu.getHeight();
                    if (over > 0) problems.add(scene + ": the menu is " + over + " px too tall");
                }
                HelperSetup.keyRefused = false;
                r.invoke(a);
                if (line.getVisibility() == View.VISIBLE) problems.add(scene + ": allowed, and the line is still there");
                ac.pause().stop().destroy();   // or its own look at the key lands in the next language
            }
        } finally {
            HelperSetup.keyRefused = false;
            Lang.pick(app(), null);
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    private static void snapshot(View root, String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(Math.max(1, root.getWidth()), Math.max(1, root.getHeight()), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(b));
        File dir = new File(System.getProperty("screens.out", "build/screens"));
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    /** #86 (sbormann): the comfort buttons card on the home screen. Right-hand drive with a
     *  heated wheel (the passenger's pair left, the wheel, the driver's pair right), left-hand
     *  drive without one, and a card with no readings yet (dashes, never "off"). Every caption
     *  fits in every language, and a tap reaches the button under the finger. */
    @Test
    public void comfortCard() throws Exception {
        String[] langs = {"en", "de", "fr", "es", "it", "pl", "ms", "th"};
        Context c = app();
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        final List<Integer> taps = new ArrayList<>();
        ComfortCard m = new ComfortCard(c, taps::add);
        try {
            for (String lang : langs) {
                Lang.pick(c, lang);
                Lang.apply(c);
                int[] rhd = Comfort.order(false, true), lhd = Comfort.order(true, false);
                int[] lit = {2, 0, 3, 1, 2};   // driver heat high, fan off, wheel high, passenger heat low, fan high
                int[] none = {-1, -1, -1, -1, -1};
                comfortScene(m, "comfort-rhd-" + lang, rhd, lit, false);
                comfortScene(m, "comfort-lhd-" + lang, lhd, lit, true);
                comfortScene(m, "comfort-no-reading-" + lang, rhd, none, false);
                String said = String.valueOf(m.card.getContentDescription());
                if (!said.contains(Words.t("dp_no_reading")) || said.contains(Words.t("off") + ",")) {
                    fail("comfort-no-reading-" + lang + ": a button with no reading isn't said as no reading: " + said);
                }
                // #49: the Tow button at the end, off and on (orange), and the card with it alone
                int[] withTow = Comfort.withTow(rhd, true, true);
                comfortScene(m, "comfort-tow-off-" + lang, withTow, new int[]{2, 0, 3, 1, 2, 0}, false);
                comfortScene(m, "comfort-tow-on-" + lang, withTow, new int[]{2, 0, 3, 1, 2, 1}, false);
                comfortScene(m, "comfort-tow-only-" + lang, Comfort.withTow(rhd, false, true), new int[]{-1, -1, -1, -1, -1, 1}, false);
                // most see-through it goes (owner photo 25 Dec: the icons vanished on a light map)
                c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(Comfort.KEY_SOLID, 0).commit();
                comfortScene(m, "comfort-see-through-" + lang, rhd, lit, false);
                c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().remove(Comfort.KEY_SOLID).commit();
            }
            Lang.pick(c, "en");
            Lang.apply(c);
            // a tap on each button of the right-hand drive card reaches that button
            m.hide();
            int[] rhd = Comfort.order(false, true);
            m.show(rhd, new int[]{0, 0, 0, 0, 0}, false);
            ComfortCard.Face v = m.card;
            v.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
            float dn = c.getResources().getDisplayMetrics().density;
            for (int i = 0; i < rhd.length; i++) {
                float x = (ComfortCard.PAD_DP + i * (ComfortCard.BTN_DP + ComfortCard.GAP_DP) + ComfortCard.BTN_DP / 2f) * dn;
                touch(v, android.view.MotionEvent.ACTION_DOWN, x, 40 * dn);
                touch(v, android.view.MotionEvent.ACTION_UP, x, 40 * dn);
            }
            if (!taps.toString().equals("[3, 4, 2, 0, 1]")) fail("comfort taps reached " + taps + ", want [3, 4, 2, 0, 1]");
            // a swipe that starts on the card presses nothing
            taps.clear();
            touch(v, android.view.MotionEvent.ACTION_DOWN, 40 * dn, 40 * dn);
            touch(v, android.view.MotionEvent.ACTION_MOVE, 200 * dn, 40 * dn);
            touch(v, android.view.MotionEvent.ACTION_UP, 200 * dn, 40 * dn);
            if (!taps.isEmpty()) fail("comfort: a swipe pressed " + taps);
        } finally {
            m.hide();
            Lang.pick(c, null);
            Lang.apply(c);
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
        if (!problems.isEmpty()) fail(String.join("\n", problems));
    }

    private static void touch(View v, int action, float x, float y) {
        android.view.MotionEvent e = android.view.MotionEvent.obtain(0, 0, action, x, y, 0);
        v.dispatchTouchEvent(e);
        e.recycle();
    }

    private void comfortScene(ComfortCard m, String name, int[] order, int[] levels, boolean left) throws Exception {
        m.hide();
        if (!m.show(order, levels, left)) fail(name + ": not up with the overlay allowed: " + m.why);
        ComfortCard.Face v = m.card;
        v.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
        float dn = app().getResources().getDisplayMetrics().density;
        if (Math.abs(v.getWidth() - ComfortCard.widthDp(order.length) * dn) > 1) fail(name + ": " + v.getWidth() + " px wide, not its size");
        if (ComfortCard.BTN_DP < 56) fail(name + ": buttons under 56 dp");
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(0xFF3A6EA5);   // something behind it
        v.draw(cv);
        if (!v.over.isEmpty()) problems.add(name + ": " + v.over);
        File dir = new File(System.getProperty("screens.out", "build/screens"));
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    private void miniCheck(String name) throws Exception {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        LiveMini m = new LiveMini(app());
        try {
            if (!m.show()) fail("mini: not up with the overlay allowed: " + m.why);
            LiveMini.Data drive = new LiveMini.Data();
            drive.kw = -148.6f;
            drive.ps = true;
            drive.per100 = 28.8f;
            drive.real = 485;
            drive.soc = 100;
            drive.preheat = Preheat.WARMING;
            LiveMini.Data charge = new LiveMini.Data();
            charge.charging = true;
            charge.chargeKw = 238.4f;
            charge.soc = 100;
            charge.rest = 599;
            charge.perHour = 1250;
            charge.real = 1185;   // the widest range figure
            charge.preheat = Preheat.READY;
            drive.mode = 2;
            drive.awd = true;
            LiveMini.Data regen = new LiveMini.Data();
            regen.kw = -96f;
            regen.per100 = 16.4f;
            regen.real = 312;
            regen.soc = 9;
            regen.mode = 1;
            regen.style = DashStyle.of(DashStyle.BAR, DashStyle.RED, DashStyle.R_GREEN, DashStyle.T_DRIVE, DashStyle.T_RANGE);
            LiveMini.Data power = new LiveMini.Data();
            power.kw = 288f;
            power.per100 = 24.1f;
            power.real = 268;
            power.soc = 64;
            power.mode = 2;
            power.awd = true;
            String[] tag = {"-drive", "-charge", "-regen", "-power"};
            int i = 0;
            for (LiveMini.Data d : new LiveMini.Data[]{drive, charge, regen, power}) {
                m.update(d);
                LiveMini.Face v = m.card;
                v.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
                float dn = app().getResources().getDisplayMetrics().density;
                if (Math.abs(v.getWidth() - LiveMini.W_DP * dn) > 1 || Math.abs(v.getHeight() - LiveMini.H_DP * dn) > 1) {
                    fail("mini " + name + ": " + v.getWidth() + " x " + v.getHeight() + " px, not its fixed size");
                }
                Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
                for (int f = 0; f < 120; f++) v.draw(new Canvas(b));   // let the eased meter settle (16 ms a frame)
                Canvas c = new Canvas(b);
                c.drawColor(0xFF3A6EA5);   // something behind it, to see the see-through
                v.draw(c);
                if (!v.over.isEmpty()) fail("mini " + name + tag[i] + ": " + v.over);
                File dir = new File(System.getProperty("screens.out", "build/screens"));
                dir.mkdirs();
                try (FileOutputStream o = new FileOutputStream(new File(dir, name + tag[i++] + ".png"))) {
                    b.compress(Bitmap.CompressFormat.PNG, 100, o);
                }
            }
        } finally {
            m.hide();
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
    }

    /** The Live page's power dial, drawn alone at a typical size. */
    @Test
    public void liveDial() throws Exception {
        LiveDial p = new LiveDial(app());
        p.scale(-100, 250, 0, 10, 50, 212.5f);
        p.look(0xFFFF453A, true);
        p.value(96f, 140f, -30f);
        p.centre("96", "kW", "Power", MainActivity.SUB);
        p.top("SPORT", 0xFFFF453A, "Regen High", MainActivity.ACCENT, true);
        p.bottom("72 %", MainActivity.TEXT, "Recent use  18.5 kWh/100");
        LiveDial s = new LiveDial(app());
        s.scale(0, 200, 0, 5, 20, Float.NaN);
        s.look(MainActivity.TEXT, false);
        s.value(64f, Float.NaN, Float.NaN);
        s.centre("64", "km/h", "", MainActivity.SUB);
        s.gears(new String[]{"P", "R", "N", "D"}, 3);
        s.bottom("395 km", MainActivity.TEXT, "At your driving  ~308 km");
        int w = 560;
        Bitmap b = Bitmap.createBitmap(w * 2, w, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(MainActivity.BG);
        for (LiveDial d : new LiveDial[]{s, p}) {
            d.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY));
            d.layout(0, 0, w, w);
            for (int i = 0; i < 60; i++) d.draw(new Canvas(Bitmap.createBitmap(w, w, Bitmap.Config.ARGB_8888)));
        }
        s.draw(c);
        c.translate(w, 0);
        p.draw(c);
        File dir = new File(System.getProperty("screens.out", "build/screens"));
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, "live-dials.png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    /** Live on the dash by day: the same picture in its day colours, for the dash's light theme.
     *  The night colours are the app's own, so they are held to them here. */
    @Test
    public void liveDashDay() throws Exception {
        dashPicture("live-dash-day", 0, 3, 42f, 12.6, 3.1, 0.82, 18.5f, true);
        dashPicture("live-dash-day-regen", 2, 3, -28f, 0.6, 0.15, 0.04, 17.2f, true);
        dashPicture("live-dash-day-eco", 1, 2, 96f, 31.4, 6.9, 1.4, 19.1f, true);
        dashPicture("live-dash-day-snow", 3, 2, 0f, 0, 0, 0, Float.NaN, true);
        Live.DashLook n = Live.DashLook.NIGHT;
        if (n.text != MainActivity.TEXT || n.sub != MainActivity.SUB || n.dim != MainActivity.DIM
                || n.accent != MainActivity.ACCENT || n.accentText != MainActivity.ACCENT_TEXT) {
            fail("the dash's night colours have drifted from the app's own");
        }
    }

    /** Live on the dash follows the car's day and night: put up by day it is in its day colours,
     *  and it turns with the car while it is up. */
    @Test
    public void dashDayAndNight() throws Exception {
        org.robolectric.RuntimeEnvironment.setQualifiers("+notnight");
        int id = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w1920dp-h720dp-mdpi");
        if (id != LiveDash.DISPLAY) fail("the test's second display has number " + id + ", the dash is " + LiveDash.DISPLAY);
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        LiveDash dash = new LiveDash(app());
        try {
            if (!dash.show() || !dash.day()) fail("dash: put up by day, not in its day colours (" + dash.why + ")");
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            org.robolectric.RuntimeEnvironment.setQualifiers("+night");
            dash.update(new LiveDash.Data());
            if (dash.day()) fail("dash: night fell, still in its day colours");
            org.robolectric.RuntimeEnvironment.setQualifiers("+notnight");
            dash.update(new LiveDash.Data());
            if (!dash.day()) fail("dash: day came, still in its night colours");
            dash.hide();
            if (dash.day()) fail("dash: taken down, still says day colours");
        } finally {
            dash.close();
        }
    }

    /** Power in PS on the dash pictures (pama84's setting: the regen scale then runs to -200). */
    private static boolean dashPs;
    /** Comparing with the long-term average (#53, syonius) on the dash pictures. */
    private static boolean dashLong;

    /** #53 (pama84, IMG_4529): before driving, in PS, Sport, in each language. The "shows after the
     *  first stretch" line ran over the comparison scale in German, and the regen word ran into
     *  the -100 figure. */
    /** #89 (prochford783, GUDRTJ): the dash leads with the car's trip counter, as the Trips tab,
     *  and keeps the motor-only figure beside the unit. That line fits in every language, by
     *  night and day, for his drive and for a long one with a worse motor figure. */
    @Test
    public void dashCarTripEveryLanguage() throws Exception {
        Trips.Trip his = new Trips.Trip();
        his.km = 5.6f;
        his.kwh = 1.2f;
        Trips.Trip longOne = new Trips.Trip();
        longOne.km = 128.6f;
        longOne.kwh = 30.1f;
        try {
            for (String lang : new String[]{"en", "de", "fr", "es", "it", "pl", "ms", "th"}) {
                Lang.pick(app(), lang);
                dashTrip = his;
                dashPicture("dash-89-" + lang, 0, 2, 42f, 5.9, 1.2, 0.232, 18.5f);
                dashPicture("dash-89-day-" + lang, 0, 2, 42f, 5.9, 1.2, 0.232, 18.5f, true);
                dashTrip = longOne;
                dashPicture("dash-89-long-" + lang, 2, 2, -96f, 126.2, 35.8, 4.1, 18.5f);
            }
        } finally {
            dashTrip = null;
            Lang.pick(app(), null);
        }
    }

    /** Battery % on the dash pictures (#90: under 15 the range moves to the left column). */
    private static int dashSoc = 72;

    /** #90 (BeanDoge, AU Sealion 7): under 15% BYD's "plug car in on time" warning covers the
     *  right of the dash, where the range is. Under 15% range and this drive swap columns, in
     *  every language, by night and day, nothing cut off; above 20% they're back. By day (no
     *  shading behind the columns) the swapped left column is the usual right one moved over,
     *  pixel for pixel, and the other way round. */
    @Test
    public void dashRangeSideEveryLanguage() throws Exception {
        try {
            for (String lang : new String[]{"en", "de", "fr", "es", "it", "pl", "ms", "th"}) {
                Lang.pick(app(), lang);
                dashSoc = 12;
                dashPicture("dash-90-low-" + lang, 0, 2, 42f, 12.6, 3.1, 0.82, 18.5f);
                Bitmap low = dashPicture("dash-90-low-day-" + lang, 0, 2, 42f, 12.6, 3.1, 0.82, 18.5f, true);
                dashSoc = 72;
                Bitmap usual = dashPicture("dash-90-usual-day-" + lang, 0, 2, 42f, 12.6, 3.1, 0.82, 18.5f, true);
                // the columns: x 110..550 and 1370..1810 (1260 apart), y between the frame's lines
                int moved = 1260;
                float a = sameShare(low, 100, usual, 100 + moved), b = sameShare(low, 100 + moved, usual, 100);
                if (a < 0.995f || b < 0.995f) {
                    fail("dash-90-" + lang + ": columns not swapped under 15% (range now left: " + a + ", drive now right: " + b + ")");
                }
                if (sameShare(low, 100, usual, 100) > 0.98f) fail("dash-90-" + lang + ": the left column didn't change under 15%");
            }
        } finally {
            dashSoc = 72;
            Lang.pick(app(), null);
        }
        // the picture keeps its side between 15 and 20 (hysteresis) and comes back above 20
        LiveDash.Face f = new LiveDash.Face(app());
        StringBuilder seen = new StringBuilder();
        for (int soc : new int[]{30, 14, 18, 20, 21, 17}) {
            LiveDash.Data d = new LiveDash.Data();
            d.soc = soc;
            f.set(d);
            seen.append(f.rangeLeft() ? 'L' : 'R');
        }
        if (!"RLLLRR".contentEquals(seen)) fail("dash-90: sides for 30,14,18,20,21,17% were " + seen + ", want RLLLRR");
    }

    /** #90 is for the Sealion 7. On the Shark 6 (a plug-in hybrid: its engine holds or charges
     *  the battery, a low % is everyday and no reason to plug in) range and this drive stay
     *  where they are at any battery %: the 12% picture has the 72% picture's columns. */
    @Test
    public void dashRangeStaysRightOnTheShark() throws Exception {
        Trips.setCar(CarModel.SHARK_6);
        try {
            dashSoc = 12;
            Bitmap low = dashPicture("dash-90-shark-low-day", 3, 2, 42f, 12.6, 3.1, 0.82, 18.5f, true);
            dashSoc = 72;
            Bitmap usual = dashPicture("dash-90-shark-usual-day", 3, 2, 42f, 12.6, 3.1, 0.82, 18.5f, true);
            float left = sameShare(low, 100, usual, 100), right = sameShare(low, 100 + 1260, usual, 100 + 1260);
            if (left < 0.995f || right < 0.995f) {
                fail("dash-90-shark: the columns moved at 12% on a plug-in hybrid (left alike: " + left + ", right alike: " + right + ")");
            }
            LiveDash.Face f = new LiveDash.Face(app());
            StringBuilder seen = new StringBuilder();
            for (int soc : new int[]{30, 14, 5, 18, 21}) {
                LiveDash.Data d = new LiveDash.Data();
                d.soc = soc;
                f.set(d);
                seen.append(f.rangeLeft() ? 'L' : 'R');
            }
            if (!"RRRRR".contentEquals(seen)) fail("dash-90-shark: sides for 30,14,5,18,21% were " + seen + ", want RRRRR");
        } finally {
            dashSoc = 72;
            Trips.setCar(CarModel.SEALION_7);
        }
    }

    /** Share of pixels alike (each colour within 24) in a column-sized box at ax in a and bx in b. */
    private static float sameShare(Bitmap a, int ax, Bitmap b, int bx) {
        int same = 0, all = 0;
        for (int y = 200; y < 586; y++) {
            for (int x = 0; x < 460; x++) {
                int p = a.getPixel(ax + x, y), q = b.getPixel(bx + x, y);
                all++;
                if (Math.abs(((p >> 16) & 255) - ((q >> 16) & 255)) <= 24 && Math.abs(((p >> 8) & 255) - ((q >> 8) & 255)) <= 24
                        && Math.abs((p & 255) - (q & 255)) <= 24) same++;
            }
        }
        return same / (float) all;
    }

    @Test
    public void dashBeforeDriveEveryLanguage() throws Exception {
        dashPs = true;
        try {
            for (String lang : new String[]{"en", "de", "fr", "es", "it", "pl", "ms", "th"}) {
                Lang.pick(app(), lang);
                dashPicture("dash-before-" + lang, 2, 2, 3f, 0, 0, 0, 18.5f);
                dashPicture("dash-compare-" + lang, 2, 2, -96f, 12.6, 3.1, 0.82, 18.5f);
                dashLong = true;
                dashPicture("dash-long-" + lang, 2, 2, -96f, 12.6, 3.1, 0.82, 18.5f);
                dashLong = false;
            }
            dashPs = false;
            Lang.pick(app(), "de");
            dashPicture("dash-before-de-kw", 2, 2, 3f, 0, 0, 0, 18.5f);
        } finally {
            dashPs = false;
            dashLong = false;
            Lang.pick(app(), null);
        }
    }

    private void dashPicture(String name, int mode, int regen, float kw, double km, double out, double in, float per100)
            throws Exception {
        dashPicture(name, mode, regen, kw, km, out, in, per100, false);
    }

    private Bitmap dashPicture(String name, int mode, int regen, float kw, double km, double out, double in, float per100,
            boolean day) throws Exception {
        Lang.apply(app());   // the words in this test's language, not the last one's
        LiveDash.Data d = new LiveDash.Data();
        d.ok = true;
        d.power = kw;
        d.mode = mode;
        d.regen = regen;
        d.real = 308;
        d.per100 = per100;
        d.km = km;
        d.outKwh = out;
        d.inKwh = in;
        d.back = Live.backPct(out, in);
        d.peakOut = Math.max(0, kw) + 60;
        d.peakIn = 30;
        d.style = look;
        d.soc = dashSoc;
        d.preheat = preheat;
        d.ps = dashPs;
        d.longTerm = dashLong;
        d.life100 = 16.9f;   // the owner's car's lifetime average
        d.trip = dashTrip;
        if (song != null) song.accept(d);
        LiveDash.Face f = new LiveDash.Face(app());
        f.look(day);
        f.set(d);
        f.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        f.layout(0, 0, 1920, 720);
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        for (int i = 0; i < 120; i++) f.draw(new Canvas(b));   // let the eased power settle (16 ms a frame)
        f.draw(new Canvas(b));
        if (!f.over.isEmpty()) fail(name + ": doesn't fit " + f.over);
        // the ground is the look's own, corner to corner: black at night, BYD's day grey by day
        int want = Live.dashLook(day).bg;
        if (b.getPixel(4, 4) != want || b.getPixel(1915, 715) != want) {
            fail(name + ": the ground is " + Integer.toHexString(b.getPixel(4, 4)) + " / " + Integer.toHexString(b.getPixel(1915, 715))
                    + ", not " + Integer.toHexString(want));
        }
        File dir = new File(System.getProperty("screens.out", "build/screens"));
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
        return b;
    }

    // ---- Drawing and checking

    private List<TextView> check(String name, int tab) throws Exception {
        return look(openTab(tab), name);
    }

    private static MainActivity openTab(int tab) {
        app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(MainActivity.KEY_TAB, tab).commit();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS);   // tab fade, bars, one refresh
        return a;
    }

    /** Draws the screen as it is now on an activity that's already open, and checks it. */
    private List<TextView> look(android.app.Activity a, String name) throws Exception {
        View decor = a.getWindow().getDecorView();

        File out = new File(System.getProperty("screens.out", "build/screens"));
        out.mkdirs();
        Bitmap b = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(b));
        try (FileOutputStream o = new FileOutputStream(new File(out, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }

        List<TextView> shown = new ArrayList<>();
        collect(decor, shown);
        try (PrintWriter w = new PrintWriter(new File(out, name + ".txt"), "UTF-8")) {
            w.println(decor.getWidth() + " x " + decor.getHeight());
            for (TextView t : shown) {
                int[] at = new int[2];
                t.getLocationInWindow(at);
                w.println(at[0] + "," + at[1] + " " + t.getWidth() + "x" + t.getHeight() + " "
                        + Math.round(t.getTextSize()) + "px  " + t.getText());
            }
        }
        textFits(name, shown);
        figuresApart(name, shown);
        topsWhole(name, shown);
        if (!problems.isEmpty()) fail(String.join("\n", problems));
        return shown;
    }

    private static boolean thai(char c) {
        return Character.UnicodeScript.of(c) == Character.UnicodeScript.THAI;
    }

    private static boolean shows(List<TextView> shown, String text) {
        for (TextView t : shown) if (t.getText().toString().contains(text)) return true;
        return false;
    }

    /** Some piece of text on the screen is exactly this. */
    private static boolean exactly(List<TextView> shown, String text) {
        for (TextView t : shown) if (t.getText().toString().equals(text)) return true;
        return false;
    }

    /** Where the first piece of text that is exactly this sits in the window (x, y). */
    private static int[] at(List<TextView> shown, String text) {
        for (TextView t : shown) {
            if (!t.getText().toString().equals(text)) continue;
            int[] xy = new int[2];
            t.getLocationInWindow(xy);
            return xy;
        }
        fail("\"" + text + "\" isn't on the screen");
        return null;
    }

    /** Some piece of text on the screen is, as a whole, of this form. */
    private static boolean matches(List<TextView> shown, String form) {
        for (TextView t : shown) if (t.getText().toString().matches(form)) return true;
        return false;
    }

    private static void allText(View v, List<TextView> out) {
        if (v instanceof TextView && ((TextView) v).getText().length() > 0) out.add((TextView) v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) allText(g.getChildAt(i), out);
        }
    }

    private static void collect(View v, List<TextView> out) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() == 0f) return;
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t.getText() != null && t.getText().toString().trim().length() > 0
                    && t.getLayout() != null && t.getWidth() > 0
                    && t.getGlobalVisibleRect(new Rect())) {
                out.add(t);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    /** Every piece of text is all there: not cut at the side, not ending in "...", no lines lost. */
    private void textFits(String scene, List<TextView> shown) {
        for (TextView t : shown) {
            Layout l = t.getLayout();
            String what = scene + ": \"" + t.getText() + "\" ";
            int room = t.getWidth() - t.getTotalPaddingLeft() - t.getTotalPaddingRight();
            for (int i = 0; i < l.getLineCount(); i++) {
                if (l.getLineMax(i) > room + 1f) {
                    problems.add(what + "is cut off: it needs " + Math.round(l.getLineMax(i))
                            + " px and has " + room);
                }
                if (l.getEllipsisCount(i) > 0) problems.add(what + "ends in ...");
                // a word split across two lines: there wasn't room for even one word (a button
                // squeezed by its neighbours showed "Schlie" over "ßen")
                int end = l.getLineEnd(i);
                CharSequence s = l.getText();
                if (i + 1 < l.getLineCount() && end > 0 && end < s.length()
                        && Character.isLetterOrDigit(s.charAt(end - 1)) && Character.isLetterOrDigit(s.charAt(end))
                        // Thai has no spaces: lines break between words by dictionary, so two
                        // Thai letters either side of a break is the normal case
                        && !(thai(s.charAt(end - 1)) && thai(s.charAt(end)))) {
                    problems.add(what + "is split in the middle of a word (\"" + s.subSequence(l.getLineStart(i), end)
                            + "\" / \"" + s.subSequence(end, l.getLineEnd(i + 1)) + "\")");
                }
            }
            // not enough height for its own lines: the bottom of the letters is sliced off
            int lines = t.getMaxLines() > 0 ? Math.min(l.getLineCount(), t.getMaxLines()) : l.getLineCount();
            int tall = l.getLineBottom(lines - 1) + t.getCompoundPaddingTop() + t.getCompoundPaddingBottom();
            if (tall > t.getHeight() + 2) {
                problems.add(what + "is cut off at the bottom: it needs " + tall + " px of height and has "
                        + t.getHeight());
            }
            if (t.getMaxLines() > 0 && l.getLineCount() > t.getMaxLines()) {
                problems.add(what + "runs to " + l.getLineCount() + " lines, " + t.getMaxLines() + " shown");
            }
            Rect seen = new Rect();
            t.getGlobalVisibleRect(seen);
            if (seen.width() < t.getWidth()) {
                problems.add(what + "is cut at the side by what's around it (" + seen.width()
                        + " of " + t.getWidth() + " px showing)");
            }
        }
    }

    /** The tops of the letters are on screen: a row lining text up by baseline pushed the
     *  Charging battery % 37 px up out of its row, which sliced its top off (#48). */
    private void topsWhole(String scene, List<TextView> shown) {
        for (TextView t : shown) {
            CharSequence s = t.getText();
            Layout l = t.getLayout();
            if (s == null || s.toString().trim().isEmpty() || l == null) continue;
            Rect seen = new Rect();
            if (!t.getGlobalVisibleRect(seen)) continue;
            int[] at = new int[2];
            t.getLocationInWindow(at);
            Rect ink = new Rect();
            String first = s.subSequence(l.getLineStart(0), l.getLineEnd(0)).toString();
            t.getPaint().getTextBounds(first, 0, first.length(), ink);
            int inkTop = at[1] + t.getTotalPaddingTop() + l.getLineBaseline(0) + ink.top;
            if (inkTop < seen.top - 1) {
                problems.add(scene + ": \"" + s + "\" has its top cut off (" + (seen.top - inkTop) + " px)");
            }
        }
    }

    /** Big figures side by side read as separate figures: at least 0.3 of their height apart. */
    private void figuresApart(String scene, List<TextView> shown) {
        float big = 40 * app().getResources().getDisplayMetrics().scaledDensity;
        List<int[]> spans = new ArrayList<>();   // left, right, top, bottom, index
        for (int i = 0; i < shown.size(); i++) {
            TextView t = shown.get(i);
            if (t.getTextSize() < big) continue;
            int[] at = new int[2];
            t.getLocationInWindow(at);
            int left = at[0] + t.getTotalPaddingLeft() + Math.round(t.getLayout().getLineLeft(0));
            int right = left + Math.round(t.getLayout().getLineMax(0));
            spans.add(new int[]{left, right, at[1], at[1] + t.getHeight(), i});
        }
        Collections.sort(spans, (x, y) -> x[0] - y[0]);
        for (int i = 0; i + 1 < spans.size(); i++) {
            int[] p = spans.get(i), n = spans.get(i + 1);
            if (p[3] <= n[2] || n[3] <= p[2]) continue;   // not on the same line
            TextView pt = shown.get(p[4]), nt = shown.get(n[4]);
            float need = 0.3f * Math.min(pt.getTextSize(), nt.getTextSize());
            int gap = n[0] - p[1];
            if (gap < need) {
                problems.add(scene + ": \"" + pt.getText() + "\" and \"" + nt.getText() + "\" run together ("
                        + gap + " px apart, " + Math.round(need) + " needed)");
            }
        }
    }

    // ---- Keep over phone maps (#95): Android's accessibility list, as NagService leaves it

    private static final String A11Y = "enabled_accessibility_services", OURS = "au.jaso.naglab/au.jaso.naglab.NagAccess", THEIRS = "com.other/.Reader";

    private static void set(Object o, String field, Object v) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, v);
    }

    /** The service with its loops on this thread, no car, nothing started. */
    private NagService bareService() throws Exception {
        NagService n = Robolectric.buildService(NagService.class).get();
        set(n, "h", new android.os.Handler(android.os.Looper.getMainLooper()));
        set(n, "adas", new AdasClient(n));
        java.lang.reflect.Field run = NagService.class.getDeclaredField("running");
        run.setAccessible(true);
        run.set(n, true);
        return n;
    }

    private String a11yList() {
        return android.provider.Settings.Secure.getString(app().getContentResolver(), A11Y);
    }

    private void a11yList(String v) {
        android.provider.Settings.Secure.putString(app().getContentResolver(), A11Y, v);
    }

    private static void wantHook(NagService n) throws Exception {
        java.lang.reflect.Method m = NagService.class.getDeclaredMethod("wantHook", long.class);
        m.setAccessible(true);
        m.invoke(n, SystemClock.elapsedRealtime());
    }

    private void secure(boolean granted) {
        org.robolectric.shadows.ShadowApplication sa = org.robolectric.Shadows.shadowOf((android.app.Application) app().getApplicationContext());
        if (granted) sa.grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS);
        else sa.denyPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS);
    }

    /** Show on dash off (or a driver who doesn't have it): our service comes out, others stay. */
    @Test
    public void dashOffTakesTheHookOut() throws Exception {
        NagService n = bareService();
        try {
            secure(true);
            a11yList(THEIRS + ":" + OURS);
            app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(NagService.KEY_LIVE_DASH, false).putBoolean(NagService.KEY_DASH_OVER, true).commit();
            java.lang.reflect.Field f = NagService.class.getDeclaredField("dashLoop");
            f.setAccessible(true);
            ((Runnable) f.get(n)).run();
            if (!THEIRS.equals(a11yList())) fail("Show on dash is off, and the list still reads " + a11yList());
        } finally {
            set(n, "running", false);
            secure(false);
            app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    /** The permission comes 25 minutes into the drive (3HXDF8 started without it): the service is
     *  asked for then, not at the next start. With the car off the list is left alone. */
    @Test
    public void hookWaitsForItsPermissionAndTheCar() throws Exception {
        NagService n = bareService();
        try {
            secure(false);
            a11yList(THEIRS);
            app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(NagService.KEY_LIVE_DASH, true).putBoolean(NagService.KEY_DASH_OVER, true).commit();
            set(n, "adbSeedTried", true);   // no debugging connection in here
            set(n, "carOn", true);
            for (int i = 0; i < 25 * 60; i++) {
                wantHook(n);
                ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
            }
            if (!THEIRS.equals(a11yList())) fail("no permission, and the list reads " + a11yList());
            secure(true);
            for (int i = 0; i < 15; i++) {
                wantHook(n);
                ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
            }
            if (!(THEIRS + ":" + OURS).equals(a11yList())) fail("15 s after the permission came the list reads " + a11yList());

            NagService off = bareService();
            a11yList(THEIRS);
            set(off, "carOn", false);
            for (int i = 0; i < 60; i++) {
                wantHook(off);
                ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS);
            }
            if (!THEIRS.equals(a11yList())) fail("the car is off, and the list reads " + a11yList());
        } finally {
            set(n, "running", false);
            secure(false);
            app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    // ---- The cabin light at a driver switch (#113), against a car that reads a write late

    /** The car's body service: the front light's colour and brightness, read a second late. */
    private static final class LateLight extends android.os.Binder {
        static final int GET_COL = 1, SET_COL = 2, GET_BRIGHT = 3, SET_BRIGHT = 4, GET_MULTI = 5, SET_MULTI = 6, GET_MUSIC = 7, SET_MUSIC = 8;
        /** Colour, brightness, multi-colour, music. */
        final int[] now = {12, 3, 2, 2}, next = {12, 3, 2, 2};
        final long[] at = {0, 0, 0, 0};
        /** #113, m1ckyb's car: a colour with a brightness right beside it doesn't go in. */
        boolean colourAlone;
        /** Colours the car ignores whatever comes with them. */
        int deaf;
        int colours;

        private int read(int i) {
            if (SystemClock.uptimeMillis() - at[i] >= 1_000) now[i] = next[i];
            return now[i];
        }

        private void write(int i, int v) {
            read(i);
            if (i == 0) {
                colours++;
                if (deaf > 0) {
                    deaf--;
                    return;
                }
                if (colourAlone && at[1] != 0 && SystemClock.uptimeMillis() - at[1] < 300) return;
            }
            if (i == 1 && colourAlone && SystemClock.uptimeMillis() - at[0] < 300) next[0] = now[0];
            next[i] = v;
            at[i] = SystemClock.uptimeMillis();
        }

        @Override
        protected boolean onTransact(int code, android.os.Parcel d, android.os.Parcel r, int flags) {
            int out = 0;
            d.enforceInterface("com.ts.lib.caradapter.body.ICarBodyService");
            if (code < GET_COL || code > SET_MUSIC) return false;
            if (code % 2 == 1) out = read(code / 2);
            else {
                d.readInt();
                write(code / 2 - 1, d.readInt());
            }
            r.writeNoException();
            r.writeInt(out);
            return true;
        }
    }

    private static void hands(NagService n) throws Exception {
        java.lang.reflect.Method hand = NagService.class.getDeclaredMethod("handover", Context.class, String.class);
        hand.setAccessible(true);
        set(n, "lightHand", hand.invoke(null, n, CabinLight.Handover.KEY_COLOUR));
        set(n, "brightHand", hand.invoke(null, n, CabinLight.Handover.KEY_BRIGHT));
        set(n, "fxHand", hand.invoke(null, n, CabinLight.Handover.KEY_FX));
    }

    /** Driver 2 tapped by mistake and driver 1 again half a second later: the car still reads
     *  driver 1's light then, and driver 2 must keep their own colour and brightness. */
    @Test
    public void driverSwitchUndoneKeepsBothLights() throws Exception {
        NagService n = bareService();
        java.lang.reflect.Field inst = Codes.class.getDeclaredField("instance");
        inst.setAccessible(true);
        Object codesWas = inst.get(null);
        try {
            java.util.Map<String, Integer> body = new java.util.HashMap<>();
            body.put("getIalColorFront", LateLight.GET_COL);
            body.put("setIalColor", LateLight.SET_COL);
            body.put("getIalBrightnessFront", LateLight.GET_BRIGHT);
            body.put("setIalBrightness", LateLight.SET_BRIGHT);
            body.put("getAmbientMulticolorState", LateLight.GET_MULTI);
            body.put("setAmbientMulticolorState", LateLight.SET_MULTI);
            body.put("getAmbientMusicModeState", LateLight.GET_MUSIC);
            body.put("setAmbientMusicModeState", LateLight.SET_MUSIC);
            java.util.Map<String, Integer> none = new java.util.HashMap<>();
            java.lang.reflect.Constructor<?> k = Codes.class.getDeclaredConstructors()[0];
            k.setAccessible(true);
            Object codes = k.newInstance("car", null, 2, none, none, body, none, none, none, none, none, none);
            set(codes, "writes", true);
            inst.set(null, codes);
            java.lang.reflect.Field af = NagService.class.getDeclaredField("adas");
            af.setAccessible(true);
            LateLight car = new LateLight();
            java.lang.reflect.Method note = NagService.class.getDeclaredMethod("lightNoteIn", Context.class);
            note.setAccessible(true);
            set(n, "lightNote", note.invoke(null, n));
            hands(n);
            set(n, "quick", new QuickButton(n, () -> { }));
            set(af.get(n), "assist", new android.os.Binder());
            set(af.get(n), "body", car);

            Context c = app();
            c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(Drivers.KEY_COUNT, 2)
                    .putInt(Drivers.KEY_CURRENT, 1).putBoolean(Drivers.KEY_AMBIENT_SYNC, true).commit();
            Drivers.saveAmbientColour(c, 1, 12);
            Drivers.saveAmbientBright(c, 1, 3);
            Drivers.saveAmbientColour(c, 2, 108);
            Drivers.saveAmbientBright(c, 2, 5);
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
            java.lang.reflect.Method sw = NagService.class.getDeclaredMethod("driverSwitched", List.class, boolean.class, int.class);
            sw.setAccessible(true);
            for (int to : new int[]{2, 1}) {
                if (!Drivers.swapTo(c, to)) fail("no switch to driver " + to);
                sw.invoke(n, new ArrayList<String>(), false, to);
                ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
            }
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
            String got = "driver 1 colour " + Drivers.ambientColour(c, 1) + " brightness " + Drivers.ambientBright(c, 1)
                    + ", driver 2 colour " + Drivers.ambientColour(c, 2) + " brightness " + Drivers.ambientBright(c, 2);
            if (!got.equals("driver 1 colour 12 brightness 3, driver 2 colour 108 brightness 5")) fail("after a switch and back: " + got);
            if (car.read(0) != 12 || car.read(1) != 3) fail("the cabin isn't back on driver 1's light: " + car.read(0) + "/" + car.read(1));

            // a switch that stays: driver 2's light shows, and what they then set is theirs
            Drivers.swapTo(c, 2);
            sw.invoke(n, new ArrayList<String>(), false, 2);
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
            if (car.read(1) != 5) fail("driver 2's brightness didn't go in: " + car.read(1));
            car.write(1, 2);
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
            Drivers.swapTo(c, 1);
            sw.invoke(n, new ArrayList<String>(), false, 1);
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
            if (Drivers.ambientBright(c, 2) != 2) fail("driver 2 set brightness 2 in BYD's menu, kept: " + Drivers.ambientBright(c, 2));

            // #113: a car that loses a colour sent together with a brightness still gets both
            car.colourAlone = true;
            for (int to : new int[]{2, 1}) {
                Drivers.swapTo(c, to);
                sw.invoke(n, new ArrayList<String>(), false, to);
                ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
                if (car.read(0) != (to == 1 ? 12 : 108) || car.read(1) != (to == 1 ? 3 : 2)) {
                    fail("colour lost beside the brightness: driver " + to + " has " + car.read(0) + "/" + car.read(1));
                }
            }
            car.colourAlone = false;
            // one that didn't take goes once more, and no more than that
            for (int lost : new int[]{1, 9}) {
                car.deaf = lost;
                car.colours = 0;
                Drivers.swapTo(c, 2);
                sw.invoke(n, new ArrayList<String>(), false, 2);
                ShadowLooper.idleMainLooper(20, TimeUnit.SECONDS);
                if (car.colours != 2 || car.read(0) != (lost == 1 ? 108 : 12)) fail(lost + " lost: " + car.colours + " colours sent, reads " + car.read(0));
                car.deaf = 0;
                Drivers.swapTo(c, 1);
                sw.invoke(n, new ArrayList<String>(), false, 1);
                ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
                if (Drivers.ambientColour(c, 2) != 108) fail(lost + " lost: driver 2 kept " + Drivers.ambientColour(c, 2));
            }

            // BYD's multi-colour effect is driver 1's: off for driver 2's plain colour, back for driver 1
            car.write(2, CabinLight.EFFECT_ON);
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
            for (int to : new int[]{2, 1, 2, 1}) {
                Drivers.swapTo(c, to);
                sw.invoke(n, new ArrayList<String>(), false, to);
                ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
                if (car.read(2) != (to == 1 ? 1 : 2) || car.read(3) != 2) fail("driver " + to + ": BYD's effects read " + car.read(2) + "/" + car.read(3));
                if (to == 2 && car.read(0) != 108) fail("driver 2's colour didn't show once the effect was off: " + car.read(0));
            }
            // and a switch undone within the second doesn't make it driver 2's
            for (int to : new int[]{2, 1}) {
                Drivers.swapTo(c, to);
                sw.invoke(n, new ArrayList<String>(), false, to);
                ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
            }
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
            if (car.read(2) != 1 || Drivers.ambientFx(c, 2) != CabinLight.FX_OFF) {
                fail("undone: the effect reads " + car.read(2) + ", driver 2's kept as " + Drivers.ambientFx(c, 2));
            }
            // a colour picked for the driver who isn't driving is what they get, not their effect
            Drivers.saveAmbientFx(c, 2, CabinLight.fx(1, 1));
            NagService.driverLights(c, 2, 108, 0, r -> { });
            if (Drivers.ambientFx(c, 2) != CabinLight.FX_OFF) fail("a colour kept for driver 2 would be hidden by their effect");
            car.write(2, CabinLight.EFFECT_OFF);
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

            // to driver 2 before the car answers (a tap just after a start): the cabin still has
            // driver 1's light then, and opening the driver page must not make it driver 2's
            Object assist = new android.os.Binder();
            set(af.get(n), "assist", null);
            Drivers.swapTo(c, 2);
            sw.invoke(n, new ArrayList<String>(), false, 2);
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
            set(af.get(n), "assist", assist);
            java.lang.reflect.Field self = NagService.class.getDeclaredField("self");
            self.setAccessible(true);
            Object selfWas = self.get(null);
            self.set(null, n);
            try {
                NagService.readForDriver(c, now -> { });
                ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
            } finally {
                self.set(null, selfWas);
            }
            if (Drivers.ambientColour(c, 2) != 108 || Drivers.ambientBright(c, 2) != 2) {
                fail("switched before the car answered: driver 2 now has colour " + Drivers.ambientColour(c, 2) + " brightness " + Drivers.ambientBright(c, 2));
            }
        } finally {
            inst.set(null, codesWas);
            set(n, "running", false);
            app().getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    /** Put back from a code on an app that was installed days ago: the process after it isn't a
     *  car start (seats, sunshade, Hot day start would all run in the garage). The next one is. */
    @Test
    public void putBackIsNotACarStart() throws Exception {
        Context c = app();
        java.lang.reflect.Field up = NagService.class.getDeclaredField("updateProcess");
        up.setAccessible(true);
        Object was = up.get(null);
        try {
            android.content.pm.PackageInfo pi = org.robolectric.Shadows.shadowOf(c.getPackageManager()).getInternalMutablePackageInfo(c.getPackageName());
            pi.lastUpdateTime = System.currentTimeMillis() - 3 * 86_400_000L;
            up.set(null, null);
            if (NagService.justUpdated(c)) fail("installed days ago, and it counts as just updated");
            SettingsFile.Data d = SettingsFile.read(SettingsFile.write(SettingsBackup.snapshot(c)));
            SettingsBackup.restore(c, d);
            up.set(null, null);   // the app starts again
            if (!NagService.justUpdated(c)) fail("the start after a put-back counts as a car start");
            up.set(null, null);
            if (NagService.justUpdated(c)) fail("the start after that one doesn't count as a car start");
        } finally {
            up.set(null, was);
            c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    /** A car report asks the car for its mobile data before it goes, and once it was only just let
     *  through it tries once more, never oftener (#103, pama84: sending worked now and then). */
    @Test
    public void reportAsksForMobileData() throws Exception {
        String was = ShareClient.base;
        ShareClient.Lift lift = ShareClient.LIFT;
        final int[] posts = {0}, drop = {0};
        com.sun.net.httpserver.HttpServer srv = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/", ex -> {
            posts[0]++;
            while (ex.getRequestBody().read(new byte[4096]) > 0) ;
            if (posts[0] <= drop[0]) {
                ex.close();   // cut off, no answer
                return;
            }
            byte[] b = "{\"ok\":true,\"code\":\"ABC234\"}".getBytes("UTF-8");
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        srv.start();
        String up = "http://127.0.0.1:" + srv.getAddress().getPort();
        try {
            ShareClient.base = "http://127.0.0.1:9";   // blocked until the car is asked
            ShareClient.LIFT = c -> {
                ShareClient.base = up;
                return "lifted";
            };
            if (!"ABC234".equals(ShareClient.sendReport(app(), "report")) || posts[0] != 1) fail("not sent after the car let it through (" + posts[0] + " posts)");
            posts[0] = 0;
            drop[0] = 1;
            if (!"ABC234".equals(ShareClient.sendReport(app(), "report")) || posts[0] != 2) fail("just let through and cut off: not tried once more (" + posts[0] + ")");
            posts[0] = 0;
            drop[0] = 9;
            if (ShareClient.sendReport(app(), "report") != null || posts[0] != 2) fail("still cut off: " + posts[0] + " posts, not 2");
            posts[0] = 0;
            ShareClient.LIFT = c -> null;   // on Wi-Fi: nothing asked
            if (ShareClient.sendReport(app(), "report") != null || posts[0] != 1) fail("on Wi-Fi and cut off: " + posts[0] + " posts, not 1");
        } finally {
            srv.stop(0);
            ShareClient.base = was;
            ShareClient.LIFT = lift;
        }
    }

    /** Trips opened in P and left open while driving off: this drive gets its row, with the
     *  arrow that opens its map, and the list then stays as it is. */
    @Test
    public void tripsNowRowAfterDrivingOff() throws Exception {
        store(history());
        NagService.live = car(false, 0, 0, 0, 45, 240, 12114.8f, 2241.2f);
        Trips.Trip p = new Trips.Trip();
        p.start = p.end = System.currentTimeMillis();
        p.min = 0;
        p.kwh = 0;
        p.socStart = p.socEnd = 45;
        NagService.tripNow = p;
        MainActivity a = openTab(MainActivity.TAB_TRIPS);
        driving(10.8f, 9, 2.4f, 45, 42, 230);
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        if (nowRows(a)[0] != 1) fail("driven off with Trips open: " + nowRows(a)[0] + " rows say now");
        File dir = NagService.routesDir(app());
        dir.mkdirs();
        try {
            for (int i = 0; i <= 8; i++) Routes.append(dir, new Routes.Point(NagService.tripNow.start + i * 60_000L, -27.47 + i * 0.002, 153.02 + i * 0.001));
            // the page's clock is the computer's: let its ten seconds between looks be over
            java.lang.reflect.Field ts = MainActivity.class.getDeclaredField("trips");
            ts.setAccessible(true);
            set(ts.get(a), "nowRowLooked", 0L);
            ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
            if (nowRows(a)[1] != 1) fail("the route has begun and the row has " + nowRows(a)[1] + " arrows");
        } finally {
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
        }
    }

    private int[] nowRows(MainActivity a) {
        List<TextView> l = new ArrayList<>();
        collect(a.getWindow().getDecorView(), l);
        int[] n = new int[2];
        for (TextView t : l) {
            if (t.getText().toString().endsWith("  \u00b7  " + Words.t("trips_now"))) n[0]++;
            if (t.getText().toString().equals("\u203a")) n[1]++;
        }
        return n;
    }

    /** The drive's Full map: no reading while something else is on the screen, and when the drive
     *  is over the page is that finished trip's, without the next drive's route in it. */
    @Test
    public void fullMapStopsWithTheDrive() throws Exception {
        File dir = NagService.routesDir(app());
        dir.mkdirs();
        long t0 = System.currentTimeMillis() - 40 * 60_000L;
        try {
            for (int i = 0; i <= 10; i++) Routes.append(dir, new Routes.Point(t0 + i * 60_000L, -27.47 + i * 0.002, 153.02));
            Trips.Trip cur = new Trips.Trip();
            cur.start = t0;
            cur.end = t0 + 10 * 60_000L;
            cur.km = 8;
            NagService.tripNow = cur;
            android.app.Activity from = Robolectric.buildActivity(android.app.Activity.class).get();
            RouteActivity.open(from, t0, 0, "Today 9:43  \u00b7  " + Words.t("trips_now"), "8 km");
            android.content.Intent i = org.robolectric.Shadows.shadowOf(from).getNextStartedActivity();
            org.robolectric.android.controller.ActivityController<RouteActivity> ac = Robolectric.buildActivity(RouteActivity.class, i).setup();
            RouteActivity a = ac.get();
            java.lang.reflect.Field mf = RouteActivity.class.getDeclaredField("map");
            mf.setAccessible(true);
            RouteMap map = (RouteMap) mf.get(a);
            settle();
            if (map.route().size() != 11) fail("this drive so far: " + map.route().size() + " points");
            ac.pause().stop();
            Routes.append(dir, new Routes.Point(t0 + 11 * 60_000L, -27.44, 153.02));
            settle();
            if (map.route().size() != 11) fail("off the screen, and the page still reads the route files");
            // the first drive went on for 14 minutes after the page was left
            Routes.append(dir, new Routes.Point(t0 + 24 * 60_000L, -27.42, 153.03));
            // the next drive, a while later
            for (int k = 0; k < 5; k++) Routes.append(dir, new Routes.Point(t0 + (30 + k) * 60_000L, -27.40, 153.05 + k * 0.002));
            Trips.Trip next = new Trips.Trip();
            next.start = t0 + 30 * 60_000L;
            next.end = next.start + 4 * 60_000L;
            next.km = 2;
            NagService.tripNow = next;
            cur.end = t0 + 24 * 60_000L;
            cur.min = 24;
            cur.kwh = 1.6f;
            try (java.io.FileWriter w = new java.io.FileWriter(new File(app().getFilesDir(), NagService.TRIPS_FILE))) {
                w.write(cur.line() + "\n");
            }
            ac.start().resume();
            settle();
            for (Routes.Point q : map.route()) if (q.wall >= next.start) fail("the next drive's route is drawn onto this one's");
            if (map.route().size() != 13) fail("the whole of this drive has 13 points, drawn: " + map.route().size());
            List<TextView> l = new ArrayList<>();
            collect(a.getWindow().getDecorView(), l);
            for (TextView t : l) if (t.getText().toString().contains(Words.t("trips_now"))) fail("the drive is over and the page says " + t.getText());
            ac.pause().stop().destroy();
        } finally {
            NagService.tripNow = null;
            new File(app().getFilesDir(), NagService.TRIPS_FILE).delete();
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
        }
    }

    /** Ten seconds of the page's clock, with time for its reading threads in between. */
    private static void settle() throws Exception {
        for (int i = 0; i < 10; i++) {
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
            Thread.sleep(40);
        }
        ShadowLooper.idleMainLooper();
    }
}
