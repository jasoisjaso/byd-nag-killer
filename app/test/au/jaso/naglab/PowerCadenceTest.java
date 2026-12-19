package au.jaso.naglab;

public class PowerCadenceTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] a) {
        // read every 100 ms, the car moves the number every 500 ms
        PowerCadence p = new PowerCadence();
        for (int i = 0; i <= 50; i++) p.record(i * 100L, 10 + i / 5);
        check(p.msPerChange() == 500, "change every 500 ms seen as 500, got " + p.msPerChange());
        check(p.line().contains("longest unchanged 400 ms"), "longest run of the same number: " + p.line());

        PowerCadence parked = new PowerCadence();
        for (int i = 0; i < 100; i++) parked.record(i * 100L, 0);
        check(parked.line().startsWith("0 reads"), "a parked car (0 kW) isn't counted: " + parked.line());
        check(parked.msPerChange() == -1, "not enough yet when parked");

        PowerCadence nan = new PowerCadence();
        nan.record(0, Float.NaN);
        check(nan.line().startsWith("0 reads"), "no answer isn't a read");

        PowerCadence fast = new PowerCadence();
        for (int i = 0; i <= 20; i++) fast.record(i * 100L, i % 2 == 0 ? 20 : 21);
        check(fast.msPerChange() == 100, "a number that moves every read: 100 ms, got " + fast.msPerChange());

        if (fails > 0) {
            System.out.println("PowerCadenceTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("PowerCadenceTest: all passed");
    }
}
