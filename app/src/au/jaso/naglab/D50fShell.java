package au.jaso.naglab;

import android.content.Context;
import android.os.Looper;

import java.lang.reflect.Method;

/**
 * The Sealion 5 / D50F test's shell-uid helper. Started by the app over its own local ADB link:
 *
 *   CLASSPATH=<this apk> app_process /system/bin au.jaso.naglab.D50fShell read
 *   ... D50fShell watch 240
 *   ... D50fShell write Setting SETTING_CPD_SWITCH_SET 2
 *
 * On the Seal D50F the speed-limit warning (an ADAS-group switch) only answered from a shell-uid
 * process, not from the app (OverDrive #1252), so the test tries both. Prints tab-separated lines on
 * stdout (see D50fCar.watch and D50fPlan.parse). write only takes the allow-listed
 * group/NAME/value pairs of D50fPlan.shellWriteAllowed and refuses while moving.
 */
public final class D50fShell {
    private D50fShell() {
    }

    public static void main(String[] args) {
        D50fCar.Out out = s -> {
            System.out.println(s);
            System.out.flush();
        };
        try {
            run(args, out);
        } catch (Throwable t) {
            out.line("X\t" + t);
        }
        System.exit(0);
    }

    static void run(String[] args, D50fCar.Out out) throws Exception {
        String cmd = args.length > 0 ? args[0] : "read";
        try {
            Looper.prepareMainLooper();
        } catch (Throwable ignored) {
        }
        Context base = systemContext(out);
        if (base == null) {
            out.line("X\tno context in the shell helper");
            return;
        }
        D50fCar car = new D50fCar(base, "shell");
        out.line("U\t" + android.os.Process.myUid());
        if ("read".equals(cmd)) {
            read(car, out);
        } else if ("watch".equals(cmd)) {
            int secs = args.length > 1 ? Math.max(10, Math.min(600, Integer.parseInt(args[1]))) : 240;
            car.watch(secs, out);
        } else if ("write".equals(cmd) && args.length == 4) {
            write(car, args[1], args[2], Integer.parseInt(args[3]), out);
        } else {
            out.line("X\tunknown command");
        }
    }

    /** Devices, gates, the five switches, gear and speed. Read only. */
    static void read(D50fCar car, D50fCar.Out out) {
        for (String g : new String[]{"Setting", "Adas", "SafetyBelt", "Instrument"}) {
            out.line("D\t" + g + "\t" + car.how(g));
        }
        java.util.List<String[]> list = new java.util.ArrayList<>();
        list.add(new String[]{"Setting", D50fPlan.DMS_PRESENT});
        list.add(new String[]{"Setting", D50fPlan.CPD_FITTED});
        for (D50fPlan.Sw s : D50fPlan.ALL) list.add(new String[]{s.group, s.status});
        list.add(new String[]{"Adas", "ADAS_ELKA_CONFIG"});
        list.add(new String[]{"Adas", "ADAS_SLW_FUNC_SWITCH_STATE"});
        list.add(new String[]{"Safety", "SAFETY_BELT_ALARM_SWITCH"});
        for (String[] e : list) {
            int v = car.read(e[0], e[1]);
            String err = car.lastError;
            int m = car.readManager(e[0], e[1]);
            out.line("R\tshell\t" + e[0] + "." + e[1] + "\t" + v + "\t" + err + "\t" + m + "\t" + car.lastError);
        }
        out.line("G\t" + car.gear() + "\t" + car.speed());
    }

    static void write(D50fCar car, String group, String name, int value, D50fCar.Out out) throws InterruptedException {
        if (!D50fPlan.shellWriteAllowed(group, name, value)) {
            out.line("X\tnot on the allow list: " + group + "." + name + " = " + value);
            return;
        }
        String motion = D50fPlan.motion(car.gear(), car.speed());
        if (motion.startsWith("moving")) {
            out.line("X\trefused, " + motion);
            return;
        }
        String status = name.endsWith("_SET") ? name.substring(0, name.length() - 4) : name;
        for (D50fPlan.Sw s : D50fPlan.ALL) if (s.set.equals(name)) status = s.status;
        out.line("B\t0\t" + car.read(group, status) + "\t" + car.lastError);
        out.line("P\t" + car.write(group, name, value));
        long t0 = D50fCar.now();
        for (int i = 0; i < 12; i++) {
            Thread.sleep(500);
            out.line("B\t" + (D50fCar.now() - t0) + "\t" + car.read(group, status));
        }
    }

    /** A Context in a process that isn't an app: the system context of an ActivityThread (made by
     *  systemMain on a side thread with a time limit, else the current one, else a bare one). */
    static Context systemContext(D50fCar.Out out) {
        try {
            final Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = null;
            try {
                thread = at.getMethod("currentActivityThread").invoke(null);
            } catch (Throwable ignored) {
            }
            if (thread == null) {
                final Object[] r = new Object[1];
                Thread t = new Thread(() -> {
                    try {
                        r[0] = at.getMethod("systemMain").invoke(null);
                    } catch (Throwable e) {
                        out.line("N\tsystemMain: " + D50fCar.cause(e));
                    }
                }, "d50f-systemMain");
                t.setDaemon(true);
                t.start();
                t.join(10_000);
                thread = r[0];
            }
            if (thread == null) {
                java.lang.reflect.Constructor<?> c = at.getDeclaredConstructor();
                c.setAccessible(true);
                thread = c.newInstance();
            }
            Method sys = at.getMethod("getSystemContext");
            Context sc = (Context) sys.invoke(thread);
            try {
                return sc.createPackageContext("au.jaso.naglab",
                        Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            } catch (Throwable e) {
                out.line("N\tpackage context: " + D50fCar.cause(e));
                return sc;
            }
        } catch (Throwable t) {
            out.line("N\tcontext: " + D50fCar.cause(t));
            return null;
        }
    }
}
