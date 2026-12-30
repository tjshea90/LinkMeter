package com.tj.linkmeter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * What the phone answers when the tablet asks about texts (the /sms/* requests). It is private: while the switch "Let the tablet use
 * my texts" in the phone's app is off, everything but /sms/state is refused. The logic (merging the phone's messages with the
 * tablet's own record, checking numbers, staging files, recording what was sent) is plain Java and tested offline; what only Android
 * can do (read the messages database, send, look up contacts, scale a picture) is handed in as {@link Backend}.
 *
 * Routes: state, grant, stamp (can wait for news), threads, thread (pages back in time), search, attach, send, part, contacts, contact
 * (save or rename a contact on the phone), delete, read
 * (see docs/FILES_AND_TEXTS_PLAN.md and docs/TEXTS_OVERHAUL.md). The caller has
 * already checked that the other device is paired. An older app answers 404 "unknown request" to all of them.
 */
final class SmsApi {
    /**
     * 2 = /sms/stamp can wait for news, /sms/thread pages back in time, /sms/search, /sms/delete, /sms/read.
     * 3 = /sms/contact saves or renames a contact on the phone, /sms/contacts can list many.
     * 4 = round 56: chats (RCS) read from the messaging app's notifications are in the lists ("c12" messages, "c:..." conversations),
     *     /sms/send to a "c:..." address answers through the notification, /sms/state says "ch" (see {@link Chats}).
     */
    static final int VERSION = 4;
    /** The longest a /sms/stamp request may wait for news, in seconds. */
    static final int MAX_WAIT_S = 60; // battery audit 2026-12-21 (B-04): the tablet asks for 55 (TextsTab.POLL_WAIT_S); an older tablet asks for 20
    private static final Pattern PROVIDER_ID = Pattern.compile("[sm][0-9]{1,12}");
    private static final Pattern OUTBOX_ID = Pattern.compile("o[0-9]{1,12}");
    private static final Pattern CHAT_ID = Pattern.compile("c[0-9]{1,12}");
    static final long MAX_BODY = 256 * 1024;
    /** The most contacts one /sms/contacts request may list (the tablet's Contacts screen asks for many; the suggestions ask for 20). */
    static final int MAX_CONTACTS = 1000;
    static final int MAX_NAME = 120;
    static final int MAX_TEXT = 20_000;
    static final int MAX_RECIPIENTS = 20;
    static final int MAX_FILES = 10;
    static final long MAX_TOTAL_FILES = 20L * 1024 * 1024;
    static final String TOO_MANY_FILES = "That is too many pictures or files (the limit is " + MAX_FILES + ").";
    static final String TOO_BIG_FILES = "The pictures and files together are too big (the limit is 20 MB).";
    static final long MAX_PART = 24L * 1024 * 1024;

    /** The Android-only parts. */
    interface Backend {
        /** The switch in the phone's app. */
        boolean on();

        boolean canRead();

        boolean canSend();

        boolean canContacts();

        /** A sentence about what is missing (permissions), "" when all is well. */
        String note();

        /** Tries to give the app the permissions it needs (through Shizuku). Takes a few seconds. */
        void grant() throws IOException;

        /** Changes whenever a message arrives or changes in the phone's database. */
        String stamp();

        /** The phone's newest conversations, newest first. */
        List<Sms.Thread> threads(int limit) throws IOException;

        /** The newest messages of one conversation (any order). */
        List<Sms.Msg> messages(String key, int limit) throws IOException;

        /** Name and numbers of one conversation, or null if the phone has none. */
        Sms.Thread header(String key) throws IOException;

        /** The contact's name for a number, "" if unknown. */
        String nameFor(String address);

        List<Sms.Person> contacts(String query, int limit);

        /** A picture or file of a message in the phone's database, or null. */
        Sms.PartData part(String id) throws IOException;

        /** Starts sending. msgId is the entry already made in the outbox: later results go to {@link SmsOutbox#setState}. */
        void send(Sms.Outgoing out, String msgId) throws IOException;

        /** The image as a JPEG no larger than px on its longer side, or null if it cannot be read. */
        byte[] scale(byte[] image, int px);

        // ---- protocol 2. Defaults, so that a backend that does not know them still works (and answers "cannot").

        /** The newest {@code limit} messages older than {@code before} (milliseconds) of one conversation (any order). */
        default List<Sms.Msg> messagesBefore(String key, long before, int limit) throws IOException {
            List<Sms.Msg> out = new ArrayList<>();
            for (Sms.Msg m : messages(key, 500)) {
                if (m.time < before) {
                    out.add(m);
                }
            }
            Collections.sort(out, new Comparator<Sms.Msg>() {
                @Override
                public int compare(Sms.Msg a, Sms.Msg b) {
                    return Long.compare(a.time, b.time);
                }
            });
            return out.size() > limit ? new ArrayList<>(out.subList(out.size() - limit, out.size())) : out;
        }

        /** Messages whose text contains the query, newest first, at most {@code limit}. */
        default List<Sms.Msg> search(String query, int limit) throws IOException {
            return new ArrayList<>();
        }

        /**
         * Tries to delete messages ("s12", "m34") and whole conversations (keys) from the phone's database. Only the phone's default
         * messaging app may write that database; what could not be deleted is reported as failed, with a sentence about why.
         */
        default Sms.DeleteResult delete(List<String> ids, List<String> keys) throws IOException {
            Sms.DeleteResult r = new Sms.DeleteResult();
            r.failedIds.addAll(ids);
            r.failedKeys.addAll(keys);
            r.why = "This phone does not let LinkMeter delete texts.";
            return r;
        }

        /** Tries to mark conversations as read on the phone (the same limits as {@link #delete}); the keys are in doneKeys or failedKeys. */
        default Sms.DeleteResult markRead(List<String> keys) throws IOException {
            Sms.DeleteResult r = new Sms.DeleteResult();
            r.failedKeys.addAll(keys);
            r.why = "This phone does not let LinkMeter mark texts as read.";
            return r;
        }

        /** The backend calls this when the phone's messages or contacts changed (so that a waiting request answers at once). */
        default void setChangeListener(Runnable listener) {}

        // ---- protocol 3.

        /** May the app change the phone's contacts (the permission, which texts themselves do not need)? */
        default boolean canWriteContacts() {
            return false;
        }

        /**
         * Saves a contact with this name and number on the phone, or gives the name to the contact that already has the number. Never
         * throws: what went wrong is in the result.
         */
        default Sms.ContactResult saveContact(String name, String number) {
            Sms.ContactResult r = new Sms.ContactResult();
            r.why = "This phone does not let LinkMeter save contacts.";
            return r;
        }
    }

    /**
     * Round 56: the chats (RCS) that the phone saw in the messaging app's notifications (see {@link ChatLog}, ChatHub on the phone). Chat
     * messages are never in Android's messages database, so they come from here and are put into the conversations by {@link ChatMerge}.
     */
    interface Chats {
        /** A Texts request came in: the notification reader is asked to be there (it is let go of when the tablet stops asking). */
        void use();

        /** {@link Sms#CHATS_OFF} or {@link Sms#CHATS_ON} ({@link Sms#CHATS_UNKNOWN}: this phone cannot read chats at all). */
        int state();

        /** What to do about chats, "" when they are read. */
        String note();

        /** Changes whenever a chat arrives or changes. */
        String stamp();

        /** The kept messages, oldest first, with the young ones decided first (the database is asked about them). */
        List<ChatLog.Entry> entries();

        List<ChatLog.Conv> convs();

        /** Sends through the conversation's reply button. ok=false with a sentence when it has none or it failed. */
        Sms.SendResult reply(String conv, String text);

        /** Presses the conversation's "Mark as read" in the messaging app (and marks it read here). True if the button was pressed. */
        boolean markRead(String conv);

        /** Removes messages and conversations from the phone's copy (the messaging app keeps its own). Returns the message ids removed. */
        List<String> remove(List<String> ids, List<String> convs);
    }

    /** A phone (or a test) without chats. */
    static final Chats NO_CHATS = new Chats() {
        @Override
        public void use() {}

        @Override
        public int state() {
            return Sms.CHATS_UNKNOWN;
        }

        @Override
        public String note() {
            return "";
        }

        @Override
        public String stamp() {
            return "";
        }

        @Override
        public List<ChatLog.Entry> entries() {
            return new ArrayList<>();
        }

        @Override
        public List<ChatLog.Conv> convs() {
            return new ArrayList<>();
        }

        @Override
        public Sms.SendResult reply(String conv, String text) {
            Sms.SendResult r = new Sms.SendResult();
            r.error = "This phone cannot answer chats.";
            return r;
        }

        @Override
        public boolean markRead(String conv) {
            return false;
        }

        @Override
        public List<String> remove(List<String> ids, List<String> convs) {
            return new ArrayList<>();
        }
    };

    private final Backend backend;
    private final Chats chats;
    private final SmsOutbox outbox;
    private final SmsStaging staging;
    private final LongSupplier clock;
    /**
     * The sends of the last while, by the number the tablet gave each one ("cid"): the same send arriving twice (a request repeated on its
     * way, a link that replayed it) is answered with the first one's id and is NOT sent again. An empty id: the first is still being handled.
     */
    private final Map<String, String> recentSends = new java.util.LinkedHashMap<String, String>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 100;
        }
    };
    /** Goes up when the phone's messages or the tablet's record change: wakes the requests that wait for news. */
    private final ChangeGate gate = new ChangeGate();

    SmsApi(Backend backend, SmsOutbox outbox, SmsStaging staging, LongSupplier clock) {
        this(backend, NO_CHATS, outbox, staging, clock);
    }

    SmsApi(Backend backend, Chats chats, SmsOutbox outbox, SmsStaging staging, LongSupplier clock) {
        this.backend = backend;
        this.chats = chats == null ? NO_CHATS : chats;
        this.outbox = outbox;
        this.staging = staging;
        this.clock = clock;
        backend.setChangeListener(gate::bump);
        outbox.setOnChange(gate::bump);
    }

    /** Round 56: news from outside the database's observers (a chat arrived): a waiting /sms/stamp answers at once. */
    void bumpNews() {
        gate.bump();
    }

    private static String p(Map<String, String> q, String key, String def) {
        String v = q.get(key);
        return v == null || v.isEmpty() ? def : v;
    }

    private static long num(Map<String, String> q, String key, long def) {
        try {
            return Long.parseLong(q.get(key));
        } catch (RuntimeException e) {
            return def;
        }
    }

    /** How many seconds a /sms/stamp request may hold on: what was asked, between none and {@link #MAX_WAIT_S}. */
    static int waitSeconds(Map<String, String> q) {
        if ("1".equals(q.get("bg"))) {
            return 0; // review R4: a look from the background never holds the phone
        }
        return clamp(num(q, "wait", 0), 0, MAX_WAIT_S);
    }

    private static int clamp(long v, int lo, int hi) {
        return (int) Math.max(lo, Math.min(hi, v));
    }

    private Sms.State state() {
        Sms.State s = new Sms.State();
        s.version = VERSION;
        s.on = backend.on();
        s.read = backend.canRead();
        s.send = backend.canSend();
        s.contacts = backend.canContacts();
        s.contactsWrite = backend.canWriteContacts();
        s.note = backend.note();
        s.chats = chats.state();
        s.chatNote = chats.note();
        return s;
    }

    /** Answers one request. Never throws: a failure is a 409 with the reason. */
    FsApi.Reply handle(String route, Map<String, String> q, InputStream body, long bodyLen) {
        try {
            boolean quiet = "1".equals(q.get("bg"));
            if (route.equals("/sms/state")) {
                if (backend.on() && !quiet) {
                    chats.use(); // the tablet opened Texts: the chats' reader comes now, so its first look is done by the list request
                }
                return FsApi.Reply.json(SmsJson.state(state()));
            }
            if (!route.startsWith("/sms/")) {
                return FsApi.Reply.err(404, "unknown request");
            }
            if (!backend.on()) {
                return FsApi.Reply.err(403, "off");
            }
            if (!quiet && !route.equals("/sms/part")) { // re-check N3: a download is not a visit
                chats.use(); // review R4: the tablet's look for the number on its Texts button ("bg=1") does not wake the chats' reader
            }
            switch (route) {
                case "/sms/grant":
                    try {
                        backend.grant();
                    } catch (IOException e) {
                        // the state below says what is still missing
                    }
                    return FsApi.Reply.json(SmsJson.state(state()));
                case "/sms/stamp":
                    return stamp(q);
                case "/sms/search":
                    return search(q);
                case "/sms/delete":
                    return delete(body, bodyLen);
                case "/sms/read":
                    return markRead(body, bodyLen);
                case "/sms/threads":
                    return threads(q);
                case "/sms/thread":
                    return thread(q);
                case "/sms/attach":
                    return attach(q, body, bodyLen);
                case "/sms/send":
                    return send(body, bodyLen);
                case "/sms/part":
                    return part(q);
                case "/sms/contacts":
                    return contacts(q);
                case "/sms/contact":
                    return contact(body, bodyLen);
                default:
                    return FsApi.Reply.err(404, "unknown request");
            }
        } catch (IOException | RuntimeException e) {
            return FsApi.Reply.err(409, e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private FsApi.Reply needRead() {
        if (backend.canRead()) {
            return null;
        }
        String n = backend.note();
        return FsApi.Reply.err(403, n.isEmpty() ? "this app is not allowed to read texts" : n);
    }

    /** The names of everybody in a conversation, from the contacts (or the numbers, nicely written). */
    private String namesOf(List<String> addresses) {
        StringBuilder sb = new StringBuilder();
        for (String a : addresses) {
            String n = backend.nameFor(a);
            sb.append(sb.length() > 0 ? ", " : "").append(n == null || n.isEmpty() ? PhoneNumbers.pretty(a) : n);
        }
        return sb.toString();
    }

    private FsApi.Reply threads(Map<String, String> q) throws IOException {
        FsApi.Reply no = needRead();
        if (no != null) {
            return no;
        }
        int limit = clamp(num(q, "limit", 60), 1, 300);
        // round 58 (audit C3): with chats, the 300 newest are read FIRST, so the list of `limit` below comes from the same scan (the scan cache
        // serves a smaller list from a bigger one, not the other way round): one scan after a new message instead of two
        List<Sms.Thread> all300 = chats.convs().isEmpty() ? null : backend.threads(300);
        List<Sms.Thread> merged = SmsMerge.threads(backend.threads(limit), outbox.all());
        // review R2: chats are placed among the 300 newest conversations, as on every other route (a list of 100 placed a chat by a
        // name it did not see, and the conversation it opened was another one)
        ChatView cv = chats.convs().isEmpty() ? null // re-check N5: no second scan when there are no chats
                : chatView(limit >= 300 ? merged : SmsMerge.threads(all300 != null ? all300 : backend.threads(300), outbox.all()));
        if (cv != null) {
            merged = ChatMerge.threads(merged, cv.shown, cv.titles, cv.numbers);
        }
        List<Object> out = new ArrayList<>();
        for (Sms.Thread t : merged) {
            if (out.size() >= limit) {
                break;
            }
            if (t.providerId == 0 && !t.addresses.isEmpty() && !ChatLog.isConvId(t.addresses.get(0))) {
                String n = namesOf(t.addresses); // a person only the tablet's record (or a chat) knows
                if (!(cv != null && cv.titles.containsKey(t.key) && n.equals(PhoneNumbers.pretty(t.addresses.get(0))))) {
                    t.name = n; // a contact's name wins; a bare number does not replace the chat's own name for it
                }
            }
            out.add(SmsJson.thread(t));
        }
        return FsApi.Reply.json(Json.obj("threads", out));
    }

    private FsApi.Reply thread(Map<String, String> q) throws IOException {
        FsApi.Reply no = needRead();
        if (no != null) {
            return no;
        }
        String key = p(q, "key", "");
        if (key.isEmpty()) {
            return FsApi.Reply.err(409, "which conversation?");
        }
        int limit = clamp(num(q, "limit", 100), 1, 500);
        long before = num(q, "before", 0);
        if (ChatLog.isConvId(key)) {
            return chatThread(key, limit, before);
        }
        List<Sms.Msg> logged = outbox.forKey(key);
        List<Sms.Msg> asked;
        if (before > 0) { // the page before the one the tablet has
            asked = backend.messagesBefore(key, before, limit + 1);
            List<Sms.Msg> older = new ArrayList<>();
            for (Sms.Msg m : logged) {
                if (m.time < before) {
                    older.add(m);
                }
            }
            logged = older;
        } else {
            asked = backend.messages(key, limit + 1);
        }
        List<Sms.Msg> merged = SmsMerge.thread(asked, logged);
        ChatView cv = chatView300();
        List<Sms.Msg> chatMsgs = cv == null ? null : cv.shown.get(key);
        if (chatMsgs != null && !chatMsgs.isEmpty()) {
            List<Sms.Msg> page = new ArrayList<>();
            for (Sms.Msg c : chatMsgs) {
                if (before <= 0 || c.time < before) {
                    page.add(c);
                }
            }
            merged = ChatMerge.messages(merged, page);
        }
        boolean more = false; // one message more than asked for was fetched, to find out
        if (merged.size() > limit) {
            merged = new ArrayList<>(merged.subList(merged.size() - limit, merged.size()));
            more = true;
        }
        Sms.Thread head = backend.header(key);
        if (head == null) {
            head = new Sms.Thread();
            head.key = key;
            if (!logged.isEmpty()) {
                for (String a : logged.get(0).address.split(",")) {
                    if (!a.trim().isEmpty()) {
                        head.addresses.add(a.trim());
                    }
                }
            }
            String num = cv == null ? null : cv.numbers.get(key);
            if (head.addresses.isEmpty() && num != null && !num.isEmpty()) {
                head.addresses.add(num); // a person only a chat knows
            }
            if (head.addresses.isEmpty()) {
                head.addresses.add(key);
            }
            head.name = namesOf(head.addresses);
            String title = cv == null ? null : cv.titles.get(key);
            if (title != null && !title.isEmpty() && head.name.equals(PhoneNumbers.pretty(head.addresses.get(0)))) {
                head.name = title;
            }
        }
        List<Object> msgs = new ArrayList<>();
        for (Sms.Msg m : merged) {
            msgs.add(SmsJson.msg(m));
        }
        Map<String, Object> who = new java.util.LinkedHashMap<>(); // the people of a group by name, so that a bubble can say who wrote it
        if (head.addresses.size() > 1) {
            for (String a : head.addresses) {
                String n = backend.nameFor(a);
                if (n != null && !n.isEmpty()) {
                    who.put(PhoneNumbers.key(a), n);
                }
            }
        }
        return FsApi.Reply.json(Json.obj("key", key, "name", head.name, "addr", new ArrayList<>(head.addresses), "msgs", msgs, "more", more, "who", who));
    }

    private String currentStamp() {
        String c = chats.stamp();
        return backend.stamp() + "|" + outbox.stamp() + (c.isEmpty() ? "" : "|c" + c);
    }

    // ------------------------------------------------------------ round 56: chats in the conversations

    /** The chats, placed in the conversations. */
    private static final class ChatView {
        final Map<String, List<ChatLog.Conv>> byKey;
        final Map<String, List<Sms.Msg>> shown = new HashMap<>();
        final Map<String, String> titles = new HashMap<>();
        final Map<String, String> numbers = new HashMap<>();

        ChatView(Map<String, List<ChatLog.Conv>> byKey) {
            this.byKey = byKey;
        }
    }

    /** null when there are no chats. {@code threads}: the conversations to place them in (their keys and names). */
    /**
     * Round 58 (audit C3): the chat view over the 300 newest conversations, without reading them when there are no chats at all (it was read
     * for nothing on every conversation, search and send).
     */
    private ChatView chatView300() throws IOException {
        if (chats.convs().isEmpty()) {
            return null;
        }
        return chatView(backend.threads(300));
    }

    private ChatView chatView(List<Sms.Thread> threads) {
        List<ChatLog.Conv> convs = chats.convs();
        if (convs.isEmpty()) {
            return null;
        }
        ChatView v = new ChatView(ChatMerge.byKey(convs, threads));
        Map<String, String> keyOf = new HashMap<>();
        Map<String, ChatLog.Conv> byId = new HashMap<>();
        for (Map.Entry<String, List<ChatLog.Conv>> e : v.byKey.entrySet()) {
            for (ChatLog.Conv c : e.getValue()) {
                keyOf.put(c.id, e.getKey());
                byId.put(c.id, c);
            }
        }
        Map<String, List<ChatLog.Entry>> entries = new HashMap<>();
        for (ChatLog.Entry e : chats.entries()) {
            String k = keyOf.get(e.conv);
            if (k == null) {
                continue;
            }
            List<ChatLog.Entry> l = entries.get(k);
            if (l == null) {
                l = new ArrayList<>();
                entries.put(k, l);
            }
            l.add(e);
        }
        for (Map.Entry<String, List<ChatLog.Entry>> e : entries.entrySet()) {
            v.shown.put(e.getKey(), ChatMerge.shown(e.getValue(), e.getKey(), byId));
        }
        ChatMerge.namesAndNumbers(v.byKey, v.titles, v.numbers);
        return v;
    }

    /** A conversation that only chats have (a group chat, or someone the notification did not say the number of). */
    private FsApi.Reply chatThread(String key, int limit, long before) throws IOException {
        ChatView cv = chatView300();
        List<Sms.Msg> all = cv == null ? null : cv.shown.get(key);
        List<Sms.Msg> page = new ArrayList<>();
        if (all != null) {
            for (Sms.Msg m : all) {
                if (before <= 0 || m.time < before) {
                    page.add(m);
                }
            }
        }
        page = ChatMerge.messages(new ArrayList<Sms.Msg>(), page);
        boolean more = false;
        if (page.size() > limit) {
            page = new ArrayList<>(page.subList(page.size() - limit, page.size()));
            more = true;
        }
        List<Object> msgs = new ArrayList<>();
        for (Sms.Msg m : page) {
            msgs.add(SmsJson.msg(m));
        }
        String title = cv == null ? null : cv.titles.get(key);
        Map<String, Object> who = new java.util.LinkedHashMap<>(ChatMerge.senders(page));
        List<Object> addr = new ArrayList<>();
        addr.add(key);
        return FsApi.Reply.json(Json.obj("key", key, "name", title == null || title.isEmpty() ? "Chat" : title, "addr", addr, "msgs", msgs,
                "more", more, "who", who));
    }

    /** The chat conversations in a conversation (a "c:" key is its own). */
    private List<String> convsOf(String key, ChatView cv) {
        List<String> out = new ArrayList<>();
        List<ChatLog.Conv> l = cv == null ? null : cv.byKey.get(key);
        if (l != null) {
            for (ChatLog.Conv c : l) {
                out.add(c.id);
            }
        }
        return out;
    }

    /**
     * The stamp changes whenever any message arrives or changes. With {@code since} and {@code wait} the request holds on (at most
     * {@link #MAX_WAIT_S} seconds) until it differs from {@code since}: the tablet hears about news at once and asks far less often.
     */
    private FsApi.Reply stamp(Map<String, String> q) {
        String since = p(q, "since", "");
        long wait = waitSeconds(q);
        long end = System.nanoTime() + wait * 1_000_000_000L;
        String cur;
        try {
            while (true) {
                long seen = gate.version();
                cur = currentStamp();
                long left = (end - System.nanoTime()) / 1_000_000L;
                if (wait == 0 || since.isEmpty() || !cur.equals(since) || left <= 0) {
                    break;
                }
                gate.await(seen, Math.min(left, 1000)); // at least once a second the stamp is looked at again
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cur = currentStamp();
        }
        return FsApi.Reply.json(Json.obj("stamp", cur));
    }

    private FsApi.Reply search(Map<String, String> q) throws IOException {
        FsApi.Reply no = needRead();
        if (no != null) {
            return no;
        }
        String text = p(q, "q", "").trim();
        int limit = clamp(num(q, "limit", 30), 1, 100);
        List<Object> out = new ArrayList<>();
        if (text.length() >= 2) {
            List<Sms.Msg> found = new ArrayList<>(backend.search(text, limit));
            String low = text.toLowerCase(Locale.ROOT);
            for (Sms.Msg m : outbox.all()) { // what the tablet sent is only in its record
                if (m.body.toLowerCase(Locale.ROOT).contains(low) && !SmsMerge.duplicate(m, found)) {
                    found.add(m);
                }
            }
            ChatView cv = chatView300();
            if (cv != null) {
                for (List<Sms.Msg> l : cv.shown.values()) { // chats are only in the phone's copy of the notifications
                    for (Sms.Msg m : l) {
                        if (m.body.toLowerCase(Locale.ROOT).contains(low) && !ChatMerge.copyOf(m, found)) {
                            found.add(m);
                        }
                    }
                }
            }
            Collections.sort(found, new Comparator<Sms.Msg>() {
                @Override
                public int compare(Sms.Msg a, Sms.Msg b) {
                    int c = Long.compare(b.time, a.time);
                    return c != 0 ? c : a.id.compareTo(b.id);
                }
            });
            Map<String, String> names = new HashMap<>();
            for (Sms.Thread t : SmsMerge.threads(backend.threads(300), outbox.all())) {
                names.put(t.key, t.name);
            }
            if (cv != null) {
                for (Map.Entry<String, String> e : cv.titles.entrySet()) {
                    if (!names.containsKey(e.getKey())) {
                        names.put(e.getKey(), e.getValue());
                    }
                }
            }
            for (Sms.Msg m : found) {
                if (out.size() >= limit) {
                    break;
                }
                Sms.Hit h = new Sms.Hit();
                h.msg = m;
                String n = names.get(m.key);
                h.name = n != null && !n.isEmpty() ? n : PhoneNumbers.pretty(m.address);
                out.add(SmsJson.hit(h));
            }
        }
        return FsApi.Reply.json(Json.obj("hits", out));
    }

    private static void addAll(Sms.DeleteResult into, Sms.DeleteResult from) {
        into.doneIds.addAll(from.doneIds);
        into.failedIds.addAll(from.failedIds);
        into.doneKeys.addAll(from.doneKeys);
        into.failedKeys.addAll(from.failedKeys);
        if (!from.why.isEmpty()) {
            into.why = from.why;
        }
    }

    /**
     * Deletes messages (ids) and whole conversations (keys). What the tablet itself sent is only in its own record, which is deleted
     * here for good; the rest is up to the phone's database, which only the default messaging app may write, so the backend tries and
     * says what it could not do. The tablet hides on its own side what the phone kept.
     */
    private FsApi.Reply delete(InputStream body, long len) throws IOException {
        FsApi.Reply no = needRead();
        if (no != null) {
            return no;
        }
        Map<String, Object> m = Json.parseObject(new String(readBody(body, len, MAX_BODY), StandardCharsets.UTF_8));
        List<String> ids = SmsJson.strings(m, "ids");
        List<String> keys = SmsJson.strings(m, "keys");
        if (ids.size() > 500 || keys.size() > 50) {
            return FsApi.Reply.err(409, "That is too many at once.");
        }
        Sms.DeleteResult r = new Sms.DeleteResult();
        List<String> providerIds = new ArrayList<>();
        List<String> logIds = new ArrayList<>();
        List<String> chatIds = new ArrayList<>();
        for (String id : ids) {
            if (PROVIDER_ID.matcher(id).matches()) {
                providerIds.add(id);
            } else if (OUTBOX_ID.matcher(id).matches()) {
                logIds.add(id);
            } else if (CHAT_ID.matcher(id).matches()) {
                chatIds.add(id);
            } else {
                r.failedIds.add(id);
            }
        }
        outbox.remove(logIds);
        r.doneIds.addAll(logIds); // gone from the record, or never there: either way gone
        List<String> askKeys = new ArrayList<>();
        List<String> chatConvs = new ArrayList<>();
        ChatView cv = keys.isEmpty() ? null : chatView300();
        for (String k : keys) {
            if (k.isEmpty() || k.length() > 400) {
                r.failedKeys.add(k);
                continue;
            }
            outbox.removeKey(k);
            chatConvs.addAll(convsOf(k, cv));
            if (ChatLog.isConvId(k)) {
                r.doneKeys.add(k); // only the phone's copy of the chat had it
            } else {
                askKeys.add(k);
            }
        }
        if (!chatIds.isEmpty() || !chatConvs.isEmpty()) {
            chats.remove(chatIds, chatConvs);
            r.doneIds.addAll(chatIds); // gone from the phone's copy (the messaging app keeps its own)
        }
        if (!providerIds.isEmpty() || !askKeys.isEmpty()) {
            addAll(r, backend.delete(providerIds, askKeys));
        }
        return FsApi.Reply.json(SmsJson.deleteResult(r));
    }

    private FsApi.Reply markRead(InputStream body, long len) throws IOException {
        FsApi.Reply no = needRead();
        if (no != null) {
            return no;
        }
        Map<String, Object> m = Json.parseObject(new String(readBody(body, len, MAX_BODY), StandardCharsets.UTF_8));
        List<String> keys = SmsJson.strings(m, "keys");
        if (keys.size() > 100) {
            return FsApi.Reply.err(409, "That is too many at once.");
        }
        // round 56: the messaging app's own "Mark as read" button (in its notification) marks the conversation read in the messaging app
        // itself, which then writes the database: the one way an app that is not the default messaging app can do it
        Sms.DeleteResult r = new Sms.DeleteResult();
        List<String> rest = new ArrayList<>();
        ChatView cv = chatView300();
        for (String k : keys) {
            boolean pressed = false;
            for (String c : convsOf(k, cv)) {
                pressed |= chats.markRead(c);
            }
            if (pressed || ChatLog.isConvId(k)) {
                r.doneKeys.add(k);
            } else {
                rest.add(k);
            }
        }
        if (!rest.isEmpty()) {
            addAll(r, backend.markRead(rest));
        }
        return FsApi.Reply.json(SmsJson.deleteResult(r));
    }

    private static byte[] readBody(InputStream body, long len, long max) throws IOException {
        if (len < 0 || len > max || body == null) {
            throw new IOException("that request is too large");
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream((int) len);
        byte[] buf = new byte[8192];
        long left = len;
        while (left > 0) {
            int n = body.read(buf, 0, (int) Math.min(buf.length, left));
            if (n < 0) {
                throw new IOException("the request stopped before its end");
            }
            bo.write(buf, 0, n);
            left -= n;
        }
        return bo.toByteArray();
    }

    private FsApi.Reply needSend() {
        if (backend.canSend()) {
            return null;
        }
        String n = backend.note();
        return FsApi.Reply.err(403, n.isEmpty() ? "this app is not allowed to send texts" : n);
    }

    private FsApi.Reply attach(Map<String, String> q, InputStream body, long len) throws IOException {
        FsApi.Reply no = needSend();
        if (no != null) {
            return no;
        }
        Sms.Staged st = staging.put(p(q, "name", "file"), p(q, "type", ""), body, len);
        return FsApi.Reply.json(Json.obj("id", st.id, "size", st.size, "name", st.name, "type", st.type));
    }

    private static FsApi.Reply failed(String why) {
        return FsApi.Reply.json(Json.obj("ok", false, "error", why));
    }

    private FsApi.Reply send(InputStream body, long len) throws IOException {
        FsApi.Reply no = needSend();
        if (no != null) {
            return no;
        }
        Map<String, Object> m = Json.parseObject(new String(readBody(body, len, MAX_BODY), StandardCharsets.UTF_8));
        List<String> rawTo = SmsJson.strings(m, "to");
        String text = Json.str(m, "text", "").replaceAll("\\s+$", "");
        String subject = Json.str(m, "subject", "").trim();
        List<String> ids = SmsJson.strings(m, "att");
        if (rawTo.isEmpty()) {
            return failed("Who is it for? Add a name or a number.");
        }
        if (rawTo.size() == 1 && ChatLog.isConvId(rawTo.get(0).trim().toLowerCase(Locale.ROOT))) {
            return chatSend(rawTo.get(0).trim().toLowerCase(Locale.ROOT), text, ids, Json.str(m, "cid", ""));
        }
        if (rawTo.size() > MAX_RECIPIENTS) {
            return failed("That is too many people (the limit is " + MAX_RECIPIENTS + ").");
        }
        if (text.length() > MAX_TEXT) {
            return failed("That message is too long.");
        }
        Sms.Outgoing out = new Sms.Outgoing();
        Set<String> seen = new LinkedHashSet<>();
        for (String raw : rawTo) {
            String n = PhoneNumbers.forSending(raw);
            if (n.isEmpty()) {
                return failed("\"" + raw.trim() + "\" is not a phone number.");
            }
            if (seen.add(PhoneNumbers.key(n))) {
                out.to.add(n);
            }
        }
        long total = 0;
        if (ids.size() > MAX_FILES) {
            return failed(TOO_MANY_FILES);
        }
        for (String id : ids) {
            Sms.Staged st = staging.get(id);
            if (st == null) {
                return failed("A picture or file is no longer on the phone. Add it again.");
            }
            total += st.size;
            out.files.add(st);
        }
        if (total > MAX_TOTAL_FILES) {
            return failed(TOO_BIG_FILES);
        }
        if (text.trim().isEmpty() && out.files.isEmpty()) {
            return failed("There is nothing to send.");
        }
        out.text = text;
        out.subject = subject;
        boolean mms = !out.files.isEmpty() || out.to.size() > 1 || !subject.isEmpty();
        if (!mms && out.to.size() == 1) {
            // round 56: a conversation whose newest message is a chat is answered as a chat (as Google Messages itself would), when its
            // notification's reply button is there; otherwise, or when that fails, as a text, as before
            FsApi.Reply asChat = chatReplyIfNewest(PhoneNumbers.threadKey(out.to), text, Json.str(m, "cid", ""));
            if (asChat != null) {
                return asChat;
            }
        }

        Sms.Msg msg = new Sms.Msg();
        msg.key = PhoneNumbers.threadKey(out.to);
        msg.address = String.join(",", out.to);
        msg.body = text;
        msg.time = clock.getAsLong();
        msg.mine = true;
        msg.state = Sms.STATE_SENDING;
        msg.mms = mms;
        List<File> sources = new ArrayList<>();
        for (Sms.Staged st : out.files) {
            Sms.Part part = new Sms.Part();
            part.type = st.type;
            part.name = st.name;
            part.size = st.size;
            msg.parts.add(part);
            sources.add(st.file);
        }
        String cid = Json.str(m, "cid", "");
        if (!cid.isEmpty()) {
            synchronized (recentSends) {
                String first = recentSends.get(cid);
                if (first != null) {
                    return FsApi.Reply.json(Json.obj("ok", true, "id", first)); // the same send again: it has been dealt with, never sent twice
                }
                recentSends.put(cid, "");
            }
        }
        Sms.Msg logged;
        try {
            logged = outbox.add(msg, sources);
        } catch (IOException | RuntimeException e) {
            forgetSend(cid);
            throw e;
        }
        if (!cid.isEmpty()) {
            synchronized (recentSends) {
                recentSends.put(cid, logged.id); // audit 2026-12-13 (6): a duplicate that arrives while this one is still sending gets this id, not ""
            }
        }
        try {
            backend.send(out, logged.id);
        } catch (IOException | RuntimeException e) {
            String why = e.getMessage() == null ? e.toString() : e.getMessage();
            outbox.setState(logged.id, Sms.STATE_FAILED, why);
            staging.release(ids);
            forgetSend(cid); // it did not go: the tablet may try again with the same number
            return FsApi.Reply.json(Json.obj("ok", false, "id", logged.id, "error", why));
        }
        staging.release(ids);
        if (!cid.isEmpty()) {
            synchronized (recentSends) {
                recentSends.put(cid, logged.id);
            }
        }
        return FsApi.Reply.json(Json.obj("ok", true, "id", logged.id));
    }

    /** A message to a chat conversation, through its notification's reply button (never as a text: there is no number to text). */
    private FsApi.Reply chatSend(String conv, String text, List<String> ids, String cid) throws IOException {
        if (!ids.isEmpty()) {
            staging.release(ids);
            return failed("Pictures and files cannot go into a chat from the tablet. Use the Messages app button to send them.");
        }
        if (text.trim().isEmpty()) {
            return failed("There is nothing to send.");
        }
        if (text.length() > MAX_TEXT) {
            return failed("That message is too long.");
        }
        ChatView cv = chatView300();
        List<String> convs = convsOf(conv, cv);
        if (convs.isEmpty()) {
            return failed("This chat is no longer on the phone. Use the Messages app button to answer it.");
        }
        return replyOnce(convs.get(convs.size() - 1), text, cid, true);
    }

    /** The same send twice (a repeated request) is answered once; see {@link #recentSends}. failIsReply: a failure is the answer. */
    private FsApi.Reply replyOnce(String conv, String text, String cid, boolean failIsReply) {
        if (!cid.isEmpty()) {
            synchronized (recentSends) {
                String first = recentSends.get(cid);
                if (first != null) {
                    return FsApi.Reply.json(Json.obj("ok", true, "id", first));
                }
                recentSends.put(cid, "");
            }
        }
        Sms.SendResult r = chats.reply(conv, text);
        if (r.ok) {
            if (!cid.isEmpty()) {
                synchronized (recentSends) {
                    recentSends.put(cid, r.id);
                }
            }
            return FsApi.Reply.json(Json.obj("ok", true, "id", r.id, "chat", true));
        }
        forgetSend(cid);
        return failIsReply ? failed(r.error.isEmpty() ? "The chat could not be answered from here. Use the Messages app button." : r.error) : null;
    }

    /** null: send it as a text. Else the answer of a chat reply (see the caller). */
    private FsApi.Reply chatReplyIfNewest(String key, String text, String cid) throws IOException {
        ChatView cv = chatView300();
        List<Sms.Msg> chatMsgs = cv == null ? null : cv.shown.get(key);
        if (chatMsgs == null || chatMsgs.isEmpty()) {
            return null;
        }
        Sms.Msg newestChat = null;
        for (Sms.Msg c : chatMsgs) {
            if (newestChat == null || c.time >= newestChat.time) {
                newestChat = c;
            }
        }
        long newestText = 0;
        for (Sms.Msg s : backend.messages(key, 1)) {
            newestText = Math.max(newestText, s.time);
        }
        for (Sms.Msg s : outbox.forKey(key)) {
            newestText = Math.max(newestText, s.time);
        }
        if (newestChat == null || newestChat.time < newestText) {
            return null;
        }
        String conv = null; // the newest chat's own notification conversation answers
        for (ChatLog.Entry e : chats.entries()) {
            if (e.id().equals(newestChat.id)) {
                conv = e.conv;
                break;
            }
        }
        return conv == null ? null : replyOnce(conv, text, cid, false);
    }

    private void forgetSend(String cid) {
        if (!cid.isEmpty()) {
            synchronized (recentSends) {
                recentSends.remove(cid);
            }
        }
    }

    private FsApi.Reply part(Map<String, String> q) throws IOException {
        FsApi.Reply no = needRead();
        if (no != null) {
            return no;
        }
        String id = p(q, "id", "");
        Sms.PartData d = id.startsWith("o") ? outbox.part(id) : backend.part(id);
        if (d == null) {
            return FsApi.Reply.err(404, "that picture or file is not there any more");
        }
        if (d.bytes.length > MAX_PART) {
            return FsApi.Reply.err(409, "that file is too big to open here");
        }
        int px = clamp(num(q, "s", 0), 0, 4096);
        if (px > 0 && d.type.startsWith("image/")) {
            byte[] scaled = backend.scale(d.bytes, px);
            if (scaled != null) {
                d.bytes = scaled;
                d.type = "image/jpeg";
            }
        }
        FsApi.Reply r = new FsApi.Reply();
        r.type = d.type.isEmpty() ? "application/octet-stream" : d.type;
        r.body = d.bytes;
        return r;
    }

    private FsApi.Reply contacts(Map<String, String> q) {
        List<Object> out = new ArrayList<>();
        if (backend.canContacts()) {
            for (Sms.Person p : backend.contacts(p(q, "q", ""), clamp(num(q, "limit", 20), 1, MAX_CONTACTS))) {
                out.add(SmsJson.person(p));
            }
        }
        return FsApi.Reply.json(Json.obj("people", out));
    }

    /** Saves a contact on the phone (or gives its name to the contact that has the number). Only the paired tablet can ask. */
    private FsApi.Reply contact(InputStream body, long len) throws IOException {
        Map<String, Object> m = Json.parseObject(new String(readBody(body, len, MAX_BODY), StandardCharsets.UTF_8));
        String name = Json.str(m, "name", "").trim().replaceAll("\\s+", " ");
        String number = PhoneNumbers.forSending(Json.str(m, "number", ""));
        if (name.isEmpty() || name.length() > MAX_NAME) {
            return FsApi.Reply.err(409, "What is the contact's name? (1 to " + MAX_NAME + " letters.)");
        }
        if (number.isEmpty()) {
            return FsApi.Reply.err(409, "That is not a phone number.");
        }
        Sms.ContactResult r = backend.saveContact(name, number);
        return FsApi.Reply.json(SmsJson.contactResult(r));
    }
}
