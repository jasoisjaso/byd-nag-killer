package com.chrisfriday.driverprofiles;

/**
 * The car's digital key events as the Car probe records them (spec 8.1a). BYD's car adapter subscribes to the digital key properties and passes each one
 * to whoever subscribed to its assist service, with a packet that carries some of their values. Pure Java, tested on the Mac.
 *
 * The packet keeps every field's last value, so only the field that belongs to the event's own property says anything. An event this table does not name
 * is recorded by its property id alone. Nothing here has been seen on a car, and what the values mean is mostly unknown (BYD's Intelligent Entry app takes
 * an NFC unlock type of 5, 6, 8, 9 or 11 with result 0 as an NFC unlock).
 */
final class KeyEvents {
    private KeyEvents() { }

    /** The properties whose value the packet carries (CarAdapterService copies these in before it tells its subscribers). */
    static final PacketField[] FIELDS = {
            new PacketField(557846308, "nfc_type", "getNfcKeyUnlockTypeR", 'I'),
            new PacketField(557846309, "nfc_result", "getNfcKeyUnlockResultR", 'I'),
            new PacketField(557846323, "bluetooth_type", "getBluetoothUnlockTypeR", 'I'),
            new PacketField(557846303, "ble_command", "getBleOperateCommandR", 'I'),
            new PacketField(557846304, "ble_result", "getBleOperateResultR", 'I'),
            new PacketField(557846306, "opcode_startup", "getSupportOpcodeStartup", 'I'),   // BYD's app reads 1 here as "a physical key"
            new PacketField(560992048, "opcode_data", "getOpcodeDataValueR", 'L'),
    };

    /** A vehicle property of the digital key: BYD numbers them 0x21400Fxx (int), 0x21410Fxx (int list) and 0x21700Fxx (bytes). */
    static boolean isKey(int propertyId) {
        int group = propertyId >>> 8;
        return group == 0x21400F || group == 0x21410F || group == 0x21700F;
    }

    static PacketField field(int propertyId) { return PacketField.of(FIELDS, propertyId); }

    /** "nfc_type=5", "nfc_type=?" when the packet could not be read, or "id 557846298" for a property the packet carries no value for. */
    static String describe(int propertyId, String value) {
        PacketField f = field(propertyId);
        return f == null ? "id " + propertyId : f.describe(value);
    }
}
