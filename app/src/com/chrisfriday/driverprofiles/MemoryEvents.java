package com.chrisfriday.driverprofiles;

/**
 * The car's seat memory events as the Car probe records them (spec 8.1 #4). BYD's car adapter subscribes to these properties and passes each one to
 * whoever subscribed to its setting service, with a SettingPacket that carries the value. The packet keeps every field's last value, so only the field
 * that belongs to the event's own property says anything.
 */
final class MemoryEvents {
    private MemoryEvents() { }

    static final PacketField[] FIELDS = {
            new PacketField(557857805, "driver_fail_code", "getonSaveSeatParamsAllChangedPlace5", 'I'),
            new PacketField(557857806, "driver_state", "getonSaveSeatParamsAllChangedPlace7", 'I'),
            new PacketField(557857807, "passenger_state", "getonSaveSeatParamsAllChanged3Ca", 'I'),
            new PacketField(557857808, "rear_left_ecu_state", "getonSaveSeatParamsAllChanged402", 'I'),
            new PacketField(557857809, "rear_right_ecu_state", "getonSaveSeatParamsAllChanged42F", 'I'),
            new PacketField(557857847, "recover_or_save_2", "getRecoverOrSaveParamsChanged2", 'I'),
            new PacketField(557857848, "driver2_fail_code", "getRecoverOrSaveParamsChanged3", 'I'),
            new PacketField(557857849, "recover_or_save_4", "getRecoverOrSaveParamsChanged4", 'I'),
            new PacketField(557857850, "driver2_state", "getRecoverOrSaveParamsChanged5", 'I'),
            new PacketField(557857851, "rear_left_state", "getRecoverOrSaveParamsChanged6", 'I'),
            new PacketField(557857852, "rear_right_state", "getRecoverOrSaveParamsChanged7", 'I'),
            new PacketField(557858527, "set_operation_flag", "getMemorySetOperationFlagR", 'I'),
    };

    static PacketField field(int propertyId) { return PacketField.of(FIELDS, propertyId); }

    /** "seat memory driver_state=2", as the report's comparisons name an event. */
    static String describe(int propertyId, String value) {
        PacketField f = field(propertyId);
        return "seat memory " + (f == null ? "id " + propertyId : f.describe(value));
    }
}
