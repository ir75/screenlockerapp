package com.screenlocker.poc;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

public class OverlayService extends Service {
    private static final String TAG = "OverlayService";
    private static final String CHANNEL_ID = "overlay_channel";

    /** Optional custom message for a forced/quick lock (spec 3.3 + 3.4). */
    public static final String EXTRA_FORCED_MESSAGE = "forced_message";
    /** Optional dynamic "locked until X" text computed from the schedule (spec 3.4 #2). */
    public static final String EXTRA_STANDARD_MESSAGE = "standard_message";

    private WindowManager windowManager;
    private LinearLayout overlayView;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private int savedMusicVolume = -1;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(1, buildNotification());
        requestExclusiveAudioFocus();
        muteMusicStream();
        pauseActiveMediaSessions();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String forcedMessage = intent != null ? intent.getStringExtra(EXTRA_FORCED_MESSAGE) : null;
        String standardMessage = intent != null ? intent.getStringExtra(EXTRA_STANDARD_MESSAGE) : null;
        showOverlay(forcedMessage, standardMessage);
        return START_NOT_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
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
                .setContentTitle("ScreenLocker PoC")
                .setContentText("Lock overlay active")
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .build();
    }

    private void showOverlay(String forcedMessage, String standardMessage) {
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        if (overlayView != null) {
            removeOverlay();
        }

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT;

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.CENTER;

        overlayView = new LinearLayout(this);
        overlayView.setOrientation(LinearLayout.VERTICAL);
        overlayView.setGravity(Gravity.CENTER);
        overlayView.setBackgroundColor(Color.BLACK);

        if (forcedMessage != null && !forcedMessage.trim().isEmpty()) {
            TextView forcedText = new TextView(this);
            forcedText.setText(forcedMessage);
            forcedText.setTextColor(Color.YELLOW);
            forcedText.setTextSize(28);
            forcedText.setGravity(Gravity.CENTER);
            overlayView.addView(forcedText);
        }

        TextView text = new TextView(this);
        text.setText(standardMessage != null && !standardMessage.isEmpty()
                ? standardMessage : "LOCKED (PoC)\nПриходи завтра в 8 утра");
        text.setTextColor(Color.WHITE);
        text.setTextSize(24);
        text.setGravity(Gravity.CENTER);
        overlayView.addView(text);

        Button closeButton = new Button(this);
        closeButton.setText("Close overlay (PoC exit)");
        closeButton.setOnClickListener(v -> stopSelf());
        overlayView.addView(closeButton);

        windowManager.addView(overlayView, params);
        applyImmersiveMode();
        Log.i(TAG, "Overlay added, type=" + type + ", forcedMessage=" + forcedMessage);
    }

    private void removeOverlay() {
        if (windowManager != null && overlayView != null) {
            windowManager.removeView(overlayView);
            overlayView = null;
        }
    }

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

    /**
     * Pauses whatever is playing system-wide via MediaSession transport controls —
     * the same mechanism behind the shade's play/pause card and Bluetooth remote
     * buttons. Requires the user to have granted Notification access to
     * MediaListenerService (Settings > Apps > Special access > Notification access);
     * without it getActiveSessions() throws SecurityException.
     */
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
        overlayView.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        overlayView.setOnSystemUiVisibilityChangeListener(visibility -> {
            if ((visibility & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0) {
                overlayView.setSystemUiVisibility(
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
