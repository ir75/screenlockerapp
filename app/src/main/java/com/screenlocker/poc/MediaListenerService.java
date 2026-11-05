package com.screenlocker.poc;

import android.service.notification.NotificationListenerService;

/**
 * Empty NotificationListenerService — its only purpose is to be an enabled
 * "notification access" grant, which is what MediaSessionManager.getActiveSessions()
 * requires as a ComponentName token to read system-wide active media sessions.
 */
public class MediaListenerService extends NotificationListenerService {
}
