package com.tj.linkmeter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * NOT part of the normal app: started by {@link ShellMain} ("keeper TOKENS PACKAGE") as the shell user, detached from the app with
 * setsid, so it outlives it. It only waits for one-line requests on {@link KeeperRules#PORT} (see KeeperRules) and can do exactly
 * three things: say whether the app answers, start the app's service again, and (from the app itself, on the phone's loopback
 * address) be told "paused" (the app was stopped on purpose), "resumed" or "quit". It never reads the app's data and runs no
 * command that a request can shape: the two start commands are fixed (Menus).
 */
final class KeeperHelper {
    private static final Object RESTART = new Object();
    private static volatile boolean paused;
    private static Set<String> tokens;
    private static String sig;
    private static String pkg;

    private KeeperHelper() {}

    /** Never returns unless the port could not be taken (then it says why). */
    static String run(String tokenArg, String packageName) {
        tokens = new HashSet<>(Arrays.asList(tokenArg.split(",")));
        tokens.remove("");
        sig = KeeperRules.signature(tokens);
        pkg = packageName;
        ServerSocket ss;
        try {
            ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(KeeperRules.PORT));
        } catch (IOException e) {
            return "ERR keeper port " + KeeperRules.PORT + ": " + e.getMessage();
        }
        while (true) {
            try {
                final Socket s = ss.accept();
                Thread t = new Thread(() -> handle(s), "linkmeter-keeper-one");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException ie) {
                    return "ERR interrupted";
                }
            }
        }
    }

    private static void handle(Socket s) {
        try {
            s.setSoTimeout(3000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1), 256);
            String line = in.readLine();
            String reply;
            boolean quit = false;
            KeeperRules.Req q = KeeperRules.parse(line);
            if (q == null) {
                reply = "ERR not a request";
            } else if (q.local()) {
                if (!s.getInetAddress().isLoopbackAddress()) {
                    reply = "ERR local only";
                } else if (q.cmd.equals("quit")) {
                    reply = "OK bye";
                    quit = true;
                } else if (q.cmd.equals("paused") || q.cmd.equals("resumed")) {
                    paused = q.cmd.equals("paused");
                    reply = "OK";
                } else if (q.cmd.equals("ping")) {
                    reply = "OK keeper sig=" + sig + " app=" + (appUp() ? "up" : "down") + " paused=" + (paused ? 1 : 0);
                } else {
                    reply = "ERR unknown";
                }
            } else if (!KeeperRules.paired(q.token, tokens)) {
                reply = "ERR this tablet is not paired with the phone's safety net";
            } else if (q.cmd.equals("ping")) {
                reply = "OK The phone's safety net answers; LinkMeter on the phone is " + (appUp() ? "running" : "not running")
                        + (paused && !appUp() ? " (it was stopped on the phone on purpose)" : "") + ".";
            } else if (q.cmd.equals("restart") || q.cmd.equals("restart-force")) {
                reply = restart(q.cmd.equals("restart-force"));
            } else {
                reply = "ERR unknown";
            }
            OutputStream out = s.getOutputStream();
            out.write((reply + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            if (quit) {
                System.exit(0);
            }
        } catch (IOException | RuntimeException ignored) {
            // the other side went away
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
                // closed
            }
        }
    }

    /** Does the app's own server accept a connection on the phone itself? */
    private static boolean appUp() {
        try (Socket t = new Socket()) {
            t.connect(new InetSocketAddress("127.0.0.1", Cfg.PORT), 600);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean waitUp(int seconds) {
        long end = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < end) {
            if (appUp()) {
                return true;
            }
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                return false;
            }
        }
        return appUp();
    }

    private static String restart(boolean force) {
        synchronized (RESTART) {
            if (appUp()) {
                return "OK LinkMeter is already running on the phone.";
            }
            if (paused && !force) {
                return "ERR LinkMeter was stopped on the phone on purpose. Use \"Restart now\" to start it anyway.";
            }
            String first = exec(Menus.serviceStartCommand(pkg), 15);
            if (waitUp(8)) {
                return "OK LinkMeter was started again on the phone.";
            }
            // Android may refuse a service started from the background: open the app once, which starts it from the screen
            String second = exec(Menus.activityStartCommand(pkg), 15);
            if (waitUp(12)) {
                return "OK LinkMeter was started again on the phone (its screen was opened for it).";
            }
            return "ERR The phone's safety net tried twice, and LinkMeter did not start. " + clip(first) + " / " + clip(second);
        }
    }

    private static String clip(String s) {
        String t = s.replace('\n', ' ').trim();
        return t.length() > 120 ? t.substring(0, 120) : t;
    }

    private static String exec(String cmd, int seconds) {
        try {
            Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            try (InputStream in = p.getInputStream()) {
                byte[] b = new byte[512];
                int n;
                long end = System.currentTimeMillis() + seconds * 1000L;
                while (System.currentTimeMillis() < end && (n = in.read(b)) > 0) {
                    if (sb.length() < 600) {
                        sb.append(new String(b, 0, n, StandardCharsets.UTF_8));
                    }
                }
            }
            p.waitFor(2, TimeUnit.SECONDS);
            p.destroy();
            return sb.toString();
        } catch (IOException e) {
            return "could not run: " + e.getMessage();
        } catch (InterruptedException e) {
            return "interrupted";
        }
    }

    /** For KeeperPhone (the app): the tokens as the command line carries them. */
    static String tokenArg(List<String> t) {
        return String.join(",", t);
    }
}
