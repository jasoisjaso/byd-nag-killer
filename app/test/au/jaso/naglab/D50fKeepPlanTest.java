package au.jaso.naglab;

import java.util.Map;

/** D50fKeepPlan: "keep off at every start" on the Sealion 5 (D63, kosmos5457). The log below is
 *  his car's own, from car report ZNSN8Y (21 Dec): every write read back off. DAPEQT, a few
 *  minutes later after a car restart, read them all back on (1, 1, 0, 1, 1). */
public class D50fKeepPlanTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final String LOG = String.join("\n",
            "12:34:49  switch test started, 240 s, both routes",
            "21:47:19  fatigue: app route, reads 1, parked, switch test saw 2->1, writing SETTING_FATIGUE_RELIEF_SWITCH_S_SET = 2 (Seal D50F (proven off), Sealion 5 read 1 = on (DV8244))",
            "21:47:19  fatigue: set(SETTING_FATIGUE_RELIEF_SWITCH_S_SET=850567186, 2) -> 0",
            "21:47:20  fatigue: read back 2 = OFF, it took",
            "21:47:20  distraction: app route, reads 1, parked, switch test saw 1->2, writing SETTING_DISTRACTION_SWITCH_S_SET = 2 (Seal D50F (proven off), Sealion 5 read 1 = on (DV8244))",
            "21:47:20  distraction: set(SETTING_DISTRACTION_SWITCH_S_SET=850567188, 2) -> 0",
            "21:47:21  distraction: read back 2 = OFF, it took",
            "21:47:21  dms: app route, reads 0, parked, switch test saw 0->2, writing SETTING_DMS_CONFIG_MODE_SET = 3 (Seal D50F (proven off: write 3, reads 2), Sealion 5 read 0 = on (DV8244))",
            "21:47:21  dms: set(SETTING_DMS_CONFIG_MODE_SET=850567184, 3) -> 0",
            "21:47:21  dms: read back 2 = OFF, it took",
            "21:47:25  3 s later: fatigue=2 distraction=2 dms=2 cpd=1 elka=1",
            "21:49:12  cpd: app route, reads 1, parked, switch test saw 1->2, writing SETTING_CPD_SWITCH_SET = 2 (Sealion 5 read 1 = On (DV8244); off 2 / delay 3 / write 2 only seen on a Seal U DM-i)",
            "21:49:12  cpd: set(SETTING_CPD_SWITCH_SET=1324617778, 2) -> 0",
            "21:49:12  cpd: read back 2 = OFF, it took",
            "21:50:16  elka: app route, reads 1, parked, switch test saw 1->0, writing ADAS_ELKA_SWITCH_SET = 1 (never read on a D50F yet; write 1 = off is the convention on other BYDs)",
            "21:50:16  elka: set(ADAS_ELKA_SWITCH_SET=944767046, 1) -> 0",
            "21:50:17  elka: read back 0 = OFF, it took");

    /** Lane assist (D63): reads are Off 0, Warning 1, Prevention 2, Both 3 (kosmos5457's reports
     *  DU3GVC, WZTHFZ, HQ2PNV, AX8TTD). No write was ever seen, so only a Try once proves one. */
    static void lane() {
        int off = D50fKeepPlan.LANE_OFF, warn = D50fKeepPlan.LANE_WARNING;
        check(off == 0 && warn == 1, "the choice is what the car reads: Off 0, Warning 1");
        check(D50fKeepPlan.laneProofs(LOG).isEmpty(), "the other switches' tries prove nothing for lane assist");

        String worked = String.join("\n",
                "10:00:00  lane try: reads 3, parked, writing ADAS_LKS_MODE_SET = 1 (candidate for Off)",
                "10:00:03  lane try: from 3, wrote 1, read 0 after 3 s",
                "10:01:03  lane try: from 0, wrote 2, read 1 after 3 s");
        // a made-up car that takes "one more", as the Sealion 7 does: proofs follow what was read
        check(D50fKeepPlan.laneProofs(worked).toString().equals("{0=1, 1=2}"),
                "what was read back says what a write does: " + D50fKeepPlan.laneProofs(worked));
        check(D50fKeepPlan.proofs(worked).isEmpty(), "lane tries are not switch proofs");

        String other = "10:00:03  lane try: from 3, wrote 2, read 2 after 3 s";
        check(!D50fKeepPlan.laneProofs(other).containsKey(warn) && !D50fKeepPlan.laneProofs(other).containsKey(off),
                "write 2 that reads Prevention proves neither Off nor Warning");
        check(D50fKeepPlan.laneProofs("10:00:03  lane try: from 3, wrote 1, read 3 after 3 s").isEmpty(),
                "nothing changed: nothing proven");
        check(D50fKeepPlan.laneProofs("10:00:03  lane try: from 3, wrote 1, read no answer after 3 s").isEmpty(),
                "no answer: nothing proven");
        check(D50fKeepPlan.laneProofs(worked + "\n11:00:00  lane try: from 3, wrote 1, read 3 after 3 s").toString()
                .equals("{1=2}"), "a later try where the same write did nothing takes the proof back");
        check(D50fKeepPlan.laneProofs(worked + "\n11:00:00  lane try: from 3, wrote 1, read 1 after 3 s").toString()
                .equals("{1=1}"), "one write value only ever stands for the newest thing it did");
        check(D50fKeepPlan.laneTries(worked).toString().equals("[from 3 wrote 1 read 0, from 0 wrote 2 read 1]"),
                "the report's list of tries: " + D50fKeepPlan.laneTries(worked));

        // kosmos5457's real tries, word for word from NCN4M9 + N5HDE4 (Sealion 5 D50F, exp21):
        // the car takes ADAS_LKS_MODE_SET as the number it reads (1 -> Warning from Both and from
        // Prevention, 2 on Prevention -> 2). Off by write 1 never happened.
        String kosmos = String.join("\n",
                "07:37:24  lane try: reads 3, parked, writing ADAS_LKS_MODE_SET = 1 (candidate for Off)",
                "07:37:27  lane try: from 3, wrote 1, read 1 after 3 s",
                "07:40:28  lane try: reads 2, parked, writing ADAS_LKS_MODE_SET = 2 (candidate for Warning)",
                "07:40:31  lane try: from 2, wrote 2, read 2 after 3 s",
                "07:42:06  lane try: reads 2, parked, writing ADAS_LKS_MODE_SET = 1 (candidate for Off)",
                "07:42:09  lane try: from 2, wrote 1, read 1 after 3 s",
                "07:43:20  lane try: reads 1, parked, writing ADAS_LKS_MODE_SET = 1 (candidate for Off)",
                "07:43:23  lane try: from 1, wrote 1, read 1 after 3 s");
        check(D50fKeepPlan.laneProofs(kosmos).toString().equals("{1=1}"),
                "kosmos's car: Warning only = write 1 is proven, Off is not: " + D50fKeepPlan.laneProofs(kosmos));
        check(D50fKeepPlan.laneTries(kosmos).toString().equals(
                        "[from 3 wrote 1 read 1, from 2 wrote 2 read 2, from 2 wrote 1 read 1, from 1 wrote 1 read 1]"),
                "his report's tried list: " + D50fKeepPlan.laneTries(kosmos));

        // the values Try once and Put back write: the number the car reads (D50F, from his tries)
        check(D50fKeepPlan.laneCandidate(off) == 0, "Off candidate is write 0, not 1 (1 gave Warning)");
        check(D50fKeepPlan.laneCandidate(warn) == 1, "Warning is write 1, the value proven on his car");
        check(D50fKeepPlan.LANE_BOTH == 3 && D50fKeepPlan.laneCandidate(D50fKeepPlan.LANE_BOTH) == 3,
                "putting it back to Both writes 3");
        check(D50fKeepPlan.laneProofs(kosmos + "\n08:00:03  lane try: from 3, wrote 0, read 0 after 3 s").toString()
                .equals("{0=0, 1=1}"), "a write 0 that reads Off proves Off next to his Warning proof");

        // stricter than the other switches: in P, not merely standing
        check(D50fKeepPlan.laneParked(1, 0) && D50fKeepPlan.laneParked(1, Double.NaN), "gear P: parked");
        check(!D50fKeepPlan.laneParked(4, 0), "stopped at the lights in D is not parked");
        check(!D50fKeepPlan.laneParked(1, 20), "a speed reading wins over P");
        check(!D50fKeepPlan.laneParked(Integer.MIN_VALUE, 0), "gear unknown: not parked");

        Integer w = 1;
        for (int now = 1; now <= 3; now++) {
            check(D50fKeepPlan.laneAction(off, w, now, true, 0) == D50fKeepPlan.WRITE, "keep Off: reads " + now + ", write");
        }
        check(D50fKeepPlan.laneAction(off, w, 0, true, 0) == D50fKeepPlan.OK, "keep Off: reads 0, done");
        check(D50fKeepPlan.laneAction(warn, w, 3, true, 0) == D50fKeepPlan.WRITE, "Warning only: Both, write");
        check(D50fKeepPlan.laneAction(warn, w, 2, true, 0) == D50fKeepPlan.WRITE, "Warning only: Prevention, write");
        check(D50fKeepPlan.laneAction(warn, w, 1, true, 0) == D50fKeepPlan.OK, "Warning only: reads 1, done");
        check(D50fKeepPlan.laneAction(warn, w, 0, true, 0) == D50fKeepPlan.OK, "Warning only never switches warnings back on over Off");
        check(D50fKeepPlan.laneAction(off, null, 3, true, 0) == D50fKeepPlan.UNKNOWN, "no proven write: never write");
        check(D50fKeepPlan.laneAction(D50fKeepPlan.LANE_LEAVE, w, 3, true, 0) == D50fKeepPlan.OK, "no choice made: leave it");
        check(D50fKeepPlan.laneAction(off, w, 3, false, 0) == D50fKeepPlan.WAIT, "not parked: wait");
        check(D50fKeepPlan.laneAction(off, w, 65535, true, 0) == D50fKeepPlan.UNREAD, "no value: leave it");
        check(D50fKeepPlan.laneAction(off, w, 7, true, 0) == D50fKeepPlan.UNREAD, "not a lane mode: leave it");
        check(D50fKeepPlan.laneAction(off, w, 3, true, D50fKeepPlan.MAX_FAILS) == D50fKeepPlan.GAVE_UP, "3 fails: stop");
    }

    public static void main(String[] a) {
        Map<String, D50fKeepPlan.Proof> p = D50fKeepPlan.proofs(LOG);
        check(p.size() == 5, "all five proven on his car: " + p.keySet());
        D50fKeepPlan.Proof dms = p.get("dms");
        check(dms != null && dms.on == 0 && dms.write == 3 && dms.off == 2 && dms.set.equals("SETTING_DMS_CONFIG_MODE_SET"),
                "dms: on 0, write 3, reads 2: " + dms);
        D50fKeepPlan.Proof elka = p.get("elka");
        check(elka != null && elka.on == 1 && elka.write == 1 && elka.off == 0, "elka: on 1, write 1, reads 0: " + elka);
        D50fKeepPlan.Proof f = p.get("fatigue");
        check(f != null && f.on == 1 && f.write == 2 && f.off == 2, "fatigue: on 1, write 2, reads 2");

        // what didn't take, or the shell route, or a refusal, proves nothing
        String bad = String.join("\n",
                "10:00:00  fatigue: app route, reads 1, parked, writing SETTING_FATIGUE_RELIEF_SWITCH_S_SET = 2 (x)",
                "10:00:01  fatigue: read back 1 = didn't take",
                "10:01:00  cpd: shell route, reads 1, parked, switch test saw 1->2, writing SETTING_CPD_SWITCH_SET = 2 (x)",
                "10:01:01  cpd: read back 2 = OFF, it took",
                "10:02:00  elka: not written (app): run the switch test first",
                "10:02:01  elka: read back 0 = OFF, it took",
                "10:03:00  keep: dms: app route, reads 0, parked, writing SETTING_DMS_CONFIG_MODE_SET = 3 (x)",
                "10:03:01  keep: dms: read back 2 = OFF, it took");
        check(D50fKeepPlan.proofs(bad).isEmpty(), "didn't take / shell / refused / keep's own lines prove nothing: " + D50fKeepPlan.proofs(bad).keySet());

        // a later proof replaces an earlier one; a later failure doesn't remove a proof
        String twice = LOG + "\n22:00:00  dms: app route, reads 1, parked, writing SETTING_DMS_CONFIG_MODE_SET = 3 (x)\n22:00:01  dms: read back 3 = OFF, it took";
        check(D50fKeepPlan.proofs(twice).get("dms").on == 1 && D50fKeepPlan.proofs(twice).get("dms").off == 3, "the newest proof wins");

        // what to do: DAPEQT after the restart read them all back on
        check(D50fKeepPlan.action(dms, 0, "parked", 0) == D50fKeepPlan.WRITE, "dms reads 0 again, parked: write");
        check(D50fKeepPlan.action(dms, 2, "parked", 0) == D50fKeepPlan.OK, "reads off: nothing to do");
        check(D50fKeepPlan.action(dms, 0, "moving (40 km/h)", 0) == D50fKeepPlan.WAIT, "moving: never write, wait for parked");
        check(D50fKeepPlan.action(dms, 0, "unknown", 0) == D50fKeepPlan.WAIT, "can't tell if parked: wait");
        check(D50fKeepPlan.action(dms, 7, "parked", 0) == D50fKeepPlan.UNKNOWN, "a value his car never showed: leave it");
        check(D50fKeepPlan.action(dms, 65535, "parked", 0) == D50fKeepPlan.UNREAD, "no value: leave it");
        check(D50fKeepPlan.action(dms, Integer.MIN_VALUE, "parked", 0) == D50fKeepPlan.UNREAD, "no answer: leave it");
        check(D50fKeepPlan.action(dms, 0, "parked", D50fKeepPlan.MAX_FAILS) == D50fKeepPlan.GAVE_UP, "3 writes that didn't take: stop for this run");
        check(D50fKeepPlan.action(null, 0, "parked", 0) == D50fKeepPlan.UNKNOWN, "no proof: never write");

        // a new start with the app still running (VGR2KE, RXM6HD): these come back on only then
        check(D50fKeepPlan.startSign(dms, 2, 0) && D50fKeepPlan.startSign(f, 2, 1), "driver monitoring or fatigue back on: the car started");
        check(!D50fKeepPlan.startSign(elka, 0, 1), "lane keeping back on is not a start: it does that all night");
        check(!D50fKeepPlan.startSign(dms, 0, 0) && !D50fKeepPlan.startSign(dms, 2, 2), "unchanged is not a start");
        check(!D50fKeepPlan.startSign(dms, null, 0), "the first look is not a start by itself");
        check(!D50fKeepPlan.startSign(dms, 2, 65535) && !D50fKeepPlan.startSign(null, 2, 0), "no value, or not proven: not a start");

        // pace: quick after a start or a wake, then once a minute
        check(D50fKeepPlan.delay(0) == D50fKeepPlan.QUICK_MS && D50fKeepPlan.delay(D50fKeepPlan.QUICK_FOR_MS - 1) == D50fKeepPlan.QUICK_MS,
                "every 5 s for the first 3 minutes");
        check(D50fKeepPlan.delay(D50fKeepPlan.QUICK_FOR_MS) == D50fKeepPlan.SLOW_MS, "then every minute");
        check(D50fKeepPlan.QUICK_MS == 5_000 && D50fKeepPlan.SLOW_MS == 60_000 && D50fKeepPlan.QUICK_FOR_MS == 180_000, "the numbers");

        // gave up in the middle of a start (X4C8WS, 28 Dec 10:35): another go later in the same start
        long min = 60_000L;
        check(D50fKeepPlan.retryAfter(0) == 10 * min, "first go again 10 minutes after it stopped");
        check(D50fKeepPlan.retryAfter(1) == 20 * min && D50fKeepPlan.retryAfter(2) == 40 * min, "then 20, then 40");
        check(D50fKeepPlan.retryAfter(3) == 60 * min && D50fKeepPlan.retryAfter(30) == 60 * min, "never more than an hour apart");
        check(!D50fKeepPlan.retryDue(1_000L, 1_000L + 10 * min - 1, 0), "9 min 59 s: not yet");
        check(D50fKeepPlan.retryDue(1_000L, 1_000L + 10 * min, 0), "10 min: go again");
        check(!D50fKeepPlan.retryDue(1_000L, 1_000L + 10 * min, 1), "second time it waits 20");
        check(!D50fKeepPlan.retryDue(null, Long.MAX_VALUE, 0), "never stopped: nothing to retry");
        check(D50fKeepPlan.retryDue(1_000L, 1_000L + 40 * min, 2), "third go 40 min after");
        check(!D50fKeepPlan.retryDue(1_000L, Long.MAX_VALUE, D50fKeepPlan.MAX_ROUNDS), "after three goes: wait for the next start (not all night)");
        check(D50fKeepPlan.MAX_ROUNDS == 3, "three goes");

        lane();

        System.out.println(fails == 0 ? "OK D50fKeepPlanTest" : "FAILED D50fKeepPlanTest " + fails);
        if (fails > 0) System.exit(1);
    }
}
