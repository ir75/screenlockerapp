package com.screenlocker.poc;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Properties;

import javax.mail.Message;
import javax.mail.MessagingException;
import javax.mail.PasswordAuthentication;
import javax.mail.Session;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeMessage;

/**
 * Sends email via the parent's own Gmail account (SMTP + app password),
 * always to that same address (spec 5: "email + app password", no third
 * party service, no cost, no keys baked into the APK). Always runs off the
 * main thread — network I/O is forbidden there.
 *
 * Spec 4.1-4.3: deliver immediately if there's internet, otherwise queue and
 * retry once connectivity returns (EmailRetryScheduler/EmailRetryReceiver).
 */
public class EmailSender {
    private static final String TAG = "EmailSender";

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
        store.setSecretRecoveryPassword(secret);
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
        String appPassword = store.getGmailAppPassword();

        if (email == null || appPassword == null) {
            Log.w(TAG, "Email not configured — skipping send: " + subject);
            if (callback != null) callback.onResult(false, "Email not configured");
            return;
        }

        new Thread(() -> {
            try {
                send(email, appPassword, subject, body);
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

    /**
     * Attempts to send every queued email. Returns true if the queue is now
     * empty (nothing left to retry) — called off the main thread only.
     */
    static boolean flushPending(Context context) {
        SettingsStore store = new SettingsStore(context);
        JSONArray pending = store.getPendingEmails();
        if (pending.length() == 0) return true;

        String email = store.getRecoveryEmail();
        String appPassword = store.getGmailAppPassword();
        if (email == null || appPassword == null) {
            // Nothing sensible to retry against — drop the queue rather than retry forever.
            store.setPendingEmails(new JSONArray());
            return true;
        }

        JSONArray stillPending = new JSONArray();
        for (int i = 0; i < pending.length(); i++) {
            try {
                JSONObject item = pending.getJSONObject(i);
                String subject = item.getString("subject");
                String body = item.getString("body");
                try {
                    send(email, appPassword, subject, body);
                    Log.i(TAG, "Queued email sent on retry: " + subject);
                } catch (Exception e) {
                    Log.w(TAG, "Retry failed, keeping queued: " + subject, e);
                    stillPending.put(item);
                }
            } catch (JSONException e) {
                Log.e(TAG, "Dropping malformed queued email entry", e);
            }
        }
        store.setPendingEmails(stillPending);
        return stillPending.length() == 0;
    }

    private static void send(String email, String appPassword, String subject, String body)
            throws MessagingException {
        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.host", "smtp.gmail.com");
        props.put("mail.smtp.port", "587");

        Session session = Session.getInstance(props, new javax.mail.Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(email, appPassword);
            }
        });

        Message message = new MimeMessage(session);
        message.setFrom(new InternetAddress(email));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(email));
        message.setSubject("[Screen Locker] " + subject);
        message.setText(body);

        Transport.send(message);
    }
}
