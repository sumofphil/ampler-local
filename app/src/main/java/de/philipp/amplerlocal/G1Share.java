package de.philipp.amplerlocal;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Locale;
import java.util.UUID;

/** A G1 grant issued by the owner's Share Bike function. */
final class G1Share {
    static final UUID AUTH = UUID.fromString("340d1525-a89e-4d4e-9078-06d21096ea36");
    private static final long SHARE_PERIOD = java.util.concurrent.TimeUnit.DAYS.toMillis(30);
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    final String bikeId;
    final long expires;
    final byte[] auth;

    G1Share(String bikeId, long expires, byte[] auth) {
        this.bikeId = bikeId;
        this.expires = expires;
        this.auth = auth.clone();
    }

    static final class Invalid extends Exception {
        Invalid(String message) { super(message); }
    }

    static G1Share parse(String text, long now) throws Invalid {
        if (text == null || text.length() > 4096) throw malformed();
        try {
            URI uri = new URI(text);
            String query = uri.getRawQuery();
            if (!"ampler".equals(uri.getScheme()) || !"share".equals(uri.getRawAuthority())
                    || !uri.getRawPath().isEmpty() || uri.getRawFragment() != null || query == null
                    || !query.startsWith("data=") || query.contains("&"))
                throw new Invalid("Dieser QR-Code enthält keine Ampler-Freigabe.");
            String encoded = URLDecoder.decode(query.substring(5).replace("+", "%2B"), "UTF-8");
            String json = new String(decodeBase64(encoded), StandardCharsets.UTF_8);
            String id = null, generation = null, key = null;
            long version = -1, expires = -1;
            try (JsonReader in = new JsonReader(new StringReader(json))) {
                HashSet<String> fields = new HashSet<>();
                in.beginObject();
                while (in.hasNext()) {
                    String name = in.nextName();
                    if (!fields.add(name)) throw malformed();
                    switch (name) {
                        case "v": version = integer(in); break;
                        case "exp": expires = integer(in); break;
                        case "gen": generation = string(in); break;
                        case "bikeId": id = string(in); break;
                        case "auth": key = string(in); break;
                        default: in.skipValue();
                    }
                }
                in.endObject();
                if (in.peek() != JsonToken.END_DOCUMENT) throw malformed();
            }
            if (version < 0 || generation == null || id == null || key == null || expires <= 0) throw malformed();
            if (version != 1) throw new Invalid("Diese Version der QR-Freigabe wird noch nicht unterstützt.");
            if (!"G1".equals(generation)) throw new Invalid("Dieser Import unterstützt Freigaben für G1-Fahrräder.");
            if (!id.matches("[0-9a-fA-F]{16}")) throw malformed();
            byte[] auth = decodeBase64(key);
            if (auth.length != 8) throw malformed();
            if (expires <= now) throw new Invalid("Diese Freigabe ist abgelaufen. Erzeuge einen neuen QR-Code in der Ampler-App.");
            if (expires - now > SHARE_PERIOD) throw new Invalid("Die Freigabe überschreitet die vorgesehene Laufzeit von 30 Tagen. Prüfe die Gerätezeit.");
            return new G1Share(id.toLowerCase(Locale.ROOT), expires, auth);
        } catch (IOException | java.net.URISyntaxException | IllegalArgumentException | IllegalStateException e) {
            throw malformed();
        }
    }

    private static byte[] decodeBase64(String value) {
        try { return Base64.getDecoder().decode(value); }
        catch (IllegalArgumentException ignored) { return Base64.getUrlDecoder().decode(value); }
    }

    private static String string(JsonReader in) throws IOException, Invalid {
        if (in.peek() != JsonToken.STRING) throw malformed();
        return in.nextString();
    }

    private static long integer(JsonReader in) throws IOException, Invalid {
        if (in.peek() != JsonToken.NUMBER) throw malformed();
        return Long.parseLong(in.nextString());
    }

    private static Invalid malformed() { return new Invalid("Die Ampler-Freigabe ist unvollständig oder beschädigt."); }

    static String advertisedId(byte[] ampler, byte[] alternate) {
        // The Ampler advertisement uses the first eight bytes of company 0x0a00.
        // The alternate company 0x020f encodes its complete identifier.
        byte[] data = ampler != null ? ampler : alternate;
        if (data == null || data.length < 8 || (ampler == null && data.length != 8)) return null;
        char[] id = new char[16];
        for (int i = 0; i < 8; i++) {
            id[i * 2] = HEX[(data[i] & 255) >>> 4];
            id[i * 2 + 1] = HEX[data[i] & 15];
        }
        return new String(id);
    }

    static boolean accepted(byte[] frame) {
        if (frame == null || frame.length > 64) return false;
        String reply = new String(frame, StandardCharsets.US_ASCII).trim();
        return "owner ok".equals(reply) || "ok".equals(reply) || "AUTHORIZED".equals(reply);
    }
}
