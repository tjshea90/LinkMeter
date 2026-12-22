package com.tj.linkmeter;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Round 65. Fast Wi-Fi's relay must cost no processor time while nothing moves, whatever state its connections are in. The phone's relay
 * (FastRelayCore) with real sockets: this program is the tablet and the internet. Every scene leaves a connection in one of the states a
 * tablet and the internet really leave it in (a server that closed and then reset, a tablet asleep with full buffers, an app that gave up
 * while the phone was still connecting, ...), measures the relay thread's own processor time for a while, and then checks that the
 * connection still ends the way it should (no byte lost, a reset is a reset).
 *
 * On a computer's Java this proves little by itself: its selector takes a socket out of the list when nothing is wanted from it, Android's
 * leaves it in (poll(2) then reports a dead socket at once, for ever). So tools/test.sh runs it with Android's behaviour put into Java
 * (tools/test/androidpoll), and it was run as it is on Android emulators (dex, app_process; docs/FAST_WIFI.md, round 65).
 */
public final class FastQuietTest {
    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final int RELAY = 18777;
    private static final int PUBLIC = 0x08080808;
    /** The relay thread may use this much of a core while nothing moves (a spin uses all of it). */
    private static final double QUIET_PERCENT = 5.0;
    private static int checks;
    private static int fails;
    private static FastRelayCore relay;
    private static long measureMs = 1500;

    private FastQuietTest() {}

    interface Scene {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            measureMs = Long.parseLong(args[0]);
        }
        System.out.println("     selector: " + java.nio.channels.Selector.open().getClass().getName());
        relay = new FastRelayCore(RELAY, () -> Collections.singletonList(FastProto.key(SECRET)), (q, a) -> a.done(null),
                (a, p) -> new InetSocketAddress(InetAddress.getLoopbackAddress(), p), on -> { });
        relay.loopbackOk = true;
        relay.start();
        if (args.length > 1 && args[1].equals("hold")) {
            // for strace or simpleperf from outside: one connection whose server closed and then reset, for 15 seconds
            Link l = new Link();
            l.net.shutdownOutput();
            Thread.sleep(50);
            rst(l.net);
            System.out.println("holding");
            for (int i = 0; i < 5; i++) {
                Thread.sleep(1500);
                quiet("held");
            }
            System.exit(0);
        }
        scene("many connections, all quiet", FastQuietTest::idle);
        scene("the server closed, then reset; the app keeps its side open", FastQuietTest::serverGone);
        scene("the tablet is asleep with full buffers, the server resets", FastQuietTest::tabletAsleep);
        scene("the app closed its side, then reset; the server says nothing", FastQuietTest::appGone);
        scene("the app gives up while the phone is still connecting", FastQuietTest::gaveUp);
        scene("the server stalls an upload, the app resets", FastQuietTest::uploadGone);
        scene("both sides closed, the tablet has not read the rest yet", () -> rest(true));
        scene("both sides closed, the server has not read the rest yet", () -> rest(false));
        scene("speed and cost of a download while two dead connections hang about", FastQuietTest::download);
        yes(relay.failed == 0, "no relay event threw (" + relay.failed + ")");
        relay.stop();
        relay.join(2000);
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    private static void scene(String name, Scene s) throws Exception {
        System.out.println("  -- " + name);
        long t = System.nanoTime();
        try {
            s.run();
        } catch (IOException e) {
            yes(false, name + ": " + e);
        }
        for (int i = 0; i < 100 && relay.pairs > 0; i++) {
            Thread.sleep(20);
        }
        yes(relay.pairs == 0, "nothing left open (" + relay.pairs + ")");
        System.out.println("     (" + (System.nanoTime() - t) / 1_000_000 + " ms)");
    }

    // ------------------------------------------------------------------------------------------- the scenes

    private static void idle() throws Exception {
        List<Link> all = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            all.add(new Link());
        }
        quiet("40 quiet connections");
        for (Link l : all) {
            l.app.close();
            l.net.close();
        }
    }

    /** What a web server or the carrier does to a kept-alive connection: FIN, later a reset. The app has not closed its own side. */
    private static void serverGone() throws Exception {
        Link l = new Link();
        l.net.getOutputStream().write(new byte[1000]);
        l.net.shutdownOutput();
        yes(readAll(l.app.getInputStream()) == 1000, "the app got everything and the end");
        rst(l.net);
        Thread.sleep(200);
        quiet("the server is gone, the app has not noticed");
        yes(endsSoon(l.app), "the app's next words end the connection");
        l.app.close();
    }

    private static void tabletAsleep() throws Exception {
        Link l = new Link();
        long sent = fill(l.net);
        rst(l.net);
        Thread.sleep(200);
        quiet("full buffers for a sleeping tablet, the server is gone (" + sent / 1024 + " KB sent)");
        long got = readAll(l.app.getInputStream());
        yes(got >= FastRelayCore.BUF / 2, "the tablet still gets what the phone held (" + got / 1024 + " KB), then the end");
        l.app.close();
    }

    private static void appGone() throws Exception {
        Link l = new Link();
        l.app.getOutputStream().write(new byte[500]);
        l.app.shutdownOutput();
        yes(readAll(l.net.getInputStream()) == 500, "the server got everything and the end");
        rst(l.app);
        Thread.sleep(200);
        quiet("the app is gone, the server is still thinking");
        yes(endsSoon(l.net), "the server's next words end the connection");
        l.net.close();
    }

    private static void gaveUp() throws Exception {
        // a server whose queue is full: the kernel drops the phone's connect, as an address that answers nothing does
        ServerSocket full = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        List<Socket> queue = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Socket q = new Socket();
            queue.add(q);
            try {
                q.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), full.getLocalPort()), 150);
            } catch (IOException e) {
                break; // full now
            }
        }
        Socket app = hello(full.getLocalPort());
        Thread.sleep(200);
        yes(relay.pairs == 1, "the phone is still connecting");
        rst(app);
        Thread.sleep(200);
        quiet("the app gave up, the phone is still connecting");
        for (Socket q : queue) {
            q.close();
        }
        full.close(); // the phone's connect is refused at its next try: the pair goes
        for (int i = 0; i < 160 && relay.pairs > 0; i++) {
            Thread.sleep(100);
        }
    }

    private static void uploadGone() throws Exception {
        Link l = new Link();
        fill(l.app);
        rst(l.app);
        Thread.sleep(200);
        quiet("an upload the server does not read, the app is gone");
        readAll(l.net.getInputStream());
        endsSoon(l.net);
        l.net.close();
    }

    /**
     * The far end closed and the near end closed, and the relay still holds the last few KB for a reader that is slow: how much has to be
     * sent for that is found with a first connection (sent in small steps until the relay takes no more), then done with a second one.
     */
    private static void rest(boolean down) throws Exception {
        long holds = 0;
        for (int round = 0; round < 2; round++) {
            Link l = new Link();
            Socket from = down ? l.net : l.app;
            Socket to = down ? l.app : l.net;
            to.getOutputStream().write(new byte[100]);
            to.shutdownOutput(); // the reader has said all it had to say
            yes(readAll(from.getInputStream()) == 100, "its own words and its end arrived");
            long start = down ? relay.bytesDown : relay.bytesUp;
            byte[] step = new byte[8 * 1024];
            long sent = 0;
            while (round == 0 || sent < holds - 5 * step.length) {
                from.getOutputStream().write(step);
                sent += step.length;
                long until = System.nanoTime() + 60_000_000L;
                while ((down ? relay.bytesDown : relay.bytesUp) - start < sent && System.nanoTime() < until) {
                    Thread.sleep(0, 200_000);
                }
                if ((down ? relay.bytesDown : relay.bytesUp) - start < sent) {
                    holds = (down ? relay.bytesDown : relay.bytesUp) - start;
                    break; // the relay's own buffer is full too
                }
            }
            if (round == 1) {
                from.shutdownOutput();
                Thread.sleep(200);
                quiet("the last bytes wait in the relay, both sides have closed (" + sent / 1024 + " KB sent, " + holds / 1024 + " fit)");
                long got = readAll(to.getInputStream());
                yes(got == sent, "every byte arrived (" + got + " of " + sent + ")");
            }
            rst(l.app);
            rst(l.net);
        }
    }

    private static void download() throws Exception {
        Link a = new Link();
        a.net.shutdownOutput();
        Thread.sleep(50);
        rst(a.net);
        Link b = new Link();
        fill(b.net);
        rst(b.net);
        Thread.sleep(200);
        Link l = new Link();
        long[] sent = new long[1];
        long cpu = relayCpuMs();
        long t = System.nanoTime();
        Thread w = sendMuch(l.net, 300 * 1024 * 1024, sent);
        long got = readAll(l.app.getInputStream());
        w.join();
        long wall = (System.nanoTime() - t) / 1_000_000;
        cpu = relayCpuMs() - cpu;
        yes(got == sent[0], "every byte arrived (" + got / 1024 / 1024 + " MB in " + wall + " ms, relay thread " + cpu + " ms: "
                + String.format(java.util.Locale.US, "%.2f", cpu * 1048576.0 / Math.max(1, got)) + " ms per MB)");
        // and slowly: 2 MB a second for a while, as a video does
        Link s = new Link();
        Thread sw = sendMuch(s.net, 6 * 1024 * 1024, sent);
        InputStream in = s.app.getInputStream();
        byte[] buf = new byte[64 * 1024];
        cpu = relayCpuMs();
        t = System.nanoTime();
        got = 0;
        while (true) {
            long due = got * 1000 / (2 * 1024 * 1024);
            long ahead = due - (System.nanoTime() - t) / 1_000_000;
            if (ahead > 0) {
                Thread.sleep(ahead);
            }
            int n = in.read(buf);
            if (n < 0) {
                break;
            }
            got += n;
        }
        sw.join();
        wall = (System.nanoTime() - t) / 1_000_000;
        cpu = relayCpuMs() - cpu;
        double pc = 100.0 * cpu / wall;
        yes(got == sent[0] && pc < 15, "a video's pace, 2 MB/s for " + wall + " ms: relay thread "
                + String.format(java.util.Locale.US, "%.1f", pc) + " % of a core");
        for (Link x : new Link[] {a, b, l, s}) {
            rst(x.app);
            x.net.close();
        }
    }

    // ------------------------------------------------------------------------------------------- helpers

    /** One relayed connection: the app's end (as the tablet's engine holds it) and the server's end. */
    private static final class Link {
        final Socket app;
        final Socket net;

        Link() throws Exception {
            try (ServerSocket ss = new ServerSocket(0, 8, InetAddress.getLoopbackAddress())) {
                app = hello(ss.getLocalPort());
                ss.setSoTimeout(5000);
                net = ss.accept();
                app.setSoTimeout(5000);
                net.setSoTimeout(5000);
                int st = app.getInputStream().read();
                if (st != FastProto.OK) {
                    throw new IOException("the relay answered " + st);
                }
            }
        }
    }

    private static Socket hello(int port) throws IOException {
        Socket s = new Socket(InetAddress.getLoopbackAddress(), RELAY);
        s.setTcpNoDelay(true);
        s.getOutputStream().write(FastProto.hello(FastProto.key(SECRET), PUBLIC, port));
        return s;
    }

    private static void rst(Socket s) throws IOException {
        s.setSoLinger(true, 0);
        s.close();
    }

    private static long readAll(InputStream in) {
        byte[] b = new byte[64 * 1024];
        long got = 0;
        try {
            int n;
            while ((n = in.read(b)) >= 0) {
                got += n;
            }
        } catch (IOException e) {
            // a reset ends it too
        }
        return got;
    }

    /** Writes until nothing more goes in (the other end does not read). */
    private static long fill(Socket s) throws Exception {
        long[] n = new long[1];
        Thread t = sendMuch(s, Integer.MAX_VALUE, n);
        long last = -1;
        while (last != n[0] || n[0] == 0) {
            last = n[0];
            Thread.sleep(250);
        }
        return last;
    }

    private static Thread sendMuch(Socket s, int bytes, long[] sent) {
        sent[0] = 0;
        Thread t = new Thread(() -> {
            try {
                OutputStream o = s.getOutputStream();
                byte[] b = new byte[32 * 1024];
                while (sent[0] < bytes) {
                    int n = (int) Math.min(b.length, bytes - sent[0]);
                    o.write(b, 0, n);
                    sent[0] += n;
                }
                s.shutdownOutput();
            } catch (IOException e) {
                // closed under us: the scene is over
            }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    /** Speaks into a connection whose far end is gone: true when it ends (a reset or an end) within 3 seconds. */
    private static boolean endsSoon(Socket s) throws Exception {
        long until = System.nanoTime() + 3_000_000_000L;
        try {
            s.setSoTimeout(200);
            while (System.nanoTime() < until) {
                s.getOutputStream().write(1);
                Thread.sleep(50);
            }
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    /** The relay thread's processor time over a while in which nothing moves. */
    private static void quiet(String what) throws Exception {
        long a = relayCpuMs();
        long g = threadCpuMs("HeapTaskDaemon");
        long t = System.nanoTime();
        Thread.sleep(measureMs);
        long wall = (System.nanoTime() - t) / 1_000_000;
        long cpu = relayCpuMs() - a;
        long gc = threadCpuMs("HeapTaskDaemon") - g;
        double pc = 100.0 * cpu / wall;
        yes(pc < QUIET_PERCENT, what + ": relay thread " + String.format(java.util.Locale.US, "%.1f", pc) + " % of a core"
                + (gc > 0 ? " (HeapTaskDaemon " + gc + " ms in " + wall + " ms)" : ""));
    }

    private static long relayCpuMs() {
        return threadCpuMs("fast-relay");
    }

    private static long threadCpuMs(String name) {
        long ms = 0;
        File[] tasks = new File("/proc/self/task").listFiles();
        if (tasks == null) {
            throw new IllegalStateException("no /proc/self/task");
        }
        for (File t : tasks) {
            try (BufferedReader in = new BufferedReader(new FileReader(new File(t, "stat")))) {
                PowerReport.Use u = PowerReport.parseStat(in.readLine(), 100);
                if (u != null && u.name.equals(name)) {
                    ms += u.ms;
                }
            } catch (IOException e) {
                // ended
            }
        }
        return ms;
    }

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
        }
        System.out.println((ok ? "ok   " : "FAIL ") + what);
    }
}
