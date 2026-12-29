// From @chrisfriday's Driver Profiles (github.com/chrisfriday/build-your-profiles, MIT), for #50.
// Must keep this package and class name: the car's phone service sends it by that name.
package ts.car.dcm.common.data;

import android.os.Parcel;
import android.os.Parcelable;

import java.util.HashMap;

public final class ConnDevice implements Parcelable {
    public String uuid, friendlyName, usbSerial, btAddr, wifiAddr, wifiIp, lastUptime, mobileDeviceId;
    public int deviceType, accepted, connectedState, lastService, capability, availableCapability, activeCapability, alwaysCapability;
    public boolean last, favorite, paired;
    /** When it was last on wireless CarPlay in this car, 0 = never. */
    public long wirelessCarPlayAt;
    /** When it was last on wireless Android Auto in this car, 0 = never. */
    public long wirelessAndroidAutoAt;
    public final HashMap<String, Object> connectedTypeState = new HashMap<>();
    public final HashMap<String, Object> activeCapabilityState = new HashMap<>();
    public final HashMap<String, Object> btProfileState = new HashMap<>();

    public static final Creator<ConnDevice> CREATOR = new Creator<ConnDevice>() {
        @Override public ConnDevice createFromParcel(Parcel in) { return new ConnDevice(in); }
        @Override public ConnDevice[] newArray(int n) { return new ConnDevice[n]; }
    };

    private ConnDevice(Parcel in) {
        ClassLoader cl = String.class.getClassLoader();
        uuid = in.readString();
        friendlyName = in.readString();
        deviceType = in.readInt();
        accepted = in.readInt();
        connectedState = in.readInt();
        in.readMap(connectedTypeState, cl);
        usbSerial = in.readString();
        btAddr = in.readString();
        wifiAddr = in.readString();
        wifiIp = in.readString();
        lastUptime = in.readString();
        lastService = in.readInt();
        last = in.readByte() != 0;
        favorite = in.readByte() != 0;
        capability = in.readInt();
        availableCapability = in.readInt();
        activeCapability = in.readInt();
        in.readMap(activeCapabilityState, cl);
        alwaysCapability = in.readInt();
        in.readMap(btProfileState, cl);
        in.readByte();          // in USB device mode
        in.readString();        // usb hid node
        in.readString();        // iap node
        in.readString();        // usb ncm node
        paired = in.readByte() != 0;
        in.readLong();          // bluetooth paired time
        wirelessCarPlayAt = in.readLong();
        in.readLong();          // USB CarPlay connected time
        in.readByte();          // USB OTG port
        wirelessAndroidAutoAt = in.readLong();
        in.readLong();          // USB Android Auto connected time
        in.readByte();          // CarPlay first connection
        in.readByte();          // Android Auto first connection
        mobileDeviceId = in.readString();
    }

    @Override public int describeContents() { return 0; }

    @Override public void writeToParcel(Parcel dest, int flags) { throw new UnsupportedOperationException("read-only"); }
}
