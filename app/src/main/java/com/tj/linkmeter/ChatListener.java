package com.tj.linkmeter;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Phone only, round 56: reads the messaging app's notifications for the tablet's Texts tab (chats, RCS, are never in Android's messages
 * database). Bound while "Let the tablet use my texts" is on (see {@link ChatHub}); every other app's notification is passed over at once.
 * Needs notification access, which the phone's Texts button (or the tablet's "Allow on the phone") gives through Shizuku.
 */
public final class ChatListener extends NotificationListenerService {
    private static ChatHub hub() {
        return ChatHub.peek();
    }

    @Override
    public void onListenerConnected() {
        // Android binds it after a restart of the phone or of this app, before the tablet asked for anything: it listens from then on if
        // Texts is switched on, and lets go at once if not (ChatHub.connected)
        ChatHub.get(this).connected(this);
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
