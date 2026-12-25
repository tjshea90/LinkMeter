package com.tj.linkmeter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Person;
import android.os.Process;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

/**
 * Round 71 ("I got text messages from 3 people on my phone but none of them showed up"): a chat (RCS) exists only as the messaging app's
 * notification, so the phone must keep it WHEN IT ARRIVES, also while the tablet is not looking at Texts, and also when it is opened on
 * the phone before the tablet ever looks. Runs the real ChatListener and ChatHub; no tablet request is made before the messages come.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ChatCatchPreviewTest {
    private static final String GM = "com.google.android.apps.messaging";

    @SuppressWarnings("deprecation")
    private static StatusBarNotification chat(int id, String from, String text) throws Exception {
        android.content.Context c = RuntimeEnvironment.getApplication();
        Person me = new Person.Builder().setName("Me").setKey("me").build();
        Person them = new Person.Builder().setName(from).setKey(from).build();
        Notification n = new Notification.Builder(c, "x")
                .setStyle(new Notification.MessagingStyle(me).addMessage(text, System.currentTimeMillis(), them))
                .build();
        return StatusBarNotification.class
                .getConstructor(String.class, String.class, int.class, String.class, int.class, int.class, int.class,
                        Notification.class, android.os.UserHandle.class, long.class)
                .newInstance(GM, GM, id, "t" + id, 1000, 1, 0, n, Process.myUserHandle(), System.currentTimeMillis());
    }

    /** The kept words, once the hub's worker thread is through. */
    private static List<String> kept(int atLeast) throws InterruptedException {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            out.clear();
            ShadowLooper.idleMainLooper(5, java.util.concurrent.TimeUnit.SECONDS); // a removal counts after 3 s
            for (ChatLog.Entry e : ChatHub.get(RuntimeEnvironment.getApplication()).entries()) {
                out.add(e.text + (e.unread ? "" : " (read)"));
            }
            if (out.size() >= atLeast) {
                break;
            }
            Thread.sleep(20);
        }
        return out;
    }

    /** Each test is a phone process of its own: the one hub of the last test goes. */
    @org.junit.Before
    public void freshProcess() throws Exception {
        for (String[] f : new String[][] {{"com.tj.linkmeter.ChatHub", "hub"}, {"com.tj.linkmeter.SmsService", "backend"}}) {
            java.lang.reflect.Field field = Class.forName(f[0]).getDeclaredField(f[1]);
            field.setAccessible(true);
            field.set(null, null);
        }
        new java.io.File(RuntimeEnvironment.getApplication().getFilesDir(), "chats/log.json").delete();
    }

    /** The phone's messages database: one received text while {@link #row} is set, none after it was deleted. */
    public static final class Texts extends android.content.ContentProvider {
        static volatile String row;

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public android.database.Cursor query(android.net.Uri uri, String[] projection, String selection, String[] args, String sort) {
            android.database.MatrixCursor m = new android.database.MatrixCursor(new String[] {"_id", "body", "type"});
            if ("sms".equals(uri.getAuthority()) && row != null) {
                m.addRow(new Object[] {1, row, 1});
            }
            return m;
        }

        @Override
        public String getType(android.net.Uri uri) {
            return null;
        }

        @Override
        public android.net.Uri insert(android.net.Uri uri, android.content.ContentValues values) {
            return null;
        }

        @Override
        public int delete(android.net.Uri uri, String s, String[] a) {
            return 0;
        }

        @Override
        public int update(android.net.Uri uri, android.content.ContentValues v, String s, String[] a) {
            return 0;
        }
    }

    /** A plain text whose notification is kept is known to be a text at once, so deleting it on the phone cannot turn it into a chat. */
    @Test
    public void aTextDeletedBeforeTheTabletLooksIsNotShownAsAChat() throws Exception {
        android.content.Context c = RuntimeEnvironment.getApplication();
        Cfg.setTextsOn(c, true);
        Shadows.shadowOf((android.app.Application) c).grantPermissions(android.Manifest.permission.READ_SMS);
        Robolectric.setupContentProvider(Texts.class, "sms");
        Robolectric.setupContentProvider(Texts.class, "mms");
        Texts.row = "a plain text";
        ChatListener l = Robolectric.buildService(ChatListener.class).create().get();
        l.onListenerConnected();
        l.onNotificationPosted(chat(9, "Pat", "a plain text"));
        Thread.sleep(1000);
        Texts.row = null; // deleted on the phone
        ShadowLooper.idleMainLooper(10, java.util.concurrent.TimeUnit.MINUTES);
        for (ChatLog.Entry e : ChatHub.get(c).entries()) {
            if (e.text.equals("a plain text")) {
                assertEquals(ChatLog.KIND_SMS, e.kind);
                return;
            }
        }
        org.junit.Assert.fail("not kept");
    }

    @Test
    public void chatsAreKeptWhileTheTabletIsNotLooking() throws Exception {
        android.content.Context c = RuntimeEnvironment.getApplication();
        Cfg.setTextsOn(c, true);
        Shadows.shadowOf(c.getSystemService(NotificationManager.class))
                .setNotificationListenerAccessGranted(new android.content.ComponentName(c, ChatListener.class), true);
        ChatListener l = Robolectric.buildService(ChatListener.class).create().get();
        l.onListenerConnected(); // as Android does after a restart of the phone: the tablet has not asked anything

        StatusBarNotification a = chat(1, "Alex", "are you coming");
        l.onNotificationPosted(a);
        assertEquals("[are you coming]", kept(1).toString());
        // opened on the phone before the tablet ever looked: it stays, as read
        l.onNotificationRemoved(a, null, 1);
        for (int i = 0; i < 100 && !kept(1).toString().contains("(read)"); i++) {
            Thread.sleep(20);
        }
        assertEquals("[are you coming (read)]", kept(1).toString());

        // the tablet looked and went away (Texts sleeps again): the next chat is still caught
        ChatHub.get(c).rest();
        l.onNotificationPosted(chat(2, "Sam", "call me"));
        assertTrue(kept(2).toString(), kept(2).contains("call me"));

        // "Let the tablet use my texts" off: nothing more is read
        Cfg.setTextsOn(c, false);
        l.onNotificationPosted(chat(3, "Kim", "secret"));
        Thread.sleep(200);
        assertEquals(2, kept(2).size());
    }
}
