package com.tj.linkmeter;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * Checks of Http.read's deadline for the request head (the phone's port answers before it knows who asks: a client that trickles its
 * head in a byte at a time must not hold one of the few request threads for hours), over real loopback connections.
 */
public final class HttpHeadTest {
    private static int checks;
    private static int failed;

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        } else {
            System.out.println("ok   " + what);
        }
    }

    /** One connection: the client side runs `client` on its own thread, the server side is returned. */
    private interface Client {
        void run(OutputStream out) throws Exception;
    }

    private static Socket pair(ServerSocket ss, Client c) throws Exception {
        Thread t = new Thread(() -> {
            try (Socket s = new Socket(InetAddress.getLoopbackAddress(), ss.getLocalPort())) {
                c.run(s.getOutputStream());
                Thread.sleep(3000); // keep it open while the server reads
            } catch (Exception ignored) {
                // closed by the server
            }
        });
        t.setDaemon(true);
        t.start();
        return ss.accept();
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    public static void main(String[] args) throws Exception {
        try (ServerSocket ss = new ServerSocket(0, 10, InetAddress.getLoopbackAddress())) {
            // an ordinary request: the head is read, the socket keeps the per-read wait for the body
            try (Socket s = pair(ss, out -> {
                out.write(ascii("POST /up?x=1 HTTP/1.0\r\nContent-Length: 5\r\n\r\nhello"));
                out.flush();
            })) {
                Http.Req r = Http.read(s, 1000);
                yes("/up".equals(r.path), "an ordinary head is read (" + r.path + ")");
                yes(s.getSoTimeout() == Http.READ_MS, "the body is read with the usual wait per read (" + s.getSoTimeout() + ")");
                byte[] b = new byte[5];
                int n = 0;
                while (n < 5) {
                    int k = r.body.read(b, n, 5 - n);
                    if (k < 0) {
                        break;
                    }
                    n += k;
                }
                yes(n == 5 && "hello".equals(new String(b, StandardCharsets.ISO_8859_1)), "and its body follows");
            }

            // a head that trickles in, a byte every 150 ms: it ends at the deadline, not after hours
            try (Socket s = pair(ss, out -> {
                byte[] head = ascii("GET /status HTTP/1.0\r\nX-Slow: " + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" + "\r\n\r\n");
                for (byte x : head) {
                    out.write(x);
                    out.flush();
                    Thread.sleep(150);
                }
            })) {
                long t0 = System.nanoTime();
                boolean timedOut = false;
                try {
                    Http.read(s, 1000);
                } catch (SocketTimeoutException e) {
                    timedOut = true;
                } catch (java.io.IOException e) {
                    // ended some other way (the client closed): not the deadline
                }
                long ms = (System.nanoTime() - t0) / 1_000_000L;
                yes(timedOut, "a head that trickles in is given up");
                yes(ms >= 900 && ms < 2500, "at its deadline (" + ms + " ms for a 1000 ms deadline)");
            }

            // a client that sends nothing at all: given up at the deadline too (it is shorter than the wait per read here)
            try (Socket s = pair(ss, out -> { })) {
                long t0 = System.nanoTime();
                boolean timedOut = false;
                try {
                    Http.read(s, 1000);
                } catch (SocketTimeoutException e) {
                    timedOut = true;
                } catch (java.io.IOException e) {
                    // ended some other way (the client closed): not the deadline
                }
                long ms = (System.nanoTime() - t0) / 1_000_000L;
                yes(timedOut && ms < 2500, "silence is given up at the deadline (" + ms + " ms)");
            }

            // the deadline is for the head only: a body that comes after it has passed is still read
            try (Socket s = pair(ss, out -> {
                out.write(ascii("POST /up HTTP/1.0\r\nContent-Length: 2\r\n\r\n"));
                out.flush();
                Thread.sleep(1300); // past the head's deadline
                out.write(ascii("ok"));
                out.flush();
            })) {
                Http.Req r = Http.read(s, 1000);
                InputStream in = r.body;
                int a = in.read();
                int b = in.read();
                yes(a == 'o' && b == 'k', "a body that comes after the head's deadline is still read");
                yes(s.getSoTimeout() == Http.READ_MS, "with the usual wait per read (" + s.getSoTimeout() + ")");
            }
        }

        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
