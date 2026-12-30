package com.tj.linkmeter;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Phone only. Fast Wi-Fi without the hotspot (stage 2, docs/FAST_WIFI.md): the phone's hotspot goes off and a Wi-Fi Direct group takes
 * its place, a Wi-Fi network named {@link #NAME} on 2.4 GHz with a fixed password, which the tablet joins like any Wi-Fi network (as
 * NetShare does). Android serves such a group "local only": addresses, but no forwarding to the internet and no tethering at all, so
 * the tablet's internet can only go through LinkMeter's relay ({@link FastRelay}), which is the point.
 *
 * The mode is remembered ({@link Cfg#fastDirect}): the group is made again after a restart of the service, and again if Android takes
 * it away while the mode is on (a few seconds later, a few times). Every hotspot button ends the mode first ({@link #end}).
 */
final class FastDirect {
    private FastDirect() {}

    /** The network's name: Android wants "DIRECT-" and two characters in front. */
    static final String NAME = FastRules.FAST_NET;
    static final String NEARBY = "android.permission.NEARBY_WIFI_DEVICES";

    private static HandlerThread thread;
    private static Handler h;
    private static volatile WifiP2pManager p2p;
    private static volatile WifiP2pManager.Channel channel;
    private static BroadcastReceiver watcher;
    /** The group is up now (as Android last said). */
    static volatile boolean up;
    /** What the last try said, for the status and the phone's screen. */
    static volatile String last = "";
    private static volatile int againTries;
    /** The service has stopped (see {@link #pause}): nothing makes the group again until it starts (resume) or the mode is switched on. */
    private static volatile boolean paused;
    /**
     * One change of the group at a time (round 35, audits LM-03 / G4): on, end, resume, pause and a remake after Android ended the group
     * each take it. Before, a remake or a resume still making the group when the mode was switched off (or the service stopped) finished
     * after the removal and left a group up, with its receiver, while the hotspot came back; and two of them at once removed each other's.
     */
    private static final Object OPS = new Object();
    /** Bumped by on, end, resume and pause, BEFORE they wait for OPS: work planned before it (a remake, a resume, a pause's removal) is dropped. */
    private static final java.util.concurrent.atomic.AtomicInteger GEN = new java.util.concurrent.atomic.AtomicInteger();

    /** The group's password: made once, kept, so the tablet saves the network once. */
    static String password(Context c) {
        String p = Cfg.getStr(c, "fastDirectPass", "");
        if (p.length() < 12) {
            String abc = "abcdefghjkmnpqrstuvwxyz23456789";
            SecureRandom r = new SecureRandom();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                sb.append(abc.charAt(r.nextInt(abc.length())));
            }
            p = sb.toString();
            Cfg.setStr(c, "fastDirectPass", p);
        }
        return p;
    }

    // ------------------------------------------------------------------------------------------- the actions (worker threads)

    /** fast_direct_on: the hotspot off, the phone's Wi-Fi on, the group up. Takes up to half a minute; says what happened. */
    static String on(Context c) throws IOException {
        int g = GEN.incrementAndGet();
        Cfg.setFastDirect(c, true);
        paused = false;
        synchronized (OPS) {
            return onLocked(c, g);
        }
    }

    private static String onLocked(Context c, int g) throws IOException {
        if (g != GEN.get() || !Cfg.fastDirect(c)) {
            // switched off (end), or the service stopped (pause) while this waited for a remake or a resume to finish (round 36, audit Mica R4:
            // the removal could take OPS first, and this then made a group nobody watched, with the mode off)
            throw new Actions.NotDone("Fast Wi-Fi without the hotspot was switched off (or the phone's service stopped) while it was "
                    + "starting; nothing was changed.");
        }
        againTries = 0;
        final Boolean hotspotState = Radios.hotspot(c);
        final boolean hotspotWas = Boolean.TRUE.equals(hotspotState); // only a hotspot known to be on is switched back on by a rollback
        if (!Boolean.FALSE.equals(hotspotState)) {
            // on, or the phone does not say: stopping an hotspot that is off does no harm, one that is left on makes the group "busy".
            // The direct way only: the airplane-mode way would take mobile data away for a moment.
            Cells.shellMain(c, "hotspot-stop");
            Radios.waitHotspot(c, false, 6000);
        }
        if (!Radios.wifiOn(c)) {
            Priv.run("cmd wifi set-wifi-enabled enabled 2>&1 || svc wifi enable 2>&1", 20);
            if (!Radios.waitWifi(c, true, 8000)) {
                throw new Actions.NotDone("Fast Wi-Fi without the hotspot needs the phone's Wi-Fi on, and it did not come on"
                        + (Priv.ready() ? "." : " (Shizuku is not running).") + rollback(c, g, hotspotWas));
            }
        }
        allow(c);
        String err = start(c, 20_000L);
        if (err != null) {
            throw new Actions.NotDone("The phone's Wi-Fi Direct network did not start: " + err + rollback(c, g, hotspotWas));
        }
        if (paused || g != GEN.get()) {
            remove(5000L); // switched off or stopped while the group was being made (as resume does)
            throw new Actions.NotDone("Fast Wi-Fi without the hotspot was switched off (or the phone's service stopped) while it was "
                    + "starting; the network was taken down again.");
        }
        watch(c, g);
        return "Fast Wi-Fi now has its own Wi-Fi network on the phone (" + NAME + ", 2.4 GHz), and the hotspot is off. The tablet joins "
                + "it by itself.";
    }

    /**
     * Audit 2026-12-13 (8): the switch failed after the hotspot was stopped: the mode goes off again (the saved setting would say "on" with
     * nothing running) and a hotspot that was on comes back, best effort. Returns the sentence to add to the reason. Nothing is done when
     * another call took over meanwhile (the mode was switched off or on again: that call decides).
     */
    private static String rollback(Context c, int g, boolean hotspotWas) {
        if (g != GEN.get()) {
            return "";
        }
        Cfg.setFastDirect(c, false);
        remove(5000L); // a group whose answer came late (start timed out) must not appear next to the hotspot (end() sees the mode off now)
        if (!hotspotWas) {
            return " Fast Wi-Fi without the hotspot is off again.";
        }
        try {
            Actions.perform(c, "hotspot_on", false);
            return " The hotspot was switched back on.";
        } catch (IOException | RuntimeException e) {
            return " The hotspot could not be switched back on: " + e.getMessage();
        }
    }

    /** fast_direct_off: the group goes, then the hotspot comes back (as Home's Hotspot on does it). */
    static String off(Context c) throws IOException {
        end(c);
        return Actions.perform(c, "hotspot_on", false);
    }

    /** Every hotspot button (on, off, deep, Standby) ends the mode first, so the hotspot buttons always mean the normal hotspot. */
    static void end(Context c) {
        boolean was = Cfg.fastDirect(c) || up;
        GEN.incrementAndGet();
        Cfg.setFastDirect(c, false);
        if (was) {
            unwatch(c);
            synchronized (OPS) { // after a remake or a resume that is still making the group: it is removed after it, not before
                unwatch(c);
                remove(5000L);
            }
        }
    }

    /** At service start: the group comes back if the mode was on (the hotspot is not touched here). */
    static void resume(final Context c) {
        if (!Cfg.fastDirect(c)) {
            return;
        }
        paused = false;
        final int g = GEN.incrementAndGet();
        againTries = 0;
        new Thread(() -> {
            synchronized (OPS) {
                if (g != GEN.get() || !Cfg.fastDirect(c)) {
                    return; // switched off, stopped or started again since: that call does what is needed now
                }
                try {
                    allow(c);
                    String err = start(c, 20_000L);
                    last = err == null ? "" : err;
                    if (err == null && (paused || g != GEN.get())) {
                        remove(5000L); // the service stopped (or the mode went off) while the group was being made
                    } else if (err == null) {
                        watch(c, g);
                    } else {
                        again(c, g);
                    }
                } catch (RuntimeException e) {
                    last = String.valueOf(e.getMessage());
                    again(c, g);
                }
            }
        }, "fast-direct-resume").start();
    }

    /**
     * The service stops (its notification's Stop): the group goes with the relay and the phone's server (a Wi-Fi network that leads
     * nowhere, kept up by a receiver that outlived the service, was all that was left), but the mode stays on, so the next start of the
     * service (resume) makes it again. Waits on a thread of its own: Android may take seconds to answer.
     */
    static void pause(Context c) {
        if (!Cfg.fastDirect(c) && !up) {
            return;
        }
        paused = true;
        final int g = GEN.incrementAndGet(); // before unwatch: a resume or a remake still running cannot put the receiver back (see watch)
        final Context app = c.getApplicationContext();
        unwatch(app);
        new Thread(() -> {
            synchronized (OPS) {
                if (g == GEN.get()) { // not when the service started again meanwhile: its resume makes the group (and removes an old one)
                    remove(5000L);
                }
            }
        }, "fast-direct-pause").start();
    }

    // ------------------------------------------------------------------------------------------- the group

    /** Gives LinkMeter "Nearby devices: Wi-Fi" through Shizuku if it does not have it (Android 13 and newer want it for a group). */
    private static void allow(Context c) {
        if (Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(NEARBY) == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            Priv.run("pm grant " + c.getPackageName() + " " + NEARBY, 15);
        } catch (IOException ignored) {
            // the group's own failure then says it
        }
    }

    private static synchronized void init(Context c) {
        if (thread == null) {
            thread = new HandlerThread("fast-direct");
            thread.start();
            h = new Handler(thread.getLooper());
        }
        if (p2p == null) {
            p2p = (WifiP2pManager) c.getApplicationContext().getSystemService(Context.WIFI_P2P_SERVICE);
        }
        if (p2p != null && channel == null) {
            channel = p2p.initialize(c.getApplicationContext(), thread.getLooper(), () -> {
                synchronized (FastDirect.class) {
                    channel = null; // Android dropped the connection: the next use makes a new one
                }
                up = false;
            });
        }
    }

    /** Makes the group (an old one is removed first). null when it is up, else why not. Waits up to ms. */
    static String start(Context c, long ms) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(NEARBY) != PackageManager.PERMISSION_GRANTED) {
            return "LinkMeter is not allowed to use Nearby Wi-Fi devices. Press Allow everything on the phone's LinkMeter screen "
                    + "(Shizuku must be running), or allow Nearby devices in its app settings.";
        }
        try {
            init(c);
        } catch (RuntimeException e) {
            return "Android did not let LinkMeter use Wi-Fi Direct (" + e.getMessage() + ").";
        }
        if (p2p == null || channel == null) {
            return "this phone has no Wi-Fi Direct.";
        }
        remove(4000L); // a group from an earlier run (or another app) would make the new one fail as "busy"
        final String[] result = {null};
        final CountDownLatch done = new CountDownLatch(1);
        try {
            WifiP2pConfig cfg = new WifiP2pConfig.Builder()
                    .setNetworkName(NAME)
                    .setPassphrase(password(c))
                    .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_2GHZ)
                    .build();
            p2p.createGroup(channel, cfg, new WifiP2pManager.ActionListener() {
                @Override
                public void onSuccess() {
                    // Android took it; the group shows in the group information a moment later
                    h.postDelayed(() -> check(result, done, 8), 500);
                }

                @Override
                public void onFailure(int reason) {
                    result[0] = reason(reason);
                    done.countDown();
                }
            });
        } catch (RuntimeException e) {
            result[0] = String.valueOf(e.getMessage());
            done.countDown();
        }
        try {
            if (!done.await(ms, TimeUnit.MILLISECONDS)) {
                result[0] = "Android did not answer in time.";
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result[0] = "interrupted.";
        }
        last = result[0] == null ? "" : result[0];
        return result[0];
    }

    /** Looks (up to tries times, half a second apart) whether the group is there now. */
    private static void check(final String[] result, final CountDownLatch done, final int tries) {
        if (p2p == null || channel == null) {
            result[0] = "Wi-Fi Direct went away.";
            done.countDown();
            return;
        }
        p2p.requestGroupInfo(channel, g -> {
            if (g != null && g.isGroupOwner()) {
                up = true;
                result[0] = null;
                done.countDown();
            } else if (tries > 0) {
                h.postDelayed(() -> check(result, done, tries - 1), 500);
            } else {
                result[0] = "the network did not show up.";
                done.countDown();
            }
        });
    }

    /** Removes our group (any group of this phone, in fact), waiting up to ms for Android. */
    private static void remove(long ms) {
        WifiP2pManager m = p2p;
        WifiP2pManager.Channel ch = channel;
        up = false;
        if (m == null || ch == null) {
            return;
        }
        final CountDownLatch done = new CountDownLatch(1);
        try {
            m.removeGroup(ch, new WifiP2pManager.ActionListener() {
                @Override
                public void onSuccess() {
                    done.countDown();
                }

                @Override
                public void onFailure(int reason) {
                    done.countDown(); // nothing to remove
                }
            });
            done.await(ms, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            // no group
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String reason(int r) {
        switch (r) {
            case WifiP2pManager.P2P_UNSUPPORTED:
                return "this phone does not offer Wi-Fi Direct groups.";
            case WifiP2pManager.BUSY:
                return "Wi-Fi Direct is busy (is the hotspot still on?).";
            case WifiP2pManager.ERROR:
                return "an internal error of Wi-Fi Direct (switch the phone's Wi-Fi off and on).";
            default:
                return "Wi-Fi Direct said no (code " + r + ").";
        }
    }

    // ------------------------------------------------------------------------------------------- keeping it up

    private static final int AGAIN_TRIES = 5;

    /**
     * The group is gone, or did not come up when the service started: it is made again after 3, 6, 9, 12 and 15 seconds, until one try works
     * (round 76, F27: one try was all there was). planned: the generation this belongs to; off, stop and a newer start end the tries.
     */
    private static void again(Context c, final int planned) {
        final Context app = c.getApplicationContext();
        long wait;
        synchronized (FastDirect.class) {
            if (againTries >= AGAIN_TRIES || planned != GEN.get()) {
                return;
            }
            wait = 3000L * ++againTries;
        }
        // a thread of its own that sleeps: the handler's thread does not exist yet when the first start was refused
        new Thread(() -> {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                return;
            }
            boolean failed = false;
            synchronized (OPS) {
                // not when the mode went off, the service stopped or the user started it again since this was planned
                if (planned != GEN.get() || !Cfg.fastDirect(app) || paused) {
                    return;
                }
                try {
                    if (!up) { // Android's late answer to the last try can have brought it up meanwhile
                        allow(app); // Shizuku may be ready by now
                        String err = start(app, 20_000L);
                        failed = err != null;
                        last = err == null ? "" : "Wi-Fi Direct stopped and could not be started again: " + err;
                    }
                } catch (RuntimeException e) {
                    failed = true;
                    last = String.valueOf(e.getMessage());
                }
                if (!failed && (paused || planned != GEN.get())) {
                    remove(5000L);
                } else if (!failed) {
                    watch(app, planned);
                }
            }
            if (failed) {
                again(app, planned);
            }
        }, "fast-direct-again").start();
    }

    /**
     * While the mode is on: when Android ends the group (Wi-Fi switched off, Wi-Fi Direct reset), it is made again a few times. g: the
     * generation the caller made the group for; a newer one (end, pause) came meanwhile and its unwatch ran or runs: no receiver is left.
     */
    private static synchronized void watch(final Context c, final int g) {
        if (watcher != null || g != GEN.get()) {
            return;
        }
        watcher = new BroadcastReceiver() {
            @Override
            public void onReceive(Context x, Intent i) {
                WifiP2pGroup g = i.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_GROUP);
                boolean now = g != null && g.isGroupOwner() && NAME.equals(g.getNetworkName());
                if (now) {
                    up = true;
                    againTries = 0;
                    return;
                }
                if (up && Cfg.fastDirect(c)) {
                    up = false;
                    again(c, GEN.get());
                }
            }
        };
        try {
            IntentFilter f = new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
            if (Build.VERSION.SDK_INT >= 33) {
                c.getApplicationContext().registerReceiver(watcher, f, Context.RECEIVER_NOT_EXPORTED); // the system's own still arrive
            } else {
                c.getApplicationContext().registerReceiver(watcher, f);
            }
        } catch (RuntimeException e) {
            watcher = null;
        }
    }

    private static synchronized void unwatch(Context c) {
        if (watcher == null) {
            return;
        }
        try {
            c.getApplicationContext().unregisterReceiver(watcher);
        } catch (RuntimeException ignored) {
            // gone
        }
        watcher = null;
    }
}
