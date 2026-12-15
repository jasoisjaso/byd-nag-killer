package com.chrisfriday.driverprofiles.profiles;

/** One call a wire module wants made on the car: {@code svc.name(args)}, and the words to use if the car does not answer it. Pure data. */
public final class WireCall {
    public final String svc, name, label;
    public final int[] args;

    public WireCall(String svc, String name, String label, int... args) {
        this.svc = svc; this.name = name; this.label = label; this.args = args;
    }

    /** {@code setting.setIALColor(3, 64, 0)}: how a test reads a plan. */
    @Override public String toString() {
        StringBuilder b = new StringBuilder(svc).append('.').append(name).append('(');
        for (int i = 0; i < args.length; i++) b.append(i > 0 ? ", " : "").append(args[i]);
        return b.append(')').toString();
    }
}
