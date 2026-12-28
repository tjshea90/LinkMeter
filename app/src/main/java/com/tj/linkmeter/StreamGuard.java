package com.tj.linkmeter;

import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.FileDescriptor;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Phone only. Makes sure a video, sound or touch connection of the tablet (and what the phone holds for it) cannot outlive the tablet. See
 * {@link GuardRules} for why. Three layers, each enough for most cases and all of them together for the rest:
 * 1. TCP keep-alive and a TCP user timeout on the socket ({@link #arm}): the phone's own network stack notices a tablet that stopped
 *    answering within about a minute and fails the blocked read or write, which ends the stream's threads and runs their cleanup.
 * 2. A watcher thread, alive only while a connection is open ({@link GuardRules#tick}): closes every connection when the tablet has been
 *    silent for {@link GuardRules#LEASE_MS} (it works even if the socket options were refused).
 * 3. Wake locks taken through {@link #holdScreen} are leases of {@link GuardRules#LOCK_MS} that the watcher renews while the tablet is
 *    there; if the watcher itself were ever gone they lapse by themselves.
 */
final class StreamGuard {
    private static final Object LOCK = new Object();
    private static final Set<Socket> SOCKETS = new HashSet<>();
    private static final Set<PowerManager.WakeLock> LOCKS = new HashSet<>();
    private static Thread watcher;

    private StreamGuard() {}

    /** A stream connection begins: its socket is checked by TCP and by the watcher until {@link #close}. */
    static void open(Socket s) {
        if (s == null) {
            return;
        }
        arm(s);
        synchronized (LOCK) {
            SOCKETS.add(s);
            if (watcher == null) {
                Thread t = new Thread(StreamGuard::watch, "linkmeter-stream-guard");
                t.setDaemon(true);
                watcher = t;
                t.start();
            }
        }
    }

    static void close(Socket s) {
        synchronized (LOCK) {
            SOCKETS.remove(s);
        }
    }

    /** A dimmed screen lock that lasts as long as the stream does, as a short lease the watcher keeps renewing. Null when the phone refuses it. */
    static PowerManager.WakeLock holdScreen(Context c, String tag) {
        try {
            PowerManager pm = (PowerManager) c.getApplicationContext().getSystemService(Context.POWER_SERVICE);
            PowerManager.WakeLock w = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, tag);
            w.setReferenceCounted(false);
            w.acquire(GuardRules.LOCK_MS);
            synchronized (LOCK) {
                LOCKS.add(w);
            }
            return w;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static void release(PowerManager.WakeLock w) {
        if (w == null) {
            return;
        }
        synchronized (LOCK) {
            LOCKS.remove(w);
        }
        try {
            if (w.isHeld()) {
                w.release();
            }
        } catch (RuntimeException ignored) {
            // already let go
        }
    }

    /**
     * The tablet asked the phone to rest (Hotspot off, deep or plain, Standby: also the Launcher's "pocket return"): nothing it streams is wanted
     * any more, and the tablet's own Wi-Fi is about to go off WITHOUT closing its connections (which is exactly how a stream used to be left
     * open on the phone for hours). Closes every connection, which runs each stream's own cleanup (the screen, the panel, the app's display, the
     * location and text size), and lets go of the wake locks at once.
     */
    static int releaseAll() {
        return releaseAll("the tablet asked the phone to rest");
    }

    static int releaseAll(String why) {
        List<Socket> doomed;
        synchronized (LOCK) {
            doomed = new ArrayList<>(SOCKETS);
            SOCKETS.clear();
            letGoAll();
        }
        Screen.nothingMayWait(why); // round 74: nor does an app wait for the tablet then
        if (!doomed.isEmpty()) {
            HotspotJournal.note(why + ": " + doomed.size() + " stream(s) closed");
        }
        for (Socket s : doomed) {
            try {
                s.close();
            } catch (IOException ignored) {
                // closed
            }
        }
        return doomed.size();
    }

    /**
     * Lets go of every screen lock AND forgets it (LOCK held): a lock only released stayed in the set, so the watcher's next renewal (the
     * tablet still counts as present for a while after it asked the phone to rest) took it again and kept the screen awake until the
     * stream's own cleanup came round. A stream's later {@link #release} of a forgotten lock does nothing harmful.
     */
    private static void letGoAll() {
        for (PowerManager.WakeLock w : LOCKS) {
            try {
                if (w.isHeld()) {
                    w.release();
                }
            } catch (RuntimeException ignored) {
                // already let go
            }
        }
        LOCKS.clear();
    }

    /** What is held for the tablet right now, in words ("" = nothing), for the line "what LinkMeter holds on the phone". */
    static String holding() {
        synchronized (LOCK) {
            if (SOCKETS.isEmpty() && LOCKS.isEmpty()) {
                return "";
            }
            return SOCKETS.size() + " open video/sound/touch connection(s), " + LOCKS.size() + " screen lock(s) kept awake";
        }
    }

    private static void watch() {
        while (true) {
            try {
                Thread.sleep(GuardRules.TICK_MS);
            } catch (InterruptedException e) {
                synchronized (LOCK) {
                    if (watcher == Thread.currentThread()) {
                        watcher = null; // a watcher that ends must say so, or no next stream would ever start a new one
                    }
                }
                return;
            }
            List<Socket> doomed = null;
            synchronized (LOCK) {
                GuardRules.Do d = GuardRules.tick(SOCKETS.size(), Presence.idleMs());
                if (d == GuardRules.Do.END) {
                    watcher = null;
                    return;
                }
                if (d == GuardRules.Do.RENEW) {
                    for (PowerManager.WakeLock w : LOCKS) {
                        try {
                            w.acquire(GuardRules.LOCK_MS);
                        } catch (RuntimeException ignored) {
                            // gone
                        }
                    }
                } else {
                    doomed = new ArrayList<>(SOCKETS);
                    SOCKETS.clear();
                    letGoAll(); // the tablet is gone: nothing renews them, and the streams' own cleanup lets go too
                }
            }
            if (doomed != null) {
                HotspotJournal.note("tablet silent for " + GuardRules.LEASE_MS / 1000 + " s: " + doomed.size() + " stream(s) closed");
                for (Socket s : doomed) {
                    try {
                        s.close(); // a thread blocked reading or writing it fails now, and its cleanup runs
                    } catch (IOException ignored) {
                        // closed
                    }
                }
            }
        }
    }

    // Linux numbers (the same on every Android kernel); android.system.OsConstants does not list them before Android 14.
    private static final int TCP_KEEPIDLE = 4;
    private static final int TCP_KEEPINTVL = 5;
    private static final int TCP_KEEPCNT = 6;
    private static final int TCP_USER_TIMEOUT = 18;

    /**
     * The phone's network stack checks the connection itself: probes after 20 s of quiet, three of them 10 s apart, and a hard limit of 45 s
     * for data that the tablet does not acknowledge. A refused option is ignored (the watcher is the second layer).
     */
    private static void arm(Socket s) {
        try {
            s.setKeepAlive(true);
        } catch (IOException | RuntimeException ignored) {
            // the watcher still looks
        }
        ParcelFileDescriptor pfd = null;
        try {
            pfd = ParcelFileDescriptor.fromSocket(s); // a duplicate of the same socket: options set on it are the socket's own
            if (pfd == null) {
                return;
            }
            FileDescriptor fd = pfd.getFileDescriptor();
            Os.setsockoptInt(fd, OsConstants.IPPROTO_TCP, TCP_KEEPIDLE, 20);
            Os.setsockoptInt(fd, OsConstants.IPPROTO_TCP, TCP_KEEPINTVL, 10);
            Os.setsockoptInt(fd, OsConstants.IPPROTO_TCP, TCP_KEEPCNT, 3);
            Os.setsockoptInt(fd, OsConstants.IPPROTO_TCP, TCP_USER_TIMEOUT, 45_000);
        } catch (ErrnoException | RuntimeException ignored) {
            // this kernel or this socket does not take it
        } finally {
            if (pfd != null) {
                try {
                    pfd.close();
                } catch (IOException ignored) {
                    // closed
                }
            }
        }
    }
}
