package com.screenlocker.poc;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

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
    private static final String KEY_WEBSERVER_DISABLED = "webserver_disabled";
    private static final String KEY_SESSION_TOKEN = "session_token";
    private static final String KEY_SESSION_LAST_ACTIVE = "session_last_active";
    private static final String KEY_CSRF_TOKEN = "csrf_token";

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

    // ---- 3.9: web admin panel network access on/off, independent of 3.8 ----

    public boolean isWebServerDisabled() {
        return prefs.getBoolean(KEY_WEBSERVER_DISABLED, false);
    }

    public void setWebServerDisabled(boolean disabled) {
        prefs.edit().putBoolean(KEY_WEBSERVER_DISABLED, disabled).apply();
    }

    public String getSessionToken() {
        return prefs.getString(KEY_SESSION_TOKEN, null);
    }

    public long getSessionLastActive() {
        return prefs.getLong(KEY_SESSION_LAST_ACTIVE, 0);
    }

    public String getCsrfToken() {
        return prefs.getString(KEY_CSRF_TOKEN, null);
    }

    /** csrfToken is generated once per login alongside the session token
     * itself (spec/P1 #9: a per-form CSRF token, not just the SameSite
     * cookie, so every state-changing admin action is covered even if a
     * browser's SameSite handling is ever downgraded or bypassed). */
    public void setSession(String token, String csrfToken, long lastActiveMillis) {
        prefs.edit()
                .putString(KEY_SESSION_TOKEN, token)
                .putString(KEY_CSRF_TOKEN, csrfToken)
                .putLong(KEY_SESSION_LAST_ACTIVE, lastActiveMillis)
                .apply();
    }

    public void touchSession(long nowMillis) {
        prefs.edit().putLong(KEY_SESSION_LAST_ACTIVE, nowMillis).apply();
    }

    public void clearSession() {
        prefs.edit()
                .remove(KEY_SESSION_TOKEN)
                .remove(KEY_CSRF_TOKEN)
                .remove(KEY_SESSION_LAST_ACTIVE)
                .apply();
    }

    // ---- Schedule (spec 3.1) ----
    // Days indexed 0-6 matching java.util.Calendar.DAY_OF_WEEK - 1
    // (0 = Sunday ... 6 = Saturday). A day with "restricted=false" has no
    // lock window at all (always allowed) — that's the default until the
    // parent sets up a schedule, so a fresh install doesn't start locking
    // on its own.

    public boolean isDayRestricted(int dayIndex) {
        return prefs.getBoolean("sched_restricted_" + dayIndex, false);
    }

    public int getDayStartMinutes(int dayIndex) {
        return prefs.getInt("sched_start_" + dayIndex, 8 * 60);
    }

    public int getDayEndMinutes(int dayIndex) {
        return prefs.getInt("sched_end_" + dayIndex, 20 * 60);
    }

    public void setDaySchedule(int dayIndex, boolean restricted, int startMinutes, int endMinutes) {
        prefs.edit()
                .putBoolean("sched_restricted_" + dayIndex, restricted)
                .putInt("sched_start_" + dayIndex, startMinutes)
                .putInt("sched_end_" + dayIndex, endMinutes)
                .apply();
    }

    public long getBonusUntil() {
        return prefs.getLong("bonus_until", 0);
    }

    public void setBonusUntil(long millis) {
        prefs.edit().putLong("bonus_until", millis).apply();
    }

    /**
     * Quick lock (spec 3.3). By default has no timer of its own — it holds
     * until the schedule's next allowed window. Optionally paired with
     * forcedLockUntil (below) for a timed lock that releases itself after a
     * set number of minutes instead, at which point ScheduleEnforcer clears
     * both flags automatically.
     */
    public boolean isForcedLock() {
        return prefs.getBoolean("forced_lock", false);
    }

    public void setForcedLock(boolean forced) {
        prefs.edit().putBoolean("forced_lock", forced).apply();
    }

    /** 0 = no timer (lock holds until the next scheduled boundary, as before). */
    public long getForcedLockUntil() {
        return prefs.getLong("forced_lock_until", 0);
    }

    public void setForcedLockUntil(long millis) {
        prefs.edit().putLong("forced_lock_until", millis).apply();
    }

    // ---- Recovery flow (spec 4.3) ----

    public long getMathLockoutUntil() {
        return prefs.getLong("math_lockout_until", 0);
    }

    public void setMathLockoutUntil(long millis) {
        prefs.edit().putLong("math_lockout_until", millis).apply();
    }

    // ---- Email via Resend API (spec 5: sending-scoped API key, sends to self) ----

    public String getRecoveryEmail() {
        return prefs.getString("recovery_email", null);
    }

    public String getEmailApiKey() {
        return prefs.getString("email_api_key", null);
    }

    public void setEmailCredentials(String email, String apiKey) {
        prefs.edit()
                .putString("recovery_email", email)
                .putString("email_api_key", apiKey)
                .apply();
    }

    public boolean isEmailConfigured() {
        return getRecoveryEmail() != null && getEmailApiKey() != null;
    }

    // ---- 4-digit email recovery code (spec 4.1) ----

    public String getEmailCode() {
        return prefs.getString("email_code", null);
    }

    public long getEmailCodeExpiry() {
        return prefs.getLong("email_code_expiry", 0);
    }

    public int getEmailCodeAttempts() {
        return prefs.getInt("email_code_attempts", 0);
    }

    public long getEmailCodeLastSent() {
        return prefs.getLong("email_code_last_sent", 0);
    }

    public void setEmailCode(String code, long expiryMillis) {
        prefs.edit()
                .putString("email_code", code)
                .putLong("email_code_expiry", expiryMillis)
                .putInt("email_code_attempts", 0)
                .putLong("email_code_last_sent", System.currentTimeMillis())
                .apply();
    }

    public void setEmailCodeAttempts(int n) {
        prefs.edit().putInt("email_code_attempts", n).apply();
    }

    public void clearEmailCode() {
        prefs.edit().remove("email_code").putLong("email_code_expiry", 0).apply();
    }

    // ---- Secret recovery password, offline-delivered via email (spec 4.2) ----

    public String getSecretRecoveryPassword() {
        return prefs.getString("secret_recovery_password", null);
    }

    public void setSecretRecoveryPassword(String password) {
        prefs.edit().putString("secret_recovery_password", password).apply();
    }

    // ---- Lock screen appearance: text/colors/font (spec 3.4) ----

    public int getLockBgColor() {
        return prefs.getInt("lock_bg_color", android.graphics.Color.BLACK);
    }

    public int getLockTextColor() {
        return prefs.getInt("lock_text_color", android.graphics.Color.WHITE);
    }

    /** One of "default" / "sans" / "serif" / "monospace". */
    public String getLockFont() {
        return prefs.getString("lock_font", "default");
    }

    public void setLockAppearance(int bgColor, int textColor, String font) {
        prefs.edit()
                .putInt("lock_bg_color", bgColor)
                .putInt("lock_text_color", textColor)
                .putString("lock_font", font)
                .apply();
    }

    // ---- Saved quick-lock templates (spec 3.3), separate from the one-off text ----

    public List<String> getQuickLockTemplates() {
        String raw = prefs.getString("quick_lock_templates", "Time to sleep\nHomework time");
        List<String> list = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty()) list.add(t);
        }
        return list;
    }

    public void setQuickLockTemplates(List<String> templates) {
        prefs.edit().putString("quick_lock_templates", String.join("\n", templates)).apply();
    }

    // ---- Lock screen language (spec 3.7): "ru" / "en" / "pt", manually chosen ----

    public String getLockLanguage() {
        return prefs.getString("lock_language", "ru");
    }

    public void setLockLanguage(String lang) {
        prefs.edit().putString("lock_language", lang).apply();
    }

    // ---- Child's age, drives math-challenge difficulty (spec 4.3) ----

    public int getChildAge() {
        return prefs.getInt("child_age", 8);
    }

    public void setChildAge(int age) {
        prefs.edit().putInt("child_age", age).apply();
    }

    // ---- Pending email queue (spec 4.1-4.3: retry once connectivity returns) ----

    public JSONArray getPendingEmails() {
        try {
            return new JSONArray(prefs.getString("pending_emails", "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    public void setPendingEmails(JSONArray emails) {
        prefs.edit().putString("pending_emails", emails.toString()).apply();
    }

    // ---- Factory reset: wipe this app's own settings only (not Device Admin/overlay OS grants) ----

    public void factoryReset() {
        prefs.edit().clear().apply();
    }

    // ---- First-run illustrated tour: shown once, skippable ----

    public boolean isTourSeen() {
        return prefs.getBoolean("tour_seen", false);
    }

    public void setTourSeen(boolean seen) {
        prefs.edit().putBoolean("tour_seen", seen).apply();
    }

    // ---- OTA app updates (developer feature): off by default, gated by a
    // one-time emailed token on top of the admin session (see AdminWebServer
    // /update*). ----

    public boolean isOtaUpdatesEnabled() {
        return prefs.getBoolean("ota_updates_enabled", false);
    }

    public void setOtaUpdatesEnabled(boolean enabled) {
        prefs.edit().putBoolean("ota_updates_enabled", enabled).apply();
    }

    public String getUpdateToken() {
        return prefs.getString("update_token", null);
    }

    public long getUpdateTokenExpiry() {
        return prefs.getLong("update_token_expiry", 0);
    }

    public long getUpdateTokenLastSent() {
        return prefs.getLong("update_token_last_sent", 0);
    }

    public void setUpdateToken(String token, long expiryMillis) {
        prefs.edit()
                .putString("update_token", token)
                .putLong("update_token_expiry", expiryMillis)
                .putLong("update_token_last_sent", System.currentTimeMillis())
                .apply();
    }

    public void clearUpdateToken() {
        prefs.edit().remove("update_token").remove("update_token_expiry").apply();
    }

    // ---- mDNS (spec 3.11): off by default, lets the web panel be reached as
    // <hostname>.local instead of a raw IP. ----

    public boolean isMdnsEnabled() {
        return prefs.getBoolean("mdns_enabled", false);
    }

    public void setMdnsEnabled(boolean enabled) {
        prefs.edit().putBoolean("mdns_enabled", enabled).apply();
    }

    public String getMdnsHostname() {
        return prefs.getString("mdns_hostname", "screenlocker");
    }

    public void setMdnsHostname(String hostname) {
        prefs.edit().putString("mdns_hostname", hostname).apply();
    }
}
