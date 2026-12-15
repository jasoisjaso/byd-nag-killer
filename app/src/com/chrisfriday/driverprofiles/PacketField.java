package com.chrisfriday.driverprofiles;

/** A car property whose value comes in the packet of the adapter's change callback (KeyEvents, MemoryEvents). Pure Java. */
final class PacketField {
    final int id;
    /** As the report names it. */
    final String name;
    /** The packet's getter for it, and what that answers as a dex shorty letter: I an int, L the bytes. */
    final String getter;
    final char answers;

    PacketField(int id, String name, String getter, char answers) { this.id = id; this.name = name; this.getter = getter; this.answers = answers; }

    static PacketField of(PacketField[] all, int id) {
        for (PacketField f : all) if (f.id == id) return f;
        return null;
    }

    /** What the report records for a packet value: a number as it is, bytes as a length, shape and checksum only (they may identify a key or an owner). */
    static String valueOf(Object packetValue) {
        if (packetValue == null) return null;
        return packetValue instanceof byte[] ? ProbeLog.shapeOf((byte[]) packetValue) : String.valueOf(packetValue);
    }

    /** "name=value", or "name=?" when the packet could not be read. */
    String describe(String value) { return name + "=" + (value == null ? "?" : value); }
}
