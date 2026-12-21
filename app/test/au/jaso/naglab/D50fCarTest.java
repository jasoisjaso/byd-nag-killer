package au.jaso.naglab;

import android.content.Context;
import android.hardware.bydauto.BYDAutoFeatureIds.Adas;
import android.hardware.bydauto.BYDAutoFeatureIds.Setting;
import android.hardware.bydauto.adas.BYDAutoADASDevice;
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
}
