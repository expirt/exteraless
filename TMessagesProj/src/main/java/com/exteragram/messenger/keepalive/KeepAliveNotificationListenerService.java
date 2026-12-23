package com.exteragram.messenger.keepalive;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import androidx.annotation.Keep;

import org.telegram.messenger.FileLog;

/**
 * Lightweight zero-overhead NotificationListenerService so Android's
 * NotificationManagerService keeps the app process bound in the background
 * once granted. Does NOT inspect, store, or forward notifications.
 */
@Keep
public class KeepAliveNotificationListenerService extends NotificationListenerService {

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        FileLog.d("KeepAliveNotificationListenerService: connected");
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        FileLog.d("KeepAliveNotificationListenerService: disconnected");
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        // Intentional no-op: do not inspect, store, or forward notifications.
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        // Intentional no-op: do not inspect, store, or forward notifications.
    }
}
