package com.screenlocker.poc;

import android.content.Context;
import android.util.Log;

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
 *
 * This class owns only routing: auth/CSRF gating and the route table (P2
 * #16 — it used to also hold every request handler and HTML template inline,
 * which had grown to 1300+ lines mixing three different concerns). Request
 * handling lives in {@link AdminHandlers}, HTML page building in
 * {@link AdminTemplates}.
 */
public class AdminWebServer extends NanoHTTPD {
    private static final String TAG = "AdminWebServer";
    static final String COOKIE_NAME = "sl_session";
    private static final long SESSION_IDLE_TIMEOUT_MS = 30 * 60 * 1000L;

    private final SettingsStore store;
    private final AdminTemplates templates;
    private final AdminHandlers handlers;

    public AdminWebServer(Context context, String bindIp, int port) {
        super(bindIp, port);
        Context appContext = context.getApplicationContext();
        this.store = new SettingsStore(context);
        this.templates = new AdminTemplates(appContext, store);
        this.handlers = new AdminHandlers(appContext, store, templates);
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
    // /api/usage is also public: it's polled by Home Assistant, not a
    // logged-in browser, and is gated by its own long-lived token
    // (handleUsageApi) instead of the admin session/CSRF machinery below.
    private static final java.util.Set<String> PUBLIC_ROUTES = new java.util.HashSet<>(java.util.Arrays.asList(
            "/login", "/forgot-password", "/forgot-password/request-code",
            "/forgot-password/reset", "/logout", "/api/usage"));

    @Override
    public Response serve(IHTTPSession session) {
        String uri = session.getUri();
        Method method = session.getMethod();
        try {
            Map<String, String> params = parseParams(session);

            if (!store.isPasswordSet()) {
                if (uri.equals("/setup") && method == Method.POST) return handlers.handleSetup(params);
                if (!uri.equals("/setup")) return redirect("/setup");
                return page(templates.setupPageHtml(null));
            }

            boolean authed = isAuthed(session);
            boolean requiresAuth = !PUBLIC_ROUTES.contains(uri);

            if (requiresAuth && !authed) return redirect("/login");

            // Sliding session: any authenticated page view or action keeps
            // the session alive, not just loading the dashboard — otherwise
            // time spent reading/editing a page that isn't "/" (e.g. filling
            // in all 7 days on /schedule) doesn't count as activity, and a
            // parent gets kicked to /login on submit even though they were
            // actively using the panel the whole time. /ping is excluded
            // on purpose: it's the dashboard's own background poll (every
            // 30s) for the "Disconnected" badge, not real user activity —
            // counting it would let a forgotten, merely-open browser tab
            // keep an idle session alive forever, defeating the timeout.
            if (authed && !uri.equals("/ping")) {
                store.touchSession(System.currentTimeMillis());
            }

            // CSRF (P1 #9): every state-changing POST on an authenticated
            // route must carry the token minted at login — a defense-in-depth
            // check independent of the session cookie's SameSite attribute
            // (Lax, not Strict — some iOS browsers were dropping the cookie
            // on top-level navigation under Strict, kicking the parent back
            // to /login mid-session), so a forged cross-site POST is still
            // rejected even though SameSite alone no longer blocks it.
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
                    if (method == Method.POST) return handlers.handleLogin(params);
                    if (authed) return redirect("/");
                    return page(templates.loginPageHtml(null));
                case "/forgot-password":
                    return page(templates.forgotPasswordHtml(null, null));
                case "/forgot-password/request-code":
                    if (method == Method.POST) return handlers.handleRequestCode();
                    break;
                case "/forgot-password/reset":
                    if (method == Method.POST) return handlers.handleForgotPasswordReset(params);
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
                    return page(templates.dashboardHtml());
                case "/ping":
                    // Polled every 30s by the dashboard's own JS (fetch) to
                    // show a "Disconnected" badge if the tablet drops off the
                    // network mid-session — deliberately tiny, no HTML page
                    // or session-state work beyond the auth/session check
                    // already done above.
                    return newFixedLengthResponse(Response.Status.OK, "text/plain", "OK");
                case "/api/usage":
                    return handlers.handleUsageApi(params, session.getHeaders().get("authorization"));
                case "/usage-tracking/toggle":
                    if (method == Method.POST) return handlers.handleUsageTrackingToggle(params);
                    break;
                case "/usage-tracking/regenerate-token":
                    if (method == Method.POST) return handlers.handleUsageTokenRegenerate();
                    break;
                case "/quicklock":
                    if (method == Method.POST) return handlers.handleQuickLock(params);
                    break;
                case "/quicklock/stop":
                    if (method == Method.POST) return handlers.handleQuickLockStop();
                    break;
                case "/disable-all":
                    if (method == Method.POST) return handlers.handleDisableAll(params);
                    break;
                case "/disable-webserver":
                    if (method == Method.POST) return handlers.handleDisableWebServer();
                    break;
                case "/schedule":
                    if (method == Method.POST) return handlers.handleScheduleSave(params);
                    return page(templates.scheduleHtml(null));
                case "/schedule/message":
                    if (method == Method.POST) return handlers.handleScheduleMessage(params);
                    break;
                case "/schedule/templates":
                    if (method == Method.POST) return handlers.handleSaveScheduleTemplates(params);
                    break;
                case "/bonus":
                    if (method == Method.POST) return handlers.handleBonus(params);
                    break;
                case "/bonus/cancel":
                    if (method == Method.POST) return handlers.handleBonusCancel();
                    break;
                case "/appearance":
                    if (method == Method.POST) return handlers.handleAppearance(params);
                    break;
                case "/icon":
                    if (method == Method.POST) return handlers.handleSetIcon(params);
                    break;
                case "/quicklock/templates":
                    if (method == Method.POST) return handlers.handleSaveTemplates(params);
                    break;
                case "/language":
                    if (method == Method.POST) return handlers.handleLanguage(params);
                    break;
                case "/child-age":
                    if (method == Method.POST) return handlers.handleChildAge(params);
                    break;
                case "/email":
                    if (method == Method.POST) return handlers.handleEmail(params);
                    break;
                case "/email/test":
                    if (method == Method.POST) return handlers.handleEmailTest(params);
                    break;
                case "/factory-reset":
                    if (method == Method.POST) return handlers.handleFactoryReset();
                    break;
                case "/ota/toggle":
                    if (method == Method.POST) return handlers.handleOtaToggle(params);
                    break;
                case "/mdns/toggle":
                    if (method == Method.POST) return handlers.handleMdnsToggle(params);
                    break;
                case "/mdns/hostname":
                    if (method == Method.POST) return handlers.handleMdnsHostname(params);
                    break;
                case "/update/request-token":
                    if (method == Method.POST) return handlers.handleRequestUpdateToken();
                    break;
                case "/update":
                    if (method == Method.PUT) return handlers.handleUpdateUpload(session);
                    break;
                case "/update/install":
                    if (method == Method.POST) return handlers.handleInstallUpdate();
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

    private boolean isAuthed(IHTTPSession session) {
        String cookie = session.getCookies().read(COOKIE_NAME);
        String token = store.getSessionToken();
        if (cookie == null || token == null || !PasswordUtil.constantTimeEquals(cookie, token)) return false;
        long lastActive = store.getSessionLastActive();
        return System.currentTimeMillis() - lastActive <= SESSION_IDLE_TIMEOUT_MS;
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

    static Response redirect(String location) {
        Response resp = newFixedLengthResponse(Response.Status.REDIRECT, "text/plain", "");
        resp.addHeader("Location", location);
        return resp;
    }

    static Response redirectClearingCookie(String location) {
        Response resp = redirect(location);
        resp.addHeader("Set-Cookie", COOKIE_NAME + "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0");
        return resp;
    }

    static Response page(String html) {
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html);
    }
}
