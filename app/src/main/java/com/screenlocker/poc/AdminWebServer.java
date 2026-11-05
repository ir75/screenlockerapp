package com.screenlocker.poc;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.security.SecureRandom;
import java.util.HashMap;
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

    private final Context context;
    private final SettingsStore store;

    public AdminWebServer(Context context, String bindIp, int port) {
        super(bindIp, port);
        this.context = context.getApplicationContext();
        this.store = new SettingsStore(context);
    }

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

            switch (uri) {
                case "/login":
                    if (method == Method.POST) return handleLogin(params);
                    if (authed) return redirect("/");
                    return page(loginPageHtml(null));
                case "/logout":
                    store.clearSession();
                    return redirectClearingCookie("/login");
                case "/":
                    if (!authed) return redirect("/login");
                    store.touchSession(System.currentTimeMillis());
                    return page(dashboardHtml());
                case "/quicklock":
                    if (!authed) return redirect("/login");
                    if (method == Method.POST) return handleQuickLock(params);
                    break;
                case "/quicklock/stop":
                    if (!authed) return redirect("/login");
                    if (method == Method.POST) return handleQuickLockStop();
                    break;
                case "/disable-all":
                    if (!authed) return redirect("/login");
                    if (method == Method.POST) return handleDisableAll(params);
                    break;
                case "/disable-webserver":
                    if (!authed) return redirect("/login");
                    if (method == Method.POST) return handleDisableWebServer();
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
        Log.i(TAG, "Password set during initial setup");
        return redirect("/login");
    }

    // ---- Login / lockout ----

    private Response handleLogin(Map<String, String> params) {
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
            store.setSession(token, now);
            Response resp = redirect("/");
            resp.addHeader("Set-Cookie", COOKIE_NAME + "=" + token + "; Path=/; HttpOnly");
            return resp;
        }

        int attempts = store.getFailedAttempts() + 1;
        if (attempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
            int stage = store.getLockoutStage() + 1;
            long durationMs = (stage <= 3 ? 5 : 30) * 60 * 1000L;
            store.setLockout(now + durationMs, stage);
            store.setFailedAttempts(0);
            // TODO: SMTP not implemented yet (spec 5) — this should email the
            // parent a break-in-attempt notice. Logging as a stand-in for now.
            Log.w(TAG, "LOCKOUT stage=" + stage + " duration=" + (durationMs / 60000) + "min "
                    + "(email notification not implemented yet — see SPEC.md)");
            long remainingSec = durationMs / 1000;
            return page(loginPageHtml("Too many failed attempts. Locked for " + (durationMs / 60000) + " minutes."));
        }
        store.setFailedAttempts(attempts);
        return page(loginPageHtml("Wrong password (" + attempts + "/" + MAX_ATTEMPTS_BEFORE_LOCKOUT + " attempts)."));
    }

    private boolean isAuthed(IHTTPSession session) {
        String cookie = session.getCookies().read(COOKIE_NAME);
        String token = store.getSessionToken();
        if (cookie == null || token == null || !cookie.equals(token)) return false;
        long lastActive = store.getSessionLastActive();
        return System.currentTimeMillis() - lastActive <= SESSION_IDLE_TIMEOUT_MS;
    }

    // ---- Dashboard actions ----

    private Response handleQuickLock(Map<String, String> params) {
        String text = params.get("text");
        if (text == null || text.trim().isEmpty()) text = store.getQuickLockText();
        store.setQuickLockText(text);

        Intent intent = new Intent(context, OverlayService.class);
        intent.putExtra(OverlayService.EXTRA_FORCED_MESSAGE, text);
        androidx.core.content.ContextCompat.startForegroundService(context, intent);
        Log.i(TAG, "Quick lock triggered from web UI, text=\"" + text + "\"");
        return redirect("/");
    }

    private Response handleQuickLockStop() {
        context.stopService(new Intent(context, OverlayService.class));
        Log.i(TAG, "Quick lock stopped from web UI");
        return redirect("/");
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
        new android.os.Handler(context.getMainLooper()).postDelayed(() ->
                context.stopService(new Intent(context, WebServerService.class)), 1000);
        return page(layout("Screen Locker — Web server disabled",
                "<div class='card'><h1>Web server disabled</h1>"
                        + "<p class='muted'>This web admin panel is now off. Re-enable it from the "
                        + "device itself (Admin panel).</p></div>"));
    }

    private Response handleDisableAll(Map<String, String> params) {
        boolean disable = "1".equals(params.get("disabled"));
        store.setDisabledAll(disable);
        if (disable) {
            context.stopService(new Intent(context, OverlayService.class));
        }
        Log.i(TAG, "Disable-all set to " + disable);
        return redirect("/");
    }

    // ---- Helpers ----

    private Map<String, String> parseParams(IHTTPSession session) throws Exception {
        Map<String, String> params = new HashMap<>(session.getParms());
        if (session.getMethod() == Method.POST) {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            params.putAll(session.getParms());
        }
        return params;
    }

    private String randomToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private Response redirect(String location) {
        Response resp = newFixedLengthResponse(Response.Status.REDIRECT, "text/plain", "");
        resp.addHeader("Location", location);
        return resp;
    }

    private Response redirectClearingCookie(String location) {
        Response resp = redirect(location);
        resp.addHeader("Set-Cookie", COOKIE_NAME + "=; Path=/; HttpOnly; Max-Age=0");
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
                + "input[type=text],input[type=password]{width:100%;padding:8px;margin:6px 0 12px;box-sizing:border-box;border:1px solid #ccc;border-radius:4px}"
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
                + "<label>Password</label><input type='password' name='password' minlength='4' required>"
                + "<label>Confirm password</label><input type='password' name='confirm' minlength='4' required>"
                + "<button type='submit'>Set password</button>"
                + "</form></div>");
    }

    private static String loginPageHtml(String error) {
        String errHtml = error != null ? "<div class='error'>" + error + "</div>" : "";
        return layout("Screen Locker — Login", "<div class='card'>"
                + "<h1>Screen Locker</h1>"
                + errHtml
                + "<form method='POST' action='/login'>"
                + "<label>Password</label><input type='password' name='password' autofocus required>"
                + "<button type='submit'>Log in</button>"
                + "</form></div>");
    }

    private String dashboardHtml() {
        String quickLockText = escapeHtml(store.getQuickLockText());
        boolean disabled = store.isDisabledAll();
        return layout("Screen Locker — Dashboard", "<div class='card'>"
                + "<h1>Screen Locker</h1>"
                + "<p class='muted'>Status: " + (disabled ? "all restrictions DISABLED" : "active") + "</p>"
                + "<form method='POST' action='/logout'><button type='submit'>Log out</button></form>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>Quick lock</h1>"
                + "<form method='POST' action='/quicklock'>"
                + "<label>Message shown on the lock screen</label>"
                + "<input type='text' name='text' value='" + quickLockText + "'>"
                + "<button type='submit'>Lock now</button>"
                + "</form>"
                + "<form method='POST' action='/quicklock/stop' style='margin-top:8px'>"
                + "<button type='submit' class='danger'>Unlock</button>"
                + "</form>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>Hand off to someone else</h1>"
                + "<p class='muted'>Disables all restrictions until you turn this back on.</p>"
                + "<form method='POST' action='/disable-all'>"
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
                + "<button type='submit' class='danger'>Disable web panel</button>"
                + "</form></div>");
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
