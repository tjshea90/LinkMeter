package com.tj.linkmeter;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Round 56 (docs/TEXTS_CHATS_R56.md): chats (RCS) read from the messaging app's notifications. ChatLog (what the phone keeps), ChatMerge
 * (one person is one conversation, a text the database has is never shown twice), TextsIdle (the phone's Texts sleep 90 s after the last
 * request), and SmsApi protocol 4 with a fake phone (lists, conversations, answering a chat, mark read, delete, the stamp, the state).
 */
public final class ChatsTest {
    static int failed;
    static int checks;

    static void check(boolean ok, String msg) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + msg);
        }
    }

    static final long T0 = 1_766_000_000_000L;

    static final class Clock implements java.util.function.LongSupplier {
        long now = T0;

        @Override
        public long getAsLong() {
            return now;
        }
    }

    static ChatLog.Line line(String sender, String text, long time, boolean mine) {
        ChatLog.Line l = new ChatLog.Line();
        l.sender = sender;
        l.text = text;
        l.time = time;
        l.mine = mine;
        return l;
    }

    static ChatLog.Note note(String conv, String title, String addrKey, String number, ChatLog.Line... lines) {
        ChatLog.Note n = new ChatLog.Note();
        n.conv = conv;
        n.title = title;
        n.addrKey = addrKey;
        n.number = number;
        n.lines.addAll(Arrays.asList(lines));
        return n;
    }

    public static void main(String[] args) throws Exception {
        log();
        persistence();
        merge();
        review();
        idle();
        api();
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    static void log() {
        Clock clock = new Clock();
        ChatLog log = new ChatLog(null, clock);
        String a = ChatLog.convId("com.google.android.apps.messaging", "s:42");
        check(ChatLog.isConvId(a), "a conversation id has the c: form: " + a);
        check(a.equals(ChatLog.convId("com.google.android.apps.messaging", "s:42")), "the same conversation gets the same id");
        check(!a.equals(ChatLog.convId("com.google.android.apps.messaging", "s:43")), "another conversation gets another id");
        check(a.equals(PhoneNumbers.key(a)), "the id survives PhoneNumbers.key (it is a conversation key)");
        check(a.equals(PhoneNumbers.threadKey(Collections.singletonList(a))), "and threadKey");
        check(!ChatLog.isConvId("c:XYZ") && !ChatLog.isConvId("5551234567") && !ChatLog.isConvId(null), "other keys are not conversation ids");
        check(ChatLog.isChatId("c12") && !ChatLog.isChatId("c") && !ChatLog.isChatId("s12") && !ChatLog.isChatId("c1x"), "chat message ids");

        long t = T0 - 60_000;
        check(log.take(note(a, "Dana", "5551234567", "+15551234567", line("Dana", "hi", t, false), line("Dana", "are you there", t + 1000, false))),
                "a new notification is kept");
        check(log.all().size() == 2, "both lines kept");
        check(log.all().get(0).unread && log.all().get(1).unread, "lines from the other person are unread");
        long v = log.version();
        check(!log.take(note(a, "Dana", "5551234567", "+15551234567", line("Dana", "hi", t, false), line("Dana", "are you there", t + 1000, false))),
                "the same notification again changes nothing");
        check(log.version() == v, "and the version stays");
        check(log.take(note(a, "Dana", "", "", line("Dana", "hi", t, false), line("Dana", "are you there", t + 1000, false),
                line("Dana", "hello?", t + 2000, false))), "an updated notification adds its new line");
        check(log.all().size() == 3, "three lines now");
        check(log.conv(a).addrKey.equals("5551234567"), "a later notification without a number keeps the number");
        check(log.take(note(a, "Dana", "", "", line("Dana", "hi", t + 9000, false))), "the same words at another time are another message");
        check(log.all().size() == 4, "four lines");
        check(!log.take(note(a, "Dana", "", "", line("Dana", "   ", t + 9500, false))), "an empty line is passed over");
        check(!log.take(note(a, "Dana", "", "", line("Dana", "no time", 0, false))), "a line without a time is passed over");
        check(!log.take(note("c:bad", "x", "", "", line("x", "y", t, false))), "a note with a bad conversation id is refused");

        // my reply from the tablet, then the notification shows it with the messaging app's own time
        clock.now = T0;
        ChatLog.Entry mine = log.addMine(a, "on my way", T0);
        check(mine.mine && mine.kind == ChatLog.KIND_CHAT && mine.id().startsWith("c"), "my reply is kept as a chat of mine");
        int before = log.all().size();
        log.take(note(a, "Dana", "", "", line("", "on my way", T0 + 3000, true)));
        check(log.all().size() == before, "the notification's copy of my reply is not a second message");
        boolean timed = false;
        for (ChatLog.Entry e : log.all()) {
            timed |= e.mine && e.time == T0 + 3000;
        }
        check(timed, "my reply takes the messaging app's time");
        log.forget(mine.n);
        check(log.all().size() == before - 1, "a reply that could not go is taken back");

        // read on the phone while nobody listened
        String b = ChatLog.convId("com.google.android.apps.messaging", "s:7");
        log.take(note(b, "Group", "", "", line("Ann", "pizza?", t, false)));
        check(log.syncActive(Collections.singletonList(b)), "a conversation without a notification any more is read");
        boolean aRead = true;
        boolean bUnread = false;
        for (ChatLog.Entry e : log.all()) {
            if (e.conv.equals(a)) {
                aRead &= !e.unread;
            } else {
                bUnread |= e.unread;
            }
        }
        check(aRead, "conversation a was read on the phone");
        check(bUnread, "conversation b still shows: still unread");
        check(log.markRead(b) && !log.markRead(b), "mark read once, then nothing to do");

        // remove: a notification that still shows it does not bring it back
        long pizzaN = 0;
        for (ChatLog.Entry e : log.all()) {
            if (e.text.equals("pizza?")) {
                pizzaN = e.n;
            }
        }
        List<String> done = log.remove(Collections.singletonList("c" + pizzaN), Collections.<String>emptyList());
        check(done.equals(Collections.singletonList("c" + pizzaN)), "the removed id is reported");
        check(!log.take(note(b, "Group", "", "", line("Ann", "pizza?", t, false))), "a removed message does not come back");
        check(log.take(note(b, "Group", "", "", line("Ann", "pizza?", t + 60_000, false))), "the same words later are a new message");
        log.remove(Collections.<String>emptyList(), Collections.singletonList(b));
        check(log.conv(b) == null && log.of(b).isEmpty(), "a removed conversation is gone with its messages");

        // classify in one go
        Map<Long, Integer> kinds = new HashMap<>();
        for (ChatLog.Entry e : log.all()) {
            kinds.put(e.n, ChatLog.KIND_SMS);
        }
        long v2 = log.version();
        log.classify(kinds, T0);
        check(log.version() == v2 + 1, "all decisions are one change (one write)");
        for (ChatLog.Entry e : log.all()) {
            check(e.kind == ChatLog.KIND_SMS && !e.unread, "an SMS copy is kept as such and is not unread");
        }
        log.classify(kinds, T0 + 1);
        check(log.version() == v2 + 1, "the same decisions again are no change");

        // the cap
        ChatLog big = new ChatLog(null, clock);
        String c = ChatLog.convId("p", "big");
        ChatLog.Note n = note(c, "Big", "", "");
        for (int i = 0; i < ChatLog.MAX_MSGS + 50; i++) {
            n.lines.add(line("Z", "m" + i, T0 - 100_000 + i, false));
        }
        big.take(n);
        check(big.all().size() == ChatLog.MAX_MSGS, "at most MAX_MSGS are kept: " + big.all().size());
        check(big.all().get(0).text.equals("m50"), "the oldest go first");
        ChatLog old = new ChatLog(null, clock);
        old.take(note(c, "Old", "", "", line("Z", "ancient", T0 - ChatLog.MAX_AGE_MS - 1, false), line("Z", "new", T0 - 1, false)));
        check(old.all().size() == 1 && old.all().get(0).text.equals("new"), "messages older than MAX_AGE_MS go");
    }

    static void persistence() throws Exception {
        File dir = Files.createTempDirectory("chats").toFile();
        File f = new File(new File(dir, "chats"), "log.json");
        Clock clock = new Clock();
        ChatLog a = new ChatLog(f, clock);
        String conv = ChatLog.convId("p", "x");
        a.take(note(conv, "Dana", "5551234567", "+15551234567", line("Dana", "hé 😀 \"quoted\"\nline", T0 - 5, false)));
        a.addMine(conv, "reply", T0);
        a.remove(Collections.singletonList("c999"), Collections.<String>emptyList());
        int before = a.saves;
        a.flush(); // round 58 (P2): the delayed save, now
        check(a.saves - before <= 1 && a.saves <= 1, "round 58 (P2, review R8): three changes are written once, not three times: " + a.saves);
        check(f.isFile(), "round 58 (P2): flush writes the file");
        ChatLog b = new ChatLog(f, clock);
        check(b.all().size() == 2, "the file is read back");
        check(b.all().get(0).text.equals("hé 😀 \"quoted\"\nline"), "words survive the file");
        check(b.conv(conv).number.equals("+15551234567") && b.conv(conv).addrKey.equals("5551234567"), "the number survives");
        long highest = 0;
        for (ChatLog.Entry e : b.all()) {
            highest = Math.max(highest, e.n);
        }
        ChatLog.Entry m = b.addMine(conv, "next", T0 + 1);
        check(m.n == highest + 1, "numbering goes on after the file: " + m.n);
        check(highest >= (T0 / 1000 - 1_700_000_000L) * 1000 && ChatLog.isChatId("c" + highest), "review R8: a new file numbers from the clock, not from 1, and the id is still valid: " + highest);
        b.flush();
        check(!new File(f.getPath() + ".tmp").exists(), "no temp file is left");
        // round 58 (P2): unload writes and lets go; the next use reads the file back, the version never goes back
        long v = b.version();
        b.unload();
        check(b.all().size() == 3 && b.version() >= v, "round 58 (P2): after unload the log is read back from the file and the version does not go back");
        Files.write(f.toPath(), "{not json".getBytes(StandardCharsets.UTF_8));
        clock.now = T0 + 5000;
        ChatLog c = new ChatLog(f, clock);
        check(c.all().isEmpty() && c.convs().isEmpty(), "a broken file starts empty, without an error");
        ChatLog.Entry fresh = c.addMine(conv, "after", T0 + 5000);
        check(fresh.n > m.n, "review R8: after a broken file a new message never gets an id used before: " + fresh.n + " > " + m.n);
    }

    static Sms.Thread th(String key, String name, long time, String... addrs) {
        Sms.Thread t = new Sms.Thread();
        t.key = key;
        t.name = name;
        t.time = time;
        t.addresses.addAll(Arrays.asList(addrs));
        t.providerId = 1;
        t.newIn = 0;
        return t;
    }

    static Sms.Msg msg(String id, String key, String body, long time, boolean mine) {
        Sms.Msg m = new Sms.Msg();
        m.id = id;
        m.key = key;
        m.body = body;
        m.time = time;
        m.mine = mine;
        return m;
    }

    static void review() {
        Clock clock = new Clock();
        ChatLog log = new ChatLog(null, clock);
        String code = ChatLog.convId("p", "s:bank");
        // R1: a hidden copy (its lines were passed over by ChatHub) makes no conversation and renames none
        ChatLog.Note hidden = note(code, "Messages", "", "");
        hidden.redacted = true;
        check(!log.take(hidden) && log.conv(code) == null, "R1: a hidden copy with no lines makes no conversation");
        log.take(note(code, "22395", "22395", "22395", line("22395", "Your code is 482913", T0 - 1000, false)));
        long v = log.version();
        for (int i = 0; i < 3; i++) {
            ChatLog.Note h = note(code, "Messages", "", "");
            h.redacted = true;
            log.take(h);
        }
        check(log.conv(code).title.equals("22395") && log.all().size() == 1 && log.version() == v,
                "R1: three hidden copies, minutes apart, change nothing that is shown");

        // R3: read on the phone while nobody listened, then a new message: the notification holds only the new one
        String dana = ChatLog.convId("p", "s:dana");
        log.take(note(dana, "Dana", "", "", line("Dana", "lunch?", T0 - 3 * 3600_000L, false)));
        log.take(note(dana, "Dana", "", "", line("Dana", "or tomorrow?", T0 - 3600_000L, false)));
        check(log.readBefore(dana, T0 - 3600_000L), "R3: what came before the notification's oldest line is read");
        int unread = 0;
        for (ChatLog.Entry e : log.of(dana)) {
            unread += e.unread ? 1 : 0;
        }
        check(unread == 1, "R3: one unread, as on the phone");

        // R12: a copy of a text is a tombstone after a day, and does not come back
        String sms = ChatLog.convId("p", "s:sms");
        log.take(note(sms, "Sam", "", "", line("Sam", "a text", T0 - 2 * ChatLog.SMS_COPY_MS, false)));
        Map<Long, Integer> kinds = new HashMap<>();
        for (ChatLog.Entry e : log.of(sms)) {
            kinds.put(e.n, ChatLog.KIND_SMS);
        }
        log.classify(kinds, T0);
        log.addMine(dana, "trigger a trim", T0);
        check(log.of(sms).isEmpty(), "R12: an SMS copy older than a day is no longer kept whole");
        check(!log.take(note(sms, "Sam", "", "", line("Sam", "a text", T0 - 2 * ChatLog.SMS_COPY_MS, false))), "R12: and is not taken again");

        // R9: an unread chat before an unread text counts
        List<Sms.Thread> ts = new ArrayList<>();
        Sms.Thread t = th("5551234567", "Dana", T0, "+15551234567");
        t.unread = true;
        t.newIn = 1;
        ts.add(t);
        Sms.Msg early = msg("c1", "5551234567", "chat at nine", T0 - 30 * 60_000L, false);
        early.unread = true;
        Map<String, List<Sms.Msg>> by = new HashMap<>();
        by.put("5551234567", new ArrayList<>(Collections.singletonList(early)));
        List<Sms.Thread> l = ChatMerge.threads(ts, by, new HashMap<String, String>(), new HashMap<String, String>());
        check(l.get(0).newIn == 2, "R9: an unread chat before an unread text counts: " + l.get(0).newIn);
        t.unread = false;
        t.newIn = 0;
        l = ChatMerge.threads(ts, by, new HashMap<String, String>(), new HashMap<String, String>());
        check(l.get(0).newIn == 0 && !l.get(0).unread, "and before a text that was read, it was read too");

        // the quiet look never holds the phone
        Map<String, String> q = new HashMap<>();
        q.put("wait", "25");
        q.put("bg", "1");
        check(SmsApi.waitSeconds(q) == 0, "R4: a background look never waits");
    }

    static void merge() {
        List<Sms.Thread> threads = new ArrayList<>();
        threads.add(th("5551234567", "Dana", T0 - 100_000, "+15551234567"));
        threads.add(th("5559990000", "Sam", T0 - 200_000, "5559990000"));
        threads.add(th("5558887777", "Sam", T0 - 300_000, "5558887777"));
        threads.add(th("5551112222,5553334444", "Ann, Bo", T0 - 50_000, "5551112222", "5553334444"));

        ChatLog.Conv c = new ChatLog.Conv();
        c.id = ChatLog.convId("p", "1");
        c.addrKey = "5551234567";
        check(ChatMerge.keyFor(c, threads).equals("5551234567"), "a chat with a number goes to that person's conversation");
        c.addrKey = "";
        c.title = "(555) 123-4567";
        check(ChatMerge.keyFor(c, threads).equals("5551234567"), "a chat titled with a number goes to that number");
        c.title = "dana";
        check(ChatMerge.keyFor(c, threads).equals("5551234567"), "a chat titled with a contact's name (any case) goes to that conversation");
        c.title = "Sam";
        check(ChatMerge.keyFor(c, threads).equals(c.id), "two conversations with that name: no guessing, the chat is its own");
        c.title = "Ann, Bo";
        check(ChatMerge.keyFor(c, threads).equals(c.id), "a group's name never matches a group of texts");
        c.title = "Dana";
        c.group = true;
        check(ChatMerge.keyFor(c, threads).equals(c.id), "a group chat is its own conversation");
        c.group = false;
        c.title = "";
        check(ChatMerge.keyFor(c, threads).equals(c.id), "no name: its own");
        check(ChatMerge.numberTitle("Dana 2").isEmpty() && ChatMerge.numberTitle("12345").isEmpty() && !ChatMerge.numberTitle("+1 555 123 4567").isEmpty(),
                "what counts as a number title");

        ChatLog.Entry e = new ChatLog.Entry();
        e.time = T0 - 60_000;
        check(ChatMerge.decide(e, T0, true) == ChatLog.KIND_SMS, "a copy in the database: SMS");
        check(ChatMerge.decide(e, T0, false) == ChatLog.KIND_UNKNOWN, "young and no copy yet: undecided");
        check(ChatMerge.decide(e, T0 + ChatMerge.DECIDE_MS, false) == ChatLog.KIND_CHAT, "old enough and no copy: a chat");

        List<Sms.Msg> sms = new ArrayList<>();
        sms.add(msg("s1", "5551234567", "see you at 5", T0 - 100_000, false));
        Sms.Msg pic = msg("m2", "5551234567", "", T0 - 50_000, false);
        Sms.Part part = new Sms.Part();
        part.type = "image/jpeg";
        pic.parts.add(part);
        sms.add(pic);
        List<Sms.Msg> chats = new ArrayList<>();
        chats.add(msg("c1", "5551234567", "see  you at 5 ", T0 - 100_000 + 4000, false));
        chats.add(msg("c2", "5551234567", "Photo", T0 - 50_000 + 1000, false));
        chats.add(msg("c3", "5551234567", "a chat", T0 - 10_000, false));
        chats.add(msg("c4", "5551234567", "see you at 5", T0 - 100_000 + ChatMerge.SAME_MS + 1, false));
        chats.add(msg("c5", "5551234567", "see you at 5", T0 - 100_000, true));
        List<Sms.Msg> merged = ChatMerge.messages(sms, chats);
        List<String> ids = new ArrayList<>();
        for (Sms.Msg m : merged) {
            ids.add(m.id);
        }
        check(ids.equals(Arrays.asList("c5", "s1", "m2", "c3", "c4")), "the database's copies win, the rest is merged in time order: " + ids);

        // the list
        Map<String, List<Sms.Msg>> byKey = new HashMap<>();
        Sms.Msg u1 = msg("c3", "5551234567", "a chat", T0 - 10_000, false);
        u1.unread = true;
        Sms.Msg u2 = msg("c6", "5551234567", "old unread", T0 - 100_000 - ChatMerge.SAME_MS - 5, false);
        u2.unread = true;
        byKey.put("5551234567", new ArrayList<>(Arrays.asList(u1, u2)));
        String g = ChatLog.convId("p", "g");
        Sms.Msg gm = msg("c9", g, "group news", T0 - 5_000, false);
        gm.unread = true;
        gm.address = "Ann";
        byKey.put(g, new ArrayList<>(Collections.singletonList(gm)));
        byKey.put("5550000001", new ArrayList<>(Collections.singletonList(msg("c10", "5550000001", "from a stranger", T0 - 400_000, false))));
        Map<String, String> titles = new HashMap<>();
        titles.put(g, "Weekend");
        titles.put("5550000001", "Pat");
        Map<String, String> numbers = new HashMap<>();
        numbers.put("5550000001", "+15550000001");
        List<Sms.Thread> list = ChatMerge.threads(threads, byKey, titles, numbers);
        check(list.get(0).key.equals(g), "the newest first: the group chat");
        check(list.get(0).name.equals("Weekend") && list.get(0).addresses.equals(Collections.singletonList(g)) && list.get(0).unread
                && list.get(0).newIn == 1, "a group chat: its name, its id as the address, unread, one new");
        Sms.Thread dana = null;
        Sms.Thread pat = null;
        for (Sms.Thread t : list) {
            if (t.key.equals("5551234567")) {
                dana = t;
            }
            if (t.key.equals("5550000001")) {
                pat = t;
            }
        }
        check(dana != null && dana.time == T0 - 10_000 && dana.snippet.equals("a chat"), "a newer chat takes over the line and the time");
        check(dana != null && dana.unread && dana.newIn == 1 && dana.lastIn == T0 - 10_000,
                "unread chats count, but one older than the newest text is not new: " + (dana == null ? "" : dana.newIn));
        check(pat != null && pat.name.equals("Pat") && pat.addresses.equals(Collections.singletonList("+15550000001")) && !pat.unread,
                "someone only a chat knows: the chat's name, its number to send to");
        check(threads.get(0).time == T0 - 100_000 && threads.get(0).snippet.isEmpty(), "the caller's threads are left as they were");
        check(list.size() == 6, "the database's four plus two: " + list.size());

        Map<String, List<ChatLog.Conv>> bk = new HashMap<>();
        ChatLog.Conv cv = new ChatLog.Conv();
        cv.id = g;
        cv.title = "Weekend";
        bk.put(g, Collections.singletonList(cv));
        ChatLog.Conv cn = new ChatLog.Conv();
        cn.id = ChatLog.convId("p", "n");
        cn.title = "(555) 000-0001";
        bk.put("5550000001", Collections.singletonList(cn));
        Map<String, String> ti = new HashMap<>();
        Map<String, String> nu = new HashMap<>();
        ChatMerge.namesAndNumbers(bk, ti, nu);
        check(ti.get(g).equals("Weekend") && !nu.containsKey(g), "a group: a name, no number");
        check("5550000001".equals(PhoneNumbers.key(nu.get("5550000001"))), "a number title is the number to send to");

        ChatLog.Entry photo = new ChatLog.Entry();
        photo.media = true;
        check(ChatMerge.body(photo).equals("Photo"), "a picture without words says Photo");
        ChatLog.Conv grp = new ChatLog.Conv();
        grp.group = true;
        photo.sender = "Ann";
        check(ChatMerge.msg(photo, g, grp).address.equals("Ann"), "in a group a bubble says who wrote it");
        check(ChatMerge.senders(Collections.singletonList(ChatMerge.msg(photo, g, grp))).get("ann").equals("Ann"), "and the who-is-who map has them");
    }

    static void idle() {
        TextsIdle i = new TextsIdle();
        check(!i.awake() && i.look(0) == 0, "asleep at first: nothing to look at");
        check(i.begin(1000), "the first request wakes Texts");
        check(!i.begin(1100), "a second one does not wake it again");
        i.end(1200);
        check(i.look(1300) == TextsIdle.IDLE_MS, "a request still running: look again in IDLE_MS");
        i.end(26_000);
        check(i.look(30_000) == TextsIdle.IDLE_MS - 4000, "idle for 4 s: look again when IDLE_MS has passed since the end");
        check(i.awake(), "still awake");
        check(i.look(26_000 + TextsIdle.IDLE_MS) == -1, "idle for IDLE_MS: sleep now");
        check(!i.awake(), "asleep");
        check(i.look(26_000 + TextsIdle.IDLE_MS + 1) == 0, "asleep: nothing more to do");
        check(i.begin(500_000), "the next request wakes it again");
        i.end(500_100);
        i.end(500_200);
        check(i.look(500_300) > 0, "one end too many does not make the count negative");
        // a long wait is never idle: the waiting request is still running
        TextsIdle w = new TextsIdle();
        w.begin(0);
        check(w.look(10 * TextsIdle.IDLE_MS) == TextsIdle.IDLE_MS, "a request that runs long keeps Texts awake");
    }

    /** A Chats over a real ChatLog, with buttons that can be pressed or fail. */
    static final class FakeChats implements SmsApi.Chats {
        final Clock clock;
        final ChatLog log;
        int uses;
        boolean replyWorks = true;
        boolean hasReadButton = true;
        final List<String> replies = new ArrayList<>();
        final List<String> pressedRead = new ArrayList<>();
        final Map<Long, Boolean> inDb = new HashMap<>();

        FakeChats(Clock clock) {
            this.clock = clock;
            log = new ChatLog(null, clock);
        }

        @Override
        public void use() {
            uses++;
        }

        @Override
        public int state() {
            return Sms.CHATS_ON;
        }

        @Override
        public String note() {
            return "";
        }

        @Override
        public String stamp() {
            return Long.toString(log.version());
        }

        @Override
        public List<ChatLog.Entry> entries() {
            List<ChatLog.Entry> all = log.all();
            Map<Long, Integer> kinds = new HashMap<>();
            for (ChatLog.Entry e : all) {
                if (e.kind == ChatLog.KIND_UNKNOWN) {
                    Boolean b = inDb.get(e.n);
                    int k = ChatMerge.decide(e, clock.now, b != null && b);
                    kinds.put(e.n, k);
                    e.kind = k;
                }
            }
            log.classify(kinds, clock.now);
            return all;
        }

        @Override
        public List<ChatLog.Conv> convs() {
            return log.convs();
        }

        @Override
        public Sms.SendResult reply(String conv, String text) {
            Sms.SendResult r = new Sms.SendResult();
            if (!replyWorks) {
                r.error = "no reply button";
                return r;
            }
            replies.add(conv + ":" + text);
            r.ok = true;
            r.id = log.addMine(conv, text, clock.now).id();
            return r;
        }

        @Override
        public boolean markRead(String conv) {
            log.markRead(conv);
            if (hasReadButton) {
                pressedRead.add(conv);
            }
            return hasReadButton;
        }

        @Override
        public List<String> remove(List<String> ids, List<String> convs) {
            return log.remove(ids, convs);
        }
    }

    static FsApi.Reply call(SmsApi api, String route, String query, String body) {
        Map<String, String> q = new HashMap<>();
        if (query != null && !query.isEmpty()) {
            for (String kv : query.split("&")) {
                int eq = kv.indexOf('=');
                q.put(kv.substring(0, eq), kv.substring(eq + 1));
            }
        }
        byte[] b = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        return api.handle(route, q, body == null ? null : new ByteArrayInputStream(b), b.length);
    }

    static Map<String, Object> json(FsApi.Reply r) throws Exception {
        return Json.parseObject(new String(r.body, StandardCharsets.UTF_8));
    }

    static void api() throws Exception {
        SmsProtocolTest.Fake fake = new SmsProtocolTest.Fake();
        SmsProtocolTest.Clock pclock = new SmsProtocolTest.Clock();
        Clock clock = new Clock();
        pclock.now = clock.now;
        FakeChats chats = new FakeChats(clock);
        File dir = Files.createTempDirectory("chatapi").toFile();
        SmsOutbox outbox = new SmsOutbox(new File(dir, "outbox"), pclock);
        SmsApi api = new SmsApi(fake, chats, outbox, new SmsStaging(new File(dir, "staging"), pclock), pclock);

        Sms.Msg s1 = msg("s1", "5551234567", "old text", T0 - 3_600_000, false);
        s1.address = "+15551234567";
        fake.db.add(s1);
        fake.names.put("5551234567", "Dana");

        Map<String, Object> st = json(call(api, "/sms/state", "", null));
        check(Json.num(st, "v", 0) == 4 && Json.num(st, "ch", -1) == Sms.CHATS_ON, "the state says protocol 4 and chats on");
        check(chats.uses == 1, "the state request asks for the chats' reader");
        fake.on = false;
        call(api, "/sms/state", "", null);
        check(chats.uses == 1, "texts switched off on the phone: the reader is not asked for");
        fake.on = true;
        String stamp0 = Json.str(json(call(api, "/sms/stamp", "", null)), "stamp", "");

        String dana = ChatLog.convId("com.google.android.apps.messaging", "s:dana");
        String group = ChatLog.convId("com.google.android.apps.messaging", "s:grp");
        chats.log.take(note(dana, "Dana", "", "", line("Dana", "chat from dana", T0 - 600_000, false)));
        ChatLog.Note gn = note(group, "Weekend", "", "", line("Ann", "pizza?", T0 - 500_000, false), line("Bo", "yes", T0 - 400_000, false));
        gn.group = true;
        chats.log.take(gn);
        String stamp1 = Json.str(json(call(api, "/sms/stamp", "", null)), "stamp", "");
        check(!stamp1.equals(stamp0), "a new chat changes the stamp");

        List<Map<String, Object>> threads = Json.objects(json(call(api, "/sms/threads", "limit=50", null)), "threads");
        check(threads.size() == 2, "two conversations: Dana (text + chat) and the group: " + threads.size());
        Map<String, Object> g = threads.get(0);
        check(Json.str(g, "key", "").equals(group) && Json.str(g, "name", "").equals("Weekend") && Json.bool(g, "unread", false),
                "the group chat is first, named, unread");
        Map<String, Object> d = threads.get(1);
        check(Json.str(d, "key", "").equals("5551234567") && Json.str(d, "name", "").equals("Dana")
                && Json.str(d, "snip", "").equals("chat from dana") && Json.bool(d, "unread", false), "Dana's conversation has the chat: " + d);

        Map<String, Object> conv = json(call(api, "/sms/thread", "key=5551234567&limit=50", null));
        List<Map<String, Object>> msgs = Json.objects(conv, "msgs");
        check(msgs.size() == 2 && Json.str(msgs.get(0), "id", "").equals("s1") && Json.str(msgs.get(1), "id", "").startsWith("c"),
                "Dana's conversation: the text, then the chat");
        Map<String, Object> gc = json(call(api, "/sms/thread", "key=" + group + "&limit=50", null));
        List<Map<String, Object>> gmsgs = Json.objects(gc, "msgs");
        check(gmsgs.size() == 2 && Json.str(gc, "name", "").equals("Weekend") && SmsJson.strings(gc, "addr").equals(Collections.singletonList(group)),
                "the group chat's own conversation");
        check(Json.str(gmsgs.get(0), "addr", "").equals("Ann"), "a group bubble says who wrote it");
        Map<String, Object> who = (Map<String, Object>) gc.get("who");
        check(who != null && "Ann".equals(who.get("ann")), "and the who-is-who map has the senders");
        Map<String, Object> page = json(call(api, "/sms/thread", "key=" + group + "&limit=1", null));
        check(Json.objects(page, "msgs").size() == 1 && Json.bool(page, "more", false), "a chat conversation pages too");
        Map<String, Object> older = json(call(api, "/sms/thread", "key=" + group + "&limit=5&before=" + (T0 - 400_000), null));
        check(Json.objects(older, "msgs").size() == 1 && Json.str(Json.objects(older, "msgs").get(0), "body", "").equals("pizza?"),
                "an older page of a chat conversation");

        // answering the group chat: through its reply button
        clock.now = T0;
        Map<String, Object> sent = json(call(api, "/sms/send", "", "{\"to\":[\"" + group + "\"],\"text\":\"count me in\",\"cid\":\"k1\"}"));
        check(Json.bool(sent, "ok", false) && Json.str(sent, "id", "").startsWith("c") && chats.replies.equals(Collections.singletonList(group + ":count me in")),
                "a message to a chat goes through its reply button: " + sent);
        check(fake.sent.isEmpty(), "and never as a text");
        Map<String, Object> again = json(call(api, "/sms/send", "", "{\"to\":[\"" + group + "\"],\"text\":\"count me in\",\"cid\":\"k1\"}"));
        check(Json.str(again, "id", "").equals(Json.str(sent, "id", "")) && chats.replies.size() == 1, "the same send twice goes once");
        Map<String, Object> withFile = json(call(api, "/sms/send", "", "{\"to\":[\"" + group + "\"],\"text\":\"x\",\"att\":[\"a1\"]}"));
        check(!Json.bool(withFile, "ok", true), "a file cannot go into a chat from here (says why)");
        chats.replyWorks = false;
        Map<String, Object> noButton = json(call(api, "/sms/send", "", "{\"to\":[\"" + group + "\"],\"text\":\"hello\"}"));
        check(!Json.bool(noButton, "ok", true) && !Json.str(noButton, "error", "").isEmpty() && fake.sent.isEmpty(),
                "no reply button: the send fails with a sentence, nothing goes as a text");
        chats.replyWorks = true;

        // Dana: her newest message is a chat, so the answer is a chat; when it fails, a text
        Map<String, Object> toDana = json(call(api, "/sms/send", "", "{\"to\":[\"+1 555 123 4567\"],\"text\":\"chat back\"}"));
        check(Json.bool(toDana, "chat", false) && chats.replies.get(chats.replies.size() - 1).equals(dana + ":chat back") && fake.sent.isEmpty(),
                "a conversation whose newest message is a chat is answered as a chat");
        chats.replyWorks = false;
        Map<String, Object> toDana2 = json(call(api, "/sms/send", "", "{\"to\":[\"+1 555 123 4567\"],\"text\":\"as text\"}"));
        check(Json.bool(toDana2, "ok", false) && !Json.bool(toDana2, "chat", false) && fake.sent.size() == 1, "a failed chat answer goes as a text");
        chats.replyWorks = true;
        clock.now = T0 + 60_000;
        pclock.now = clock.now;
        Sms.Msg s2 = msg("s2", "5551234567", "newest text", T0 + 50_000, false);
        s2.address = "+15551234567";
        fake.db.add(s2);
        int repliesBefore = chats.replies.size();
        Map<String, Object> toDana3 = json(call(api, "/sms/send", "", "{\"to\":[\"5551234567\"],\"text\":\"plain\"}"));
        check(!Json.bool(toDana3, "chat", false) && chats.replies.size() == repliesBefore && fake.sent.size() == 2,
                "the newest message is a text: the answer is a text");
        Map<String, Object> group2 = json(call(api, "/sms/send", "", "{\"to\":[\"5551234567\",\"5559990000\"],\"text\":\"to two\"}"));
        check(Json.bool(group2, "ok", false) && fake.sent.size() == 3 && chats.replies.size() == repliesBefore, "a message to several numbers is a text, as before");

        // the notification of a text is not shown twice
        clock.now = T0 + 70_000;
        chats.log.take(note(dana, "Dana", "", "", line("Dana", "newest text", T0 + 50_500, false)));
        long nn = 0;
        for (ChatLog.Entry e : chats.log.all()) {
            if (e.text.equals("newest text")) {
                nn = e.n;
            }
        }
        chats.inDb.put(nn, true);
        List<Map<String, Object>> dm = Json.objects(json(call(api, "/sms/thread", "key=5551234567&limit=50", null)), "msgs");
        int count = 0;
        for (Map<String, Object> m : dm) {
            count += Json.str(m, "body", "").equals("newest text") ? 1 : 0;
        }
        check(count == 1, "a text that the messaging app also notified is shown once");

        // mark read: the notification's button
        Map<String, Object> rd = json(call(api, "/sms/read", "", "{\"keys\":[\"5551234567\",\"" + group + "\",\"5550001111\"]}"));
        check(SmsJson.strings(rd, "doneKeys").containsAll(Arrays.asList("5551234567", group)), "conversations with a notification are marked read: " + rd);
        check(chats.pressedRead.contains(dana) && chats.pressedRead.contains(group), "by pressing their Mark as read");
        check(SmsJson.strings(rd, "failedKeys").contains("5550001111"), "one without a chat goes to the database as before (the fake refuses)");

        // search finds chats
        List<Map<String, Object>> hits = Json.objects(json(call(api, "/sms/search", "q=pizza", null)), "hits");
        check(hits.size() == 1 && Json.str(hits.get(0), "name", "").equals("Weekend"), "a search finds a chat, with its conversation's name");

        // delete
        String pizzaId = Json.str(gmsgs.get(0), "id", "");
        Map<String, Object> del = json(call(api, "/sms/delete", "", "{\"ids\":[\"" + pizzaId + "\"],\"keys\":[]}"));
        check(SmsJson.strings(del, "doneIds").contains(pizzaId), "a chat message is removed from the phone's copy");
        Map<String, Object> delc = json(call(api, "/sms/delete", "", "{\"ids\":[],\"keys\":[\"" + group + "\"]}"));
        check(SmsJson.strings(delc, "doneKeys").contains(group) && chats.log.conv(group) == null, "a chat conversation is removed");
        List<Map<String, Object>> after = Json.objects(json(call(api, "/sms/threads", "limit=50", null)), "threads");
        boolean groupLeft = false;
        for (Map<String, Object> t : after) {
            groupLeft |= Json.str(t, "key", "").equals(group);
        }
        check(!groupLeft, "and is gone from the list");

        // R4: background looks do not ask for the chats' reader
        int uses = chats.uses;
        call(api, "/sms/state", "bg=1", null);
        call(api, "/sms/stamp", "bg=1", null);
        call(api, "/sms/threads", "limit=100&bg=1", null);
        check(chats.uses == uses, "R4: the tablet's background looks do not wake the chats' reader");
        call(api, "/sms/stamp", "", null);
        check(chats.uses == uses + 1, "a look of the Texts tab does");

        // R2: a chat placed by a name that is beyond the 100 newest conversations
        for (int i = 0; i < 101; i++) {
            Sms.Msg x = msg("s" + (100 + i), "55500" + (10000 + i), "filler " + i, T0 + 100_000 + i, false);
            x.address = "55500" + (10000 + i);
            fake.db.add(x);
        }
        Sms.Msg mom = msg("s999", "5557770000", "mom's old text", T0 - 9_000_000, false);
        mom.address = "5557770000";
        fake.db.add(mom);
        fake.names.put("5557770000", "Mom");
        String momChat = ChatLog.convId("com.google.android.apps.messaging", "s:mom");
        clock.now = T0 + 400_000;
        chats.log.take(note(momChat, "Mom", "", "", line("Mom", "call me", T0 + 300_000, false)));
        List<Map<String, Object>> top = Json.objects(json(call(api, "/sms/threads", "limit=100", null)), "threads");
        Map<String, Object> momRow = null;
        for (Map<String, Object> row : top) {
            if (Json.str(row, "name", "").equals("Mom")) {
                momRow = row;
            }
        }
        check(momRow != null && Json.str(momRow, "key", "").equals("5557770000"), "R2: the list files Mom's chat under her number: " + momRow);
        List<Map<String, Object>> momMsgs = Json.objects(json(call(api, "/sms/thread", "key=5557770000&limit=50", null)), "msgs");
        check(momMsgs.size() == 2, "R2: and opening it shows her text and the chat: " + momMsgs.size());

        // an old phone (no chats)
        SmsApi plain = new SmsApi(fake, new SmsOutbox(new File(dir, "outbox2"), pclock), new SmsStaging(new File(dir, "staging2"), pclock), pclock);
        Map<String, Object> pst = json(call(plain, "/sms/state", "", null));
        check(Json.num(pst, "ch", -1) == Sms.CHATS_UNKNOWN, "a phone without chats says so");
        check(Json.str(json(call(plain, "/sms/stamp", "", null)), "stamp", "").indexOf("|c") < 0, "and its stamp is as before");
        Sms.State parsed = SmsJson.stateFrom(Json.parseObject("{\"v\":3,\"on\":true}"));
        check(parsed.chats == Sms.CHATS_UNKNOWN && parsed.chatNote.isEmpty(), "an older phone's state reads as chats unknown");
    }
}
