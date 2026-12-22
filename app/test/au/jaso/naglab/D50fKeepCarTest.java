package au.jaso.naglab;

import android.content.Context;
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

import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * D50fKeep against the fake classic SDK: the car came back on with everything on (DAPEQT), the
 * test log holds kosmos5457's real Try off once from ZNSN8Y. Parked: the proven ones are written
 * with the proven values and read back off. Moving: nothing is written.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class D50fKeepCarTest {
    private Context c;

    @Before
    public void setUp() throws Exception {
        c = RuntimeEnvironment.getApplication();
        BYDAutoSettingDevice.forget();
        BYDAutoADASDevice.forget();
        BYDAutoGearboxDevice.gear = 1;
        BYDAutoSpeedDevice.speed = 0;
        for (String f : new String[]{D50fTest.LOG, D50fTest.WATCH_APP, D50fTest.WATCH_SHELL}) D50fTest.file(c, f).delete();
        try (FileOutputStream o = new FileOutputStream(D50fTest.file(c, D50fTest.LOG))) {
            o.write((D50fKeepPlanTest.LOG + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    private void pass() throws Exception {
        Map<String, Integer> fails = new HashMap<>();
        Set<String> said = new HashSet<>();
        Map<String, Integer> last = new HashMap<>();
        D50fKeep.pass(c, fails, said, last, android.os.SystemClock.elapsedRealtime());
    }

    @Test
    public void parkedAfterAStartWritesTheProvenOnesOff() throws Exception {
        pass();
        BYDAutoSettingDevice d = BYDAutoSettingDevice.getInstance(D50fCar.wrap(c));
        String w = d.writes.toString();
        assertTrue(w, w.contains(Setting.SETTING_DMS_CONFIG_MODE_SET + "=3"));
        assertEquals(2, new D50fCar(c, "app").read("Setting", D50fPlan.DMS.status));
        String log = D50fTest.read(D50fTest.file(c, D50fTest.LOG));
        assertTrue(log, log.contains("keep: dms: reads 0") && log.contains("kept OFF"));
        // the fake's lane keeping reads 2, a value his car never showed: left alone, never written
        assertTrue(log, log.contains("keep: elka: reads 2, not the on (1) or off (0) this car showed: left alone"));
        assertTrue(BYDAutoADASDevice.getInstance(D50fCar.wrap(c)).writes.isEmpty());
        assertFalse(D50fTest.busy);
        // keep's own lines are not proofs
        assertEquals(D50fKeepPlan.proofs(D50fKeepPlanTest.LOG).keySet(), D50fKeep.proofs(c).keySet());
    }

    @Test
    public void movingWritesNothing() throws Exception {
        BYDAutoGearboxDevice.gear = 4;
        BYDAutoSpeedDevice.speed = 40;
        pass();
        assertTrue(BYDAutoSettingDevice.getInstance(D50fCar.wrap(c)).writes.isEmpty());
        String log = D50fTest.read(D50fTest.file(c, D50fTest.LOG));
        assertTrue(log, log.contains("waiting until parked"));
    }

    @Test
    public void nothingProvenWritesNothing() throws Exception {
        D50fTest.file(c, D50fTest.LOG).delete();
        pass();
        assertTrue(BYDAutoSettingDevice.getInstance(D50fCar.wrap(c)).writes.isEmpty());
        assertTrue(D50fKeep.status, D50fKeep.status.startsWith("nothing proven"));
    }

    @Test
    public void testRunningLeavesTheCarAlone() throws Exception {
        D50fTest.busy = true;
        try {
            pass();
            assertTrue(BYDAutoSettingDevice.getInstance(D50fCar.wrap(c)).writes.isEmpty());
        } finally {
            D50fTest.busy = false;
        }
    }
}
