package com.screenlocker.poc;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Sends email via Resend's HTTP API (plain REST call, API key scoped to
 * "Sending access" only — a genuinely send-only token, unlike a Gmail app
 * password). Uses Resend's shared test sender (onboarding@resend.dev),
 * which can only deliver to the address the Resend account was created
 * with — a restriction that fits perfectly here since this app always
 * sends to the parent's own address anyway. Always runs off the main
 * thread — network I/O is forbidden there.
 *
 * Spec 4.1-4.3: deliver immediately if there's internet, otherwise queue and
 * retry once connectivity returns (EmailRetryScheduler/EmailRetryReceiver).
 */
public class EmailSender {
    private static final String TAG = "EmailSender";
    private static final String RESEND_ENDPOINT = "https://api.resend.com/emails";
    private static final String FROM_ADDRESS = "Screen Locker <onboarding@resend.dev>";

    // enqueue() (from a failed sendAsync, possibly several in flight at once)
    // and flushPending() (from EmailRetryReceiver) each do a read-modify-write
    // of the whole pending_emails array — without this, one call's write can
    // stomp the other's, silently dropping a queued notification or resurrecting
    // one that already sent.
    private static final Object QUEUE_LOCK = new Object();

    public interface Callback {
        void onResult(boolean success, String errorMessage);
    }

    /**
     * Spec 4.2: first time an email is configured (at setup, or later from the
     * dashboard), immediately email a secret recovery password. Shared by both
     * entry points so the copy only lives in one place.
     */
    public static void sendInitialSecretRecoveryPassword(Context context) {
        SettingsStore store = new SettingsStore(context);
        String secret = PasswordUtil.randomPassword();
        String salt = PasswordUtil.randomSalt();
        store.setSecretRecoveryPasswordHash(PasswordUtil.hash(secret, salt), salt);
        sendAsync(context, "Your secret recovery password",
                "Save this somewhere safe. If you ever forget the web admin password and can't "
                        + "receive a 4-digit code by email, enter this on the login page's "
                        + "\"Forgot password\" form instead:\n\n" + secret
                        + "\n\nIt is single-use — a new one is generated and emailed each time you use it.",
                (success, error) -> Log.i(TAG, "Initial secret recovery password email: "
                        + (success ? "sent" : "failed (" + error + ")")));
    }

    public static void sendAsync(Context context, String subject, String body, Callback callback) {
        SettingsStore store = new SettingsStore(context);
        String email = store.getRecoveryEmail();
        String apiKey = store.getEmailApiKey();

        if (email == null || apiKey == null) {
            Log.w(TAG, "Email not configured — skipping send: " + subject);
            if (callback != null) callback.onResult(false, "Email not configured");
            return;
        }

        new Thread(() -> {
            try {
                send(apiKey, email, subject, body);
                Log.i(TAG, "Email sent: " + subject);
                if (callback != null) callback.onResult(true, null);
            } catch (Exception e) {
                Log.w(TAG, "Failed to send email, queuing for retry: " + subject, e);
                enqueue(context, subject, body);
                EmailRetryScheduler.scheduleRetry(context);
                if (callback != null) callback.onResult(false, e.getMessage());
            }
        }, "EmailSender").start();
    }

    private static void enqueue(Context context, String subject, String body) {
        synchronized (QUEUE_LOCK) {
            SettingsStore store = new SettingsStore(context);
            JSONArray pending = store.getPendingEmails();
            try {
                JSONObject item = new JSONObject();
                item.put("subject", subject);
                item.put("body", body);
                pending.put(item);
                store.setPendingEmails(pending);
            } catch (JSONException e) {
                Log.e(TAG, "Failed to enqueue pending email", e);
            }
        }
    }

    /**
     * Attempts to send every queued email. Returns true if the queue is now
     * empty (nothing left to retry) — called off the main thread only. The
     * network sends themselves happen outside the lock (so a slow/stuck send
     * can't block a concurrent enqueue()); only the read-then-write of the
     * queue array is guarded.
     */
    static boolean flushPending(Context context) {
        SettingsStore store = new SettingsStore(context);
        JSONArray pending;
        synchronized (QUEUE_LOCK) {
            pending = store.getPendingEmails();
        }
        if (pending.length() == 0) return true;

        String email = store.getRecoveryEmail();
        String apiKey = store.getEmailApiKey();
        if (email == null || apiKey == null) {
            // Nothing sensible to retry against — drop the queue rather than retry forever.
            synchronized (QUEUE_LOCK) {
                store.setPendingEmails(new JSONArray());
            }
            return true;
        }

        JSONArray stillPending = new JSONArray();
        for (int i = 0; i < pending.length(); i++) {
            try {
                JSONObject item = pending.getJSONObject(i);
                String subject = item.getString("subject");
                String body = item.getString("body");
                try {
                    send(apiKey, email, subject, body);
                    Log.i(TAG, "Queued email sent on retry: " + subject);
                } catch (Exception e) {
                    Log.w(TAG, "Retry failed, keeping queued: " + subject, e);
                    stillPending.put(item);
                }
            } catch (JSONException e) {
                Log.e(TAG, "Dropping malformed queued email entry", e);
            }
        }
        // Merge rather than overwrite: anything enqueue() added to the real
        // queue after we snapshotted `pending` above (e.g. a fresh failure
        // from a concurrent sendAsync) must not be clobbered by writing back
        // only what we just saw.
        synchronized (QUEUE_LOCK) {
            JSONArray current = store.getPendingEmails();
            for (int i = pending.length(); i < current.length(); i++) {
                try {
                    stillPending.put(current.getJSONObject(i));
                } catch (JSONException e) {
                    Log.e(TAG, "Dropping malformed queued email entry", e);
                }
            }
            store.setPendingEmails(stillPending);
        }
        return stillPending.length() == 0;
    }

    /**
     * Synchronous, one-off send for the dashboard's "Send test email" button
     * (spec/review: verify the Resend API key and recovery email actually
     * work before relying on them). Unlike sendAsync, a failure here is NOT
     * queued for retry — this isn't a real notification, just a connectivity/
     * credentials check, and the caller (AdminHandlers, on its own request
     * thread) is fine blocking for the one network call's duration.
     */
    public static void sendTestEmailSync(String email, String apiKey) throws IOException, JSONException {
        send(apiKey, email, "Test email",
                "This is a test email from the Screen Locker web admin panel's \"Send test "
                        + "email\" button. If you got this, your recovery email and Resend API "
                        + "key are both working correctly.");
    }

    private static void send(String apiKey, String toEmail, String subject, String body)
            throws IOException, JSONException {
        JSONObject payload = new JSONObject();
        payload.put("from", FROM_ADDRESS);
        payload.put("to", new JSONArray().put(toEmail));
        payload.put("subject", "[Screen Locker] " + subject);
        payload.put("text", body);

        HttpURLConnection conn = (HttpURLConnection) new URL(RESEND_ENDPOINT).openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(15_000);

            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload.toString().getBytes(StandardCharsets.UTF_8));
            }

            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                String errorBody = readStream(conn.getErrorStream());
                throw new IOException("Resend API returned " + status + ": " + errorBody);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String readStream(java.io.InputStream in) {
        if (in == null) return "";
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (IOException e) {
            return "(failed to read error body)";
        }
    }
}
