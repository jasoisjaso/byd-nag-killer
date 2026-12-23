package android.hardware.bydauto;

import android.content.Context;
import android.content.pm.PackageManager;

import java.util.HashMap;
import java.util.Map;

/**
 * Test fake of BYD's device base: checks its permission on the Context it was MADE with (like the
 * real SDK does on the car), answers get(int[], Class) with a BYDAutoEventValue and takes
 * set(int[], BYDAutoEventValue). The car's reaction to a write is up to each device (react()).
 */
public abstract class AbsBYDAutoDevice {
    protected final Context mContext;
    public final Map<Integer, Integer> values = new HashMap<>();
    public final java.util.List<String> writes = new java.util.ArrayList<>();

    protected AbsBYDAutoDevice(Context c) {
        mContext = c;
    }

    protected abstract String perm();

    public abstract int getType();

    private void check(String p) {
        if (mContext.checkCallingOrSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("need " + p);
        }
    }

    public BYDAutoEventValue get(int[] ids, Class<?> type) {
        check(perm() + "_GET");
        BYDAutoEventValue v = new BYDAutoEventValue();
        Integer x = values.get(ids[0]);
        v.intValue = x == null ? -2147482648 : x;
        v.doubleValue = v.intValue;
        return v;
    }

    public int set(int[] ids, BYDAutoEventValue v) {
        check(perm() + "_SET");
        writes.add(ids[0] + "=" + v.intValue);
        react(ids[0], v.intValue);
        return 0;
    }

    protected void react(int id, int value) {
        values.put(id, value);
    }
}
