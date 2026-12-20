package com.tj.linkmeter;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.provider.ContactsContract;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Phone only, round 56. Chat (RCS) messages from the messaging app's notifications, for the tablet's Texts tab (see
 * docs/TEXTS_CHATS_R56.md). {@link ChatListener} is bound ONLY while the tablet uses Texts: the first /sms/* request asks Android to bind
 * it ({@link #use}); when the tablet stopped asking ({@link TextsIdle}) it lets go ({@link #sleep}, requestUnbind). Bound, it reads the
 * notifications still waiting (every unread chat is one) and the new ones as they come, and keeps them in {@link ChatLog}. Unbound, Android
 * does not call it at all. The reply and "Mark as read" buttons of the notifications are kept (in memory) so the tablet can use them.
 */
final class ChatHub implements SmsApi.Chats {
    /** The messaging apps whose notifications are read. */
    static final Set<String> APPS = new HashSet<>(java.util.Arrays.asList("com.google.android.apps.messaging", "com.samsung.android.messaging"));
    /** Android's own number for these buttons (Notification.Action.SEMANTIC_ACTION_REPLY / _MARK_AS_READ, API 28). */
    private static final int SEMANTIC_REPLY = 1;
    private static final int SEMANTIC_MARK_AS_READ = 2;
    /** Undecided messages are asked about at most this often. */
    private static final long RECHECK_MS = 5_000;
    /** The buttons of this many conversations are kept. */
    private static final int MAX_BUTTONS = 200;

    private static ChatHub hub;

    static synchronized ChatHub get(Context c) {
        if (hub == null) {
            hub = new ChatHub(c.getApplicationContext());
        }
        return hub;
    }

    /** null when Texts was never used in this process (so the listener, bound after a restart, has nothing to wake). */
    static synchronized ChatHub peek() {
        return hub;
    }

    /** A conversation's buttons, from its newest notification. */
    private static final class Buttons {
        Notification.Action reply;
        Notification.Action read;
        /** The notification is still on the phone. */
        boolean active;
    }

    private final Context ctx;
    private final ChatLog log;
    private final Map<String, Buttons> buttons = new LinkedHashMap<String, Buttons>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Buttons> eldest) {
            return size() > MAX_BUTTONS;
        }
    };
    /** The bound listener, null while unbound. */
    private volatile ChatListener live;
    private volatile long rebindAt = -1_000_000;
    private volatile Runnable onChange;
    /** One worker thread for reading notifications and the file; it ends after 20 s with nothing to do. */
    private final ThreadPoolExecutor work = new ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>());

    private ChatHub(Context app) {
        ctx = app;
        log = new ChatLog(new File(new File(app.getFilesDir(), "chats"), "log.json"), System::currentTimeMillis);
        work.allowCoreThreadTimeOut(true);
    }

    /** Who to tell when the chats changed (the tablet's waiting request answers at once). */
    void setChangeListener(Runnable r) {
        onChange = r;
    }

    private void changed() {
        Runnable r = onChange;
        if (r != null) {
            r.run();
        }
    }

    static ComponentName component(Context c) {
        return new ComponentName(c, ChatListener.class);
    }

    /** May LinkMeter read notifications (Settings > Notifications > Device and app notifications, or Shizuku's grant)? */
    static boolean granted(Context c) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            return nm != null && nm.isNotificationListenerAccessGranted(component(c));
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------ waking and sleeping

    @Override
    public void use() {
        if (live != null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - rebindAt < 10_000 || !granted(ctx)) {
            return; // asked a moment ago (binding takes a moment), or not allowed
        }
        rebindAt = now;
        try {
            NotificationListenerService.requestRebind(component(ctx));
        } catch (RuntimeException e) {
            // not allowed after all: the state says so
        }
    }

    /** The tablet stopped using Texts: the listener lets go (Android stops calling it), and so does the worker thread. */
    void sleep() {
        ChatListener l = live;
        live = null;
        rebindAt = -1_000_000;
        if (l != null) {
            try {
                l.requestUnbind();
            } catch (RuntimeException e) {
                // already unbound
            }
        }
    }

    /** Called by the listener when Android bound it. */
    void connected(final ChatListener l) {
        if (!SmsService.textsAwake()) {
            // bound by Android on its own (after a restart, or after access was given): Texts is not in use, so it lets go at once
            try {
                l.requestUnbind();
            } catch (RuntimeException e) {
                // nothing to do
            }
            return;
        }
        live = l;
        work.execute(() -> snapshot(l));
    }

    void disconnected(ChatListener l) {
        if (live == l) {
            live = null;
        }
    }

    /** Everything the messaging app still shows (every unread chat), and what was read on the phone meanwhile. */
    private void snapshot(ChatListener l) {
        StatusBarNotification[] all;
        try {
            all = l.getActiveNotifications();
        } catch (RuntimeException e) {
            return; // unbound meanwhile
        }
        boolean any = false;
        Set<String> active = new HashSet<>();
        synchronized (buttons) {
            for (Buttons b : buttons.values()) {
                b.active = false;
            }
        }
        if (all != null) {
            for (StatusBarNotification sbn : all) {
                if (sbn == null || !APPS.contains(sbn.getPackageName())) {
                    continue;
                }
                ChatLog.Note n = read(sbn);
                if (n != null) {
                    active.add(n.conv);
                    any |= log.take(n);
                }
            }
        }
        any |= log.syncActive(active);
        if (any) {
            changed();
        }
    }

    void posted(final StatusBarNotification sbn) {
        if (live == null) {
            return;
        }
        work.execute(() -> {
            ChatLog.Note n = read(sbn);
            if (n != null && log.take(n)) {
                changed();
            }
        });
    }

    void removed(final StatusBarNotification sbn) {
        if (live == null) {
            return;
        }
        work.execute(() -> {
            String conv = convOf(sbn);
            if (conv == null) {
                return;
            }
            synchronized (buttons) {
                Buttons b = buttons.get(conv);
                if (b != null) {
                    b.active = false; // the buttons are kept: a reply button usually still works after the notification went
                }
            }
            if (log.markRead(conv)) { // read or swiped away on the phone
                changed();
            }
        });
    }

    // ------------------------------------------------------------ reading a notification

    private static String convOf(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return null;
        }
        String shortcut = n.getShortcutId();
        String which = shortcut != null && !shortcut.isEmpty() ? "s:" + shortcut : "n:" + sbn.getTag() + ":" + sbn.getId();
        return ChatLog.convId(sbn.getPackageName(), which);
    }

    private static String str(CharSequence s) {
        return s == null ? "" : s.toString();
    }

    /** The messages of a MessagingStyle notification, or null for any other (a summary, "Sending failed", a download). */
    private ChatLog.Note read(StatusBarNotification sbn) {
        try {
            Notification n = sbn.getNotification();
            String conv = convOf(sbn);
            if (conv == null || n.extras == null) {
                return null;
            }
            Bundle x = n.extras;
            Parcelable[] arr = x.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (arr == null || arr.length == 0) {
                return null;
            }
            ChatLog.Note note = new ChatLog.Note();
            note.conv = conv;
            CharSequence title = x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
            if (title == null) {
                title = x.getCharSequence(Notification.EXTRA_TITLE);
            }
            note.title = str(title);
            note.group = x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false);
            Person self = x.getParcelable(Notification.EXTRA_MESSAGING_PERSON);
            Uri personUri = null;
            for (Parcelable p : arr) {
                if (!(p instanceof Bundle)) {
                    continue;
                }
                Bundle b = (Bundle) p;
                ChatLog.Line l = new ChatLog.Line();
                l.text = str(b.getCharSequence("text"));
                l.time = b.getLong("time", 0);
                Person who = b.getParcelable("sender_person");
                CharSequence whoName = b.getCharSequence("sender");
                l.mine = (who == null && whoName == null) || (who != null && self != null && samePerson(who, self));
                l.sender = l.mine ? "" : who != null ? str(who.getName()) : str(whoName);
                String type = b.getString("type");
                l.media = type != null && !type.startsWith("text/");
                if (!l.mine && who != null && who.getUri() != null && personUri == null) {
                    try {
                        personUri = Uri.parse(who.getUri());
                    } catch (RuntimeException e) {
                        // not a uri
                    }
                }
                note.lines.add(l);
            }
            if (!note.group) {
                String num = numberOf(personUri);
                if (!num.isEmpty()) {
                    note.number = num;
                    note.addrKey = PhoneNumbers.key(num);
                }
            }
            keepButtons(conv, n);
            return note;
        } catch (RuntimeException e) {
            return null; // a notification that cannot be read is passed over
        }
    }

    private static boolean samePerson(Person a, Person b) {
        if (a.getKey() != null && a.getKey().equals(b.getKey())) {
            return true;
        }
        return a.getKey() == null && b.getKey() == null && str(a.getName()).equals(str(b.getName())) && !str(a.getName()).isEmpty();
    }

    /** The number behind a person's uri: "tel:..." itself, or the first number of the contact it points to; "" when unknown. */
    private String numberOf(Uri u) {
        if (u == null) {
            return "";
        }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
        if (scheme.equals("tel")) {
            return PhoneNumbers.forSending(u.getSchemeSpecificPart());
        }
        if (!scheme.equals("content") || !ContactsContract.AUTHORITY.equals(u.getAuthority())
                || !SmsAccess.has(ctx, android.Manifest.permission.READ_CONTACTS)) {
            return "";
        }
        ContentResolver cr = ctx.getContentResolver();
        try {
            Uri contact = ContactsContract.Contacts.lookupContact(cr, u);
            if (contact == null) {
                return "";
            }
            String id = contact.getLastPathSegment();
            try (Cursor c = cr.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[] {ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY},
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?", new String[] {id},
                    ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY + " DESC")) {
                if (c != null && c.moveToFirst() && !c.isNull(0)) {
                    return PhoneNumbers.forSending(c.getString(0));
                }
            }
        } catch (RuntimeException e) {
            // no such contact, or not allowed
        }
        return "";
    }

    private void keepButtons(String conv, Notification n) {
        Buttons b = new Buttons();
        b.active = true;
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                if (a == null || a.actionIntent == null) {
                    continue;
                }
                int sem = a.getSemanticAction();
                RemoteInput[] in = a.getRemoteInputs();
                boolean typed = false;
                if (in != null) {
                    for (RemoteInput r : in) {
                        typed |= r.getAllowFreeFormInput();
                    }
                }
                String t = str(a.title).toLowerCase(Locale.ROOT);
                if ((sem == SEMANTIC_REPLY || (sem == 0 && typed)) && typed && b.reply == null) {
                    b.reply = a;
                } else if ((sem == SEMANTIC_MARK_AS_READ || (sem == 0 && t.contains("read"))) && (in == null || in.length == 0) && b.read == null) {
                    b.read = a;
                }
            }
        }
        synchronized (buttons) {
            Buttons old = buttons.remove(conv);
            if (old != null) { // a newer notification without one of the buttons keeps the older one
                if (b.reply == null) {
                    b.reply = old.reply;
                }
                if (b.read == null) {
                    b.read = old.read;
                }
            }
            buttons.put(conv, b);
        }
    }

    // ------------------------------------------------------------ SmsApi.Chats

    @Override
    public int state() {
        return granted(ctx) ? Sms.CHATS_ON : Sms.CHATS_OFF;
    }

    @Override
    public String note() {
        return granted(ctx) ? "" : "Chats (RCS) are not shown yet: the phone has not given LinkMeter notification access.";
    }

    @Override
    public String stamp() {
        return Long.toString(log.version());
    }

    /** Decides the young messages (does the database have a copy?), then hands them all out. */
    @Override
    public List<ChatLog.Entry> entries() {
        List<ChatLog.Entry> all = log.all();
        long now = System.currentTimeMillis();
        Map<Long, Integer> kinds = new HashMap<>();
        SmsBackend db = SmsService.backend(ctx);
        for (ChatLog.Entry e : all) {
            if (e.kind != ChatLog.KIND_UNKNOWN || (e.checked > 0 && now - e.checked < RECHECK_MS)) {
                continue;
            }
            Boolean copy = db.hasCopy(e.text, e.time, e.mine, e.media);
            if (copy == null) {
                continue; // could not ask: undecided, shown, asked again later
            }
            int k = ChatMerge.decide(e, now, copy);
            kinds.put(e.n, k);
            e.kind = k;
        }
        if (!kinds.isEmpty()) {
            log.classify(kinds, now);
        }
        return all;
    }

    @Override
    public List<ChatLog.Conv> convs() {
        return log.convs();
    }

    @Override
    public Sms.SendResult reply(String conv, String text) {
        Sms.SendResult r = new Sms.SendResult();
        Notification.Action a;
        synchronized (buttons) {
            Buttons b = buttons.get(conv);
            a = b == null ? null : b.reply;
        }
        if (a == null) {
            r.error = "This chat's reply button is not on the phone now (open it once in the Messages app, or use the Messages app button).";
            return r;
        }
        ChatLog.Entry mine = log.addMine(conv, text, System.currentTimeMillis());
        try {
            RemoteInput[] inputs = a.getRemoteInputs();
            Intent fill = new Intent();
            Bundle results = new Bundle();
            for (RemoteInput in : inputs) {
                results.putCharSequence(in.getResultKey(), text);
            }
            RemoteInput.addResultsToIntent(inputs, fill, results);
            RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT);
            a.actionIntent.send(ctx, 0, fill);
            r.ok = true;
            r.id = mine.id();
            changed();
        } catch (PendingIntent.CanceledException | RuntimeException e) {
            log.forget(mine.n);
            synchronized (buttons) {
                Buttons b = buttons.get(conv);
                if (b != null && b.reply == a) {
                    b.reply = null; // it does not work any more
                }
            }
            r.error = "The Messages app no longer takes an answer to this chat from here. Use the Messages app button.";
        }
        return r;
    }

    @Override
    public boolean markRead(String conv) {
        Notification.Action a;
        boolean active;
        synchronized (buttons) {
            Buttons b = buttons.get(conv);
            a = b == null ? null : b.read;
            active = b != null && b.active;
        }
        boolean pressed = false;
        if (a != null && active) { // only a notification that is still there: an old button could mark newer messages read
            try {
                a.actionIntent.send();
                pressed = true;
            } catch (PendingIntent.CanceledException | RuntimeException e) {
                // gone: the conversation is marked read here anyway
            }
        }
        if (log.markRead(conv)) {
            changed();
        }
        return pressed;
    }

    @Override
    public List<String> remove(List<String> ids, List<String> convs) {
        List<String> done = log.remove(ids, convs);
        changed();
        return done;
    }
}
