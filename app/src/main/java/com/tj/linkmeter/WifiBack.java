package com.tj.linkmeter;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Tablet (round 55, docs/POWER_REVIEW_R55_TABLET.md, T4; the decisions are {@link WifiBackRules}): tells the screens that wait for the phone when
 * the tablet joins a Wi-Fi network, which is what the phone's hotspot coming back looks like from here. ONE network callback for the process,
 * registered only while somebody listens (Home on screen, the calls' listener running, a texts watch running) and dropped with the last one;
 * Android calls it only when a network comes, so it costs nothing in between. Networks that were already there when the listening began are not
 * news, and neither is a VPN (Fast Wi-Fi's own).
 */
final class WifiBack {
    private WifiBack() {}

    interface Listener {
        /** The tablet has just joined a Wi-Fi network. Called on the main thread; it must be quick (post any work). */
        void wifiBack();
    }

    private static final Object LOCK = new Object();
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static ConnectivityManager cm;
    private static ConnectivityManager.NetworkCallback callback;
    /** The Wi-Fi networks there when the listening began: Android reports them at once, and they are not news. */
    private static long[] atStart = new long[0];
    private static boolean pending;

    private static final Runnable TELL = () -> {
        synchronized (LOCK) {
            pending = false;
            if (callback == null) {
                return; // nobody listens any more
            }
        }
        for (Listener l : LISTENERS) {
            try {
                l.wifiBack();
            } catch (RuntimeException e) {
                // one listener's fault never keeps the news from the others
            }
        }
    };

    /** Starts telling this listener (once, however often it is added). Any thread. */
    static void add(Context c, Listener l) {
        if (c == null || l == null) {
            return;
        }
        synchronized (LOCK) {
            if (LISTENERS.contains(l)) {
                return;
            }
            LISTENERS.add(l);
            if (callback == null) {
                register(c.getApplicationContext());
            }
        }
    }

    /** Stops telling this listener; the last one to go ends the listening. Any thread. */
    static void remove(Listener l) {
        synchronized (LOCK) {
            LISTENERS.remove(l);
            if (LISTENERS.isEmpty()) {
                unregister();
            }
        }
    }

    /** A Wi-Fi network that is not a VPN (a VPN carries the transports of the network under it, so it also says "Wi-Fi"). */
    private static boolean plainWifi(ConnectivityManager m, Network n) {
        try {
            NetworkCapabilities nc = m.getNetworkCapabilities(n);
            return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** A VPN for sure. Capabilities Android does not give (yet) count as no VPN: a real Wi-Fi network is never left out. */
    private static boolean knownVpn(ConnectivityManager m, Network n) {
        try {
            NetworkCapabilities nc = m.getNetworkCapabilities(n);
            return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Call with LOCK held. */
    private static void register(Context app) {
        try {
            ConnectivityManager m = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (m == null) {
                return;
            }
            Network[] all = m.getAllNetworks();
            long[] start = new long[all.length];
            int k = 0;
            for (Network n : all) {
                if (plainWifi(m, n)) {
                    start[k++] = n.getNetworkHandle();
                }
            }
            atStart = java.util.Arrays.copyOf(start, k);
            ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network n) {
                    seen(n, this);
                }
            };
            cm = m;
            callback = cb; // before registering: Android reports the networks that are there straight away, on the main thread
            m.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb, MAIN);
        } catch (RuntimeException e) {
            callback = null; // no news then: every screen keeps its own waits, as before round 55
        }
    }

    /** Call with LOCK held. */
    private static void unregister() {
        ConnectivityManager.NetworkCallback cb = callback;
        callback = null;
        pending = false;
        MAIN.removeCallbacks(TELL);
        if (cb != null && cm != null) {
            try {
                cm.unregisterNetworkCallback(cb);
            } catch (RuntimeException ignored) {
                // it was not registered
            }
        }
    }

    /** Main thread (the callback's handler). */
    private static void seen(Network n, ConnectivityManager.NetworkCallback from) {
        ConnectivityManager m;
        synchronized (LOCK) {
            if (callback != from) {
                return; // an earlier listening's late report
            }
            if (!WifiBackRules.news(n.getNetworkHandle(), atStart)) {
                return; // there before the listening began
            }
            m = cm;
        }
        if (m != null && knownVpn(m, n)) {
            return; // Fast Wi-Fi's VPN coming up is not the phone's hotspot coming back (the request already asks for no VPN; this is a second look)
        }
        synchronized (LOCK) {
            if (callback != from || pending) {
                return; // a telling is on its way already: one for the lot
            }
            pending = true;
        }
        MAIN.postDelayed(TELL, WifiBackRules.SETTLE_MS);
    }
}
