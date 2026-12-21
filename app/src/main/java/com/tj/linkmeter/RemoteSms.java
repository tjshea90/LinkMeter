package com.tj.linkmeter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The phone's texts as the tablet sees them: every method is one request to the /sms/* routes that {@link SmsApi} answers. Pure
 * Java (the requests go through a {@link RemoteStore.Link}), so it is tested against the real server code over a real socket.
 */
final class RemoteSms {
    /** The switch "Let the tablet use my texts" is off in the phone's app. */
    static final class Off extends IOException {
        Off() {
            super("Texts are switched off on the phone. In the phone's LinkMeter app, switch on \"Let the tablet use my texts\".");
        }
    }

    /** The phone's app is too old to know about texts. */
    static final class TooOld extends IOException {
        TooOld() {
            super("The phone's LinkMeter app is too old for texts. On this tablet: Phone tab > Update the phone.");
        }
    }

    /**
     * How long the tablet waits for the phone's answer to a list or a conversation. A phone that is busy or just woke up can need a
     * long time for its first answer; 30 seconds was too short and showed "read timed out" for something that worked.
     */
    static final int READ_MS = 45_000;

    private final RemoteStore.Link link;

    RemoteSms(RemoteStore.Link link) {
        this.link = link;
    }

    /**
     * A request that only reads. When the phone does not answer in time it is asked once more: the first try has usually warmed what
     * the phone needed (its list of contacts, its scan of the messages), so the second answer is quick.
     */
    private Client.Resp read(String target, int readMs) throws IOException {
        try {
            return link.call("GET", target, readMs);
        } catch (java.net.SocketTimeoutException e) {
            return link.call("GET", target, readMs);
        }
    }

    private static String enc(String s) {
        return Http.enc(s);
    }

    private static IOException problem(int code, String body) {
        if (code == 404 && body.contains("unknown request")) {
            return new TooOld();
        }
        if (code == 401) {
            return new IOException("the phone does not know this tablet (not paired)");
        }
        String err;
        try {
            err = Json.str(Json.parseObject(body), "err", "");
        } catch (IOException e) {
            err = "";
        }
        if (code == 403 && err.equals("off")) {
            return new Off();
        }
        return new IOException(err.isEmpty() ? "the phone answered with error " + code : err);
    }

    private static Map<String, Object> obj(Client.Resp r) throws IOException {
        if (r.code != 200) {
            throw problem(r.code, r.body);
        }
        try {
            return Json.parseObject(r.body);
        } catch (IOException e) {
            throw new IOException("the phone sent something unreadable");
        }
    }

    /** The switch and the permissions. A phone app too old for texts gives supported = false instead of an error. */
    Sms.State state() throws IOException {
        return state(false);
    }

    /** quiet: asked as a background look (round 56 review R4: it does not wake the phone's chats reader). */
    Sms.State state(boolean quiet) throws IOException {
        Client.Resp r = read(quiet ? "/sms/state?bg=1" : "/sms/state", 20_000);
        if (r.code == 404 && r.body.contains("unknown request")) {
            Sms.State s = new Sms.State();
            s.supported = false;
            return s;
        }
        return SmsJson.stateFrom(obj(r));
    }

    /** Asks the phone to give itself the permissions (it uses Shizuku); it answers with the state afterwards. */
    Sms.State grant() throws IOException {
        return SmsJson.stateFrom(obj(link.call("POST", "/sms/grant", 60000)));
    }

    /** Changes when anything changes: ask again for the lists only then. */
    String stamp() throws IOException {
        return Json.str(obj(link.call("GET", "/sms/stamp", 10000)), "stamp", "");
    }

    /**
     * Protocol 2: holds on at the phone for up to {@code waitSec} seconds until the stamp is no longer {@code since}, and answers at
     * once when it already is not. The answer is the stamp (the same one when nothing happened in all that time).
     */
    String stamp(String since, int waitSec) throws IOException {
        if (since == null || since.isEmpty() || waitSec <= 0) {
            return stamp();
        }
        return Json.str(obj(link.call("GET", "/sms/stamp?since=" + enc(since) + "&wait=" + waitSec, (waitSec + Math.max(12, waitSec / 2)) * 1000)), "stamp", ""); // round 59 review R3: the margin grows with the wait (a phone that dozes stretches a long wait by about as much)
    }

    List<Sms.Thread> threads(int limit) throws IOException {
        return threads(limit, false);
    }

    /**
     * quiet: round 56 review R4, the look for the number on the Texts button while another tab is in front ("bg=1"): a phone of protocol 4
     * answers it without waking anything of Texts (no observers, no notification reader). An older phone ignores the word.
     */
    List<Sms.Thread> threads(int limit, boolean quiet) throws IOException {
        List<Sms.Thread> out = new ArrayList<>();
        for (Map<String, Object> o : Json.objects(obj(read("/sms/threads?limit=" + limit + (quiet ? "&bg=1" : ""), READ_MS)), "threads")) {
            out.add(SmsJson.threadFrom(o));
        }
        return out;
    }

    /** Round 56 review R4: the stamp, at once, asked as a background look (see {@link #threads(int, boolean)}). */
    String quietStamp() throws IOException {
        return Json.str(obj(link.call("GET", "/sms/stamp?bg=1", 10000)), "stamp", "");
    }

    Sms.Convo thread(String key, int limit) throws IOException {
        return thread(key, limit, 0);
    }

    /** The newest {@code limit} messages older than {@code before} (milliseconds; 0 = the newest of all). {@code more} tells if there are older ones. */
    Sms.Convo thread(String key, int limit, long before) throws IOException {
        Map<String, Object> m = obj(read("/sms/thread?key=" + enc(key) + "&limit=" + limit + (before > 0 ? "&before=" + before : ""), READ_MS));
        Sms.Convo c = new Sms.Convo();
        c.more = Json.bool(m, "more", false);
        Object who = m.get("who");
        if (who instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) who).entrySet()) {
                if (e.getKey() instanceof String && e.getValue() instanceof String) {
                    c.people.put((String) e.getKey(), (String) e.getValue());
                }
            }
        }
        c.head.key = Json.str(m, "key", key);
        c.head.name = Json.str(m, "name", "");
        c.head.addresses.addAll(SmsJson.strings(m, "addr"));
        for (Map<String, Object> o : Json.objects(m, "msgs")) {
            c.msgs.add(SmsJson.msgFrom(o));
        }
        return c;
    }

    /** Puts a picture or file on the phone for the next message; returns its id for {@link #send}. */
    String attach(String name, String type, InputStream src, long len, Client.Progress p) throws IOException {
        Client.Resp r = link.put("/sms/attach?name=" + enc(name) + "&type=" + enc(type), src, len, p);
        return Json.str(obj(r), "id", "");
    }

    /** ok = false carries the reason in error (a bad number, a lost file, the phone refusing); a broken request is an IOException. */
    Sms.SendResult send(List<String> to, String subject, String text, List<String> attachmentIds) throws IOException {
        return send(to, subject, text, attachmentIds, java.util.UUID.randomUUID().toString());
    }

    /** "cid" is one number for this send: a phone that sees it twice sends once (an older phone does not look at it). */
    Sms.SendResult send(List<String> to, String subject, String text, List<String> attachmentIds, String cid) throws IOException {
        Map<String, Object> body = Json.obj("to", to, "subject", subject == null ? "" : subject, "text", text == null ? "" : text,
                "att", attachmentIds, "cid", cid);
        byte[] bytes = Json.write(body).getBytes(StandardCharsets.UTF_8);
        Map<String, Object> m = obj(link.put("/sms/send", new ByteArrayInputStream(bytes), bytes.length, null));
        Sms.SendResult r = new Sms.SendResult();
        r.ok = Json.bool(m, "ok", false);
        r.id = Json.str(m, "id", "");
        r.error = Json.str(m, "error", "");
        return r;
    }

    /** The bytes of a picture or file of a message; px > 0 asks for a small JPEG of an image. */
    byte[] part(String id, int px, int maxBytes) throws IOException {
        try (Client.Stream st = link.get("/sms/part?id=" + enc(id) + (px > 0 ? "&s=" + px : ""), 0)) {
            if (st.code != 200) {
                throw problem(st.code, new String(read(st.in, 8192), StandardCharsets.UTF_8));
            }
            if (st.length > maxBytes) {
                throw new IOException("that file is too big to open here");
            }
            return read(st.in, maxBytes);
        }
    }

    /**
     * Like {@link #part} (px 0), but straight into a file: a 16 KB buffer instead of the whole attachment in memory (up to 24 MB here
     * would peak at over twice that on a 128 MB heap). Written to a temporary file in the same folder and renamed, so two opens of the
     * same attachment never write into one file; a failed or too big download leaves nothing behind.
     */
    void partToFile(String id, File out, long max) throws IOException {
        File tmp = File.createTempFile("dl", ".tmp", out.getParentFile());
        boolean done = false;
        try (Client.Stream st = link.get("/sms/part?id=" + enc(id), 0)) {
            if (st.code != 200) {
                throw problem(st.code, new String(read(st.in, 8192), StandardCharsets.UTF_8));
            }
            if (st.length > max) {
                throw new IOException("that file is too big to open here");
            }
            long total = 0;
            byte[] buf = new byte[16 * 1024];
            try (java.io.FileOutputStream os = new java.io.FileOutputStream(tmp)) {
                int n;
                while ((n = st.in.read(buf)) > 0) {
                    total += n;
                    if (total > max) {
                        throw new IOException("that file is too big to open here");
                    }
                    os.write(buf, 0, n);
                }
            }
            if (st.length >= 0 && total != st.length) {
                throw new IOException("the file was cut off, try again");
            }
            if (!tmp.renameTo(out)) {
                throw new IOException("could not save that file");
            }
            done = true;
        } finally {
            if (!done) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    private static byte[] read(InputStream in, int max) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
            if (bo.size() > max) {
                throw new IOException("that file is too big to open here");
            }
        }
        return bo.toByteArray();
    }

    /** Messages whose text contains the query, newest first, each with the name of its conversation. */
    List<Sms.Hit> search(String query, int limit) throws IOException {
        List<Sms.Hit> out = new ArrayList<>();
        for (Map<String, Object> o : Json.objects(obj(read("/sms/search?q=" + enc(query) + "&limit=" + limit, 30_000)), "hits")) {
            out.add(SmsJson.hitFrom(o));
        }
        return out;
    }

    /** Asks the phone to delete messages and conversations; see {@link Sms.DeleteResult} for what it did and did not do. */
    Sms.DeleteResult delete(List<String> ids, List<String> keys) throws IOException {
        byte[] bytes = Json.write(Json.obj("ids", ids, "keys", keys)).getBytes(StandardCharsets.UTF_8);
        return SmsJson.deleteResultFrom(obj(link.put("/sms/delete", new ByteArrayInputStream(bytes), bytes.length, null)));
    }

    /** Asks the phone to mark conversations as read (doneKeys / failedKeys say which). */
    Sms.DeleteResult markRead(List<String> keys) throws IOException {
        byte[] bytes = Json.write(Json.obj("keys", keys)).getBytes(StandardCharsets.UTF_8);
        return SmsJson.deleteResultFrom(obj(link.put("/sms/read", new ByteArrayInputStream(bytes), bytes.length, null)));
    }

    List<Sms.Person> contacts(String query) throws IOException {
        return contacts(query, 20);
    }

    /** Contacts by name or number, up to {@code limit} (a phone of protocol 3 may list up to 1000; an older one at most 20). */
    List<Sms.Person> contacts(String query, int limit) throws IOException {
        List<Sms.Person> out = new ArrayList<>();
        for (Map<String, Object> o : Json.objects(obj(read("/sms/contacts?q=" + enc(query) + "&limit=" + limit, 30_000)), "people")) {
            out.add(SmsJson.personFrom(o));
        }
        return out;
    }

    /**
     * Asks the phone to save a contact (or to give the name to the contact that has the number). A phone that is too old to know
     * this answers with ok = false and says so; it never throws for a refusal.
     */
    Sms.ContactResult saveContact(String name, String number) throws IOException {
        byte[] bytes = Json.write(Json.obj("name", name, "number", number)).getBytes(StandardCharsets.UTF_8);
        Client.Resp r = link.put("/sms/contact", new ByteArrayInputStream(bytes), bytes.length, null);
        if (r.code == 404 && r.body.contains("unknown request")) {
            Sms.ContactResult old = new Sms.ContactResult();
            old.why = "The phone's LinkMeter app is too old to save contacts. Update it (install the newest release on the phone).";
            return old;
        }
        if (r.code == 409) { // the phone says what was wrong with the name or the number
            Sms.ContactResult bad = new Sms.ContactResult();
            try {
                bad.why = Json.str(Json.parseObject(r.body), "err", "The phone could not save it.");
            } catch (IOException e) {
                bad.why = "The phone could not save it.";
            }
            return bad;
        }
        return SmsJson.contactResultFrom(obj(r));
    }
}
