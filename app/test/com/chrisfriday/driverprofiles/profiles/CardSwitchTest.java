package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;

import static com.chrisfriday.driverprofiles.profiles.CardSwitch.Card;

/** What the "Home screen card" switch shows in every state, and which screen hears of changes. Run from app/ by test/run.sh. */
public class CardSwitchTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static boolean is(CardSwitch.Shown s, boolean on, boolean tappable, String line) {
        return s.on == on && s.tappable == tappable && s.line.equals(Lang.t(line));
    }

    public static void main(String[] args) {
        TestLang.en();
        final List<Runnable> posted = new ArrayList<>();
        final Runnable drain = () -> { while (!posted.isEmpty()) posted.remove(0).run(); };

        // at rest, the switch says what the car has
        CardSwitch c = new CardSwitch(posted::add);
        check(is(c.shown(Card.NOT_INSTALLED), false, true, "homecard.off"), "no card: off, tappable");
        check(is(c.shown(Card.READY), true, true, "homecard.on"), "card there: on");
        CardSwitch.Shown taken = c.shown(Card.TAKEN);
        check(is(taken, false, false, "homecard.taken") && taken.taken, "another app of that name: off, not tappable, and says why");

        // while working it shows where it is heading, whatever the car has yet
        check(c.begin(true), "adding starts");
        check(!c.begin(false), "a second request while working is refused");
        check(is(c.shown(Card.NOT_INSTALLED), true, false, "homecard.adding"), "adding: on, not tappable, 'Adding'");
        c.say(Lang.t("helper.allow"));
        check(is(c.shown(Card.NOT_INSTALLED), true, false, "helper.allow"), "the car asking to be allowed is said");
        c.end(null);
        check(is(c.shown(Card.READY), true, true, "homecard.on"), "done: on, tappable again");
        c.begin(false);
        check(is(c.shown(Card.READY), false, false, "homecard.removing"), "removing: off while it is still there");
        c.end("It broke.");
        CardSwitch.Shown broke = c.shown(Card.READY);
        check(broke.on && broke.tappable && broke.line.equals("It broke."), "failed: back to what the car has, with the reason");

        // the screen showing Settings now hears of changes, not the one that asked
        final List<String> heard = new ArrayList<>();
        Runnable first = () -> heard.add("first"), second = () -> heard.add("second");
        c = new CardSwitch(posted::add);
        c.watch(first);
        c.begin(true);
        c.watch(second);   // the screen was rebuilt while it worked
        c.say("asking");
        c.end(null);
        check(heard.isEmpty(), "nothing is told on the worker's thread");
        drain.run();
        check(heard.equals(java.util.Arrays.asList("second", "second")), "the newest screen is told, and only it: " + heard);
        c.unwatch(first);
        heard.clear();
        c.begin(false);
        c.end(null);
        drain.run();
        check(heard.contains("second"), "an old screen going away does not silence the new one");
        c.unwatch(second);
        heard.clear();
        c.begin(true);
        c.end(null);
        drain.run();
        check(heard.isEmpty(), "nobody watching: nobody told");

        // an old problem goes once it has been seen and Settings left
        c = new CardSwitch(posted::add);
        c.begin(true);
        c.end("It broke.");
        c.leftSettings();
        check(c.shown(Card.NOT_INSTALLED).line.equals("It broke."), "a problem nobody has seen yet stays");
        check(c.shown(Card.NOT_INSTALLED).line.equals("It broke."), "...and stays while the driver is on the page");
        c.leftSettings();
        check(is(c.shown(Card.NOT_INSTALLED), false, true, "homecard.off"), "seen, then Settings left: gone");
        c.begin(true);
        c.shown(Card.NOT_INSTALLED);
        c.leftSettings();
        check(is(c.shown(Card.NOT_INSTALLED), true, false, "homecard.adding"), "leaving while it works keeps what is happening");
        c.end("Again.");
        c.leftSettings();
        check(c.shown(Card.NOT_INSTALLED).line.equals("Again."), "having seen it at work is not having seen how it ended");

        if (fails > 0) { System.out.println(fails + " FAILED"); System.exit(1); }
        System.out.println("all passed");
    }
}
