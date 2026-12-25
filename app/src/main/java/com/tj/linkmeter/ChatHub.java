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
 * docs/TEXTS_CHATS_R56.md). {@link ChatListener} stays bound for as long as "Let the tablet use my texts" is on (round 71): a chat exists
 * nowhere but in its notification, so one that was opened on the phone while nobody listened was never seen on the tablet. Android calls it
 * only when a notification comes or goes; those of other apps are passed over at once. When the switch goes off, or the phone's service is
 * stopped, it lets go ({@link #release}); when the tablet stops asking ({@link TextsIdle}) only the memory goes ({@link #rest}). Bound, it
 * reads the notifications still waiting (every unread chat is one) and the new ones as they come, and keeps them in {@link ChatLog}. The
 * reply and "Mark as read" buttons of the notifications are kept (in memory) so the tablet can use them.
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

    private static final long BOOT_SETTLE_MS = 5 * 60_000L;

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
    /** Review R7: the first look of this bind is done (until then, what the buttons say about the phone may be old). */
    private volatile boolean looked;
    /** Review R15: when a conversation's notification went (it counts as read a few seconds later, unless it comes back). */
    private final Map<String, Long> goneAt = new HashMap<>();
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    /** Android keeps at most this many messages in a MessagingStyle notification (MessagingStyle.MAXIMUM_RETAINED_MESSAGES). */
    private static final int MAX_LINES = 25;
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
        if (live != null || !Cfg.textsOn(ctx)) {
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

    /** The tablet stopped using Texts: what was read into memory is written and let go. The listener stays: messages keep coming. */
    void rest() {
        try {
            log.unloadLater(); // round 58 (audit P2): written, and the parsed log let go while Texts sleeps (on the save thread: review R10)
        } catch (RuntimeException ignored) {
            // the file stays as it was
        }
    }

    /** Texts was switched off, or the phone's service stopped: the listener lets go (Android stops calling it). */
    void release() {
        ChatListener l = live;
        live = null;
        rest();
        looked = false;
        rebindAt = -1_000_000;
        synchronized (buttons) {
            for (Buttons b : buttons.values()) {
                b.active = false; // review R7: nobody watches the phone now; the next look says what is still there
            }
        }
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
        if (!Cfg.textsOn(ctx)) {
            // bound by Android on its own (after a restart, or after access was given) with Texts switched off: it lets go at once
            try {
                l.requestUnbind();
            } catch (RuntimeException e) {
                // nothing to do
            }
            return;
        }
        live = l;
        looked = false;
        work.execute(() -> {
            try {
                snapshot(l);
            } catch (RuntimeException e) {
                // review R6: one odd notification must not end the phone's app (an uncaught error on this thread would)
            }
            settle(true);
        });
    }

    void disconnected(ChatListener l) {
        if (live == l) {
            live = null;
            looked = false;
            use(); // round 71: not let go by us (release() forgets the listener first): ask for it again, or chats are missed
        }
    }

    /**
     * Round 71 (pre-release review): text or chat is decided NOW, not at the tablet's next visit. Hours later the phone's owner may have
     * deleted the text, and its notification's copy would then pass for a chat. The database's row can be a moment behind the
     * notification, so what is still undecided gets one more look after {@link ChatMerge#DECIDE_MS}. On the worker thread.
     */
    private void settle(boolean lookAgain) {
        try {
            boolean open = false;
            for (ChatLog.Entry e : entries()) {
                open |= e.kind == ChatLog.KIND_UNKNOWN;
            }
            if (open && lookAgain) {
                main.removeCallbacks(secondLook);
                main.postDelayed(secondLook, ChatMerge.DECIDE_MS + RECHECK_MS);
            }
        } catch (RuntimeException e) {
            // the tablet's visit decides then
        }
        restLater();
    }

    private final Runnable secondLook = () -> work.execute(() -> settle(false));

    /** How long after the last notification the parsed log is let go (a busy group chat must not read and write it for every line). */
    private static final long REST_AFTER_MS = 30_000;
    private final Runnable restNow = () -> {
        if (!SmsService.textsAwake()) {
            rest();
        }
    };

    /** A message that came while the tablet is not looking must not leave the whole parsed log in memory until the next visit. */
    private void restLater() {
        main.removeCallbacks(restNow);
        main.postDelayed(restNow, REST_AFTER_MS);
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
        if (all == null) {
            return; // review R6: not bound after all, or the system did not answer: that is not "nothing is on the phone"
        }
        for (StatusBarNotification sbn : all) {
            if (sbn == null || !APPS.contains(sbn.getPackageName())) {
                continue;
            }
            ChatLog.Note n = read(sbn);
            if (n != null) {
                active.add(n.conv);
                any |= log.take(n);
                if (!n.redacted && !n.lines.isEmpty() && n.lines.size() < MAX_LINES) {
                    long oldest = Long.MAX_VALUE;
                    for (ChatLog.Line ln : n.lines) {
                        oldest = Math.min(oldest, ln.time);
                    }
                    any |= log.readBefore(n.conv, oldest); // review R3: read on the phone while nobody listened
                }
            }
        }
        // round 71: just after the phone started, the messaging app may not have put its notifications back: none is not "read"
        if (SystemClock.elapsedRealtime() > BOOT_SETTLE_MS) {
            any |= log.syncActive(active);
        }
        if (live == l) {
            looked = true;
        }
        if (any) {
            changed();
        }
    }

    void posted(final StatusBarNotification sbn) {
        if (live == null || !Cfg.textsOn(ctx)) {
            return;
        }
        try {
            String c = convOf(sbn);
            if (c != null) {
                synchronized (goneAt) {
                    goneAt.remove(c); // review R15 / re-check N2: it came back (posted again): not read. Here, on the main thread, as the timer
                }
            }
        } catch (RuntimeException e) {
            // read below decides
        }
        work.execute(() -> {
            try {
                ChatLog.Note n = read(sbn);
                if (n != null) {
                    if (log.take(n)) {
                        changed();
                        settle(true);
                        return;
                    }
                }
            } catch (RuntimeException e) {
                // review R6: passed over
            }
            restLater();
        });
    }

    /** Review R15: a snooze is not a read; a removal counts as read only if the conversation is not posted again within 3 s. */
    private static final int REASON_SNOOZED = 18;
    private static final long GONE_GRACE_MS = 3_000;

    /**
     * Re-check N2: the removals that mean the person saw it (a tap, a swipe, clear all, the messaging app cancelling it after it was read,
     * a listener or the assistant cancelling it). Anything else (a snooze, the app being updated or suspended, lockdown, a timeout) is not
     * a read.
     */
    static boolean meansRead(int reason) {
        switch (reason) {
            case 1: // REASON_CLICK
            case 2: // REASON_CANCEL
            case 3: // REASON_CANCEL_ALL
            case 8: // REASON_APP_CANCEL
            case 9: // REASON_APP_CANCEL_ALL
            case 10: // REASON_LISTENER_CANCEL
            case 11: // REASON_LISTENER_CANCEL_ALL
            case 12: // REASON_GROUP_SUMMARY_CANCELED
            case 22: // REASON_ASSISTANT_CANCEL
                return true;
            default:
                return false;
        }
    }

    void removed(final StatusBarNotification sbn, int reason) {
        if (live == null || reason == REASON_SNOOZED || !meansRead(reason)) {
            return;
        }
        final String conv;
        try {
            conv = convOf(sbn);
        } catch (RuntimeException e) {
            return;
        }
        if (conv == null) {
            return;
        }
        final long at = SystemClock.elapsedRealtime();
        synchronized (buttons) {
            Buttons b = buttons.get(conv);
            if (b != null) {
                b.active = false; // the buttons are kept: a reply button usually still works after the notification went
            }
        }
        synchronized (goneAt) {
            goneAt.put(conv, at);
        }
        main.postDelayed(() -> {
            synchronized (goneAt) {
                Long when = goneAt.get(conv);
                if (when == null || when != at) {
                    return; // posted again, or a newer removal decides
                }
                goneAt.remove(conv);
            }
            work.execute(() -> {
                try {
                    if (log.markRead(conv)) { // read or swiped away on the phone
                        changed();
                    }
                } catch (RuntimeException e) {
                    // review R6: passed over
                }
                restLater();
            });
        }, GONE_GRACE_MS);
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
            Set<String> senders = new HashSet<>();
            int hidden = 0;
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
                if (!l.mine && isPlaceholder(who, whoName, l.text)) {
                    hidden++; // review R1: Android's hidden copy of a one-time code: not a message
                    continue;
                }
                if (!l.mine) {
                    senders.add(l.sender);
                }
                if (!l.mine && who != null && who.getUri() != null && personUri == null) {
                    try {
                        personUri = Uri.parse(who.getUri());
                    } catch (RuntimeException e) {
                        // not a uri
                    }
                }
                note.lines.add(l);
            }
            if (hidden > 0 && note.lines.isEmpty()) {
                note.redacted = true; // the whole notification was hidden: its title is the app's name, not the conversation's
            }
            if (senders.size() > 1) {
                note.group = true; // review R11: two people wrote in it, whatever the flag says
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

    /** Android's words for a hidden notification ("Sensitive notification content hidden"), looked up once. */
    private static volatile String placeholder;

    private static String placeholderText() {
        String p = placeholder;
        if (p == null) {
            p = "Sensitive notification content hidden";
            try {
                android.content.res.Resources r = android.content.res.Resources.getSystem();
                int id = r.getIdentifier("redacted_notification_message", "string", "android");
                if (id != 0) {
                    p = r.getString(id);
                }
            } catch (RuntimeException e) {
                // the English words then
            }
            placeholder = p;
        }
        return p;
    }

    /**
     * Review R1: Android 15 and later give an app like LinkMeter a hidden copy of a notification that holds a one-time code: one message
     * from a person without a name, with the words "Sensitive notification content hidden" and the time of delivery (so it would be a new
     * message at every look).
     */
    static boolean isPlaceholder(Person who, CharSequence whoName, String text) {
        boolean nameless = (who != null && str(who.getName()).isEmpty() && who.getKey() == null && who.getUri() == null)
                || (who == null && whoName != null && whoName.length() == 0);
        if (!nameless) {
            return false;
        }
        String t = text == null ? "" : text.trim();
        return t.equals(placeholderText()) || t.equals("Sensitive notification content hidden");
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
            // review R11: the contact's default number, else its one mobile number, else its only number; with several and none of
            // those, no number (the chat is then placed by its name, or stays its own conversation: never a guess like a landline)
            String primary = "";
            List<String> mobiles = new ArrayList<>();
            List<String> all = new ArrayList<>();
            try (Cursor c = cr.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[] {ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
                            ContactsContract.CommonDataKinds.Phone.TYPE},
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?", new String[] {id}, null)) {
                while (c != null && c.moveToNext()) {
                    if (c.isNull(0)) {
                        continue;
                    }
                    String n = PhoneNumbers.forSending(c.getString(0));
                    if (n.isEmpty()) {
                        continue;
                    }
                    boolean known = false;
                    for (String a : all) {
                        known |= PhoneNumbers.key(a).equals(PhoneNumbers.key(n));
                    }
                    if (known) {
                        continue;
                    }
                    all.add(n);
                    if (!c.isNull(1) && c.getInt(1) != 0) {
                        primary = n;
                    }
                    if (!c.isNull(2) && c.getInt(2) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE) {
                        mobiles.add(n);
                    }
                }
            }
            if (!primary.isEmpty()) {
                return primary;
            }
            if (mobiles.size() == 1) {
                return mobiles.get(0);
            }
            if (all.size() == 1) {
                return all.get(0);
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

    /** For "Probe phone": is the reader allowed and listening, and how old is the newest message it kept. No names, no words. */
    String report() {
        List<ChatLog.Entry> all = log.all();
        long newest = 0;
        for (ChatLog.Entry e : all) {
            newest = Math.max(newest, e.time);
        }
        String text = "Texts switch: " + (Cfg.textsOn(ctx) ? "on" : "off") + "; notification access: " + (granted(ctx) ? "yes" : "NO")
                + "; listening now: " + (live != null ? "yes" : "NO") + "; messages kept from notifications: " + all.size()
                + (newest > 0 ? "; newest " + Math.max(0, (System.currentTimeMillis() - newest) / 60_000) + " min ago" : "");
        restLater();
        return text;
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
        if (a != null && active && live != null && looked) {
            // only a notification that is still there, seen by this bind's look (review R7): an old button could mark newer messages read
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
