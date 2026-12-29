package com.tj.linkmeter;

import java.io.*;
import java.lang.reflect.Field;
import java.net.*;
import java.nio.channels.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Throwaway (review of round 75): both packet engines on an interface in memory, a small TCP of its own as "the apps", real sockets behind. */
public final class EngineStress {
    static int fails;
    static void yes(boolean ok, String what) { if (!ok) fails++; System.out.println((ok ? "ok   " : "FAIL ") + what); }

    // ---------------------------------------------------------------- the interface
    static final class Mem {
        final LinkedBlockingQueue<byte[]> toEngine = new LinkedBlockingQueue<>();
        volatile boolean closed;
        final Map<Integer, App> apps = new ConcurrentHashMap<>();
        final int me;
        Mem(int me) { this.me = me; }
        int read(byte[] b, int off, int len) {
            try {
                while (!closed) {
                    byte[] p = toEngine.poll(100, TimeUnit.MILLISECONDS);
                    if (p != null) { System.arraycopy(p, 0, b, off, p.length); return p.length; }
                }
            } catch (InterruptedException e) { /* over */ }
            return -1;
        }
        final Ip4.Pkt pkt = new Ip4.Pkt();
        void write(byte[] b, int off, int len) {
            if (!Ip4.parse(b, off, len, pkt) || pkt.proto != Ip4.TCP) return;
            if (!Ip4.checksumsOk(b, off)) { System.out.println("FAIL bad checksum"); fails++; }
            App a = apps.get(pkt.dport);
            if (a != null) a.packet(pkt);
        }
    }

    /** One app's connection: a small, honest TCP with a receive buffer of its own (its window is what is free in it). */
    static final class App {
        final Mem mem; final int sport, dst, dport; final int R;
        final byte[] rb; int rh, rn;                 // received, not read yet
        int iss = ThreadLocalRandom.current().nextInt(), sndUna, sndNxt, rcvNxt, peerWnd, peerWs; boolean open, reset, eof, finSent;
        final ByteArrayOutputStream none = null; final ArrayDeque<byte[]> q = new ArrayDeque<>(); byte[] snd = new byte[0]; // unacknowledged + unsent
        boolean closing; long progress = System.nanoTime();
        static final AtomicInteger PORT = new AtomicInteger(20000);
        App(Mem m, int dst, int dport, int recvBuf) { mem = m; this.dst = dst; this.dport = dport; R = recvBuf; rb = new byte[R]; int p; do { p = 1024 + (PORT.getAndIncrement() % 60000); } while (m.apps.containsKey(p)); sport = p; m.apps.put(p, this); }
        static final int WS = 5, MSS = 9900;
        void out(int seq, int flags, byte[] d, int off, int n, boolean syn) {
            byte[] o = new byte[Ip4.TCP_HDR + 8 + n];
            if (n > 0) System.arraycopy(d, off, o, Ip4.TCP_HDR, n);
            int w = syn ? Math.min(65535, R) : Math.min(65535, (R - rn) >>> WS);
            int len = Ip4.tcp(o, mem.me, sport, dst, dport, seq, rcvNxt, flags, w, syn ? MSS : -1, syn ? WS : -1, n);
            mem.toEngine.add(Arrays.copyOf(o, len));
        }
        void ack() { out(sndNxt, Ip4.ACK, null, 0, 0, false); }
        synchronized boolean connect(long ms) throws InterruptedException {
            sndUna = iss; sndNxt = iss + 1;
            out(iss, Ip4.SYN, null, 0, 0, true);
            long end = System.currentTimeMillis() + ms;
            while (!open && !reset && System.currentTimeMillis() < end) wait(50);
            return open;
        }
        synchronized void packet(Ip4.Pkt p) { // the engine's thread
            if ((p.flags & Ip4.RST) != 0) { reset = true; notifyAll(); return; }
            if ((p.flags & Ip4.SYN) != 0) {
                if (!open) { rcvNxt = p.seq + 1; sndUna = iss + 1; peerWs = Math.max(0, p.wscale); peerWnd = p.window; open = true; notifyAll(); }
                ack(); return;
            }
            if (!open) return;
            if ((p.flags & Ip4.ACK) != 0) {
                int n = p.ack - sndUna;
                peerWnd = p.window << peerWs;
                if (n > 0 && p.ack - sndNxt <= 0) {
                    int k = Math.min(n, snd.length);
                    snd = Arrays.copyOfRange(snd, k, snd.length);
                    sndUna = p.ack; progress = System.nanoTime(); notifyAll();
                }
            }
            boolean say = false;
            if (p.dataLen > 0) {
                int skip = rcvNxt - p.seq;
                if (skip >= 0 && skip < p.dataLen) {
                    int n = Math.min(p.dataLen - skip, R - rn);
                    for (int i = 0; i < n; i++) rb[(rh + rn + i) % R] = p.b[p.data + skip + i];
                    rn += n; rcvNxt += n;
                    if (n == p.dataLen - skip && (p.flags & Ip4.FIN) != 0) { rcvNxt++; eof = true; }
                    notifyAll();
                }
                say = true;
            } else if ((p.flags & Ip4.FIN) != 0) {
                if (p.seq == rcvNxt) { rcvNxt++; eof = true; notifyAll(); }
                say = true;
            } else if (p.seq != rcvNxt) say = true; // a probe
            pump();
            if (say) ack();
        }
        void pump() {
            while (true) {
                int fl = sndNxt - sndUna; if (finSent) fl--;
                int left = snd.length - fl;
                int n = Math.min(Math.min(left, MSS), peerWnd - fl);
                if (n <= 0) break;
                out(sndNxt, Ip4.ACK | Ip4.PSH, snd, fl, n, false); sndNxt += n;
            }
            if (closing && !finSent && sndNxt - sndUna == snd.length) { out(sndNxt, Ip4.FIN | Ip4.ACK, null, 0, 0, false); sndNxt++; finSent = true; }
        }
        synchronized void tick() {
            if (!open || reset) return;
            if (sndNxt != sndUna && System.nanoTime() - progress > 300_000_000L) { progress = System.nanoTime(); if (finSent) finSent = false; sndNxt = sndUna; if (peerWnd <= 0 && snd.length > 0) { out(sndNxt, Ip4.ACK, snd, 0, 1, false); sndNxt++; } pump(); }
            else if (sndNxt == sndUna && snd.length > 0) { if (peerWnd <= 0) { out(sndNxt, Ip4.ACK, snd, 0, 1, false); sndNxt++; progress = System.nanoTime(); } else pump(); }
        }
        synchronized void send(byte[] d) throws Exception {
            int off = 0;
            while (off < d.length) {
                while (snd.length >= 256 * 1024 && !reset) wait(100);
                if (reset) throw new IOException("reset");
                int n = Math.min(d.length - off, 64 * 1024);
                byte[] s = Arrays.copyOf(snd, snd.length + n); System.arraycopy(d, off, s, snd.length, n); snd = s; off += n;
                pump();
            }
        }
        synchronized int read(byte[] b, int max, long ms) throws Exception {
            long end = System.currentTimeMillis() + ms;
            while (rn == 0) {
                if (eof) return -1; if (reset) throw new IOException("reset");
                long l = end - System.currentTimeMillis(); if (l <= 0) return 0;
                wait(Math.min(l, 100));
            }
            int before = R - rn; int n = Math.min(max, rn);
            for (int i = 0; i < n; i++) b[i] = rb[(rh + i) % R];
            rh = (rh + n) % R; rn -= n;
            if (before < Math.min(R / 2, MSS) && R - rn >= Math.min(R / 2, MSS)) ack(); // the window opened
            return n;
        }
        synchronized void close() { closing = true; pump(); }
        synchronized void kill() { if (!reset) out(sndNxt, Ip4.RST | Ip4.ACK, null, 0, 0, false); reset = true; mem.apps.remove(sport); }
    }

    static byte at(long seed, long i) { long x = i * 2654435761L + seed * 40503L; return (byte) (x >>> 13); }

    // ---------------------------------------------------------------- the internet
    static ServerSocket server() throws IOException {
        ServerSocket ss = new ServerSocket(0, 512, InetAddress.getLoopbackAddress());
        daemon(() -> { while (true) { Socket s = ss.accept(); daemon(() -> { serve(s); return null; }); } });
        return ss;
    }
    static void serve(Socket s) throws Exception {
        try (Socket x = s) {
            DataInputStream in = new DataInputStream(new BufferedInputStream(x.getInputStream(), 65536)); OutputStream out = x.getOutputStream();
            byte[] buf = new byte[32768];
            while (true) {
                StringBuilder sb = new StringBuilder(); int c;
                while ((c = in.read()) >= 0 && c != '\n') sb.append((char) c);
                if (c < 0) return;
                String[] w = sb.toString().split(" "); long n = Long.parseLong(w[1]), seed = Long.parseLong(w[2]);
                if (w[0].equals("D")) { for (long i = 0; i < n;) { int k = (int) Math.min(buf.length, n - i); for (int j = 0; j < k; j++) buf[j] = at(seed, i + j); out.write(buf, 0, k); i += k; } }
                else { boolean good = true; for (long i = 0; i < n;) { int k = in.read(buf, 0, (int) Math.min(buf.length, n - i)); if (k < 0) return; for (int j = 0; j < k; j++) good &= buf[j] == at(seed, i + j); i += k; } out.write(good ? "OK\n".getBytes() : "NO\n".getBytes()); }
            }
        }
    }
    interface Job { Object run() throws Exception; }
    static void daemon(Job j) { Thread t = new Thread(() -> { try { j.run(); } catch (Exception e) { /* ends */ } }); t.setDaemon(true); t.start(); }

    static String down(App a, long n, long seed, long ms, int pauseEvery) throws Exception {
        a.send(("D " + n + " " + seed + "\n").getBytes());
        return take(a, n, seed, ms, pauseEvery);
    }
    static String take(App a, long n, long seed, long ms, int pauseEvery) throws Exception {
        byte[] b = new byte[65536]; long got = 0, end = System.currentTimeMillis() + ms; int turns = 0;
        while (got < n) {
            int k = a.read(b, (int) Math.min(b.length, n - got), Math.max(1, end - System.currentTimeMillis()));
            if (k < 0) return "ended after " + got; if (k == 0) return "timed out after " + got + " of " + n;
            for (int i = 0; i < k; i++) if (b[i] != at(seed, got + i)) return "WRONG BYTE at " + (got + i);
            got += k; if (pauseEvery > 0 && ++turns % pauseEvery == 0) Thread.sleep(ThreadLocalRandom.current().nextInt(20));
        }
        return "";
    }
    static String up(App a, int n, long seed, long ms) throws Exception {
        byte[] d = new byte[n]; for (int i = 0; i < n; i++) d[i] = at(seed, i);
        a.send(("U " + n + " " + seed + "\n").getBytes()); a.send(d);
        byte[] b = new byte[3]; int got = 0; long end = System.currentTimeMillis() + ms;
        while (got < 3) { byte[] c = new byte[3 - got]; int k = a.read(c, 3 - got, Math.max(1, end - System.currentTimeMillis())); if (k <= 0) return "upload: no answer (" + k + ")"; System.arraycopy(c, 0, b, got, k); got += k; }
        return new String(b).equals("OK\n") ? "" : "upload arrived WRONG";
    }

    static long cpu(Object engine) throws Exception { return java.lang.management.ManagementFactory.getThreadMXBean().getThreadCpuTime(((Thread) field(engine, "loop")).threadId()); }
    static Object field(Object o, String f) throws Exception { Field x = o.getClass().getDeclaredField(f); x.setAccessible(true); return x.get(o); }
    static long arrays(Object engine) throws Exception {
        long s = 0; for (Object c : ((Map<?, ?>) field(engine, "conns")).values()) for (String r : new String[] {"up", "down"}) { Object ring = field(c, r); java.lang.reflect.Method m = ring.getClass().getDeclaredMethod("capacity"); m.setAccessible(true); s += (Integer) m.invoke(ring); }
        return s;
    }

    public static void main(String[] args) throws Exception {
        String which = args[0]; int secs = Integer.parseInt(args[1]);
        ServerSocket ss = server(); final InetSocketAddress real = new InetSocketAddress(InetAddress.getLoopbackAddress(), ss.getLocalPort());
        final Object engine; final Mem mem; final AtomicBoolean ended = new AtomicBoolean(); final List<String> trouble = Collections.synchronizedList(new ArrayList<>());
        if (which.equals("activity")) {
            mem = new Mem(ActivityStack.VPN_ADDR);
            ActivityStack e = new ActivityStack(new ActivityStack.Tun() {
                public int read(byte[] b, int o, int l) { return mem.read(b, o, l); }
                public void write(byte[] b, int o, int l) { mem.write(b, o, l); }
            }, new ActivityStack.Link() {
                public SocketChannel tcp(int ip, int port) throws IOException { SocketChannel c = SocketChannel.open(); c.configureBlocking(false); c.connect(real); return c; }
                public DatagramChannel udp(int ip, int port) throws IOException { DatagramChannel c = DatagramChannel.open(); c.configureBlocking(false); c.connect(real); return c; }
            }, () -> ended.set(true), (p, ip, port, host) -> { });
            e.start(); engine = e;
        } else {
            mem = new Mem(FastProto.VPN_ADDR);
            int port; try (ServerSocket f = new ServerSocket(0)) { port = f.getLocalPort(); }
            FastRelayCore relay = new FastRelayCore(port, () -> Collections.singletonList(FastProto.key("k")), (q, a) -> a.done(null), (ip, p) -> real, on -> { });
            relay.loopbackOk = true; relay.start();
            final InetSocketAddress at = new InetSocketAddress(InetAddress.getLoopbackAddress(), port);
            TunStack e = new TunStack(new TunStack.Tun() {
                public int read(byte[] b, int o, int l) { return mem.read(b, o, l); }
                public void write(byte[] b, int o, int l) { mem.write(b, o, l); }
            }, new TunStack.Link() {
                public InetSocketAddress relay() { return at; }
                public SocketChannel tcp() throws IOException { return SocketChannel.open(); }
                public DatagramChannel udp() throws IOException { return DatagramChannel.open(); }
            }, new TunStack.Events() {
                public void relayTrouble(String w) { trouble.add(w); }
                public void relayFine() { }
                public void stopped() { ended.set(true); }
            }, FastProto.key("k"));
            e.start(); engine = e;
        }
        daemon(() -> { while (true) { Thread.sleep(50); for (App a : mem.apps.values()) a.tick(); } });
        final int DST = Ip4.addr("93.184.216.34");
        App warm = new App(mem, DST, 8080, 65536); yes(warm.connect(5000), which + ": a first connection"); yes(down(warm, 500_000, 1, 10_000, 0).isEmpty(), "a first download is right"); yes(up(warm, 300_000, 2, 10_000).isEmpty(), "a first upload is right");

        // A: 130 connections fill their buffers while nobody reads, then read everything and stay open, idle
        final int N = 130; final App[] as = new App[N]; ExecutorService pool = Executors.newCachedThreadPool(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; });
        for (int i = 0; i < N; i++) { as[i] = new App(mem, DST, 8081, 65536); if (!as[i].connect(8000)) yes(false, "connection " + i); as[i].send(("D 400000 " + (100 + i) + "\n").getBytes()); }
        Thread.sleep(3000);
        { SelectorRest rr = (SelectorRest) field(engine, "rest"); long q0 = rr.turns; long cpu0 = cpu(engine); Thread.sleep(10_000); System.out.println("     nobody reads and the budget is used up: " + (rr.turns - q0) + " turns of the loop in 10 s, " + (cpu(engine) - cpu0) / 1_000_000 + " ms of processor time"); }
        System.out.println("     nobody reads: the engine counts " + field(engine, "allocated") + " bytes of buffers, starved " + field(engine, "starved"));
        List<Future<String>> f = new ArrayList<>(); long t0 = System.currentTimeMillis();
        for (int i = 0; i < N; i++) { final int k = i; f.add(pool.submit(() -> take(as[k], 400000, 100 + k, 40_000, 0))); }
        int bad = 0; for (Future<String> x : f) { String r = x.get(); if (!r.isEmpty()) { if (bad++ < 3) System.out.println("     " + r); } }
        yes(bad == 0, "all " + N + " got every byte once they read (" + (System.currentTimeMillis() - t0) + " ms, " + bad + " not)");
        System.out.println("     all idle: the engine counts " + field(engine, "allocated") + " bytes, starved " + field(engine, "starved"));
        App fresh = new App(mem, DST, 8082, 65536); yes(fresh.connect(8000), "a new connection while the idle ones hold their buffers");
        t0 = System.currentTimeMillis(); String r = down(fresh, 3_000_000, 7, 15_000, 0); yes(r.isEmpty(), "it downloads 3,000,000 bytes (" + (System.currentTimeMillis() - t0) + " ms) " + r);
        t0 = System.currentTimeMillis(); r = up(fresh, 2_000_000, 8, 15_000); yes(r.isEmpty(), "and uploads 2,000,000 (" + (System.currentTimeMillis() - t0) + " ms) " + r);
        f.clear(); for (int i = 0; i < N; i++) { final int k = i; f.add(pool.submit(() -> { String x = down(as[k], 70_000, 900 + k, 40_000, 0); return x.isEmpty() ? up(as[k], 50_000, 950 + k, 40_000) : x; })); }
        bad = 0; for (Future<String> x : f) { r = x.get(); if (!r.isEmpty()) { if (bad++ < 3) System.out.println("     " + r); } }
        yes(bad == 0, "the old ones, their buffers taken back meanwhile, go on right (" + bad + " not)");

        // B: everything at once, at random, for a while
        final long stop = System.currentTimeMillis() + secs * 1000L; final AtomicLong ops = new AtomicLong(), bytes = new AtomicLong(); f.clear();
        for (int i = 0; i < N; i++) { final int k = i; f.add(pool.submit(() -> {
            Random g = new Random(k); App a = as[k];
            while (System.currentTimeMillis() < stop) {
                long seed = g.nextInt(1 << 30); int n = g.nextInt(4) == 0 ? 200_000 + g.nextInt(900_000) : 1 + g.nextInt(60_000); String x;
                if (g.nextInt(3) > 0) { a.send(("D " + n + " " + seed + "\n").getBytes()); if (g.nextInt(3) == 0) Thread.sleep(g.nextInt(2500)); x = take(a, n, seed, 60_000, g.nextInt(3) == 0 ? 3 : 0); } else x = up(a, n, seed, 60_000);
                if (!x.isEmpty()) return x + " (connection " + k + ")";
                ops.incrementAndGet(); bytes.addAndGet(n); if (g.nextInt(4) == 0) Thread.sleep(g.nextInt(1500));
                if (g.nextInt(25) == 0) { a.kill(); a = new App(mem, DST, 8081, 8192 << g.nextInt(4)); if (!a.connect(15_000)) return "no new connection"; as[k] = a; }
            }
            return ""; })); }
        long most = 0, start = System.nanoTime(); boolean sane = true;
        while (System.currentTimeMillis() < stop) { Thread.sleep(200); long al = (Long) field(engine, "allocated"); most = Math.max(most, al); sane &= al >= 0 && al <= 24L * 1024 * 1024; }
        bad = 0; for (Future<String> x : f) { r = x.get(90, TimeUnit.SECONDS); if (!r.isEmpty()) { if (bad++ < 5) System.out.println("     " + r); } }
        yes(bad == 0, ops.get() + " random transfers, " + bytes.get() / 1_000_000 + " MB, every byte right (" + bad + " not)");
        yes(sane, "the budget was kept (most " + most + ")");
        Thread.sleep(1500); long al = (Long) field(engine, "allocated"), ar = arrays(engine); yes(al == ar, "the count is what the buffers hold: " + al + " / " + ar);
        // turns of the loop while everything is idle
        SelectorRest rest = (SelectorRest) field(engine, "rest"); long a0 = rest.turns; Thread.sleep(5000); System.out.println("     idle: " + (rest.turns - a0) + " turns of the loop in 5 s, starved " + field(engine, "starved"));
        for (App a : mem.apps.values()) a.kill();
        Thread.sleep(1000); yes((Long) field(engine, "allocated") == 0 && (Integer) field(engine, "open") == 0, "all closed: nothing is counted and nothing is open (" + field(engine, "allocated") + ", " + field(engine, "open") + ")");
        yes((Long) field(engine, "failed") == 0 && !ended.get() && trouble.isEmpty(), "no error inside the engine, it still runs " + trouble);
        System.out.println(which + ": " + fails + " failed"); System.exit(fails == 0 ? 0 : 1);
    }
}
