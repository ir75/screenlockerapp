package com.screenlocker.poc;

import android.content.Context;
import android.util.Log;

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
 */
public class EmailSender {
    private static final String TAG = "EmailSender";

    public interface Callback {
        void onResult(boolean success, String errorMessage);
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
                Log.e(TAG, "Failed to send email: " + subject, e);
                if (callback != null) callback.onResult(false, e.getMessage());
            }
        }, "EmailSender").start();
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
