package com.tj.linkmeter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import javax.crypto.SecretKey;

/**
 * Both devices, each its own instance, each its own log: the thin {@code VpnService} wrapper around the
 * already-verified {@link ActivityStack} (docs/ACTIVITY_LOG.md, docs/plan/progress/network-activity-log.md "Done
 * so far" point 6). Unlike {@link FastVpn} there is no relay and no "wait for the phone" dependency: this VPN
 * connects every TCP connection straight to its own real destination ({@link #protect}ed, bypassing itself for its
 * own outbound leg, matching {@link ActivityStack.Link}'s own doc comment) and relays all UDP the same way, over
 * whatever network is currently active (Wi-Fi or cellular, no {@code setUnderlyingNetworks} pin), so there is
 * nothing to wait for or retry except Android's own VPN consent and the one-VPN-at-a-time conflict below.
 *
 * <p>THE LOG KEY IS NEVER STORED UNWRAPPED: {@link Cfg#activityWrappedKey} on disk only opens with the user's own
 * password ({@link ActivityCrypto}), so this service can only ever write to the log while it holds that key in
 * memory — handed to {@link #start} at the moment {@link ActivityLogCard} derives it (fresh, or from its own short
 * grace-window cache), never read back out of {@code Cfg} or any other stored place. If this process dies (Android
 * reclaiming memory, not merely {@link #onRevoke}) the key dies with it: {@link #onStartCommand} then finds no
 * resident key and simply stops itself rather than ever running a VPN that cannot write anywhere, or worse,
 * silently resuming capture after a restart with nobody having typed the password. {@link Cfg#activityLogOn}
 * stays true either way (it is the user's choice, not a sign the engine is actually running); the card notices the
 * mismatch and offers to resume with the password again — see its own comment. This is a deliberate difference
 * from {@link FastVpn#resumeIfWanted}, which resumes Fast Wi-Fi by itself: that choice needs no secret Fast Wi-Fi
 * does not already have, so nothing stops it coming back silently; Activity Log's whole point is that nothing
 * about it works without the user's own password, so a cold start asks again rather than guessing.
 *
 * <p>CORRECTION 3 (docs/plan/progress/network-activity-log.md): Android allows only one active VPN at a time, and
 * the tablet's Fast Wi-Fi ({@link FastVpn}) is the other one that might want the slot. {@link #onRevoke} reuses
 * {@link FastRules#afterRevoke}'s own generic decision (a few quiet retries, then ask rather than fight forever) —
 * the process did not die, so the resident key is still here and no password is needed to come back.
 */
public class ActivityVpn extends VpnService {
    static final String START = "com.tj.linkmeter.ACTIVITY_START";
    static final String STOP = "com.tj.linkmeter.ACTIVITY_STOP";
    private static final String CHANNEL = "activity_log";
    private static final int NOTE_ID = 9;
    private static final long RETRY_MS = 10_000L;

    enum State { OFF, WAITING, ON, PERMISSION }

    static final String RECONNECT = "com.tj.linkmeter.ACTIVITY_RECONNECT";
    /** The running VPN leaves LinkMeter's own traffic out; "Block connections without VPN" is on, so it cannot. Written by the service's thread. */
    static volatile boolean skipping, lockdown;

    /** For the card (written by the service's thread). */
    static volatile State state = State.OFF;
    static volatile String detail = "";
    static volatile ActivityStack engine;
    static volatile long onSince;

    /** Handed from {@link #start} to the next {@link #onStartCommand}: the service's own thread picks it up and
     * keeps it in {@link #logKey} for as long as it runs. Never put in the Intent's own extras (those are
     * marshalled even within one process) and never written to {@code Cfg} or any file. */
    private static volatile SecretKey pendingKey;
    /** When {@link #start} was last called (elapsedRealtime; 0: not since this process began), for the card. */
    static volatile long startedAt;

    /** For {@link ActivityService}/{@link ActivityApi}: this device's own log while it is running, so a peer's
     * /activity/log request can be answered — null exactly when this service holds no key (see the class comment),
     * which is also when a peer cannot be answered either, since the key and the password never cross that link. */
    static volatile ActivityLog runningLog;
    /** For {@link ActivityService}: called once after each row is appended, so a peer's long-poll wakes at once. */
    static volatile Runnable onRowAppended;

    private HandlerThread worker;
    private Handler h;
    private ParcelFileDescriptor pfd;
    private AndroidTun tun;
    private SecretKey logKey;
    private ActivityLog log;
    /** Written on the service's thread; volatile because onDestroy (main thread) clears it too. */
    private volatile boolean wanted;

    // ------------------------------------------------------------------------------------------- switching

    /** The file the log for this device lives in; also used by the (not yet built) viewer to open the same file. */
    static File file(Context c) {
        return new File(c.getFilesDir(), "activity_log.bin");
    }

    /** Starts it with the log key just derived from the user's password (the caller has made sure Android's VPN
     * question was answered: {@link VpnService#prepare} gave null). */
    static void start(Context c, SecretKey logKey) {
        pendingKey = logKey;
        startedAt = SystemClock.elapsedRealtime();
        c.startForegroundService(new Intent(c, ActivityVpn.class).setAction(START));
    }

    static void stop(Context c) {
        c.startService(new Intent(c, ActivityVpn.class).setAction(STOP));
    }

    /** Sets the running VPN up again with the current settings (never stop then start: STOP switches the log off). Nothing when none is up. */
    static void reconnect(Context c) {
        if (engine != null) {
            c.startService(new Intent(c, ActivityVpn.class).setAction(RECONNECT));
        }
    }

    /** True when Android lets LinkMeter set up this VPN without asking ({@link VpnService#prepare} gave null). */
    static boolean consent(Context c) {
        try {
            return VpnService.prepare(c) == null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** True once the switch is on (Cfg) but this service holds no key, or not Android's OK (round 76, F9), and so cannot actually be capturing — the
     * card's own cue to offer "resume with your password" rather than claim it is already on. */
    static boolean needsKeyAgain(Context c) {
        return Cfg.activityLogOn(c) && (state == State.OFF || state == State.PERMISSION);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        worker = new HandlerThread("activity-vpn");
        worker.start();
        h = new Handler(worker.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? START : intent.getAction(); // null: Android started it again after it had stopped it
        if (RECONNECT.equals(a)) {
            if (logKey == null) {
                stopSelf();
                return START_NOT_STICKY;
            }
            h.post(() -> {
                if (wanted && engine != null) {
                    tearDown();
                    attempt();
                } else if (!wanted && stopSelfResult(startId)) {
                    stopForeground(true); // switched off just before: that STOP left the ending to this newer command
                }
            });
            return START_STICKY;
        }
        if (STOP.equals(a)) {
            Cfg.setActivityLogOn(this, false);
            h.post(() -> {
                wanted = false;
                ActivityLog l = log;
                down(State.OFF, "");
                if (!Cfg.activityPasswordSet(this)) { // "Turn off and erase": also what a retry wrote just after the card's own erasing
                    if (l != null) {
                        l.closeAndWipe();
                    } else {
                        //noinspection ResultOfMethodCallIgnored
                        file(this).delete();
                    }
                }
                if (stopSelfResult(startId)) { // round 76 (F10): not when it was switched on again meanwhile (that start comes next)
                    stopForeground(true);
                }
            });
            return START_NOT_STICKY;
        }
        boolean asked = intent != null; // start(): startForegroundService, so Android wants startForeground within seconds, whatever follows
        if (asked) {
            // at once, as Fast Wi-Fi does: an early stop below that never called it made Android end the app ("did not then call
            // Service.startForeground()"), e.g. the switch turned off again before this ran
            if (state == State.ON) {
                foreground("Activity Log is on", "LinkMeter is keeping this device's log.");
            } else {
                foreground("Activity Log is starting", "LinkMeter is setting up this device's log.");
            }
        }
        if (!Cfg.activityLogOn(this)) {
            if (asked) {
                stopForeground(true);
            }
            stopSelf(); // switched off meanwhile (or never really wanted: a stray restart): no reason to run
            return START_NOT_STICKY;
        }
        SecretKey k = pendingKey;
        pendingKey = null;
        if (k != null) {
            logKey = k;
        }
        if (logKey == null) {
            // Android restarted this process without anyone supplying the password again: never guess at the key,
            // never run a VPN that cannot write anywhere. The card notices (needsKeyAgain) and offers to resume.
            if (asked) {
                stopForeground(true);
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        h.post(() -> {
            wanted = true;
            attempt();
        });
        return START_STICKY;
    }

    /** Android's revokes lately (elapsedRealtime), newest last; the service's thread only. */
    private final List<Long> revokedAt = new ArrayList<>();

    @Override
    public void onRevoke() {
        // Android took the VPN away: another VPN app (on the tablet, most likely Fast Wi-Fi) became active, or this
        // VPN was switched off in Android's VPN settings. That is not the user switching Activity Log off, so the
        // choice (Cfg.activityLogOn) stays; the process did not die, so logKey is still here and no password is
        // needed to come back (CORRECTION 3).
        h.post(() -> {
            if (!Cfg.activityLogOn(this)) {
                wanted = false;
                down(State.OFF, "");
                stopForeground(true);
                stopSelf();
                return;
            }
            long now = SystemClock.elapsedRealtime();
            revokedAt.add(now);
            while (now - revokedAt.get(0) > FastRules.REVOKE_WINDOW_MS) {
                revokedAt.remove(0);
            }
            boolean kept = consent(this);
            h.removeCallbacks(retry);
            if (FastRules.afterRevoke(kept, revokedAt.size()) == FastRules.Revoke.COME_BACK) {
                down(State.WAITING, "Another app took the VPN; putting the Activity Log back.");
                h.postDelayed(retry, 2000L); // a moment for the other VPN app to settle
            } else {
                down(State.PERMISSION, revokedWords(kept));
            }
        });
    }

    private static String revokedWords(boolean consentKept) {
        if (consentKept) {
            return "Another VPN app (on the tablet, most likely Fast Wi-Fi) keeps taking the VPN away from the "
                    + "Activity Log, so LinkMeter stopped putting it back. Your choice is kept: switch the other one "
                    + "off, then open the Activity Log card again.";
        }
        return "Android turned the Activity Log's VPN off. Your choice is kept: open the Activity Log card again "
                + "and it comes back.";
    }

    @Override
    public void onDestroy() {
        wanted = false;
        logKey = null;
        Handler hh = h;
        if (hh != null) {
            hh.removeCallbacksAndMessages(null);
        }
        tearDown();
        if (state != State.PERMISSION) {
            state = State.OFF;
        }
        engine = null;
        if (worker != null) {
            worker.quitSafely();
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------------------------------- up and down (service thread)

    private final Runnable retry = this::attempt;
    private long retryMs = RETRY_MS;

    private void attempt() {
        h.removeCallbacks(retry);
        if (!wanted) {
            return;
        }
        ActivityStack running = engine;
        if (running != null && running.running() && pfd != null) {
            return; // up already (a second START, or a retry that came late): a second VPN would replace the first and leak it (round 35, LM-02)
        }
        if (!consent(this)) {
            down(State.PERMISSION, "");
            return;
        }
        try {
            up();
            retryMs = RETRY_MS;
        } catch (IOException | RuntimeException e) {
            down(State.WAITING, "Could not start the Activity Log's VPN (" + e.getMessage() + "); trying again.");
            h.postDelayed(retry, retryMs);
            retryMs = Math.min(5 * 60_000L, retryMs * 2);
        }
    }

    private void up() throws IOException {
        final SecretKey key = logKey; // onDestroy (another thread) clears it, perhaps in the middle of this
        if (!wanted || key == null) {
            return;
        }
        if (engine != null || pfd != null) {
            tearDown(); // an engine that ended by itself and was not handled yet: its descriptor and threads go first (round 35, LM-02)
        }
        Builder b = new Builder();
        b.setSession("LinkMeter Activity Log");
        b.setMtu(ActivityStack.MTU);
        b.addAddress(Ip4.str(ActivityStack.VPN_ADDR), ActivityStack.VPN_PREFIX);
        b.addRoute(Ip4.str(ActivityStack.VPN_ADDR & (-1 << (32 - ActivityStack.VPN_PREFIX))), ActivityStack.VPN_PREFIX);
        for (int[] route : FastProto.publicRoutes()) { // all of IPv4 except private/loopback/link-local/multicast
            b.addRoute(Ip4.str(route[0]), route[1]);
        }
        skipping = false;
        lockdown = isLockdownEnabled(); // with it on, a left-out app would get no network at all
        if (Cfg.PHONE.equals(Cfg.mode(this)) && Cfg.activityLogSkipSelf(this) && !lockdown) {
            try {
                b.addDisallowedApplication(getPackageName());
                skipping = true;
            } catch (PackageManager.NameNotFoundException ignored) {
                // our own package: cannot happen
            }
        }
        b.setConfigureIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        ParcelFileDescriptor fd = b.establish();
        if (fd == null) {
            down(State.PERMISSION, "");
            return;
        }
        pfd = fd;
        try {
            tun = new AndroidTun(fd);
        } catch (ErrnoException e) {
            throw new IOException(e.getMessage());
        }
        log = new ActivityLog(new ActivityRecordFile(file(this)), new AesGcmSealer(key));
        runningLog = log;
        engineUpAt = android.os.SystemClock.elapsedRealtime();
        ActivityStack e = new ActivityStack(tun, link, eventsFor(++engineGen), sink);
        engine = e;
        e.start();
        if (!wanted) { // switched off while Android was still setting the VPN up: nothing stays up
            tearDown();
            return;
        }
        onSince = SystemClock.elapsedRealtime();
        state = State.ON;
        detail = "";
        foreground("Activity Log is on", "LinkMeter is keeping this device's log.");
    }

    private void down(State s, String why) {
        tearDown();
        state = s;
        detail = why;
        if (wanted) {
            foreground(s == State.PERMISSION ? "Activity Log needs your OK" : "Activity Log is starting",
                    s == State.PERMISSION && why.isEmpty()
                            ? "Android asks once whether LinkMeter may set up a VPN (that is how the Activity Log watches this "
                                    + "device's own traffic). Nothing leaves this device."
                            : why);
        }
    }

    private void tearDown() {
        if (engine != null && android.os.SystemClock.elapsedRealtime() - engineUpAt >= 60_000L) {
            quickRetryMs = 2000L; // review R6: an engine that ran a minute or more ends a run of quick stops, however it ends
        }
        skipping = false;
        lockdown = false;
        ActivityStack e = engine;
        engine = null;
        AndroidTun t = tun;
        tun = null;
        if (e != null) {
            e.stop();
        }
        if (t != null) {
            t.wake(); // the reader thread leaves its poll
        }
        if (e != null) {
            try {
                e.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (t != null) {
            t.close();
        }
        ParcelFileDescriptor fd = pfd;
        pfd = null;
        if (fd != null) {
            try {
                fd.close(); // the VPN goes away with its descriptor: this device's apps use the network directly again
            } catch (IOException ignored) {
                // closed
            }
        }
        ActivityLog l = log;
        log = null;
        runningLog = null;
        if (l != null) {
            l.close();
        }
    }

    // ------------------------------------------------------------------------------------------- the real internet

    private final ActivityStack.Link link = new ActivityStack.Link() {
        @Override
        public SocketChannel tcp(int destIp, int destPort) throws IOException {
            SocketChannel ch = SocketChannel.open();
            try {
                if (!protect(ch.socket())) {
                    throw new IOException("Android did not let the connection bypass the VPN");
                }
                ch.configureBlocking(false);
                ch.connect(new InetSocketAddress(Ip4.str(destIp), destPort));
            } catch (IOException | RuntimeException e) {
                try {
                    ch.close();
                } catch (IOException ignored) {
                    // closed
                }
                throw e instanceof IOException ? (IOException) e : new IOException(e.getMessage());
            }
            return ch;
        }

        @Override
        public DatagramChannel udp(int destIp, int destPort) throws IOException {
            DatagramChannel ch = DatagramChannel.open();
            try {
                if (!protect(ch.socket())) {
                    throw new IOException("Android did not let the connection bypass the VPN");
                }
                ch.configureBlocking(false);
                ch.connect(new InetSocketAddress(Ip4.str(destIp), destPort));
            } catch (IOException | RuntimeException e) {
                try {
                    ch.close();
                } catch (IOException ignored) {
                    // closed
                }
                throw e instanceof IOException ? (IOException) e : new IOException(e.getMessage());
            }
            return ch;
        }
    };

    /** Which engine is the current one (service thread only): a late "stopped" of an earlier engine must not take down its successor. */
    private int engineGen;
    /** Round 57: when the current engine was started, and the wait before putting back an engine that stopped soon after its start. */
    private long engineUpAt;
    private long quickRetryMs = 2000L;

    private ActivityStack.Events eventsFor(final int g) {
        return () -> h.post(() -> {
            // the engine ended by itself: a VPN without it would swallow every app's traffic, so it goes down too
            if (g == engineGen && pfd != null) {
                tearDown();
                down(State.WAITING, "The Activity Log's engine stopped; putting it back.");
                // round 57: an engine that keeps stopping soon after its start (a fault that does not go away) was put back every 2 s
                // for as long as it lasted, also all night with the screen off (this VPN has no screen gate): it waits longer each time
                // now (2 s, 4 s, ... up to 5 minutes); an engine that ran for a minute or more is put back after 2 s, as before
                long lived = android.os.SystemClock.elapsedRealtime() - engineUpAt;
                long wait;
                if (lived >= 60_000L) {
                    quickRetryMs = 2000L;
                    wait = 2000L;
                } else {
                    wait = quickRetryMs;
                    quickRetryMs = Math.min(5 * 60_000L, quickRetryMs * 2);
                }
                h.postDelayed(retry, wait);
            }
        });
    }

    // ------------------------------------------------------------------------------------------- per-app attribution and the log

    /** Off the engine's own thread, so a slow lookup or disk write never holds up anyone else's connection; still
     * started at once (no delay), since {@link ActivityStack.Sink}'s own doc says the uid lookup is "the caller's
     * job, done right away while it is still fresh". A logging failure here must never take the VPN down (the
     * SAFETY DESIGN is about not breaking traffic, not about never missing a row). Its thread ends after 30 idle seconds
     * (Pools.single): nothing shuts it down, and each new service object made one more that lived as long as the process. */
    private final ExecutorService sinkWorker = Pools.single(r -> {
        Thread t = new Thread(r, "activity-sink");
        t.setDaemon(true);
        return t;
    });

    private final ActivityStack.Sink sink = (localPort, destIp, destPort, host) -> {
        ActivityLog l = log;
        if (l == null) {
            return;
        }
        sinkWorker.execute(() -> {
            String app = appFor(localPort, destIp, destPort);
            try {
                l.append(new ActivityEntry(System.currentTimeMillis(), destPort, app, host));
                Runnable onRow = onRowAppended;
                if (onRow != null) {
                    onRow.run();
                }
            } catch (IOException ignored) {
                // a write failure is a missed row, never a reason to touch the VPN
            }
        });
    };

    /** Which app owns the connection whose first bytes were just sniffed, by its tun-side address (the same
     * VPN_ADDR:localPort -> destIp:destPort the kernel's own conntrack table used when the app opened it): "" when
     * Android cannot say (a system process, package visibility, or the lookup itself failing). */
    private String appFor(int localPort, int destIp, int destPort) {
        try {
            ConnectivityManager c = cm;
            if (c == null) {
                c = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                cm = c;
                vpnAddr = addr(ActivityStack.VPN_ADDR);
            }
            InetSocketAddress local = new InetSocketAddress(vpnAddr, localPort);
            InetSocketAddress remote = new InetSocketAddress(addr(destIp), destPort);
            int uid = c.getConnectionOwnerUid(OsConstants.IPPROTO_TCP, local, remote);
            if (uid < 0) {
                return "";
            }
            long now = SystemClock.elapsedRealtime();
            if (uidLabels.size() >= 64 || now - labelsAt > 10 * 60_000L) {
                uidLabels.clear(); // small, and never old: an app updated or reinstalled under the same uid shows its new name soon
                labelsAt = now;
            }
            String known = uidLabels.get(uid);
            if (known != null) {
                return known;
            }
            PackageManager pm = getPackageManager();
            String[] pkgs = pm.getPackagesForUid(uid);
            if (pkgs == null || pkgs.length == 0) {
                return "";
            }
            String label;
            try {
                ApplicationInfo info = pm.getApplicationInfo(pkgs[0], 0);
                label = pm.getApplicationLabel(info).toString();
            } catch (PackageManager.NameNotFoundException e) {
                return pkgs[0];
            }
            uidLabels.put(uid, label);
            return label;
        } catch (UnknownHostException | RuntimeException e) {
            return "";
        }
    }

    // The lookups above run for every connection on ports 80 and 443 (a page opens dozens): what does not change is kept. The sink's
    // thread only.
    private ConnectivityManager cm;
    private InetAddress vpnAddr;
    private final java.util.HashMap<Integer, String> uidLabels = new java.util.HashMap<>();
    private long labelsAt;

    /** The address of an int, without writing it out and parsing it again. */
    private static InetAddress addr(int ip) throws UnknownHostException {
        return InetAddress.getByAddress(new byte[] {(byte) (ip >>> 24), (byte) (ip >>> 16), (byte) (ip >>> 8), (byte) ip});
    }

    // ------------------------------------------------------------------------------------------- the notification

    private void foreground(String title, String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Activity Log", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        // no "Turn off" button: turning the log off needs its password, which the card in the app asks for (a tap opens the app)
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTE_ID, n);
            }
        } catch (RuntimeException e) {
            // Android refused (round 35, audit G8: a start from the background on Android 12 and newer): never a crash of the app; the
            // VPN may still run, and Android shows its own VPN key icon meanwhile
            android.util.Log.w("LinkMeter", "Activity Log notification refused: " + e);
        }
    }

    // ------------------------------------------------------------------------------------------- the interface

    /** The VPN interface for {@link ActivityStack}: a read that waits in poll() for a packet OR for {@link #wake}
     * (a blocked read of the interface could not be ended otherwise). Deliberately a near-duplicate of
     * {@link FastVpn.AndroidTun} rather than a shared helper: the two VPNs are independent on purpose (CORRECTION
     * 3's own tablet-only VPN-slot conflict is the one place they interact at all, and only through Android). */
    static final class AndroidTun implements ActivityStack.Tun {
        private final FileInputStream in;
        private final FileOutputStream out;
        private final FileDescriptor stopR;
        private final FileDescriptor stopW;
        private final StructPollfd[] fds;
        private volatile boolean closed;

        AndroidTun(ParcelFileDescriptor pfd) throws ErrnoException {
            FileDescriptor fd = pfd.getFileDescriptor();
            in = new FileInputStream(fd);
            out = new FileOutputStream(fd);
            FileDescriptor[] p = Os.pipe();
            stopR = p[0];
            stopW = p[1];
            StructPollfd t = new StructPollfd();
            t.fd = fd;
            t.events = (short) OsConstants.POLLIN;
            StructPollfd s = new StructPollfd();
            s.fd = stopR;
            s.events = (short) OsConstants.POLLIN;
            fds = new StructPollfd[] {t, s};
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            while (!closed) {
                try {
                    Os.poll(fds, -1);
                } catch (ErrnoException e) {
                    if (e.errno == OsConstants.EINTR) {
                        continue;
                    }
                    throw new IOException(e.getMessage());
                }
                if (fds[1].revents != 0 || closed) {
                    return -1;
                }
                int ev = fds[0].revents;
                if ((ev & (OsConstants.POLLERR | OsConstants.POLLNVAL)) != 0) {
                    return -1;
                }
                if ((ev & OsConstants.POLLIN) != 0) {
                    int n = in.read(b, off, len); // non-blocking: 0 when there was nothing after all
                    if (n != 0) {
                        return n;
                    }
                }
            }
            return -1;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
        }

        void wake() {
            closed = true;
            try {
                Os.write(stopW, new byte[] {1}, 0, 1);
            } catch (ErrnoException | IOException ignored) {
                // already closed
            }
        }

        void close() {
            closed = true;
            try {
                Os.close(stopR);
            } catch (ErrnoException ignored) {
                // closed
            }
            try {
                Os.close(stopW);
            } catch (ErrnoException ignored) {
                // closed
            }
        }
    }
}
