package com.tj.linkmeter;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Phone only, round 56: reads the messaging app's notifications for the tablet's Texts tab (chats, RCS, are never in Android's messages
 * database). Bound only while the tablet uses Texts (see {@link ChatHub}); every other app's notification is passed over at once. Needs
 * notification access, which the phone's Texts button (or the tablet's "Allow on the phone") gives through Shizuku.
 */
public final class ChatListener extends NotificationListenerService {
    private static ChatHub hub() {
        return ChatHub.peek();
    }

    @Override
    public void onListenerConnected() {
        ChatHub h = hub();
        if (h == null) {
            // Texts was never used in this process (Android binds every allowed listener after a restart): let go at once
            try {
                requestUnbind();
            } catch (RuntimeException e) {
                // nothing to do
            }
            return;
        }
        h.connected(this);
    }

    @Override
    public void onListenerDisconnected() {
        ChatHub h = hub();
        if (h != null) {
            h.disconnected(this);
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || !ChatHub.APPS.contains(sbn.getPackageName())) {
            return;
        }
        ChatHub h = hub();
        if (h != null) {
            h.posted(sbn);
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn, RankingMap rankingMap, int reason) {
        if (sbn == null || !ChatHub.APPS.contains(sbn.getPackageName())) {
            return;
        }
        ChatHub h = hub();
        if (h != null) {
            h.removed(sbn, reason); // review R15: a snooze is not a read
        }
    }
}
