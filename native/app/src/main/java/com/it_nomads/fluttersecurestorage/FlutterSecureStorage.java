package com.it_nomads.fluttersecurestorage;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import com.it_nomads.fluttersecurestorage.ciphers.StorageCipher;
import com.it_nomads.fluttersecurestorage.ciphers.StorageCipherFactory;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class FlutterSecureStorage {

    private static final String TAG = "SecureStorageAndroid";
    private static final String ELEMENT_PREFERENCES_KEY_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIHNlY3VyZSBzdG9yYWdlCg";
    private static final String SHARED_PREFERENCES_NAME = "FlutterSecureStorage";
    private final Context applicationContext;
    private final SharedPreferences preferences;
    private StorageCipher storageCipher;

    /** Xachet uses the original plugin's default preferences and Android Keystore cipher. */
    public FlutterSecureStorage(Context context) {
        applicationContext = context.getApplicationContext();
        preferences = applicationContext.getSharedPreferences(SHARED_PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    public String addPrefixToKey(String key) {
        return ELEMENT_PREFERENCES_KEY_PREFIX + "_" + key;
    }

    public String read(String key) throws Exception {
        String rawValue = preferences.getString(key, null);
        if (rawValue == null) return null;
        ensureCipher();
        return decodeRawValue(rawValue);
    }

    public void write(String key, String value) throws Exception {
        ensureCipher();
        byte[] result = storageCipher.encrypt(value.getBytes(StandardCharsets.UTF_8));
        preferences.edit().putString(key, Base64.encodeToString(result, Base64.DEFAULT)).apply();
    }

    public void delete(String key) {
        preferences.edit().remove(key).apply();
    }

    private void ensureCipher() throws Exception {
        if (storageCipher != null) return;
        StorageCipherFactory factory = new StorageCipherFactory(preferences, Collections.emptyMap());
        if (factory.requiresReEncryption()) {
            reEncryptPreferences(factory, preferences);
        } else {
            storageCipher = factory.getCurrentStorageCipher(applicationContext);
        }
    }

    private void reEncryptPreferences(StorageCipherFactory storageCipherFactory, SharedPreferences source) throws Exception {
        try {
            storageCipher = storageCipherFactory.getSavedStorageCipher(applicationContext);
            final Map<String, String> cache = new HashMap<>();
            for (Map.Entry<String, ?> entry : source.getAll().entrySet()) {
                Object v = entry.getValue();
                String key = entry.getKey();
                if (v instanceof String && key.contains(ELEMENT_PREFERENCES_KEY_PREFIX)) {
                    final String decodedValue = decodeRawValue((String) v);
                    cache.put(key, decodedValue);
                }
            }
            storageCipher = storageCipherFactory.getCurrentStorageCipher(applicationContext);
            final SharedPreferences.Editor editor = source.edit();
            for (Map.Entry<String, String> entry : cache.entrySet()) {
                byte[] result = storageCipher.encrypt(entry.getValue().getBytes(StandardCharsets.UTF_8));
                editor.putString(entry.getKey(), Base64.encodeToString(result, Base64.DEFAULT));
            }
            storageCipherFactory.storeCurrentAlgorithms(editor);
            editor.apply();
        } catch (Exception e) {
            Log.e(TAG, "re-encryption failed", e);
            storageCipher = storageCipherFactory.getSavedStorageCipher(applicationContext);
        }
    }

    private String decodeRawValue(String value) throws Exception {
        if (value == null) {
            return null;
        }
        byte[] data = Base64.decode(value, Base64.DEFAULT);
        byte[] result = storageCipher.decrypt(data);

        return new String(result, StandardCharsets.UTF_8);
    }
}
