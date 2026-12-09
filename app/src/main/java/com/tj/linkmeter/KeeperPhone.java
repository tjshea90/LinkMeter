package com.tj.linkmeter;

import android.content.Context;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Phone, in the app: keeps the "keeper" (KeeperHelper: a shell-user process that outlives this app, see KeeperRules) running with the
 * pairing tokens of the tablets that may use it, and tells it when the app is stopped on purpose (so it does not start it again by
 * itself, only when the tablet says "restart now"). Needs Shizuku, like the other helpers; without it there is no safety net.
 */
final class KeeperPhone {
    private static volatile String state = "";
    private static boolean running;

    private KeeperPhone() {}

    /** For the status: "on" when the keeper is there, "off" when it could not be started, "" while not tried. */
    static String state() {
        return state;
    }

    /** Starts the keeper (or replaces one that has other tokens or an older version). In the background; tries for about five minutes while Shizuku is not ready. */
    static void ensure(final Context c) {
        final Context app = c.getApplicationContext();
        synchronized (KeeperPhone.class) {
            if (running) {
                return;
            }
            running = true;
        }
        Thread t = new Thread(() -> {
            try {
                for (int i = 0; i < 20; i++) {
                    if (tryOnce(app)) {
                        return;
                    }
                    try {
                        Thread.sleep(15000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            } catch (RuntimeException e) {
                state = "off";
            } finally {
                synchronized (KeeperPhone.class) {
                    running = false;
                }
            }
        }, "linkmeter-keeper-ensure");
        t.setDaemon(true);
        t.start();
    }

    private static boolean tryOnce(Context c) {
        List<String> tokens = new ArrayList<>(Cfg.trusted(c));
        if (tokens.isEmpty()) {
            return true; // no tablet is paired: nothing to guard yet (pairing calls ensure again)
        }
        if (!Priv.ready()) {
            state = "off";
            return false;
        }
        String want = "sig=" + KeeperRules.signature(tokens);
        String now = local("ping");
        if (now != null && now.contains(want)) {
            local("resumed");
            state = "on";
            return true;
        }
        if (now != null) {
            local("quit"); // an older keeper, or one with other tokens
            sleep(500);
        }
        try {
            Collections.sort(tokens);
            // setsid: its own session, so that the end of this app (and of the shell that started it) does not end the keeper
            Priv.run("setsid sh -c '" + Cells.mainCommandExec(c, "keeper " + KeeperHelper.tokenArg(tokens) + " " + c.getPackageName())
                    + "' </dev/null >/dev/null 2>&1 &", 15);
        } catch (IOException e) {
            state = "off";
            return false;
        }
        for (int i = 0; i < 10; i++) {
            sleep(500);
            String r = local("ping");
            if (r != null && r.contains(want)) {
                local("resumed");
                state = "on";
                return true;
            }
        }
        state = "off";
        return false;
    }

    /** The app was stopped on purpose ("paused") or started ("resumed"): in the background, quickly. */
    static void tell(final String word) {
        Thread t = new Thread(() -> local(word), "linkmeter-keeper-tell");
        t.setDaemon(true);
        t.start();
        try {
            t.join(800); // the app may be going away: give it a moment
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** One request to the keeper from this phone's loopback address; null when it does not answer. */
    private static String local(String cmd) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", KeeperRules.PORT), 600);
            s.setSoTimeout(2500);
            OutputStream out = s.getOutputStream();
            out.write((KeeperRules.line("local", cmd) + "\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            return new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
        } catch (IOException e) {
            return null;
        }
    }
}
