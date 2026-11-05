package com.screenlocker.poc;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent app state backing the web UI: password hash, lockout counters,
 * quick-lock text, and the "disable everything" flag. Plain SharedPreferences
 * for the PoC stage — no schedule engine yet (tracked separately).
 */
public class SettingsStore {
    private static final String PREFS = "screenlocker_settings";

    private static final String KEY_PASSWORD_HASH = "password_hash";
    private static final String KEY_PASSWORD_SALT = "password_salt";
    private static final String KEY_FAILED_ATTEMPTS = "failed_attempts";
    private static final String KEY_LOCKOUT_UNTIL = "lockout_until";
    private static final String KEY_LOCKOUT_STAGE = "lockout_stage";
    private static final String KEY_QUICK_LOCK_TEXT = "quick_lock_text";
    private static final String KEY_DISABLED_ALL = "disabled_all";
    private static final String KEY_SESSION_TOKEN = "session_token";
    private static final String KEY_SESSION_LAST_ACTIVE = "session_last_active";

    private final SharedPreferences prefs;

    public SettingsStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public boolean isPasswordSet() {
        return prefs.contains(KEY_PASSWORD_HASH);
    }

    public void setPassword(String hash, String salt) {
        prefs.edit()
                .putString(KEY_PASSWORD_HASH, hash)
                .putString(KEY_PASSWORD_SALT, salt)
                .apply();
    }

    public String getPasswordHash() {
        return prefs.getString(KEY_PASSWORD_HASH, null);
    }

    public String getPasswordSalt() {
        return prefs.getString(KEY_PASSWORD_SALT, null);
    }

    public int getFailedAttempts() {
        return prefs.getInt(KEY_FAILED_ATTEMPTS, 0);
    }

    public void setFailedAttempts(int n) {
        prefs.edit().putInt(KEY_FAILED_ATTEMPTS, n).apply();
    }

    public long getLockoutUntil() {
        return prefs.getLong(KEY_LOCKOUT_UNTIL, 0);
    }

    public int getLockoutStage() {
        return prefs.getInt(KEY_LOCKOUT_STAGE, 0);
    }

    public void setLockout(long untilMillis, int stage) {
        prefs.edit()
                .putLong(KEY_LOCKOUT_UNTIL, untilMillis)
                .putInt(KEY_LOCKOUT_STAGE, stage)
                .apply();
    }

    public void resetLockout() {
        prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL, 0)
                .putInt(KEY_LOCKOUT_STAGE, 0)
                .apply();
    }

    public String getQuickLockText() {
        return prefs.getString(KEY_QUICK_LOCK_TEXT, "Time to sleep");
    }

    public void setQuickLockText(String text) {
        prefs.edit().putString(KEY_QUICK_LOCK_TEXT, text).apply();
    }

    public boolean isDisabledAll() {
        return prefs.getBoolean(KEY_DISABLED_ALL, false);
    }

    public void setDisabledAll(boolean disabled) {
        prefs.edit().putBoolean(KEY_DISABLED_ALL, disabled).apply();
    }

    public String getSessionToken() {
        return prefs.getString(KEY_SESSION_TOKEN, null);
    }

    public long getSessionLastActive() {
        return prefs.getLong(KEY_SESSION_LAST_ACTIVE, 0);
    }

    public void setSession(String token, long lastActiveMillis) {
        prefs.edit()
                .putString(KEY_SESSION_TOKEN, token)
                .putLong(KEY_SESSION_LAST_ACTIVE, lastActiveMillis)
                .apply();
    }

    public void touchSession(long nowMillis) {
        prefs.edit().putLong(KEY_SESSION_LAST_ACTIVE, nowMillis).apply();
    }

    public void clearSession() {
        prefs.edit()
                .remove(KEY_SESSION_TOKEN)
                .remove(KEY_SESSION_LAST_ACTIVE)
                .apply();
    }
}
