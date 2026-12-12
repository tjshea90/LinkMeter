package com.tj.linkmeter;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;

/**
 * Round 43 (Mica S4/D7): keeps the tablet's Wi-Fi radio awake while a video stream is open. Wi-Fi power save lets the radio doze
 * between the hotspot's beacons, about 100 ms each, so pictures arrive in bunches with gaps between them, which looks like stutter
 * and can stretch a quiet moment into a timeout. Fast Wi-Fi already holds such a lock while its VPN is up ({@link FastVpn}); this
 * one covers video when Fast Wi-Fi is off. Android 10 and newer get the low-latency mode, which Android honours only while the app
 * is in front and the screen is on (exactly when video is shown) and treats as high-performance where the driver lacks it.
 * Counted, so the Screen tab and Run app can overlap during a hand-over; every stream holds once and lets go once.
 */
final class VideoWifi {
    private VideoWifi() {
    }

    private static volatile Context appCtx;
    private static WifiManager.WifiLock lock;
    private static int holders;

    static void use(Context c) {
        if (c != null && appCtx == null) {
            appCtx = c.getApplicationContext();
        }
    }

    static synchronized void hold() {
        holders++;
        try {
            if (lock == null) {
                Context c = appCtx;
                WifiManager wm = c == null ? null : (WifiManager) c.getSystemService(Context.WIFI_SERVICE);
                if (wm == null) {
                    return;
                }
                lock = wm.createWifiLock(Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                        : WifiManager.WIFI_MODE_FULL_HIGH_PERF, "LinkMeter:video");
                lock.setReferenceCounted(false);
            }
            if (!lock.isHeld()) {
                lock.acquire();
            }
        } catch (RuntimeException ignored) {
            // no lock: video works the same, the radio keeps its own power save
        }
    }

    static synchronized void letGo() {
        if (holders > 0) {
            holders--;
        }
        if (holders > 0) {
            return;
        }
        try {
            if (lock != null && lock.isHeld()) {
                lock.release();
            }
        } catch (RuntimeException ignored) {
            // already let go
        }
    }
}
