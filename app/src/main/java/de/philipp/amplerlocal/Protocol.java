package de.philipp.amplerlocal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/** Independently implemented legacy Comodule protocol, based on the supplied APK. */
public final class Protocol {
    private Protocol() {}
    public static UUID uuid(String shortId) {
        return UUID.fromString("0000" + shortId + "-1212-efde-1523-785feabcd123");
    }
    public static final UUID SECURITY = uuid("2554");
    public static final UUID CHALLENGE = uuid("2556");
    public static final UUID HASH = uuid("2557");
    public static final UUID AUTH = uuid("2558");
    public static final UUID METRICS = uuid("1554");
    public static final UUID REGISTER = uuid("155f");
    public static final UUID REGISTER_ID = uuid("1564");
    public static final UUID DEVICE_INFO = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb");
    public static final UUID FIRMWARE = UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb");
    public static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    public static final String[] METRIC_IDS = {"155a", "1565", "1566", "155c", "155d", "1562", "1563", "1555", "1556"};

    public static byte[] securityResponse(byte[] challenge) {
        if (challenge == null || challenge.length == 0 || challenge.length > 512)
            throw new IllegalArgumentException("Ungültige Anmeldeeingabe");
        byte[] input = Arrays.copyOf(challenge, challenge.length + 20);
        Arrays.fill(input, challenge.length, input.length, (byte) 0xff);
        try { return MessageDigest.getInstance("SHA-1").digest(input); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public static boolean authenticated(byte[] value) {
        return value != null && value.length == 1 && value[0] == 1;
    }
    public static long unsignedLittleEndian(byte[] data, int count) {
        if (data == null || count < 1 || count > 8 || data.length < count)
            throw new IllegalArgumentException("Messwert ist zu kurz");
        long result = 0;
        for (int i = 0; i < count; i++) result |= (data[i] & 0xffL) << (8 * i);
        return result;
    }
    public static double metric(String id, byte[] value) {
        switch (id.toLowerCase(Locale.ROOT)) {
            case "155a": return unsignedLittleEndian(value, 1);
            case "1555":
            case "1556": return unsignedLittleEndian(value, 1);
            case "1562": return unsignedLittleEndian(value, 2) * 0.1;
            case "155d": return ((short) unsignedLittleEndian(value, 2)) * 0.1;
            case "155c": return unsignedLittleEndian(value, 4) * 0.1;
            case "1563": return unsignedLittleEndian(value, 4) * 0.001;
            case "1565": return unsignedLittleEndian(value, 4) * 0.0036;
            case "1566": return unsignedLittleEndian(value, 4) * 0.1;
            default: throw new IllegalArgumentException("Unbekannter Messwert");
        }
    }
    public static String firmwareText(byte[] value) {
        if (value == null || value.length == 0) return "unbekannt";
        String text = new String(value, StandardCharsets.UTF_8).replace("\u0000", "").trim();
        return text.isEmpty() ? "unbekannt" : text;
    }
    public static String deviceInfo(byte[] value) {
        int stm=controllerVersion(value);
        return "Controller " + stm + " · Modul " + (value[5] & 255) + " · Bootloader " + (value[7] & 255);
    }
    public static int controllerVersion(byte[] value) {
        if (value == null || value.length < 10 || (value[0] & 255) != 0xfc || (value[1] & 255) != 0xfc)
            throw new IllegalArgumentException("Geräteinformation hat ein unbekanntes Format");
        return ((value[2] & 255) << 16) | ((value[3] & 255) << 8) | (value[4] & 255);
    }
    public static String hex(byte[] bytes) {
        if (bytes == null) return "";
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02X", b & 255));
        return out.toString();
    }
}
