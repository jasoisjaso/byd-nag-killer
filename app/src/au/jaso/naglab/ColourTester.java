package au.jaso.naglab;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Interactive DiLink 5 ambient lighting (IAL) colour tester.
 * Steps through driver presets and colour-wheel stops, applies each IAL code live to the car's
 * cabin LEDs, lets the driver rate Yes / Maybe / No (or nudge +/-1 / +/-5 to find the exact code),
 * and saves the results into SharedPreferences so CarReport includes them automatically.
 */
final class ColourTester {
    static final String PREF_KEY = "ambient_colour_test_v1";

    static final class Sample {
        final String name;
        final int defaultIal;
        final int previewRgb;
        final boolean preset;

        Sample(String name, int defaultIal, int previewRgb, boolean preset) {
            this.name = name;
            this.defaultIal = defaultIal;
            this.previewRgb = previewRgb;
            this.preset = preset;
        }
    }

    /** 16 driver presets (matching DriverKeys.IAL_COLOURS) + 5 extra wheel stops. */
    static final Sample[] SAMPLES = {
            new Sample("Blue",       12,  0xFF3E7BFA, true),
            new Sample("Teal",       36,  0xFF1FB5A8, true),
            new Sample("Purple",     5,   0xFF8C6CF2, true),
            new Sample("Pink",       108, 0xFFE35D9C, true),
            new Sample("Emerald",    58,  0xFF22C55E, true),
            new Sample("Cyan",       127, 0xFF06B6D4, true),
            new Sample("Red",        104, 0xFFEF4444, true),
            new Sample("Gold",       85,  0xFFEAB308, true),
            new Sample("Lavender",   1,   0xFFC084FC, true),
            new Sample("Indigo",     8,   0xFF6366F1, true),
            new Sample("Sky Blue",   22,  0xFF38BDF8, true),
            new Sample("Mint",       46,  0xFF4ADE80, true),
            new Sample("Lime",       68,  0xFFA3E635, true),
            new Sample("Orange",     99,  0xFFFB923C, true),
            new Sample("Warm White", 116, 0xFFFFEDD5, true),
            new Sample("Cool White", 122, 0xFFE0F2FE, true),
            // Extra wheel stops
            new Sample("Aqua",       30,  0xFF2DD4BF, false),
            new Sample("Yellow",     86,  0xFFFACC15, false),
            new Sample("Coral",      100, 0xFFF87171, false),
            new Sample("Crimson",    110, 0xFFE11D48, false),
            new Sample("Pure White", 118, 0xFFFFFFFF, false),
    };

    static final class Result {
        final String name;
        final int defaultIal;
        final int testedIal;
        final String verdict; // YES, MAYBE, NO

        Result(String name, int defaultIal, int testedIal, String verdict) {
            this.name = name;
            this.defaultIal = defaultIal;
            this.testedIal = testedIal;
            this.verdict = verdict;
        }
    }

    private ColourTester() {
    }

    static Map<String, Result> loadResults(Context c) {
        Map<String, Result> out = new LinkedHashMap<>();
        String raw = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .getString(PREF_KEY, "");
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] p = line.split("\\|");
            if (p.length != 4) continue;
            try {
                out.put(p[0], new Result(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]), p[3]));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    static void saveResults(Context c, Map<String, Result> results) {
        StringBuilder sb = new StringBuilder();
        for (Sample s : SAMPLES) {
            Result r = results.get(s.name);
            if (r == null) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(r.name).append('|').append(r.defaultIal)
                    .append('|').append(r.testedIal).append('|').append(r.verdict);
        }
        SharedPreferences sp = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        sp.edit().putString(PREF_KEY, sb.toString()).apply();
    }

    static void clearResults(Context c) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .edit().remove(PREF_KEY).apply();
    }

    /** Formats saved results for CarReport. Returns "" when no colours have been tested yet. */
    static String reportSection(Context c) {
        Map<String, Result> results = loadResults(c);
        if (results.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("Ambient colour test (").append(results.size()).append(" / ")
                .append(SAMPLES.length).append(" rated):\n");
        for (Sample s : SAMPLES) {
            Result r = results.get(s.name);
            if (r == null) continue;
            String tag = s.preset ? "[preset]" : "[wheel] ";
            String ialNote = r.testedIal == r.defaultIal
                    ? String.format(Locale.US, "ial=%-3d", r.testedIal)
                    : String.format(Locale.US, "ial=%-3d (def %d)", r.testedIal, r.defaultIal);
            sb.append(String.format(Locale.US, "  %s %-11s %-18s -> %s%n",
                    tag, r.name, ialNote, r.verdict));
        }
        return sb.toString();
    }

    /** Opens the interactive Ambient Colour Tester dialog. */
    static void show(final MainActivity a) {
        final Map<String, Result> results = loadResults(a);
        int startIdx = 0;
        for (int i = 0; i < SAMPLES.length; i++) {
            if (!results.containsKey(SAMPLES[i].name)) {
                startIdx = i;
                break;
            }
        }
        final int[] idx = {startIdx};
        final int[] curIal = {SAMPLES[startIdx].defaultIal};
        Result existingStart = results.get(SAMPLES[startIdx].name);
        if (existingStart != null) curIal[0] = existingStart.testedIal;

        final Sheet sh = new Sheet(a, "Ambient colour tester");

        final TextView progress = a.text("", 15, MainActivity.SUB, true);
        sh.view(progress);

        LinearLayout previewCard = new LinearLayout(a);
        previewCard.setOrientation(LinearLayout.HORIZONTAL);
        previewCard.setGravity(Gravity.CENTER_VERTICAL);
        previewCard.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(14)));
        previewCard.setPadding(a.dp(18), a.dp(16), a.dp(18), a.dp(16));

        final View swatch = new View(a);
        previewCard.addView(swatch, new LinearLayout.LayoutParams(a.dp(76), a.dp(76)));

        LinearLayout infoCol = new LinearLayout(a);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams iclp = new LinearLayout.LayoutParams(0, -2, 1f);
        iclp.leftMargin = a.dp(18);
        final TextView nameTxt = a.text("", 26, MainActivity.TEXT, true);
        final TextView ialTxt = a.text("", 17, MainActivity.ACCENT_TEXT, true);
        final TextView prevVoteTxt = a.text("", 15, MainActivity.SUB, false);
        infoCol.addView(nameTxt);
        infoCol.addView(ialTxt);
        infoCol.addView(prevVoteTxt);
        previewCard.addView(infoCol, iclp);
        sh.view(previewCard);

        TextView prompt = a.text("Does the car's cabin LED match this expected colour?", 17, MainActivity.TEXT, false);
        prompt.setPadding(0, a.dp(6), 0, a.dp(2));
        sh.view(prompt);

        LinearLayout nudgeRow = new LinearLayout(a);
        final Runnable[] renderRef = new Runnable[1];

        addPill(a, nudgeRow, "-5", MainActivity.RAISED, MainActivity.TEXT, false, () -> {
            curIal[0] = Math.max(1, curIal[0] - 5);
            renderRef[0].run();
        });
        addPill(a, nudgeRow, "-1", MainActivity.RAISED, MainActivity.TEXT, true, () -> {
            curIal[0] = Math.max(1, curIal[0] - 1);
            renderRef[0].run();
        });
        addPill(a, nudgeRow, "Send to car", MainActivity.RAISED, MainActivity.ACCENT_TEXT, true, () -> {
            Sample s = SAMPLES[idx[0]];
            NagService.applyAmbientRawIal(a, curIal[0]);
            Toast.makeText(a, "Sent IAL " + curIal[0] + " (" + s.name + ")", Toast.LENGTH_SHORT).show();
        });
        addPill(a, nudgeRow, "+1", MainActivity.RAISED, MainActivity.TEXT, true, () -> {
            curIal[0] = Math.min(127, curIal[0] + 1);
            renderRef[0].run();
        });
        addPill(a, nudgeRow, "+5", MainActivity.RAISED, MainActivity.TEXT, true, () -> {
            curIal[0] = Math.min(127, curIal[0] + 5);
            renderRef[0].run();
        });
        sh.view(nudgeRow);

        LinearLayout voteRow = new LinearLayout(a);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
        vlp.topMargin = a.dp(10);

        final java.util.function.Consumer<String> recordAndNext = verdict -> {
            Sample s = SAMPLES[idx[0]];
            results.put(s.name, new Result(s.name, s.defaultIal, curIal[0], verdict));
            saveResults(a, results);
            if (idx[0] < SAMPLES.length - 1) {
                idx[0]++;
                Result r = results.get(SAMPLES[idx[0]].name);
                curIal[0] = r != null ? r.testedIal : SAMPLES[idx[0]].defaultIal;
                renderRef[0].run();
            } else {
                renderRef[0].run();
                Toast.makeText(a, "All " + SAMPLES.length + " colours tested! Saved to Car Report.",
                        Toast.LENGTH_LONG).show();
            }
        };

        addBigPill(a, voteRow, "Yes  ✓", 0xFF166534, 0xFFDCFCE7, false, () -> recordAndNext.accept("YES"));
        addBigPill(a, voteRow, "Maybe  ~", 0xFF854D0E, 0xFFFEF9C3, true, () -> recordAndNext.accept("MAYBE"));
        addBigPill(a, voteRow, "No  ✗", 0xFF991B1B, 0xFFFEE2E2, true, () -> recordAndNext.accept("NO"));
        voteRow.setLayoutParams(vlp);
        sh.view(voteRow);

        LinearLayout navRow = new LinearLayout(a);
        addPill(a, navRow, "◀ Prev", MainActivity.RAISED, MainActivity.TEXT, false, () -> {
            idx[0] = (idx[0] - 1 + SAMPLES.length) % SAMPLES.length;
            Result r = results.get(SAMPLES[idx[0]].name);
            curIal[0] = r != null ? r.testedIal : SAMPLES[idx[0]].defaultIal;
            renderRef[0].run();
        });
        addPill(a, navRow, "Next ▶", MainActivity.RAISED, MainActivity.TEXT, true, () -> {
            idx[0] = (idx[0] + 1) % SAMPLES.length;
            Result r = results.get(SAMPLES[idx[0]].name);
            curIal[0] = r != null ? r.testedIal : SAMPLES[idx[0]].defaultIal;
            renderRef[0].run();
        });
        addPill(a, navRow, "Reset all", MainActivity.RAISED, MainActivity.WARN, true, () -> {
            results.clear();
            clearResults(a);
            idx[0] = 0;
            curIal[0] = SAMPLES[0].defaultIal;
            renderRef[0].run();
            Toast.makeText(a, "Cleared saved colour test results", Toast.LENGTH_SHORT).show();
        });
        sh.view(navRow);

        sh.note("Results are saved automatically and included in Car Report (About -> Car report) so you can report colour differences on other BYD models.");

        renderRef[0] = () -> {
            Sample s = SAMPLES[idx[0]];
            String kind = s.preset ? "Driver Preset" : "Wheel Stop";
            progress.setText(String.format(Locale.US, "%d / %d  ·  %s  ·  %d rated",
                    idx[0] + 1, SAMPLES.length, kind, results.size()));
            android.graphics.drawable.GradientDrawable sw = MainActivity.round(s.previewRgb, a.dp(12));
            sw.setStroke(a.dp(2), MainActivity.LINE);
            swatch.setBackground(sw);
            nameTxt.setText("Expected: " + s.name);
            if (curIal[0] == s.defaultIal) {
                ialTxt.setText("IAL code: " + curIal[0]);
            } else {
                ialTxt.setText("IAL code: " + curIal[0] + "  (default " + s.defaultIal + ")");
            }
            Result r = results.get(s.name);
            if (r == null) {
                prevVoteTxt.setText("Not rated yet");
                prevVoteTxt.setTextColor(MainActivity.SUB);
            } else {
                prevVoteTxt.setText("Saved: " + r.verdict + " (IAL " + r.testedIal + ")");
                int col = "YES".equals(r.verdict) ? 0xFF4ADE80
                        : "MAYBE".equals(r.verdict) ? MainActivity.WARN : 0xFFF87171;
                prevVoteTxt.setTextColor(col);
            }
            NagService.applyAmbientRawIal(a, curIal[0]);
        };

        sh.onDismiss(() -> {
            if (Drivers.ambientSync(a)) {
                NagService.applyAmbientColor(a, Drivers.colourIndex(a, Drivers.current(a)));
            }
            if (!results.isEmpty()) {
                Toast.makeText(a, "Saved " + results.size() + " colour ratings to Car Report",
                        Toast.LENGTH_SHORT).show();
            }
        });
        sh.button("Done", true, null);
        renderRef[0].run();
        sh.show();
    }

    private static void addPill(MainActivity a, LinearLayout row, String label, int bg, int fg,
                                boolean marginLeft, Runnable r) {
        TextView b = a.text(label, 15, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setBackground(MainActivity.round(bg, a.dp(10)));
        b.setClickable(true);
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
        if (marginLeft) lp.leftMargin = a.dp(8);
        row.addView(b, lp);
    }

    private static void addBigPill(MainActivity a, LinearLayout row, String label, int bg, int fg,
                                   boolean marginLeft, Runnable r) {
        TextView b = a.text(label, 18, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setBackground(MainActivity.round(bg, a.dp(12)));
        b.setClickable(true);
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(58), 1f);
        if (marginLeft) lp.leftMargin = a.dp(10);
        row.addView(b, lp);
    }
}
