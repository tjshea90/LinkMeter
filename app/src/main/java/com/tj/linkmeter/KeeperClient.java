package com.tj.linkmeter;

import android.content.Context;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Tablet: talks to the phone's keeper (KeeperRules, KeeperHelper) over the hotspot, to see whether the phone's app is running and to
 * start it again when it is not. Used by Settings (two buttons) and, by itself, when the phone's app refuses a connection although the
 * phone answered a little while ago (a "connection refused" means the phone is there and the app is not): see {@link #onRefused}.
 */
final class KeeperClient {
    private static final Object LOCK = new Object();
    private static long lastSeenAt;
    private static long lastTryAt;
    private static boolean busy;
    private static volatile String lastResult = "";

    private KeeperClient() {}

    /** The phone's app answered over the hotspot just now. */
    static void sawPhone() {
        synchronized (LOCK) {
            lastSeenAt = SystemClock.elapsedRealtime();
        }
    }

    static boolean auto(Context c) {
        return Cfg.getBool(c, "keeperAuto", true);
    }

    static void setAuto(Context c, boolean on) {
        Cfg.setBool(c, "keeperAuto", on);
    }

    /** What the last attempt said (also the automatic ones), "" when there was none. */
    static String lastResult() {
        return lastResult;
    }

    /** One request to the keeper, answered as a line ("OK ..." / "ERR ..."). Blocks: not on the main thread. */
    static String ask(Context c, String cmd, int readMs) {
        String host = Net.phoneHost(c);
        if (host.isEmpty()) {
            return "ERR the tablet is not on the phone's hotspot";
        }
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, KeeperRules.PORT), 2500);
            s.setSoTimeout(readMs);
            OutputStream out = s.getOutputStream();
            out.write((KeeperRules.line(Cfg.token(c), cmd) + "\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
            return r == null ? "ERR no answer" : r;
        } catch (java.net.ConnectException e) {
            return "ERR the phone has no safety net running (it needs Shizuku on the phone, and LinkMeter must have run there once since the phone started)";
        } catch (java.net.SocketTimeoutException e) {
            return "ERR the phone's safety net did not answer in time";
        } catch (IOException e) {
            return "ERR " + e.getMessage();
        }
    }

    /** Settings: "Check" (the phone's app is running or not) or "Restart" (force: even when it was stopped on the phone on purpose). */
    static String restartNow(Context c, boolean force) {
        String r = KeeperRules.words(ask(c, force ? "restart-force" : "restart", 40_000));
        lastResult = r;
        return r;
    }

    static String check(Context c) {
        return KeeperRules.words(ask(c, "ping", 5_000));
    }

    /**
     * The hotspot route was refused although the phone is on the network: the app on the phone is not running. Asks the keeper to start it,
     * in the background, if the setting is on, the phone answered in the last minutes and nothing was tried in the last minute.
     */
    static void onRefused(final Context c) {
        final Context app = c.getApplicationContext();
        synchronized (LOCK) {
            long now = SystemClock.elapsedRealtime();
            if (busy || !KeeperRules.autoRestart(auto(app), true, now, lastSeenAt, lastTryAt)) {
                return;
            }
            busy = true;
            lastTryAt = now;
        }
        Thread t = new Thread(() -> {
            try {
                String r = KeeperRules.words(ask(app, "restart", 40_000));
                lastResult = "By itself, " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(new java.util.Date()) + ": " + r;
                Notice.post(app, "LinkMeter on the phone", r);
                synchronized (LOCK) {
                    if (r.startsWith("LinkMeter was started") || r.startsWith("LinkMeter is already")) {
                        lastSeenAt = SystemClock.elapsedRealtime();
                    }
                }
            } catch (RuntimeException e) {
                lastResult = "By itself: " + e;
            } finally {
                synchronized (LOCK) {
                    busy = false;
                }
            }
        }, "linkmeter-keeper-auto");
        t.setDaemon(true);
        t.start();
    }
}
