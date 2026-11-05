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

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();

        String ip = NetworkUtil.getWifiIpAddress(this);
        if (ip == null) {
            Log.w(TAG, "No Wi-Fi IP found — not starting web server");
            boundIp = null;
            stopSelf();
            return;
        }

        startForeground(2, buildNotification(ip));

        try {
            server = new AdminWebServer(this, ip, PORT);
            server.start();
            boundIp = ip;
            Log.i(TAG, "Web server started at http://" + ip + ":" + PORT);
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
        boundIp = null;
        Log.i(TAG, "Web server stopped");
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
                .setContentText("http://" + ip + ":" + PORT)
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .build();
    }
}
