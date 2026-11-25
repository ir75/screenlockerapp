package com.screenlocker.poc;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

/**
 * Lock screen overlay + the hidden recovery/local-admin flow (spec 4.3):
 * gear icon + 7 taps on the web address (8 taps / 15s) -> "Are you sure?"
 * -> multiplication challenge -> Reset Password / Admin.
 */
public class OverlayService extends Service {
    private static final String TAG = "OverlayService";
    private static final String CHANNEL_ID = "overlay_channel";

    public static final String EXTRA_FORCED_MESSAGE = "forced_message";
    public static final String EXTRA_STANDARD_MESSAGE = "standard_message";

    private static final int TAPS_REQUIRED = 8;
    private static final long TAP_WINDOW_MS = 15_000;
    private static final long MATH_LOCKOUT_MS = 5 * 60_000;

    private WindowManager windowManager;
    private FrameLayout root;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private int savedMusicVolume = -1;

    private String forcedMessage;
    private String standardMessage;

    private final List<Long> tapTimestamps = new ArrayList<>();
    private TextView addressLabel;
    private int mathAnswer;

    private final Handler countdownHandler = new Handler(Looper.getMainLooper());
    private TextView countdownLabel;
    private final Runnable countdownTick = this::updateCountdown;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(AppIds.NOTIFICATION_LOCK_OVERLAY, buildNotification());
        requestExclusiveAudioFocus();
        muteMusicStream();
        pauseActiveMediaSessions();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.hasExtra(EXTRA_STANDARD_MESSAGE)) {
            forcedMessage = intent.getStringExtra(EXTRA_FORCED_MESSAGE);
            standardMessage = intent.getStringExtra(EXTRA_STANDARD_MESSAGE);
            showOverlay();
        } else {
            // START_STICKY restarted us (process was killed — low memory,
            // ANR, ...) with no intent to carry lock text. Re-derive whether
            // a lock is still even warranted and with what content, instead
            // of trusting stale fields or re-showing a lock the schedule may
            // have already cleared while this process was dead.
            ScheduleEnforcer.enforceNow(this);
        }
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        countdownHandler.removeCallbacksAndMessages(null);
        releaseAudioFocus();
        restoreMusicVolume();
        removeOverlay();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Lock Overlay", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(channel);
        }
    }

    private android.app.Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Screen Locker")
                .setContentText("Lock overlay active")
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .build();
    }

    // ---- Window management ----

    private void showOverlay() {
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (root != null) {
            removeOverlay();
        }

        // minSdk is 26 (Build.VERSION_CODES.O) so TYPE_APPLICATION_OVERLAY is
        // always available — no need for the deprecated TYPE_SYSTEM_ALERT
        // fallback a lower minSdk would have required (P2 #17).
        int type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.CENTER;

        root = new FrameLayout(this);
        root.setBackgroundColor(new SettingsStore(this).getLockBgColor());
        showLockContent();

        windowManager.addView(root, params);
        applyImmersiveMode();
        Log.i(TAG, "Overlay added, type=" + type + ", forcedMessage=" + forcedMessage);
    }

    void removeOverlay() {
        if (windowManager != null && root != null) {
            windowManager.removeView(root);
            root = null;
        }
    }

    // ---- Screen: normal lock content + gear ----

    private void showLockContent() {
        root.removeAllViews();
        tapTimestamps.clear();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams contentParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(content, contentParams);

        SettingsStore appearanceStore = new SettingsStore(this);
        Typeface font = typefaceFor(appearanceStore.getLockFont());
        int textColor = appearanceStore.getLockTextColor();

        if (forcedMessage != null && !forcedMessage.trim().isEmpty()) {
            TextView forced = textView(forcedMessage, Color.YELLOW, 28);
            forced.setTypeface(font);
            content.addView(forced);
        }
        TextView standard = textView(
                standardMessage != null && !standardMessage.isEmpty()
                        ? standardMessage : Localization.tr(this, R.string.lock_default_message),
                textColor, 24);
        standard.setTypeface(font);
        content.addView(standard);

        countdownLabel = textView("", Color.LTGRAY, 20);
        countdownLabel.setTypeface(font);
        content.addView(countdownLabel);
        countdownHandler.removeCallbacks(countdownTick);
        countdownHandler.post(countdownTick);

        // Gear icon, bottom-right (spec 3.4).
        TextView gear = new TextView(this);
        gear.setText("⚙");
        gear.setTextColor(Color.WHITE);
        gear.setTextSize(26);
        int gearPad = DisplayUtil.dp(this, 21);
        gear.setPadding(gearPad, gearPad, gearPad, gearPad);
        FrameLayout.LayoutParams gearParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        root.addView(gear, gearParams);

        addressLabel = new TextView(this);
        String addr = WebServerService.getBoundAddress();
        addressLabel.setText(addr != null ? WebServerService.formatAddresses() : "Web server: off");
        addressLabel.setTextColor(Color.LTGRAY);
        addressLabel.setTextSize(14);
        int addrPad = DisplayUtil.dp(this, 11);
        addressLabel.setPadding(addrPad, addrPad, addrPad, addrPad);
        addressLabel.setVisibility(View.GONE);
        FrameLayout.LayoutParams addrParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        addrParams.bottomMargin = DisplayUtil.dp(this, 60);
        root.addView(addressLabel, addrParams);

        gear.setOnClickListener(v -> {
            addressLabel.setVisibility(View.VISIBLE);
            onHiddenTap();
        });
        addressLabel.setOnClickListener(v -> onHiddenTap());
    }

    static final long COUNTDOWN_SHOW_WITHIN_MS = 60 * 60_000L;

    /**
     * Live countdown to next unlock. Self-stops once the lock screen is
     * navigated away from (countdownLabel gets detached by removeAllViews).
     */
    private void updateCountdown() {
        if (countdownLabel == null || countdownLabel.getParent() == null) {
            return;
        }
        Long remainingMs = computeCountdownMillis(this, java.time.LocalDateTime.now());
        countdownLabel.setText(remainingMs != null ? formatCountdown(remainingMs) : "");
        countdownHandler.postDelayed(countdownTick, 1000);
    }

    /**
     * Pure "how much time, if any, should the countdown show" logic, pulled
     * out of updateCountdown() so it's testable without a real overlay
     * window (mirrors ScheduleChecker's own now-as-a-parameter pattern).
     * Null means "don't show a countdown".
     *
     * Two different locks, two different countdown rules — a quick/forced
     * lock (3.3) is a short, deliberately-set duration where the remaining
     * time is the whole point, so it counts down from the moment it's set.
     * A schedule lock can span many hours (e.g. overnight) where a constant
     * countdown would just be noise for most of it — so it only appears
     * once there's under an hour left, same spirit as spec 3.4 point 3's
     * original "live countdown to next unlock" but scoped down to when a
     * parent/kid would actually want to watch it tick.
     */
    static Long computeCountdownMillis(android.content.Context context, java.time.LocalDateTime now) {
        SettingsStore store = new SettingsStore(context);
        long nowMillis = now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        if (store.isForcedLock()) {
            long forcedUntil = store.getForcedLockUntil();
            // 0 means "until next scheduled unlock" with no schedule to
            // resolve that to a real timestamp (LockController.lockNow) —
            // there's no known end to count down to.
            return forcedUntil > 0 ? forcedUntil - nowMillis : null;
        }
        if (ScheduleChecker.isLockedAt(context, now)) {
            long remaining = ScheduleChecker.computeNextBoundaryMillis(context, now) - nowMillis;
            return remaining <= COUNTDOWN_SHOW_WITHIN_MS ? remaining : null;
        }
        return null;
    }

    private static String formatCountdown(long millis) {
        long totalSeconds = Math.max(0, millis) / 1000;
        long h = totalSeconds / 3600;
        long m = (totalSeconds % 3600) / 60;
        long s = totalSeconds % 60;
        return String.format("%02d:%02d:%02d", h, m, s);
    }

    private void onHiddenTap() {
        SettingsStore store = new SettingsStore(this);
        long now = System.currentTimeMillis();
        if (now < store.getMathLockoutUntil()) {
            // Locked out from a previous wrong math answer — ignore entirely,
            // no feedback (spec 4.3: must restart from scratch after timeout anyway).
            return;
        }

        tapTimestamps.add(now);
        tapTimestamps.removeIf(t -> now - t > TAP_WINDOW_MS);
        Log.d(TAG, "onHiddenTap: count=" + tapTimestamps.size());

        if (tapTimestamps.size() >= TAPS_REQUIRED) {
            tapTimestamps.clear();
            showConfirmDialog();
        }
    }

    // ---- Screen: "Are you sure?" ----

    private void showConfirmDialog() {
        root.removeAllViews();
        LinearLayout content = centeredColumn();

        content.addView(textView(Localization.tr(this, R.string.confirm_are_you_sure), Color.WHITE, 26));

        String[] confirmWords = Localization.localizedContext(this).getResources()
                .getStringArray(R.array.confirm_words);
        EditText input = new EditText(this);
        input.setHint("type: " + String.join(" / ", confirmWords));
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.GRAY);
        input.setWidth(DisplayUtil.dp(this, 400));
        input.setGravity(Gravity.CENTER);
        addCentered(content, input);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button back = new Button(this);
        back.setText(Localization.tr(this, R.string.back_button));
        back.setOnClickListener(v -> showLockContent());
        Button ok = new Button(this);
        ok.setText(Localization.tr(this, R.string.ok_button));
        ok.setOnClickListener(v -> {
            String text = input.getText().toString().trim().toLowerCase();
            boolean matches = false;
            for (String word : confirmWords) {
                if (text.equals(word)) {
                    matches = true;
                    break;
                }
            }
            if (matches) {
                showMathChallenge();
            } else {
                // Wrong text: just closes, no penalty (spec 4.3).
                showLockContent();
            }
        });
        row.addView(back);
        row.addView(ok);
        addCentered(content, row);
    }

    /** Plain content.addView(child) left the EditText/button-row children of
     * these dialogs flush against the left edge instead of centered with the
     * rest of the screen — explicit center gravity on each child fixes it
     * regardless of why the parent's own gravity wasn't enough. */
    private void addCentered(LinearLayout parent, View child) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        parent.addView(child, params);
    }

    // ---- Screen: multiplication challenge ----

    private void showMathChallenge() {
        root.removeAllViews();
        LinearLayout content = centeredColumn();

        SecureRandom rnd = new SecureRandom();
        int[] range = MathDifficulty.factorRangeForAge(new SettingsStore(this).getChildAge());
        int span = range[1] - range[0] + 1;
        int a = range[0] + rnd.nextInt(span);
        int b = range[0] + rnd.nextInt(span);
        mathAnswer = a * b;

        content.addView(textView(a + " × " + b + " = ?", Color.WHITE, 30));

        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setTextColor(Color.WHITE);
        input.setWidth(DisplayUtil.dp(this, 200));
        input.setGravity(Gravity.CENTER);
        addCentered(content, input);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button back = new Button(this);
        back.setText(Localization.tr(this, R.string.back_button));
        // P2 #19: Back used to close with no penalty, letting a child re-roll
        // for an easier problem instantly instead of actually answering —
        // defeats the whole point of sizing difficulty to their age. Now
        // costs the same 5-minute lockout as a wrong answer.
        back.setOnClickListener(v -> {
            applyMathLockout();
            showLockContent();
        });
        Button ok = new Button(this);
        ok.setText(Localization.tr(this, R.string.ok_button));
        ok.setOnClickListener(v -> {
            String answerText = input.getText().toString().trim();
            boolean correct;
            try {
                correct = Integer.parseInt(answerText) == mathAnswer;
            } catch (NumberFormatException e) {
                correct = false;
            }
            if (correct) {
                showResultButtons();
            } else {
                applyMathLockout();
                showLockContent();
            }
        });
        row.addView(back);
        row.addView(ok);
        addCentered(content, row);
    }

    private void applyMathLockout() {
        SettingsStore store = new SettingsStore(this);
        store.setMathLockoutUntil(System.currentTimeMillis() + MATH_LOCKOUT_MS);
        Log.w(TAG, "Wrong math answer (or Back) — 5 minute lockout on the recovery flow");
    }

    // ---- Screen: Reset Password / Admin ----

    private void showResultButtons() {
        root.removeAllViews();
        LinearLayout content = centeredColumn();
        content.addView(textView(Localization.tr(this, R.string.choose_action), Color.WHITE, 24));

        Button resetBtn = new Button(this);
        resetBtn.setText(Localization.tr(this, R.string.reset_password_button));
        resetBtn.setOnClickListener(v -> showPasswordReset());
        content.addView(resetBtn);

        Button adminBtn = new Button(this);
        adminBtn.setText(Localization.tr(this, R.string.admin_panel_button));
        adminBtn.setOnClickListener(v -> openAdminPanel());
        content.addView(adminBtn);

        Button back = new Button(this);
        back.setText(Localization.tr(this, R.string.back_button));
        back.setOnClickListener(v -> showLockContent());
        content.addView(back);
    }

    private void showPasswordReset() {
        SettingsStore store = new SettingsStore(this);
        String newPassword = PasswordUtil.randomPassword();
        String salt = PasswordUtil.randomSalt();
        store.setPassword(PasswordUtil.hash(newPassword, salt), salt);
        store.clearSession();
        store.resetLockout();
        Log.w(TAG, "Password reset via recovery flow (math challenge passed on-device)");
        EmailSender.sendAsync(this, "Web admin password was reset",
                "Someone reset the web admin password directly on the tablet "
                        + "(gear icon + hidden gesture + math challenge). "
                        + "The new password is:\n\n" + newPassword
                        + "\n\nIf this wasn't you, note that whoever did this now has full "
                        + "access to this app's web admin panel.",
                (success, error) -> Log.i(TAG, "Password reset email: "
                        + (success ? "sent" : "failed (" + error + ")")));

        root.removeAllViews();
        LinearLayout content = centeredColumn();
        content.addView(textView(Localization.tr(this, R.string.new_web_password_label), Color.WHITE, 22));
        content.addView(textView(newPassword, Color.YELLOW, 32));
        content.addView(textView(Localization.tr(this, R.string.write_down_notice),
                Color.LTGRAY, 14));
        Button done = new Button(this);
        done.setText(Localization.tr(this, R.string.done_button));
        done.setOnClickListener(v -> showLockContent());
        content.addView(done);
    }

    private void openAdminPanel() {
        removeOverlay();
        Intent intent = new Intent(this, AdminActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        // AdminActivity calls ScheduleEnforcer.enforceNow() on close, which
        // restarts this service (re-adding the overlay) if still needed.
    }

    // ---- View helpers ----

    private LinearLayout centeredColumn() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams contentParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(content, contentParams);
        return content;
    }

    private static Typeface typefaceFor(String font) {
        if (font == null) return Typeface.DEFAULT;
        switch (font) {
            case "sans": return Typeface.SANS_SERIF;
            case "serif": return Typeface.SERIF;
            case "monospace": return Typeface.MONOSPACE;
            default: return Typeface.DEFAULT;
        }
    }

    private TextView textView(String text, int color, float size) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(size);
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    // ---- Audio / media (unchanged from earlier PoC rounds) ----

    private void requestExclusiveAudioFocus() {
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusChange ->
                            Log.i(TAG, "onAudioFocusChange: " + focusChange))
                    .build();
            int result = audioManager.requestAudioFocus(focusRequest);
            Log.i(TAG, "requestAudioFocus result=" + result);
        }
    }

    private void releaseAudioFocus() {
        if (audioManager != null && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
    }

    private void muteMusicStream() {
        if (audioManager == null) {
            audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        }
        savedMusicVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
        Log.i(TAG, "Muted STREAM_MUSIC, savedVolume=" + savedMusicVolume);
    }

    private void restoreMusicVolume() {
        if (audioManager != null && savedMusicVolume >= 0) {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, savedMusicVolume, 0);
            Log.i(TAG, "Restored STREAM_MUSIC to " + savedMusicVolume);
        }
    }

    private void pauseActiveMediaSessions() {
        try {
            MediaSessionManager msm = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            ComponentName listener = new ComponentName(this, MediaListenerService.class);
            List<MediaController> controllers = msm.getActiveSessions(listener);
            Log.i(TAG, "Active media sessions: " + controllers.size());
            for (MediaController controller : controllers) {
                Log.i(TAG, "Pausing media session: " + controller.getPackageName());
                controller.getTransportControls().pause();
            }
        } catch (SecurityException e) {
            Log.w(TAG, "No notification listener access — cannot pause media sessions");
        }
    }

    private void applyImmersiveMode() {
        root.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        root.setOnSystemUiVisibilityChangeListener(visibility -> {
            if (root != null && (visibility & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0) {
                root.setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            }
        });
    }
}
