package au.jaso.naglab;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Collections;
import java.util.List;

/**
 * Extension point for BYD Pulse-exclusive menu pages and features.
 * Lives cleanly outside Nag Killer's core screens so upstream updates merge without conflicts.
 */
final class PulseExtensions {
    static final int TAB_PULSE = 5;

    interface Tab {
        int id();
        String label();
        int glyph();
        View view();
        default boolean isLive() { return false; }
        default void onEnter() {}
        default void onRender() {}
    }

    private PulseExtensions() {
    }

    static List<Tab> extraTabs(final MainActivity a) {
        return Collections.<Tab>singletonList(new PulseTab(a));
    }

    private static final class PulseTab implements Tab {
        private final MainActivity a;
        private final View root;
        private final ScrollView scroller;
        private final TextView[] subTabBtns = new TextView[3];
        private final LinearLayout[] subTabPanes = new LinearLayout[3];
        private int activeSubTab = 0;
        private final TextView[] regenSegs = new TextView[DriverKeys.REGEN_WORDS.length];
        private final TextView[] dmSegs = new TextView[DriverKeys.DRIVE_WORDS.length];
        private final TextView flVal, frVal, rlVal, rrVal;
        private final TextView modeVal, regenVal, shadeVal, v12Val, tempVal;
        private final TextView realRangeVal, cityRangeVal, hwyRangeVal;
        private final TextView adbStdVal, adbWireVal, adbPermVal, adbDiag, backupStatus;
        private final TextView keyBindVal, keyActionVal, keyStatusVal;
        private final Toggle adbToggle, homeKeepToggle, keepWifiToggle, keyToggle;
        private List<Trips.Trip> cachedTrips;
        private int cachedTripsVer = -1;

        PulseTab(final MainActivity a) {
            this.a = a;
            LinearLayout pg = new LinearLayout(a);
            pg.setOrientation(LinearLayout.VERTICAL);

            pg.addView(a.eyebrow("BYD PULSE"));
            TextView h = a.text("Pulse Hub", 32, MainActivity.TEXT, false);
            h.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            h.setIncludeFontPadding(false);
            h.setPadding(0, a.dp(4), 0, a.dp(14));
            pg.addView(h);

            // Sub-tab bar: Controls | Telemetry | System
            LinearLayout subBar = new LinearLayout(a);
            String[] subLabels = {"Controls", "Telemetry", "System"};
            for (int i = 0; i < subLabels.length; i++) {
                final int idx = i;
                TextView tb = a.text(subLabels[i], 15, MainActivity.TEXT, true);
                tb.setGravity(Gravity.CENTER);
                tb.setSingleLine(true);
                tb.setClickable(true);
                subTabBtns[i] = tb;
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
                if (i > 0) tlp.leftMargin = a.dp(8);
                subBar.addView(tb, tlp);
                tb.setOnClickListener(v -> selectSubTab(idx));
            }
            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(-1, -2);
            sblp.bottomMargin = a.dp(16);
            pg.addView(subBar, sblp);

            // ---- Card 1: Comfort Scenes + Regen at Start ----
            LinearLayout scenes = a.card();
            scenes.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            scenes.addView(a.text("Comfort Scenes", 21, MainActivity.TEXT, true));
            TextView scSub = a.text("One-tap cabin presets via native DiLink 5 controls.", 14, MainActivity.SUB, false);
            scSub.setPadding(0, a.dp(3), 0, a.dp(12));
            scenes.addView(scSub);

            LinearLayout scRow = new LinearLayout(a);
            addActionBtn(scRow, "Winter Warmup", BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, () -> {
                NagService.pulseScene(a, "winter");
                toast("Winter Warmup: Seat heat + Wheel heat + Sunshade open");
            }, false);
            addActionBtn(scRow, "Summer Cool", BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, () -> {
                NagService.pulseScene(a, "summer");
                toast("Summer Cool: Seat fan + Sunshade close + Vent windows");
            }, true);
            addActionBtn(scRow, "All Comfort Off", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.pulseScene(a, "comfort_off");
                toast("All seat & wheel heating/venting switched off");
            }, true);
            scenes.addView(scRow, new LinearLayout.LayoutParams(-1, -2));

            TextView regLbl = a.eyebrow("REGENERATIVE BRAKING AT START");
            regLbl.setPadding(0, a.dp(18), 0, a.dp(8));
            scenes.addView(regLbl);
            LinearLayout regRow = new LinearLayout(a);
            for (int i = 0; i < DriverKeys.REGEN_WORDS.length; i++) {
                final int pick = i;
                TextView o = a.text(DriverKeys.REGEN_WORDS[i], 15, MainActivity.TEXT, true);
                o.setGravity(Gravity.CENTER);
                o.setSingleLine(true);
                o.setClickable(true);
                regenSegs[i] = o;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
                if (i > 0) lp.leftMargin = a.dp(6);
                regRow.addView(o, lp);
                o.setOnClickListener(v -> {
                    NagService.setPulseRegenPick(a, pick);
                    onRender();
                });
            }
            scenes.addView(regRow, new LinearLayout.LayoutParams(-1, -2));

            TextView dmLbl = a.eyebrow("DRIVE MODE AT START (PER DRIVER)");
            dmLbl.setPadding(0, a.dp(16), 0, a.dp(8));
            scenes.addView(dmLbl);
            LinearLayout dmRow = new LinearLayout(a);
            for (int i = 0; i < DriverKeys.DRIVE_WORDS.length; i++) {
                final int pick = i;
                TextView o = a.text(DriverKeys.DRIVE_WORDS[i], 14, MainActivity.TEXT, true);
                o.setGravity(Gravity.CENTER);
                o.setSingleLine(true);
                o.setClickable(true);
                dmSegs[i] = o;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
                if (i > 0) lp.leftMargin = a.dp(6);
                dmRow.addView(o, lp);
                o.setOnClickListener(v -> {
                    NagService.setPulseDriveModePick(a, pick);
                    onRender();
                });
            }
            scenes.addView(dmRow, new LinearLayout.LayoutParams(-1, -2));

            // ---- Card 2: Quick Body Controls ----
            LinearLayout body = a.card();
            body.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            body.addView(a.text("Quick Body Controls", 21, MainActivity.TEXT, true));

            TextView shLbl = a.eyebrow("SUNSHADE");
            shLbl.setPadding(0, a.dp(12), 0, a.dp(6));
            body.addView(shLbl);
            LinearLayout shRow = new LinearLayout(a);
            addActionBtn(shRow, "Open", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.pulseShade(a, PulseFeatures.SHADE_OPEN);
                toast("Opening sunshade");
            }, false);
            addActionBtn(shRow, "50%", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.pulseShade(a, PulseFeatures.SHADE_HALF);
                toast("Setting sunshade to 50%");
            }, true);
            addActionBtn(shRow, "Close", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.pulseShade(a, PulseFeatures.SHADE_CLOSE);
                toast("Closing sunshade");
            }, true);
            addActionBtn(shRow, "Stop", BrandConfig.ACCENT_DEEP, BrandConfig.WARN, () -> {
                NagService.pulseShade(a, PulseFeatures.SHADE_STOP);
                toast("Stopped sunshade");
            }, true);
            body.addView(shRow, new LinearLayout.LayoutParams(-1, -2));

            TextView winLbl = a.eyebrow("WINDOWS");
            winLbl.setPadding(0, a.dp(14), 0, a.dp(6));
            body.addView(winLbl);
            LinearLayout winRow = new LinearLayout(a);
            addActionBtn(winRow, "Vent (10%)", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.pulseWindows(a, 10);
                toast("Venting all 4 windows");
            }, false);
            addActionBtn(winRow, "Close All", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.pulseWindows(a, 0);
                toast("Closing all 4 windows");
            }, true);
            body.addView(winRow, new LinearLayout.LayoutParams(-1, -2));

            TextView tgLbl = a.eyebrow("TAILGATE");
            tgLbl.setPadding(0, a.dp(14), 0, a.dp(6));
            body.addView(tgLbl);
            LinearLayout tgRow = new LinearLayout(a);
            addActionBtn(tgRow, "Open", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.pulseTailgate(a, PulseFeatures.TAILGATE_OPEN);
                toast("Opening tailgate");
            }, false);
            addActionBtn(tgRow, "Stop", BrandConfig.ACCENT_DEEP, BrandConfig.WARN, () -> {
                NagService.pulseTailgate(a, PulseFeatures.TAILGATE_STOP);
                toast("Stopped tailgate");
            }, true);
            addActionBtn(tgRow, "Close", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.pulseTailgate(a, PulseFeatures.TAILGATE_CLOSE);
                toast("Closing tailgate");
            }, true);
            body.addView(tgRow, new LinearLayout.LayoutParams(-1, -2));

            // ---- Card 3: Live Vehicle Telemetry ----
            LinearLayout tele = a.card();
            tele.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            tele.addView(a.text("Live Vehicle Telemetry", 21, MainActivity.TEXT, true));
            TextView tpLbl = a.eyebrow("TYRE PRESSURES");
            tpLbl.setPadding(0, a.dp(12), 0, a.dp(6));
            tele.addView(tpLbl);

            flVal = a.text("—", 17, MainActivity.TEXT, true);
            frVal = a.text("—", 17, MainActivity.TEXT, true);
            rlVal = a.text("—", 17, MainActivity.TEXT, true);
            rrVal = a.text("—", 17, MainActivity.TEXT, true);

            LinearLayout tpTop = new LinearLayout(a);
            tpTop.addView(metricTile("FRONT LEFT", flVal), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(0, -2, 1f);
            trp.leftMargin = a.dp(8);
            tpTop.addView(metricTile("FRONT RIGHT", frVal), trp);
            tele.addView(tpTop, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout tpBot = new LinearLayout(a);
            tpBot.addView(metricTile("REAR LEFT", rlVal), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(0, -2, 1f);
            brp.leftMargin = a.dp(8);
            tpBot.addView(metricTile("REAR RIGHT", rrVal), brp);
            LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(-1, -2);
            tbp.topMargin = a.dp(8);
            tele.addView(tpBot, tbp);

            TextView stLbl = a.eyebrow("VEHICLE STATUS");
            stLbl.setPadding(0, a.dp(14), 0, a.dp(6));
            tele.addView(stLbl);

            modeVal = a.text("—", 16, BrandConfig.ACCENT, true);
            regenVal = a.text("—", 16, BrandConfig.ACCENT, true);
            shadeVal = a.text("—", 16, MainActivity.TEXT, true);
            v12Val = a.text("—", 16, BrandConfig.GREEN, true);
            tempVal = a.text("—", 16, MainActivity.TEXT, true);

            LinearLayout sRow1 = new LinearLayout(a);
            sRow1.addView(metricTile("DRIVE MODE", modeVal), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(0, -2, 1f);
            sp2.leftMargin = a.dp(8);
            sRow1.addView(metricTile("REGEN", regenVal), sp2);
            LinearLayout.LayoutParams sp3 = new LinearLayout.LayoutParams(0, -2, 1f);
            sp3.leftMargin = a.dp(8);
            sRow1.addView(metricTile("SUNSHADE", shadeVal), sp3);
            tele.addView(sRow1, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout sRow2 = new LinearLayout(a);
            sRow2.addView(metricTile("12V BATTERY", v12Val), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams sp4 = new LinearLayout.LayoutParams(0, -2, 2f);
            sp4.leftMargin = a.dp(8);
            sRow2.addView(metricTile("OUTSIDE / CABIN SET", tempVal), sp4);
            LinearLayout.LayoutParams sr2p = new LinearLayout.LayoutParams(-1, -2);
            sr2p.topMargin = a.dp(8);
            tele.addView(sRow2, sr2p);

            TextView rrLbl = a.eyebrow("REAL-WORLD RANGE (FROM YOUR TRIPS)");
            rrLbl.setPadding(0, a.dp(14), 0, a.dp(6));
            tele.addView(rrLbl);

            realRangeVal = a.text("—", 15, BrandConfig.ACCENT, true);
            cityRangeVal = a.text("—", 15, MainActivity.TEXT, true);
            hwyRangeVal = a.text("—", 15, MainActivity.TEXT, true);

            LinearLayout rrRow = new LinearLayout(a);
            rrRow.addView(metricTile("REAL MIXED", realRangeVal), new LinearLayout.LayoutParams(0, -2, 1.2f));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1f);
            cp.leftMargin = a.dp(8);
            rrRow.addView(metricTile("CITY (<60)", cityRangeVal), cp);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, -2, 1f);
            hp.leftMargin = a.dp(8);
            rrRow.addView(metricTile("HIGHWAY (80+)", hwyRangeVal), hp);
            tele.addView(rrRow, new LinearLayout.LayoutParams(-1, -2));

            // ---- Card 4: BYD ADB Rescue (DottoreTozzi/BYD-ADB-Unlock, MIT) ----
            LinearLayout adbCard = a.card();
            adbCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            LinearLayout adbHead = new LinearLayout(a);
            adbHead.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout adbTitles = new LinearLayout(a);
            adbTitles.setOrientation(LinearLayout.VERTICAL);
            adbTitles.addView(a.text("ADB Rescue", 21, MainActivity.TEXT, true));
            adbTitles.addView(a.text("Restores standard & BYD wireless ADB after reboots (BYD-ADB-Unlock, MIT).",
                    14, MainActivity.SUB, false));
            adbHead.addView(adbTitles, new LinearLayout.LayoutParams(0, -2, 1f));
            adbToggle = new Toggle(a);
            adbToggle.setLabel("Auto-restore ADB on boot");
            adbToggle.setOn(AdbRescue.isEnabled(a), false);
            adbToggle.setOnChange(on -> AdbRescue.setEnabled(a, on));
            adbHead.addView(adbToggle, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
            adbCard.addView(adbHead, new LinearLayout.LayoutParams(-1, -2));

            adbStdVal = a.text("—", 16, MainActivity.TEXT, true);
            adbWireVal = a.text("—", 16, MainActivity.TEXT, true);
            adbPermVal = a.text("—", 16, MainActivity.TEXT, true);
            LinearLayout adbRow = new LinearLayout(a);
            adbRow.addView(metricTile("STANDARD ADB", adbStdVal), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams awp = new LinearLayout.LayoutParams(0, -2, 1f);
            awp.leftMargin = a.dp(8);
            adbRow.addView(metricTile("WIRELESS ADB", adbWireVal), awp);
            LinearLayout.LayoutParams app = new LinearLayout.LayoutParams(0, -2, 1f);
            app.leftMargin = a.dp(8);
            adbRow.addView(metricTile("PERMISSION", adbPermVal), app);
            LinearLayout.LayoutParams arp = new LinearLayout.LayoutParams(-1, -2);
            arp.topMargin = a.dp(12);
            adbCard.addView(adbRow, arp);

            adbDiag = a.text("", 13, MainActivity.SUB, false);
            adbDiag.setPadding(0, a.dp(10), 0, a.dp(10));
            adbCard.addView(adbDiag);

            LinearLayout adbBtns = new LinearLayout(a);
            addActionBtn(adbBtns, "Enable both ADB modes", BrandConfig.ACCENT, BrandConfig.BG, () -> {
                toast("Restoring ADB modes...");
                AdbRescue.grantAndEnableViaLocalAdb(a, () -> a.runOnUiThread(() -> {
                    onRender();
                    toast("ADB Rescue complete");
                }));
            }, false);
            addActionBtn(adbBtns, "Refresh", MainActivity.RAISED, MainActivity.TEXT, this::onRender, true);
            adbCard.addView(adbBtns, new LinearLayout.LayoutParams(-1, -2));

            // Keep Wi-Fi ON while CarPlay / Android Auto is connected (via local ADB)
            LinearLayout wifiRow = new LinearLayout(a);
            wifiRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
            wlp.topMargin = a.dp(14);
            LinearLayout wifiTxt = new LinearLayout(a);
            wifiTxt.setOrientation(LinearLayout.VERTICAL);
            wifiTxt.addView(a.text("Keep Wi-Fi ON with CarPlay / Android Auto", 16, MainActivity.TEXT, true));
            wifiTxt.addView(a.text("Turns Wi-Fi back on whenever it goes off while CarPlay or Android Auto is on.", 13, MainActivity.SUB, false));
            wifiRow.addView(wifiTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            keepWifiToggle = new Toggle(a);
            keepWifiToggle.setLabel("Keep Wi-Fi ON");
            keepWifiToggle.setOn(AdbRescue.isKeepWifiEnabled(a), false);
            keepWifiToggle.setOnChange(on -> {
                AdbRescue.setKeepWifiEnabled(a, on);
                if (on) {
                    NagService.send(a, NagService.ACTION_SYNC);
                    AdbRescue.ensureWifiEnabledIfNeeded(a, "toggle");
                }
                toast(on ? "Keep Wi-Fi ON enabled" : "Keep Wi-Fi ON disabled");
            });
            wifiRow.addView(keepWifiToggle, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
            adbCard.addView(wifiRow, wlp);

            // ---- Card 5: Custom Home Launcher ----
            LinearLayout lnCard = a.card();
            lnCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            LinearLayout lnHead = new LinearLayout(a);
            lnHead.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout lnTitles = new LinearLayout(a);
            lnTitles.setOrientation(LinearLayout.VERTICAL);
            lnTitles.addView(a.text("Custom Home Launcher", 21, MainActivity.TEXT, true));
            lnTitles.addView(a.text("Split-cockpit BYD home screen. Auto-restores as Default Home after DiLink reboots.",
                    14, MainActivity.SUB, false));
            lnHead.addView(lnTitles, new LinearLayout.LayoutParams(0, -2, 1f));
            homeKeepToggle = new Toggle(a);
            homeKeepToggle.setLabel("Keep as Default Home on reboot");
            homeKeepToggle.setOn(LauncherStore.isKeepDefaultHome(a), false);
            homeKeepToggle.setOnChange(on -> {
                LauncherStore.setKeepDefaultHome(a, on);
                if (on) {
                    toast("Setting BYD Pulse as Default Home (auto-restores on reboot)...");
                    LauncherStore.applyDefaultHomeViaLocalAdb(a, false, 0, () -> a.runOnUiThread(() ->
                            toast(LauncherStore.isDefaultLauncher(a) ? "Default Home set ✓" : "Open Default Launcher Settings to confirm")));
                } else {
                    toast("Auto-restore Default Home disabled");
                }
            });
            lnHead.addView(homeKeepToggle, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
            lnCard.addView(lnHead, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout lnRow = new LinearLayout(a);
            LinearLayout.LayoutParams lrp = new LinearLayout.LayoutParams(-1, -2);
            lrp.topMargin = a.dp(12);
            addActionBtn(lnRow, "Open Cockpit Home", BrandConfig.ACCENT, BrandConfig.BG, () -> {
                a.startActivity(new android.content.Intent(a, LauncherActivity.class));
            }, false);
            addActionBtn(lnRow, "Default Launcher Settings", MainActivity.RAISED, MainActivity.TEXT, () -> {
                LauncherStore.openDefaultLauncherSettings(a);
            }, true);
            lnCard.addView(lnRow, lrp);
            LinearLayout lnRow2 = new LinearLayout(a);
            LinearLayout.LayoutParams lrp2 = new LinearLayout.LayoutParams(-1, -2);
            lrp2.topMargin = a.dp(8);
            addActionBtn(lnRow2,
                    DriverShortcutInstaller.isInstalled(a)
                            ? "Reinstall \"Who's Driving?\" Dock Shortcut (Installed ✓)"
                            : "Install \"Who's Driving?\" Dock Shortcut",
                    BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT,
                    () -> DriverShortcutInstaller.install(a, () -> onRender()), false);
            lnCard.addView(lnRow2, lrp2);

            // ---- Card 5b: Steering-Wheel Key Mapping (DiLink 5) ----
            LinearLayout keyCard = a.card();
            keyCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            LinearLayout keyHead = new LinearLayout(a);
            keyHead.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout keyTitles = new LinearLayout(a);
            keyTitles.setOrientation(LinearLayout.VERTICAL);
            keyTitles.addView(a.text("Steering-Wheel Key Mapping", 21, MainActivity.TEXT, true));
            keyTitles.addView(a.text("Map a steering-wheel button (short or long press) to a BYD Pulse action.",
                    14, MainActivity.SUB, false));
            keyHead.addView(keyTitles, new LinearLayout.LayoutParams(0, -2, 1f));
            keyToggle = new Toggle(a);
            keyToggle.setLabel("Enable steering-wheel key mapping");
            keyToggle.setOn(SteeringKeys.isEnabled(a), false);
            keyToggle.setOnChange(on -> {
                SteeringKeys.setEnabled(a, on);
                onRender();
                toast(on ? "Steering-wheel key mapping enabled" : "Steering-wheel key mapping off");
            });
            keyHead.addView(keyToggle, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
            keyCard.addView(keyHead, new LinearLayout.LayoutParams(-1, -2));

            keyBindVal = a.text("Not mapped", 15, BrandConfig.ACCENT, true);
            keyActionVal = a.text("Kill Nags", 15, MainActivity.TEXT, true);
            LinearLayout keyInfoRow = new LinearLayout(a);
            keyInfoRow.addView(metricTile("MAPPED BUTTON", keyBindVal), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams kap = new LinearLayout.LayoutParams(0, -2, 1f);
            kap.leftMargin = a.dp(8);
            keyInfoRow.addView(metricTile("ACTION", keyActionVal), kap);
            LinearLayout.LayoutParams kirp = new LinearLayout.LayoutParams(-1, -2);
            kirp.topMargin = a.dp(12);
            keyCard.addView(keyInfoRow, kirp);

            keyStatusVal = a.text("", 13, MainActivity.SUB, false);
            keyStatusVal.setPadding(0, a.dp(8), 0, a.dp(10));
            keyCard.addView(keyStatusVal);

            LinearLayout keyBtns = new LinearLayout(a);
            addActionBtn(keyBtns, "Learn Button", BrandConfig.ACCENT, BrandConfig.BG, () -> {
                toast("Press any steering-wheel button within 15 s...");
                SteeringKeys.beginLearn(a, new SteeringKeys.LearnCallback() {
                    @Override
                    public void onLearned(int keyValue, int click) {
                        onRender();
                        toast("Mapped " + SteeringKeys.describeBinding(keyValue, click));
                    }

                    @Override
                    public void onTimeout() {
                        onRender();
                        toast("No steering-wheel button pressed");
                    }
                });
                onRender();
            }, false);
            addActionBtn(keyBtns, "Pick Action", MainActivity.RAISED, MainActivity.TEXT, () -> {
                new android.app.AlertDialog.Builder(a)
                        .setTitle("Steering-Wheel Action")
                        .setItems(SteeringKeys.ACTION_LABELS, (d, which) -> {
                            SteeringKeys.setAction(a, which);
                            onRender();
                            toast("Action → " + SteeringKeys.actionLabel(which));
                        })
                        .show();
            }, true);
            addActionBtn(keyBtns, "Clear", MainActivity.RAISED, BrandConfig.WARN, () -> {
                SteeringKeys.cancelLearn();
                SteeringKeys.clearBinding(a);
                onRender();
                toast("Key mapping cleared");
            }, true);
            keyCard.addView(keyBtns, new LinearLayout.LayoutParams(-1, -2));

            // ---- Card 6: Local Backup & Restore ----
            LinearLayout bkCard = a.card();
            bkCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            bkCard.addView(a.text("Local Backup & Restore", 21, MainActivity.TEXT, true));
            TextView bkSub = a.text("Exports or restores settings, driver profiles, launcher dock & trips as a single JSON file on the head unit.",
                    14, MainActivity.SUB, false);
            bkSub.setPadding(0, a.dp(3), 0, a.dp(6));
            bkCard.addView(bkSub);

            backupStatus = a.text("", 13, MainActivity.SUB, false);
            backupStatus.setPadding(0, a.dp(4), 0, a.dp(12));
            bkCard.addView(backupStatus);
            LinearLayout bkRow1 = new LinearLayout(a);
            addActionBtn(bkRow1, "Export Backup", BrandConfig.ACCENT, BrandConfig.BG, () -> {
                toast("Exporting backup...");
                new Thread(() -> {
                    PulseBackup.Summary res = PulseBackup.backup(a);
                    a.runOnUiThread(() -> {
                        refreshBackupStatus();
                        toast(res.message);
                    });
                }, "bydpulse-export").start();
            }, false);
            addActionBtn(bkRow1, "Restore Local", MainActivity.RAISED, MainActivity.TEXT, () -> {
                java.io.File src = PulseBackup.findExisting(a);
                if (src == null) {
                    toast("No local backup file found");
                    return;
                }
                new android.app.AlertDialog.Builder(a)
                        .setTitle("Restore Local Backup?")
                        .setMessage("Overwrite current settings, launcher dock, and trips from:\n\n" + src.getAbsolutePath())
                        .setPositiveButton("Restore", (d, w) -> {
                            PulseBackup.Summary res = PulseBackup.restore(a);
                            refreshBackupStatus();
                            onRender();
                            toast(res.message);
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }, true);
            bkCard.addView(bkRow1, new LinearLayout.LayoutParams(-1, -2));

            // ---- Card 7: Uninstall / Dealer Prep ----
            LinearLayout unCard = a.card();
            unCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            unCard.addView(a.text("Uninstall " + BrandConfig.APP_NAME + " (Dealer Prep)", 21, MainActivity.TEXT, true));
            TextView unSub = a.text("Saves a local backup of settings, driver profiles, dock & trips, removes the background helper, and uninstalls the app.",
                    14, MainActivity.SUB, false);
            unSub.setPadding(0, a.dp(3), 0, a.dp(12));
            unCard.addView(unSub);
            LinearLayout unRow = new LinearLayout(a);
            addActionBtn(unRow, "Backup & Uninstall " + BrandConfig.APP_NAME, 0xFF7F1D1D, 0xFFFEE2E2,
                    () -> PulseUninstaller.show(a), false);
            unCard.addView(unRow, new LinearLayout.LayoutParams(-1, -2));

            // Group cards into 3 clean sub-tab panes: Controls | Telemetry | System
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
            gap.topMargin = a.dp(16);

            LinearLayout controlsPane = new LinearLayout(a);
            controlsPane.setOrientation(LinearLayout.VERTICAL);
            controlsPane.addView(scenes, new LinearLayout.LayoutParams(-1, -2));
            controlsPane.addView(body, gap);

            LinearLayout telePane = new LinearLayout(a);
            telePane.setOrientation(LinearLayout.VERTICAL);
            telePane.addView(tele, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout sysPane = new LinearLayout(a);
            sysPane.setOrientation(LinearLayout.VERTICAL);
            sysPane.addView(lnCard, new LinearLayout.LayoutParams(-1, -2));
            sysPane.addView(keyCard, gap);
            sysPane.addView(bkCard, gap);
            sysPane.addView(adbCard, gap);
            sysPane.addView(unCard, gap);

            subTabPanes[0] = controlsPane;
            subTabPanes[1] = telePane;
            subTabPanes[2] = sysPane;
            for (LinearLayout pane : subTabPanes) {
                pg.addView(pane, new LinearLayout.LayoutParams(-1, -2));
            }

            scroller = new ScrollView(a);
            scroller.setVerticalScrollBarEnabled(false);
            scroller.setFillViewport(true);
            scroller.addView(pg, new ScrollView.LayoutParams(-1, -2));
            this.root = scroller;
            selectSubTab(0);
        }

        private void selectSubTab(int idx) {
            activeSubTab = idx;
            for (int i = 0; i < subTabBtns.length; i++) {
                MainActivity.paintPick(subTabBtns[i], i == idx);
                subTabPanes[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            }
            if (scroller != null) scroller.scrollTo(0, 0);
            if (idx == 1) NagService.pulseRefreshTelemetry(a);
            if (idx == 2) refreshBackupStatus();
            onRender();
        }

        private LinearLayout metricTile(String label, TextView value) {
            LinearLayout tile = new LinearLayout(a);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            tile.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));
            TextView lbl = a.text(label, 11, MainActivity.SUB, true);
            lbl.setLetterSpacing(0.08f);
            tile.addView(lbl);
            value.setPadding(0, a.dp(3), 0, 0);
            tile.addView(value);
            return tile;
        }

        private void addActionBtn(LinearLayout row, String label, int bg, int fg, Runnable r, boolean marginLeft) {
            TextView b = a.text(label, 15, fg, true);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setPadding(a.dp(6), 0, a.dp(6), 0);
            b.setBackground(MainActivity.round(bg, a.dp(10)));
            b.setClickable(true);
            b.setOnClickListener(v -> r.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(48), 1f);
            if (marginLeft) lp.leftMargin = a.dp(8);
            row.addView(b, lp);
        }

        private void refreshBackupStatus() {
            backupStatus.setText(PulseBackup.statusLine(a));
        }

        private void toast(String msg) {
            Toast.makeText(a, msg, Toast.LENGTH_SHORT).show();
        }

        @Override public int id() { return TAB_PULSE; }
        @Override public String label() { return "Pulse"; }
        @Override public int glyph() { return Glyph.PULSE; }
        @Override public View view() { return root; }
        @Override public boolean isLive() { return true; }

        @Override
        public void onEnter() {
            NagService.pulseRefreshTelemetry(a);
            refreshBackupStatus();
            onRender();
        }

        @Override
        public void onRender() {
            int regenPick = NagService.pulseRegenPick(a);
            for (int i = 0; i < regenSegs.length; i++) {
                MainActivity.paintPick(regenSegs[i], i == regenPick);
            }
            int dmPick = NagService.pulseDriveModePick(a);
            for (int i = 0; i < dmSegs.length; i++) {
                MainActivity.paintPick(dmSegs[i], i == dmPick);
            }
            AdbRescue.Status st = AdbRescue.inspect(a);
            adbToggle.setOn(AdbRescue.isEnabled(a), false);
            if (keepWifiToggle != null) keepWifiToggle.setOn(AdbRescue.isKeepWifiEnabled(a), false);
            homeKeepToggle.setOn(LauncherStore.isKeepDefaultHome(a), false);
            if (keyToggle != null) {
                keyToggle.setOn(SteeringKeys.isEnabled(a), false);
                keyBindVal.setText(SteeringKeys.describeBinding(SteeringKeys.boundKey(a), SteeringKeys.boundClick(a)));
                keyActionVal.setText(SteeringKeys.actionLabel(SteeringKeys.boundAction(a)));
                keyStatusVal.setText("Status: " + SteeringKeys.statusLine(a));
            }
            adbStdVal.setText(st.adbEnabled == 1 ? "ON (1)" : st.adbEnabled == 0 ? "OFF (0)" : "—");
            adbStdVal.setTextColor(st.adbEnabled == 1 ? BrandConfig.GREEN : BrandConfig.WARN);
            boolean wOk = AdbRescue.isTruthy(st.wirelessEnabled) && "1".equals(st.wirelessConnect);
            adbWireVal.setText(st.wirelessEnabled + " / " + st.wirelessConnect);
            adbWireVal.setTextColor(wOk ? BrandConfig.GREEN : MainActivity.TEXT);
            adbPermVal.setText(st.hasPermission ? "Granted" : "Needs grant");
            adbPermVal.setTextColor(st.hasPermission ? BrandConfig.GREEN : BrandConfig.WARN);
            adbDiag.setText("Last check: " + st.lastAction);

            PulseFeatures.Telemetry t = NagService.pulseTelemetry;
            if (t == null) return;
            flVal.setText(PulseFeatures.tyreText(t.fl));
            frVal.setText(PulseFeatures.tyreText(t.fr));
            rlVal.setText(PulseFeatures.tyreText(t.rl));
            rrVal.setText(PulseFeatures.tyreText(t.rr));
            modeVal.setText(PulseFeatures.driveModeLabel(t.driveMode));
            regenVal.setText(PulseFeatures.regenLabel(t.regen));
            shadeVal.setText(t.sunshadePct >= 0 ? t.sunshadePct + "%" : "—");
            String v12Txt = PulseFeatures.voltage12vLabel(t.battery12v, t.undervoltage12v);
            v12Val.setText(v12Txt);
            v12Val.setTextColor("Low".equals(v12Txt) ? BrandConfig.WARN : BrandConfig.GREEN);
            String out = Float.isNaN(t.outsideTemp) ? "—" : Math.round(t.outsideTemp) + "°C";
            String set = (t.mainTemp > 0 ? t.mainTemp + "°C" : "—")
                    + " / " + (t.deputyTemp > 0 ? t.deputyTemp + "°C" : "—");
            tempVal.setText(out + " out  ·  " + set);

            int ver = NagService.tripsVersion;
            if (cachedTrips == null || cachedTripsVer != ver) {
                NagService.ensureTripsImported(a);
                cachedTrips = Trips.load(new java.io.File(a.getFilesDir(), NagService.TRIPS_FILE));
                cachedTripsVer = ver;
            }
            PulseFeatures.RealRange rr = PulseFeatures.calcRealRange(cachedTrips, NagService.live);
            if (rr.realKm >= 0) {
                String full = rr.fullKm > 0 ? (" · 100% ≈ " + rr.fullKm + " km") : "";
                realRangeVal.setText("~" + rr.realKm + " km\n" + PulseFeatures.effText(rr.recentEff) + full);
            } else {
                realRangeVal.setText("—");
            }
            cityRangeVal.setText(rr.cityKm >= 0
                    ? ("~" + rr.cityKm + " km\n" + PulseFeatures.effText(rr.cityEff)) : "—");
            hwyRangeVal.setText(rr.hwyKm >= 0
                    ? ("~" + rr.hwyKm + " km\n" + PulseFeatures.effText(rr.hwyEff)) : "—");
        }
    }
}
