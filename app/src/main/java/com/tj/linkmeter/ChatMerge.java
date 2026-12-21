package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Round 56. No Android in here (tested in tools/test/ChatsTest.java). Puts the chats that the phone saw in the messaging app's
 * notifications ({@link ChatLog}) together with the conversations of Android's messages database, so that one person is ONE conversation,
 * as in Google Messages: a chat goes to the person's text conversation when the notification says who it is (a number, a contact, a name
 * that only one conversation has); a group chat or a stranger it cannot place stays a conversation of its own, keyed by its "c:" id.
 */
final class ChatMerge {
    private ChatMerge() {}

    /** How far apart in time a notification's line and the database's copy of the same text may be. */
    static final long SAME_MS = 10 * 60_000L;
    /** A picture's notification line and the picture message in the database: closer than this. */
    static final long SAME_MEDIA_MS = 2 * 60_000L;
    /** A message the database still has no copy of after this long is a chat. */
    static final long DECIDE_MS = 3 * 60_000L;

    private static String words(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }

    private static boolean hasLetters(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isLetter(s.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /** The digits of a title that is a phone number ("(555) 123-4567"), else "". */
    static String numberTitle(String title) {
        if (title == null || hasLetters(title)) {
            return "";
        }
        String d = PhoneNumbers.digits(title);
        return d.length() >= 7 && d.length() <= 15 ? d : "";
    }

    /** Which conversation key a chat conversation belongs to (see the class). */
    static String keyFor(ChatLog.Conv c, List<Sms.Thread> threads) {
        return keyFor(c, threads, null);
    }

    /** {@link #nameIndex}: two one-person conversations have that name. */
    private static final String AMBIGUOUS = "\u0000two";

    /**
     * Round 58 (audit P4): normalised name of every one-person conversation -> its key (or {@link #AMBIGUOUS}), made once per request instead
     * of a regex over every conversation's name for every chat conversation (up to 400 x 300 on each Texts request).
     */
    static Map<String, String> nameIndex(List<Sms.Thread> threads) {
        Map<String, String> out = new java.util.HashMap<>();
        for (Sms.Thread th : threads) {
            if (th.addresses.size() == 1 && th.key.indexOf(',') < 0) {
                String n = words(th.name).toLowerCase(Locale.ROOT);
                if (n.isEmpty()) {
                    continue;
                }
                String had = out.get(n);
                if (had == null) {
                    out.put(n, th.key);
                } else if (!had.equals(th.key)) {
                    out.put(n, AMBIGUOUS);
                }
            }
        }
        return out;
    }

    /** @param index {@link #nameIndex} of {@code threads}, or null to work it out here */
    static String keyFor(ChatLog.Conv c, List<Sms.Thread> threads, Map<String, String> index) {
        if (!c.addrKey.isEmpty()) {
            return c.addrKey;
        }
        if (c.group) {
            return c.id;
        }
        String num = numberTitle(c.title);
        if (!num.isEmpty()) {
            return PhoneNumbers.key(num);
        }
        String t = words(c.title).toLowerCase(Locale.ROOT);
        if (t.isEmpty()) {
            return c.id;
        }
        String found = (index != null ? index : nameIndex(threads)).get(t);
        return found == null || AMBIGUOUS.equals(found) ? c.id : found; // two conversations have that name: no guessing
    }

    /** conversation key -> the chat conversations in it (usually one). */
    static Map<String, List<ChatLog.Conv>> byKey(List<ChatLog.Conv> convs, List<Sms.Thread> threads) {
        Map<String, List<ChatLog.Conv>> out = new LinkedHashMap<>();
        Map<String, String> index = null;
        for (ChatLog.Conv c : convs) {
            if (index == null && c.addrKey.isEmpty() && !c.group) {
                index = nameIndex(threads); // round 58 (P4): once, and only when a conversation needs a name lookup
            }
            String k = keyFor(c, threads, index);
            List<ChatLog.Conv> l = out.get(k);
            if (l == null) {
                l = new ArrayList<>();
                out.put(k, l);
            }
            l.add(c);
        }
        return out;
    }

    /** What the phone decides about a message: the database has a copy (SMS), it is a chat, or not yet known. */
    static int decide(ChatLog.Entry e, long now, boolean inDatabase) {
        if (inDatabase) {
            return ChatLog.KIND_SMS;
        }
        return now - e.time > DECIDE_MS ? ChatLog.KIND_CHAT : ChatLog.KIND_UNKNOWN;
    }

    /** The words shown for a line: its own, or "Photo" for a picture without words (what Google Messages itself says). */
    static String body(ChatLog.Entry e) {
        String w = words(e.text);
        return w.isEmpty() && e.media ? "Photo" : e.text;
    }

    /** A kept message as a message of the conversation {@code key}. */
    static Sms.Msg msg(ChatLog.Entry e, String key, ChatLog.Conv c) {
        Sms.Msg m = new Sms.Msg();
        m.id = e.id();
        m.key = key;
        if (e.mine) {
            m.address = c != null && !c.number.isEmpty() ? c.number : "";
        } else if (c != null && c.group) {
            m.address = e.sender; // who wrote it in the group (a name)
        } else {
            m.address = c != null && !c.number.isEmpty() ? c.number : e.sender;
        }
        m.body = body(e);
        m.time = e.time;
        m.mine = e.mine;
        m.state = e.mine ? Sms.STATE_SENT : Sms.STATE_NONE;
        m.unread = e.unread && !e.mine;
        return m;
    }

    /** The messages of the chat conversations of one key that are shown: not the notifications of texts the database has. */
    static List<Sms.Msg> shown(List<ChatLog.Entry> entries, String key, Map<String, ChatLog.Conv> convs) {
        List<Sms.Msg> out = new ArrayList<>();
        for (ChatLog.Entry e : entries) {
            if (e.kind != ChatLog.KIND_SMS) {
                out.add(msg(e, key, convs.get(e.conv)));
            }
        }
        return out;
    }

    /** Is this chat message a copy of a message of the database (belt and braces: also checked when it was classified)? */
    static boolean copyOf(Sms.Msg chat, List<Sms.Msg> sms) {
        String w = words(chat.body);
        for (Sms.Msg s : sms) {
            if (s.mine != chat.mine) {
                continue;
            }
            long gap = Math.abs(s.time - chat.time);
            if (gap < SAME_MS && words(s.body).equals(w)) {
                return true;
            }
            if (gap < SAME_MEDIA_MS && w.equals("Photo") && !s.parts.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static final Comparator<Sms.Msg> OLDEST_FIRST = new Comparator<Sms.Msg>() {
        @Override
        public int compare(Sms.Msg a, Sms.Msg b) {
            int c = Long.compare(a.time, b.time);
            return c != 0 ? c : a.id.compareTo(b.id);
        }
    };

    /** One conversation, oldest first: the database's messages (and the tablet's log) plus the chats that are not copies of them. */
    static List<Sms.Msg> messages(List<Sms.Msg> sms, List<Sms.Msg> chats) {
        List<Sms.Msg> out = new ArrayList<>(sms);
        for (Sms.Msg c : chats) {
            if (!copyOf(c, sms)) {
                out.add(c);
            }
        }
        Collections.sort(out, OLDEST_FIRST);
        return out;
    }

    /**
     * The conversation list with the chats in it, newest first. A chat newer than a conversation's newest message takes over its line and
     * time; unread chats from the other person make it unread and count in its number of new messages.
     *
     * @param chatsByKey the shown chat messages of every key (see {@link #shown})
     * @param titles     for a key that only chats have: the name to show
     * @param numbers    for such a key: the number to send to ("" = none known; the key itself is then the address, a "c:" id)
     */
    static List<Sms.Thread> threads(List<Sms.Thread> sms, Map<String, List<Sms.Msg>> chatsByKey, Map<String, String> titles,
            Map<String, String> numbers) {
        Map<String, Sms.Thread> byKey = new LinkedHashMap<>();
        for (Sms.Thread t : sms) {
            byKey.put(t.key, t.copy());
        }
        for (Map.Entry<String, List<Sms.Msg>> en : chatsByKey.entrySet()) {
            List<Sms.Msg> chats = en.getValue();
            if (chats.isEmpty()) {
                continue;
            }
            String key = en.getKey();
            Sms.Thread t = byKey.get(key);
            if (t == null) {
                t = new Sms.Thread();
                t.key = key;
                String num = numbers.get(key);
                t.addresses.add(num != null && !num.isEmpty() ? num : key);
                String title = titles.get(key);
                t.name = title != null && !title.isEmpty() ? title : PhoneNumbers.pretty(t.addresses.get(0));
                t.newIn = 0;
                byKey.put(key, t);
            }
            Sms.Msg newest = null;
            int unreadIn = 0;
            long lastIn = 0;
            boolean textsUnread = t.unread; // review R9: the texts' own state, before the chats
            for (Sms.Msg m : chats) {
                if (newest == null || m.time >= newest.time) {
                    newest = m;
                }
                // an unread chat older than the conversation's newest text was read, unless that text is unread too (review R9)
                if (m.unread && !m.mine && (textsUnread || m.time > t.time - SAME_MS)) {
                    unreadIn++;
                    lastIn = Math.max(lastIn, m.time);
                }
            }
            t.count += chats.size();
            if (newest != null && newest.time >= t.time) {
                t.time = newest.time;
                t.snippet = SmsPreview.line(newest);
            }
            if (unreadIn > 0) {
                t.unread = true;
                t.newIn = Math.max(0, t.newIn) + unreadIn;
                t.lastIn = Math.max(t.lastIn, lastIn);
            }
        }
        List<Sms.Thread> out = new ArrayList<>(byKey.values());
        Collections.sort(out, new Comparator<Sms.Thread>() {
            @Override
            public int compare(Sms.Thread a, Sms.Thread b) {
                int c = Long.compare(b.time, a.time);
                return c != 0 ? c : a.key.compareTo(b.key);
            }
        });
        return out;
    }

    /** The chat conversations' names and numbers by key, for {@link #threads}. */
    static void namesAndNumbers(Map<String, List<ChatLog.Conv>> byKey, Map<String, String> titles, Map<String, String> numbers) {
        for (Map.Entry<String, List<ChatLog.Conv>> en : byKey.entrySet()) {
            for (ChatLog.Conv c : en.getValue()) {
                if (!c.title.isEmpty() && !titles.containsKey(en.getKey())) {
                    titles.put(en.getKey(), c.title);
                }
                String num = !c.number.isEmpty() ? c.number : ChatLog.isConvId(en.getKey()) ? "" : numberTitle(c.title);
                if (!num.isEmpty() && !numbers.containsKey(en.getKey())) {
                    numbers.put(en.getKey(), num);
                }
            }
        }
    }

    /** For a group chat: who wrote what, by PhoneNumbers.key of the sender's name (the tablet's bubbles say who wrote them). */
    static Map<String, String> senders(List<Sms.Msg> chats) {
        Map<String, String> out = new HashMap<>();
        for (Sms.Msg m : chats) {
            if (!m.mine && !m.address.isEmpty()) {
                out.put(PhoneNumbers.key(m.address), m.address);
            }
        }
        return out;
    }
}
