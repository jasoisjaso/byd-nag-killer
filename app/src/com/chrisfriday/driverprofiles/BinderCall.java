package com.chrisfriday.driverprofiles;

import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * One call to a car service over binder: the interface token, the arguments, the transaction, the remote-exception check
 * and the reply, with both Parcels recycled whatever happens. The four clients (Adas, Dcm, Dms, Settings) used to write
 * this sequence out sixteen times.
 */
final class BinderCall {

    /** Reads the reply, after the remote-exception check. For layouts the typed reads below do not cover. */
    interface Reader<T> { T read(Parcel reply) throws Exception; }

    private final IBinder binder;
    private final String desc;
    private final int code;
    private final List<Object> args = new ArrayList<>();
    private String label;
    private boolean quiet, refused;
    private Throwable thrown;

    private BinderCall(IBinder binder, String desc, int code) {
        this.binder = binder;
        this.desc = desc;
        this.code = code;
        this.label = "binder call " + code;
    }

    /** A call to transaction {@code code} of the service {@code binder} speaks, whose interface token is {@code desc}. A null binder is a call that fails. */
    static BinderCall to(IBinder binder, String desc, int code) { return new BinderCall(binder, desc, code); }

    /** What the failure line says the call was: "adas call getLane(12)" gives "adas call getLane(12) failed: ...". */
    BinderCall label(String label) { this.label = label; return this; }

    /** Log nothing on failure; the caller reports in its own words. */
    BinderCall quiet() { quiet = true; return this; }

    BinderCall writeInt(int v) { args.add(v); return this; }
    BinderCall writeInts(int... vs) { for (int v : vs) args.add(v); return this; }
    BinderCall writeString(String s) { args.add(s); return this; }
    BinderCall writeBinder(IBinder b) { args.add(b); return this; }

    int readInt(int failure) { return run(0, r -> r.readInt(), failure); }
    float readFloat(float failure) { return run(0, r -> r.readFloat(), failure); }
    boolean readBoolean(boolean failure) { return run(0, r -> r.readInt() != 0, failure); }
    IBinder readBinder() { return run(0, r -> r.readStrongBinder(), (IBinder) null); }
    byte[] readBytes() { return run(0, r -> r.createByteArray(), (byte[]) null); }
    <T> T read(Reader<T> reader, T failure) { return run(0, reader, failure); }

    /** The call went through and the service raised nothing; the reply is not read. */
    boolean sent() { return run(0, r -> Boolean.TRUE, false); }

    /** Fire and forget (no reply is waited for). True unless the transaction could not be made. */
    boolean oneway() { return run(IBinder.FLAG_ONEWAY, r -> Boolean.TRUE, false); }

    /** After a call: the service did not know this transaction code. */
    boolean refused() { return refused; }

    /** After a call: what was thrown, or null. */
    Throwable thrown() { return thrown; }

    private <T> T run(int flags, Reader<T> reader, T failure) {
        if (binder == null) { thrown = new IllegalStateException("no service"); log(); return failure; }
        boolean oneway = (flags & IBinder.FLAG_ONEWAY) != 0;
        Parcel d = Parcel.obtain(), r = oneway ? null : Parcel.obtain();
        try {
            d.writeInterfaceToken(desc);
            for (Object a : args) {
                if (a instanceof Integer) d.writeInt((Integer) a);
                else if (a instanceof String) d.writeString((String) a);
                else d.writeStrongBinder((IBinder) a);
            }
            if (!binder.transact(code, d, r, flags)) { refused = true; return failure; }
            if (!oneway) r.readException();
            return reader.read(r);   // null for a oneway call: its reader does not look
        } catch (Throwable t) {
            thrown = t;
            log();
            return failure;
        } finally {
            d.recycle();
            if (r != null) r.recycle();
        }
    }

    private void log() {
        if (!quiet) Log.w(DmsClient.TAG, label + " failed: " + thrown);
    }
}
