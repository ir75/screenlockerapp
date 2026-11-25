package com.screenlocker.poc;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.security.GeneralSecurityException;
import java.io.IOException;

/**
 * Encrypted-at-rest storage for reversible secrets (P2 #15): the Resend API
 * key, the 4-digit recovery code, the OTA update token, and the queued email
 * bodies (which can contain a freshly-reset plaintext password, see
 * OverlayService.showPasswordReset). Separate from SettingsStore's plain
 * SharedPreferences, which only ever holds hashed passwords and non-secret
 * settings — nothing in there is useful to an attacker who can just read the
 * file.
 */
class SecretStore {
    private static final String TAG = "SecretStore";
    private static final String FILE_NAME = "screenlocker_secrets";

    private final SharedPreferences prefs;

    SecretStore(Context context) {
        Context appContext = context.getApplicationContext();
        SharedPreferences secretPrefs;
        try {
            MasterKey masterKey = new MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            secretPrefs = EncryptedSharedPreferences.create(
                    appContext,
                    FILE_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (GeneralSecurityException | IOException e) {
            // Keystore-backed encryption is unavailable (shouldn't happen on
            // any real device at minSdk 26) — fail loudly rather than
            // silently falling back to plaintext.
            throw new RuntimeException("Unable to open encrypted secret store", e);
        }
        this.prefs = secretPrefs;
    }

    SharedPreferences prefs() {
        return prefs;
    }

    /** One-time move of a value from the old plaintext SettingsStore file
     * into this encrypted one — so upgrading doesn't silently forget an
     * already-configured Resend API key, pending emails, etc. on a real
     * device. Safe to call every time: a no-op once the legacy key is gone. */
    void migrateStringFromLegacy(SharedPreferences legacyPrefs, String key) {
        if (!legacyPrefs.contains(key)) return;
        String value = legacyPrefs.getString(key, null);
        if (value != null && !prefs.contains(key)) {
            prefs.edit().putString(key, value).apply();
        }
        legacyPrefs.edit().remove(key).apply();
        Log.i(TAG, "Migrated legacy plaintext key to encrypted store: " + key);
    }

    void migrateLongFromLegacy(SharedPreferences legacyPrefs, String key) {
        if (!legacyPrefs.contains(key)) return;
        long value = legacyPrefs.getLong(key, 0);
        if (!prefs.contains(key)) {
            prefs.edit().putLong(key, value).apply();
        }
        legacyPrefs.edit().remove(key).apply();
        Log.i(TAG, "Migrated legacy plaintext key to encrypted store: " + key);
    }

    void migrateIntFromLegacy(SharedPreferences legacyPrefs, String key) {
        if (!legacyPrefs.contains(key)) return;
        int value = legacyPrefs.getInt(key, 0);
        if (!prefs.contains(key)) {
            prefs.edit().putInt(key, value).apply();
        }
        legacyPrefs.edit().remove(key).apply();
        Log.i(TAG, "Migrated legacy plaintext key to encrypted store: " + key);
    }
}
