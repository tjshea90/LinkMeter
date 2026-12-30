package com.tj.linkmeter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * The always-on part. On the phone it answers the tablet; on the tablet it only
 * runs if file sharing is switched on.
 *
 * Battery notes: no wake lock, no Wi-Fi lock, no timers. The accept thread sleeps
 * in accept() until someone connects, and worker threads exist only while a
 * request is being served (the pool keeps none idle for more than 20 s).
 */
public class SenderService extends Service {
    /** Read by the activity to show running / stopped. */
    static volatile boolean active;
    /** Why the last start did not stay up ("" when it did): the phone's screen says it, so a Start that fails is never silent. */
    static volatile String lastFailure = "";
    /** Phone: while now is before this, a new tablet may pair itself. */
    static volatile long pairUntil;

    private static final String CHANNEL = "sender";
    private static final String ACTION_STOP = "com.tj.linkmeter.STOP";
    private static final String ACTION_RESTORE = "com.tj.linkmeter.RESTORE";

    private volatile boolean running;
    private volatile ServerSocket server;
    private ThreadPoolExecutor pool;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        lastFailure = "";
        HotspotJournal.note("phone app service started");
        try {
            startInForeground();
        } catch (RuntimeException e) {
            // Android refused to make it a foreground service (not allowed to start now, a missing permission): say so, do not die quietly
            lastFailure = "Android would not let it run in the background: " + e;
            active = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_RESTORE.equals(intent.getAction())) {
            final Context app = getApplicationContext();
            new Thread(() -> Notice.post(app, "LinkMeter restore",
                    Actions.restoreAll(app)), "linkmeter-restore").start();
        }
        if (!running) {
            running = true;
            active = true;
            // Two of these are taken for as long as the tablet's Screen tab is open (video and touch), so there is room.
            pool = new ThreadPoolExecutor(0, 16, 20, TimeUnit.SECONDS, new SynchronousQueue<Runnable>(),
                    r -> new Thread(r, "lm-serve")); // named so that "LinkMeter's power use" shows them
            Thread t = new Thread(this::serve, "linkmeter-accept");
            t.start();
            if (Cfg.PHONE.equals(Cfg.mode(this))) {
                // Each part on its own: one that throws (a bug, a phone that refuses something) must not take the others with it, nor
                // crash the service's start, which Android would repeat (sticky) into a crash loop. What failed goes into the journal.
                final Context app = getApplicationContext();
                part("Eco", () -> Eco.onServiceStart(app));
                part("Updater", () -> Updater.cleanup(app));
                part("RemoteProfile", () -> RemoteProfile.recover(app));
                part("KeeperGone", KeeperGone::stopOld); // a keeper process an older version left running (the helper is gone from the app) is told to quit, once
                part("AppDark", () -> AppDark.recover(app)); // a panel left off for an app shown on the tablet is switched on again
                part("AppSession", () -> AppSession.recover(app)); // the phone's density and location, changed for an app shown on the tablet, are put back
                part("MirrorRate", () -> MirrorRate.recover(app)); // round 43: a refresh rate left at 60 Hz by a cut-off screen share is put back
                part("BandLeftover", () -> BandLeftover.undoOnce(app)); // a hotspot an older version left on 5 GHz is put back, once
                part("Guard", () -> Guard.resume(app)); // anything LinkMeter changed and left: watch it again, finish a cut-off radio-off
                part("BootAssist", () -> BootAssist.start(app)); // after a restart: wireless debugging on and the Shizuku notification, if the user switched Boot assist on
                part("Radios", () -> Radios.watch(app)); // hears the hotspot go on and off, for the status
                part("HotspotSaverOff", () -> HotspotSaverOff.onServiceStart(app)); // round 48: Android's Battery saver off while the hotspot is on
                part("Chats", () -> ChatHub.get(app).use()); // round 71: the chats are read from now on (only with Texts switched on)
                part("BtServer", () -> BtServer.start(app)); // the Bluetooth door: the tablet can reach the phone while the hotspot is off
                part("FastRelay", () -> FastRelay.start(app)); // Fast Wi-Fi's relay: sleeps until the paired tablet uses it
                part("FastDirect", () -> FastDirect.resume(app)); // and its own Wi-Fi Direct network, if that mode was on
                part("CallService", () -> CallService.ensure(app)); // calls: hears the phone ring and go off the hook, if the user switched calls on
            }
        }
        // Sticky: if Android ever stops it, it comes back by itself.
        return START_STICKY;
    }

    private static void part(String name, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            HotspotJournal.note(name + " did not start with the service: " + e);
        }
    }

    /** One step of the service's stop: a failure is noted and the next step still runs. */
    private static void stopPart(String name, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            HotspotJournal.note(name + " did not stop with the service: " + e);
        }
    }

    private void startInForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, "LinkMeter", NotificationManager.IMPORTANCE_MIN));
        PendingIntent open = PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(
                this, 1, new Intent(this, SenderService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent restore = PendingIntent.getService(
                this, 2, new Intent(this, SenderService.class).setAction(ACTION_RESTORE),
                PendingIntent.FLAG_IMMUTABLE);
        boolean phone = Cfg.PHONE.equals(Cfg.mode(this));
        Notification.Builder nb = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(phone ? "LinkMeter is ready for the tablet" : "LinkMeter is sharing files")
                .setContentText("Tap to open")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_launcher), "Stop", stop).build());
        if (phone) {
            // One tap from the notification shade puts the phone's network settings back.
            nb.addAction(new Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_launcher), "Restore", restore).build());
        }
        Notification n = nb.build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
    }

    private void serve() {
        ServerSocket ss = null;
        IOException last = null;
        // The port may still be held for a moment by what was running before (a restart of the app, an update): a few tries before giving up
        for (int attempt = 0; attempt < 8 && running && ss == null; attempt++) {
            try {
                ServerSocket t = new ServerSocket();
                t.setReuseAddress(true);
                t.bind(new InetSocketAddress(Cfg.PORT), 8);
                ss = t;
            } catch (IOException e) {
                last = e;
                try {
                    Thread.sleep(500);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (ss == null) {
            lastFailure = "Port " + Cfg.PORT + " is busy or blocked on this phone" + (last == null ? "." : " (" + last.getMessage() + ").");
            active = false;
            running = false;
            stopSelf(); // port busy or blocked: give up cleanly
            return;
        }
        server = ss;
        while (running) {
            try {
                final Socket s = ss.accept();
                if (!PeerRules.local(s.getInetAddress())) {
                    // a caller from outside every local network (the mobile network's side, the internet over IPv6): the tablet never
                    // comes from there, so it is closed before a byte is read and takes no worker (docs/REVIEW_ROUND52.md, F1)
                    OUTSIDE_REFUSED.incrementAndGet();
                    closeQuietly(s);
                    continue;
                }
                try {
                    pool.execute(() -> serveOne(s));
                } catch (RejectedExecutionException busy) {
                    refuseBusy(s); // every worker is busy: say so instead of just hanging up
                }
            } catch (IOException e) {
                if (!running) {
                    break;
                }
                // accept() failing while the server runs (out of file descriptors, a network change) fails again at once: a short
                // pause, so the loop cannot spin the phone's CPU until it passes
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        try {
            ss.close(); // round 76 (F15): a stop while the port was being opened did not know this socket yet, and the port stayed taken
        } catch (IOException ignored) {
            // closed already
        }
    }

    /** Callers refused because they came from outside every local network (PeerRules), since the app started; shown in the status. */
    static final java.util.concurrent.atomic.AtomicInteger OUTSIDE_REFUSED = new java.util.concurrent.atomic.AtomicInteger();

    /** "Busy" answers being written now: each has a thread of its own, so they are few; past that a caller is simply closed. */
    private static final java.util.concurrent.atomic.AtomicInteger BUSY_REPLIES = new java.util.concurrent.atomic.AtomicInteger();
    private static final int BUSY_REPLIES_MAX = 4;

    /**
     * Tells a caller that every worker is busy (it used to be dropped without a word, which looked like a dead phone).
     * Done on a thread of its own so the accept loop never waits. The caller is left to finish sending its request
     * first: closing a socket with unread data resets the connection, and the answer would be lost.
     */
    private static void refuseBusy(final Socket s) {
        if (BUSY_REPLIES.incrementAndGet() > BUSY_REPLIES_MAX) {
            BUSY_REPLIES.decrementAndGet();
            closeQuietly(s); // a flood: no thread per caller (each would live a second and a half or more)
            return;
        }
        Thread t = new Thread(() -> {
            try {
                s.setSoTimeout(1500);
                OutputStream out = new BufferedOutputStream(s.getOutputStream(), 1024);
                Http.err(out, 503, "The phone is busy with other requests. Try again in a moment.");
                out.flush();
                s.shutdownOutput();
                byte[] junk = new byte[512];
                long until = SystemClock.elapsedRealtime() + 1500; // in all, not per read: a caller that trickles cannot keep this thread
                long taken = 0;
                int n;
                while (SystemClock.elapsedRealtime() < until && taken < 64 * 1024 && (n = s.getInputStream().read(junk)) > 0) {
                    taken += n; // the request that will not be served
                }
            } catch (IOException ignored) {
                // the caller is gone, or did not finish within a second and a half
            } finally {
                closeQuietly(s);
                BUSY_REPLIES.decrementAndGet();
            }
        }, "linkmeter-busy");
        t.setDaemon(true);
        try {
            t.start();
        } catch (RuntimeException | OutOfMemoryError e) {
            BUSY_REPLIES.decrementAndGet(); // no thread to be had ("pthread_create failed")
            closeQuietly(s);
        }
    }

    private void serveOne(Socket s) {
        try {
            // Without this, small writes (the 4-byte length in front of a video picture, a short reply) wait for the other side's
            // delayed acknowledgement, up to 40 ms each: lag on the remote screen that no amount of bandwidth cures.
            s.setTcpNoDelay(true);
            Http.Req r = Http.read(s);
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), 16 * 1024);
            try {
                Api.handle(getApplicationContext(), r, out);
            } catch (RuntimeException e) {
                Http.err(out, 500, String.valueOf(e));
            }
            out.flush();
        } catch (IOException | RuntimeException ignored) {
            // The other side went away or sent something odd. Nothing to do. (RuntimeException too: an exception that escapes a
            // worker thread would end the whole app, and what a stranger on the hotspot sends must never be able to do that.)
        } finally {
            closeQuietly(s);
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // already closed
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        active = false;
        ServerSocket ss = server;
        if (ss != null) {
            try {
                ss.close(); // wakes the accept thread so it can exit
            } catch (IOException ignored) {
                // already closed
            }
        }
        if (pool != null) {
            pool.shutdownNow();
        }
        // each step on its own (round 35, audit G5): one that throws no longer skips the ones after it (a wake lock, a port, the Wi-Fi
        // Direct group or an alarm would outlive the service)
        final Context app = getApplicationContext();
        stopPart("the open streams", () -> StreamGuard.releaseAll("the phone's service was stopped")); // an open video / sound / touch line must not run on, nor keep its screen lock renewed
        stopPart("Calls", CallService::sleep); // Calls' receivers and the headset's Bluetooth listeners go with the service (a later start brings them back)
        stopPart("Texts", SmsService::sleep); // Texts' database and contact observers and their thread too (the next request brings them back)
        stopPart("the chats' listener", () -> { // round 58 (audit P6): the notification listener lets go with the service too
            ChatHub h = ChatHub.peek();
            if (h != null) {
                h.release();
            }
        });
        stopPart("the Bluetooth door", BtServer::stop);
        stopPart("the Fast Wi-Fi relay", FastRelay::stop); // its port and its wake lock go with the service
        stopPart("Fast Wi-Fi's own network", () -> FastDirect.pause(app)); // and its Wi-Fi Direct network (the mode stays on: the next start makes it again)
        stopPart("the boot helper", BootAssist::stop); // it listens for Wi-Fi networks and for Shizuku: not once the service is stopped (the next start brings it back)
        stopPart("the radio watch", () -> Radios.unwatch(app));
        stopPart("the battery saver", () -> Eco.onServiceStop(app)); // no alarm and no screen receiver of the battery saver may outlive the service
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
