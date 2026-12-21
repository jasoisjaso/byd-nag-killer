package au.jaso.naglab;

public class StartupWifiTest {
    private static int passed;
    private static void check(boolean yes, String message) {
        if (!yes) throw new AssertionError(message);
        passed++;
    }
    public static void main(String[] args) {
        StartupWifi w = new StartupWifi();
        check(w.next(false, false, 0) == StartupWifi.STOP, "off never starts timer");
        check(w.next(true, false, 100) == 60_000, "delay starts on first on reading");
        check(w.next(true, false, 60_099) == 1, "not early");
        int token = w.generation();
        check(w.next(true, false, 60_100) == 0, "dispatch due");
        check(w.next(true, false, 120_100) == StartupWifi.STOP, "no repeat");
        check(w.current(token), "dispatch token current");
        check(w.next(false, false, 120_101) == StartupWifi.STOP, "non-on reading interrupts outstanding work");
        check(!w.current(token), "non-on reading invalidates pending result");
        check(w.next(true, false, 120_102) == StartupWifi.STOP, "interruption alone never re-arms a completed request");
        w.reset();
        check(!w.current(token), "off invalidates old asynchronous result");
        check(w.next(true, false, 200_000) == 60_000, "next vehicle cycle armed");
        check(w.next(false, false, 201_000) == StartupWifi.STOP, "off or unknown cancels timer");
        check(w.next(true, false, 202_000) == 60_000, "full delay after interruption");
        check(w.next(true, true, 300_000) == StartupWifi.STOP, "update is not vehicle start");
        check(w.next(true, false, 400_000) == StartupWifi.STOP, "update stays suppressed for cycle");
        w.reset();
        check(w.next(true, false, 500_000) == 60_000, "real off/on after update armed");
        token = w.generation(); w.changed();
        check(!w.current(token), "selection change invalidates pending work");
        check(w.next(true, false, 600_000) == StartupWifi.STOP, "selection change waits for next start");
        w.reset();
        check(w.next(true, false, 700_000) == 60_000, "new selection after restart armed");
        check(w.next(true, false, 1) == 60_000, "clock reset does not dispatch early");
        check(StartupWifi.matches("Lan Solo", "\"Lan Solo\""), "quoted saved SSID");
        check(StartupWifi.matches("Lan Solo", "Lan Solo"), "unquoted SSID");
        check(!StartupWifi.matches("Lan Solo", "Lan Solo guest"), "no prefix match");
        check(!StartupWifi.matches("Lan Solo", "lan solo"), "case sensitive");
        check(!StartupWifi.matches("", "\"\""), "blank selection rejected");
        check(!StartupWifi.matches(null, null), "null selection rejected");
        check(!StartupWifi.matches("<unknown ssid>", "<unknown ssid>"), "unknown selection rejected");
        check(StartupWifi.matches("A '$`\\ B", "\"A '$`\\ B\""), "special SSID characters are data");
        System.out.println("StartupWifiTest: " + passed + " passed");
    }
}
