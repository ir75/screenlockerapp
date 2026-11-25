package com.screenlocker.poc;

import android.content.Context;

import java.util.Map;

/**
 * All HTML page building for the web admin panel (P2 #16 split out of
 * AdminWebServer, which had grown into one 1300-line file mixing routing,
 * request handling, and string-built HTML). Pure string builders — no
 * NanoHTTPD types here; AdminWebServer/AdminHandlers wrap the returned HTML
 * into a Response via their own page()/redirect() helpers.
 */
class AdminTemplates {
    static final String[] DAY_NAMES =
            {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};

    private static final String[] FONT_VALUES = {"default", "sans", "serif", "monospace"};
    private static final String[] FONT_LABELS = {"Default", "Sans", "Serif", "Monospace"};

    private static final String[] LANG_VALUES = {"ru", "en", "pt"};
    private static final String[] LANG_LABELS = {"Russian", "English", "Portuguese"};

    private final Context context;
    private final SettingsStore store;

    AdminTemplates(Context context, SettingsStore store) {
        this.context = context;
        this.store = store;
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
                + ".result-ok{background:#f0fdf4;border:1px solid #16a34a}"
                + ".result-ok h1{color:#15803d}"
                + ".result-ok p.detail{color:#166534}"
                + ".result-fail{background:#fef2f2;border:1px solid #dc2626}"
                + ".result-fail h1{color:#b91c1c}"
                + "</style></head><body>" + body + "</body></html>";
    }

    static String setupPageHtml(String error) {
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

    static String forgotPasswordHtml(String error, String notice) {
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

    static String loginPageHtml(String error) {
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

    /**
     * Shown after /disable-webserver (spec 3.9) turns the panel off — no
     * dynamic content, so this can stay a plain static page.
     */
    static String webServerDisabledHtml() {
        return layout("Screen Locker — Web server disabled",
                "<div class='card'><h1>Web server disabled</h1>"
                        + "<p class='muted'>This web admin panel is now off. Re-enable it from the "
                        + "device itself (Admin panel).</p></div>");
    }

    /** Result of the dashboard's "Send test email" button. */
    static String emailTestResultHtml(boolean success, String message) {
        String cardClass = success ? "card result-ok" : "card result-fail";
        String icon = success ? "✓ " : "✗ ";
        String textClass = success ? "detail" : "error";
        return layout("Screen Locker — Test email", "<div class='" + cardClass + "'>"
                + "<h1>" + icon + "Test email</h1>"
                + "<p class='" + textClass + "'>" + escapeHtml(message) + "</p>"
                + "<p class='muted' style='margin-top:10px'><a href='/'>&larr; Back to dashboard</a></p>"
                + "</div>");
    }

    String dashboardHtml() {
        String quickLockText = escapeHtml(store.getQuickLockText());
        boolean disabled = store.isDisabledAll();
        boolean currentlyLocked = !disabled
                && (ScheduleChecker.isLockedNow(context) || store.isForcedLock());
        long bonusUntil = store.getBonusUntil();
        boolean bonusActive = bonusUntil > System.currentTimeMillis();
        String bonusLine = bonusActive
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
        String bonusBadge = "<div id='bonus-badge' style='display:" + (bonusActive ? "flex" : "none")
                + ";align-items:center;gap:6px;position:fixed;top:10px;right:10px;"
                + "background:rgba(37,99,235,.85);color:#fff;padding:6px 14px;border-radius:20px;"
                + "font-size:13px;z-index:1000;box-shadow:0 2px 6px rgba(0,0,0,.2)'>"
                + "Bonus: <span id='bonus-badge-time'></span></div>";
        String bonusScript = "<script>(function(){"
                + "var bonusUntil=" + bonusUntil + ";"
                + "function pad(n){return n<10?'0'+n:''+n;}"
                + "function fmt(ms){var t=Math.max(0,Math.floor(ms/1000));var h=Math.floor(t/3600);"
                + "var m=Math.floor((t%3600)/60);var s=t%60;"
                + "return h>0?(h+':'+pad(m)+':'+pad(s)):(m+':'+pad(s));}"
                + "var timer=null;"
                + "function tick(){var remaining=bonusUntil-Date.now();"
                + "var badge=document.getElementById('bonus-badge');"
                + "var status=document.getElementById('bonus-status');"
                + "var cancelForm=document.getElementById('bonus-cancel-form');"
                + "if(remaining<=0){if(status)status.textContent='No bonus time active';"
                + "if(badge)badge.style.display='none';"
                + "if(cancelForm)cancelForm.style.display='none';"
                + "if(timer)clearInterval(timer);return;}"
                + "if(status)status.textContent='Bonus time: '+fmt(remaining)+' remaining';"
                + "var bt=document.getElementById('bonus-badge-time');if(bt)bt.textContent=fmt(remaining);}"
                + "if(bonusUntil>Date.now()){tick();timer=setInterval(tick,1000);}"
                + "})();</script>";
        String disconnectedBadge = "<div id='disconnected-badge' style='display:none;align-items:center;gap:6px;"
                + "position:fixed;top:10px;left:10px;background:rgba(220,38,38,.9);color:#fff;"
                + "padding:6px 14px;border-radius:20px;font-size:13px;z-index:1000;"
                + "box-shadow:0 2px 6px rgba(0,0,0,.2)'>Disconnected — tablet unreachable</div>";
        String disconnectedScript = "<script>(function(){"
                + "function check(){var badge=document.getElementById('disconnected-badge');"
                + "var ctrl=('AbortController' in window)?new AbortController():null;"
                + "var timeout=ctrl?setTimeout(function(){ctrl.abort();},5000):null;"
                + "fetch('/ping',{method:'GET',cache:'no-store',signal:ctrl?ctrl.signal:undefined})"
                + ".then(function(r){if(timeout)clearTimeout(timeout);"
                + "if(badge)badge.style.display=r.ok?'none':'flex';})"
                + ".catch(function(){if(timeout)clearTimeout(timeout);if(badge)badge.style.display='flex';});}"
                + "check();setInterval(check,30000);"
                + "})();</script>";
        return layout("Screen Locker — Dashboard", bonusBadge + disconnectedBadge + "<div class='card'>"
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
                + "<hr style='margin:16px 0;border:none;border-top:1px solid #eee'>"
                + "<form method='POST' action='/schedule/message'>" + csrfField()
                + "<label>Message shown on the lock screen when locked by schedule</label>"
                + "<input type='text' name='text' id='schedule_lock_text' value='"
                + escapeHtml(store.getScheduleLockText()) + "'>"
                + "<label>Or pick a saved template</label>"
                + "<select onchange=\"if(this.value)document.getElementById('schedule_lock_text').value=this.value\">"
                + "<option value=''>-- saved templates --</option>"
                + scheduleTemplateOptionsHtml()
                + "</select>"
                + "<button type='submit'>Save message</button>"
                + "</form>"
                + "<details style='margin-top:12px'>"
                + "<summary class='muted' style='cursor:pointer'>Edit saved templates</summary>"
                + "<form method='POST' action='/schedule/templates'>" + csrfField()
                + "<label>One per line</label>"
                + "<textarea name='templates' rows='4' style='width:100%;box-sizing:border-box;padding:8px;"
                + "border:1px solid #ccc;border-radius:4px;font-family:inherit'>"
                + escapeHtml(String.join("\n", store.getScheduleLockTemplates())) + "</textarea>"
                + "<button type='submit'>Save templates</button>"
                + "</form></details>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>Bonus time</h1>"
                + "<p class='muted' id='bonus-status'>" + escapeHtml(bonusLine) + "</p>"
                + "<form method='POST' action='/bonus'>" + csrfField()
                + "<label>Extra minutes (one-off, doesn't change the schedule)</label>"
                + "<input type='text' name='minutes' value='30'>"
                + "<button type='submit'>Grant bonus time</button>"
                + "</form>"
                + "<form method='POST' action='/bonus/cancel' id='bonus-cancel-form' style='margin-top:8px;"
                + (bonusActive ? "" : "display:none;") + "'>" + csrfField()
                + "<button type='submit' class='danger'>Cancel bonus time</button>"
                + "</form>"
                + "</div>"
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
                + "<button type='submit'>Save</button> "
                + "<button type='submit' formaction='/email/test' style='background:#6b7280'>Send test email</button>"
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
                + "</form></div>"
                + bonusScript + disconnectedScript);
    }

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

    String scheduleHtml(String message) {
        return scheduleHtml(message, null);
    }

    /**
     * formParams, when present (re-rendering after a rejected submission),
     * echoes back exactly what the parent typed instead of the last-saved
     * values — so a typo doesn't also cost them having to retype everything
     * else. escapeHtml() on every value either way: these are single-quoted
     * attributes, and formParams in particular is raw, unvalidated input.
     */
    String scheduleHtml(String message, Map<String, String> formParams) {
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

    private String scheduleTemplateOptionsHtml() {
        StringBuilder sb = new StringBuilder();
        for (String template : store.getScheduleLockTemplates()) {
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

    private static String colorToHex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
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

    private static String escapeHtml(String s) {
        if (s == null) return "";
        // Attribute values in this file's HTML are single-quoted ('...'), so
        // an unescaped ' lets saved text break out of the attribute and
        // inject markup/script — escape it same as the other four.
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
