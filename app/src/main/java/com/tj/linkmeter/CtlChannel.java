package com.tj.linkmeter;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Tablet side: one long connection to the phone that carries touch events as they happen. */
final class CtlChannel {
    private final Client.Stream st;
    private final OutputStream out;
    private final ScheduledExecutorService ex = Executors.newSingleThreadScheduledExecutor();
    private volatile boolean dead;
    /** Guards moveSlot and the order lines are queued in. */
    private final Object lock = new Object();
    /** The holder of the move line queued and not yet written (null: none): a newer move replaces its text instead of queueing behind it. */
    private String[] moveSlot;

    private CtlChannel(Client.Stream s) throws IOException {
        st = s;
        out = s.sock.getOutputStream();
        // A short line now and then: the phone ignores it, but it tells the phone this tablet is still
        // there (the phone drops a silent connection after a few minutes) and shows us a dead link early.
        ex.scheduleAtFixedRate(() -> write("p"), 60, 60, TimeUnit.SECONDS);
    }

    /** Connects. Throws if the phone's touch helper can't start (the caller then uses slower taps). */
    static CtlChannel open(String host, String token) throws IOException {
        return open(host, token, false);
    }

    /** With forApp, the touches go to the display of the app shown to the tablet (and nowhere while there is none). */
    static CtlChannel open(String host, String token, boolean forApp) throws IOException {
        Client.Stream s = Client.get(host, forApp ? "/screen/ctl?app=1" : "/screen/ctl", token, 3000, 20000);
        if (s.code != 200) {
            StringBuilder sb = new StringBuilder();
            try {
                byte[] b = new byte[512];
                int n = s.in.read(b);
                if (n > 0) {
                    sb.append(new String(b, 0, n, StandardCharsets.UTF_8));
                }
            } catch (IOException ignored) {
                // no message
            }
            s.close();
            String text = sb.toString();
            try {
                text = new org.json.JSONObject(text).optString("err", text); // the phone's reason, without the JSON
            } catch (org.json.JSONException plain) {
                // not JSON: show it as it came
            }
            throw new IOException(text.isEmpty() ? "error " + s.code : text);
        }
        try {
            s.sock.setSoTimeout(0);
        } catch (java.net.SocketException ignored) {
            // keep the old timeout
        }
        try {
            // touch lines are a few bytes each and every millisecond counts: Wi-Fi's "voice" class (WMM), ahead of the video class the
            // rest of the tablet's requests use (round 35); ignored where unsupported
            s.sock.setTrafficClass(0xB8);
        } catch (java.net.SocketException ignored) {
            // the video class stays
        }
        return new CtlChannel(s);
    }

    boolean isDead() {
        return dead;
    }

    /** Gets the lines the phone sends back on this connection (round 38: RemoteKeyboard's "ime ..." lines). */
    interface Lines {
        /** One line, on the channel's reader thread. */
        void line(String line);
    }

    private volatile boolean listening;

    /**
     * Asks the phone for the keyboard lines (RemoteField.HELLO; an older phone ignores it and never writes) and reads them on a thread of
     * its own until the channel closes. Once per channel.
     */
    void listen(final Lines l) {
        if (listening || dead) {
            return;
        }
        listening = true;
        send(RemoteField.HELLO);
        Thread t = new Thread(() -> {
            try {
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(st.in, StandardCharsets.US_ASCII));
                String line;
                while (!dead && (line = br.readLine()) != null) {
                    if (line.length() <= 200) {
                        l.line(line);
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // closed: the owner makes a new channel
            }
            lost(); // audit 2026-12-13 (11): the phone ended the line: this channel is dead now (isDead()), not only after a failed write
        }, "linkmeter-ctl-lines");
        t.setDaemon(true);
        t.start();
    }

    private void write(String line) {
        try {
            out.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
        } catch (IOException e) {
            lost(); // dead: its thread and its socket go now (it used to wait for its owner to notice, which some never did)
        }
    }

    /** Round 39: does the phone's touch line understand this (X-Caps)? "se": Shift+Enter, "k 66 s". An older phone says nothing. */
    boolean can(String cap) {
        return TypingMirror.hasCap(st.caps, cap);
    }

    /**
     * Queues one line ("d x y", "m x y", "u x y" or "k code"). Never blocks the caller.
     *
     * Moves are merged while they wait (round 35): when the link stalls for a moment, the moves made meanwhile used to queue up and then
     * reach the phone all at once, which injected them in a few milliseconds (a fling the finger never made, and the picture behind by
     * the whole backlog). Now a move still waiting is given the newest place instead; any other line (a press, a lift, a key) seals it,
     * so the order of presses, moves and lifts never changes and the last place before a lift is always sent. A link that keeps up sees
     * no difference: each move is written before the next one comes.
     */
    void send(String asked) {
        if (dead) {
            return;
        }
        // A new tablet with an older phone: the older phone drops a line it does not know, so a line break goes as the plain Enter it
        // always was (round 38 behaviour) rather than as nothing. Neither end has to be updated first.
        final String line = TypingMirror.forPhone(asked, st.caps);
        try {
            synchronized (lock) {
                if (line.startsWith("m ")) {
                    if (moveSlot != null) {
                        moveSlot[0] = line;
                        return;
                    }
                    final String[] slot = {line};
                    moveSlot = slot;
                    ex.execute(() -> {
                        String l;
                        synchronized (lock) {
                            l = slot[0];
                            if (moveSlot == slot) {
                                moveSlot = null;
                            }
                        }
                        write(l);
                    });
                    return;
                }
                moveSlot = null; // a move waiting is written before this line, with the place it has now; later moves queue after it
                ex.execute(() -> write(line));
            }
        } catch (java.util.concurrent.RejectedExecutionException closed) {
            // closed a moment ago, on another thread: the line is lost with the channel, as it would have been
        }
    }

    /** Run once, on any thread, when the line ends by itself (never after the owner's own {@link #close}). Null: nobody wants to know. */
    private Runnable onLost;
    private boolean closed;

    /** Round 74: r is run when the phone or the Wi-Fi ends this line, so its owner can bring it back before the next touch needs it. */
    void whenLost(Runnable r) {
        boolean already;
        synchronized (this) {
            already = closed;
            onLost = already ? null : r;
        }
        if (already) {
            r.run(); // it ended in the moment between
        }
    }

    private void lost() {
        Runnable r;
        synchronized (this) {
            r = onLost;
            onLost = null;
            closed = true;
        }
        end();
        if (r != null) {
            r.run();
        }
    }

    void close() {
        synchronized (this) {
            onLost = null;
            closed = true;
        }
        end();
    }

    private void end() {
        dead = true;
        ex.shutdownNow();
        st.close();
    }
}
