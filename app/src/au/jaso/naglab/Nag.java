package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;

/**
 * The nags, one row each: everything about a nag that isn't a call to the car. The Nags page,
 * the quick button box, the button set, driver profiles and the driver notice all read these
 * rows, so a new nag is one row here plus its car side (NagService.adasRead / state / killAdas /
 * restore and the calls in AdasClient).
 *
 * Before this table each of those places had its own list or switch, and six of the switches
 * fell through to child detection for a nag they didn't know.
 *
 * No Android in here (NagTest on the Mac).
 */
final class Nag {
    static final String DMS = "dms", LANE = "lane", CHIME = "chime", CPD = "cpd",
            FCTB = "fctb", ELKA = "elka", AEB = "aeb";

    /** Button set keys are this + the id ("btn_dms"): same keys as 0.8. */
    static final String BUTTON_PREFIX = "btn_";

    final String id;
    /** As the car's own menu names it. */
    final String label;
    /** What it does, in a few words: the line under the name on the Nags page. */
    final String sub;
    /** The Keep off pref (its switch in the app). The keys are older than the ids: the
     *  chime's is "tone_off". */
    final String killKey;
    /** What the box says before a safety system is kept off; null for an everyday nag. A nag
     *  with this text is a safety system everywhere: Keep off asks first, it's off the buttons
     *  until added (and adding asks), a new driver never inherits it and the driver notice
     *  names it (docs/adr/0002). */
    final String confirm;
    /** Listed under SAFETY SYSTEMS on the Nags page. Child detection asks first too but sits
     *  with the everyday nags. */
    final boolean safetyRow;

    private Nag(String id, String label, String sub, String killKey, String confirm, boolean safetyRow) {
        this.id = id;
        this.label = label;
        this.sub = sub;
        this.killKey = killKey;
        this.confirm = confirm;
        this.safetyRow = safetyRow;
    }

    private static final String STAYS_OFF = "With Keep off on, it stays off at every start";

    /** In screen order: the order of the chips, the result card and the safety words. */
    static final Nag[] ALL = {
            new Nag(DMS, "Driver monitoring", "Camera alerts.", "dms_off", null, false),
            new Nag(LANE, "Lane assist", "Nudges and buzz.", "lane_off", null, false),
            new Nag(ELKA, "Emergency lane keeping", "Steers back from the edge.", "elka_off",
                    "Emergency lane keeping steers you back if you drift toward another car or "
                            + "off the road. " + STAYS_OFF + ".", true),
            new Nag(FCTB, "Cross traffic brake", "Brakes for crossing traffic.", "fctb_off",
                    "Cross traffic brake can brake the car for traffic crossing in front of you "
                            + "at low speed. " + STAYS_OFF + ".", true),
            new Nag(AEB, "Emergency braking", "Brakes before a crash.", "aeb_off",
                    "Emergency braking brakes the car by itself when it sees a crash coming, "
                            + "including for people and cyclists. " + STAYS_OFF + " and the car will not brake for you.",
                    true),
            new Nag(CHIME, "Speed limit chime", "Limit tone and warning.", "tone_off", null, false),
            new Nag(CPD, "Child detection", "Child left in car alarm.", "cpd_off",
                    "Child detection warns you if a child is left in the car. " + STAYS_OFF + ".", false),
    };

    /** The row for an id, or null when there is no such nag (an id from outside the app). */
    static Nag of(String id) {
        for (Nag n : ALL) if (n.id.equals(id)) return n;
        return null;
    }

    /** The row for one of the app's own ids. An unknown one is a mistake in the code, and it
     *  must not quietly become some other nag's key or words. */
    static Nag get(String id) {
        Nag n = of(id);
        if (n == null) throw new IllegalArgumentException("no such nag: " + id);
        return n;
    }

    boolean safety() {
        return confirm != null;
    }

    String buttonKey() {
        return BUTTON_PREFIX + id;
    }

    // The fields above stay in English: NagTest pins them, and they are built once when the class
    // loads, before the app has picked a language. On screen, use these: they're in the app's
    // language at the time of asking (res/values/strings.xml, pure_nag_*).

    /** The name, as the car's own menu has it. */
    String label() {
        switch (id) {
            case DMS: return Words.t("pure_nag_dms");
            case LANE: return Words.t("pure_nag_lane");
            case ELKA: return Words.t("pure_nag_elka");
            case FCTB: return Words.t("pure_nag_fctb");
            case AEB: return Words.t("pure_nag_aeb");
            case CHIME: return Words.t("pure_nag_chime");
            case CPD: return Words.t("pure_nag_cpd");
            default: return label;
        }
    }

    /** The line under the name on the Nags page. */
    String sub() {
        switch (id) {
            case DMS: return Words.t("pure_nag_dms_sub");
            case LANE: return Words.t("pure_nag_lane_sub");
            case ELKA: return Words.t("pure_nag_elka_sub");
            case FCTB: return Words.t("pure_nag_fctb_sub");
            case AEB: return Words.t("pure_nag_aeb_sub");
            case CHIME: return Words.t("pure_nag_chime_sub");
            case CPD: return Words.t("pure_nag_cpd_sub");
            default: return sub;
        }
    }

    /** What the box says before a safety system is kept off; null for an everyday nag. */
    String confirm() {
        if (confirm == null) return null;
        switch (id) {
            case ELKA: return Words.t("pure_nag_elka_confirm");
            case FCTB: return Words.t("pure_nag_fctb_confirm");
            case AEB: return Words.t("pure_nag_aeb_confirm");
            case CPD: return Words.t("pure_nag_cpd_confirm");
            default: return confirm;
        }
    }

    /** "Keep emergency braking off?" */
    String confirmTitle() {
        switch (id) {
            case ELKA: return Words.t("pure_nag_elka_confirm_title");
            case FCTB: return Words.t("pure_nag_fctb_confirm_title");
            case AEB: return Words.t("pure_nag_aeb_confirm_title");
            case CPD: return Words.t("pure_nag_cpd_confirm_title");
            default:
                String l = label();
                return Words.f("pure_nag_confirm_title", l.substring(0, 1).toLowerCase(Words.locale()) + l.substring(1));
        }
    }

    /** Every id, in screen order. */
    static String[] ids() {
        String[] out = new String[ALL.length];
        for (int i = 0; i < ALL.length; i++) out[i] = ALL[i].id;
        return out;
    }

    /** The ids of one part of the Nags page: the SAFETY SYSTEMS rows, or the ones above them. */
    static String[] rows(boolean safety) {
        List<String> out = new ArrayList<>();
        for (Nag n : ALL) if (n.safetyRow == safety) out.add(n.id);
        return out.toArray(new String[0]);
    }
}
