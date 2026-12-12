package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * No Android in here (tested in tools/test/TextsLogicTest.java). Which conversations the Texts list shows and in which order: the
 * phone's conversations, with the tablet's own choices ({@link TextsLocal}) applied: deleted ones are gone, archived ones are in
 * their own list, pinned ones come first, unread ones are marked, a search or "unread only" narrows the list.
 */
final class ThreadListRules {
    private ThreadListRules() {}

    /** One line of the list. */
    static final class Item {
        final Sms.Thread t;
        /** The phone says it is unread and it has not been opened on this tablet since. */
        final boolean unread;
        /** How many messages came since it was last opened here (0 when that is not known: show a dot, not a number). */
        final int newCount;
        final boolean pinned;
        final boolean muted;

        Item(Sms.Thread t, boolean unread, int newCount, boolean pinned, boolean muted) {
            this.t = t;
            this.unread = unread;
            this.newCount = newCount;
            this.pinned = pinned;
            this.muted = muted;
        }
    }

    /**
     * How many texts a conversation shows as new (0 = "unread" with no number): the texts that came since it was last opened here,
     * never more than the received messages the phone calls unread when it says how many (sent ones are not new, round 39).
     */
    static int newCount(Sms.Thread t, boolean unread, int seen) {
        if (!unread) {
            return 0;
        }
        int sinceSeen = seen > 0 ? t.count - seen : Integer.MAX_VALUE;
        int n = t.newIn >= 0 ? Math.min(t.newIn, sinceSeen) : (seen > 0 ? sinceSeen : 0);
        return n == 0 && t.newIn < 0 && seen <= 0 ? 0 : Math.max(1, Math.min(99, n));
    }

    /**
     * @param query       what was typed in the search box ("" = no search)
     * @param unreadOnly  only the unread ones
     * @param archived    the archived list instead of the main list
     */
    static List<Item> build(List<Sms.Thread> threads, TextsLocal local, String query, boolean unreadOnly, boolean archived) {
        List<Item> out = new ArrayList<>();
        for (Sms.Thread t : threads) {
            if (local.isCleared(t.key, t.time)) {
                continue;
            }
            boolean isArchived = local.isArchived(t.key, t.time);
            if (isArchived != archived) {
                continue;
            }
            if (!matches(t, query)) {
                continue;
            }
            // round 39: dated by the newest RECEIVED unread message when the phone says (a text sent from here moves the conversation's
            // own time and count and is not new), else by the conversation's time as before
            boolean unread = t.unread && (t.lastIn > 0 ? t.lastIn : t.time) > local.seenAt(t.key);
            if (unreadOnly && !unread) {
                continue;
            }
            int fresh = newCount(t, unread, local.seenCount(t.key));
            out.add(new Item(t, unread, fresh, local.isPinned(t.key), local.isMuted(t.key)));
        }
        Collections.sort(out, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                if (a.pinned != b.pinned) {
                    return a.pinned ? -1 : 1;
                }
                int c = Long.compare(b.t.time, a.t.time);
                return c != 0 ? c : a.t.key.compareTo(b.t.key);
            }
        });
        return out;
    }

    /**
     * Up to when a conversation counts as read after it was opened and its newest messages were shown. The phone dates a conversation by
     * its newest row, which can be one the conversation view does not show (a "picture message waiting" notice, a failed download); if only
     * the newest SHOWN message counted, the list time stayed newer than the seen time and the conversation stayed unread for ever
     * although it was opened and read. So the list's time counts too when it is known (0 = not known).
     */
    static long seenUpTo(long newestShown, long listTime) {
        return Math.max(newestShown, Math.max(0, listTime));
    }

    /** How many conversations are unread (the number on the tab); muted ones do not count. */
    static int unreadCount(List<Item> items) {
        int n = 0;
        for (Item i : items) {
            if (i.unread && !i.muted) {
                n++;
            }
        }
        return n;
    }

    /**
     * The number on the Texts tab in the bottom bar: the new texts of the conversations in the main list that are unread (the phone
     * says so and they were not opened on this tablet since), muted ones left out. A conversation counts the texts that came since it
     * was last opened here when that is known, else one.
     */
    static int badge(List<Sms.Thread> threads, TextsLocal local) {
        int n = 0;
        for (Item i : build(threads, local, "", false, false)) {
            if (i.unread && !i.muted) {
                n += Math.max(1, i.newCount);
            }
        }
        return n;
    }

    /** How many conversations are in the archived list. */
    static int archivedCount(List<Sms.Thread> threads, TextsLocal local) {
        int n = 0;
        for (Sms.Thread t : threads) {
            if (!local.isCleared(t.key, t.time) && local.isArchived(t.key, t.time)) {
                n++;
            }
        }
        return n;
    }

    private static String digits(String s) {
        StringBuilder d = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) >= '0' && s.charAt(i) <= '9') {
                d.append(s.charAt(i));
            }
        }
        return d.toString();
    }

    /** Does the conversation answer the search? Names and texts by letters (any case), numbers by their digits (three or more). */
    static boolean matches(Sms.Thread t, String query) {
        if (query == null) {
            return true;
        }
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return true;
        }
        if (t.name.toLowerCase(Locale.ROOT).contains(q) || t.snippet.toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        String qd = digits(q);
        if (qd.length() >= 3) {
            for (String a : t.addresses) {
                if (digits(a).contains(qd)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The grey line under the name: the last text on one line, or what is in it that is not text; nothing readable when previews are
     * hidden. "No messages" is only for a conversation that really has none: when the phone says there are messages but gives no words
     * (an older phone app, or a message with nothing to read in it) the line says so and does not say there is nothing.
     */
    static String preview(Sms.Thread t, boolean hide) {
        if (hide) {
            return t.unread ? "New message" : "Message";
        }
        String s = SmsPreview.line(t.snippet, t.attachment);
        if (!s.isEmpty()) {
            String reaction = t.attachment ? null : SmsReactions.previewOf(t.snippet); // "Reacted 👍 to “see you at 7”"
            return reaction != null ? reaction : s;
        }
        return t.unread ? "New message" : t.count > 0 ? "Message" : "No messages";
    }

    /**
     * What this tablet itself knows of a conversation's newest message: it is open here, a text was just sent from here, or its newest
     * messages were asked for because the phone's list gave no words for it (an older phone app, a picture message).
     */
    static final class Known {
        final long time;
        final String body;
        final boolean files;

        Known(long time, String body, boolean files) {
            this.time = time;
            this.body = body == null ? "" : body;
            this.files = files;
        }

        static Known of(Sms.Msg m) {
            return new Known(m.time, m.body, !m.parts.isEmpty());
        }
    }

    /**
     * The grey line with what the tablet knows: its newest message wins when it is at least as new as the phone's list says and has
     * something to show (a text sent a moment ago, a conversation that is open, words the phone's list did not give).
     */
    static String preview(Sms.Thread t, boolean hide, Known k) {
        if (!hide && k != null && k.time >= t.time) {
            String s = SmsPreview.line(k.body, k.files);
            if (!s.isEmpty()) {
                String reaction = k.files ? null : SmsReactions.previewOf(k.body);
                return reaction != null ? reaction : s;
            }
        }
        return preview(t, hide);
    }

    /**
     * Should the tablet ask the phone for this conversation's newest messages? The phone's list has no words for it, it has messages, and
     * nothing the tablet knows is as new.
     */
    static boolean needsWords(Sms.Thread t, Known k) {
        return SmsPreview.line(t.snippet, t.attachment).isEmpty() && (t.count > 0 || t.unread) && (k == null || k.time < t.time);
    }

    /** The name to show: the contact's name, or the number written nicely. */
    static String title(Sms.Thread t) {
        if (!t.name.isEmpty()) {
            return t.name;
        }
        StringBuilder sb = new StringBuilder();
        for (String a : t.addresses) {
            sb.append(sb.length() > 0 ? ", " : "").append(PhoneNumbers.pretty(a));
        }
        return sb.length() == 0 ? "Unknown" : sb.toString();
    }
}
