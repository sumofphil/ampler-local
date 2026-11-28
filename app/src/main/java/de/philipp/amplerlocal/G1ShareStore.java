package de.philipp.amplerlocal;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class G1ShareStore {
    private static final String ALIAS = "ampler-local.g1.share.v1";
    private final SharedPreferences prefs;

    G1ShareStore(Context context) { prefs = context.getSharedPreferences("g1_shares", Context.MODE_PRIVATE); }

    private SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey current = (SecretKey) store.getKey(ALIAS, null);
        if (current != null) return current;
        if (!create) throw new GeneralSecurityException("Schlüssel nicht verfügbar");
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return gen.generateKey();
    }

    private byte[] context(String id, long expiry) {
        return (id + "/" + expiry).getBytes(StandardCharsets.US_ASCII);
    }

    synchronized void put(G1Share share) throws GeneralSecurityException, IOException {
        if (share.expires <= System.currentTimeMillis()) throw new IOException("Freigabe abgelaufen");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        cipher.updateAAD(context(share.bikeId, share.expires));
        byte[] encrypted = cipher.doFinal(share.auth);
        byte[] iv = cipher.getIV();
        if (iv.length != 12) throw new GeneralSecurityException("Ungültiger Initialisierungsvektor");
        byte[] packed = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
        if (!prefs.edit().putString("key." + share.bikeId, Base64.getEncoder().encodeToString(packed))
                .putLong("exp." + share.bikeId, share.expires).commit()) throw new IOException("Speichern fehlgeschlagen");
    }

    synchronized G1Share get(String id, long now) throws GeneralSecurityException, IOException {
        if (id == null) return null;
        long expires = prefs.getLong("exp." + id, 0);
        if (expires == 0) return null;
        if (expires <= now) { remove(id); return null; }
        String entry = prefs.getString("key." + id, null);
        if (entry == null) return null;
        byte[] packed = Base64.getDecoder().decode(entry);
        if (packed.length != 36) throw new GeneralSecurityException("Ungültiger Eintrag");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, packed, 0, 12));
        cipher.updateAAD(context(id, expires));
        return new G1Share(id, expires, cipher.doFinal(packed, 12, packed.length - 12));
    }

    synchronized Map<String,Long> active(long now) {
        Map<String,Long> active = new TreeMap<>();
        for (Map.Entry<String,?> entry : prefs.getAll().entrySet()) {
            if (!entry.getKey().startsWith("exp.") || !(entry.getValue() instanceof Long)) continue;
            String id = entry.getKey().substring(4);
            long expires = (Long) entry.getValue();
            if (expires > now) active.put(id, expires);
            else remove(id);
        }
        return active;
    }

    synchronized void remove(String id) {
        prefs.edit().remove("key." + id).remove("exp." + id).apply();
    }
}
