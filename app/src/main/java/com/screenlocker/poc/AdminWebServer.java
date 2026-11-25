package com.screenlocker.poc;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import fi.iki.elonen.NanoHTTPD;

/**
 * Local-network admin web UI. Bound to the Wi-Fi IP only (passed in by the
 * caller), English-only per spec, PBKDF2-hashed password, escalating lockout
 * on repeated failures, 30-minute idle session timeout.
 *
 * Email notifications on lockout (spec 3.6) and the 4-digit email recovery
 * code (spec 4.1) are not implemented yet — SMTP sending is a separate piece
 * of work. Lockout events are logged instead, clearly marked as a stub.
 */
public class AdminWebServer extends NanoHTTPD {
    private static final String TAG = "AdminWebServer";
    private static final String COOKIE_NAME = "sl_session";
    private static final long SESSION_IDLE_TIMEOUT_MS = 30 * 60 * 1000L;
    private static final int MAX_ATTEMPTS_BEFORE_LOCKOUT = 5;

    // NanoHTTPD runs each connection on its own thread, so concurrent requests
    // against the same SettingsStore-backed counter could otherwise race: two
    // threads read the same pre-increment count, both decide "not locked out
    // yet", and both write back the same post-increment value — silently
    // losing one of the two real failed attempts and letting an attacker who
    // fires guesses in parallel get more tries than MAX_ATTEMPTS_BEFORE_LOCKOUT
    // actually allows. These guard the two read-check-write sequences that
    // matter for throttling (not every SettingsStore call — most have no
    // concurrent caller).
    private static final Object LOGIN_LOCK = new Object();
    private static final Object EMAIL_CODE_LOCK = new Object();

    private final Context context;
    private final SettingsStore store;

    public AdminWebServer(Context context, String bindIp, int port) {
        super(bindIp, port);
        this.context = context.getApplicationContext();
        this.store = new SettingsStore(context);
    }

    // Routes reachable without an authenticated session. Everything else is
    // protected by default (deny-by-default route table — P1 #9): a new case
    // added to the switch below is automatically auth-checked unless someone
    // deliberately adds it here, instead of the previous pattern of a
    // copy-pasted `if (!authed) return redirect("/login")` at the top of
    // every case, which a new route could easily be added without.
    // /logout is listed because clearing an already-empty/foreign session is
    // harmless either way, and forcing a logout via CSRF is not a privilege
    // escalation — keeping it public preserves its existing "always safe to
    // call" behavior.
    // /update (the OTA upload) is deliberately NOT listed here — it still
    // requires an authenticated session on top of its own one-time emailed
    // token (handleUpdateUpload's X-Update-Token check). It's also naturally
    // exempt from the CSRF check below since that only applies to POST and
    // this route is PUT with a raw binary body, not a submittable HTML form.
    private static final java.util.Set<String> PUBLIC_ROUTES = new java.util.HashSet<>(java.util.Arrays.asList(
            "/login", "/forgot-password", "/forgot-password/request-code",
            "/forgot-password/reset", "/logout"));

    @Override
    public Response serve(IHTTPSession session) {
        String uri = session.getUri();
        Method method = session.getMethod();
        try {
            Map<String, String> params = parseParams(session);

            if (!store.isPasswordSet()) {
                if (uri.equals("/setup") && method == Method.POST) return handleSetup(params);
                if (!uri.equals("/setup")) return redirect("/setup");
                return page(setupPageHtml(null));
            }

            boolean authed = isAuthed(session);
            boolean requiresAuth = !PUBLIC_ROUTES.contains(uri);

            if (requiresAuth && !authed) return redirect("/login");

            // CSRF (P1 #9): every state-changing POST on an authenticated
            // route must carry the token minted at login — a defense-in-depth
            // check independent of the SameSite=Strict session cookie, so a
            // forged cross-site POST is rejected even if some browser's
            // SameSite handling is ever bypassed or downgraded.
            if (requiresAuth && method == Method.POST) {
                String csrf = params.get("csrf");
                String expected = store.getCsrfToken();
                if (expected == null || !PasswordUtil.constantTimeEquals(expected, csrf)) {
                    return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain",
                            "Invalid or expired form — reload the page and try again.");
                }
            }

            switch (uri) {
                case "/login":
                    if (method == Method.POST) return handleLogin(params);
                    if (authed) return redirect("/");
                    return page(loginPageHtml(null));
                case "/forgot-password":
                    return page(forgotPasswordHtml(null, null));
                case "/forgot-password/request-code":
                    if (method == Method.POST) return handleRequestCode();
                    break;
                case "/forgot-password/reset":
                    if (method == Method.POST) return handleForgotPasswordReset(params);
                    break;
                case "/logout":
                    // POST-only: a GET (e.g. an <img src> on a page a parent
                    // happens to open in the same browser) must not be able
                    // to trigger a state change just by loading.
                    if (method == Method.POST) {
                        store.clearSession();
                        return redirectClearingCookie("/login");
                    }
                    break;
                case "/":
                    store.touchSession(System.currentTimeMillis());
                    return page(dashboardHtml());
                case "/quicklock":
                    if (method == Method.POST) return handleQuickLock(params);
                    break;
                case "/quicklock/stop":
                    if (method == Method.POST) return handleQuickLockStop();
                    break;
                case "/disable-all":
                    if (method == Method.POST) return handleDisableAll(params);
                    break;
                case "/disable-webserver":
                    if (method == Method.POST) return handleDisableWebServer();
                    break;
                case "/schedule":
                    if (method == Method.POST) return handleScheduleSave(params);
                    return page(scheduleHtml(null));
                case "/bonus":
                    if (method == Method.POST) return handleBonus(params);
                    break;
                case "/appearance":
                    if (method == Method.POST) return handleAppearance(params);
                    break;
                case "/quicklock/templates":
                    if (method == Method.POST) return handleSaveTemplates(params);
                    break;
                case "/language":
                    if (method == Method.POST) return handleLanguage(params);
                    break;
                case "/child-age":
                    if (method == Method.POST) return handleChildAge(params);
                    break;
                case "/email":
                    if (method == Method.POST) return handleEmail(params);
                    break;
                case "/factory-reset":
                    if (method == Method.POST) return handleFactoryReset();
                    break;
                case "/ota/toggle":
                    if (method == Method.POST) return handleOtaToggle(params);
                    break;
                case "/mdns/toggle":
                    if (method == Method.POST) return handleMdnsToggle(params);
                    break;
                case "/mdns/hostname":
                    if (method == Method.POST) return handleMdnsHostname(params);
                    break;
                case "/update/request-token":
                    if (method == Method.POST) return handleRequestUpdateToken();
                    break;
                case "/update":
                    if (method == Method.PUT) return handleUpdateUpload(session);
                    break;
                case "/update/install":
                    if (method == Method.POST) return handleInstallUpdate();
                    break;
                default:
                    break;
            }
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found");
        } catch (Exception e) {
            Log.e(TAG, "serve() error", e);
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "Internal error");
        }
    }

    // ---- Setup (first run) ----

    private Response handleSetup(Map<String, String> params) {
        synchronized (LOGIN_LOCK) {
            long now = System.currentTimeMillis();
            long lockoutUntil = store.getLockoutUntil();
            if (now < lockoutUntil) {
                long remainingSec = (lockoutUntil - now) / 1000;
                return page(setupPageHtml("Too many wrong setup codes. Try again in " + remainingSec + "s."));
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
                    return page(setupPageHtml("Too many wrong setup codes. Locked for " + (durationMs / 60000) + " minutes."));
                }
                store.setFailedAttempts(attempts);
                return page(setupPageHtml("Wrong setup code — check the tablet's own screen."));
            }
            store.resetLockout();
        }

        String password = params.get("password");
        String confirm = params.get("confirm");
        if (password == null || password.length() < 4) {
            return page(setupPageHtml("Password must be at least 4 characters."));
        }
        if (!password.equals(confirm)) {
            return page(setupPageHtml("Passwords do not match."));
        }
        String salt = PasswordUtil.randomSalt();
        store.setPassword(PasswordUtil.hash(password, salt), salt);
        store.setSetupCode(null);
        Log.i(TAG, "Password set during initial setup");

        String lang = params.get("lang");
        if (lang != null && (lang.equals("ru") || lang.equals("en") || lang.equals("pt"))) {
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
        return redirect("/login");
    }

    // ---- Login / lockout ----

    private Response handleLogin(Map<String, String> params) {
        synchronized (LOGIN_LOCK) {
            long now = System.currentTimeMillis();
            long lockoutUntil = store.getLockoutUntil();
            if (now < lockoutUntil) {
                long remainingSec = (lockoutUntil - now) / 1000;
                return page(loginPageHtml("Too many failed attempts. Try again in " + remainingSec + "s."));
            }

            String password = params.get("password");
            boolean ok = password != null
                    && PasswordUtil.verify(password, store.getPasswordSalt(), store.getPasswordHash());

            if (ok) {
                store.resetLockout();
                String token = randomToken();
                store.setSession(token, randomToken(), now);
                Response resp = redirect("/");
                resp.addHeader("Set-Cookie", COOKIE_NAME + "=" + token + "; Path=/; HttpOnly; SameSite=Strict");
                return resp;
            }

            int attempts = store.getFailedAttempts() + 1;
            if (attempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
                int stage = store.getLockoutStage() + 1;
                long durationMs = (stage <= 3 ? 5 : 30) * 60 * 1000L;
                store.setLockout(now + durationMs, stage);
                store.setFailedAttempts(0);
                Log.w(TAG, "LOCKOUT stage=" + stage + " duration=" + (durationMs / 60000) + "min");
                EmailSender.sendAsync(context, "Suspicious login attempts on the web admin panel",
                        MAX_ATTEMPTS_BEFORE_LOCKOUT + " wrong password attempts in a row were just made on the "
                                + "Screen Locker web admin panel. Login is now locked for "
                                + (durationMs / 60000) + " minutes.\n\n"
                                + "If this wasn't you, someone on your home network may be trying to "
                                + "guess the password.",
                        (success, error) -> Log.i(TAG, "Lockout email: "
                                + (success ? "sent" : "failed (" + error + ")")));
                long remainingSec = durationMs / 1000;
                return page(loginPageHtml("Too many failed attempts. Locked for " + (durationMs / 60000) + " minutes."));
            }
            store.setFailedAttempts(attempts);
            return page(loginPageHtml("Wrong password (" + attempts + "/" + MAX_ATTEMPTS_BEFORE_LOCKOUT + " attempts)."));
        }
    }

    // ---- Forgot password (spec 4.1 4-digit code + spec 4.2 secret password) ----

    private static final long EMAIL_CODE_TTL_MS = 15 * 60_000L;
    private static final long EMAIL_CODE_RESEND_COOLDOWN_MS = 2 * 60_000L;
    private static final int MAX_EMAIL_CODE_ATTEMPTS = 5;

    private Response handleRequestCode() {
        if (!store.isEmailConfigured()) {
            return page(forgotPasswordHtml("Email isn't configured for this tablet — ask whoever "
                    + "set it up, or use the on-device recovery (gear icon on the lock screen).", null));
        }
        long sinceLast = System.currentTimeMillis() - store.getEmailCodeLastSent();
        if (sinceLast < EMAIL_CODE_RESEND_COOLDOWN_MS) {
            long waitSec = (EMAIL_CODE_RESEND_COOLDOWN_MS - sinceLast) / 1000;
            return page(forgotPasswordHtml("Please wait " + waitSec + "s before requesting another code.", null));
        }
        String code = String.format("%04d", new SecureRandom().nextInt(10000));
        store.setEmailCode(code, System.currentTimeMillis() + EMAIL_CODE_TTL_MS);
        long ttlMinutes = EMAIL_CODE_TTL_MS / 60_000L;
        EmailSender.sendAsync(context, "Your recovery code",
                "Your 4-digit code to reset the web admin password is:\n\n" + code
                        + "\n\nIt expires in " + ttlMinutes + " minutes and allows "
                        + MAX_EMAIL_CODE_ATTEMPTS + " attempts.",
                (success, error) -> Log.i(TAG, "Recovery code email: "
                        + (success ? "sent" : "failed (" + error + ")")));
        return page(forgotPasswordHtml(null,
                "Code sent — check your email. It expires in " + ttlMinutes + " minutes."));
    }

    private Response handleForgotPasswordReset(Map<String, String> params) {
        String token = params.getOrDefault("token", "").trim();
        String newPassword = params.get("new_password");
        String confirm = params.get("confirm");

        if (newPassword == null || newPassword.length() < 4) {
            return page(forgotPasswordHtml("New password must be at least 4 characters.", null));
        }
        if (!newPassword.equals(confirm)) {
            return page(forgotPasswordHtml("Passwords do not match.", null));
        }

        boolean viaSecret = store.hasSecretRecoveryPassword()
                && PasswordUtil.verify(token, store.getSecretRecoveryPasswordSalt(),
                        store.getSecretRecoveryPasswordHash());
        boolean viaCode = false;
        if (!viaSecret) {
            synchronized (EMAIL_CODE_LOCK) {
                String code = store.getEmailCode();
                long expiry = store.getEmailCodeExpiry();
                if (code != null && System.currentTimeMillis() < expiry) {
                    if (PasswordUtil.constantTimeEquals(token, code)) {
                        viaCode = true;
                    } else {
                        int attempts = store.getEmailCodeAttempts() + 1;
                        if (attempts >= MAX_EMAIL_CODE_ATTEMPTS) {
                            store.clearEmailCode();
                            return page(forgotPasswordHtml("Too many wrong codes — request a new one.", null));
                        }
                        store.setEmailCodeAttempts(attempts);
                    }
                }
            }
        }

        if (!viaSecret && !viaCode) {
            return page(forgotPasswordHtml("That code/password is wrong or expired.", null));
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
        EmailSender.sendAsync(context, "Web admin password was reset",
                "The web admin password was just reset via the \"Forgot password\" page, using "
                        + (viaSecret ? "your secret recovery password" : "a 4-digit email code") + ".",
                (success, error) -> Log.i(TAG, "Password reset confirmation email: "
                        + (success ? "sent" : "failed (" + error + ")")));

        return redirect("/login");
    }

    private boolean isAuthed(IHTTPSession session) {
        String cookie = session.getCookies().read(COOKIE_NAME);
        String token = store.getSessionToken();
        if (cookie == null || token == null || !PasswordUtil.constantTimeEquals(cookie, token)) return false;
        long lastActive = store.getSessionLastActive();
        return System.currentTimeMillis() - lastActive <= SESSION_IDLE_TIMEOUT_MS;
    }

    // ---- Dashboard actions ----

    private Response handleQuickLock(Map<String, String> params) {
        String text = params.get("text");
        if (text == null || text.trim().isEmpty()) text = store.getQuickLockText();
        int minutes = 0;
        try {
            minutes = Integer.parseInt(params.getOrDefault("minutes", "0").trim());
        } catch (NumberFormatException ignored) {
        }
        LockController.lockNow(context, text, minutes);
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Quick lock triggered from web UI, text=\"" + text + "\", minutes=" + minutes);
        return redirect("/");
    }

    private Response handleSaveTemplates(Map<String, String> params) {
        String raw = params.getOrDefault("templates", "");
        List<String> templates = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty()) templates.add(t);
        }
        store.setQuickLockTemplates(templates);
        Log.i(TAG, "Quick lock templates updated from web UI, count=" + templates.size());
        return redirect("/");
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

    private Response handleChildAge(Map<String, String> params) {
        Integer age = parseAge(params.get("child_age"));
        if (age != null) {
            store.setChildAge(age);
            Log.i(TAG, "Child age updated from web UI: " + age);
        }
        return redirect("/");
    }

    private Response handleLanguage(Map<String, String> params) {
        String lang = params.get("lang");
        if (lang != null && (lang.equals("ru") || lang.equals("en") || lang.equals("pt"))) {
            store.setLockLanguage(lang);
            Log.i(TAG, "Lock screen language changed to " + lang);
            // Re-render an already-visible lock screen with the new language
            // immediately, instead of leaving it stale until the next lock event.
            ScheduleEnforcer.enforceNow(context);
        }
        return redirect("/");
    }

    private Response handleEmail(Map<String, String> params) {
        String email = params.get("email");
        String appPassword = params.get("app_password");
        if (email == null || email.trim().isEmpty() || appPassword == null || appPassword.trim().isEmpty()) {
            return redirect("/");
        }
        boolean wasConfigured = store.isEmailConfigured();
        store.setEmailCredentials(email.trim(), appPassword.trim());
        Log.i(TAG, "Recovery email " + (wasConfigured ? "updated" : "configured") + " from dashboard");
        if (!wasConfigured) {
            // Spec 4.2: first time email is configured, immediately send a secret recovery password.
            EmailSender.sendInitialSecretRecoveryPassword(context);
        }
        return redirect("/");
    }

    private Response handleQuickLockStop() {
        LockController.unlock(context);
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Quick lock stopped from web UI");
        return redirect("/");
    }

    private Response handleAppearance(Map<String, String> params) {
        int bg = parseHexColor(params.get("bg"), store.getLockBgColor());
        int text = parseHexColor(params.get("text"), store.getLockTextColor());
        String font = params.get("font");
        if (font == null || font.trim().isEmpty()) font = store.getLockFont();
        store.setLockAppearance(bg, text, font);
        Log.i(TAG, "Lock screen appearance updated from web UI");
        // Re-render an already-visible lock screen with the new colors/font
        // immediately, instead of leaving it stale until the next lock event.
        ScheduleEnforcer.enforceNow(context);
        return redirect("/");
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

    private static String colorToHex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    private static final String[] FONT_VALUES = {"default", "sans", "serif", "monospace"};
    private static final String[] FONT_LABELS = {"Default", "Sans", "Serif", "Monospace"};

    private static final String[] LANG_VALUES = {"ru", "en", "pt"};
    private static final String[] LANG_LABELS = {"Russian", "English", "Portuguese"};

    private static String languageOptionsHtml(String selected) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < LANG_VALUES.length; i++) {
            sb.append("<option value='").append(LANG_VALUES[i]);
            if (LANG_VALUES[i].equals(selected)) sb.append("' selected='selected");
            sb.append("'>").append(LANG_LABELS[i]).append("</option>");
        }
        return sb.toString();
    }

    private String templateOptionsHtml() {
        StringBuilder sb = new StringBuilder();
        for (String template : store.getQuickLockTemplates()) {
            String escaped = escapeHtml(template);
            sb.append("<option value='").append(escaped).append("'>").append(escaped).append("</option>");
        }
        return sb.toString();
    }

    private static String fontOptionsHtml(String selected) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < FONT_VALUES.length; i++) {
            sb.append("<option value='").append(FONT_VALUES[i]);
            if (FONT_VALUES[i].equals(selected)) sb.append("' selected='selected");
            sb.append("'>").append(FONT_LABELS[i]).append("</option>");
        }
        return sb.toString();
    }

    private Response handleScheduleSave(Map<String, String> params) {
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
                return page(scheduleHtml(DAY_NAMES[day] + ": enter both times as HH:MM.", params));
            }
            if (restricted[day] && end <= start) {
                return page(scheduleHtml(DAY_NAMES[day] + ": end time must be after start time "
                        + "(no overnight windows in this version).", params));
            }
            starts[day] = start != null ? start : 8 * 60;
            ends[day] = end != null ? end : 20 * 60;
        }
        for (int day = 0; day < 7; day++) {
            store.setDaySchedule(day, restricted[day], starts[day], ends[day]);
        }
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Schedule saved from web UI");
        return page(scheduleHtml("Schedule saved."));
    }

    private Response handleBonus(Map<String, String> params) {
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
        return redirect("/");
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
    private Response handleDisableWebServer() {
        Log.i(TAG, "Web server disabling itself (requested from dashboard)");
        store.setWebServerDisabled(true);
        new android.os.Handler(context.getMainLooper()).postDelayed(() ->
                context.stopService(new Intent(context, WebServerService.class)), 1000);
        return page(layout("Screen Locker — Web server disabled",
                "<div class='card'><h1>Web server disabled</h1>"
                        + "<p class='muted'>This web admin panel is now off. Re-enable it from the "
                        + "device itself (Admin panel).</p></div>"));
    }

    private Response handleFactoryReset() {
        Log.w(TAG, "Factory reset requested from dashboard — wiping all app settings");
        store.factoryReset();
        ScheduleEnforcer.enforceNow(context);
        return redirectClearingCookie("/setup");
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

    private static final long UPDATE_TOKEN_TTL_MS = 10 * 60_000L;
    private static final long UPDATE_TOKEN_RESEND_COOLDOWN_MS = 2 * 60_000L;
    private static final long MAX_UPDATE_UPLOAD_BYTES = 150L * 1024 * 1024;

    private Response handleOtaToggle(Map<String, String> params) {
        boolean enable = "1".equals(params.get("enabled"));
        store.setOtaUpdatesEnabled(enable);
        if (!enable) {
            // Closing the door all the way: no token or staged build left
            // lying around for whenever it gets turned back on.
            store.clearUpdateToken();
            UpdateInstaller.stagedFile(context).delete();
        }
        Log.i(TAG, "OTA updates " + (enable ? "enabled" : "disabled") + " from dashboard");
        return redirect("/");
    }

    // ---- mDNS "easier address" (spec 3.11) ----

    private Response handleMdnsToggle(Map<String, String> params) {
        boolean enable = "1".equals(params.get("enabled"));
        store.setMdnsEnabled(enable);
        String boundIp = WebServerService.getBoundIp();
        if (enable && boundIp != null) {
            MdnsAdvertiser.start(context, store.getMdnsHostname(), WebServerService.PORT, boundIp);
        } else {
            MdnsAdvertiser.stop();
        }
        Log.i(TAG, "mDNS " + (enable ? "enabled" : "disabled") + " from dashboard");
        return redirect("/");
    }

    private Response handleMdnsHostname(Map<String, String> params) {
        String sanitized = MdnsAdvertiser.sanitizeHostname(params.get("hostname"));
        store.setMdnsHostname(sanitized);
        String boundIp = WebServerService.getBoundIp();
        if (store.isMdnsEnabled() && boundIp != null) {
            MdnsAdvertiser.start(context, sanitized, WebServerService.PORT, boundIp);
        }
        Log.i(TAG, "mDNS hostname set to " + sanitized);
        return redirect("/");
    }

    private Response handleRequestUpdateToken() {
        if (!store.isOtaUpdatesEnabled() || !store.isEmailConfigured()) {
            return redirect("/");
        }
        long sinceLast = System.currentTimeMillis() - store.getUpdateTokenLastSent();
        if (sinceLast < UPDATE_TOKEN_RESEND_COOLDOWN_MS) {
            return redirect("/");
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
        String mdnsNote = mdnsAddr != null
                ? "\n(Browser-only shortcut: the dashboard is also reachable at http://" + mdnsAddr
                        + " — the curl command above still uses the IP directly, for reliability.)\n"
                : "";
        long tokenTtlMinutes = UPDATE_TOKEN_TTL_MS / 60_000L;
        EmailSender.sendAsync(context, "Your one-time app-update token",
                "Your one-time token to push a new app build to the tablet is:\n\n" + token
                        + "\n\nIt expires in " + tokenTtlMinutes + " minutes and works once. "
                        + "Steps to push and install a build:\n\n"
                        + "1. Make sure cookies.txt holds a logged-in session (curl -c cookies.txt -X POST "
                        + "http://" + (addr != null ? addr : placeholderAddr) + "/login --data-urlencode \"password=...\").\n"
                        + "2. Upload the build:\n   " + curlLine + "\n"
                        + "3. Check the SHA-256 printed back matches your local build.\n"
                        + "4. On the dashboard, click \"Install staged build now\" — then confirm the one "
                        + "install prompt that appears on the tablet itself.\n" + mdnsNote
                        + "\nIf you didn't request this, disable OTA updates from the dashboard and change "
                        + "the admin password.",
                (success, error) -> Log.i(TAG, "Update token email: "
                        + (success ? "sent" : "failed (" + error + ")")));
        Log.i(TAG, "Update token requested from dashboard");
        return redirect("/");
    }

    private Response handleUpdateUpload(IHTTPSession session) {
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
        EmailSender.sendAsync(context, "New app build uploaded",
                "A new app build (" + staged.length() + " bytes, SHA-256 " + hashHex + ") was uploaded to "
                        + "the tablet and is staged for install. If this wasn't you, disable OTA updates "
                        + "immediately from the dashboard and change the admin password.",
                (success, error) -> Log.i(TAG, "Update-upload alert email: "
                        + (success ? "sent" : "failed (" + error + ")")));

        return newFixedLengthResponse(Response.Status.OK, "text/plain",
                "Staged OK.\nsize=" + staged.length() + "\nsha256=" + hashHex
                        + "\n\nCall POST /update/install (authenticated) to trigger the installer on the tablet.");
    }

    private Response handleInstallUpdate() {
        if (!store.isOtaUpdatesEnabled()) {
            return redirect("/");
        }
        java.io.File staged = UpdateInstaller.stagedFile(context);
        if (!staged.exists()) {
            return redirect("/");
        }
        boolean launched = UpdateInstaller.launchInstall(context, staged);
        Log.i(TAG, "Install prompt " + (launched ? "triggered" : "FAILED to trigger") + " for staged build");
        EmailSender.sendAsync(context, "App update install triggered",
                "The install prompt for the staged app build was just triggered on the tablet.",
                (success, error) -> Log.i(TAG, "Update-install alert email: "
                        + (success ? "sent" : "failed (" + error + ")")));
        return redirect("/");
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private Response handleDisableAll(Map<String, String> params) {
        boolean disable = "1".equals(params.get("disabled"));
        store.setDisabledAll(disable);
        if (disable) {
            // "Disable everything" (3.8) promises to lift every restriction,
            // including an active forced/quick lock (3.3), not just the schedule.
            LockController.unlock(context);
        }
        ScheduleEnforcer.enforceNow(context);
        Log.i(TAG, "Disable-all set to " + disable);
        return redirect("/");
    }

    // ---- Helpers ----

    private Map<String, String> parseParams(IHTTPSession session) throws Exception {
        Map<String, String> params = new HashMap<>();
        collectParams(session, params);
        if (session.getMethod() == Method.POST) {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            collectParams(session, params);
        }
        return params;
    }

    /** getParms() (single-valued) is deprecated in favor of getParameters()
     * (multi-valued) — none of this app's forms use repeated field names, so
     * just take the first value of each (P2 #17). */
    private void collectParams(IHTTPSession session, Map<String, String> out) {
        for (Map.Entry<String, List<String>> entry : session.getParameters().entrySet()) {
            List<String> values = entry.getValue();
            if (!values.isEmpty()) {
                out.put(entry.getKey(), values.get(0));
            }
        }
    }

    private String randomToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return toHex(bytes);
    }

    /** Hidden field every authenticated POST form must include (P1 #9). */
    private String csrfField() {
        return "<input type='hidden' name='csrf' value='" + escapeHtml(store.getCsrfToken()) + "'>";
    }

    /** versionName from the manifest (P2 #18) — so "which build is on the
     * tablet?" doesn't require pulling it via adb. */
    private String appVersion() {
        try {
            String name = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
            return name != null ? name : "unknown";
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "unknown";
        }
    }

    private Response redirect(String location) {
        Response resp = newFixedLengthResponse(Response.Status.REDIRECT, "text/plain", "");
        resp.addHeader("Location", location);
        return resp;
    }

    private Response redirectClearingCookie(String location) {
        Response resp = redirect(location);
        resp.addHeader("Set-Cookie", COOKIE_NAME + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
        return resp;
    }

    private Response page(String html) {
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html);
    }

    // ---- HTML (plain, no JS framework, English only per spec 3.6) ----

    private static String layout(String title, String body) {
        return "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width, initial-scale=1'>"
                + "<title>" + title + "</title>"
                + "<style>"
                + "body{font-family:system-ui,sans-serif;max-width:480px;margin:40px auto;padding:0 16px;background:#f5f5f5}"
                + "h1{font-size:20px}"
                + ".card{background:#fff;border-radius:8px;padding:20px;margin-bottom:16px;box-shadow:0 1px 3px rgba(0,0,0,.1)}"
                + "input[type=text],input[type=password],select{width:100%;padding:8px;margin:6px 0 12px;box-sizing:border-box;border:1px solid #ccc;border-radius:4px}"
                + "input[type=color]{width:60px;height:36px;padding:2px;margin:6px 0 12px;border:1px solid #ccc;border-radius:4px}"
                + "button{background:#2563eb;color:#fff;border:none;padding:10px 16px;border-radius:4px;cursor:pointer;font-size:14px}"
                + "button.danger{background:#dc2626}"
                + ".error{color:#dc2626;margin-bottom:10px}"
                + ".muted{color:#666;font-size:13px}"
                + "</style></head><body>" + body + "</body></html>";
    }

    private static String setupPageHtml(String error) {
        String errHtml = error != null ? "<div class='error'>" + error + "</div>" : "";
        return layout("Screen Locker — Setup", "<div class='card'>"
                + "<h1>First-time setup</h1>"
                + "<p class='muted'>Set the password for this web admin panel.</p>"
                + errHtml
                + "<form method='POST' action='/setup'>"
                + "<label>Setup code (shown on the tablet's own screen)</label>"
                + "<input type='text' name='setup_code' inputmode='numeric' maxlength='6' required autofocus>"
                + "<label>Password</label><input type='password' name='password' minlength='4' required>"
                + "<label>Confirm password</label><input type='password' name='confirm' minlength='4' required>"
                + "<label>Lock screen language</label>"
                + "<select name='lang'>"
                + "<option value='ru' selected='selected'>Russian</option>"
                + "<option value='en'>English</option>"
                + "<option value='pt'>Portuguese</option>"
                + "</select>"
                + "<label>Child's age</label>"
                + "<input type='number' name='child_age' min='" + MathDifficulty.MIN_AGE + "' max='"
                + MathDifficulty.MAX_AGE + "' value='" + MathDifficulty.DEFAULT_AGE + "'>"
                + "<p class='muted'>Sets the difficulty of the multiplication challenge used for "
                + "on-device recovery/admin access (spec 4.3).</p>"
                + "<hr style='margin:16px 0;border:none;border-top:1px solid #eee'>"
                + "<p class='muted'>Optional but recommended — lets you recover a forgotten password "
                + "and get alerted about lockouts.</p>"
                + emailSetupInstructionsHtml()
                + "<label>Recovery email (where alerts go)</label><input type='text' name='email' placeholder='you@example.com'>"
                + "<label>Resend API key</label><input type='password' name='app_password' placeholder='re_...'>"
                + "<button type='submit'>Finish setup</button>"
                + "</form></div>");
    }

    /**
     * Step-by-step Resend API key setup, plus why it's genuinely send-only
     * when created with the right scope. Shared by the first-run setup page
     * and the dashboard's "Recovery email" card.
     */
    private static String emailSetupInstructionsHtml() {
        return "<details style='margin:10px 0 14px'>"
                + "<summary class='muted' style='cursor:pointer'>How do I set this up? (and is it safe?)</summary>"
                + "<div style='margin-top:10px;font-size:13px;color:#444;line-height:1.5'>"
                + "<ol style='padding-left:18px;margin:8px 0'>"
                + "<li>Sign up at <a href='https://resend.com' target='_blank'>resend.com</a> "
                + "with the email address above — free, no credit card.</li>"
                + "<li>Go to <strong>API Keys</strong> → Create API Key. For <em>Permission</em>, "
                + "pick <strong>\"Sending access\"</strong> (not \"Full access\") — this is what makes the "
                + "key genuinely send-only.</li>"
                + "<li>Paste the key (starts with <code>re_</code>) below.</li>"
                + "</ol>"
                + "<p>No domain or DNS setup needed — mail goes out from Resend's shared test sender, "
                + "which can only deliver to the address you signed up with. Since this app always "
                + "emails you and only you, that restriction doesn't cost anything here.</p>"
                + "<p><strong>Why this is actually send-only:</strong> unlike a Gmail app password "
                + "(which authenticates at the protocol level and could also read mail via IMAP), "
                + "a Resend key scoped to \"Sending access\" has nothing to read — there's no mailbox "
                + "behind it, only an outbound API. If it leaks, the worst case is someone sending email "
                + "as this app; they still cannot read anything.</p>"
                + "<p>Revoke the key any time from Resend's dashboard — this app just stops being able "
                + "to send until you set a new one (it queues and retries, nothing breaks).</p>"
                + "</div></details>";
    }

    private static String forgotPasswordHtml(String error, String notice) {
        String errHtml = error != null ? "<div class='error'>" + error + "</div>" : "";
        String noticeHtml = notice != null ? "<p class='muted'>" + notice + "</p>" : "";
        return layout("Screen Locker — Forgot password", "<div class='card'>"
                + "<h1>Forgot password</h1>"
                + errHtml + noticeHtml
                + "<form method='POST' action='/forgot-password/request-code'>"
                + "<button type='submit'>Email me a 4-digit code</button>"
                + "</form>"
                + "<hr style='margin:16px 0;border:none;border-top:1px solid #eee'>"
                + "<form method='POST' action='/forgot-password/reset'>"
                + "<label>4-digit code, or your secret recovery password</label>"
                + "<input type='text' name='token' required>"
                + "<label>New password</label><input type='password' name='new_password' minlength='4' required>"
                + "<label>Confirm new password</label><input type='password' name='confirm' minlength='4' required>"
                + "<button type='submit'>Reset password</button>"
                + "</form>"
                + "<p class='muted' style='margin-top:10px'><a href='/login'>&larr; Back to login</a></p>"
                + "</div>");
    }

    private static String loginPageHtml(String error) {
        String errHtml = error != null ? "<div class='error'>" + error + "</div>" : "";
        return layout("Screen Locker — Login", "<div class='card'>"
                + "<h1>Screen Locker</h1>"
                + errHtml
                + "<form method='POST' action='/login'>"
                + "<label>Password</label><input type='password' name='password' autofocus required>"
                + "<button type='submit'>Log in</button>"
                + "</form>"
                + "<p class='muted' style='margin-top:10px'><a href='/forgot-password'>Forgot password?</a></p>"
                + "</div>");
    }

    private String dashboardHtml() {
        String quickLockText = escapeHtml(store.getQuickLockText());
        boolean disabled = store.isDisabledAll();
        boolean currentlyLocked = !disabled
                && (ScheduleChecker.isLockedNow(context) || store.isForcedLock());
        long bonusUntil = store.getBonusUntil();
        String bonusLine = bonusUntil > System.currentTimeMillis()
                ? "Bonus time until " + java.time.Instant.ofEpochMilli(bonusUntil)
                        .atZone(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                : "No bonus time active";
        long forcedLockUntil = store.getForcedLockUntil();
        String quickLockLine = !store.isForcedLock() ? "No quick lock active"
                : (forcedLockUntil > System.currentTimeMillis()
                        ? "Quick lock until " + java.time.Instant.ofEpochMilli(forcedLockUntil)
                                .atZone(java.time.ZoneId.systemDefault())
                                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                        : "Quick lock active (until next scheduled time)");
        boolean mdnsEnabled = store.isMdnsEnabled();
        String mdnsAddr = WebServerService.getBoundMdnsAddress();
        boolean otaEnabled = store.isOtaUpdatesEnabled();
        java.io.File stagedUpdate = UpdateInstaller.stagedFile(context);
        boolean hasStagedUpdate = stagedUpdate.exists();
        String otaStatusLine;
        if (!otaEnabled) {
            otaStatusLine = "OTA updates: disabled";
        } else if (hasStagedUpdate) {
            otaStatusLine = "A build is staged (" + (stagedUpdate.length() / 1024) + " KB) — ready to install.";
        } else {
            long tokenExpiry = store.getUpdateTokenExpiry();
            otaStatusLine = tokenExpiry > System.currentTimeMillis()
                    ? "Token emailed — valid until " + java.time.Instant.ofEpochMilli(tokenExpiry)
                            .atZone(java.time.ZoneId.systemDefault())
                            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
                    : "No build staged, no pending token.";
        }
        return layout("Screen Locker — Dashboard", "<div class='card'>"
                + "<h1>Screen Locker</h1>"
                + "<p class='muted'>Version " + escapeHtml(appVersion()) + "</p>"
                + "<p class='muted'>Restrictions: " + (disabled ? "all DISABLED" : "active") + "</p>"
                + "<p class='muted'>Currently locked: " + (currentlyLocked ? "yes" : "no") + "</p>"
                + "<p class='muted'>" + bonusLine + "</p>"
                + "<p class='muted'>" + quickLockLine + "</p>"
                + "<form method='POST' action='/logout'><button type='submit'>Log out</button></form>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>Schedule</h1>"
                + "<p class='muted'>" + scheduleSummary() + "</p>"
                + "<a href='/schedule'><button type='button'>Edit schedule</button></a>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>Bonus time</h1>"
                + "<form method='POST' action='/bonus'>" + csrfField()
                + "<label>Extra minutes (one-off, doesn't change the schedule)</label>"
                + "<input type='text' name='minutes' value='30'>"
                + "<button type='submit'>Grant bonus time</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>Quick lock</h1>"
                + "<form method='POST' action='/quicklock'>" + csrfField()
                + "<label>Message shown on the lock screen</label>"
                + "<input type='text' name='text' id='quicklock_text' value='" + quickLockText + "'>"
                + "<label>Or pick a saved template</label>"
                + "<select onchange=\"if(this.value)document.getElementById('quicklock_text').value=this.value\">"
                + "<option value=''>-- saved templates --</option>"
                + templateOptionsHtml()
                + "</select>"
                + "<label>Duration in minutes (optional — leave blank to lock until the next scheduled time)</label>"
                + "<input type='number' name='minutes' min='0' placeholder='e.g. 15'>"
                + "<button type='submit'>Lock now</button>"
                + "</form>"
                + "<form method='POST' action='/quicklock/stop' style='margin-top:8px'>" + csrfField()
                + "<button type='submit' class='danger'>Unlock</button>"
                + "</form>"
                + "<details style='margin-top:12px'>"
                + "<summary class='muted' style='cursor:pointer'>Edit saved templates</summary>"
                + "<form method='POST' action='/quicklock/templates'>" + csrfField()
                + "<label>One per line</label>"
                + "<textarea name='templates' rows='4' style='width:100%;box-sizing:border-box;padding:8px;"
                + "border:1px solid #ccc;border-radius:4px;font-family:inherit'>"
                + escapeHtml(String.join("\n", store.getQuickLockTemplates())) + "</textarea>"
                + "<button type='submit'>Save templates</button>"
                + "</form></details>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>Lock screen appearance</h1>"
                + "<form method='POST' action='/appearance'>" + csrfField()
                + "<label>Background color</label><input type='color' name='bg' value='"
                + colorToHex(store.getLockBgColor()) + "'>"
                + "<label>Text color</label><input type='color' name='text' value='"
                + colorToHex(store.getLockTextColor()) + "'>"
                + "<label>Font</label><select name='font'>" + fontOptionsHtml(store.getLockFont()) + "</select>"
                + "<button type='submit'>Save appearance</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>Recovery math difficulty</h1>"
                + "<form method='POST' action='/child-age'>" + csrfField()
                + "<label>Child's age</label>"
                + "<input type='number' name='child_age' min='" + MathDifficulty.MIN_AGE + "' max='"
                + MathDifficulty.MAX_AGE + "' value='" + store.getChildAge() + "'>"
                + "<button type='submit'>Save</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>Lock screen language</h1>"
                + "<form method='POST' action='/language'>" + csrfField()
                + "<select name='lang'>" + languageOptionsHtml(store.getLockLanguage()) + "</select>"
                + "<button type='submit'>Save language</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>Recovery email</h1>"
                + "<p class='muted'>" + (store.isEmailConfigured()
                    ? "Currently set to " + escapeHtml(store.getRecoveryEmail()) + ". Save new details below to change it."
                    : "Not set up yet — lets you recover a forgotten password and get alerted about lockouts.") + "</p>"
                + "<form method='POST' action='/email'>" + csrfField()
                + emailSetupInstructionsHtml()
                + "<label>Recovery email (where alerts go)</label><input type='text' name='email' placeholder='you@example.com'>"
                + "<label>Resend API key</label><input type='password' name='app_password' placeholder='re_...'>"
                + "<button type='submit'>Save</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>Hand off to someone else</h1>"
                + "<p class='muted'>Disables all restrictions until you turn this back on.</p>"
                + "<form method='POST' action='/disable-all'>" + csrfField()
                + "<input type='hidden' name='disabled' value='" + (disabled ? "0" : "1") + "'>"
                + "<button type='submit' class='" + (disabled ? "" : "danger") + "'>"
                + (disabled ? "Re-enable restrictions" : "Disable everything") + "</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>Untrusted network</h1>"
                + "<p class='muted'>Turns off this web panel entirely. Restrictions/schedule keep "
                + "running — only the network admin access is removed. Re-enable from the tablet's "
                + "own Admin panel (there is no remote way back on).</p>"
                + "<form method='POST' action='/disable-webserver' "
                + "onsubmit=\"return confirm('Turn off the web panel? You will need the tablet itself to turn it back on.')\">"
                + csrfField()
                + "<button type='submit' class='danger'>Disable web panel</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>Easier address (mDNS)</h1>"
                + "<p class='muted'>Reach this panel by name instead of typing the IP address — e.g. "
                + "http://" + escapeHtml(store.getMdnsHostname()) + ".local:" + WebServerService.PORT
                + " — from any device on the same network. Off by default.</p>"
                + "<form method='POST' action='/mdns/toggle'>" + csrfField()
                + "<input type='hidden' name='enabled' value='" + (mdnsEnabled ? "0" : "1") + "'>"
                + "<button type='submit' class='" + (mdnsEnabled ? "danger" : "") + "'>"
                + (mdnsEnabled ? "Disable easier address" : "Enable easier address") + "</button>"
                + "</form>"
                + (mdnsEnabled ? ("<form method='POST' action='/mdns/hostname' style='margin-top:8px'>" + csrfField()
                        + "<label>Name</label>"
                        + "<input type='text' name='hostname' value='" + escapeHtml(store.getMdnsHostname()) + "'>"
                        + "<button type='submit'>Save name</button>"
                        + "</form>"
                        + "<p class='muted' style='margin-top:10px'>" + (mdnsAddr != null
                                ? "Currently reachable at http://" + escapeHtml(mdnsAddr)
                                : "Starting…") + "</p>") : "")
                + "</div>"
                + "<div class='card'>"
                + "<h1>App updates (developer)</h1>"
                + "<p class='muted'>Push a bugfix build without taking the tablet away from your kid. Off "
                + "by default. Even when on, pushing a build needs this login session <em>and</em> a fresh "
                + "one-time token sent to your recovery email — a leaked password alone isn't enough.</p>"
                + "<form method='POST' action='/ota/toggle'>" + csrfField()
                + "<input type='hidden' name='enabled' value='" + (otaEnabled ? "0" : "1") + "'>"
                + "<button type='submit' class='" + (otaEnabled ? "danger" : "") + "'>"
                + (otaEnabled ? "Disable OTA updates" : "Enable OTA updates") + "</button>"
                + "</form>"
                + (otaEnabled ? ("<p class='muted' style='margin-top:10px'>" + otaStatusLine + "</p>"
                        + "<form method='POST' action='/update/request-token' style='margin-top:8px'>" + csrfField()
                        + "<button type='submit'" + (store.isEmailConfigured() ? "" : " disabled") + ">"
                        + "Email me an update token</button>"
                        + "</form>"
                        + (store.isEmailConfigured() ? "" : "<p class='muted'>Set up a recovery email above first.</p>")
                        + (hasStagedUpdate
                                ? "<form method='POST' action='/update/install' style='margin-top:8px' "
                                        + "onsubmit=\"return confirm('Trigger the install prompt on the tablet now?')\">"
                                        + csrfField()
                                        + "<button type='submit'>Install staged build now</button>"
                                        + "</form>"
                                : "")
                        + "<details style='margin-top:12px'>"
                        + "<summary class='muted' style='cursor:pointer'>How do I push a build?</summary>"
                        + "<div style='margin-top:10px;font-size:13px;color:#444;line-height:1.5'>"
                        + "<ol style='padding-left:18px;margin:8px 0'>"
                        + "<li>Click \"Email me an update token\" above and check your email.</li>"
                        + "<li>From a machine logged into this dashboard (so you have the session cookie), run:"
                        + "<br><code style='word-break:break-all'>curl -T app-release.apk -H \"X-Update-Token: &lt;token&gt;\" "
                        + "-b cookies.txt http://" + escapeHtml(WebServerService.getBoundAddress()) + "/update</code></li>"
                        + "<li>Check the SHA-256 printed back matches your local build.</li>"
                        + "<li>Click \"Install staged build now\" — the install prompt appears on the tablet; "
                        + "one tap there finishes it (Android requires that regardless of how the file got there).</li>"
                        + "</ol>"
                        + (WebServerService.getBoundMdnsAddress() != null
                                ? "<p>The curl command uses the IP directly for reliability — but you can still "
                                        + "just <em>browse</em> to http://" + escapeHtml(WebServerService.getBoundMdnsAddress())
                                        + " from anywhere else on the network.</p>"
                                : "")
                        + "</div></details>") : "")
                + "</div>"
                + "<div class='card' style='border:1px dashed #dc2626'>"
                + "<h1 style='color:#dc2626'>Danger zone</h1>"
                + "<p class='muted'>Wipes every setting this app has stored — password, schedule, "
                + "templates, appearance, recovery email, everything — and returns to first-time setup. "
                + "Device Admin and overlay permissions are not affected.</p>"
                + "<form method='POST' action='/factory-reset' "
                + "onsubmit=\"return confirm('Wipe all Screen Locker settings and start over? This cannot be undone.')\">"
                + csrfField()
                + "<button type='submit' class='danger'>Factory reset</button>"
                + "</form></div>");
    }

    private static final String[] DAY_NAMES =
            {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};

    private String scheduleSummary() {
        StringBuilder sb = new StringBuilder();
        for (int day = 0; day < 7; day++) {
            if (!store.isDayRestricted(day)) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(DAY_NAMES[day].substring(0, 3)).append(' ')
                    .append(formatMinutes(store.getDayStartMinutes(day))).append('-')
                    .append(formatMinutes(store.getDayEndMinutes(day)));
        }
        return sb.length() == 0 ? "No restricted days set — screen is always available." : sb.toString();
    }

    private static String formatMinutes(int minutes) {
        return String.format("%02d:%02d", minutes / 60, minutes % 60);
    }

    private String scheduleHtml(String message) {
        return scheduleHtml(message, null);
    }

    /**
     * formParams, when present (re-rendering after a rejected submission),
     * echoes back exactly what the parent typed instead of the last-saved
     * values — so a typo doesn't also cost them having to retype everything
     * else. escapeHtml() on every value either way: these are single-quoted
     * attributes, and formParams in particular is raw, unvalidated input.
     */
    private String scheduleHtml(String message, Map<String, String> formParams) {
        StringBuilder rows = new StringBuilder();
        for (int day = 0; day < 7; day++) {
            boolean restricted = formParams != null
                    ? "1".equals(formParams.get("restricted_" + day))
                    : store.isDayRestricted(day);
            String startVal = formParams != null && formParams.get("start_" + day) != null
                    ? formParams.get("start_" + day) : formatMinutes(store.getDayStartMinutes(day));
            String endVal = formParams != null && formParams.get("end_" + day) != null
                    ? formParams.get("end_" + day) : formatMinutes(store.getDayEndMinutes(day));
            rows.append("<div style='display:flex;align-items:center;gap:8px;margin-bottom:8px'>")
                    .append("<label style='flex:1'><input type='checkbox' name='restricted_").append(day)
                    .append("' value='1'").append(restricted ? " checked" : "").append("> ")
                    .append(DAY_NAMES[day]).append("</label>")
                    .append("<input type='text' name='start_").append(day).append("' value='")
                    .append(escapeHtml(startVal)).append("' style='width:70px' pattern='\\d{1,2}:\\d{2}'>")
                    .append(" – ")
                    .append("<input type='text' name='end_").append(day).append("' value='")
                    .append(escapeHtml(endVal)).append("' style='width:70px' pattern='\\d{1,2}:\\d{2}'>")
                    .append("</div>");
        }
        String msgHtml = message != null
                ? "<" + (formParams != null ? "div class='error'" : "p class='muted'") + ">" + message
                        + (formParams != null ? "</div>" : "</p>")
                : "";
        return layout("Screen Locker — Schedule", "<div class='card'>"
                + "<h1>Allowed time per day</h1>"
                + "<p class='muted'>Unchecked days have no restriction (screen always available). "
                + "Outside the checked window, the tablet locks automatically.</p>"
                + msgHtml
                + "<form method='POST' action='/schedule'>" + csrfField()
                + rows
                + "<button type='submit' style='margin-top:8px'>Save schedule</button>"
                + "</form>"
                + "<p class='muted' style='margin-top:12px'><a href='/'>&larr; Back to dashboard</a></p>"
                + "</div>");
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        // Attribute values in this file's HTML are single-quoted ('...'), so
        // an unescaped ' lets saved text break out of the attribute and
        // inject markup/script — escape it same as the other four.
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
