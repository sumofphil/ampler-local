package de.philipp.amplerlocal;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.UUID;

/** Readable characteristics used by the 340d G1 profile in Ampler Bikes 3.1.7. */
enum G1Reading {
    BATTERY("1528", "Akku", "155a"),
    ODOMETER("1529", "Kilometerstand", "1566"),
    LIGHT("1538", "Licht", "1555"),
    ASSIST("1536", "Unterstützungsstufe", "1556"),
    FIRMWARE("1543", "Firmware", null);

    static final UUID SERVICE = uuid("1523");
    final UUID id;
    final String label;
    final String metricId;

    G1Reading(String number, String label, String metricId) {
        this.id = uuid(number);
        this.label = label;
        this.metricId = metricId;
    }

    private static UUID uuid(String number) {
        return UUID.fromString("340d" + number + "-a89e-4d4e-9078-06d21096ea36");
    }

    double metric(byte[] frame) {
        switch (this) {
            case BATTERY:
                // The explicit G1 battery read checks the complete 16-byte frame.
                requireLength(frame, 16);
                return bounded(unsigned32(frame, 0), 100);
            case ODOMETER:
                requireLength(frame, 12);
                // The app's common odometer metric is in metres.
                return unsigned32(frame, 8) * 0.1;
            case LIGHT:
            case ASSIST:
                requireLength(frame, 1);
                return bounded(frame[0] & 255, this == LIGHT ? 1 : 2);
            default:
                throw new IllegalStateException("Firmware ist kein Messwert");
        }
    }

    static String firmware(byte[] frame) {
        requireLength(frame, 6);
        return "nRF " + version(frame, 2) + " · STM " + version(frame, 5);
    }

    private static String version(byte[] frame, int end) {
        return (frame[end] & 255) + "." + (frame[end - 1] & 255) + "." + (frame[end - 2] & 255);
    }

    private static long unsigned32(byte[] frame, int offset) {
        return ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN).getInt(offset) & 0xffffffffL;
    }

    private static long bounded(long value, int max) {
        if (value > max) throw new IllegalArgumentException("Wert außerhalb des Bereichs: " + value);
        return value;
    }

    private static void requireLength(byte[] frame, int min) {
        if (frame == null || frame.length < min)
            throw new IllegalArgumentException("Antwort zu kurz (mindestens " + min + " Byte)");
    }
}
