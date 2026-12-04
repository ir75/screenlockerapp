package com.screenlocker.poc;

/**
 * Single registry for Android ID namespaces that silently collide if reused
 * carelessly: notification IDs (shared with the OS NotificationManager) and
 * PendingIntent/AlarmManager request codes. Add new ones here rather than as
 * a magic number next to whichever startForeground()/getBroadcast() call
 * needs one — that's exactly how two services ended up picking IDs
 * independently (P2 #13) with no single place to check for a collision
 * before adding a third.
 */
final class AppIds {
    private AppIds() {
    }

    // ---- Notification IDs ----
    static final int NOTIFICATION_LOCK_OVERLAY = 1;
    static final int NOTIFICATION_WEB_SERVER = 2;
    static final int NOTIFICATION_USAGE_TRACKING = 3;

    // ---- PendingIntent / AlarmManager request codes ----
    static final int REQUEST_CODE_SCHEDULE_ALARM = 100;
    static final int REQUEST_CODE_EMAIL_RETRY = 200;
}
