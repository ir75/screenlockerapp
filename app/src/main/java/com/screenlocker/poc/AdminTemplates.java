package com.screenlocker.poc;

import android.content.Context;

import java.util.List;
import java.util.Map;

/**
 * All HTML page building for the web admin panel (P2 #16 split out of
 * AdminWebServer, which had grown into one 1300-line file mixing routing,
 * request handling, and string-built HTML). Pure string builders — no
 * NanoHTTPD types here; AdminWebServer/AdminHandlers wrap the returned HTML
 * into a Response via their own page()/redirect() helpers.
 *
 * Localized via the same lock-screen language setting used for the tablet's
 * own lock screen (store.getLockLanguage(), through Localization.tr()) —
 * every instance method below needs `context` for that, which is why none
 * of them are static anymore (they were, before localization).
 */
class AdminTemplates {
    private static final String[] FONT_VALUES = {"default", "sans", "serif", "monospace"};
    private static final String[] ICON_KEYS = {"default", "red", "green", "purple", "orange"};
    private static final String[] ICON_SWATCH_COLORS = {"#2563EB", "#DC2626", "#16A34A", "#7C3AED", "#EA580C"};
    private static final String[] LANG_VALUES = {"ru", "en", "pt"};

    private final Context context;
    private final SettingsStore store;

    AdminTemplates(Context context, SettingsStore store) {
        this.context = context;
        this.store = store;
    }

    private String tr(int resId, Object... args) {
        return Localization.tr(context, resId, args);
    }

    /** Localized day name, Sunday=0..Saturday=6 — also used by AdminHandlers
     * for schedule-validation error messages (see handleScheduleSave). */
    String dayName(int index) {
        return Localization.localizedContext(context).getResources().getStringArray(R.array.day_names)[index];
    }

    // ---- HTML (plain, no JS framework) ----

    private String layout(String title, String body) {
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

    String setupPageHtml(String error) {
        String errHtml = error != null ? "<div class='error'>" + error + "</div>" : "";
        return layout(tr(R.string.web_title_setup), "<div class='card'>"
                + "<h1>" + tr(R.string.web_setup_heading) + "</h1>"
                + "<p class='muted'>" + tr(R.string.web_setup_subtitle) + "</p>"
                + errHtml
                + "<form method='POST' action='/setup'>"
                + "<label>" + tr(R.string.web_setup_code_label) + "</label>"
                + "<input type='text' name='setup_code' inputmode='numeric' maxlength='6' required autofocus>"
                + "<input type='text' name='username' autocomplete='username' value='admin' style='display:none'>"
                + "<label>" + tr(R.string.web_password_label) + "</label>"
                + "<input type='password' name='password' minlength='4' autocomplete='new-password' required>"
                + "<label>" + tr(R.string.web_confirm_password_label) + "</label>"
                + "<input type='password' name='confirm' minlength='4' autocomplete='new-password' required>"
                + "<label>" + tr(R.string.web_lock_language_label) + "</label>"
                + "<select name='lang'>" + languageOptionsHtml(store.getLockLanguage()) + "</select>"
                + "<label>" + tr(R.string.web_child_age_label) + "</label>"
                + "<input type='number' name='child_age' min='" + MathDifficulty.MIN_AGE + "' max='"
                + MathDifficulty.MAX_AGE + "' value='" + MathDifficulty.DEFAULT_AGE + "'>"
                + "<p class='muted'>" + tr(R.string.web_child_age_hint) + "</p>"
                + "<hr style='margin:16px 0;border:none;border-top:1px solid #eee'>"
                + "<p class='muted'>" + tr(R.string.web_recovery_optional_hint) + "</p>"
                + emailSetupInstructionsHtml()
                + "<label>" + tr(R.string.web_recovery_email_label) + "</label><input type='text' name='email' placeholder='you@example.com'>"
                + "<label>" + tr(R.string.web_resend_key_label) + "</label>"
                + "<input type='password' name='app_password' placeholder='re_...' autocomplete='off'>"
                + "<button type='submit'>" + tr(R.string.web_finish_setup_button) + "</button>"
                + "</form></div>");
    }

    /**
     * Step-by-step Resend API key setup, plus why it's genuinely send-only
     * when created with the right scope. Shared by the first-run setup page
     * and the dashboard's "Recovery email" card.
     */
    private String emailSetupInstructionsHtml() {
        return "<details style='margin:10px 0 14px'>"
                + "<summary class='muted' style='cursor:pointer'>" + tr(R.string.web_email_howto_summary) + "</summary>"
                + "<div style='margin-top:10px;font-size:13px;color:#444;line-height:1.5'>"
                + "<ol style='padding-left:18px;margin:8px 0'>"
                + "<li>" + tr(R.string.web_email_howto_step1, "<a href='https://resend.com' target='_blank'>resend.com</a>") + "</li>"
                + "<li>" + tr(R.string.web_email_howto_step2, "<strong>API Keys</strong>", "<em>Permission</em>",
                        "<strong>\"Sending access\"</strong>", "\"Full access\"") + "</li>"
                + "<li>" + tr(R.string.web_email_howto_step3, "<code>re_</code>") + "</li>"
                + "</ol>"
                + "<p>" + tr(R.string.web_email_howto_p1) + "</p>"
                + "<p>" + tr(R.string.web_email_howto_p2, "<strong>" + tr(R.string.web_email_howto_p2_strong) + "</strong>") + "</p>"
                + "<p>" + tr(R.string.web_email_howto_p3) + "</p>"
                + "</div></details>";
    }

    String forgotPasswordHtml(String error, String notice) {
        String errHtml = error != null ? "<div class='error'>" + error + "</div>" : "";
        String noticeHtml = notice != null ? "<p class='muted'>" + notice + "</p>" : "";
        return layout(tr(R.string.web_title_forgot_password), "<div class='card'>"
                + "<h1>" + tr(R.string.web_forgot_password_heading) + "</h1>"
                + errHtml + noticeHtml
                + "<form method='POST' action='/forgot-password/request-code'>"
                + "<button type='submit'>" + tr(R.string.web_email_code_button) + "</button>"
                + "</form>"
                + "<hr style='margin:16px 0;border:none;border-top:1px solid #eee'>"
                + "<form method='POST' action='/forgot-password/reset'>"
                + "<input type='text' name='username' autocomplete='username' value='admin' style='display:none'>"
                + "<label>" + tr(R.string.web_token_or_secret_label) + "</label>"
                + "<input type='text' name='token' required>"
                + "<label>" + tr(R.string.web_new_password_label) + "</label>"
                + "<input type='password' name='new_password' minlength='4' autocomplete='new-password' required>"
                + "<label>" + tr(R.string.web_confirm_new_password_label) + "</label>"
                + "<input type='password' name='confirm' minlength='4' autocomplete='new-password' required>"
                + "<button type='submit'>" + tr(R.string.web_reset_password_button) + "</button>"
                + "</form>"
                + "<p class='muted' style='margin-top:10px'><a href='/login'>" + tr(R.string.web_back_to_login) + "</a></p>"
                + "</div>");
    }

    String loginPageHtml(String error) {
        String errHtml = error != null ? "<div class='error'>" + error + "</div>" : "";
        return layout(tr(R.string.web_title_login), "<div class='card'>"
                + "<h1>Screen Locker</h1>"
                + errHtml
                + "<form method='POST' action='/login'>"
                + "<input type='text' name='username' autocomplete='username' value='admin' style='display:none'>"
                + "<label>" + tr(R.string.web_password_label) + "</label>"
                + "<input type='password' name='password' autocomplete='current-password' autofocus required>"
                + "<button type='submit'>" + tr(R.string.web_login_button) + "</button>"
                + "</form>"
                + "<p class='muted' style='margin-top:10px'><a href='/forgot-password'>" + tr(R.string.web_forgot_password_link) + "</a></p>"
                + "</div>");
    }

    /**
     * Shown after /disable-webserver (spec 3.9) turns the panel off — no
     * dynamic content, so this can stay a plain static page.
     */
    String webServerDisabledHtml() {
        return layout(tr(R.string.web_title_web_disabled),
                "<div class='card'><h1>" + tr(R.string.web_server_disabled_heading) + "</h1>"
                        + "<p class='muted'>" + tr(R.string.web_server_disabled_body) + "</p></div>");
    }

    /** Result of the dashboard's "Send test email" button. */
    String emailTestResultHtml(boolean success, String message) {
        String cardClass = success ? "card result-ok" : "card result-fail";
        String icon = success ? "✓ " : "✗ ";
        String textClass = success ? "detail" : "error";
        return layout(tr(R.string.web_title_test_email), "<div class='" + cardClass + "'>"
                + "<h1>" + icon + tr(R.string.web_test_email_heading) + "</h1>"
                + "<p class='" + textClass + "'>" + escapeHtml(message) + "</p>"
                + "<p class='muted' style='margin-top:10px'><a href='/'>" + tr(R.string.web_back_to_dashboard) + "</a></p>"
                + "</div>");
    }

    String dashboardHtml() {
        String quickLockText = escapeHtml(store.getQuickLockText());
        boolean disabled = store.isDisabledAll();
        boolean currentlyLocked = !disabled
                && (ScheduleChecker.isLockedNow(context) || store.isForcedLock());
        boolean scheduleAloneLocked = ScheduleChecker.isLockedByScheduleAloneNow(context);
        long bonusUntil = store.getBonusUntil();
        boolean bonusActive = bonusUntil > System.currentTimeMillis();
        String bonusLine = bonusActive
                ? tr(R.string.web_bonus_until, java.time.Instant.ofEpochMilli(bonusUntil)
                        .atZone(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")))
                : tr(R.string.web_no_bonus_active);
        long forcedLockUntil = store.getForcedLockUntil();
        String quickLockLine = !store.isForcedLock() ? tr(R.string.web_quick_lock_none)
                : (forcedLockUntil > System.currentTimeMillis()
                        ? tr(R.string.web_quick_lock_until, java.time.Instant.ofEpochMilli(forcedLockUntil)
                                .atZone(java.time.ZoneId.systemDefault())
                                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")))
                        : tr(R.string.web_quick_lock_until_next));
        boolean mdnsEnabled = store.isMdnsEnabled();
        String mdnsAddr = WebServerService.getBoundMdnsAddress();
        boolean usageTrackingEnabled = store.isUsageTrackingEnabled();
        boolean otaEnabled = store.isOtaUpdatesEnabled();
        java.io.File stagedUpdate = UpdateInstaller.stagedFile(context);
        boolean hasStagedUpdate = stagedUpdate.exists();
        String otaStatusLine;
        if (!otaEnabled) {
            otaStatusLine = tr(R.string.web_ota_disabled_status);
        } else if (hasStagedUpdate) {
            otaStatusLine = tr(R.string.web_ota_staged_status, stagedUpdate.length() / 1024);
        } else {
            long tokenExpiry = store.getUpdateTokenExpiry();
            otaStatusLine = tokenExpiry > System.currentTimeMillis()
                    ? tr(R.string.web_ota_token_emailed_status, java.time.Instant.ofEpochMilli(tokenExpiry)
                            .atZone(java.time.ZoneId.systemDefault())
                            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")))
                    : tr(R.string.web_ota_none_status);
        }
        String bonusBadge = "<div id='bonus-badge' style='display:" + (bonusActive ? "flex" : "none")
                + ";align-items:center;gap:6px;position:fixed;top:10px;right:10px;"
                + "background:rgba(37,99,235,.85);color:#fff;padding:6px 14px;border-radius:20px;"
                + "font-size:13px;z-index:1000;box-shadow:0 2px 6px rgba(0,0,0,.2)'>"
                + escapeHtml(tr(R.string.web_bonus_badge_prefix)) + "<span id='bonus-badge-time'></span></div>";
        String bonusScript = "<script>(function(){"
                + "var bonusUntil=" + bonusUntil + ";"
                + "var noneText=" + jsString(tr(R.string.web_no_bonus_active)) + ";"
                + "var statusPrefix=" + jsString(tr(R.string.web_bonus_status_prefix)) + ";"
                + "var statusSuffix=" + jsString(tr(R.string.web_bonus_status_suffix)) + ";"
                + "function pad(n){return n<10?'0'+n:''+n;}"
                + "function fmt(ms){var t=Math.max(0,Math.floor(ms/1000));var h=Math.floor(t/3600);"
                + "var m=Math.floor((t%3600)/60);var s=t%60;"
                + "return h>0?(h+':'+pad(m)+':'+pad(s)):(m+':'+pad(s));}"
                + "var timer=null;"
                + "function tick(){var remaining=bonusUntil-Date.now();"
                + "var badge=document.getElementById('bonus-badge');"
                + "var status=document.getElementById('bonus-status');"
                + "var cancelForm=document.getElementById('bonus-cancel-form');"
                + "if(remaining<=0){if(status)status.textContent=noneText;"
                + "if(badge)badge.style.display='none';"
                + "if(cancelForm)cancelForm.style.display='none';"
                + "if(timer)clearInterval(timer);return;}"
                + "if(status)status.textContent=statusPrefix+fmt(remaining)+statusSuffix;"
                + "var bt=document.getElementById('bonus-badge-time');if(bt)bt.textContent=fmt(remaining);}"
                + "if(bonusUntil>Date.now()){tick();timer=setInterval(tick,1000);}"
                + "})();</script>";
        String disconnectedBadge = "<div id='disconnected-badge' style='display:none;align-items:center;gap:6px;"
                + "position:fixed;top:10px;left:10px;background:rgba(220,38,38,.9);color:#fff;"
                + "padding:6px 14px;border-radius:20px;font-size:13px;z-index:1000;"
                + "box-shadow:0 2px 6px rgba(0,0,0,.2)'>" + escapeHtml(tr(R.string.web_disconnected_badge)) + "</div>";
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
        // Whenever the real current state (currentlyLocked) disagrees with
        // what the plain day schedule alone would say right now, something
        // else is overriding it (bonus, disable-all, unlockOverridingSchedule
        // unlocking it — or a quick lock locking it) — flag that plainly so
        // a parent glancing at the dashboard never has to infer it.
        String statusMismatchBadge = "";
        if (currentlyLocked != scheduleAloneLocked) {
            String color = currentlyLocked ? "rgba(217,119,6,.9)" : "rgba(22,163,74,.9)";
            String text = currentlyLocked
                    ? tr(R.string.web_locked_outside_schedule)
                    : tr(R.string.web_unlocked_outside_schedule);
            statusMismatchBadge = "<div style='display:flex;align-items:center;gap:6px;position:fixed;"
                    + "bottom:10px;right:10px;background:" + color + ";color:#fff;padding:6px 14px;"
                    + "border-radius:20px;font-size:13px;z-index:1000;box-shadow:0 2px 6px rgba(0,0,0,.2)'>"
                    + escapeHtml(text) + "</div>";
        }
        return layout(tr(R.string.web_title_dashboard), bonusBadge + disconnectedBadge + statusMismatchBadge + "<div class='card'>"
                + "<h1>Screen Locker</h1>"
                + "<p class='muted'>" + tr(R.string.web_version_label, escapeHtml(appVersion())) + "</p>"
                + "<p class='muted'>" + (disabled ? tr(R.string.web_restrictions_disabled) : tr(R.string.web_restrictions_active)) + "</p>"
                + "<p class='muted'>" + tr(R.string.web_currently_locked, currentlyLocked ? tr(R.string.web_yes) : tr(R.string.web_no)) + "</p>"
                + "<p class='muted'>" + bonusLine + "</p>"
                + "<p class='muted'>" + quickLockLine + "</p>"
                + "<form method='POST' action='/logout'><button type='submit'>" + tr(R.string.web_log_out_button) + "</button></form>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_schedule_heading) + "</h1>"
                + "<p class='muted'>" + scheduleSummary() + "</p>"
                + "<a href='/schedule'><button type='button'>" + tr(R.string.web_edit_schedule_button) + "</button></a>"
                + "<hr style='margin:16px 0;border:none;border-top:1px solid #eee'>"
                + "<form method='POST' action='/schedule/message'>" + csrfField()
                + "<label>" + tr(R.string.web_schedule_message_label) + "</label>"
                + "<input type='text' name='text' id='schedule_lock_text' value='"
                + escapeHtml(store.getScheduleLockText()) + "'>"
                + "<label>" + tr(R.string.web_pick_saved_template) + "</label>"
                + "<select onchange=\"if(this.value)document.getElementById('schedule_lock_text').value=this.value\">"
                + "<option value=''>" + tr(R.string.web_saved_templates_placeholder) + "</option>"
                + templateOptionsHtml(store.getScheduleLockTemplates(), R.array.schedule_lock_standard_templates)
                + "</select>"
                + "<button type='submit'>" + tr(R.string.web_save_message_button) + "</button>"
                + "</form>"
                + "<details style='margin-top:12px'>"
                + "<summary class='muted' style='cursor:pointer'>" + tr(R.string.web_edit_saved_templates) + "</summary>"
                + "<form method='POST' action='/schedule/templates'>" + csrfField()
                + "<label>" + tr(R.string.web_one_per_line) + "</label>"
                + "<textarea name='templates' rows='4' style='width:100%;box-sizing:border-box;padding:8px;"
                + "border:1px solid #ccc;border-radius:4px;font-family:inherit'>"
                + escapeHtml(String.join("\n", store.getScheduleLockTemplates())) + "</textarea>"
                + "<button type='submit'>" + tr(R.string.web_save_templates_button) + "</button>"
                + "</form></details>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_bonus_heading) + "</h1>"
                + "<p class='muted' id='bonus-status'>" + escapeHtml(bonusLine) + "</p>"
                + "<form method='POST' action='/bonus'>" + csrfField()
                + "<label>" + tr(R.string.web_bonus_extra_minutes_label) + "</label>"
                + "<input type='text' name='minutes' value='30'>"
                + "<button type='submit'>" + tr(R.string.web_grant_bonus_button) + "</button>"
                + "</form>"
                + "<form method='POST' action='/bonus/cancel' id='bonus-cancel-form' style='margin-top:8px;"
                + (bonusActive ? "" : "display:none;") + "'>" + csrfField()
                + "<button type='submit' class='danger'>" + tr(R.string.web_cancel_bonus_button) + "</button>"
                + "</form>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_quicklock_heading) + "</h1>"
                + "<form method='POST' action='/quicklock'>" + csrfField()
                + "<label>" + tr(R.string.web_quicklock_message_label) + "</label>"
                + "<input type='text' name='text' id='quicklock_text' value='" + quickLockText + "'>"
                + "<label>" + tr(R.string.web_pick_saved_template) + "</label>"
                + "<select onchange=\"if(this.value)document.getElementById('quicklock_text').value=this.value\">"
                + "<option value=''>" + tr(R.string.web_saved_templates_placeholder) + "</option>"
                + templateOptionsHtml(store.getQuickLockTemplates(), R.array.quick_lock_standard_templates)
                + "</select>"
                + "<label>" + tr(R.string.web_quicklock_duration_label) + "</label>"
                + "<select name='minutes' id='quicklock_minutes_select' "
                + "onchange=\"document.getElementById('quicklock_minutes_custom').style.display="
                + "(this.value==='custom'?'block':'none')\">"
                + "<option value='0'>" + tr(R.string.web_quicklock_duration_until) + "</option>"
                + "<option value='10'>" + tr(R.string.web_quicklock_duration_minutes_option, 10) + "</option>"
                + "<option value='15'>" + tr(R.string.web_quicklock_duration_minutes_option, 15) + "</option>"
                + "<option value='30'>" + tr(R.string.web_quicklock_duration_minutes_option, 30) + "</option>"
                + "<option value='60'>" + tr(R.string.web_quicklock_duration_minutes_option, 60) + "</option>"
                + "<option value='custom'>" + tr(R.string.web_quicklock_duration_custom_option) + "</option>"
                + "</select>"
                + "<input type='number' name='minutes_custom' id='quicklock_minutes_custom' min='1'"
                + " placeholder='" + tr(R.string.web_quicklock_duration_custom_label) + "'"
                + " style='display:none;margin-top:6px'>"
                + "<button type='submit'>" + tr(R.string.web_lock_now_button) + "</button>"
                + "</form>"
                + "<form method='POST' action='/quicklock/stop' style='margin-top:8px'>" + csrfField()
                + "<button type='submit' class='danger'>" + tr(R.string.web_unlock_button) + "</button>"
                + "</form>"
                + "<details style='margin-top:12px'>"
                + "<summary class='muted' style='cursor:pointer'>" + tr(R.string.web_edit_saved_templates) + "</summary>"
                + "<form method='POST' action='/quicklock/templates'>" + csrfField()
                + "<label>" + tr(R.string.web_one_per_line) + "</label>"
                + "<textarea name='templates' rows='4' style='width:100%;box-sizing:border-box;padding:8px;"
                + "border:1px solid #ccc;border-radius:4px;font-family:inherit'>"
                + escapeHtml(String.join("\n", store.getQuickLockTemplates())) + "</textarea>"
                + "<button type='submit'>" + tr(R.string.web_save_templates_button) + "</button>"
                + "</form></details>"
                + "</div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_appearance_heading) + "</h1>"
                + "<form method='POST' action='/appearance'>" + csrfField()
                + "<label>" + tr(R.string.web_bg_color_label) + "</label><input type='color' name='bg' value='"
                + colorToHex(store.getLockBgColor()) + "'>"
                + "<label>" + tr(R.string.web_text_color_label) + "</label><input type='color' name='text' value='"
                + colorToHex(store.getLockTextColor()) + "'>"
                + "<label>" + tr(R.string.web_font_label) + "</label><select name='font'>" + fontOptionsHtml(store.getLockFont()) + "</select>"
                + "<button type='submit'>" + tr(R.string.web_save_appearance_button) + "</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_app_icon_heading) + "</h1>"
                + "<p class='muted'>" + tr(R.string.web_app_icon_hint) + "</p>"
                + "<form method='POST' action='/icon'>" + csrfField()
                + iconOptionsHtml(store.getAppIcon())
                + "<button type='submit' style='margin-top:8px'>" + tr(R.string.web_save_icon_button) + "</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_math_difficulty_heading) + "</h1>"
                + "<form method='POST' action='/child-age'>" + csrfField()
                + "<label>" + tr(R.string.web_child_age_label) + "</label>"
                + "<input type='number' name='child_age' min='" + MathDifficulty.MIN_AGE + "' max='"
                + MathDifficulty.MAX_AGE + "' value='" + store.getChildAge() + "'>"
                + "<button type='submit'>" + tr(R.string.web_save_button) + "</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_lock_language_heading) + "</h1>"
                + "<form method='POST' action='/language'>" + csrfField()
                + "<select name='lang'>" + languageOptionsHtml(store.getLockLanguage()) + "</select>"
                + "<button type='submit'>" + tr(R.string.web_save_language_button) + "</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_recovery_email_heading) + "</h1>"
                + "<p class='muted'>" + (store.isEmailConfigured()
                    ? tr(R.string.web_recovery_email_set, escapeHtml(store.getRecoveryEmail()))
                    : tr(R.string.web_recovery_email_not_set)) + "</p>"
                + "<form method='POST' action='/email'>" + csrfField()
                + emailSetupInstructionsHtml()
                + "<label>" + tr(R.string.web_recovery_email_label) + "</label><input type='text' name='email' placeholder='you@example.com'>"
                + "<label>" + tr(R.string.web_resend_key_label) + "</label>"
                + "<input type='password' name='app_password' placeholder='re_...' autocomplete='off'>"
                + "<button type='submit'>" + tr(R.string.web_save_button) + "</button> "
                + "<button type='submit' formaction='/email/test' style='background:#6b7280'>" + tr(R.string.web_send_test_email_button) + "</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_handoff_heading) + "</h1>"
                + "<p class='muted'>" + tr(R.string.web_handoff_desc) + "</p>"
                + "<form method='POST' action='/disable-all'>" + csrfField()
                + "<input type='hidden' name='disabled' value='" + (disabled ? "0" : "1") + "'>"
                + "<button type='submit' class='" + (disabled ? "" : "danger") + "'>"
                + (disabled ? tr(R.string.web_reenable_button) : tr(R.string.web_disable_everything_button)) + "</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_untrusted_heading) + "</h1>"
                + "<p class='muted'>" + tr(R.string.web_untrusted_desc) + "</p>"
                + "<form method='POST' action='/disable-webserver' "
                + "onsubmit=\"return confirm('" + jsEscape(tr(R.string.web_disable_webpanel_confirm)) + "')\">"
                + csrfField()
                + "<button type='submit' class='danger'>" + tr(R.string.web_disable_webpanel_button) + "</button>"
                + "</form></div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_mdns_heading) + "</h1>"
                + "<p class='muted'>" + tr(R.string.web_mdns_desc,
                        "http://" + escapeHtml(store.getMdnsHostname()) + ".local:" + WebServerService.PORT) + "</p>"
                + "<form method='POST' action='/mdns/toggle'>" + csrfField()
                + "<input type='hidden' name='enabled' value='" + (mdnsEnabled ? "0" : "1") + "'>"
                + "<button type='submit' class='" + (mdnsEnabled ? "danger" : "") + "'>"
                + (mdnsEnabled ? tr(R.string.web_mdns_disable_button) : tr(R.string.web_mdns_enable_button)) + "</button>"
                + "</form>"
                + (mdnsEnabled ? ("<form method='POST' action='/mdns/hostname' style='margin-top:8px'>" + csrfField()
                        + "<label>" + tr(R.string.web_mdns_name_label) + "</label>"
                        + "<input type='text' name='hostname' value='" + escapeHtml(store.getMdnsHostname()) + "'>"
                        + "<button type='submit'>" + tr(R.string.web_save_name_button) + "</button>"
                        + "</form>"
                        + "<p class='muted' style='margin-top:10px'>" + (mdnsAddr != null
                                ? tr(R.string.web_mdns_reachable, "http://" + escapeHtml(mdnsAddr))
                                : tr(R.string.web_mdns_starting)) + "</p>") : "")
                + "</div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_usage_tracking_heading) + "</h1>"
                + "<p class='muted'>" + tr(R.string.web_usage_tracking_desc) + "</p>"
                + "<form method='POST' action='/usage-tracking/toggle'>" + csrfField()
                + "<input type='hidden' name='enabled' value='" + (usageTrackingEnabled ? "0" : "1") + "'>"
                + "<button type='submit' class='" + (usageTrackingEnabled ? "danger" : "") + "'>"
                + (usageTrackingEnabled ? tr(R.string.web_usage_tracking_disable_button) : tr(R.string.web_usage_tracking_enable_button)) + "</button>"
                + "</form>"
                + (usageTrackingEnabled ? ("<p class='muted' style='margin-top:10px'>"
                        + tr(R.string.web_usage_tracking_url_label) + "<br>"
                        + "<code style='word-break:break-all'>http://" + escapeHtml(WebServerService.getBoundAddress())
                        + "/api/usage?token=" + escapeHtml(store.getUsageApiToken()) + "</code></p>"
                        + "<form method='POST' action='/usage-tracking/regenerate-token' style='margin-top:8px' "
                        + "onsubmit=\"return confirm('" + jsEscape(tr(R.string.web_usage_tracking_regenerate_confirm)) + "')\">"
                        + csrfField()
                        + "<button type='submit'>" + tr(R.string.web_usage_tracking_regenerate_button) + "</button>"
                        + "</form>") : "")
                + "</div>"
                + "<div class='card'>"
                + "<h1>" + tr(R.string.web_ota_heading) + "</h1>"
                + "<p class='muted'>" + tr(R.string.web_ota_desc, "<em>" + tr(R.string.web_ota_and_em) + "</em>") + "</p>"
                + "<form method='POST' action='/ota/toggle'>" + csrfField()
                + "<input type='hidden' name='enabled' value='" + (otaEnabled ? "0" : "1") + "'>"
                + "<button type='submit' class='" + (otaEnabled ? "danger" : "") + "'>"
                + (otaEnabled ? tr(R.string.web_ota_disable_button) : tr(R.string.web_ota_enable_button)) + "</button>"
                + "</form>"
                + (otaEnabled ? ("<p class='muted' style='margin-top:10px'>" + otaStatusLine + "</p>"
                        + "<form method='POST' action='/update/request-token' style='margin-top:8px'>" + csrfField()
                        + "<button type='submit'" + (store.isEmailConfigured() ? "" : " disabled") + ">"
                        + tr(R.string.web_email_update_token_button) + "</button>"
                        + "</form>"
                        + (store.isEmailConfigured() ? "" : "<p class='muted'>" + tr(R.string.web_setup_recovery_email_first) + "</p>")
                        + (hasStagedUpdate
                                ? "<form method='POST' action='/update/install' style='margin-top:8px' "
                                        + "onsubmit=\"return confirm('" + jsEscape(tr(R.string.web_install_staged_confirm)) + "')\">"
                                        + csrfField()
                                        + "<button type='submit'>" + tr(R.string.web_install_staged_button) + "</button>"
                                        + "</form>"
                                : "")
                        + "<details style='margin-top:12px'>"
                        + "<summary class='muted' style='cursor:pointer'>" + tr(R.string.web_ota_howto_summary) + "</summary>"
                        + "<div style='margin-top:10px;font-size:13px;color:#444;line-height:1.5'>"
                        + "<ol style='padding-left:18px;margin:8px 0'>"
                        + "<li>" + tr(R.string.web_ota_howto_step1) + "</li>"
                        + "<li>" + tr(R.string.web_ota_howto_step2)
                        + "<br><code style='word-break:break-all'>curl -T app-release.apk -H \"X-Update-Token: &lt;token&gt;\" "
                        + "-b cookies.txt http://" + escapeHtml(WebServerService.getBoundAddress()) + "/update</code></li>"
                        + "<li>" + tr(R.string.web_ota_howto_step3) + "</li>"
                        + "<li>" + tr(R.string.web_ota_howto_step4) + "</li>"
                        + "</ol>"
                        + (WebServerService.getBoundMdnsAddress() != null
                                ? "<p>" + tr(R.string.web_ota_howto_mdns_note,
                                        "http://" + escapeHtml(WebServerService.getBoundMdnsAddress())) + "</p>"
                                : "")
                        + "</div></details>") : "")
                + "</div>"
                + "<div class='card' style='border:1px dashed #dc2626'>"
                + "<h1 style='color:#dc2626'>" + tr(R.string.web_danger_heading) + "</h1>"
                + "<p class='muted'>" + tr(R.string.web_danger_desc) + "</p>"
                + "<form method='POST' action='/factory-reset' "
                + "onsubmit=\"return confirm('" + jsEscape(tr(R.string.web_factory_reset_confirm)) + "')\">"
                + csrfField()
                + "<button type='submit' class='danger'>" + tr(R.string.web_factory_reset_button) + "</button>"
                + "</form></div>"
                + bonusScript + disconnectedScript);
    }

    private String scheduleSummary() {
        StringBuilder sb = new StringBuilder();
        for (int day = 0; day < 7; day++) {
            if (!store.isDayRestricted(day)) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(dayName(day), 0, 3).append(' ')
                    .append(formatMinutes(store.getDayStartMinutes(day))).append('-')
                    .append(formatMinutes(store.getDayEndMinutes(day)));
        }
        return sb.length() == 0 ? tr(R.string.web_schedule_no_restricted) : sb.toString();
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
                    .append(dayName(day)).append("</label>")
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
        return layout(tr(R.string.web_title_schedule), "<div class='card'>"
                + "<h1>" + tr(R.string.web_schedule_page_heading) + "</h1>"
                + "<p class='muted'>" + tr(R.string.web_schedule_page_desc) + "</p>"
                + msgHtml
                + "<form method='POST' action='/schedule'>" + csrfField()
                + rows
                + "<button type='submit' style='margin-top:8px'>" + tr(R.string.web_save_schedule_button) + "</button>"
                + "</form>"
                + "<p class='muted' style='margin-top:12px'><a href='/'>" + tr(R.string.web_back_to_dashboard) + "</a></p>"
                + "</div>");
    }

    private String languageOptionsHtml(String selected) {
        String[] labels = Localization.localizedContext(context).getResources().getStringArray(R.array.language_labels);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < LANG_VALUES.length; i++) {
            sb.append("<option value='").append(LANG_VALUES[i]);
            if (LANG_VALUES[i].equals(selected)) sb.append("' selected='selected");
            sb.append("'>").append(labels[i]).append("</option>");
        }
        return sb.toString();
    }

    /**
     * Builds the saved-template <option> list, grouped into "Standard"
     * (matches this language's built-in templates, by text) and "Custom"
     * (everything else a parent typed in) — so it's visually obvious which
     * ones will get swapped out automatically on a language change
     * (see AdminHandlers.handleLanguage) and which won't.
     */
    private String templateOptionsHtml(List<String> templates, int standardArrayResId) {
        List<String> standard = java.util.Arrays.asList(
                Localization.localizedContext(context).getResources().getStringArray(standardArrayResId));
        StringBuilder standardOut = new StringBuilder();
        StringBuilder customOut = new StringBuilder();
        for (String template : templates) {
            String escaped = escapeHtml(template);
            String option = "<option value='" + escaped + "'>" + escaped + "</option>";
            if (standard.contains(template)) {
                standardOut.append(option);
            } else {
                customOut.append(option);
            }
        }
        StringBuilder sb = new StringBuilder();
        if (standardOut.length() > 0) {
            sb.append("<optgroup label='").append(escapeHtml(tr(R.string.web_standard_templates_group))).append("'>")
                    .append(standardOut).append("</optgroup>");
        }
        if (customOut.length() > 0) {
            sb.append("<optgroup label='").append(escapeHtml(tr(R.string.web_custom_templates_group))).append("'>")
                    .append(customOut).append("</optgroup>");
        }
        return sb.toString();
    }

    private String fontOptionsHtml(String selected) {
        String[] labels = Localization.localizedContext(context).getResources().getStringArray(R.array.font_labels);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < FONT_VALUES.length; i++) {
            sb.append("<option value='").append(FONT_VALUES[i]);
            if (FONT_VALUES[i].equals(selected)) sb.append("' selected='selected");
            sb.append("'>").append(labels[i]).append("</option>");
        }
        return sb.toString();
    }

    private String iconOptionsHtml(String selected) {
        String[] labels = Localization.localizedContext(context).getResources().getStringArray(R.array.icon_labels);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ICON_KEYS.length; i++) {
            sb.append("<label style='display:flex;align-items:center;gap:8px;margin:6px 0;font-weight:normal'>")
                    .append("<input type='radio' name='icon' value='").append(ICON_KEYS[i]).append("'")
                    .append(ICON_KEYS[i].equals(selected) ? " checked" : "")
                    .append(">")
                    .append("<span style='display:inline-block;width:18px;height:18px;border-radius:5px;background:")
                    .append(ICON_SWATCH_COLORS[i]).append(";flex-shrink:0'></span>")
                    .append(labels[i])
                    .append("</label>");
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

    /** Escapes a string for safe embedding inside a single-quoted JS string
     * literal within an onsubmit='...' HTML attribute (confirm() prompts). */
    private static String jsEscape(String s) {
        return s.replace("\\", "\\\\").replace("'", "\\'");
    }

    /** A full single-quoted JS string literal (for <script> blocks, not HTML
     * attributes — no need to worry about the surrounding '...' attribute
     * quoting jsEscape() handles). */
    private static String jsString(String s) {
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }
}
