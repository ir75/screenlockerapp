package com.screenlocker.poc;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/** Persistent app state: password hash, schedule, lockout counters, quick-lock
 * text, and every other setting — the single SharedPreferences-backed store
 * all other classes read and write through. */
public class SettingsStore {
    private static final String PREFS = "screenlocker_settings";

    private static final String KEY_PASSWORD_HASH = "password_hash";
    private static final String KEY_PASSWORD_SALT = "password_salt";
    private static final String KEY_SETUP_CODE = "setup_code";
    private static final String KEY_FAILED_ATTEMPTS = "failed_attempts";
    private static final String KEY_LOCKOUT_UNTIL = "lockout_until";
    private static final String KEY_LOCKOUT_STAGE = "lockout_stage";
    private static final String KEY_QUICK_LOCK_TEXT = "quick_lock_text";
    private static final String KEY_SCHEDULE_LOCK_TEXT = "schedule_lock_text";
    private static final String KEY_SCHEDULE_LOCK_TEMPLATES = "schedule_lock_templates";
    private static final String KEY_DISABLED_ALL = "disabled_all";
    private static final String KEY_WEBSERVER_DISABLED = "webserver_disabled";
    private static final String KEY_SESSION_TOKEN = "session_token";
    private static final String KEY_SESSION_LAST_ACTIVE = "session_last_active";
    private static final String KEY_CSRF_TOKEN = "csrf_token";

    // Schedule (per-day keys below use these as a prefix + dayIndex)
    private static final String KEY_SCHED_RESTRICTED_PREFIX = "sched_restricted_";
    private static final String KEY_SCHED_START_PREFIX = "sched_start_";
    private static final String KEY_SCHED_END_PREFIX = "sched_end_";
    private static final String KEY_BONUS_UNTIL = "bonus_until";
    private static final String KEY_FORCED_LOCK = "forced_lock";
    private static final String KEY_FORCED_LOCK_UNTIL = "forced_lock_until";

    private static final String KEY_MATH_LOCKOUT_UNTIL = "math_lockout_until";

    private static final String KEY_RECOVERY_EMAIL = "recovery_email";
    private static final String KEY_EMAIL_API_KEY = "email_api_key";

    private static final String KEY_EMAIL_CODE = "email_code";
    private static final String KEY_EMAIL_CODE_EXPIRY = "email_code_expiry";
    private static final String KEY_EMAIL_CODE_ATTEMPTS = "email_code_attempts";
    private static final String KEY_EMAIL_CODE_LAST_SENT = "email_code_last_sent";

    private static final String KEY_SECRET_RECOVERY_PASSWORD_HASH = "secret_recovery_password_hash";
    private static final String KEY_SECRET_RECOVERY_PASSWORD_SALT = "secret_recovery_password_salt";

    private static final String KEY_LOCK_BG_COLOR = "lock_bg_color";
    private static final String KEY_LOCK_TEXT_COLOR = "lock_text_color";
    private static final String KEY_LOCK_FONT = "lock_font";
    private static final String KEY_APP_ICON = "app_icon";
    private static final String KEY_USAGE_TRACKING_ENABLED = "usage_tracking_enabled";
    private static final String KEY_USAGE_API_TOKEN = "usage_api_token";
    private static final String KEY_SCREEN_ON_SINCE = "screen_on_since";
    private static final String KEY_USAGE_SECONDS_TODAY = "usage_seconds_today";
    private static final String KEY_USAGE_DAY_EPOCH = "usage_day_epoch";

    private static final String KEY_QUICK_LOCK_TEMPLATES = "quick_lock_templates";
    private static final String KEY_LOCK_LANGUAGE = "lock_language";
    private static final String KEY_CHILD_AGE = "child_age";
    private static final String KEY_PENDING_EMAILS = "pending_emails";
    private static final String KEY_TOUR_SEEN = "tour_seen";

    private static final String KEY_OTA_UPDATES_ENABLED = "ota_updates_enabled";
    private static final String KEY_UPDATE_TOKEN = "update_token";
    private static final String KEY_UPDATE_TOKEN_EXPIRY = "update_token_expiry";
    private static final String KEY_UPDATE_TOKEN_LAST_SENT = "update_token_last_sent";

    private static final String KEY_MDNS_ENABLED = "mdns_enabled";
    private static final String KEY_MDNS_HOSTNAME = "mdns_hostname";

    private final Context context;
    private final SharedPreferences prefs;
    private volatile SharedPreferences secretPrefs;

    public SettingsStore(Context context) {
        this.context = context.getApplicationContext();
        prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Lazy: most SettingsStore instances (schedule checks, lock enforcement,
     * every unit test) never touch a secret, and constructing the encrypted
     * store costs an AndroidKeyStore round-trip — not worth paying on every
     * SettingsStore() call just in case. Also means pure-logic unit tests
     * (ScheduleCheckerTest etc.) work fine under Robolectric, which has no
     * real AndroidKeyStore to back MasterKey generation. */
    private SharedPreferences secretPrefs() {
        if (secretPrefs == null) {
            synchronized (this) {
                if (secretPrefs == null) {
                    SecretStore secretStore = new SecretStore(context);
                    migrateLegacySecretsIfNeeded(secretStore);
                    secretPrefs = secretStore.prefs();
                }
            }
        }
        return secretPrefs;
    }

    /** One-time move of secrets that used to live in plain SharedPreferences
     * (P2 #15) into the encrypted store, so an already-configured real
     * device doesn't silently lose its Resend API key / pending emails /
     * OTA token on upgrade. No-op once each key has been migrated. */
    private void migrateLegacySecretsIfNeeded(SecretStore secretStore) {
        secretStore.migrateStringFromLegacy(prefs, KEY_EMAIL_API_KEY);
        secretStore.migrateStringFromLegacy(prefs, KEY_EMAIL_CODE);
        secretStore.migrateLongFromLegacy(prefs, KEY_EMAIL_CODE_EXPIRY);
        secretStore.migrateIntFromLegacy(prefs, KEY_EMAIL_CODE_ATTEMPTS);
        secretStore.migrateLongFromLegacy(prefs, KEY_EMAIL_CODE_LAST_SENT);
        secretStore.migrateStringFromLegacy(prefs, KEY_PENDING_EMAILS);
        secretStore.migrateStringFromLegacy(prefs, KEY_UPDATE_TOKEN);
        secretStore.migrateLongFromLegacy(prefs, KEY_UPDATE_TOKEN_EXPIRY);
        secretStore.migrateLongFromLegacy(prefs, KEY_UPDATE_TOKEN_LAST_SENT);
    }

    public boolean isPasswordSet() {
        return prefs.contains(KEY_PASSWORD_HASH);
    }

    /**
     * One-time code (P2 #20/2.6) shown on the tablet's own screen during
     * first-time setup and required on the /setup form — otherwise whoever
     * is first to open the tablet's IP on the Wi-Fi network (not necessarily
     * the parent) gets to set the admin password. Generated once per setup
     * cycle; a fresh factoryReset() clears it along with everything else, so
     * the next setup gets its own new code.
     */
    public String getSetupCode() {
        return prefs.getString(KEY_SETUP_CODE, null);
    }

    public void setSetupCode(String code) {
        prefs.edit().putString(KEY_SETUP_CODE, code).apply();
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

    /** First entry of the current lock language's "standard" template array
     * — used as the default for quick-lock/schedule-lock text and as the
     * seed for their template lists, so a parent who hasn't touched any of
     * this yet sees it in the language they already picked, not a fixed
     * English default (AdminHandlers.handleLanguage swaps these again on a
     * later language change, matched by array position). */
    private String standardTemplate(int arrayResId, int index) {
        return Localization.localizedContext(context).getResources().getStringArray(arrayResId)[index];
    }

    private String joinedStandardTemplates(int arrayResId) {
        return String.join("\n", Localization.localizedContext(context).getResources().getStringArray(arrayResId));
    }

    public String getQuickLockText() {
        return prefs.getString(KEY_QUICK_LOCK_TEXT, standardTemplate(R.array.quick_lock_standard_templates, 0));
    }

    public void setQuickLockText(String text) {
        prefs.edit().putString(KEY_QUICK_LOCK_TEXT, text).apply();
    }

    /**
     * Message shown on the lock screen for a plain schedule-based lock (not
     * a forced/quick lock, which uses getQuickLockText() instead) — a
     * parent-editable counterpart to the old hardcoded, per-language
     * R.string.lock_header ("LOCKED"/"ЗАБЛОКИРОВАНО"/"BLOQUEADO").
     */
    public String getScheduleLockText() {
        return prefs.getString(KEY_SCHEDULE_LOCK_TEXT, standardTemplate(R.array.schedule_lock_standard_templates, 0));
    }

    public void setScheduleLockText(String text) {
        prefs.edit().putString(KEY_SCHEDULE_LOCK_TEXT, text).apply();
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
        return prefs.getBoolean(KEY_SCHED_RESTRICTED_PREFIX + dayIndex, false);
    }

    public int getDayStartMinutes(int dayIndex) {
        return prefs.getInt(KEY_SCHED_START_PREFIX + dayIndex, 8 * 60);
    }

    public int getDayEndMinutes(int dayIndex) {
        return prefs.getInt(KEY_SCHED_END_PREFIX + dayIndex, 20 * 60);
    }

    public void setDaySchedule(int dayIndex, boolean restricted, int startMinutes, int endMinutes) {
        prefs.edit()
                .putBoolean(KEY_SCHED_RESTRICTED_PREFIX + dayIndex, restricted)
                .putInt(KEY_SCHED_START_PREFIX + dayIndex, startMinutes)
                .putInt(KEY_SCHED_END_PREFIX + dayIndex, endMinutes)
                .apply();
    }

    public long getBonusUntil() {
        return prefs.getLong(KEY_BONUS_UNTIL, 0);
    }

    public void setBonusUntil(long millis) {
        prefs.edit().putLong(KEY_BONUS_UNTIL, millis).apply();
    }

    /**
     * Quick lock (spec 3.3). By default has no timer of its own — it holds
     * until the schedule's next allowed window. Optionally paired with
     * forcedLockUntil (below) for a timed lock that releases itself after a
     * set number of minutes instead, at which point ScheduleEnforcer clears
     * both flags automatically.
     */
    public boolean isForcedLock() {
        return prefs.getBoolean(KEY_FORCED_LOCK, false);
    }

    public void setForcedLock(boolean forced) {
        prefs.edit().putBoolean(KEY_FORCED_LOCK, forced).apply();
    }

    /** 0 = no timer (lock holds until the next scheduled boundary, as before). */
    public long getForcedLockUntil() {
        return prefs.getLong(KEY_FORCED_LOCK_UNTIL, 0);
    }

    public void setForcedLockUntil(long millis) {
        prefs.edit().putLong(KEY_FORCED_LOCK_UNTIL, millis).apply();
    }

    // ---- Recovery flow (spec 4.3) ----

    public long getMathLockoutUntil() {
        return prefs.getLong(KEY_MATH_LOCKOUT_UNTIL, 0);
    }

    public void setMathLockoutUntil(long millis) {
        prefs.edit().putLong(KEY_MATH_LOCKOUT_UNTIL, millis).apply();
    }

    // ---- Email via Resend API (spec 5: sending-scoped API key, sends to self) ----

    public String getRecoveryEmail() {
        return prefs.getString(KEY_RECOVERY_EMAIL, null);
    }

    public String getEmailApiKey() {
        return secretPrefs().getString(KEY_EMAIL_API_KEY, null);
    }

    public void setEmailCredentials(String email, String apiKey) {
        prefs.edit().putString(KEY_RECOVERY_EMAIL, email).apply();
        secretPrefs().edit().putString(KEY_EMAIL_API_KEY, apiKey).apply();
    }

    public boolean isEmailConfigured() {
        return getRecoveryEmail() != null && getEmailApiKey() != null;
    }

    // ---- 4-digit email recovery code (spec 4.1) ----

    public String getEmailCode() {
        return secretPrefs().getString(KEY_EMAIL_CODE, null);
    }

    public long getEmailCodeExpiry() {
        return secretPrefs().getLong(KEY_EMAIL_CODE_EXPIRY, 0);
    }

    public int getEmailCodeAttempts() {
        return secretPrefs().getInt(KEY_EMAIL_CODE_ATTEMPTS, 0);
    }

    public long getEmailCodeLastSent() {
        return secretPrefs().getLong(KEY_EMAIL_CODE_LAST_SENT, 0);
    }

    public void setEmailCode(String code, long expiryMillis) {
        secretPrefs().edit()
                .putString(KEY_EMAIL_CODE, code)
                .putLong(KEY_EMAIL_CODE_EXPIRY, expiryMillis)
                .putInt(KEY_EMAIL_CODE_ATTEMPTS, 0)
                .putLong(KEY_EMAIL_CODE_LAST_SENT, System.currentTimeMillis())
                .apply();
    }

    public void setEmailCodeAttempts(int n) {
        secretPrefs().edit().putInt(KEY_EMAIL_CODE_ATTEMPTS, n).apply();
    }

    public void clearEmailCode() {
        secretPrefs().edit().remove(KEY_EMAIL_CODE).putLong(KEY_EMAIL_CODE_EXPIRY, 0).apply();
    }

    // ---- Secret recovery password, offline-delivered via email (spec 4.2) ----
    // Stored hashed exactly like the main admin password (P2 #15) — the only
    // plaintext copy is the one emailed to the parent, never one sitting on
    // the tablet itself.

    public boolean hasSecretRecoveryPassword() {
        return prefs.contains(KEY_SECRET_RECOVERY_PASSWORD_HASH);
    }

    public String getSecretRecoveryPasswordHash() {
        return prefs.getString(KEY_SECRET_RECOVERY_PASSWORD_HASH, null);
    }

    public String getSecretRecoveryPasswordSalt() {
        return prefs.getString(KEY_SECRET_RECOVERY_PASSWORD_SALT, null);
    }

    public void setSecretRecoveryPasswordHash(String hash, String salt) {
        prefs.edit()
                .putString(KEY_SECRET_RECOVERY_PASSWORD_HASH, hash)
                .putString(KEY_SECRET_RECOVERY_PASSWORD_SALT, salt)
                .apply();
    }

    // ---- Lock screen appearance: text/colors/font (spec 3.4) ----

    public int getLockBgColor() {
        return prefs.getInt(KEY_LOCK_BG_COLOR, android.graphics.Color.BLACK);
    }

    public int getLockTextColor() {
        return prefs.getInt(KEY_LOCK_TEXT_COLOR, android.graphics.Color.WHITE);
    }

    /** One of "default" / "sans" / "serif" / "monospace". */
    public String getLockFont() {
        return prefs.getString(KEY_LOCK_FONT, "default");
    }

    public void setLockAppearance(int bgColor, int textColor, String font) {
        prefs.edit()
                .putInt(KEY_LOCK_BG_COLOR, bgColor)
                .putInt(KEY_LOCK_TEXT_COLOR, textColor)
                .putString(KEY_LOCK_FONT, font)
                .apply();
    }

    /** One of IconManager.ICON_KEYS ("default" / "red" / "green" / "purple" /
     * "orange") — which pre-baked launcher icon activity-alias is enabled. */
    public String getAppIcon() {
        return prefs.getString(KEY_APP_ICON, "default");
    }

    public void setAppIcon(String icon) {
        prefs.edit().putString(KEY_APP_ICON, icon).apply();
    }

    // ---- Usage tracking (screen-on time, for a Home Assistant integration) ----
    // Deliberately "screen on", not UsageStatsManager's "user interacted" —
    // that's what was asked for (passively watching counts), and it avoids an
    // extra permission the parent would have to grant through Settings.
    // Off by default; GET /api/usage answers only while enabled, which is also
    // the dashboard's own kill switch for the whole feature.

    public boolean isUsageTrackingEnabled() {
        return prefs.getBoolean(KEY_USAGE_TRACKING_ENABLED, false);
    }

    public void setUsageTrackingEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_USAGE_TRACKING_ENABLED, enabled).apply();
    }

    /** Generated on first use, not at setup — most tablets will never turn
     * this on, so there's no reason to mint a token nobody asked for. */
    public String getUsageApiToken() {
        String token = prefs.getString(KEY_USAGE_API_TOKEN, null);
        if (token == null) {
            token = randomHexToken();
            prefs.edit().putString(KEY_USAGE_API_TOKEN, token).apply();
        }
        return token;
    }

    public void regenerateUsageApiToken() {
        prefs.edit().putString(KEY_USAGE_API_TOKEN, randomHexToken()).apply();
    }

    private String randomHexToken() {
        byte[] bytes = new byte[24];
        new java.security.SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** ScreenStateReceiver calls this on ACTION_SCREEN_ON. */
    public void recordScreenOn(long nowMillis) {
        prefs.edit().putLong(KEY_SCREEN_ON_SINCE, nowMillis).apply();
    }

    /** ScreenStateReceiver calls this on ACTION_SCREEN_OFF — folds the
     * just-finished on-interval into today's total before clearing the
     * open-interval marker. */
    public void recordScreenOff(long nowMillis) {
        long since = prefs.getLong(KEY_SCREEN_ON_SINCE, 0);
        if (since > 0 && nowMillis > since) {
            addUsageSeconds((nowMillis - since) / 1000, nowMillis);
        }
        prefs.edit().putLong(KEY_SCREEN_ON_SINCE, 0).apply();
    }

    public boolean isScreenOnRightNow() {
        return prefs.getLong(KEY_SCREEN_ON_SINCE, 0) > 0;
    }

    /** Seconds the screen has been on today, including whatever's left of an
     * interval still in progress right now — safe to call repeatedly (e.g.
     * Home Assistant polling) since it only rolls the day over, never double
     * counts a closed interval. */
    public long getUsageSecondsToday(long nowMillis) {
        rolloverDayIfNeeded(nowMillis);
        long total = prefs.getLong(KEY_USAGE_SECONDS_TODAY, 0);
        long since = prefs.getLong(KEY_SCREEN_ON_SINCE, 0);
        if (since > 0 && nowMillis > since) {
            total += (nowMillis - since) / 1000;
        }
        return total;
    }

    private void addUsageSeconds(long seconds, long nowMillis) {
        rolloverDayIfNeeded(nowMillis);
        long total = prefs.getLong(KEY_USAGE_SECONDS_TODAY, 0) + seconds;
        prefs.edit().putLong(KEY_USAGE_SECONDS_TODAY, total).apply();
    }

    /** Resets the accumulator exactly once per local calendar day — driven
     * entirely by the nowMillis callers already pass in, not a background
     * timer, so a day with the screen never touched just never rolls over
     * (nothing to reset) and this stays trivially testable. */
    private void rolloverDayIfNeeded(long nowMillis) {
        long today = java.time.Instant.ofEpochMilli(nowMillis)
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
                .toEpochDay();
        long storedDay = prefs.getLong(KEY_USAGE_DAY_EPOCH, Long.MIN_VALUE);
        if (storedDay != today) {
            prefs.edit()
                    .putLong(KEY_USAGE_DAY_EPOCH, today)
                    .putLong(KEY_USAGE_SECONDS_TODAY, 0)
                    .apply();
        }
    }

    // ---- Saved quick-lock templates (spec 3.3), separate from the one-off text ----

    public List<String> getQuickLockTemplates() {
        String raw = prefs.getString(KEY_QUICK_LOCK_TEMPLATES, joinedStandardTemplates(R.array.quick_lock_standard_templates));
        List<String> list = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty()) list.add(t);
        }
        return list;
    }

    public void setQuickLockTemplates(List<String> templates) {
        prefs.edit().putString(KEY_QUICK_LOCK_TEMPLATES, String.join("\n", templates)).apply();
    }

    // ---- Saved schedule-lock message templates, mirrors quick-lock templates above ----

    public List<String> getScheduleLockTemplates() {
        String raw = prefs.getString(KEY_SCHEDULE_LOCK_TEMPLATES, joinedStandardTemplates(R.array.schedule_lock_standard_templates));
        List<String> list = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty()) list.add(t);
        }
        return list;
    }

    public void setScheduleLockTemplates(List<String> templates) {
        prefs.edit().putString(KEY_SCHEDULE_LOCK_TEMPLATES, String.join("\n", templates)).apply();
    }

    // ---- Lock screen language (spec 3.7): "ru" / "en" / "pt", manually chosen ----

    public String getLockLanguage() {
        return prefs.getString(KEY_LOCK_LANGUAGE, "ru");
    }

    public void setLockLanguage(String lang) {
        prefs.edit().putString(KEY_LOCK_LANGUAGE, lang).apply();
    }

    // ---- Child's age, drives math-challenge difficulty (spec 4.3) ----

    public int getChildAge() {
        return prefs.getInt(KEY_CHILD_AGE, MathDifficulty.DEFAULT_AGE);
    }

    public void setChildAge(int age) {
        prefs.edit().putInt(KEY_CHILD_AGE, age).apply();
    }

    // ---- Pending email queue (spec 4.1-4.3: retry once connectivity returns) ----

    public JSONArray getPendingEmails() {
        try {
            return new JSONArray(secretPrefs().getString(KEY_PENDING_EMAILS, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    public void setPendingEmails(JSONArray emails) {
        secretPrefs().edit().putString(KEY_PENDING_EMAILS, emails.toString()).apply();
    }

    // ---- Factory reset: wipe this app's own settings only (not Device Admin/overlay OS grants) ----

    public void factoryReset() {
        prefs.edit().clear().apply();
        secretPrefs().edit().clear().apply();
    }

    // ---- First-run illustrated tour: shown once, skippable ----

    public boolean isTourSeen() {
        return prefs.getBoolean(KEY_TOUR_SEEN, false);
    }

    public void setTourSeen(boolean seen) {
        prefs.edit().putBoolean(KEY_TOUR_SEEN, seen).apply();
    }

    // ---- OTA app updates (developer feature): off by default, gated by a
    // one-time emailed token on top of the admin session (see AdminWebServer
    // /update*). ----

    public boolean isOtaUpdatesEnabled() {
        return prefs.getBoolean(KEY_OTA_UPDATES_ENABLED, false);
    }

    public void setOtaUpdatesEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_OTA_UPDATES_ENABLED, enabled).apply();
    }

    public String getUpdateToken() {
        return secretPrefs().getString(KEY_UPDATE_TOKEN, null);
    }

    public long getUpdateTokenExpiry() {
        return secretPrefs().getLong(KEY_UPDATE_TOKEN_EXPIRY, 0);
    }

    public long getUpdateTokenLastSent() {
        return secretPrefs().getLong(KEY_UPDATE_TOKEN_LAST_SENT, 0);
    }

    public void setUpdateToken(String token, long expiryMillis) {
        secretPrefs().edit()
                .putString(KEY_UPDATE_TOKEN, token)
                .putLong(KEY_UPDATE_TOKEN_EXPIRY, expiryMillis)
                .putLong(KEY_UPDATE_TOKEN_LAST_SENT, System.currentTimeMillis())
                .apply();
    }

    public void clearUpdateToken() {
        secretPrefs().edit().remove(KEY_UPDATE_TOKEN).remove(KEY_UPDATE_TOKEN_EXPIRY).apply();
    }

    // ---- mDNS (spec 3.11): off by default, lets the web panel be reached as
    // <hostname>.local instead of a raw IP. ----

    public boolean isMdnsEnabled() {
        return prefs.getBoolean(KEY_MDNS_ENABLED, false);
    }

    public void setMdnsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_MDNS_ENABLED, enabled).apply();
    }

    public String getMdnsHostname() {
        return prefs.getString(KEY_MDNS_HOSTNAME, "screenlocker");
    }

    public void setMdnsHostname(String hostname) {
        prefs.edit().putString(KEY_MDNS_HOSTNAME, hostname).apply();
    }
}
