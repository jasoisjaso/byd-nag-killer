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

        if (fails > 0) {
            System.out.println("PanelCoverTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("PanelCoverTest: all passed");
    }
}
