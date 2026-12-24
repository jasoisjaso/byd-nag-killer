package au.jaso.naglab;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The Start-up tab: what the app does once at each car start that isn't a nag. Seats, the
 * sunshade, and the apps opened at start, with the boxes each of them opens.
 *
 * Like the other pages it only reads and saves through NagService: it never talks to the car
 * itself. The pieces other pages use too (linkRow, extrasRowIn, seatName) stay in MainActivity.
 */
final class StartupScreen {
    private final MainActivity a;
    private final View root;
    private TextView seatNow, autoValue, extrasTitle, extrasValue, sunshadeValue, hotValue, comfortValue;
    private Toggle occToggle;
    private View extrasRow, sunshadeRow;
    private final TextView[][] seatSegs = new TextView[2][];
    private LinearLayout openCard;
    private String openShown;

    StartupScreen(MainActivity a) {
        this.a = a;
        root = build();
    }

    View view() {
        return root;
    }

    private View build() {
        LinearLayout pg = new LinearLayout(a);
        pg.setOrientation(LinearLayout.VERTICAL);
        pg.addView(a.ownerEyebrow(Words.t("start_eyebrow")));
        TextView h = a.text(Words.t("start_headline"), 36, MainActivity.TEXT, false);
        h.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        h.setIncludeFontPadding(false);
        h.setPadding(0, a.dp(4), 0, a.dp(18));
        pg.addView(h);

        LinearLayout seats = a.card();
        seats.setPadding(a.dp(23), a.dp(20), a.dp(23), a.dp(12));
        // #86: the comfort buttons on the home screen live with the seats (owner, 25 Dec), at the end
        // of the Seats heading: the card has no room for another row without scrolling
        LinearLayout seatHead = new LinearLayout(a);
        seatHead.setGravity(Gravity.CENTER_VERTICAL);
        seatHead.addView(a.text(Words.t("start_seats"), 23, MainActivity.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout comfortLink = new LinearLayout(a);
        comfortLink.setGravity(Gravity.CENTER_VERTICAL);
        comfortLink.setMinimumHeight(a.dp(48));
        comfortLink.setPadding(a.dp(14), 0, 0, 0);
        comfortLink.addView(a.text(Words.t("comfort_card"), 18, MainActivity.TEXT, false));
        comfortValue = a.text("", 18, MainActivity.SUB, false);
        comfortValue.setPadding(a.dp(10), 0, a.dp(6), 0);
        comfortLink.addView(comfortValue);
        comfortLink.addView(a.text("\u203A", 26, MainActivity.SUB, false));
        comfortLink.setClickable(true);
        comfortLink.setOnClickListener(v -> comfortDialog());
        seatHead.addView(comfortLink, new LinearLayout.LayoutParams(-2, -2));
        seats.addView(seatHead, new LinearLayout.LayoutParams(-1, -2));
        seatNow = a.text("", 15, MainActivity.SUB, false);
        seatNow.setPadding(0, a.dp(4), 0, 0);
        seatNow.setMinLines(2);   // the Auto line runs to two: the rows under it don't jump
        seats.addView(seatNow);
        for (int w = 0; w < 2; w++) {
            final boolean driver = w == 0;
            TextView who = a.eyebrow(driver ? Words.t("start_driver") : (Drivers.two(a) ? Words.t("start_passenger_all") : Words.t("start_passenger")));
            who.setPadding(0, a.dp(12), 0, a.dp(6));
            if (driver) {
                seats.addView(who);
            } else {
                // Issue #17: passenger (and rear) seats only when someone's sitting there. On the
                // Passenger heading line so the card doesn't grow (it fills the screen already).
                LinearLayout head = new LinearLayout(a);
                head.setGravity(Gravity.BOTTOM);
                head.addView(who, new LinearLayout.LayoutParams(0, -2, 1f));
                TextView occWord = a.text(Words.t("start_occ_only"), 15, MainActivity.SUB, false);
                occWord.setPadding(0, 0, a.dp(10), a.dp(6));
                head.addView(occWord, new LinearLayout.LayoutParams(-2, -2));
                occToggle = new Toggle(a);
                occToggle.setLabel(Words.t("start_occ_only_spoken"));
                occToggle.setOn(NagService.seatOccupancyOnly(a), false);
                occToggle.setOnChange(on -> {
                    NagService.setSeatOccupancyOnly(a, on);
                    a.render();
                });
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(a.dp(56), a.dp(30));
                tp.bottomMargin = a.dp(4);
                head.addView(occToggle, tp);
                head.setClickable(true);
                head.setOnClickListener(v -> occToggle.flip());
                seats.addView(head, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout row = new LinearLayout(a);
            final TextView[] opts = new TextView[Seats.WORDS.length];
            for (int i = 0; i < opts.length; i++) {
                final int pick = i;
                TextView o = a.text(Seats.word(i), 15, MainActivity.TEXT, true);
                o.setGravity(Gravity.CENTER);
                o.setSingleLine(true);
                o.setClickable(true);
                opts[i] = o;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(48), 1f);
                if (i > 0) lp.leftMargin = a.dp(5);
                row.addView(o, lp);
                o.setOnClickListener(v -> {
                    NagService.setSeatPick(a, driver, pick);
                    a.render();
                });
            }
            seatSegs[w] = opts;
            seats.addView(row);
        }
        autoValue = a.text("", 15, MainActivity.SUB, false);
        LinearLayout.LayoutParams ar = new LinearLayout.LayoutParams(-1, -2);
        ar.topMargin = a.dp(12);
        seats.addView(a.linkRow(Words.t("start_auto_temps"), autoValue, this::autoDialog), ar);
        // Rear seat heat and the heated steering wheel: only on a car that has them.
        extrasValue = a.text("", 15, MainActivity.SUB, false);
        LinearLayout er = a.linkRow("", extrasValue, this::extrasDialog);
        extrasTitle = (TextView) er.getChildAt(0);
        er.setVisibility(View.GONE);
        extrasRow = er;
        seats.addView(er);
        if (Trips.CAR.seatMemory) {
            seats.addView(a.linkRow(Words.t("start_move_seat"), a.text(Drivers.two(a)
                    ? Words.f("start_two_seats", a.seatName(1), a.seatName(2)) : Words.t("start_positions_both"), 15, MainActivity.SUB, false),
                    this::memoryDialog));
        }
        sunshadeValue = a.text("", 15, MainActivity.SUB, false);
        sunshadeRow = a.linkRow(Words.t("start_sunshade"), sunshadeValue, this::sunshadeDialog);
        seats.addView(sunshadeRow);
        hotValue = a.text("", 15, MainActivity.SUB, false);
        seats.addView(a.linkRow(Words.t("start_hot"), hotValue, this::hotDialog));


        openCard = a.card();
        openCard.setPadding(a.dp(23), a.dp(20), a.dp(23), a.dp(16));

        LinearLayout cards = new LinearLayout(a);
        if (a.portrait) {
            cards.setOrientation(LinearLayout.VERTICAL);
            cards.addView(seats, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-1, -2);
            op.topMargin = a.dp(16);
            cards.addView(openCard, op);
        } else {
            cards.addView(seats, new LinearLayout.LayoutParams(0, -1, 1.2f));
            LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(0, -1, 0.8f);
            op.leftMargin = a.dp(19);
            cards.addView(openCard, op);
        }
        pg.addView(cards, new LinearLayout.LayoutParams(-1, -2));
        return a.page(pg);
    }

    void render() {
        int heat = NagService.seatHeatBelow(a), fan = NagService.seatFanAbove(a);
        boolean anyAuto = false;
        for (int w = 0; w < 2; w++) {
            int pick = NagService.seatPick(a, w == 0);
            anyAuto |= Seats.isAuto(pick);
            for (int i = 0; i < seatSegs[w].length; i++) {
                seatSegs[w][i].setContentDescription(null);
                MainActivity.paintPick(seatSegs[w][i], i == pick);
                seatSegs[w][i].setContentDescription(Words.f(w == 0
                        ? (i == pick ? "start_driver_seat_picked_spoken" : "start_driver_seat_spoken")
                        : (i == pick ? "start_passenger_seat_picked_spoken" : "start_passenger_seat_spoken"),
                        Seats.word(i)));
            }
        }
        // What Auto does right now, in words: the temperatures alone don't say it (owner, 28 Nov:
        // Fan above 24 with 24°C outside looked broken).
        seatNow.setText(anyAuto ? Seats.autoNow(NagService.outsideTemp, heat, fan, NagService.seatAutoLevel(a))
                : NagService.seatOccupancyOnly(a) ? Words.t("start_seats_note_occ")
                : Words.t("start_seats_note"));
        autoValue.setText(Words.f("start_auto_value", heat, fan));
        if (occToggle != null) occToggle.setOn(NagService.seatOccupancyOnly(a), false);
        boolean rear = NagService.hasRearHeat(a), wheel = NagService.hasWheelHeat(a);
        String et = Seats.extrasTitle(rear, wheel);
        extrasRow.setVisibility(et == null ? View.GONE : View.VISIBLE);
        if (et != null) {
            extrasTitle.setText(et);
            extrasValue.setText(Seats.extrasSummary(rear, wheel, NagService.rearSeatPick(a, true),
                    NagService.rearSeatPick(a, false), NagService.wheelPick(a)));
        }
        if (sunshadeRow != null) {
            sunshadeRow.setVisibility(NagService.sunshadeFitted(a) ? View.VISIBLE : View.GONE);
        }
        sunshadeValue.setText(Sunshade.summary(NagService.sunshadePick(a),
                NagService.sunshadeBelow(a), NagService.sunshadePercent(a)));
        hotValue.setText(HotStart.summary(NagService.hotOn(a), NagService.hotAbove(a)));
        comfortValue.setText(NagService.comfortWanted(a) ? Words.t("on") : Words.t("off"));

        String first = NagService.openPick(a, true), second = NagService.openPick(a, false);
        String media = NagService.openMediaPick(a);
        String last = a.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(AutoOpen.KEY_LAST, null);
        String sig = NagService.startupWifiSsid(a) + "|" + first + "|" + second + "|" + media + "|" + last;
        if (!sig.equals(openShown)) {
            openShown = sig;
            fillOpenCard(first, second, last);
        }
    }

    /** Rear seat heat and the heated steering wheel (by @m1ckyb, #13): a row each for what the
     *  car has. A tap saves it and switches it now. */
    private void extrasDialog() {
        final boolean rear = NagService.hasRearHeat(a), wheel = NagService.hasWheelHeat(a);
        String title = Seats.extrasTitle(rear, wheel);
        if (title == null) return;
        Sheet sh = new Sheet(a, title);
        sh.note(!rear ? Words.t("start_seats_note")
                : NagService.seatOccupancyOnly(a)
                ? Words.t("start_extras_note_occ")
                : Words.t("start_extras_note_rear"));
        LinearLayout box = sh.body();
        if (rear) {
            for (final boolean left : new boolean[]{true, false}) {
                final int[] picks = Seats.REAR_PICKS;
                final String[] words = new String[picks.length];
                for (int i = 0; i < picks.length; i++) words[i] = Seats.word(picks[i]);
                int saved = NagService.rearSeatPick(a, left), at = 0;
                for (int i = 0; i < picks.length; i++) if (picks[i] == saved) at = i;
                a.extrasRowIn(box, left ? Words.t("start_rear_left") : Words.t("start_rear_right"),
                        left ? Words.t("start_rear_left_spoken") : Words.t("start_rear_right_spoken"),
                        words, at, i -> NagService.setRearSeatPick(a, left, picks[i]));
            }
        }
        if (wheel) {
            a.extrasRowIn(box, Words.t("start_wheel"), Words.t("start_wheel_spoken"), wheelWords(),
                    NagService.wheelPick(a), i -> NagService.setWheelPick(a, i));
        }
        TextView auto = a.text(Words.f("start_extras_auto", NagService.seatHeatBelow(a)), 15, MainActivity.SUB, false);
        auto.setPadding(0, a.dp(12), 0, 0);
        box.addView(auto);
        sh.button(Words.t("btn_done"), true, null).show();
    }

    /** Comfort buttons on the home screen (#86): on or off, and how solid the card's background is
     *  (its own setting, 50..100 %, so the icons never vanish into a light map). */
    private void comfortDialog() {
        Sheet sh = new Sheet(a, Words.t("comfort_card"));
        sh.note(Words.t("comfort_card_sub"));
        LinearLayout box = sh.body();
        final LinearLayout srow = new LinearLayout(a);
        srow.setOrientation(LinearLayout.VERTICAL);
        srow.setVisibility(NagService.comfortWanted(a) ? View.VISIBLE : View.GONE);
        a.extrasRowIn(box, Words.t("comfort_card"), Words.t("comfort_card"),
                new String[]{Words.t("off"), Words.t("on")}, NagService.comfortWanted(a) ? 1 : 0, i -> {
                    NagService.setComfort(a, i == 1);
                    srow.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
                    a.render();
                });
        final android.content.SharedPreferences pr = a.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        final TextView pct = a.text("", 19, MainActivity.TEXT, true);
        int saved = Comfort.solid(pr.getInt(Comfort.KEY_SOLID, Comfort.SOLID_DEFAULT));
        pct.setText(saved + "%");
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(a.text(Words.t("live_mini_solid"), 18, MainActivity.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(pct, new LinearLayout.LayoutParams(-2, -2));
        srow.addView(head, new LinearLayout.LayoutParams(-1, -2));
        android.widget.SeekBar bar = new android.widget.SeekBar(a);
        bar.setMax(100 - Comfort.SOLID_MIN);
        bar.setProgress(saved - Comfort.SOLID_MIN);
        bar.setContentDescription(Words.t("live_mini_solid"));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(MainActivity.TEXT));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(MainActivity.TEXT));
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar s, int progress, boolean fromUser) {
                int v = Comfort.SOLID_MIN + progress;
                pct.setText(v + "%");
                if (fromUser) pr.edit().putInt(Comfort.KEY_SOLID, v).apply();
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar s) {
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, a.dp(48));
        bp.topMargin = a.dp(4);
        srow.addView(bar, bp);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = a.dp(14);
        box.addView(srow, sp);
        sh.button(Words.t("btn_done"), true, null).show();
    }

    /** The sunshade opened at car start (issue #12): Off, Always, or When cool, with open % slider. */
    private void sunshadeDialog() {
        Sheet sh = new Sheet(a, Words.t("start_sunshade"));
        final int[] cfg = {NagService.sunshadePick(a), NagService.sunshadeBelow(a),
                NagService.sunshadePercent(a)};
        final TextView now = a.text("", 19, MainActivity.TEXT, false);
        now.setLineSpacing(a.dp(5), 1f);
        final TextView belowVal = a.text("", 19, MainActivity.TEXT, true);
        final TextView pctVal = a.text("", 19, MainActivity.TEXT, true);
        final LinearLayout trow = new LinearLayout(a);
        trow.setGravity(Gravity.CENTER_VERTICAL);
        final LinearLayout prow = new LinearLayout(a);
        prow.setOrientation(LinearLayout.VERTICAL);
        final Runnable show = () -> {
            now.setText(Sunshade.nowLine(cfg[0], NagService.outsideTemp, cfg[1], cfg[2]));
            belowVal.setText(cfg[1] + "°C");
            pctVal.setText(cfg[2] >= 100 ? Words.t("start_all_the_way") : cfg[2] + "%");
            trow.setVisibility(cfg[0] == Sunshade.COOL ? View.VISIBLE : View.GONE);
            prow.setVisibility(cfg[0] == Sunshade.OFF ? View.GONE : View.VISIBLE);
        };
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                show.run();
                a.ui.postDelayed(this, 5_000);
            }
        };
        a.ui.postDelayed(tick, 5_000);
        sh.onDismiss(() -> a.ui.removeCallbacks(tick));
        sh.view(now);
        sh.note(Words.t("start_sunshade_note"));
        LinearLayout box = sh.body();
        a.extrasRowIn(box, Words.t("start_at_start"), Words.t("start_sunshade_spoken"), sunshadeWords(), cfg[0], i -> {
            cfg[0] = i;
            NagService.setSunshadePick(a, i);
            show.run();
        });

        LinearLayout phead = new LinearLayout(a);
        phead.setGravity(Gravity.CENTER_VERTICAL);
        phead.addView(a.text(Words.t("start_open_amount"), 18, MainActivity.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        phead.addView(pctVal, new LinearLayout.LayoutParams(-2, -2));
        prow.addView(phead, new LinearLayout.LayoutParams(-1, -2));
        android.widget.SeekBar bar = new android.widget.SeekBar(a);
        int steps = (Sunshade.MAX_PERCENT - Sunshade.MIN_PERCENT) / Sunshade.STEP_PERCENT;
        bar.setMax(steps);
        bar.setProgress((cfg[2] - Sunshade.MIN_PERCENT) / Sunshade.STEP_PERCENT);
        // White, like every other control that's set: orange is kept for "needs attention".
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(MainActivity.TEXT));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(MainActivity.TEXT));
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar s, int progress, boolean fromUser) {
                cfg[2] = Sunshade.clampPercent(Sunshade.MIN_PERCENT + progress * Sunshade.STEP_PERCENT);
                show.run();
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar s) {
                NagService.setSunshadePercent(a, cfg[2]);
                a.render();
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = a.dp(8);
        prow.addView(bar, bp);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = a.dp(18);
        box.addView(prow, pp);

        trow.addView(a.text(Words.t("start_open_below"), 18, MainActivity.TEXT, false), new LinearLayout.LayoutParams(-2, -2));
        addTempStepper(trow, belowVal, Words.t("start_open_below"), () -> {
            cfg[1] = Sunshade.clampTemp(cfg[1] - 1);
            NagService.setSunshadeBelow(a, cfg[1]);
            show.run();
            a.render();
        }, () -> {
            cfg[1] = Sunshade.clampTemp(cfg[1] + 1);
            NagService.setSunshadeBelow(a, cfg[1]);
            show.run();
            a.render();
        });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = a.dp(18);
        box.addView(trow, tp);
        show.run();
        sh.button(Words.t("start_open_now"), false, () -> {
            NagService.setSunshadePercent(a, cfg[2]);
            NagService.openSunshadeNow(a);
        });
        sh.button(Words.t("btn_done"), true, a::render).show();
    }

    /** Hot day start (#41): Off / When hot, the temperature, and whether to air the windows. */
    private void hotDialog() {
        Sheet sh = new Sheet(a, Words.t("start_hot"));
        final boolean[] on = {NagService.hotOn(a), NagService.hotVent(a)};
        final int[] above = {NagService.hotAbove(a)};
        final int[] after = {NagService.hotAfter(a)};
        final TextView now = a.text("", 19, MainActivity.TEXT, false);
        now.setLineSpacing(a.dp(5), 1f);
        final TextView aboveVal = a.text("", 19, MainActivity.TEXT, true);
        final TextView afterVal = a.text("", 19, MainActivity.TEXT, true);
        final LinearLayout both = new LinearLayout(a);
        both.setGravity(Gravity.CENTER_VERTICAL);
        final LinearLayout wrow = new LinearLayout(a);
        wrow.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout drow = new LinearLayout(a);
        drow.setOrientation(LinearLayout.VERTICAL);
        final Runnable show = () -> {
            now.setText(HotStart.nowLine(on[0], NagService.outsideTemp, above[0], on[1]));
            aboveVal.setText(above[0] + "°C");
            afterVal.setText(after[0] == HotStart.AFTER_BEFORE ? Words.t("start_hot_after_before") : after[0] + "°C");
            both.setVisibility(on[0] ? View.VISIBLE : View.GONE);
            wrow.setVisibility(on[0] ? View.VISIBLE : View.GONE);
            drow.setVisibility(on[0] && on[1] ? View.VISIBLE : View.GONE);
        };
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                show.run();
                a.ui.postDelayed(this, 5_000);
            }
        };
        a.ui.postDelayed(tick, 5_000);
        sh.onDismiss(() -> a.ui.removeCallbacks(tick));
        sh.view(now);
        LinearLayout box = sh.body();
        a.extrasRowIn(box, Words.t("start_at_start"), Words.t("start_hot_spoken"),
                new String[]{Words.t("off"), Words.t("pure_hot_when_hot")}, on[0] ? 1 : 0, i -> {
                    on[0] = i == 1;
                    NagService.setHotOn(a, on[0]);
                    show.run();
                });

        // one row: "Above" on the left, "Back to" (after the Max minute) on the right
        LinearLayout trow = new LinearLayout(a);
        trow.setGravity(Gravity.CENTER_VERTICAL);
        trow.addView(a.text(Words.t("start_hot_above"), 18, MainActivity.TEXT, false), new LinearLayout.LayoutParams(-2, -2));
        addTempStepper(trow, aboveVal, Words.t("start_hot_above"), () -> {
            above[0] = HotStart.clampTemp(above[0] - 1);
            NagService.setHotAbove(a, above[0]);
            show.run();
            a.render();
        }, () -> {
            above[0] = HotStart.clampTemp(above[0] + 1);
            NagService.setHotAbove(a, above[0]);
            show.run();
            a.render();
        });
        both.addView(trow, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout arow = new LinearLayout(a);
        arow.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        arow.addView(a.text(Words.t("start_hot_after"), 18, MainActivity.TEXT, false), new LinearLayout.LayoutParams(-2, -2));
        addTempStepper(arow, afterVal, Words.t("start_hot_after"), () -> {
            after[0] = HotStart.stepAfter(after[0], -1);
            NagService.setHotAfter(a, after[0]);
            show.run();
        }, () -> {
            after[0] = HotStart.stepAfter(after[0], 1);
            NagService.setHotAfter(a, after[0]);
            show.run();
        });
        afterVal.getLayoutParams().width = a.dp(104);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(0, -2, 1f);
        ap.leftMargin = a.dp(24);
        both.addView(arow, ap);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = a.dp(14);
        box.addView(both, bp);

        // front windows: Off / 15 / 25 / 50 %
        int[] pcts = HotStart.VENT_CHOICES;
        String[] wl = new String[pcts.length + 1];
        wl[0] = Words.t("off");
        int wsel = 0, cur = NagService.hotVentPct(a);
        for (int i = 0; i < pcts.length; i++) {
            wl[i + 1] = pcts[i] + "%";
            if (on[1] && pcts[i] == cur) wsel = i + 1;
        }
        a.extrasRowIn(wrow, Words.t("start_hot_windows"), Words.t("start_hot_vent_spoken"), wl, wsel, i -> {
            on[1] = i > 0;
            NagService.setHotVent(a, on[1]);
            if (i > 0) NagService.setHotVentPct(a, pcts[i - 1]);
            show.run();
        });
        box.addView(wrow);

        // when you drive off inside the minute: shut at once (default) or keep the minute
        a.extrasRowIn(drow, Words.t("start_hot_drive"), Words.t("start_hot_drive_spoken"),
                new String[]{Words.t("start_hot_drive_close"), Words.t("start_hot_drive_keep")},
                NagService.hotVentDrive(a) ? 1 : 0, i -> NagService.setHotVentDrive(a, i == 1));
        box.addView(drow);

        long[] last = NagService.hotLast(a);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String when = last == null ? null
                : Trips.day(last[0], System.currentTimeMillis(), cal) + " " + Trips.clock(last[0], cal);
        TextView lastLine = a.text(HotStart.lastLine(when,
                last == null ? 0 : (int) last[1], last != null && last[2] == 1), 15, MainActivity.SUB, false);
        lastLine.setPadding(0, a.dp(10), 0, 0);
        box.addView(lastLine);
        show.run();
        sh.button(Words.t("btn_done"), true, a::render).show();
    }

    /** Auto: heat below one temperature, fan above another, and how strong. */
    private void autoDialog() {
        Sheet sh = new Sheet(a, Words.t("start_auto_seats"));
        final int[] cfg = {NagService.seatHeatBelow(a), NagService.seatFanAbove(a),
                NagService.seatAutoLevel(a)};
        final TextView now = a.text("", 20, MainActivity.TEXT, false);
        now.setLineSpacing(a.dp(5), 1f);
        final TextView heatVal = a.text("", 19, MainActivity.TEXT, true);
        final TextView fanVal = a.text("", 19, MainActivity.TEXT, true);
        final Runnable show = () -> {
            now.setText(Seats.autoNow(NagService.outsideTemp, cfg[0], cfg[1], cfg[2]));
            heatVal.setText(cfg[0] + "°C");
            fanVal.setText(cfg[1] + "°C");
        };
        final Runnable save = () -> {
            NagService.setSeatAutoTemps(a, cfg[0], cfg[1], cfg[2]);
            show.run();
            a.render();
        };
        // The service reads the outside temperature every poll while the app is open: keep the
        // line current while the box is up.
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                show.run();
                a.ui.postDelayed(this, 5_000);
            }
        };
        a.ui.postDelayed(tick, 5_000);
        sh.onDismiss(() -> a.ui.removeCallbacks(tick));
        sh.view(now);
        sh.note(Words.t("start_auto_note"));
        LinearLayout box = sh.body();

        // The two temperatures side by side, or one under the other with the screen upright:
        // there both don't fit in one row (in Polish the fan's + was off the side of the box).
        final boolean stacked = a.portrait;
        LinearLayout.LayoutParams label = stacked ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-2, -2);
        LinearLayout trow = new LinearLayout(a);
        trow.setGravity(Gravity.CENTER_VERTICAL);
        trow.addView(a.text(Words.t("start_heat_below"), 18, MainActivity.TEXT, false), label);
        addTempStepper(trow, heatVal, Words.t("start_heat_below"), () -> {
            cfg[0] = Seats.clampTemp(cfg[0] - 1);
            save.run();
        }, () -> {
            cfg[0] = Seats.clampTemp(cfg[0] + 1);
            if (cfg[0] > cfg[1]) cfg[1] = cfg[0];
            save.run();
        });
        LinearLayout frow = trow;
        if (stacked) {
            frow = new LinearLayout(a);
            frow.setGravity(Gravity.CENTER_VERTICAL);
        } else {
            trow.addView(new View(a), new LinearLayout.LayoutParams(a.dp(28), 1));
        }
        frow.addView(a.text(Words.t("start_fan_above"), 18, MainActivity.TEXT, false), new LinearLayout.LayoutParams(label));
        addTempStepper(frow, fanVal, Words.t("start_fan_above"), () -> {
            cfg[1] = Seats.clampTemp(cfg[1] - 1);
            if (cfg[1] < cfg[0]) cfg[0] = cfg[1];
            save.run();
        }, () -> {
            cfg[1] = Seats.clampTemp(cfg[1] + 1);
            save.run();
        });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = a.dp(18);
        box.addView(trow, tp);
        if (stacked) {
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
            fp.topMargin = a.dp(10);
            box.addView(frow, fp);
        }

        LinearLayout lrow = new LinearLayout(a);
        lrow.setGravity(Gravity.CENTER_VERTICAL);
        lrow.addView(a.text(Words.t("start_how_strong"), 18, MainActivity.TEXT, false), new LinearLayout.LayoutParams(a.dp(130), -2));
        final TextView[] lvl = new TextView[2];
        final String[] words = {Words.t("start_low"), Words.t("start_high")};
        for (int i = 0; i < 2; i++) {
            final int level = i + 1;
            TextView o = a.text(words[i], 17, MainActivity.TEXT, true);
            o.setGravity(Gravity.CENTER);
            o.setClickable(true);
            lvl[i] = o;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(110), a.dp(52));
            if (i > 0) lp.leftMargin = a.dp(8);
            lrow.addView(o, lp);
            o.setOnClickListener(v -> {
                cfg[2] = level;
                MainActivity.paintPick(lvl[0], level == 1);
                MainActivity.paintPick(lvl[1], level == 2);
                save.run();
            });
        }
        MainActivity.paintPick(lvl[0], cfg[2] == 1);
        MainActivity.paintPick(lvl[1], cfg[2] == 2);
        LinearLayout.LayoutParams lrp = new LinearLayout.LayoutParams(-1, -2);
        lrp.topMargin = a.dp(14);
        box.addView(lrow, lrp);
        show.run();
        sh.button(Words.t("btn_done"), true, a::render).show();
    }

    /** The line under the seat memory buttons after a tap: "Moving to …" when sent, "Moved to …"
     *  only once the seat's position read back has changed. */
    static String recallSaid(int result, boolean two, String whose, int n) {
        switch (result) {
            case NagService.MOVE_SENT:
                return two ? Words.f("start_moving_to", whose) : Words.f("start_moving_to_position", n);
            case NagService.MOVE_MOVED:
                return two ? Words.f("start_moved_to", whose) : Words.f("start_moved_to_position", n);
            case NagService.MOVE_STAYED:
                return Words.t("start_seat_stayed");
            case NagService.MOVE_BUSY:
                return Words.t("start_seat_busy");
            case NagService.MOVE_NOT_PARKED:
                return Words.t("start_park_first");
            default:
                return Words.t("no_answer");
        }
    }

    /** Seat memory: the positions saved with the car's own seat screen. Tap = go there,
     *  hold = save where the seat is now (it replaces a saved position, so that one asks). */
    private void memoryDialog() {
        Sheet sh = new Sheet(a, Words.t("start_move_seat"));
        // With two drivers each Position belongs to a person (driver n = Position n), so the
        // buttons and the save say whose seat it is, the way a profile car would.
        final boolean two = Drivers.two(a);
        final int cur = two ? Drivers.current(a) : 0;
        final TextView said = a.text(two
                        ? Words.t("start_memory_note_two")
                        : Words.t("start_memory_note"),
                20, MainActivity.TEXT, false);
        said.setLineSpacing(a.dp(5), 1f);
        sh.view(said);
        LinearLayout mrow = new LinearLayout(a);
        for (int slot = 1; slot <= 2; slot++) {
            final int n = slot;
            final String whose = two ? a.seatName(n) : Words.f("start_position_n", n);
            TextView b = a.btn(two ? DriverKeys.seatOf(Drivers.name(a, n)) : Words.f("start_position_n", n),
                    () -> NagService.recallSeat(n, result -> said.setText(recallSaid(result, two, whose, n))));
            b.setTextSize(19);
            b.setSingleLine(true);
            b.setContentDescription(Words.f("start_move_seat_spoken", whose));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(64), 1f);
            if (slot > 1) lp.leftMargin = a.dp(12);
            mrow.addView(b, lp);
            b.setOnLongClickListener(v -> {
                String title, words;
                if (!two) {
                    title = Words.f("start_save_as_position_q", n);
                    words = Words.f("start_save_replaces_position", n);
                } else if (n == cur) {
                    title = Words.f("start_save_as_q", whose);
                    words = Words.f("start_save_switching", Drivers.name(a, n));
                } else {
                    title = Words.f("start_save_as_q", whose);
                    words = Words.f("start_save_other", Drivers.name(a, cur), whose);
                }
                new Sheet(a, title)
                        .text(words)
                        .button(Words.t("btn_cancel"), false, null)
                        .button(Words.t("btn_save"), true, () -> NagService.saveSeat(n, result -> said.setText(
                                result == NagService.MOVE_SENT ? (two ? Words.f("start_saved_as", whose) : Words.f("start_saved_as_position", n))
                                        : result == NagService.MOVE_NOT_PARKED ? Words.t("start_park_first")
                                        : Words.t("no_answer"))))
                        .show();
                return true;
            });
        }
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.topMargin = a.dp(18);
        sh.body().addView(mrow, mp);
        sh.button(Words.t("btn_done"), true, null).show();
    }

    // ---- Open at start (issue #8 tester build)

    private String appName(String component) {
        if (component == null) return null;
        try {
            android.content.pm.PackageManager pm = a.getPackageManager();
            return pm.getActivityInfo(android.content.ComponentName.unflattenFromString(component), 0)
                    .loadLabel(pm).toString();
        } catch (Exception e) {
            return AutoOpen.pkg(component);
        }
    }

    /** Open at start, on its card: one app, or two side by side, a few seconds after the car
     *  comes on. Each tile picks its app. */
    private void fillOpenCard(final String first, final String second, String last) {
        openCard.removeAllViews();
        openCard.addView(a.text(Words.t("start_open_at_start"), 23, MainActivity.TEXT, true));
        TextView note = a.text(Words.t("start_open_note"), 15, MainActivity.SUB, false);
        note.setPadding(0, a.dp(4), 0, 0);
        openCard.addView(note);

        LinearLayout tiles = new LinearLayout(a);
        for (final boolean isFirst : new boolean[]{true, false}) {
            final String comp = isFirst ? first : second;
            LinearLayout tile = new LinearLayout(a);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8));
            tile.setBackground(a.buttonBg(MainActivity.BG, MainActivity.RAISED, MainActivity.BG, a.dp(9), 0));
            TextView side = a.eyebrow(second != null ? (isFirst ? Words.t("start_left") : Words.t("start_right")) : isFirst ? Words.t("start_opens") : Words.t("start_beside_it"));
            LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(-2, -2);
            mid.gravity = Gravity.CENTER_HORIZONTAL;
            tile.addView(side, mid);
            android.graphics.drawable.Drawable d = appIcon(comp);
            if (d != null) {
                ImageView icon = new ImageView(a);
                icon.setImageDrawable(d);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(a.dp(48), a.dp(48));
                ip.topMargin = a.dp(8);
                tile.addView(icon, ip);
            }
            String name = appName(comp);
            TextView nm = a.text(name != null ? name : isFirst ? Words.t("start_pick_an_app") : Words.t("start_none"), 16,
                    name != null ? MainActivity.TEXT : MainActivity.SUB, name != null);
            nm.setGravity(Gravity.CENTER);
            nm.setMaxLines(2);
            nm.setPadding(0, a.dp(8), 0, 0);
            tile.addView(nm, new LinearLayout.LayoutParams(-1, -2));
            boolean can = isFirst || first != null;
            tile.setEnabled(can);
            tile.setAlpha(can ? 1f : 0.45f);
            tile.setClickable(can);
            tile.setContentDescription(Words.f(isFirst ? "start_first_app_spoken" : "start_second_app_spoken",
                    name != null ? name : Words.t("start_none_spoken")));
            tile.setOnClickListener(v -> pickApp(isFirst, first, second));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, a.dp(132), 1f);
            if (!isFirst) tp.leftMargin = a.dp(10);
            tiles.addView(tile, tp);
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = a.dp(14);
        openCard.addView(tiles, tlp);

        final String media = NagService.openMediaPick(a);
        String mediaName = media != null ? appName(media) : null;
        TextView mediaVal = a.text(mediaName != null ? mediaName : Words.t("off"), 15, MainActivity.SUB, false);
        LinearLayout mediaRow = a.linkRow(Words.t("start_background_app"), mediaVal, () -> pickMediaApp(media, false, false));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
        mlp.topMargin = a.dp(10);
        openCard.addView(mediaRow, mlp);

        final String media2 = NagService.openMedia2Pick(a);
        // The second one only once there's a first (or one is already set): an always-there row
        // pushed Keep Wi-Fi on below the fold on the Start page (screen tests, 21 Dec).
        if (media != null || media2 != null) {
            String media2Name = media2 != null ? appName(media2) : null;
            TextView media2Val = a.text(media2Name != null ? media2Name : Words.t("off"), 15, MainActivity.SUB, false);
            LinearLayout media2Row = a.linkRow(Words.t("start_background_app_2"), media2Val, () -> pickMediaApp(media2, true, true));
            LinearLayout.LayoutParams m2lp = new LinearLayout.LayoutParams(-1, -2);
            m2lp.topMargin = a.dp(6);
            openCard.addView(media2Row, m2lp);
        }

        if (first != null || media != null || media2 != null) {
            LinearLayout acts = new LinearLayout(a);
            acts.addView(a.btn(Words.t("start_try_now"), () -> NagService.runOpen(a, false, words -> {
                android.widget.Toast.makeText(a.getApplicationContext(), Words.f("start_open_toast", words),
                        android.widget.Toast.LENGTH_LONG).show();
                a.render();
            })), new LinearLayout.LayoutParams(0, a.dp(50), 1f));
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, a.dp(50), 1f);
            fp.leftMargin = a.dp(10);
            acts.addView(a.btn(Words.t("start_turn_off"), () -> {
                NagService.setOpenPick(a, null, null);
                NagService.setOpenMediaPick(a, null);
                NagService.setOpenMedia2Pick(a, null);
                a.render();
            }), fp);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
            ap.topMargin = a.dp(12);
            openCard.addView(acts, ap);
            String foot = (second != null ? Words.t("start_side_by_side_debug") : "")
                    + (last != null ? (second != null ? "\n" : "") + Words.f("start_last_time", last) : "");
            if (!foot.isEmpty()) {
                TextView f = a.text(foot, 15, MainActivity.SUB, false);
                f.setPadding(0, a.dp(10), 0, 0);
                f.setLineSpacing(a.dp(3), 1f);
                openCard.addView(f);
            }
        }

        // Issue #18: keep Wi-Fi on when wireless CarPlay / Android Auto turns it off (off by default).
        View wSep = new View(a);
        wSep.setBackgroundColor(MainActivity.LINE);
        LinearLayout.LayoutParams wsp = new LinearLayout.LayoutParams(-1, Math.max(1, a.dp(1)));
        wsp.topMargin = a.dp(14);
        wsp.bottomMargin = a.dp(10);
        openCard.addView(wSep, wsp);
        LinearLayout wRow = new LinearLayout(a);
        wRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout wTxt = new LinearLayout(a);
        wTxt.setOrientation(LinearLayout.VERTICAL);
        wTxt.addView(a.text(Words.t("start_keep_wifi"), 17, MainActivity.TEXT, true));
        wTxt.addView(a.text(Words.t("start_keep_wifi_sub"), 15, MainActivity.SUB, false));
        LinearLayout.LayoutParams wtp = new LinearLayout.LayoutParams(0, -2, 1f);
        wtp.rightMargin = a.dp(10);
        wRow.addView(wTxt, wtp);
        Toggle wTog = new Toggle(a);
        wTog.setLabel(Words.t("start_keep_wifi_spoken"));
        wTog.setOn(NagService.keepWifiOn(a), false);
        wTog.setOnChange(on -> NagService.setKeepWifiOn(a, on));
        wRow.addView(wTog, new LinearLayout.LayoutParams(a.dp(MainActivity.SWITCH_W), a.dp(MainActivity.SWITCH_H)));
        wRow.setClickable(true);
        wRow.setOnClickListener(v -> wTog.flip());
        openCard.addView(wRow, new LinearLayout.LayoutParams(-1, -2));
        String preferred = NagService.startupWifiSsid(a);
        openCard.addView(a.linkRow(Words.t("start_wifi_saved"),
                a.text(preferred.isEmpty() ? Words.t("start_wifi_saved_off") : preferred, 15, MainActivity.SUB, false),
                this::pickStartupWifi));
    }

    /**
     * Saved-network picker (#74, idea and code by Mitch, @MBj1703). Android 11 only lists saved
     * networks to an app with location access, so that is granted here, through the car's
     * debugging like the helper's other grants, when the owner opens this list. Never at setup:
     * most owners never use this.
     */
    /** UI thread: a grant is under way (a second tap while it runs does nothing). */
    private boolean wifiGranting;

    private void pickStartupWifi() {
        if (SavedWifi.allowed(a)) {
            showStartupWifi(true);
            return;
        }
        if (wifiGranting) return;
        wifiGranting = true;
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            AdbLocal adb = null;
            try {
                // offerKey=false: no "Allow USB debugging?"; without the helper's key this fails
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7",
                        3000, false, 10_000, null);
                adb.shell(HelperScript.savedWifiGrants(app.getPackageName()));
            } catch (Throwable t) {
                android.util.Log.w(NagService.TAG, "saved Wi-Fi: grant failed: " + t.getMessage());
            } finally {
                if (adb != null) adb.close();
            }
            final boolean ok = SavedWifi.allowed(app);
            a.runOnUiThread(() -> {
                wifiGranting = false;
                if (!a.isFinishing() && !a.isDestroyed()) showStartupWifi(ok);
            });
        }, "naglab-wifi-grant").start();
    }

    private void showStartupWifi(boolean allowed) {
        Sheet sh = new Sheet(a, Words.t("start_wifi_saved")).text(Words.t("start_wifi_saved_note"));
        List<String> names;
        try { names = allowed ? new SavedWifi(a).names() : java.util.Collections.<String>emptyList(); }
        catch (SecurityException e) { names = java.util.Collections.emptyList(); allowed = false; }
        if (!allowed) sh.note(Words.t("start_wifi_saved_denied"));
        else if (names.isEmpty()) sh.note(Words.t("start_wifi_saved_empty"));
        for (String name : names) {
            TextView value = a.text(name.equals(NagService.startupWifiSsid(a)) ? "✓" : "", 17, MainActivity.TEXT, true);
            sh.body().addView(a.linkRow(name, value, () -> {
                sh.dismiss();
                NagService.setStartupWifiSsid(a, name);
                a.render();
            }));
        }
        sh.button(Words.t("start_wifi_saved_off"), false, () -> {
            NagService.setStartupWifiSsid(a, "");
            a.render();
        }).button(Words.t("btn_cancel"), false, null).show();
    }

    private android.graphics.drawable.Drawable appIcon(String component) {
        if (component == null) return null;
        try {
            return a.getPackageManager().getActivityIcon(android.content.ComponentName.unflattenFromString(component));
        } catch (Exception e) {
            return null;
        }
    }

    /** The app says it can't be resized: Android won't put it side by side. */
    private static boolean noSplit(android.content.pm.ActivityInfo ai) {
        try {
            // BYD's own rule for its split screen app list (BydCarSystemUI DividerUtils
            // getSplitAppInfo): resize mode 0, 5 or 6 can't, nor can the 360 camera
            if ("com.byd.avm".equals(ai.packageName)) return true;
            int m = android.content.pm.ActivityInfo.class.getField("resizeMode").getInt(ai);
            return m == 0 || m == 5 || m == 6;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Phone projection: never something to open at start (it steps back for these anyway). */
    private static boolean projection(String pkg) {
        String p = pkg.toLowerCase(java.util.Locale.US);
        return p.contains("carplay") || p.contains("gearhead") || p.contains("androidauto") || p.contains("carlife");
    }

    /** True if the app is a music / audio / radio player (MediaBrowserService, CATEGORY_AUDIO,
     *  MEDIA_BUTTON receiver, or known media package/label). */
    private boolean isMusicPlayer(android.content.pm.PackageManager pm,
                                  android.content.pm.ResolveInfo r, String label, boolean hasBrowser) {
        if (hasBrowser) return true;
        android.content.pm.ApplicationInfo ai = r.activityInfo.applicationInfo;
        if (ai != null && ai.category == android.content.pm.ApplicationInfo.CATEGORY_AUDIO) return true;
        String pkg = r.activityInfo.packageName;
        Intent mb = new Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg);
        if (!pm.queryBroadcastReceivers(mb, 0).isEmpty()) return true;
        String low = (pkg + " " + label).toLowerCase(java.util.Locale.US);
        return low.contains("music") || low.contains("spotify") || low.contains("radio")
                || low.contains("podcast") || low.contains("audible") || low.contains("soundcloud")
                || low.contains("deezer") || low.contains("tidal") || low.contains("pandora")
                || low.contains("iheart") || low.contains("tunein") || low.contains("plex")
                || low.contains("jellyfin") || low.contains("symfonium") || low.contains("musicolet")
                || low.contains("vlc") || low.contains("poweramp") || low.contains("neutron")
                || low.contains("aimp") || low.contains("foobar") || low.contains("audiobook")
                || low.contains("dab") || low.contains("mp3") || low.contains("media");
    }

    /** Independent background app picker (issue #22 / #77): resumes music silently via
     *  MediaBrowserService when supported (Spotify, YTM, etc.), or opens briefly and returns to Home. */
    private void pickMediaApp(final String current, final boolean showAll, final boolean secondSlot) {
        android.content.pm.PackageManager pm = a.getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<Object[]> apps = new ArrayList<>();   // {label, component, icon, silentSupported}
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(q, 0)) {
            String pkg = r.activityInfo.packageName;
            String comp = pkg + "/" + r.activityInfo.name;
            if (pkg.equals(a.getPackageName()) || projection(pkg) || !AutoOpen.validComponent(comp)) continue;
            String label = r.loadLabel(pm).toString();
            if (projection(label.replace(" ", ""))) continue;
            boolean silent = MediaWake.findBrowserService(a, pkg) != null;
            if (!showAll && !comp.equals(current) && !isMusicPlayer(pm, r, label, silent)) continue;
            apps.add(new Object[]{label, comp, r.loadIcon(pm), silent});
        }
        Collections.sort(apps, (x, y) -> {
            int sx = (Boolean) x[3] ? 0 : 1, sy = (Boolean) y[3] ? 0 : 1;
            return sx != sy ? sx - sy : ((String) x[0]).compareToIgnoreCase((String) y[0]);
        });
        apps.add(0, new Object[]{Words.t("off"), null, null, false});
        final Sheet sh = new Sheet(a, showAll ? Words.t("start_bg_all_title") : Words.t("start_bg_music_title"))
                .note(Words.t("start_bg_note"));
        final int cols = 5;
        LinearLayout gridRow = null;
        for (int i = 0; i < apps.size(); i++) {
            final Object[] app = apps.get(i);
            final String comp = (String) app[1];
            if (i % cols == 0) {
                gridRow = new LinearLayout(a);
                LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
                gp.topMargin = a.dp(i == 0 ? 4 : 10);
                sh.body().addView(gridRow, gp);
            }
            LinearLayout tile = new LinearLayout(a);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);
            tile.setPadding(a.dp(6), a.dp(12), a.dp(6), a.dp(10));
            boolean on = comp == null ? current == null : comp.equals(current);
            tile.setBackground(a.buttonBg(on ? MainActivity.TEXT : MainActivity.RAISED, MainActivity.LINE, MainActivity.RAISED, a.dp(12), 0));
            tile.setClickable(true);
            tile.setContentDescription((String) app[0]);
            android.widget.ImageView icon = new android.widget.ImageView(a);
            if (app[2] != null) icon.setImageDrawable((android.graphics.drawable.Drawable) app[2]);
            tile.addView(icon, new LinearLayout.LayoutParams(a.dp(52), a.dp(52)));
            TextView label = a.text((String) app[0], 16, on ? MainActivity.BG : MainActivity.TEXT, on);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = a.dp(8);
            tile.addView(label, lp);
            if ((Boolean) app[3]) {
                TextView ns = a.text(Words.t("start_silent_play"), 13, on ? MainActivity.BG : MainActivity.SUB, false);
                ns.setGravity(Gravity.CENTER);
                tile.addView(ns, new LinearLayout.LayoutParams(-1, -2));
            }
            tile.setOnClickListener(v -> {
                sh.dismiss();
                if (secondSlot) NagService.setOpenMedia2Pick(a, comp);
                else NagService.setOpenMediaPick(a, comp);
                a.render();
            });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, a.dp(146), 1f);
            if (i % cols > 0) tp.leftMargin = a.dp(10);
            gridRow.addView(tile, tp);
        }
        for (int i = apps.size() % cols; i > 0 && i < cols; i++) {
            View pad = new View(a);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, a.dp(146), 1f);
            tp.leftMargin = a.dp(10);
            gridRow.addView(pad, tp);
        }
        sh.button(showAll ? Words.t("start_music_only") : Words.t("start_show_all"), false, () -> pickMediaApp(current, !showAll, secondSlot));
        sh.button(Words.t("btn_cancel"), false, null).show();
    }

    /** The car's apps with a launcher icon, as a grid of icons with their names. */
    private void pickApp(final boolean isFirst, final String first, final String second) {
        android.content.pm.PackageManager pm = a.getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<Object[]> apps = new ArrayList<>();   // {label, component, icon}
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(q, 0)) {
            String pkg = r.activityInfo.packageName;
            String comp = pkg + "/" + r.activityInfo.name;
            if (pkg.equals(a.getPackageName()) || projection(pkg) || !AutoOpen.validComponent(comp)) continue;
            String label = r.loadLabel(pm).toString();
            if (projection(label.replace(" ", ""))) continue;
            if (!isFirst && comp.equals(first)) continue;
            apps.add(new Object[]{label, comp, r.loadIcon(pm), noSplit(r.activityInfo)});
        }
        Collections.sort(apps, (x, y) -> ((String) x[0]).compareToIgnoreCase((String) y[0]));
        apps.add(0, new Object[]{Words.t("start_none"), null, null, false});
        final Sheet sh = new Sheet(a, isFirst ? Words.t("start_pick_first") : Words.t("start_pick_second"));
        final int cols = 5;
        LinearLayout gridRow = null;
        for (int i = 0; i < apps.size(); i++) {
            final Object[] app = apps.get(i);
            final String comp = (String) app[1];
            if (i % cols == 0) {
                gridRow = new LinearLayout(a);
                LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
                gp.topMargin = a.dp(i == 0 ? 4 : 10);
                sh.body().addView(gridRow, gp);
            }
            LinearLayout tile = new LinearLayout(a);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);
            tile.setPadding(a.dp(6), a.dp(12), a.dp(6), a.dp(10));
            boolean on = comp == null ? (isFirst ? first == null : second == null)
                    : comp.equals(isFirst ? first : second);
            tile.setBackground(a.buttonBg(on ? MainActivity.TEXT : MainActivity.RAISED, MainActivity.LINE, MainActivity.RAISED, a.dp(12), 0));
            tile.setClickable(true);
            tile.setContentDescription((String) app[0]);
            android.widget.ImageView icon = new android.widget.ImageView(a);
            if (app[2] != null) icon.setImageDrawable((android.graphics.drawable.Drawable) app[2]);
            tile.addView(icon, new LinearLayout.LayoutParams(a.dp(52), a.dp(52)));
            TextView label = a.text((String) app[0], 16, on ? MainActivity.BG : MainActivity.TEXT, on);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = a.dp(8);
            tile.addView(label, lp);
            if ((Boolean) app[3]) {
                TextView ns = a.text(Words.t("start_full_screen_only"), 13, on ? MainActivity.BG : MainActivity.SUB, false);
                ns.setGravity(Gravity.CENTER);
                tile.addView(ns, new LinearLayout.LayoutParams(-1, -2));
            }
            tile.setOnClickListener(v -> {
                sh.dismiss();
                if (isFirst) NagService.setOpenPick(a, comp, comp != null && comp.equals(second) ? null : second);
                else NagService.setOpenPick(a, first, comp);
                a.render();
            });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, a.dp(146), 1f);
            if (i % cols > 0) tp.leftMargin = a.dp(10);
            gridRow.addView(tile, tp);
        }
        // keep the last row's tiles the same width as the rest
        for (int i = apps.size() % cols; i > 0 && i < cols; i++) {
            View pad = new View(a);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, a.dp(146), 1f);
            tp.leftMargin = a.dp(10);
            gridRow.addView(pad, tp);
        }
        sh.button(Words.t("btn_cancel"), false, null).show();
    }

    private static String[] wheelWords() {
        String[] w = new String[Seats.WHEEL_WORDS.length];
        for (int i = 0; i < w.length; i++) w[i] = Seats.wheelWord(i);
        return w;
    }

    private static String[] sunshadeWords() {
        String[] w = new String[Sunshade.WORDS.length];
        for (int i = 0; i < w.length; i++) w[i] = Sunshade.word(i);
        return w;
    }

    private void addTempStepper(LinearLayout row, TextView val, String label, Runnable onMinus, Runnable onPlus) {
        TextView minus = a.text("−", 22, MainActivity.TEXT, true);
        minus.setGravity(Gravity.CENTER);
        minus.setClickable(true);
        minus.setBackground(a.buttonBg(MainActivity.RAISED, MainActivity.LINE, MainActivity.RAISED, a.dp(8), 0));
        minus.setContentDescription(Words.f("start_decrease_spoken", label));
        minus.setOnClickListener(v -> onMinus.run());
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(a.dp(52), a.dp(48));
        mp.leftMargin = a.dp(10);
        row.addView(minus, mp);

        val.setGravity(Gravity.CENTER);
        row.addView(val, new LinearLayout.LayoutParams(a.dp(64), -2));

        TextView plus = a.text("+", 22, MainActivity.TEXT, true);
        plus.setGravity(Gravity.CENTER);
        plus.setClickable(true);
        plus.setBackground(a.buttonBg(MainActivity.RAISED, MainActivity.LINE, MainActivity.RAISED, a.dp(8), 0));
        plus.setContentDescription(Words.f("start_increase_spoken", label));
        plus.setOnClickListener(v -> onPlus.run());
        row.addView(plus, new LinearLayout.LayoutParams(a.dp(52), a.dp(48)));
    }
}
