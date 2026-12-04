package com.screenlocker.poc;

import static fi.iki.elonen.NanoHTTPD.newFixedLengthResponse;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Response;

/**
 * All POST/PUT request handling for the web admin panel (P2 #16 split out of
 * AdminWebServer). Kept as the log tag "AdminWebServer" so existing
 * `adb logcat | grep AdminWebServer` filters (used throughout SPEC.md's
 * device-test evidence) keep working unchanged.
 */
class AdminHandlers {
    private static final String TAG = "AdminWebServer";
    private static final int MAX_ATTEMPTS_BEFORE_LOCKOUT = 5;

    private static final long EMAIL_CODE_TTL_MS = 15 * 60_000L;
    private static final long EMAIL_CODE_RESEND_COOLDOWN_MS = 2 * 60_000L;
    private static final int MAX_EMAIL_CODE_ATTEMPTS = 5;

    private static final long UPDATE_TOKEN_TTL_MS = 10 * 60_000L;
    private static final long UPDATE_TOKEN_RESEND_COOLDOWN_MS = 2 * 60_000L;
    private static final long MAX_UPDATE_UPLOAD_BYTES = 150L * 1024 * 1024;

    // NanoHTTPD runs each connection on its own thread, so concurrent requests
    // against the same SettingsStore-backed counter could otherwise race: two
    // threads read the same pre-increment count, both decide "not locked out
    // yet", and both write back the same post-increment value — silently
    // losing one of the two real failed attempts and letting an attacker who
    // fires guesses in parallel get more tries than MAX_ATTEMPTS_BEFORE_LOCKOUT
    // actually allows. These guard the two read-check-write sequences that
    // matter for throttling (not every SettingsStore call — most have no
    // concurrent caller). One AdminHandlers instance lives for the lifetime
    // of the owning AdminWebServer, so instance fields here give the same
    // one-lock-per-server guarantee the original static fields did.
    private final Object loginLock = new Object();
    private final Object emailCodeLock = new Object();

    private final Context context;
    private final SettingsStore store;
    private final AdminTemplates templates;

    AdminHandlers(Context context, SettingsStore store, AdminTemplates templates) {
        this.context = context;
        this.store = store;
        this.templates = templates;
    }

    private String tr(int resId, Object... args) {
        return Localization.tr(context, resId, args);
    }

    // ---- Setup (first run) ----

    Response handleSetup(Map<String, String> params) {
        synchronized (loginLock) {
            long now = System.currentTimeMillis();
            long lockoutUntil = store.getLockoutUntil();
            if (now < lockoutUntil) {
                long remainingSec = (lockoutUntil - now) / 1000;
                return AdminWebServer.page(templates.setupPageHtml(tr(R.string.err_setup_code_wrong_retry, remainingSec)));
            }

            String expectedCode = store.getSetupCode();
            String enteredCode = params.get("setup_code");
            boolean codeOk = expectedCode != null
                    && PasswordUtil.constantTimeEquals(enteredCode == null ? "" : enteredCode.trim(), expectedCode);
            if (!codeOk) {
                int attempts = store.getFailedAttempts() + 1;
                if (attempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
                    int stage = store.getLockoutStage() + 1;
                    long durationMs = (stage <= 3 ? 5 : 30) * 60 * 1000L;
                    store.setLockout(now + durationMs, stage);
                    store.setFailedAttempts(0);
                    Log.w(TAG, "Setup-code LOCKOUT stage=" + stage + " duration=" + (durationMs / 60000) + "min");
                    return AdminWebServer.page(templates.setupPageHtml(tr(R.string.err_setup_code_locked, durationMs / 60000)));
                }
                store.setFailedAttempts(attempts);
                return AdminWebServer.page(templates.setupPageHtml(tr(R.string.err_setup_code_wrong)));
            }
            store.resetLockout();
        }

        String password = params.get("password");
        String confirm = params.get("confirm");
        if (password == null || password.length() < 4) {
            return AdminWebServer.page(templates.setupPageHtml(tr(R.string.err_password_too_short)));
        }
        if (!password.equals(confirm)) {
            return AdminWebServer.page(templates.setupPageHtml(tr(R.string.err_passwords_mismatch)));
        }
        String salt = PasswordUtil.randomSalt();
        store.setPassword(PasswordUtil.hash(password, salt), salt);
        store.setSetupCode(null);
        Log.i(TAG, "Password set during initial setup");

        String lang = params.get("lang");
        if (lang != null && (lang.equals("ru") || lang.equals("en") || lang.equals("pt"))) {
            String oldLang = store.getLockLanguage();
            if (!lang.equals(oldLang)) {
                migrateStandardTemplates(oldLang, lang);
            }
            store.setLockLanguage(lang);
        }

        Integer age = parseAge(params.get("child_age"));
        if (age != null) store.setChildAge(age);

        String email = params.get("email");
        String appPassword = params.get("app_password");
        if (email != null && !email.trim().isEmpty() && appPassword != null && !appPassword.trim().isEmpty()) {
            store.setEmailCredentials(email.trim(), appPassword.trim());
            EmailSender.sendInitialSecretRecoveryPassword(context);
        }
        return AdminWebServer.redirect("/login");
    }

    // ---- Login / lockout ----

    Response handleLogin(Map<String, String> params) {
        synchronized (loginLock) {
            long now = System.currentTimeMillis();
            long lockoutUntil = store.getLockoutUntil();
            if (now < lockoutUntil) {
                long remainingSec = (lockoutUntil - now) / 1000;
                return AdminWebServer.page(templates.loginPageHtml(tr(R.string.err_login_locked_retry, remainingSec)));
            }

            String password = params.get("password");
            boolean ok = password != null
                    && PasswordUtil.verify(password, store.getPasswordSalt(), store.getPasswordHash());

            if (ok) {
                store.resetLockout();
                String token = randomToken();
                store.setSession(token, randomToken(), now);
                Response resp = AdminWebServer.redirect("/");
                resp.addHeader("Set-Cookie", AdminWebServer.COOKIE_NAME + "=" + token + "; Path=/; HttpOnly; SameSite=Lax");
                return resp;
            }

            int attempts = store.getFailedAttempts() + 1;
            if (attempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
                int stage = store.getLockoutStage() + 1;
                long durationMs = (stage <= 3 ? 5 : 30) * 60 * 1000L;
                store.setLockout(now + durationMs, stage);
                store.setFailedAttempts(0);
                Log.w(TAG, "LOCKOUT stage=" + stage + " duration=" + (durationMs / 60000) + "min");
                EmailSender.sendAsync(context, tr(R.string.email_lockout_subject),
                        tr(R.string.email_lockout_body, MAX_ATTEMPTS_BEFORE_LOCKOUT, durationMs / 60000),
                        (success, error) -> Log.i(TAG, "Lockout email: "
                                + (success ? "sent" : "failed (" + error + ")")));
                return AdminWebServer.page(templates.loginPageHtml(tr(R.string.err_login_locked, durationMs / 60000)));
            }
            store.setFailedAttempts(attempts);
            return AdminWebServer.page(templates.loginPageHtml(tr(R.string.err_wrong_password, attempts, MAX_ATTEMPTS_BEFORE_LOCKOUT)));
        }
    }

    // ---- Forgot password (spec 4.1 4-digit code + spec 4.2 secret password) ----

    Response handleRequestCode() {
        if (!store.isEmailConfigured()) {
            return AdminWebServer.page(templates.forgotPasswordHtml(tr(R.string.err_email_not_configured), null));
        }
        long sinceLast = System.currentTimeMillis() - store.getEmailCodeLastSent();
        if (sinceLast < EMAIL_CODE_RESEND_COOLDOWN_MS) {
            long waitSec = (EMAIL_CODE_RESEND_COOLDOWN_MS - sinceLast) / 1000;
            return AdminWebServer.page(templates.forgotPasswordHtml(tr(R.string.err_wait_before_resend, waitSec), null));
        }
        String code = String.format("%04d", new SecureRandom().nextInt(10000));
        store.setEmailCode(code, System.currentTimeMillis() + EMAIL_CODE_TTL_MS);
        long ttlMinutes = EMAIL_CODE_TTL_MS / 60_000L;
        EmailSender.sendAsync(context, tr(R.string.email_code_subject),
                tr(R.string.email_code_body, code, ttlMinutes, MAX_EMAIL_CODE_ATTEMPTS),
                (success, error) -> Log.i(TAG, "Recovery code email: "
                        + (success ? "sent" : "failed (" + error + ")")));
        return AdminWebServer.page(templates.forgotPasswordHtml(null, tr(R.string.msg_code_sent, ttlMinutes)));
    }

    Response handleForgotPasswordReset(Map<String, String> params) {
        String token = params.getOrDefault("token", "").trim();
        String newPassword = params.get("new_password");
        String confirm = params.get("confirm");

        if (newPassword == null || newPassword.length() < 4) {
            return AdminWebServer.page(templates.forgotPasswordHtml(tr(R.string.err_new_password_too_short), null));
        }
        if (!newPassword.equals(confirm)) {
            return AdminWebServer.page(templates.forgotPasswordHtml(tr(R.string.err_passwords_mismatch), null));
        }

        boolean viaSecret = store.hasSecretRecoveryPassword()
                && PasswordUtil.verify(token, store.getSecretRecoveryPasswordSalt(),
                        store.getSecretRecoveryPasswordHash());
        boolean viaCode = false;
        if (!viaSecret) {
            synchronized (emailCodeLock) {
                String code = store.getEmailCode();
                long expiry = store.getEmailCodeExpiry();
                if (code != null && System.currentTimeMillis() < expiry) {
                    if (PasswordUtil.constantTimeEquals(token, code)) {
                        viaCode = true;
                    } else {
                        int attempts = store.getEmailCodeAttempts() + 1;
                        if (attempts >= MAX_EMAIL_CODE_ATTEMPTS) {
                            store.clearEmailCode();
                            return AdminWebServer.page(templates.forgotPasswordHtml(tr(R.string.err_too_many_wrong_codes), null));
                        }
                        store.setEmailCodeAttempts(attempts);
                    }
                }
            }
        }

        if (!viaSecret && !viaCode) {
            return AdminWebServer.page(templates.forgotPasswordHtml(tr(R.string.err_code_wrong_or_expired), null));
        }

        String salt = PasswordUtil.randomSalt();
        store.setPassword(PasswordUtil.hash(newPassword, salt), salt);
        store.clearSession();
        store.resetLockout();
        store.clearEmailCode();
        Log.i(TAG, "Password reset via " + (viaSecret ? "secret recovery password" : "4-digit email code"));

        if (viaSecret) {
            // Single-use (spec 4.2): regenerate and re-send immediately.
            EmailSender.sendInitialSecretRecoveryPassword(context);
        }
        EmailSender.sendAsync(context, tr(R.string.email_password_reset_subject),
                tr(R.string.email_password_reset_body,
                        viaSecret ? tr(R.string.email_via_secret) : tr(R.string.email_via_code)),
                (success, error) -> Log.i(TAG, "Password reset confirmation email: "
                        + (success ? "sent" : "failed (" + error + ")")));

        return AdminWebServer.redirect("/login");
    }

    // ---- Dashboard actions ----

    Response handleQuickLock(Map<String, String> params) {
        String text = params.get("text");
        if (text == null || text.trim().isEmpty()) text = store.getQuickLockText();
        String minutesParam = params.getOrDefault("minutes", "0").trim();
        String rawMinutes = "custom".equals(minutesParam)
                ? params.getOrDefault("minutes_custom", "0").trim() : minutesParam;
        int minutes = 0;
        try {
            minutes = Integer.parseInt(rawMinutes);
        } catch (NumberFormatException ignored) {
        }
        LockController.lockNow(context, text, minutes);
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Quick lock triggered from web UI, text=\"" + text + "\", minutes=" + minutes);
        return AdminWebServer.redirect("/");
    }

    Response handleSaveTemplates(Map<String, String> params) {
        String raw = params.getOrDefault("templates", "");
        List<String> templateLines = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty()) templateLines.add(t);
        }
        store.setQuickLockTemplates(templateLines);
        Log.i(TAG, "Quick lock templates updated from web UI, count=" + templateLines.size());
        return AdminWebServer.redirect("/");
    }

    /** Saves the message shown when the tablet locks itself by schedule
     * (not a forced/quick lock) — mirrors handleQuickLock's one-off text,
     * but schedule locks have no "trigger" action of their own to carry a
     * fresh text value along, so this is its own explicit Save button. */
    Response handleScheduleMessage(Map<String, String> params) {
        String text = params.get("text");
        if (text != null && !text.trim().isEmpty()) {
            store.setScheduleLockText(text.trim());
            Log.i(TAG, "Schedule lock message updated from web UI");
        }
        return AdminWebServer.redirect("/");
    }

    Response handleSaveScheduleTemplates(Map<String, String> params) {
        String raw = params.getOrDefault("templates", "");
        List<String> templateLines = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty()) templateLines.add(t);
        }
        store.setScheduleLockTemplates(templateLines);
        Log.i(TAG, "Schedule lock templates updated from web UI, count=" + templateLines.size());
        return AdminWebServer.redirect("/");
    }

    private static Integer parseAge(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            int age = Integer.parseInt(raw.trim());
            return Math.max(MathDifficulty.MIN_AGE, Math.min(age, MathDifficulty.MAX_AGE));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    Response handleChildAge(Map<String, String> params) {
        Integer age = parseAge(params.get("child_age"));
        if (age != null) {
            store.setChildAge(age);
            Log.i(TAG, "Child age updated from web UI: " + age);
        }
        return AdminWebServer.redirect("/");
    }

    Response handleLanguage(Map<String, String> params) {
        String lang = params.get("lang");
        if (lang != null && (lang.equals("ru") || lang.equals("en") || lang.equals("pt"))) {
            String oldLang = store.getLockLanguage();
            if (!lang.equals(oldLang)) {
                migrateStandardTemplates(oldLang, lang);
            }
            store.setLockLanguage(lang);
            Log.i(TAG, "Lock screen language changed to " + lang);
            // Re-render an already-visible lock screen with the new language
            // immediately, instead of leaving it stale until the next lock event.
            ScheduleEnforcer.enforceNow(context);
        }
        return AdminWebServer.redirect("/");
    }

    /**
     * On a language change, swap any quick-lock/schedule-lock text or saved
     * template that matches one of the OLD language's "standard" built-in
     * templates (by position) to the same position in the NEW language's
     * set. A parent's own custom-typed templates (anything not matching)
     * are left untouched. Without this, switching the lock-screen language
     * would leave the quick-lock/schedule-lock text and template list in
     * the old language, which is jarring since everything else on the lock
     * screen just switched.
     */
    private void migrateStandardTemplates(String oldLang, String newLang) {
        List<String> oldQuick = standardTemplates(oldLang, R.array.quick_lock_standard_templates);
        List<String> newQuick = standardTemplates(newLang, R.array.quick_lock_standard_templates);
        store.setQuickLockText(migrateValue(store.getQuickLockText(), oldQuick, newQuick));
        store.setQuickLockTemplates(migrateList(store.getQuickLockTemplates(), oldQuick, newQuick));

        List<String> oldSchedule = standardTemplates(oldLang, R.array.schedule_lock_standard_templates);
        List<String> newSchedule = standardTemplates(newLang, R.array.schedule_lock_standard_templates);
        store.setScheduleLockText(migrateValue(store.getScheduleLockText(), oldSchedule, newSchedule));
        store.setScheduleLockTemplates(migrateList(store.getScheduleLockTemplates(), oldSchedule, newSchedule));
    }

    private List<String> standardTemplates(String lang, int arrayResId) {
        return java.util.Arrays.asList(
                Localization.contextForLanguage(context, lang).getResources().getStringArray(arrayResId));
    }

    private static String migrateValue(String current, List<String> oldStandard, List<String> newStandard) {
        int idx = oldStandard.indexOf(current);
        return (idx >= 0 && idx < newStandard.size()) ? newStandard.get(idx) : current;
    }

    private static List<String> migrateList(List<String> current, List<String> oldStandard, List<String> newStandard) {
        List<String> result = new ArrayList<>();
        for (String t : current) {
            result.add(migrateValue(t, oldStandard, newStandard));
        }
        return result;
    }

    Response handleEmail(Map<String, String> params) {
        String email = params.get("email");
        String appPassword = params.get("app_password");
        if (email == null || email.trim().isEmpty() || appPassword == null || appPassword.trim().isEmpty()) {
            return AdminWebServer.redirect("/");
        }
        boolean wasConfigured = store.isEmailConfigured();
        store.setEmailCredentials(email.trim(), appPassword.trim());
        Log.i(TAG, "Recovery email " + (wasConfigured ? "updated" : "configured") + " from dashboard");
        if (!wasConfigured) {
            // Spec 4.2: first time email is configured, immediately send a secret recovery password.
            EmailSender.sendInitialSecretRecoveryPassword(context);
        }
        return AdminWebServer.redirect("/");
    }

    /**
     * "Send test email" button on the dashboard's Recovery email card — tests
     * whatever email/key are currently typed into the form, not necessarily
     * what's already saved (the API key field is never pre-filled, same as
     * the Save button next to it), so a parent can verify a new key works
     * before committing to it. Blocks this request's own thread for the
     * duration of one Resend API call (NanoHTTPD gives each connection its
     * own thread, so this doesn't stall anyone else).
     */
    Response handleEmailTest(Map<String, String> params) {
        // The API key field is never pre-filled in the form (write-only, same
        // as the Save button next to it), so leaving either field blank here
        // means "use what's already saved" rather than "test nothing" — a
        // parent who just wants to re-check an existing configuration
        // shouldn't have to go dig up and retype the Resend key again.
        String formEmail = params.get("email");
        String email = (formEmail != null && !formEmail.trim().isEmpty())
                ? formEmail.trim() : store.getRecoveryEmail();
        String formApiKey = params.get("app_password");
        String apiKey = (formApiKey != null && !formApiKey.trim().isEmpty())
                ? formApiKey.trim() : store.getEmailApiKey();

        if (email == null || email.trim().isEmpty() || apiKey == null || apiKey.trim().isEmpty()) {
            return AdminWebServer.page(templates.emailTestResultHtml(false, tr(R.string.err_email_test_missing)));
        }
        try {
            EmailSender.sendTestEmailSync(context, email, apiKey);
            Log.i(TAG, "Test email sent successfully");
            return AdminWebServer.page(templates.emailTestResultHtml(true, tr(R.string.msg_test_email_sent, email)));
        } catch (Exception e) {
            Log.w(TAG, "Test email failed", e);
            return AdminWebServer.page(templates.emailTestResultHtml(false, tr(R.string.err_test_email_failed, e.getMessage())));
        }
    }

    Response handleQuickLockStop() {
        LockController.unlockOverridingSchedule(context);
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Quick lock stopped from web UI");
        return AdminWebServer.redirect("/");
    }

    Response handleAppearance(Map<String, String> params) {
        int bg = parseHexColor(params.get("bg"), store.getLockBgColor());
        int text = parseHexColor(params.get("text"), store.getLockTextColor());
        String font = params.get("font");
        if (font == null || font.trim().isEmpty()) font = store.getLockFont();
        store.setLockAppearance(bg, text, font);
        Log.i(TAG, "Lock screen appearance updated from web UI");
        // Re-render an already-visible lock screen with the new colors/font
        // immediately, instead of leaving it stale until the next lock event.
        ScheduleEnforcer.enforceNow(context);
        return AdminWebServer.redirect("/");
    }

    Response handleSetIcon(Map<String, String> params) {
        String icon = params.get("icon");
        if (IconManager.isValidKey(icon)) {
            IconManager.setIcon(context, icon);
            store.setAppIcon(icon);
            Log.i(TAG, "App icon changed from web UI: " + icon);
        }
        return AdminWebServer.redirect("/");
    }

    private static int parseHexColor(String hex, int fallback) {
        if (hex == null) return fallback;
        hex = hex.trim();
        if (hex.startsWith("#")) hex = hex.substring(1);
        try {
            return 0xFF000000 | Integer.parseInt(hex, 16);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    Response handleScheduleSave(Map<String, String> params) {
        // Validate everything before saving anything — a typo on one day
        // shouldn't half-apply the rest, and silently reinterpreting bad
        // input (previously: unparseable -> 08:00/20:00, end<=start -> end
        // = start, locking the whole day) hid real mistakes instead of
        // catching them (see SPEC review section 3).
        boolean[] restricted = new boolean[7];
        int[] starts = new int[7];
        int[] ends = new int[7];
        for (int day = 0; day < 7; day++) {
            restricted[day] = "1".equals(params.get("restricted_" + day));
            Integer start = parseMinutesStrict(params.get("start_" + day));
            Integer end = parseMinutesStrict(params.get("end_" + day));
            if (restricted[day] && (start == null || end == null)) {
                return AdminWebServer.page(templates.scheduleHtml(
                        tr(R.string.web_schedule_day_time_error, templates.dayName(day)), params));
            }
            if (restricted[day] && end <= start) {
                return AdminWebServer.page(templates.scheduleHtml(
                        tr(R.string.web_schedule_day_order_error, templates.dayName(day)), params));
            }
            starts[day] = start != null ? start : 8 * 60;
            ends[day] = end != null ? end : 20 * 60;
        }
        for (int day = 0; day < 7; day++) {
            store.setDaySchedule(day, restricted[day], starts[day], ends[day]);
        }
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Schedule saved from web UI");
        return AdminWebServer.page(templates.scheduleHtml(tr(R.string.web_schedule_saved)));
    }

    Response handleBonus(Map<String, String> params) {
        int minutes = 0;
        try {
            minutes = Integer.parseInt(params.getOrDefault("minutes", "0"));
        } catch (NumberFormatException ignored) {
        }
        minutes = Math.max(0, Math.min(minutes, 24 * 60));
        store.setBonusUntil(System.currentTimeMillis() + minutes * 60_000L);
        if (minutes > 0) {
            // Bonus time means "let them in right now" — release an active
            // forced/quick lock (3.3) too, not just the schedule.
            LockController.unlock(context);
        }
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Bonus time granted: " + minutes + " minutes");
        return AdminWebServer.redirect("/");
    }

    /** "Cancel bonus time" button next to the countdown — lets a parent take
     * back bonus time granted by mistake instead of waiting it out. Does NOT
     * release an active forced/quick lock (unlike granting bonus time) — the
     * two actions aren't symmetric: granting bonus explicitly means "let them
     * in right now", but canceling it should just restore whatever would be
     * true without the bonus (schedule lock if currently outside the allowed
     * window), not silently clear an unrelated quick lock. */
    Response handleBonusCancel() {
        store.setBonusUntil(0);
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Bonus time canceled from web UI");
        return AdminWebServer.redirect("/");
    }

    /** Null means "not a valid HH:MM" — caller decides whether that's an
     * error worth rejecting or a safe default to fall back to. */
    private static Integer parseMinutesStrict(String hhmm) {
        if (hhmm == null || !hhmm.matches("\\d{1,2}:\\d{2}")) return null;
        String[] parts = hhmm.split(":");
        int h = Integer.parseInt(parts[0]);
        int m = Integer.parseInt(parts[1]);
        if (h < 0 || h > 23 || m < 0 || m > 59) return null;
        return h * 60 + m;
    }

    /**
     * Turns off the web server itself (spec 3.9) — for a hostile/untrusted
     * network. The service stop is async, so this request finishes writing
     * its response before the server actually goes down. Re-enabling it
     * requires physical access to the tablet (local Admin panel, spec 4.3) —
     * there is no remote way back on by design.
     */
    Response handleDisableWebServer() {
        Log.i(TAG, "Web server disabling itself (requested from dashboard)");
        store.setWebServerDisabled(true);
        new android.os.Handler(context.getMainLooper()).postDelayed(() ->
                context.stopService(new android.content.Intent(context, WebServerService.class)), 1000);
        return AdminWebServer.page(templates.webServerDisabledHtml());
    }

    Response handleFactoryReset() {
        Log.w(TAG, "Factory reset requested from dashboard — wiping all app settings");
        store.factoryReset();
        ScheduleEnforcer.enforceNow(context);
        return AdminWebServer.redirectClearingCookie("/setup");
    }

    // ---- OTA app updates (developer feature) ----
    //
    // Off by default (must be explicitly enabled on the dashboard) and, even
    // when enabled, pushing a build needs TWO things the login password alone
    // doesn't give you: an authenticated session AND a fresh one-time token
    // that's only ever delivered by email — so a stolen/guessed admin
    // password alone can't push a build. The install step itself is still
    // backstopped by Android's own APK signature check (an update must be
    // signed with the same key as what's installed) — though that backstop
    // is only as strong as the signing key behind it; a debug-signed build
    // shares the common SDK debug key, so this really matters for a
    // release-signed build with a private keystore, not for debug testing.

    Response handleOtaToggle(Map<String, String> params) {
        boolean enable = "1".equals(params.get("enabled"));
        store.setOtaUpdatesEnabled(enable);
        if (!enable) {
            // Closing the door all the way: no token or staged build left
            // lying around for whenever it gets turned back on.
            store.clearUpdateToken();
            UpdateInstaller.stagedFile(context).delete();
        }
        Log.i(TAG, "OTA updates " + (enable ? "enabled" : "disabled") + " from dashboard");
        return AdminWebServer.redirect("/");
    }

    // ---- mDNS "easier address" (spec 3.11) ----

    Response handleMdnsToggle(Map<String, String> params) {
        boolean enable = "1".equals(params.get("enabled"));
        store.setMdnsEnabled(enable);
        String boundIp = WebServerService.getBoundIp();
        if (enable && boundIp != null) {
            MdnsAdvertiser.start(context, store.getMdnsHostname(), WebServerService.PORT, boundIp);
        } else {
            MdnsAdvertiser.stop();
        }
        Log.i(TAG, "mDNS " + (enable ? "enabled" : "disabled") + " from dashboard");
        return AdminWebServer.redirect("/");
    }

    Response handleMdnsHostname(Map<String, String> params) {
        String sanitized = MdnsAdvertiser.sanitizeHostname(params.get("hostname"));
        store.setMdnsHostname(sanitized);
        String boundIp = WebServerService.getBoundIp();
        if (store.isMdnsEnabled() && boundIp != null) {
            MdnsAdvertiser.start(context, sanitized, WebServerService.PORT, boundIp);
        }
        Log.i(TAG, "mDNS hostname set to " + sanitized);
        return AdminWebServer.redirect("/");
    }

    // ---- Usage tracking (screen-on time, for a Home Assistant integration) ----

    Response handleUsageTrackingToggle(Map<String, String> params) {
        boolean enable = "1".equals(params.get("enabled"));
        store.setUsageTrackingEnabled(enable);
        Intent serviceIntent = new Intent(context, UsageTrackingService.class);
        if (enable) {
            ContextCompat.startForegroundService(context, serviceIntent);
        } else {
            context.stopService(serviceIntent);
        }
        Log.i(TAG, "Usage tracking " + (enable ? "enabled" : "disabled") + " from dashboard");
        return AdminWebServer.redirect("/");
    }

    Response handleUsageTokenRegenerate() {
        store.regenerateUsageApiToken();
        Log.i(TAG, "Usage API token regenerated from dashboard");
        return AdminWebServer.redirect("/");
    }

    /** No session/cookie involved on purpose — this is meant to be polled by
     * Home Assistant's REST sensor, not a browser with a logged-in parent.
     * Authenticated by its own long-lived token instead (query param or
     * Authorization header), checked here rather than in the route table
     * since it's the opposite of every other route: public by default,
     * closed unless the token matches. */
    Response handleUsageApi(Map<String, String> params, String authHeader) {
        if (!store.isUsageTrackingEnabled()) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found");
        }

        String provided = params.get("token");
        if (provided == null && authHeader != null && authHeader.startsWith("Bearer ")) {
            provided = authHeader.substring("Bearer ".length());
        }
        String expected = store.getUsageApiToken();
        if (provided == null || !PasswordUtil.constantTimeEquals(expected, provided)) {
            return newFixedLengthResponse(Response.Status.UNAUTHORIZED, "text/plain", "Unauthorized");
        }

        long now = System.currentTimeMillis();
        String json = "{\"screen_on\":" + store.isScreenOnRightNow()
                + ",\"seconds_today\":" + store.getUsageSecondsToday(now)
                + ",\"updated_at\":" + now + "}";
        return newFixedLengthResponse(Response.Status.OK, "application/json", json);
    }

    Response handleRequestUpdateToken() {
        if (!store.isOtaUpdatesEnabled() || !store.isEmailConfigured()) {
            return AdminWebServer.redirect("/");
        }
        long sinceLast = System.currentTimeMillis() - store.getUpdateTokenLastSent();
        if (sinceLast < UPDATE_TOKEN_RESEND_COOLDOWN_MS) {
            return AdminWebServer.redirect("/");
        }
        String token = randomToken();
        store.setUpdateToken(token, System.currentTimeMillis() + UPDATE_TOKEN_TTL_MS);
        String addr = WebServerService.getBoundAddress();
        String mdnsAddr = WebServerService.getBoundMdnsAddress();
        // The upload command always uses the raw IP, not the mDNS name — curl
        // on the sender's machine shouldn't depend on local-network mDNS
        // resolution actually being set up there too.
        String placeholderAddr = "<tablet-ip>:" + WebServerService.PORT;
        String curlLine = addr != null
                ? "curl -T your-build.apk -H \"X-Update-Token: " + token + "\" -b cookies.txt http://" + addr + "/update"
                : "curl -T your-build.apk -H \"X-Update-Token: " + token + "\" -b cookies.txt http://" + placeholderAddr + "/update";
        String mdnsNote = mdnsAddr != null ? tr(R.string.email_update_token_mdns_note, mdnsAddr) : "";
        long tokenTtlMinutes = UPDATE_TOKEN_TTL_MS / 60_000L;
        EmailSender.sendAsync(context, tr(R.string.email_update_token_subject),
                tr(R.string.email_update_token_body, token, tokenTtlMinutes,
                        (addr != null ? addr : placeholderAddr), curlLine, mdnsNote),
                (success, error) -> Log.i(TAG, "Update token email: "
                        + (success ? "sent" : "failed (" + error + ")")));
        Log.i(TAG, "Update token requested from dashboard");
        return AdminWebServer.redirect("/");
    }

    Response handleUpdateUpload(IHTTPSession session) {
        if (!store.isOtaUpdatesEnabled()) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain",
                    "OTA updates are disabled. Enable them from the dashboard first.");
        }
        String providedToken = session.getHeaders().get("x-update-token");
        String expectedToken = store.getUpdateToken();
        boolean tokenOk = expectedToken != null
                && System.currentTimeMillis() <= store.getUpdateTokenExpiry()
                && providedToken != null
                && PasswordUtil.constantTimeEquals(providedToken.trim(), expectedToken);
        if (!tokenOk) {
            Log.w(TAG, "Update upload rejected: missing, wrong, or expired token");
            return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain",
                    "Missing, wrong, or expired update token. Request a fresh one from the dashboard.");
        }
        // Invalidate immediately, before touching the body — one-time means
        // one-time even if the upload below fails partway through.
        store.clearUpdateToken();

        long contentLength;
        try {
            contentLength = Long.parseLong(session.getHeaders().get("content-length"));
        } catch (Exception e) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "Missing Content-Length.");
        }
        if (contentLength <= 0 || contentLength > MAX_UPDATE_UPLOAD_BYTES) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain",
                    "Upload size must be between 1 byte and " + (MAX_UPDATE_UPLOAD_BYTES / (1024 * 1024)) + " MB.");
        }

        java.io.File staging = new java.io.File(context.getFilesDir(), "staged_update.apk.part");
        java.security.MessageDigest sha256;
        try {
            sha256 = java.security.MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "Internal error");
        }

        try (java.io.InputStream in = session.getInputStream();
             java.io.OutputStream out = new java.io.FileOutputStream(staging)) {
            byte[] buf = new byte[8192];
            long remaining = contentLength;
            boolean first = true;
            while (remaining > 0) {
                int read = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                if (read < 0) break;
                if (first) {
                    // APK files are ZIPs — reject anything that doesn't even
                    // start with the ZIP local-file-header magic bytes.
                    if (read < 4 || buf[0] != 0x50 || buf[1] != 0x4B || buf[2] != 0x03 || buf[3] != 0x04) {
                        staging.delete();
                        return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain",
                                "That doesn't look like a valid APK file.");
                    }
                    first = false;
                }
                out.write(buf, 0, read);
                sha256.update(buf, 0, read);
                remaining -= read;
            }
            if (remaining > 0) {
                staging.delete();
                return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "Upload was cut short.");
            }
        } catch (Exception e) {
            staging.delete();
            Log.e(TAG, "Update upload failed", e);
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "Upload failed.");
        }

        java.io.File staged = UpdateInstaller.stagedFile(context);
        staged.delete();
        staging.renameTo(staged);
        String hashHex = toHex(sha256.digest());

        Log.i(TAG, "New build staged: " + staged.length() + " bytes, sha256=" + hashHex);
        EmailSender.sendAsync(context, tr(R.string.email_build_uploaded_subject),
                tr(R.string.email_build_uploaded_body, staged.length(), hashHex),
                (success, error) -> Log.i(TAG, "Update-upload alert email: "
                        + (success ? "sent" : "failed (" + error + ")")));

        return newFixedLengthResponse(Response.Status.OK, "text/plain",
                "Staged OK.\nsize=" + staged.length() + "\nsha256=" + hashHex
                        + "\n\nCall POST /update/install (authenticated) to trigger the installer on the tablet.");
    }

    Response handleInstallUpdate() {
        if (!store.isOtaUpdatesEnabled()) {
            return AdminWebServer.redirect("/");
        }
        java.io.File staged = UpdateInstaller.stagedFile(context);
        if (!staged.exists()) {
            return AdminWebServer.redirect("/");
        }
        boolean launched = UpdateInstaller.launchInstall(context, staged);
        Log.i(TAG, "Install prompt " + (launched ? "triggered" : "FAILED to trigger") + " for staged build");
        EmailSender.sendAsync(context, tr(R.string.email_install_triggered_subject),
                tr(R.string.email_install_triggered_body),
                (success, error) -> Log.i(TAG, "Update-install alert email: "
                        + (success ? "sent" : "failed (" + error + ")")));
        return AdminWebServer.redirect("/");
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    Response handleDisableAll(Map<String, String> params) {
        boolean disable = "1".equals(params.get("disabled"));
        store.setDisabledAll(disable);
        if (disable) {
            // "Disable everything" (3.8) promises to lift every restriction,
            // including an active forced/quick lock (3.3), not just the schedule.
            LockController.unlock(context);
        }
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Disable-all set to " + disable);
        return AdminWebServer.redirect("/");
    }

    private String randomToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return toHex(bytes);
    }
}
