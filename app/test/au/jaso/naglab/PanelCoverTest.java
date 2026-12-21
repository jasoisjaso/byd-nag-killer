package au.jaso.naglab;

public class PanelCoverTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] a) {
        PanelCover p = new PanelCover();
        check(!p.down(0), "no word from BYD's panel: the mini window shows");
        p.panel(true, 1_000);
        check(p.down(1_500), "panel pulled down: the mini window steps aside");
        p.panel(false, 9_000);
        check(!p.down(9_001), "panel up again: back at once");

        PanelCover lost = new PanelCover();
        lost.panel(true, 0);
        check(lost.down(PanelCover.MAX_MS - 1), "still down just under the limit");
        check(!lost.down(PanelCover.MAX_MS + 1),
                "a 'closed' that never came (a SystemUI restart): back after the limit, not hidden for good");

        PanelCover twice = new PanelCover();
        twice.panel(true, 0);
        twice.panel(true, 100_000);
        check(twice.down(100_000 + PanelCover.MAX_MS - 1), "opened again: the limit counts from the latest");

        check(PanelCover.ACTION.equals("com.byd.action.panel.state.change") && PanelCover.EXPANDED.equals("expanded"),
                "BYD SystemUI's own broadcast (StatusBar.sendBroadcastPanelState)");

        popups();

        if (fails > 0) {
            System.out.println("PanelCoverTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("PanelCoverTest: all passed");
    }

    /** BYD's Wi-Fi pop-up (#53, pama84 21 Dec, BX2PRR photo). Owner's car 22 Dec 05:34, broadcast
     *  history next to a window recording (.scratch/issue-53/panel): pull the panel down, tap Wi-Fi,
     *  the pop-up's "show" lands half a second BEFORE the panel's "closed", and the pop-up stays up
     *  with no app coming to the front. Times below are those seconds, in ms. */
    static void popups() {
        String wifi = "com.byd.carsettings.wifi.dialog.state.change";
        check(PanelCover.POPUPS.length == 4 && PanelCover.SHOW.equals("show"),
                "four BYD pop-ups, one 'show' extra (BYD's OldApiReceiver)");
        check(PanelCover.popup(wifi) && PanelCover.popup("com.byd.carsettings.bt.dialog.state.change")
                        && PanelCover.popup("com.byd.carsettings.hotspot.dialog.state.change")
                        && PanelCover.popup("com.byd.carsettings.connect_device.dialog.state.change"),
                "Wi-Fi, Bluetooth, hotspot and connected-device pop-ups are all pop-ups");
        check(!PanelCover.popup(PanelCover.ACTION) && !PanelCover.popup(null), "the panel itself is not a pop-up");

        PanelCover car = new PanelCover();
        car.panel(true, 15_519);
        check(car.down(16_000), "05:34:15 panel down: aside");
        car.popup(wifi, true, 19_156);
        car.panel(false, 19_651);
        check(car.down(20_000), "05:34:19 panel closed under the Wi-Fi pop-up: still aside (the bug)");
        car.popup(wifi, false, 28_507);
        check(!car.down(29_000), "05:34:28 pop-up closed: back");
        car.panel(true, 29_693);
        car.popup(wifi, true, 33_362);
        car.panel(false, 33_873);
        check(car.down(40_000), "05:34:33 second time: aside again");
        car.popup(wifi, false, 41_275);
        check(!car.down(41_500), "05:34:41 closed again: back");

        PanelCover two = new PanelCover();
        two.popup(wifi, true, 0);
        two.popup("com.byd.carsettings.bt.dialog.state.change", true, 1_000);
        two.popup(wifi, false, 2_000);
        check(two.down(2_500), "Bluetooth pop-up still up after Wi-Fi's closed: still aside");
        two.popup("com.byd.carsettings.bt.dialog.state.change", false, 3_000);
        check(!two.down(3_001), "both closed: back");

        // Owner's car 22 Dec: Wi-Fi pop-up shown 05:50:48, still on screen 05:53:32 (window list),
        // and with a 2 min limit the mini window came back over it at about 05:52:48.
        PanelCover open = new PanelCover();
        open.popup(wifi, true, 0);
        check(open.down(164_000), "05:53:32 pop-up open 2 min 44 s: still aside (exp5 came back over it)");
        check(open.down(20 * 60_000), "a pop-up left open 20 min: still aside");

        PanelCover lost = new PanelCover();
        lost.popup(wifi, true, 0);
        check(lost.down(PanelCover.POPUP_MAX_MS - 1) && !lost.down(PanelCover.POPUP_MAX_MS + 1),
                "a pop-up 'closed' that never came: back after POPUP_MAX_MS, not hidden for good");
        check(PanelCover.POPUP_MAX_MS >= 30 * 60_000L, "backstop is long enough for a pop-up left open");

        PanelCover odd = new PanelCover();
        odd.popup("com.example.other", true, 0);
        check(!odd.down(1), "a broadcast that isn't one of BYD's pop-ups changes nothing");
    }
}
