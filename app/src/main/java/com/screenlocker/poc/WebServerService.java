package com.screenlocker.poc;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

/** Keeps the AdminWebServer (NanoHTTPD) alive as a foreground service. */
public class WebServerService extends Service {
    private static final String TAG = "WebServerService";
    private static final String CHANNEL_ID = "webserver_channel";
    public static final int PORT = 8080;

    private AdminWebServer server;
    private static volatile String boundIp;

    public static String getBoundAddress() {
        return boundIp != null ? boundIp + ":" + PORT : null;
    }

    /** The raw IP the web server is actually bound to right now (null if not
     * running) — the authoritative address for anything that needs to agree
     * with it exactly, like MdnsAdvertiser (P2 #17). */
    public static String getBoundIp() {
        return boundIp;
    }

    /** Non-null only while mDNS (spec 3.11) is enabled and actively advertising. */
    public static String getBoundMdnsAddress() {
        String host = MdnsAdvertiser.getActiveHostname();
        return (host != null && boundIp != null) ? host + ".local:" + PORT : null;
    }

    /**
     * "http://ip:port" plus " or http://hostname.local:port" whenever mDNS is
     * on — the one place that decides whether the second address shows up
     * anywhere at all, so every display spot stays in sync automatically.
     */
    public static String formatAddresses() {
        if (boundIp == null) return null;
        String ipPart = "http://" + getBoundAddress();
        String mdnsAddr = getBoundMdnsAddress();
        return mdnsAddr != null ? ipPart + " or http://" + mdnsAddr : ipPart;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();

        if (new SettingsStore(this).isWebServerDisabled()) {
            // 3.9: parent turned the web admin panel off (e.g. untrusted network).
            // Checked here, not just at the call sites that start this service,
            // so it also blocks Android's own START_STICKY auto-restart after the
            // process gets killed, and SystemEventReceiver/the home-screen safety net —
            // every path funnels through creating this service.
            Log.i(TAG, "Web server disabled by parent — not starting");
            boundIp = null;
            MdnsAdvertiser.stop();
            stopNeverStarted();
            return;
        }

        String ip = NetworkUtil.getWifiIpAddress(this);
        if (ip == null) {
            Log.w(TAG, "No Wi-Fi IP found — not starting web server");
            boundIp = null;
            MdnsAdvertiser.stop();
            stopNeverStarted();
            return;
        }

        startForeground(AppIds.NOTIFICATION_WEB_SERVER, buildNotification(ip));

        try {
            server = new AdminWebServer(this, ip, PORT);
            server.start();
            boundIp = ip;
            Log.i(TAG, "Web server started at http://" + ip + ":" + PORT);
            SettingsStore store = new SettingsStore(this);
            if (store.isMdnsEnabled()) {
                MdnsAdvertiser.start(this, store.getMdnsHostname(), PORT, ip);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to start web server", e);
            boundIp = null;
            stopSelf();
        }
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
        if (server != null) {
            server.stop();
        }
        MdnsAdvertiser.stop();
        boundIp = null;
        Log.i(TAG, "Web server stopped");
    }

    /**
     * When this service was started via startForegroundService() (SystemEventReceiver,
     * MainActivity's safety net) but decides not to actually run, Android still
     * requires startForeground() to be called within a few seconds — otherwise
     * it kills the whole process with ForegroundServiceDidNotStartInTimeException.
     * Satisfy that contract with a throwaway notification, then stop immediately.
     */
    private void stopNeverStarted() {
        startForeground(AppIds.NOTIFICATION_WEB_SERVER, buildNotification(null));
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Web Admin Server", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(channel);
        }
    }

    private android.app.Notification buildNotification(String ip) {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("ScreenLocker web admin")
                .setContentText(ip != null ? "http://" + ip + ":" + PORT : "Not running")
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .build();
    }
}
