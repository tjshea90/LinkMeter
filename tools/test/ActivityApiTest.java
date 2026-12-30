package com.tj.linkmeter;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import javax.crypto.SecretKey;

/**
 * The Activity Log sync routes offline, over a real socket: the real server code (ActivityApi) and the real client code
 * (RemoteActivity, PeerLink, Client) against a fake device. What matters most: a device with no key resident answers
 * locked:true rather than an error or an empty-looking history; since filters correctly and in order; MAX_ROWS caps one
 * answer without losing anything (the next poll picks up exactly where the last one left off); the long poll wakes on a
 * new row instead of only on its own timeout; an unknown route and a stranger are told apart from an ordinary answer.
 * Run by tools/test.sh.
 */
public final class ActivityApiTest {
    static int checks;
    static int failed;
    static final String TOKEN = "0123456789abcdef0123456789abcdef";

    static void check(boolean ok, String msg) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("  FAIL: " + msg);
        }
    }

    /** A device that holds (or does not hold) a key for its own log, same shape ActivityVpn/ActivityService give. */
    static final class Fake implements ActivityApi.Backend {
        volatile boolean wanted;
        volatile ActivityLog log;
        volatile Runnable listener;

        @Override
        public boolean wanted() {
            return wanted;
        }

        @Override
        public ActivityLog log() {
            return log;
        }

        @Override
        public void setChangeListener(Runnable r) {
            listener = r;
        }

        void bump() {
            Runnable r = listener;
            if (r != null) {
                r.run();
            }
        }
    }

    static final class Server implements Closeable {
        final ServerSocket ss;
        final Fake fake = new Fake();
        final ActivityApi api;

        Server() throws IOException {
            api = new ActivityApi(fake);
            ss = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            Thread t = new Thread(() -> {
                while (!ss.isClosed()) {
                    try {
                        final Socket s = ss.accept();
                        Thread h = new Thread(() -> handle(s));
                        h.setDaemon(true);
                        h.start();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            Client.portOverride = ss.getLocalPort();
        }

        void handle(Socket s) {
            try {
                Http.Req r = Http.read(s);
                OutputStream out = s.getOutputStream();
                if (!TOKEN.equals(r.token)) {
                    Http.err(out, 401, "not paired");
                } else {
                    FsHttp.write(api.handle(r.path, r.query), out);
                }
                out.flush();
            } catch (IOException e) {
                // the client went away
            } finally {
                try {
                    s.close();
                } catch (IOException ignored) {
                    // closed
                }
            }
        }

        RemoteActivity activity() {
            return new RemoteActivity(new PeerLink("127.0.0.1", TOKEN));
        }

        @Override
        public void close() throws IOException {
            ss.close();
        }
    }

    private static void retryPause(boolean locked, boolean rows, long tookMs, long want) {
        RemoteActivity.Answer a = new RemoteActivity.Answer();
        a.locked = locked;
        if (rows) {
            a.rows.add(null);
        }
        long got = RemoteActivity.retryPauseMs(a, tookMs);
        check(got == want, "retry pause, locked=" + locked + " rows=" + rows + " took=" + tookMs + " ms: " + got + ", want " + want);
    }

    public static void main(String[] args) throws Exception {
        // the viewer's wait before asking again (an off or locked log answers at once: asking again with no pause was a tight loop)
        retryPause(true, false, 30, 5000);
        retryPause(true, false, 20000, 5000);
        retryPause(false, true, 30, 0);
        retryPause(false, false, 20000, 0);
        retryPause(false, false, 40, 5000);
        try (Server s = new Server()) {
            RemoteActivity ra = s.activity();
            Fake f = s.fake;

            // ---- a device with no key resident: locked, never an empty-looking history
            f.wanted = false;
            f.log = null;
            RemoteActivity.Answer a = ra.rows(0, 0);
            check(a.locked && !a.wanted && a.rows.isEmpty(), "off: locked, not wanted, no rows");
            f.wanted = true; // the switch is on but the process restarted and nobody typed the password again
            a = ra.rows(0, 0);
            check(a.locked && a.wanted, "wanted but no key yet (needsKeyAgain): still locked, but says wanted");

            // ---- a real log with real rows
            SecretKey key = ActivityCrypto.randomLogKey();
            ActivityLog log = new ActivityLog(new ActivityRecordFile(new java.io.File(Files.createTempDirectory("activity-api").toFile(), "log.bin")),
                    new AesGcmSealer(key));
            log.append(new ActivityEntry(1000, 443, "com.android.chrome", "one.example"));
            log.append(new ActivityEntry(2000, 80, "org.mozilla.firefox", "two.example"));
            log.append(new ActivityEntry(3000, 443, "unknown", "three.example"));
            f.log = log;

            a = ra.rows(0, 0);
            check(!a.locked && a.wanted && a.rows.size() == 3, "unlocked: not locked, three rows");
            check(a.rows.get(0).host.equals("one.example") && a.rows.get(1).host.equals("two.example")
                    && a.rows.get(2).host.equals("three.example"), "oldest first, correctly decoded: " + a.rows);

            a = ra.rows(2000, 0);
            check(a.rows.size() == 1 && a.rows.get(0).host.equals("three.example"), "since=2000: only the newer row");

            a = ra.rows(3000, 0);
            check(!a.locked && a.rows.isEmpty(), "since=3000 (the newest already seen): no rows, not locked");

            // ---- round 76 (F9): the title and the address of a page go along, and a row without them is as before
            log.append(new ActivityEntry(3500, 443, "com.android.chrome", "page.example", "A page, \"quoted\"", "https://page.example/a?b=c"));
            a = ra.rows(3000, 0);
            check(a.rows.size() == 1 && a.rows.get(0).title.equals("A page, \"quoted\"") && a.rows.get(0).path.equals("https://page.example/a?b=c"),
                    "title and address arrive");
            check(ActivityJson.entry(new ActivityEntry(1, 443, "a", "h")).size() == 4, "a row without them carries nothing more");

            // ---- MAX_ROWS caps one answer, but nothing is lost: the next poll (since = the last whenMs returned) picks
            // up exactly where the first left off
            for (int i = 0; i < ActivityApi.MAX_ROWS + 50; i++) {
                log.append(new ActivityEntry(10_000 + i, 443, "app", "many" + i + ".example"));
            }
            a = ra.rows(3500, 0);
            check(a.rows.size() == ActivityApi.MAX_ROWS, "capped at MAX_ROWS: got " + a.rows.size());
            check(a.rows.get(0).host.equals("many0.example"), "the cap keeps the OLDEST of what is new, not the newest");
            long lastSeen = a.rows.get(a.rows.size() - 1).whenMs;
            RemoteActivity.Answer a2 = ra.rows(lastSeen, 0);
            check(a2.rows.size() == 50, "the next poll (since = the last whenMs seen) gets exactly the rest: " + a2.rows.size());

            // ---- the long poll waits for a new row instead of its own timeout
            long sinceNow = a2.rows.get(a2.rows.size() - 1).whenMs;
            final RemoteActivity.Answer[] got = new RemoteActivity.Answer[1];
            Thread waiter = new Thread(() -> {
                try {
                    got[0] = ra.rows(sinceNow, 10);
                } catch (IOException e) {
                    got[0] = null;
                }
            });
            long t0 = System.nanoTime();
            waiter.start();
            Thread.sleep(400);
            check(got[0] == null && waiter.isAlive(), "the request is still held before any news");
            log.append(new ActivityEntry(sinceNow + 1, 443, "app", "woke.example"));
            f.bump();
            waiter.join(5000);
            long took = (System.nanoTime() - t0) / 1_000_000;
            check(got[0] != null && got[0].rows.size() == 1 && got[0].rows.get(0).host.equals("woke.example"),
                    "the new row ended the wait: " + (got[0] == null ? "null" : got[0].rows));
            check(took < 3000, "well within the 10 s wait (" + took + " ms)");

            // ---- no news at all: held for the full wait, then answers empty
            t0 = System.nanoTime();
            RemoteActivity.Answer none = ra.rows(sinceNow + 1, 1);
            long waited = (System.nanoTime() - t0) / 1_000_000;
            check(none.rows.isEmpty() && waited >= 800, "no news: held for close to the wait (" + waited + " ms) then empty");

            // ---- an unknown route, and a stranger
            PeerLink raw = new PeerLink("127.0.0.1", TOKEN);
            Client.Resp bogus = raw.call("GET", "/activity/bogus", 5000);
            check(bogus.code == 404, "an unknown /activity/ route: 404, got " + bogus.code);
            RemoteActivity stranger = new RemoteActivity(new PeerLink("127.0.0.1", "ffffffffffffffffffffffffffffffff"));
            try {
                stranger.rows(0, 0);
                check(false, "a stranger's token should be refused");
            } catch (IOException expected) {
                check(true, "a stranger's token is refused: " + expected.getMessage());
            }
        }

        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
