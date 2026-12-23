package com.tj.linkmeter;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Activity Log capture engine, end to end, for real: ActivityStack on a REAL Linux tun device made by
 * tools/test/activity_tun_bridge.py, with the Linux kernel's own TCP/UDP as the "apps" (Java sockets here that talk to
 * 198.18.0.1, routed into the tun) and test servers on loopback standing in for the internet (ActivityStack's test Link
 * redirects every connect there by destination port, regardless of the address the app dialed — see Link's own doc
 * comment). No relay here, unlike Fast Wi-Fi's FastE2E: this engine connects straight to its destination.
 *
 * <p>Checks: an HTTP Host header on port 80 is sniffed; a real TLS ClientHello's SNI on port 443 is sniffed; a captured
 * port that never shows a hostname within the sniff cap gives up cleanly; several port-80 connections at once each keep
 * their own hostname; a port that is neither 80 nor 443 is relayed byte for byte (small and large transfers, half-close,
 * reset) but is NEVER sniffed; UDP passes straight through untouched (standing in for DNS/QUIC, which must never be
 * dropped); a refused connection is refused at once; and nothing is left open afterward.
 *
 * <p>Run by tools/activity_e2e.sh (needs root and /dev/net/tun). Not part of the app.
 */
public final class ActivityE2E {
    private static int checks;
    private static int fails;
    private static final int HTTP_PORT = 80;
    private static final int TLS_PORT = 443;
    private static final int PLAIN_PORT = 18180;
    private static final int UDP_ECHO = 18190;
    private static final int NOBODY = 18199;
    private static final InetAddress NET = addr("198.18.0.1");

    private ActivityE2E() {}

    private static InetAddress addr(String s) {
        try {
            return InetAddress.getByName(s);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        } else {
            System.out.println("ok   " + what);
        }
    }

    /** One sniffed hostname, as ActivityStack.Sink reported it. */
    private static final class Sniffed {
        final int localPort;
        final int destIp;
        final int destPort;
        final String host;

        Sniffed(int localPort, int destIp, int destPort, String host) {
            this.localPort = localPort;
            this.destIp = destIp;
            this.destPort = destPort;
            this.host = host;
        }
    }

    public static void main(String[] args) throws Exception {
        startServers();

        ServerSocket bridgeDoor = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        Process bridge = new ProcessBuilder("python3", "tools/test/activity_tun_bridge.py", String.valueOf(bridgeDoor.getLocalPort()))
                .inheritIO().start();
        bridgeDoor.setSoTimeout(15_000);
        Socket b = bridgeDoor.accept();
        b.setTcpNoDelay(true);
        DataInputStream bin = new DataInputStream(new java.io.BufferedInputStream(b.getInputStream(), 1 << 16));
        OutputStream bout = b.getOutputStream();
        ActivityStack.Tun tun = new ActivityStack.Tun() {
            @Override
            public int read(byte[] buf, int off, int len) throws IOException {
                int n;
                try {
                    n = bin.readUnsignedShort();
                } catch (java.io.EOFException e) {
                    return -1;
                }
                bin.readFully(buf, off, n);
                return n;
            }

            private final byte[] frame = new byte[65538];

            @Override
            public void write(byte[] buf, int off, int len) throws IOException {
                frame[0] = (byte) (len >>> 8);
                frame[1] = (byte) len;
                System.arraycopy(buf, off, frame, 2, len);
                bout.write(frame, 0, len + 2);
            }
        };

        ActivityStack.Link testLink = new ActivityStack.Link() {
            @Override
            public SocketChannel tcp(int destIp, int destPort) throws IOException {
                SocketChannel ch = SocketChannel.open();
                ch.configureBlocking(false);
                ch.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), destPort));
                return ch;
            }

            @Override
            public DatagramChannel udp(int destIp, int destPort) throws IOException {
                DatagramChannel ch = DatagramChannel.open();
                ch.configureBlocking(false);
                ch.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), destPort));
                return ch;
            }
        };

        final List<String> trouble = Collections.synchronizedList(new ArrayList<String>());
        final List<Sniffed> sniffed = Collections.synchronizedList(new ArrayList<Sniffed>());
        ActivityStack engine = new ActivityStack(tun, testLink, () -> trouble.add("the engine stopped by itself"),
                (localPort, destIp, destPort, host) -> sniffed.add(new Sniffed(localPort, destIp, destPort, host)));
        engine.start();
        Thread.sleep(300);

        try {
            httpSniff(sniffed);
            tlsSniff(sniffed);
            giveUp(sniffed);
            parallelCapturedSniff(sniffed);
            small();
            bigDownload();
            bigUpload();
            halfClose();
            serverClosesFirst(engine);
            reset();
            refused();
            udp();
            deadServer();
            Thread.sleep(500);
            yes(engine.open == 0, "the engine holds no connection afterwards (" + engine.open + ")");
            yes(trouble.isEmpty(), "no trouble was reported " + trouble);
            yes(engine.failed == 0, "no connection was reset after an error (" + engine.failed + " isolated)");
            boolean anyOutsideCapturedPorts = sniffed.stream().anyMatch(x -> x.destPort != HTTP_PORT && x.destPort != TLS_PORT);
            yes(!anyOutsideCapturedPorts, "a port that is not 80 or 443 is never sniffed, however much data crosses it");
            stoppedWhileStarved(engine);
            System.out.println("     engine: up " + engine.tcpUp + " down " + engine.tcpDown + " udp up " + engine.udpUp
                    + " down " + engine.udpDown + " opened " + engine.opened + " refused " + engine.refused + " dropped " + engine.dropped);
        } finally {
            engine.stop();
            b.close();
            bridge.destroy();
            bridge.waitFor(5, TimeUnit.SECONDS);
        }
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    /** The engine must sleep while a server's socket is dead and the app still holds its own side (see SelectorRest). */
    private static void deadServer() throws Exception {
        try (Socket held = connect(PLAIN_PORT)) {
            held.getOutputStream().write("LEAVE\n".getBytes(StandardCharsets.US_ASCII));
            int got = 0;
            byte[] buf = new byte[4096];
            int n;
            while ((n = held.getInputStream().read(buf)) > 0) {
                got += n;
            }
            yes(got == 1000 && n == -1, "an app reads all its server sent and the end, and keeps its own side open");
            Thread.sleep(500);
            double pc = corePercent("activity-engine");
            yes(pc < 5, String.format("the server has gone since: the engine sleeps (%.1f %% of a core)", pc));
        }
    }

    /** How much of a core the thread of this name uses over a second and a half in which nothing moves (round 65: SelectorRest). */
    private static double corePercent(String name) throws InterruptedException {
        java.lang.management.ThreadMXBean mx = java.lang.management.ManagementFactory.getThreadMXBean();
        long id = -1;
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.getName().equals(name)) {
                id = t.getId();
            }
        }
        long cpu = mx.getThreadCpuTime(id);
        long t0 = System.nanoTime();
        Thread.sleep(1500);
        return id < 0 || cpu < 0 ? 100 : 100.0 * (mx.getThreadCpuTime(id) - cpu) / (System.nanoTime() - t0);
    }

    private static java.lang.reflect.Field field(Object o, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /**
     * The engine is stopped in the very turn in which it takes unused sockets out of its selector, with its whole memory budget used up by apps
     * that do not read: every connection must still be closed and nothing may be thrown (the review of round 65, R1: LinkMeter would have
     * died). That moment lasts microseconds, so it is made here: two empty turns are pretended, stop()'s own wake-up is the third.
     */
    private static void stoppedWhileStarved(ActivityStack engine) throws Exception {
        final List<Throwable> thrown = Collections.synchronizedList(new ArrayList<Throwable>());
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> thrown.add(e));
        List<Socket> apps = new ArrayList<>();
        try {
            for (int i = 0; i < 130; i++) {
                Socket a = new Socket();
                a.setReceiveBufferSize(4096);
                a.connect(new InetSocketAddress(NET, PLAIN_PORT), 5000);
                a.getOutputStream().write("GET 20000000 5\n".getBytes(StandardCharsets.US_ASCII));
                apps.add(a);
            }
            for (int i = 0; i < 100 && !field(engine, "starved").getBoolean(engine); i++) {
                Thread.sleep(50);
            }
            Thread.sleep(700);
            yes(field(engine, "starved").getBoolean(engine), "130 apps that do not read use up the engine's memory budget (" + engine.open + " open)");
            Object rest = field(engine, "rest").get(engine);
            field(rest, "empty").setInt(rest, SelectorRest.TURNS - 1);
            engine.stop();
            engine.join(5000);
            yes(thrown.isEmpty() && engine.open == 0, "stopped in that moment it closes them all and throws nothing (" + engine.open + " open, " + thrown + ")");
        } finally {
            for (Socket a : apps) {
                a.close();
            }
        }
    }

    // ------------------------------------------------------------------------------------------- the "internet"

    private static void startServers() throws IOException {
        // port 80: an HTTP-shaped destination (and the destination for the no-hostname-found test too); it never needs
        // to answer anything meaningful, since the sniffing happens on the way past, not here.
        ServerSocket http = new ServerSocket(HTTP_PORT, 128, InetAddress.getLoopbackAddress());
        daemon(() -> {
            while (true) {
                Socket s = http.accept();
                daemon(() -> drain(s));
            }
        });
        // port 443: a TLS-shaped destination that never completes a handshake; the ClientHello is all that matters.
        ServerSocket tls = new ServerSocket(TLS_PORT, 128, InetAddress.getLoopbackAddress());
        daemon(() -> {
            while (true) {
                Socket s = tls.accept();
                daemon(() -> drain(s));
            }
        });
        ServerSocket plain = new ServerSocket(PLAIN_PORT, 128, InetAddress.getLoopbackAddress());
        daemon(() -> {
            while (true) {
                Socket s = plain.accept();
                daemon(() -> servePlain(s));
            }
        });
        DatagramSocket echo = new DatagramSocket(UDP_ECHO, InetAddress.getLoopbackAddress());
        daemon(() -> {
            byte[] buf = new byte[65536];
            while (true) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                echo.receive(p);
                echo.send(new DatagramPacket(p.getData(), p.getLength(), p.getSocketAddress()));
            }
        });
    }

    interface Job {
        Object run() throws Exception;
    }

    private static void daemon(Job j) {
        Thread t = new Thread(() -> {
            try {
                j.run();
            } catch (Exception e) {
                // a server thread ends with its socket
            }
        });
        t.setDaemon(true);
        t.start();
    }

    /** Reads and discards whatever arrives, until the peer closes or goes quiet; never writes anything back. */
    private static Object drain(Socket s) throws IOException {
        try (Socket x = s) {
            x.setSoTimeout(5000);
            byte[] buf = new byte[8192];
            InputStream in = x.getInputStream();
            try {
                while (in.read(buf) > 0) {
                    // discarded: only ActivityStack's own sniff side-channel needs to see these bytes, not this server
                }
            } catch (SocketTimeoutException e) {
                // the client (an SSLSocket waiting for a ServerHello that never comes) is left hanging; closing is enough
            }
        }
        return null;
    }

    private static Object servePlain(Socket s) throws IOException {
        try (Socket x = s) {
            BufferedReader r = new BufferedReader(new InputStreamReader(x.getInputStream(), StandardCharsets.US_ASCII));
            String line = r.readLine();
            OutputStream out = x.getOutputStream();
            String[] w = line.split(" ");
            if (w[0].equals("GET")) {
                long n = Long.parseLong(w[1]);
                byte[] buf = new byte[64 * 1024];
                Blob g = new Blob(Long.parseLong(w[2]));
                while (n > 0) {
                    int k = (int) Math.min(buf.length, n);
                    g.fill(buf, k);
                    out.write(buf, 0, k);
                    n -= k;
                }
            } else if (w[0].equals("PUT")) {
                long n = Long.parseLong(w[1]);
                CRC32 crc = new CRC32();
                char[] cb = new char[64 * 1024];
                while (n > 0) {
                    int k = r.read(cb, 0, (int) Math.min(cb.length, n));
                    if (k < 0) {
                        break;
                    }
                    for (int i = 0; i < k; i++) {
                        crc.update(cb[i]);
                    }
                    n -= k;
                }
                out.write(("OK " + crc.getValue() + "\n").getBytes(StandardCharsets.US_ASCII));
            } else if (w[0].equals("ECHO")) {
                long count = 0;
                char[] cb = new char[8192];
                int k;
                StringBuilder sb = new StringBuilder();
                while ((k = r.read(cb)) > 0) {
                    count += k;
                    sb.append(cb, 0, k);
                }
                out.write(("BYE " + count + " " + sb.toString().hashCode() + "\n").getBytes(StandardCharsets.US_ASCII));
            } else if (w[0].equals("LATE")) {
                out.write(new byte[1000]);
                x.shutdownOutput(); // its own end first; it goes on reading until the app's end
                long late = 0;
                char[] cb = new char[8192];
                int k;
                try {
                    while ((k = r.read(cb)) > 0) {
                        late += k;
                    }
                    lateGot = "" + late;
                } catch (IOException e) {
                    lateGot = late + ", then " + e.getMessage();
                }
            } else if (w[0].equals("RESETNOW")) {
                x.setSoLinger(true, 0);
            } else if (w[0].equals("LEAVE")) {
                out.write(new byte[1000]); // what a web server does to a kept-open connection: its end, and later a reset
                x.shutdownOutput();
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    // at once then
                }
                x.setSoLinger(true, 0);
            } else if (w[0].equals("RESET")) {
                byte[] buf = new byte[100_000];
                out.write(buf);
                out.flush();
                x.setSoLinger(true, 0);
            }
        }
        return null;
    }

    /** A fast repeatable stream of bytes (xorshift), so both ends can check content without storing it. */
    static final class Blob {
        private long s;

        Blob(long seed) {
            s = seed * 0x9E3779B97F4A7C15L + 1;
        }

        void fill(byte[] b, int n) {
            for (int i = 0; i < n; i += 8) {
                s ^= s << 13;
                s ^= s >>> 7;
                s ^= s << 17;
                long v = s;
                for (int j = 0; j < 8 && i + j < n; j++) {
                    b[i + j] = (byte) v;
                    v >>>= 8;
                }
            }
        }
    }

    private static long crcOf(long seed, long n) {
        CRC32 crc = new CRC32();
        byte[] buf = new byte[64 * 1024];
        Blob g = new Blob(seed);
        while (n > 0) {
            int k = (int) Math.min(buf.length, n);
            g.fill(buf, k);
            crc.update(buf, 0, k);
            n -= k;
        }
        return crc.getValue();
    }

    // ------------------------------------------------------------------------------------------- the "apps"

    private static Socket connect(int port) throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(NET, port), 10_000);
        s.setSoTimeout(30_000);
        return s;
    }

    private static long[] get(long n, long seed) throws IOException {
        try (Socket s = connect(PLAIN_PORT)) {
            s.getOutputStream().write(("GET " + n + " " + seed + "\n").getBytes(StandardCharsets.US_ASCII));
            InputStream in = s.getInputStream();
            CRC32 crc = new CRC32();
            byte[] buf = new byte[64 * 1024];
            long got = 0;
            int k;
            while ((k = in.read(buf)) > 0) {
                crc.update(buf, 0, k);
                got += k;
            }
            return new long[] {got == n ? crc.getValue() : -1, got};
        }
    }

    private static void httpSniff(List<Sniffed> sniffed) throws Exception {
        String host = "sniff-http.example";
        try (Socket s = connect(HTTP_PORT)) {
            String req = "GET / HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n";
            s.getOutputStream().write(req.getBytes(StandardCharsets.US_ASCII));
        }
        Thread.sleep(300); // the sniff side-channel is observational: it may finish a moment after the socket closes
        Sniffed found = sniffed.stream().filter(x -> x.destPort == HTTP_PORT && host.equals(x.host)).findFirst().orElse(null);
        yes(found != null, "an HTTP Host header on port 80 is sniffed (" + host + ")");
        yes(found != null && found.destIp == Ip4.addr("198.18.0.1"), "and the destination it reports is the address the app dialed, not the test's redirect");
    }

    private static void tlsSniff(List<Sniffed> sniffed) throws Exception {
        String host = "sniff-tls.example";
        try (Socket plain = connect(TLS_PORT)) {
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket ssl = (SSLSocket) factory.createSocket(plain, "ignored", TLS_PORT, true);
            SSLParameters params = ssl.getSSLParameters();
            params.setServerNames(Collections.singletonList(new SNIHostName(host)));
            ssl.setSSLParameters(params);
            try {
                ssl.startHandshake();
            } catch (IOException expected) {
                // the test server never answers: the handshake cannot finish, which is fine - only the ClientHello matters
            }
        }
        Thread.sleep(300);
        boolean found = sniffed.stream().anyMatch(x -> x.destPort == TLS_PORT && host.equals(x.host));
        yes(found, "a real TLS ClientHello's SNI on port 443 is sniffed (" + host + ")");
    }

    private static void giveUp(List<Sniffed> sniffed) throws IOException, InterruptedException {
        int before = sniffed.size();
        byte[] junk = new byte[ActivityCaptureRules.MAX_SNIFF_BYTES + 2048];
        new Blob(777).fill(junk, junk.length);
        junk[0] = (byte) 0x99; // not 0x16 (a TLS ClientHello) and not an HTTP method's first letter either
        try (Socket s = connect(HTTP_PORT)) {
            s.getOutputStream().write(junk);
        }
        Thread.sleep(300);
        yes(sniffed.size() == before, "a captured port that never shows a hostname within the sniff cap gives up "
                + "without crashing or inventing one (" + ActivityCaptureRules.MAX_SNIFF_BYTES + " bytes)");
    }

    private static void parallelCapturedSniff(List<Sniffed> sniffed) throws InterruptedException {
        int n = 5;
        Thread[] ts = new Thread[n];
        for (int i = 0; i < n; i++) {
            final String host = "parallel-" + i + ".example";
            ts[i] = new Thread(() -> {
                try (Socket s = connect(HTTP_PORT)) {
                    String req = "GET / HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n";
                    s.getOutputStream().write(req.getBytes(StandardCharsets.US_ASCII));
                } catch (IOException e) {
                    // the count check below reports it
                }
            });
            ts[i].start();
        }
        for (Thread t : ts) {
            t.join(10_000);
        }
        Thread.sleep(300);
        int found = 0;
        for (int i = 0; i < n; i++) {
            String host = "parallel-" + i + ".example";
            if (sniffed.stream().anyMatch(x -> x.destPort == HTTP_PORT && host.equals(x.host))) {
                found++;
            }
        }
        yes(found == n, n + " simultaneous port-80 connections each get their own, correct hostname sniffed (" + found + "/" + n + ")");
    }

    private static void small() throws IOException {
        long[] r = get(1000, 1);
        yes(r[0] == crcOf(1, 1000), "a small download on an uncaptured port arrives whole (" + r[1] + " bytes)");
    }

    private static void bigDownload() throws IOException {
        long n = 20L * 1024 * 1024;
        long[] r = get(n, 2);
        yes(r[0] == crcOf(2, n), "20 MB download on an uncaptured port, every byte right");
    }

    private static void bigUpload() throws IOException {
        long n = 10L * 1024 * 1024;
        try (Socket s = connect(PLAIN_PORT)) {
            OutputStream out = s.getOutputStream();
            out.write(("PUT " + n + "\n").getBytes(StandardCharsets.US_ASCII));
            byte[] buf = new byte[64 * 1024];
            CRC32 crc = new CRC32();
            Blob g = new Blob(3);
            long left = n;
            while (left > 0) {
                int k = (int) Math.min(buf.length, left);
                g.fill(buf, k);
                for (int i = 0; i < k; i++) {
                    buf[i] &= 0x7F; // ASCII only, so the server's reader counts bytes as characters
                }
                crc.update(buf, 0, k);
                out.write(buf, 0, k);
                left -= k;
            }
            String reply = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII)).readLine();
            yes(("OK " + crc.getValue()).equals(reply), "10 MB upload on an uncaptured port, every byte right");
        }
    }

    /**
     * The server closes its side first and goes on listening (TCP allows it). The app has read the end, waits longer than the ten retries
     * of a segment take (about 33 s), and only then uploads: every byte must arrive and nobody may see a reset. Until v0.2.351 the engine
     * counted its FIN again after it was acknowledged, sent a byte that does not exist and reset the connection when nobody took it.
     */
    private static void serverClosesFirst(ActivityStack engine) throws Exception {
        final int n = 300_000;
        lateGot = null;
        try (Socket s = connect(PLAIN_PORT)) {
            s.getOutputStream().write("LATE\n".getBytes(StandardCharsets.US_ASCII));
            int got = 0;
            byte[] buf = new byte[4096];
            int k;
            while ((k = s.getInputStream().read(buf)) > 0) {
                got += k;
            }
            yes(got == 1000 && k == -1, "the server closed its side first: the app reads all of it and the end");
            Thread.sleep(500);
            int held = 0;
            for (Object c : ((java.util.Map<?, ?>) field(engine, "conns").get(engine)).values()) {
                Object down = field(c, "down").get(c);
                java.lang.reflect.Method m = down.getClass().getDeclaredMethod("capacity");
                m.setAccessible(true);
                held += (Integer) m.invoke(down);
            }
            yes(held == 0, "and the engine keeps no download memory for it (" + held + " bytes)");
            Thread.sleep(39_500);
            byte[] up = new byte[n];
            java.util.Arrays.fill(up, (byte) 'u');
            String broke = "";
            try {
                s.getOutputStream().write(up);
                s.shutdownOutput();
            } catch (IOException e) {
                broke = String.valueOf(e.getMessage());
            }
            yes(broke.isEmpty(), "40 s later the app can still upload, no reset (" + broke + ")");
        }
        for (int i = 0; i < 100 && lateGot == null; i++) {
            Thread.sleep(50);
        }
        yes(("" + n).equals(lateGot), "and the server gets every byte and a clean end (" + lateGot + " of " + n + ")");
    }

    /** What the server of {@link #serverClosesFirst} received after its own end: a count, or how it broke. */
    private static volatile String lateGot;

    private static void halfClose() throws IOException {
        try (Socket s = connect(PLAIN_PORT)) {
            StringBuilder sent = new StringBuilder();
            for (int i = 0; i < 2000; i++) {
                sent.append("line ").append(i).append('\n');
            }
            String body = sent.toString();
            s.getOutputStream().write(("ECHO\n" + body).getBytes(StandardCharsets.US_ASCII));
            s.shutdownOutput();
            String reply = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII)).readLine();
            yes(("BYE " + body.length() + " " + body.hashCode()).equals(reply), "half-close: the server answers after the app closed its side");
        }
    }

    private static void reset() throws IOException {
        boolean wasReset = false;
        try (Socket s = connect(PLAIN_PORT)) {
            s.getOutputStream().write("RESET\n".getBytes(StandardCharsets.US_ASCII));
            InputStream in = s.getInputStream();
            byte[] buf = new byte[8192];
            while (in.read(buf) > 0) {
                // read until the reset
            }
        } catch (SocketException e) {
            wasReset = String.valueOf(e.getMessage()).toLowerCase().contains("reset");
        }
        yes(wasReset, "a server's reset reaches the app as a reset");
        long t0 = System.nanoTime();
        boolean quiet = false;
        try (Socket s = connect(PLAIN_PORT)) {
            s.getOutputStream().write("RESETNOW\n".getBytes(StandardCharsets.US_ASCII));
            s.setSoTimeout(5000);
            s.getInputStream().read();
        } catch (SocketException e) {
            quiet = String.valueOf(e.getMessage()).toLowerCase().contains("reset");
        } catch (SocketTimeoutException e) {
            quiet = false;
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        yes(quiet && ms < 3000, "a reset reaches an app that is only waiting, at once (" + ms + " ms)");
    }

    private static void refused() throws IOException {
        long t0 = System.nanoTime();
        boolean refused = false;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(NET, NOBODY), 10_000);
        } catch (ConnectException e) {
            refused = true;
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        yes(refused && ms < 3000, "a refused connection is refused at once, as on a normal network (" + ms + " ms)");
    }

    private static void udp() throws IOException {
        try (DatagramSocket d = new DatagramSocket()) {
            d.setSoTimeout(5000);
            d.connect(NET, UDP_ECHO);
            int good = 0;
            for (int i = 0; i < 50; i++) {
                byte[] msg = ("datagram " + i + " " + "x".repeat(i * 20)).getBytes(StandardCharsets.US_ASCII);
                d.send(new DatagramPacket(msg, msg.length));
                DatagramPacket p = new DatagramPacket(new byte[65536], 65536);
                d.receive(p);
                if (new String(p.getData(), 0, p.getLength(), StandardCharsets.US_ASCII).equals(new String(msg, StandardCharsets.US_ASCII))) {
                    good++;
                }
            }
            yes(good == 50, "UDP (standing in for DNS/QUIC) goes there and back untouched, never dropped (" + good + " of 50)");
            byte[] big = new byte[8000];
            new Blob(9).fill(big, big.length);
            d.send(new DatagramPacket(big, big.length));
            DatagramPacket p = new DatagramPacket(new byte[65536], 65536);
            d.receive(p);
            yes(p.getLength() == 8000, "an 8000-byte datagram comes back whole");
        }
    }
}
