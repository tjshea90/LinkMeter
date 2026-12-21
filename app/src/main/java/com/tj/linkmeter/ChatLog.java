package com.tj.linkmeter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * Round 56. No Android in here (tested in tools/test/ChatsTest.java). The phone's own copy of the messages it saw in the messaging app's
 * notifications (Google Messages, Samsung Messages): chat (RCS) messages are never written to Android's messages database, so a
 * notification is the only place another app can read them. What was seen is kept here, so a chat stays readable on the tablet after it
 * was read on the phone. Kept in ONE small file in the app's private storage, capped ({@link #MAX_MSGS}, {@link #MAX_AGE_MS}).
 *
 * Every message of a notification is kept, also the texts (SMS) that the messaging app notifies too; whether a message is a chat or the
 * notification of a text that the database already has is decided later ({@link #KIND_SMS}, {@link #KIND_CHAT}), when the database can be
 * asked (see ChatMerge and ChatHub.classify), and the decision is kept.
 */
final class ChatLog {
    /** Not decided yet: the database had no copy when last asked, and the message is young (its database row may still be on its way). */
    static final int KIND_UNKNOWN = 0;
    /** The notification of a text or picture message that the database has: never shown twice. */
    static final int KIND_SMS = 1;
    /** A chat (RCS): only this log has it. */
    static final int KIND_CHAT = 2;

    static final int MAX_MSGS = 3000;
    static final long MAX_AGE_MS = 180L * 24 * 3600 * 1000;
    static final int MAX_TEXT = 20_000;
    static final int MAX_CONVS = 400;
    /** Review R12: the words of all kept messages together, at most (characters); the oldest go first. */
    static final long MAX_CHARS = 1_500_000;
    /** Review R12: the copy of a text the database has is needed only so that its notification is not taken again: kept this long. */
    static final long SMS_COPY_MS = 24L * 3600 * 1000;

    /** A conversation of the messaging app, as its notification names it. */
    static final class Conv {
        /** "c:" and 16 hex digits (see {@link #convId}). */
        String id = "";
        /** The conversation's name in the notification (a contact's name, a number, a group's name). */
        String title = "";
        boolean group;
        /** {@link PhoneNumbers#key} of the person's number when the notification gave one (a tel: person, a contact), else "". */
        String addrKey = "";
        /** The number as it came, for sending ("" = not known). */
        String number = "";
        /** When it was last seen in a notification (ms). */
        long seen;

        Conv copy() {
            Conv c = new Conv();
            c.id = id;
            c.title = title;
            c.group = group;
            c.addrKey = addrKey;
            c.number = number;
            c.seen = seen;
            return c;
        }
    }

    /** One message line of a notification. */
    static final class Line {
        /** Who wrote it ("" = the phone's owner). */
        String sender = "";
        String text = "";
        long time;
        boolean mine;
        /** The line carries a picture or a file (its words are then the messaging app's "Photo" or empty). */
        boolean media;
    }

    /** A notification of the messaging app, read: what {@link #take} keeps. */
    static final class Note {
        String conv = "";
        String title = "";
        boolean group;
        String addrKey = "";
        String number = "";
        /**
         * Review R1: Android (15 and later) handed LinkMeter a hidden copy of this notification (it holds a one-time code): its lines were
         * passed over, and its title is the messaging app's name, not the conversation's.
         */
        boolean redacted;
        final List<Line> lines = new ArrayList<>();
    }

    /** A kept message. */
    static final class Entry {
        long n;
        String conv = "";
        String sender = "";
        String text = "";
        long time;
        boolean mine;
        boolean media;
        boolean unread;
        int kind = KIND_UNKNOWN;
        /** When the database was last asked about it (ms, 0 = never). */
        long checked;
        /** Sent from the tablet through the notification's reply button. */
        boolean fromTablet;

        String id() {
            return "c" + n;
        }
    }

    private final File file;
    private final LongSupplier clock;
    private final Map<String, Conv> convs = new LinkedHashMap<>();
    private final List<Entry> msgs = new ArrayList<>();
    /**
     * What was removed from the tablet, by {@link #sig}: a notification that still shows it does not bring it back. Oldest first, capped.
     */
    private final java.util.LinkedHashSet<String> gone = new java.util.LinkedHashSet<>();
    static final int MAX_GONE = 3000;
    private long next = 1;
    private long version = 1;
    private boolean loaded;
    /**
     * Round 58 (audit P2): changes are written once, {@link #SAVE_DELAY_MS} after the first of them, not at every change. The whole log (up to
     * 3000 messages, about 1 MB of JSON, with fsync) was written several times per Texts visit and once per incoming chat, under this lock.
     * Losing the last second and a half to a crash only loses lines the next notifications bring back; ids stay unique (numbering starts
     * from the clock: review R8).
     */
    static final long SAVE_DELAY_MS = 1500;
    private boolean dirty;
    /** A delayed save is on its way (review R3: a failed save leaves {@link #dirty} set, and the next change schedules another, as before). */
    private boolean scheduled;
    private static final java.util.concurrent.ScheduledThreadPoolExecutor SAVER = saver();

    private static java.util.concurrent.ScheduledThreadPoolExecutor saver() {
        java.util.concurrent.ScheduledThreadPoolExecutor e = new java.util.concurrent.ScheduledThreadPoolExecutor(1, r -> {
            Thread t = new Thread(r, "linkmeter-chatlog-save");
            t.setDaemon(true);
            return t;
        });
        e.setKeepAliveTime(10, java.util.concurrent.TimeUnit.SECONDS);
        e.allowCoreThreadTimeOut(true);
        return e;
    }

    /** file null: kept in memory only (tests). */
    ChatLog(File file, LongSupplier clock) {
        this.file = file;
        this.clock = clock;
    }

    /** A conversation's id: the same notification conversation always gets the same one. Lower case, so it survives PhoneNumbers.key. */
    static String convId(String pkg, String conversation) {
        long h = 1125899906842597L; // a 64-bit string hash (FNV-like), stable across runs and devices
        String s = (pkg == null ? "" : pkg) + "|" + (conversation == null ? "" : conversation);
        for (int i = 0; i < s.length(); i++) {
            h = 31 * h + s.charAt(i);
            h ^= (h >>> 29);
        }
        String hex = Long.toHexString(h);
        while (hex.length() < 16) {
            hex = "0" + hex;
        }
        return "c:" + hex;
    }

    static boolean isConvId(String key) {
        return key != null && key.startsWith("c:") && key.length() == 18 && key.substring(2).matches("[0-9a-f]{16}");
    }

    static boolean isChatId(String id) {
        return id != null && id.matches("c[0-9]{1,12}");
    }

    private static String cut(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String words(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }

    private static String sig(String conv, boolean mine, long time, String text) {
        return conv + "|" + (mine ? 1 : 0) + "|" + time + "|" + Integer.toHexString(words(text).hashCode());
    }

    synchronized long version() {
        return version; // round 58 review R1: no load() here (the counter lives in memory): the badge look must not read the whole log back
    }

    private void changed() {
        version++;
        if (file == null) {
            return;
        }
        dirty = true;
        if (scheduled) {
            return;
        }
        scheduled = true;
        try {
            SAVER.schedule(this::flush, SAVE_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            flush(); // no thread to be had: write now, as before
        }
    }

    /** Round 58 (P2): writes the changes not written yet (the delayed save, the sleep of Texts, tests). */
    synchronized void flush() {
        scheduled = false;
        if (!dirty) {
            return;
        }
        dirty = !save(); // round 58 review R3: a failed write stays to be written (and the log stays in memory)
    }

    /** Round 58 review R10: {@link #unload} on the save thread, so the caller (the phone's main thread) never waits for a write. */
    void unloadLater() {
        try {
            SAVER.execute(this::unload);
        } catch (RuntimeException e) {
            unload();
        }
    }

    /**
     * Round 58 (P2): Texts went to sleep on the phone: the changes are written and the parsed log (several MB of heap when full) is let go; the
     * next use reads the file again. The version counter stays, so the tablet's "since" stamp never sees an old value again.
     */
    synchronized void unload() {
        flush();
        if (file == null || dirty) {
            return; // nothing to read it back from (tests), or the write failed (review R3: nothing unwritten is let go)
        }
        convs.clear();
        msgs.clear();
        gone.clear();
        loaded = false;
    }

    /** Two lines of one conversation are the same message: same side, same words, and the same time (or, for mine, within 2 minutes). */
    private Entry find(String conv, Line l) {
        String w = words(l.text);
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Entry e = msgs.get(i);
            if (!e.conv.equals(conv) || e.mine != l.mine || !words(e.text).equals(w)) {
                continue;
            }
            long gap = Math.abs(e.time - l.time);
            if (gap == 0 || (l.mine && gap < SmsMerge.SAME_MS) || (!l.mine && gap < 2000 && e.sender.equals(cut(l.sender, 200)))) {
                return e;
            }
        }
        return null;
    }

    /**
     * Keeps what a notification shows. Its lines that are new are kept (a line from someone else that came in a notification is unread);
     * the conversation's names are brought up to date. Returns true if anything changed.
     */
    synchronized boolean take(Note note) {
        load();
        if (!isConvId(note.conv)) {
            return false;
        }
        long now = clock.getAsLong();
        boolean any = false;
        Conv c = convs.get(note.conv);
        if (c == null && note.lines.isEmpty()) {
            return false; // review R1: nothing to keep (a hidden copy, for one): no conversation is made for it
        }
        if (c == null) {
            c = new Conv();
            c.id = note.conv;
            convs.put(c.id, c);
            any = true;
        }
        String title = note.redacted ? "" : cut(note.title, 200);
        if (!title.isEmpty() && !title.equals(c.title)) {
            c.title = title;
            any = true;
        }
        if (note.group && !c.group && !note.redacted) {
            c.group = true; // once a group, always (a later notification with one sender in it does not make it one person's)
            any = true;
        }
        if (c.group && !c.addrKey.isEmpty()) {
            c.addrKey = ""; // re-check N4: a group first seen with one sender is not that person's conversation
            c.number = "";
            any = true;
        }
        if (!c.group && !note.addrKey.isEmpty() && !note.addrKey.equals(c.addrKey)) {
            c.addrKey = note.addrKey;
            c.number = cut(note.number, 40);
            any = true;
        }
        c.seen = now;
        for (Line l : note.lines) {
            if (words(l.text).isEmpty() && !l.media) {
                continue;
            }
            if (l.time <= 0 || l.time > now + 24 * 3600_000L) {
                continue; // a line without a believable time cannot be told apart from the next one with the same words
            }
            if (gone.contains(sig(note.conv, l.mine, l.time, l.text))) {
                continue; // removed from the tablet: it stays removed
            }
            Entry e = find(note.conv, l);
            if (e != null) {
                if (e.mine && e.fromTablet && e.time != l.time && l.time > 0) {
                    e.time = l.time; // the messaging app's own time for my reply
                    any = true;
                }
                continue;
            }
            e = new Entry();
            e.n = next++;
            e.conv = note.conv;
            e.sender = l.mine ? "" : cut(l.sender, 200);
            e.text = cut(l.text, MAX_TEXT);
            e.time = l.time;
            e.mine = l.mine;
            e.media = l.media;
            e.unread = !l.mine;
            msgs.add(e);
            any = true;
        }
        if (any) {
            trim();
            changed();
        }
        return any;
    }

    /**
     * The notifications that are still on the phone, by conversation: a conversation that had unread messages and no longer has a
     * notification was read (or swiped away) on the phone, so its messages are read here too.
     */
    synchronized boolean syncActive(Collection<String> activeConvs) {
        load();
        Set<String> active = new HashSet<>(activeConvs);
        boolean any = false;
        for (Entry e : msgs) {
            if (e.unread && !active.contains(e.conv)) {
                e.unread = false;
                any = true;
            }
        }
        if (any) {
            changed();
        }
        return any;
    }

    /**
     * Review R3: the conversation's notification, seen at a look after the listener slept, holds only messages from {@code oldest} on:
     * what came before and is still unread here was read on the phone meanwhile (the messaging app shows only the unread ones). The caller
     * passes only a notification with fewer lines than Android keeps (25), so that none was dropped by Android itself.
     */
    synchronized boolean readBefore(String conv, long oldest) {
        load();
        boolean any = false;
        for (Entry e : msgs) {
            if (e.unread && e.conv.equals(conv) && e.time < oldest) {
                e.unread = false;
                any = true;
            }
        }
        if (any) {
            changed();
        }
        return any;
    }

    /** A conversation was read (its notification went, or the tablet opened it). */
    synchronized boolean markRead(String conv) {
        load();
        boolean any = false;
        for (Entry e : msgs) {
            if (e.unread && e.conv.equals(conv)) {
                e.unread = false;
                any = true;
            }
        }
        if (any) {
            changed();
        }
        return any;
    }

    /** A reply sent from the tablet through the notification's reply button: kept as mine at once (the notification may never show it). */
    synchronized Entry addMine(String conv, String text, long time) {
        load();
        Entry e = new Entry();
        e.n = next++;
        e.conv = conv;
        e.text = cut(text, MAX_TEXT);
        e.time = time;
        e.mine = true;
        e.kind = KIND_CHAT;
        e.fromTablet = true;
        msgs.add(e);
        trim();
        changed();
        return copy(e);
    }

    /** Takes back a reply that could not be sent after all. */
    synchronized void forget(long n) {
        load();
        for (int i = 0; i < msgs.size(); i++) {
            if (msgs.get(i).n == n) {
                msgs.remove(i);
                changed();
                return;
            }
        }
    }

    /**
     * The decisions about messages (message number -> kind, see the kinds), all at once: ONE write of the file when a kind changed, none
     * when only the time of the look changed (that one matters only while the process lives).
     */
    synchronized void classify(Map<Long, Integer> kinds, long checkedAt) {
        load();
        boolean any = false;
        for (Entry e : msgs) {
            Integer k = kinds.get(e.n);
            if (k == null) {
                continue;
            }
            e.checked = checkedAt;
            if (e.kind != k) {
                e.kind = k;
                if (k == KIND_SMS) {
                    e.unread = false; // the database's copy has its own read state
                }
                any = true;
            }
        }
        if (any) {
            changed();
        }
    }

    /** Messages ("c12") and whole conversations ("c:...") removed from this log. Returns the message ids that were here. */
    synchronized List<String> remove(Collection<String> ids, Collection<String> convIds) {
        load();
        Set<String> want = new HashSet<>(ids);
        Set<String> wantConv = new HashSet<>(convIds);
        List<String> done = new ArrayList<>();
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Entry e = msgs.get(i);
            if (want.contains(e.id()) || wantConv.contains(e.conv)) {
                if (want.contains(e.id())) {
                    done.add(e.id());
                }
                gone.add(sig(e.conv, e.mine, e.time, e.text));
                msgs.remove(i);
            }
        }
        while (gone.size() > MAX_GONE) {
            gone.remove(gone.iterator().next());
        }
        boolean any = !done.isEmpty();
        for (String c : wantConv) {
            any |= convs.remove(c) != null;
        }
        if (any || !wantConv.isEmpty()) {
            changed();
        }
        return done;
    }

    synchronized List<Conv> convs() {
        load();
        List<Conv> out = new ArrayList<>();
        for (Conv c : convs.values()) {
            out.add(c.copy());
        }
        return out;
    }

    synchronized Conv conv(String id) {
        load();
        Conv c = convs.get(id);
        return c == null ? null : c.copy();
    }

    private static Entry copy(Entry e) {
        Entry c = new Entry();
        c.n = e.n;
        c.conv = e.conv;
        c.sender = e.sender;
        c.text = e.text;
        c.time = e.time;
        c.mine = e.mine;
        c.media = e.media;
        c.unread = e.unread;
        c.kind = e.kind;
        c.checked = e.checked;
        c.fromTablet = e.fromTablet;
        return c;
    }

    /** Every kept message, oldest first (copies). */
    synchronized List<Entry> all() {
        load();
        List<Entry> out = new ArrayList<>();
        for (Entry e : msgs) {
            out.add(copy(e));
        }
        return out;
    }

    /** The kept messages of one conversation, oldest first (copies). */
    synchronized List<Entry> of(String conv) {
        load();
        List<Entry> out = new ArrayList<>();
        for (Entry e : msgs) {
            if (e.conv.equals(conv)) {
                out.add(copy(e));
            }
        }
        return out;
    }

    synchronized void clear() {
        load();
        msgs.clear();
        convs.clear();
        gone.clear();
        changed();
    }

    private void trim() {
        long oldest = clock.getAsLong() - MAX_AGE_MS;
        Collections.sort(msgs, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                int c = Long.compare(a.time, b.time);
                return c != 0 ? c : Long.compare(a.n, b.n);
            }
        });
        // review R12: a copy of a text the database has is not shown; after a day it is only a tombstone, so it is not taken again
        long copies = clock.getAsLong() - SMS_COPY_MS;
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Entry e = msgs.get(i);
            if (e.kind == KIND_SMS && e.time < copies) {
                gone.add(sig(e.conv, e.mine, e.time, e.text));
                msgs.remove(i);
            }
        }
        long chars = 0;
        for (Entry e : msgs) {
            chars += e.text.length() + e.sender.length();
        }
        while (!msgs.isEmpty() && (msgs.size() > MAX_MSGS || msgs.get(0).time < oldest || chars > MAX_CHARS)) {
            Entry e = msgs.remove(0);
            chars -= e.text.length() + e.sender.length();
        }
        while (gone.size() > MAX_GONE) {
            gone.remove(gone.iterator().next());
        }
        if (convs.size() > MAX_CONVS) {
            Set<String> used = new HashSet<>();
            for (Entry e : msgs) {
                used.add(e.conv);
            }
            List<Conv> byAge = new ArrayList<>(convs.values());
            Collections.sort(byAge, new Comparator<Conv>() {
                @Override
                public int compare(Conv a, Conv b) {
                    return Long.compare(a.seen, b.seen);
                }
            });
            for (Conv c : byAge) {
                if (convs.size() <= MAX_CONVS) {
                    break;
                }
                if (!used.contains(c.id)) {
                    convs.remove(c.id);
                }
            }
        }
    }

    // ------------------------------------------------------------ the file

    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        // review R8: a new or lost file numbers from the clock, never from 1 again: the tablet hides deleted messages by id
        next = seed();
        if (file == null || !file.isFile()) {
            return;
        }
        try {
            Map<String, Object> m = Json.parseObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            next = Math.max(next, Json.num(m, "next", 1));
            for (Map<String, Object> o : Json.objects(m, "convs")) {
                Conv c = new Conv();
                c.id = Json.str(o, "id", "");
                if (!isConvId(c.id)) {
                    continue;
                }
                c.title = Json.str(o, "t", "");
                c.group = Json.bool(o, "g", false);
                c.addrKey = Json.str(o, "k", "");
                c.number = Json.str(o, "num", "");
                c.seen = Json.num(o, "seen", 0);
                convs.put(c.id, c);
            }
            for (Map<String, Object> o : Json.objects(m, "msgs")) {
                Entry e = new Entry();
                e.n = Json.num(o, "n", 0);
                e.conv = Json.str(o, "c", "");
                if (e.n <= 0 || !convs.containsKey(e.conv)) {
                    continue;
                }
                e.sender = Json.str(o, "s", "");
                e.text = Json.str(o, "x", "");
                e.time = Json.num(o, "t", 0);
                e.mine = Json.bool(o, "me", false);
                e.media = Json.bool(o, "md", false);
                e.unread = Json.bool(o, "u", false);
                e.kind = (int) Json.num(o, "k", KIND_UNKNOWN);
                e.checked = Json.num(o, "ck", 0);
                e.fromTablet = Json.bool(o, "tab", false);
                next = Math.max(next, e.n + 1);
                msgs.add(e);
            }
            gone.addAll(SmsJson.strings(m, "gone"));
        } catch (IOException | RuntimeException e) {
            // an unreadable file (cut off by a crash): start again; the next notifications fill it
            convs.clear();
            msgs.clear();
            gone.clear();
            next = Math.max(next, seed());
        }
    }

    /**
     * Review R8: where numbering starts in a new (or lost) file: 1000 numbers for every second since 2023-11-14 (12 digits from 2027 until about
     * 2055, the most an id may have), so a file started later never hands out a number an earlier one used (that would take more
     * than 1000 messages a second).
     */
    private long seed() {
        long s = clock.getAsLong() / 1000 - 1_700_000_000L;
        return Math.max(1, s * 1000);
    }

    /** For tests (round 58 review R8): how many times the log was written. */
    int saves;

    private boolean save() {
        if (file == null) {
            return true;
        }
        saves++;
        List<Object> cs = new ArrayList<>();
        for (Conv c : convs.values()) {
            cs.add(Json.obj("id", c.id, "t", c.title, "g", c.group, "k", c.addrKey, "num", c.number, "seen", c.seen));
        }
        List<Object> ms = new ArrayList<>();
        for (Entry e : msgs) {
            ms.add(Json.obj("n", e.n, "c", e.conv, "s", e.sender, "x", e.text, "t", e.time, "me", e.mine, "md", e.media, "u", e.unread,
                    "k", e.kind, "ck", e.checked, "tab", e.fromTablet));
        }
        byte[] bytes = Json.write(Json.obj("next", next, "convs", cs, "msgs", ms, "gone", new ArrayList<>(gone))).getBytes(StandardCharsets.UTF_8);
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            return false;
        }
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes);
            out.getFD().sync();
        } catch (IOException e) {
            tmp.delete();
            return false;
        }
        if (!tmp.renameTo(file)) {
            tmp.delete();
            return false;
        }
        return true;
    }

    /** For tests: the conversations by id. */
    synchronized Map<String, Conv> convMap() {
        load();
        Map<String, Conv> out = new HashMap<>();
        for (Conv c : convs.values()) {
            out.put(c.id, c.copy());
        }
        return out;
    }
}
