package au.jaso.naglab;

import android.content.Context;
import android.hardware.bydauto.BYDAutoFeatureIds.Adas;
import android.hardware.bydauto.BYDAutoFeatureIds.Setting;
import android.hardware.bydauto.adas.BYDAutoADASDevice;
import android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice;
import android.hardware.bydauto.gearbox.BYDAutoGearboxDevice;
import android.hardware.bydauto.setting.BYDAutoSettingDevice;
import android.hardware.bydauto.speed.BYDAutoSpeedDevice;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * D50fCar / D50fTest / D50fShell against a fake classic BYD SDK (test/fakebyd) that behaves the way
 * kosmos5457's Sealion 5 did in car report DV8244: the Setting device refuses a plain Context, the
 * ADAS device takes any Context but then refuses reads made through a plain one, the values are the
 * ones his car read, and his screen showed (all on).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class D50fCarTest {
    private Context c;

    @Before
    public void setUp() {
        c = RuntimeEnvironment.getApplication();
        BYDAutoSettingDevice.forget();
        BYDAutoADASDevice.forget();
        BYDAutoBodyworkDevice.forget();
        BYDAutoGearboxDevice.gear = 1;
        BYDAutoSpeedDevice.speed = 0;
        for (String f : new String[]{D50fTest.LOG, D50fTest.WATCH_APP, D50fTest.WATCH_SHELL}) D50fTest.file(c, f).delete();
    }

    @Test
    public void readsHisCarTheWayDv8244Did() {
        D50fCar car = new D50fCar(c, "app");
        assertEquals(1, car.read("Setting", D50fPlan.DMS_PRESENT));
        assertEquals(0, car.read("Setting", D50fPlan.DMS.status));
        assertEquals(1, car.read("Setting", D50fPlan.FATIGUE.status));
        assertEquals(1, car.read("Setting", D50fPlan.DISTRACTION.status));
        assertEquals(1, car.read("Setting", D50fPlan.CPD.status));
        // the probe's bug in DV8244: made with the wrapper from the start, ADAS reads work
        assertEquals(2, car.read("Adas", D50fPlan.ELKA.status));
        assertEquals(3, car.getter("Adas", "getLKSMode"));
        assertEquals("parked", D50fPlan.motion(car.gear(), car.speed()));
    }

    @Test
    public void plainSingletonIsRefusedThenRemade() {
        BYDAutoADASDevice.getInstance(c);   // somebody made it with the plain Context first
        D50fCar car = new D50fCar(c, "app");
        assertEquals(D50fPlan.UNREAD, car.read("Adas", D50fPlan.ELKA.status));
        assertEquals("SecurityException", car.lastError);
        String r = car.remake("Adas");
        assertTrue(r, r.startsWith("cleared 1"));
        assertEquals(2, car.read("Adas", D50fPlan.ELKA.status));
    }

    @Test
    public void probeNoLongerMakesAPlainDevice() {
        D50fProbe.run(c);
        assertEquals(2, new D50fCar(c, "app").read("Adas", D50fPlan.ELKA.status));
    }

    /** The belt device's ids live in group "Safety" (SAZF5M:1058), not "SafetyBelt". */
    @Test
    public void probeReadsTheSafetyGroupOnTheBeltDevice() {
        String r = D50fProbe.run(c);
        assertTrue(r, r.contains("Safety.SAFETY_BELT_ALARM_SWITCH (842006541)"));
    }

    /** D63 (kosmos5457): can this car have seat memory? The names, the Bodywork methods and the
     *  7 seat-position reads, all answering "not supported" on a car without it. */
    @Test
    public void seatReportSaysNoSeatMemoryWhenAllSevenAreNotSupported() {
        BYDAutoBodyworkDevice d = BYDAutoBodyworkDevice.getInstance(D50fCar.wrap(c));
        String r = D50fSeats.report(c);
        assertTrue(r, r.contains("Bodywork.BODYWORK_SEAT_HORIZONTAL = 988807176"));
        assertTrue(r, r.contains("Setting.SET_LF_MEMORY_LOCATION_SET = 1276186678"));
        assertTrue(r, r.contains("SET_LF_MEMORY_LOCATION_SET: yes (1276186678)"));
        assertTrue(r, r.contains("SET_LF_MEMORY_LOCATION_WAKE_SET: no"));
        assertTrue(r, !r.contains("WINDOW_STATE"));
        assertTrue(r, r.contains("getSeatMemoryNothing()int"));
        for (int id = 988807176; id <= 988807224; id += 8) assertTrue(r, r.contains(id + " "));
        assertTrue(r, r.contains("all 7 answer -10013 (not supported): no seat memory"));
        assertTrue(d.writes.isEmpty());
    }

    @Test
    public void seatReportDoesNotCallItWhenOnePositionAnswers() {
        BYDAutoBodyworkDevice.getInstance(D50fCar.wrap(c)).values.put(988807192, 75);
        String r = D50fSeats.report(c);
        assertTrue(r, r.contains("intValue=75"));
        assertTrue(r, !r.contains("no seat memory"));
    }

    @Test
    public void seatReportReadsTheGettersAndTheRememberedPosition() {
        android.provider.Settings.System.putString(c.getContentResolver(), "main_recover_position", "2");
        String r = D50fSeats.report(c);
        assertTrue(r, r.contains("getFeatureList(): 2: 5 1276186678 (SET_LF_MEMORY_LOCATION_SET)"));
        assertTrue(r, r.contains("getSeatHeatingState(0..4): 10 11 12 13 14"));
        assertTrue(r, r.contains("getSeatHeatingState1(0..4): 20 21 22 23 24"));
        assertTrue(r, r.contains("getSeatVentilatingState(0..4): 30 31 32 33 34"));
        assertTrue(r, r.contains("getPassengerStatus(0..4): 0 1 0 0 0"));
        assertTrue(r, r.contains("system main_recover_position: 2"));
        assertTrue(BYDAutoSettingDevice.getInstance(D50fCar.wrap(c)).writes.isEmpty());
    }

    @Test
    public void seatReportReadsMassageAutoReturnSeatBackAndBelts() {
        String r = D50fSeats.report(c);
        assertTrue(r, r.contains("getMassageMode(0..4): 40 41 42 43 44"));
        assertTrue(r, r.contains("getMassageLevel(0..4): 50 51 52 53 54"));
        assertTrue(r, r.contains("getDriverSeatAutoReturn(): 61"));
        assertTrue(r, r.contains("getDriverSeatBack(): 62"));
        assertTrue(r, r.contains("getSafetyBeltStatus(0..4): 70 71 72 73 74"));
        assertTrue(r, r.contains("Other.SETTING_MASSAGE_STATE = 11"));
        assertTrue(r, r.contains("Other.SAFETY_OCCUPANT_STATE = 12"));
        assertTrue(r, r.contains("Other.SAFETY_PASSENGER_STATUS = 13"));
    }

    /** The light section (D63): values and names, cabin lights first, and no setter ever called. */
    @Test
    public void lightReportReadsAndNeverWrites() {
        android.hardware.bydauto.light.BYDAutoLightDevice d =
                android.hardware.bydauto.light.BYDAutoLightDevice.getInstance(D50fCar.wrap(c));
        String r = D50fLights.report(c);
        assertTrue(r, r.contains("getInteriorLightMode() = 2"));
        assertTrue(r, r.contains("getLightStatus(int) 0..9 = 30 31 32 33 34 35 36 37 38 39"));
        assertTrue(r, r.contains("setInteriorLight(int,int)\n"));
        assertTrue(r, r.contains("Light.LIGHT_INTERIOR_FRONT (700000001) = 1"));
        assertTrue(r, r.contains("Light.LIGHT_INTERIOR_FRONT_SET (700000002)\n"));
        assertTrue(r, r.indexOf("LIGHT_INTERIOR_FRONT") < r.indexOf("LIGHT_HIGH_BEAM"));
        assertTrue(r, r.length() <= 11 * 1024);
        assertEquals(0, d.setterCalls);
        assertTrue(d.writes.isEmpty());
        assertTrue(BYDAutoSettingDevice.getInstance(D50fCar.wrap(c)).writes.isEmpty());
    }

    /** The phone section (D63, two iPhones and a wired CarPlay box): which phone apps and services
     *  the car has, BYD's phone settings with their values, and nothing ever written. */
    @Test
    public void phoneReportReadsAndNeverWrites() {
        android.content.pm.PackageInfo pi = new android.content.pm.PackageInfo();
        pi.packageName = "com.byd.carplay.ui";
        pi.versionName = "1.0";
        android.content.pm.ServiceInfo si = new android.content.pm.ServiceInfo();
        si.packageName = pi.packageName;
        si.name = "com.byd.carplay.ui.CarPlayService";
        si.exported = true;
        pi.services = new android.content.pm.ServiceInfo[]{si};
        pi.applicationInfo = new android.content.pm.ApplicationInfo();
        pi.applicationInfo.packageName = pi.packageName;
        pi.applicationInfo.flags = android.content.pm.ApplicationInfo.FLAG_SYSTEM;
        android.content.pm.PackageInfo mine = new android.content.pm.PackageInfo();   // one the owner installed
        mine.packageName = "org.someone.phonelink";
        mine.applicationInfo = new android.content.pm.ApplicationInfo();
        mine.applicationInfo.packageName = mine.packageName;
        org.robolectric.Shadows.shadowOf(c.getPackageManager()).installPackage(mine);
        org.robolectric.Shadows.shadowOf(c.getPackageManager()).installPackage(pi);
        BYDAutoSettingDevice d = BYDAutoSettingDevice.getInstance(D50fCar.wrap(c));
        d.values.put(Setting.SETTING_CARPLAY_AUTO_CONNECT, 4);
        String r = D50fPhones.report(c);
        assertTrue(r, r.startsWith("Phones on this car (D50F, read only, nothing was changed):\n"));
        assertTrue(r, r.contains("Sealion 7 phone service (com.ts.car.dcm.dccontroller): not on this car"));
        assertTrue(r, r.contains("com.byd.carplay.ui 1.0\n"));
        assertTrue(r, r.contains("      service com.byd.carplay.ui.CarPlayService (exported)\n"));
        assertTrue(r, r.contains("Setting.SETTING_CARPLAY_AUTO_CONNECT (700000101) = 4"));
        assertTrue(r, r.contains("Setting.SETTING_CARPLAY_AUTO_CONNECT_SET (700000102)\n"));
        assertTrue(r, r.contains("Setting.SETTING_BLUETOOTH_PHONE_PRIORITY (700000103) ="));
        assertTrue(r, !r.contains("LIGHT_"));
        assertTrue(r, !r.contains("org.someone.phonelink"));
        assertTrue(r, r.indexOf("SETTING_CARPLAY_AUTO_CONNECT") < r.indexOf("com.byd.carplay.ui"));
        assertTrue(r, r.length() <= 4 * 1024);
        assertTrue(d.writes.isEmpty());
    }

    /** It sits near the top of a report that is cut at 98,304: under 30 KB whatever the car lists,
     *  and what goes is the long lists, never a reading. */
    @Test
    public void seatReportStaysUnder30KbAndKeepsTheReadings() {
        BYDAutoSettingDevice.longFeatureList = true;
        String r = D50fSeats.report(c);
        assertTrue("" + r.length(), r.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 30 * 1024);
        assertTrue(r, r.contains("no seat memory"));
        assertTrue(r, r.contains("getSafetyBeltStatus(0..4): 70"));
        assertTrue(r, r.contains("system main_recover_position:"));
        assertTrue(r, r.endsWith("(cut here to keep the report small)\n"));
    }

    @Test
    public void dmsOffOnceInTheOrderBydUses() throws Exception {
        List<D50fPlan.Change> none = new ArrayList<>();
        for (D50fPlan.Sw s : D50fPlan.DMS_SET) {
            String r = D50fTest.one(c, s, none, true);
            if (s == D50fPlan.DMS) assertTrue(r, r.contains("switched OFF (reads 2)"));
            else assertTrue(r, r.contains("switched OFF (reads 2)"));
        }
        BYDAutoSettingDevice d = BYDAutoSettingDevice.getInstance(D50fCar.wrap(c));
        assertEquals("[" + Setting.SETTING_FATIGUE_RELIEF_SWITCH_S_SET + "=2, " + Setting.SETTING_DISTRACTION_SWITCH_S_SET
                + "=2, " + Setting.SETTING_DMS_CONFIG_MODE_SET + "=3]", d.writes.toString());
    }

    @Test
    public void masterAloneTakesTheOthersAndTheyAreThenAlreadyOff() throws Exception {
        String r = D50fTest.one(c, D50fPlan.DMS, new ArrayList<>(), true);
        assertTrue(r, r.contains("switched OFF"));
        String f = D50fTest.one(c, D50fPlan.FATIGUE, new ArrayList<>(), true);
        assertTrue(f, f.contains("already off"));
    }

    @Test
    public void childPresenceNeedsTheSwitchTestFirst() throws Exception {
        String r = D50fTest.one(c, D50fPlan.CPD, new ArrayList<>(), true);
        assertTrue(r, r.contains("run the switch test first"));
        assertTrue(BYDAutoSettingDevice.getInstance(D50fCar.wrap(c)).writes.isEmpty());
    }

    @Test
    public void childPresenceAfterTheSwitchTest() throws Exception {
        List<D50fPlan.Change> ch = D50fPlan.parse("W\t12000\tapp\tSetting.SETTING_CPD_SWITCH_STATE\t1\t2\n"
                + "W\t22000\tapp\tSetting.SETTING_CPD_SWITCH_STATE\t2\t3\n"
                + "W\t32000\tapp\tSetting.SETTING_CPD_SWITCH_STATE\t3\t1\n");
        String r = D50fTest.one(c, D50fPlan.CPD, ch, true);
        assertTrue(r, r.contains("switched OFF (reads 2)"));
        assertEquals("[" + Setting.SETTING_CPD_SWITCH_SET + "=2]",
                BYDAutoSettingDevice.getInstance(D50fCar.wrap(c)).writes.toString());
    }

    @Test
    public void laneKeepingAfterTheSwitchTest() throws Exception {
        List<D50fPlan.Change> ch = D50fPlan.parse("W\t70000\tapp\tAdas.ADAS_ELKA_SWITCH_STATE\t2\t1\n"
                + "W\t80000\tapp\tAdas.ADAS_ELKA_SWITCH_STATE\t1\t2\n");
        String r = D50fTest.one(c, D50fPlan.ELKA, ch, true);
        assertTrue(r, r.contains("switched OFF (reads 1)"));
        assertEquals("[" + Adas.ADAS_ELKA_SWITCH_SET + "=1]", BYDAutoADASDevice.getInstance(D50fCar.wrap(c)).writes.toString());
    }

    /** His car (6SCWHZ): ELKA reads 1 on / 0 off. Whether writing 1 switches it off is unknown, so
     *  the result must come from the read-back: off only when it reads the 0 the switch test saw. */
    static final String HIS_ELKA = "W\t177000\tapp\tAdas.ADAS_ELKA_SWITCH_STATE\t1\t0\n"
            + "W\t181000\tapp\tAdas.ADAS_ELKA_SWITCH_STATE\t0\t1\n";

    @Test
    public void laneKeepingOnHisCarWhenTheWriteTakes() throws Exception {
        BYDAutoADASDevice d = BYDAutoADASDevice.getInstance(D50fCar.wrap(c));
        d.values.put(Adas.ADAS_ELKA_SWITCH_STATE, 1);
        BYDAutoADASDevice.elkaWrite = new int[]{1, 0};
        String r = D50fTest.one(c, D50fPlan.ELKA, D50fPlan.parse(HIS_ELKA), true);
        assertTrue(r, r.contains("switched OFF (reads 0)"));
        assertEquals("[" + Adas.ADAS_ELKA_SWITCH_SET + "=1]", d.writes.toString());
    }

    @Test
    public void laneKeepingOnHisCarWhenTheWriteDoesNothingIsNotCalledOff() throws Exception {
        BYDAutoADASDevice d = BYDAutoADASDevice.getInstance(D50fCar.wrap(c));
        d.values.put(Adas.ADAS_ELKA_SWITCH_STATE, 1);
        BYDAutoADASDevice.elkaWrite = new int[]{2, 0};   // only some other value would switch it off
        String r = D50fTest.one(c, D50fPlan.ELKA, D50fPlan.parse(HIS_ELKA), true);
        assertTrue(r, r.contains("didn't change (reads 1)"));
        assertEquals(1, d.values.get(Adas.ADAS_ELKA_SWITCH_STATE).intValue());
    }

    @Test
    public void nothingWhileMoving() throws Exception {
        BYDAutoSpeedDevice.speed = 30;
        BYDAutoGearboxDevice.gear = 4;
        String r = D50fTest.one(c, D50fPlan.DMS, new ArrayList<>(), true);
        assertTrue(r, r.contains("moving"));
        assertTrue(BYDAutoSettingDevice.getInstance(D50fCar.wrap(c)).writes.isEmpty());
    }

    @Test
    public void switchTestSeesHimFlipASwitch() throws Exception {
        final BYDAutoSettingDevice d = BYDAutoSettingDevice.getInstance(D50fCar.wrap(c));
        Thread him = new Thread(() -> {
            try {
                Thread.sleep(1500);
                d.values.put(Setting.SETTING_CPD_SWITCH_STATE, 2);
                Thread.sleep(1200);
                d.values.put(Setting.SETTING_CPD_SWITCH_STATE, 1);
            } catch (InterruptedException ignored) {
            }
        });
        him.start();
        final StringBuilder out = new StringBuilder();
        new D50fCar(c, "app").watch(4, s -> out.append(s).append('\n'));
        him.join();
        List<D50fPlan.Change> ch = D50fPlan.parse(out.toString());
        int[] l = D50fPlan.learned(ch, "app", D50fPlan.CPD);
        assertNotNull(out.toString(), l);
        assertEquals(1, l[0]);
        assertEquals(2, l[1]);
        assertTrue(out.toString().contains("I\tapp\tAdas.ADAS_ELKA_SWITCH_STATE\t2"));
        assertTrue(out.toString().contains("I\tapp\tAdas.getLKSMode()\t3"));
        // the _SET ids and unrelated ones are never watched
        assertTrue(!out.toString().contains("_SET\t"));
        assertTrue(!out.toString().contains("OIL_LIFE"));
        assertNull(D50fPlan.learned(ch, "shell", D50fPlan.CPD));
    }

    @Test
    public void shellHelperWritesOnlyTheAllowList() throws Exception {
        D50fCar car = new D50fCar(c, "shell");
        final StringBuilder out = new StringBuilder();
        D50fShell.write(car, "Setting", "SETTING_DMS_CONFIG_MODE_SET", 1, s -> out.append(s).append('\n'));
        assertTrue(out.toString(), out.toString().startsWith("X\tnot on the allow list"));
        out.setLength(0);
        D50fShell.write(car, "Setting", "SETTING_CPD_SWITCH_SET", 2, s -> out.append(s).append('\n'));
        assertTrue(out.toString(), out.toString().contains("P\tset(SETTING_CPD_SWITCH_SET=1324617778, 2) -> 0"));
        assertTrue(out.toString(), out.toString().contains("B\t0\t1"));
        assertEquals(2, car.read("Setting", "SETTING_CPD_SWITCH_STATE"));
        BYDAutoSpeedDevice.speed = 50;
        out.setLength(0);
        D50fShell.write(car, "Setting", "SETTING_FATIGUE_RELIEF_SWITCH_S_SET", 2, s -> out.append(s).append('\n'));
        assertTrue(out.toString(), out.toString().startsWith("X\trefused, moving"));
    }

    @Test
    public void putBackOnlyTheWarnings() throws Exception {
        D50fTest.one(c, D50fPlan.DMS, new ArrayList<>(), true);
        final String[] res = new String[1];
        final Object lock = new Object();
        D50fTest.busy = false;
        D50fTest.putBack(c, new D50fTest.Progress() {
            @Override
            public void step(String s) {
            }

            @Override
            public void done(String r) {
                synchronized (lock) {
                    res[0] = r;
                    lock.notifyAll();
                }
            }
        });
        synchronized (lock) {
            long until = System.currentTimeMillis() + 20000;
            while (res[0] == null && System.currentTimeMillis() < until) lock.wait(500);
        }
        assertNotNull(res[0]);
        assertTrue(res[0], res[0].contains("Fatigue Driving Warning: back ON"));
        assertTrue(res[0], res[0].contains("Distraction Driving Warning: back ON"));
        BYDAutoSettingDevice d = BYDAutoSettingDevice.getInstance(D50fCar.wrap(c));
        assertTrue(d.writes.toString(), !d.writes.toString().contains(Setting.SETTING_DMS_CONFIG_MODE_SET + "=1"));
    }
    /** 6SCWHZ / Z49WX4 (kosmos5457, 21 Dec): he tapped "DMS off once" while the 4-minute switch
     *  test was still watching. tryOff said "something is still running" in a toast, wrote nothing
     *  and logged nothing, so both reports had no Try off at all. Try off must end the watch early
     *  and go ahead, and a watch that saw nothing must not wipe the earlier one's results. */
    @Test
    public void tryOffDuringTheSwitchTestStopsItAndGoesAhead() throws Exception {
        // an earlier switch test saw child presence change
        D50fTest.save(c, D50fTest.WATCH_APP, "W\t12000\tapp\tSetting.SETTING_CPD_SWITCH_STATE\t1\t2\n"
                + "W\t22000\tapp\tSetting.SETTING_CPD_SWITCH_STATE\t2\t1\n");
        D50fTest.busy = false;
        assertTrue(D50fTest.startWatch(c));
        Thread.sleep(1500);
        final String[] res = new String[1];
        final Object lock = new Object();
        boolean started = D50fTest.tryOff(c, new D50fPlan.Sw[]{D50fPlan.CPD}, true, new D50fTest.Progress() {
            @Override
            public void step(String s) {
            }

            @Override
            public void done(String r) {
                synchronized (lock) {
                    res[0] = r;
                    lock.notifyAll();
                }
            }
        });
        assertTrue("Try off refused while the switch test ran", started);
        synchronized (lock) {
            long until = System.currentTimeMillis() + 30000;
            while (res[0] == null && System.currentTimeMillis() < until) lock.wait(500);
        }
        assertNotNull("Try off never finished", res[0]);
        assertTrue(res[0], res[0].contains("Child Presence Detection: switched OFF (reads 2)"));
        String log = D50fTest.read(D50fTest.file(c, D50fTest.LOG));
        assertTrue(log, log.contains("switch test stopped early"));
    }

    // ------------------------------------------------------------- lane assist Try once (D63)

    private String d50fLog() {
        return D50fTest.read(D50fTest.file(c, D50fTest.LOG));
    }

    private BYDAutoADASDevice adas() {
        return BYDAutoADASDevice.getInstance(D50fCar.wrap(c));
    }

    @Test
    public void laneOnceWritesTheCandidateAndLogsWhatItReadBack() throws Exception {
        String r = D50fTest.laneOne(c, D50fKeepPlan.LANE_OFF);
        assertEquals("[" + Adas.ADAS_LKS_MODE_SET + "=0]", adas().writes.toString());
        assertTrue(r, r.contains("reads Off"));
        assertTrue(d50fLog(), d50fLog().contains("lane try: reads 3, parked, writing ADAS_LKS_MODE_SET = 0"));
        assertTrue(d50fLog(), d50fLog().contains("lane try: from 3, wrote 0, read 0 after 3 s"));
        assertEquals("{0=0}", D50fKeepPlan.laneProofs(d50fLog()).toString());
        D50fTest.laneOne(c, D50fKeepPlan.LANE_WARNING);
        assertEquals("{0=0, 1=1}", D50fKeepPlan.laneProofs(d50fLog()).toString());
    }

    /** kosmos5457's first try (N5HDE4 07:37), from Both: Try Warning now sends the 1 that worked. */
    @Test
    public void warningFromBothSendsTheValueProvenOnKosmossCar() throws Exception {
        String r = D50fTest.laneOne(c, D50fKeepPlan.LANE_WARNING);
        assertEquals("[" + Adas.ADAS_LKS_MODE_SET + "=1]", adas().writes.toString());
        assertTrue(r, r.contains("now reads Warning (wrote 1)"));
        assertEquals("{1=1}", D50fKeepPlan.laneProofs(d50fLog()).toString());
    }

    // ------------------------------------------------------------- Put warnings back: lane to Both

    private String putBack() throws Exception {
        final String[] res = new String[1];
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        D50fTest.busy = false;
        assertTrue(D50fTest.putBack(c, new D50fTest.Progress() {
            @Override
            public void step(String s) {
            }

            @Override
            public void done(String r) {
                res[0] = r;
                done.countDown();
            }
        }));
        assertTrue(done.await(20, java.util.concurrent.TimeUnit.SECONDS));
        return res[0];
    }

    @Test
    public void putBackReturnsLaneAssistToBothWithWrite3() throws Exception {
        adas().values.put(Adas.ADAS_LKS_MODE, 0);
        String r = putBack();
        assertEquals("[" + Adas.ADAS_LKS_MODE_SET + "=3]", adas().writes.toString());
        assertEquals(Integer.valueOf(3), adas().values.get(Adas.ADAS_LKS_MODE));
        assertTrue(r, r.contains("Lane assist: back to Both"));
        assertTrue(d50fLog(), d50fLog().contains("lane: put back: reads 0, parked, writing ADAS_LKS_MODE_SET = 3"));
        // a put back is not a Try once: it proves nothing for Keep off
        assertTrue(D50fKeepPlan.laneProofs(d50fLog()).isEmpty());
    }

    @Test
    public void putBackLeavesLaneAssistAloneWhenBothOrNotInP() throws Exception {
        String r = putBack();   // the fake starts on Both
        assertTrue(r, r.contains("Lane assist: left as it is (reads Both)"));
        adas().values.put(Adas.ADAS_LKS_MODE, 1);
        BYDAutoGearboxDevice.gear = 4;
        r = putBack();
        assertTrue(r, r.contains("Lane assist: not changed, the car is not parked in P"));
        assertTrue(adas().writes.toString(), adas().writes.isEmpty());
    }

    @Test
    public void laneOnceThatDoesNothingProvesNothing() throws Exception {
        adas();
        BYDAutoADASDevice.lksTakes.clear();
        String r = D50fTest.laneOne(c, D50fKeepPlan.LANE_OFF);
        assertTrue(r, r.contains("still reads Both"));
        assertTrue(d50fLog(), d50fLog().contains("lane try: from 3, wrote 0, read 3 after 3 s"));
        assertTrue(D50fKeepPlan.laneProofs(d50fLog()).isEmpty());
    }

    @Test
    public void laneOnceOnlyInPAndOnlyWhenThereIsSomethingToSee() throws Exception {
        BYDAutoGearboxDevice.gear = 4;   // standing in D
        String r = D50fTest.laneOne(c, D50fKeepPlan.LANE_OFF);
        assertTrue(r, r.contains("not parked"));
        BYDAutoGearboxDevice.gear = 1;
        BYDAutoSpeedDevice.speed = 30;
        D50fTest.laneOne(c, D50fKeepPlan.LANE_OFF);
        BYDAutoSpeedDevice.speed = 0;
        adas().values.put(Adas.ADAS_LKS_MODE, 0);
        r = D50fTest.laneOne(c, D50fKeepPlan.LANE_OFF);
        assertTrue(r, r.contains("already reads Off"));
        adas().values.put(Adas.ADAS_LKS_MODE, 65535);
        r = D50fTest.laneOne(c, D50fKeepPlan.LANE_OFF);
        assertTrue(r, r.contains("can't read"));
        assertTrue(adas().writes.toString(), adas().writes.isEmpty());
    }

    @Test
    public void laneTryRunsOnItsOwnThread() throws Exception {
        final String[] res = new String[1];
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        D50fTest.busy = false;
        assertTrue(D50fTest.tryLane(c, D50fKeepPlan.LANE_OFF, new D50fTest.Progress() {
            @Override
            public void step(String s) {
            }

            @Override
            public void done(String r) {
                res[0] = r;
                done.countDown();
            }
        }));
        assertTrue(done.await(20, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(res[0], res[0].contains("reads Off"));
        assertTrue(!D50fTest.busy);
    }
}
