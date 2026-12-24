package au.jaso.naglab;

/** Shout me a coffee at Christmas: from 1 December to 6 January (the car's own date) the coffee
 *  line, its box and the About row ask for a Christmas coffee; the rest of the year, as before.
 *  Run from app/ (Words reads res/values/strings.xml). */
public final class TipSeasonTest {
    private static int fails;

    public static void main(String[] a) {
        // the season: 1 Dec .. 6 Jan, both ends in
        eq(TipSeason.christmas(12, 1), true);
        eq(TipSeason.christmas(12, 25), true);
        eq(TipSeason.christmas(12, 31), true);
        eq(TipSeason.christmas(1, 1), true);
        eq(TipSeason.christmas(1, 6), true);
        eq(TipSeason.christmas(1, 7), false);
        eq(TipSeason.christmas(11, 30), false);
        eq(TipSeason.christmas(6, 15), false);
        // a date the clock can't give (0, 13, a car whose clock isn't set) is just a normal day
        eq(TipSeason.christmas(0, 0), false);
        eq(TipSeason.christmas(13, 25), false);

        // which words: the Christmas one in season, the usual one out of it
        eq(TipSeason.key("tip_button", 12, 25), "tip_button_xmas");
        eq(TipSeason.key("tip_body", 12, 25), "tip_body_xmas");
        eq(TipSeason.key("tip_row_sub", 1, 2), "tip_row_sub_xmas");
        eq(TipSeason.key("tip_button", 3, 3), "tip_button");
        // words with no Christmas version are left alone
        eq(TipSeason.key("tip_card", 12, 25), "tip_card");
        eq(TipSeason.key("tip_thanks", 12, 25), "tip_thanks");

        // every Christmas word is in every language, and says Christmas-ish things in English
        String[] langs = {"", "-de", "-fr", "-es", "-pl", "-ms", "-th"};
        for (String l : langs) {
            java.util.Map<String, String> w = Words.read(new java.io.File("res/values" + l + "/strings.xml"));
            for (String k : new String[]{"tip_button_xmas", "tip_body_xmas", "tip_row_sub_xmas", "tip_menu_xmas"}) {
                String v = w.get(k);
                if (v == null || v.trim().isEmpty()) fail("values" + l + ": " + k + " missing");
            }
        }
        java.util.Map<String, String> en = Words.read(new java.io.File("res/values/strings.xml"));
        if (en.get("tip_button_xmas") == null || !en.get("tip_button_xmas").contains("Christmas")) fail("en tip_button_xmas doesn't say Christmas");

        if (fails > 0) {
            System.out.println("TipSeasonTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("TipSeasonTest: all passed");
    }

    private static void eq(Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) fail("got " + got + ", want " + want);
    }

    private static void fail(String why) {
        fails++;
        System.out.println("FAIL " + why);
    }
}
