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
        D50fKeep.forgetRetries();
        BYDAutoGearboxDevice.gear = 1;
        BYDAutoGearboxDevice.driver = null;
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

    // ------------------------------------------------------------- lane assist choice (D63)

    private BYDAutoADASDevice adas() {
        return BYDAutoADASDevice.getInstance(D50fCar.wrap(c));
    }

    /** A Try once that worked on this car, then the car starts again with lane assist on Both. */
    private void triedAndRestarted(int target) throws Exception {
        D50fTest.laneOne(c, target);
        adas().values.put(Adas.ADAS_LKS_MODE, 3);
        adas().writes.clear();
    }

    private String log() {
        return D50fTest.read(D50fTest.file(c, D50fTest.LOG));
    }

    @Test
    public void keepsTheLaneChoiceWithTheValueTryOnceProved() throws Exception {
        triedAndRestarted(D50fKeepPlan.LANE_WARNING);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_WARNING);
        pass();
        assertEquals("[" + Adas.ADAS_LKS_MODE_SET + "=1]", adas().writes.toString());
        assertEquals(Integer.valueOf(1), adas().values.get(Adas.ADAS_LKS_MODE));
        assertTrue(log(), log().contains("keep: lane: reads 3") && log().contains("reads 1: kept"));
    }

    @Test
    public void laneOffAloneIsEnoughToKeep() throws Exception {
        D50fTest.file(c, D50fTest.LOG).delete();   // nothing else proven on this car
        triedAndRestarted(D50fKeepPlan.LANE_OFF);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_OFF);
        pass();
        assertEquals("[" + Adas.ADAS_LKS_MODE_SET + "=0]", adas().writes.toString());
        assertEquals(Integer.valueOf(0), adas().values.get(Adas.ADAS_LKS_MODE));
    }

    @Test
    public void aChoiceWithoutAProofIsNeverWritten() throws Exception {
        triedAndRestarted(D50fKeepPlan.LANE_WARNING);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_OFF);   // only Warning was proven
        pass();
        assertTrue(adas().writes.toString(), adas().writes.isEmpty());
        assertTrue(log(), log().contains("keep: lane: no Try once on this car"));
    }

    @Test
    public void noChoiceLeavesLaneAssistAlone() throws Exception {
        triedAndRestarted(D50fKeepPlan.LANE_OFF);
        pass();
        assertTrue(adas().writes.toString(), adas().writes.isEmpty());
    }

    @Test
    public void laneIsNeverWrittenOutOfP() throws Exception {
        triedAndRestarted(D50fKeepPlan.LANE_OFF);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_OFF);
        BYDAutoGearboxDevice.gear = 4;   // standing at the lights
        pass();
        assertTrue(adas().writes.toString(), adas().writes.isEmpty());
        assertTrue(log(), log().contains("keep: lane: reads 3, waiting until parked in P"));
    }

    @Test
    public void aWriteThatStopsWorkingIsReadBackAndGivenUpAfterThree() throws Exception {
        triedAndRestarted(D50fKeepPlan.LANE_OFF);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_OFF);
        BYDAutoADASDevice.lksTakes.clear();
        Map<String, Integer> fails = new HashMap<>();
        Set<String> said = new HashSet<>();
        Map<String, Integer> last = new HashMap<>();
        for (int i = 0; i < 5; i++) D50fKeep.pass(c, fails, said, last, 0);
        assertEquals(3, adas().writes.size());
        assertTrue(log(), log().contains("reads 3: didn't take"));
    }

    // ------------------------------------------ the night on kosmos5457's car (VGR2KE, RXM6HD)

    private final Map<String, Integer> fails = new HashMap<>(), last = new HashMap<>();
    private final Set<String> said = new HashSet<>();

    private void look() throws Exception {
        D50fKeep.pass(c, fails, said, last, 0);
    }

    /** One app run through an evening: everything kept off, then lane assist (and lane keeping)
     *  come back on with a car that no longer takes a write, until the app gives up on it. */
    private void gaveUpOvernight() throws Exception {
        triedAndRestarted(D50fKeepPlan.LANE_OFF);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_OFF);
        look();
        assertEquals(Integer.valueOf(0), adas().values.get(Adas.ADAS_LKS_MODE));
        lksTook = new HashMap<>(BYDAutoADASDevice.lksTakes);
        BYDAutoADASDevice.lksTakes.clear();
        adas().values.put(Adas.ADAS_LKS_MODE, 3);
        fails.put("elka", D50fKeepPlan.MAX_FAILS);
        for (int i = 0; i < 5; i++) look();
        assertTrue(log(), log().contains("keep: lane: 3 writes didn't take, stopped: another go in 10 min or at the next start"));
        adas().writes.clear();
        BYDAutoADASDevice.lksTakes.putAll(lksTook);   // awake again: it takes writes as before
        // still the same night: lane assist flips on, nothing else does, and it stays given up
        look();
        assertTrue(adas().writes.toString(), adas().writes.isEmpty());
    }

    private Map<Integer, Integer> lksTook;

    /** The morning: the car switches driver monitoring back on, the app never restarted. */
    @Test
    public void aNewStartWithTheAppStillRunningTriesAgain() throws Exception {
        gaveUpOvernight();
        BYDAutoSettingDevice.getInstance(D50fCar.wrap(c)).values.put(Setting.SETTING_DMS_CONFIG_MODE, 0);
        adas().values.put(Adas.ADAS_ELKA_SWITCH_STATE, 1);
        look();
        assertEquals("lane assist off again", Integer.valueOf(0), adas().values.get(Adas.ADAS_LKS_MODE));
        assertTrue(adas().writes.toString(), adas().writes.contains(Adas.ADAS_ELKA_SWITCH_SET + "=1"));
        assertTrue(log(), log().contains("keep: new start (dms back on): trying again, had not taken: "));
    }

    /** Lane assist is all he keeps: the car's boot message says it's a new start. */
    @Test
    public void theBootMessageIsANewStartToo() throws Exception {
        gaveUpOvernight();
        D50fKeep.carStarted();
        look();
        assertEquals(Integer.valueOf(0), adas().values.get(Adas.ADAS_LKS_MODE));
        assertTrue(log(), log().contains("keep: new start (boot message)"));
        // one message, one fresh go
        adas().writes.clear();
        BYDAutoADASDevice.lksTakes.clear();
        adas().values.put(Adas.ADAS_LKS_MODE, 3);
        for (int i = 0; i < 6; i++) look();
        int lane = 0;
        for (String w : adas().writes) if (w.startsWith(Adas.ADAS_LKS_MODE_SET + "=")) lane++;
        assertEquals(3, lane);
    }

    /** A new start on the move writes nothing until it's parked. */
    @Test
    public void aNewStartStillWaitsUntilParked() throws Exception {
        gaveUpOvernight();
        BYDAutoGearboxDevice.gear = 4;
        BYDAutoSpeedDevice.speed = 40;
        D50fKeep.carStarted();
        look();
        assertTrue(adas().writes.toString(), adas().writes.isEmpty());
        BYDAutoGearboxDevice.gear = 1;
        BYDAutoSpeedDevice.speed = 0;
        look();
        assertEquals(Integer.valueOf(0), adas().values.get(Adas.ADAS_LKS_MODE));
    }

    // ------------------------------------- the start he drove off from at once (E8TT4H, 23:45)

    private BYDAutoSettingDevice setting() {
        return BYDAutoSettingDevice.getInstance(D50fCar.wrap(c));
    }

    /** All six on again, as his car has them at each start; his lane keeping takes write 1 as off (0). */
    private void allSixOn() {
        BYDAutoADASDevice.elkaWrite = new int[]{1, 0};
        setting().values.put(Setting.SETTING_FATIGUE_RELIEF_SWITCH_S, 1);
        setting().values.put(Setting.SETTING_DISTRACTION_SWITCH_S, 1);
        setting().values.put(Setting.SETTING_DMS_CONFIG_MODE, 0);
        setting().values.put(Setting.SETTING_CPD_SWITCH_STATE, 1);
        adas().values.put(Adas.ADAS_ELKA_SWITCH_STATE, 1);
        adas().values.put(Adas.ADAS_LKS_MODE, 3);
        setting().writes.clear();
        adas().writes.clear();
    }

    private void allSixOff() {
        assertEquals(log(), Integer.valueOf(0), adas().values.get(Adas.ADAS_LKS_MODE));
        assertEquals(Integer.valueOf(0), adas().values.get(Adas.ADAS_ELKA_SWITCH_STATE));
        assertEquals(Integer.valueOf(2), setting().values.get(Setting.SETTING_FATIGUE_RELIEF_SWITCH_S));
        assertEquals(Integer.valueOf(2), setting().values.get(Setting.SETTING_DISTRACTION_SWITCH_S));
        assertEquals(Integer.valueOf(2), setting().values.get(Setting.SETTING_DMS_CONFIG_MODE));
        assertEquals(Integer.valueOf(2), setting().values.get(Setting.SETTING_CPD_SWITCH_STATE));
    }

    /** P now, D this many ms from now. */
    private static void leavesPIn(long ms) {
        final long at = D50fCar.now() + ms;
        BYDAutoGearboxDevice.driver = () -> D50fCar.now() >= at ? 4 : 1;
    }

    private int times(String part) {
        return log().split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    /** All six on, out of P 3.5 s into the look: lane assist, the one that needs P, still goes off. */
    @Test
    public void laneIsOffBeforeHeLeavesP() throws Exception {
        triedAndRestarted(D50fKeepPlan.LANE_OFF);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_OFF);
        allSixOn();
        leavesPIn(3500);
        look();
        allSixOff();
        assertFalse(log(), log().contains("waiting until parked in P"));
        // and the report can tell: what each one read when the car was out of P
        assertEquals(log(), 1, times("keep: the car is out of P (gear 4)"));
        assertTrue(log(), log().contains("fatigue=2 distraction=2 dms=2 cpd=2 elka=0 lane=0"));
        look();
        assertEquals("said once a drive", 1, times("keep: the car is out of P"));
    }

    /** The screen comes on while a look is running, as at each start (9DCTFK, 14:17:32): the kick
     *  interrupts the keep thread. The note of what a try proved still reads, and what was written
     *  is read back and logged before the next look. */
    @Test
    public void aKickInTheMiddleOfALookSkipsNothing() throws Exception {
        triedAndRestarted(D50fKeepPlan.LANE_OFF);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_OFF);
        allSixOn();
        final boolean[] kicked = {false};
        BYDAutoGearboxDevice.driver = () -> {
            if (!kicked[0]) Thread.currentThread().interrupt();
            kicked[0] = true;
            return 1;
        };
        int cut = 0;
        for (int i = 0; i < 2; i++) {
            try {
                look();
            } catch (InterruptedException e) {
                cut++;   // the keep thread looks again at once
            }
        }
        assertFalse(log(), log().contains("no Try once on this car proved Off"));
        assertEquals("the kick still brings a new look", 1, cut);
        allSixOff();
        assertEquals(log(), 1, times(": kept Off"));
        assertEquals(log(), 5, times(": kept OFF"));
        int lane = 0;
        for (String w : adas().writes) if (w.startsWith(Adas.ADAS_LKS_MODE_SET + "=")) lane++;
        assertEquals("one write is enough", 1, lane);
    }

    /** The same with the app still running and lane assist given up on overnight: the new start is
     *  seen before lane assist's turn, and only once. */
    @Test
    public void aGivenUpLaneIsOffBeforeHeLeavesPToo() throws Exception {
        BYDAutoADASDevice.elkaWrite = new int[]{1, 0};
        setting().values.put(Setting.SETTING_DMS_CONFIG_MODE, 2);
        gaveUpOvernight();
        allSixOn();
        leavesPIn(3500);
        look();
        allSixOff();
        assertEquals(log(), 1, times("keep: new start ("));
        assertEquals(log(), 1, times("keep: dms: the car put it back on"));
    }

    /** Lane assist refusing its first go at a start is one try gone, not wiped by the other
     *  switches being read again after it. */
    @Test
    public void theStartSignDoesNotWipeTheTryItLedTo() throws Exception {
        gaveUpOvernight();
        allSixOn();
        BYDAutoADASDevice.lksTakes.clear();
        for (int i = 0; i < 5; i++) look();
        assertEquals(3, laneWrites());
    }

    /** Driving off while lane assist is being tried: nothing else is written on the move. */
    @Test
    public void theOthersAreNotWrittenOnceHeIsMoving() throws Exception {
        triedAndRestarted(D50fKeepPlan.LANE_OFF);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_OFF);
        allSixOn();
        BYDAutoADASDevice.lksTakes.clear();   // the try runs its full 3 s
        Thread drive = new Thread(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
            }
            BYDAutoGearboxDevice.gear = 4;
            BYDAutoSpeedDevice.speed = 20;
        });
        drive.start();
        look();
        drive.join();
        assertEquals(1, laneWrites());
        assertTrue(setting().writes.toString(), setting().writes.isEmpty());
    }

    // ------------------------------- gave up in the middle of a start (X4C8WS, 28 Dec 10:34)

    private static void minutes(long m) {
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(m));
    }

    private int laneWrites() {
        int n = 0;
        for (String w : adas().writes) if (w.startsWith(Adas.ADAS_LKS_MODE_SET + "=")) n++;
        return n;
    }

    /** Same start, the car took writes again: 10 minutes after it stopped, it has another go. */
    @Test
    public void aGiveUpGetsAnotherGoTenMinutesLaterInTheSameStart() throws Exception {
        gaveUpOvernight();
        minutes(9);
        look();
        assertEquals("9 min: still stopped", 0, laneWrites());
        minutes(1);
        look();
        assertEquals(Integer.valueOf(0), adas().values.get(Adas.ADAS_LKS_MODE));
        assertTrue(log(), log().contains("keep: lane: 10 min since it stopped: trying again in the same start"));
    }

    /** It still refuses: three more, then 20 minutes, never sooner. */
    @Test
    public void aSecondGiveUpWaitsLonger() throws Exception {
        gaveUpOvernight();
        BYDAutoADASDevice.lksTakes.clear();   // and still refusing
        minutes(10);
        for (int i = 0; i < 5; i++) look();
        assertEquals(3, laneWrites());
        adas().writes.clear();
        minutes(19);
        look();
        assertEquals("19 min after the second stop: nothing", 0, laneWrites());
        minutes(1);
        look();
        assertEquals(1, laneWrites());
    }

    /** Three goes (10, 20, 40 min), then the parked car is left alone until the next start: the
     *  app runs all night there and the car refuses writes then. */
    @Test
    public void afterThreeGoesItWaitsForTheNextStart() throws Exception {
        gaveUpOvernight();
        BYDAutoADASDevice.lksTakes.clear();
        for (long m : new long[]{10, 20, 40}) {
            minutes(m);
            for (int i = 0; i < 5; i++) look();
        }
        assertEquals(9, laneWrites());
        assertTrue(log(), log().contains("keep: lane: 3 writes didn't take, stopped until the next start"));
        adas().writes.clear();
        minutes(8 * 60);
        look();
        assertEquals("all night: nothing", 0, laneWrites());
        D50fKeep.carStarted();
        look();
        assertEquals(1, laneWrites());
    }

    /** It stopped, then the switch went off by itself: no go, nothing said, nothing counted. */
    @Test
    public void noRetryWhenItAlreadyReadsOff() throws Exception {
        gaveUpOvernight();
        adas().values.put(Adas.ADAS_LKS_MODE, 0);
        minutes(10);
        look();
        assertTrue(log(), !log().contains("trying again in the same start"));
        adas().values.put(Adas.ADAS_LKS_MODE, 3);
        look();
        assertEquals("the first go still comes at 10 min, not 20", 1, laneWrites());
    }

    /** A new start begins at 10 minutes again. */
    @Test
    public void aNewStartForgetsTheLongerWait() throws Exception {
        gaveUpOvernight();
        BYDAutoADASDevice.lksTakes.clear();
        minutes(10);
        for (int i = 0; i < 5; i++) look();
        D50fKeep.carStarted();
        for (int i = 0; i < 5; i++) look();   // fresh go: three more that don't take
        adas().writes.clear();
        minutes(10);
        look();
        assertEquals(1, laneWrites());
    }

    @Test
    public void reportShowsTriedReadAndProven() throws Exception {
        String r = D50fKeep.report(c);
        assertTrue(r, r.contains("lane assist: reads now 3, choice none, tried: none, proven: none"));
        triedAndRestarted(D50fKeepPlan.LANE_OFF);
        D50fKeep.setLane(c, D50fKeepPlan.LANE_OFF);
        r = D50fKeep.report(c);
        assertTrue(r, r.contains("choice Off, tried: [from 3 wrote 0 read 0], proven: Off = write 0"));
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
