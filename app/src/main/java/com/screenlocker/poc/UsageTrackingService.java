package com.screenlocker.poc;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

/**
 * Keeps a ScreenStateReceiver registered for as long as usage tracking
 * (dashboard "Usage tracking" card, for a Home Assistant integration) is
 * enabled. Deliberately independent of Wi-Fi state and WebServerService —
 * the screen-on/off accumulator has to keep counting even while the tablet
 * is off the home network (e.g. taken along on a trip); nothing here ever
 * tries to reach out anywhere itself, so there's no connection to retry and
 * nothing to loop on while offline. Whatever's piled up just answers the
 * next GET /api/usage that actually reaches it.
 */
public class UsageTrackingService extends Service {
    private static final String TAG = "UsageTrackingService";
    private static final String CHANNEL_ID = "usage_tracking_channel";

    private ScreenStateReceiver receiver;

    @Override
    public void onCreate() {
        super.onCreate();
        if (!new SettingsStore(this).isUsageTrackingEnabled()) {
            Log.i(TAG, "Usage tracking is off — not starting");
            stopNeverStarted();
            return;
        }

        createNotificationChannel();
        startForeground(AppIds.NOTIFICATION_USAGE_TRACKING, buildNotification());

        receiver = new ScreenStateReceiver();
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(receiver, filter);
        Log.i(TAG, "Usage tracking started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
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
        if (receiver != null) {
            unregisterReceiver(receiver);
        }
        Log.i(TAG, "Usage tracking stopped");
    }

    /** Same pattern as WebServerService.stopNeverStarted(): a service started
     * via startForegroundService() must call startForeground() within a few
     * seconds regardless of what it decides to do, or Android kills the
     * whole process. */
    private void stopNeverStarted() {
        createNotificationChannel();
        startForeground(AppIds.NOTIFICATION_USAGE_TRACKING, buildNotification());
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Usage Tracking", NotificationManager.IMPORTANCE_MIN);
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(channel);
        }
    }

    private android.app.Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Screen Locker")
                .setContentText("Usage tracking active")
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build();
    }
}
