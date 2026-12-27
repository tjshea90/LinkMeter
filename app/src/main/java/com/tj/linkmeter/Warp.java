package com.tj.linkmeter;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import java.io.IOException;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Phone only. The WARP switch (docs/WARP.md): what the phone's status says about the 1.1.1.1 app, and "warp_on" / "warp_off" from the tablet.
 * Nothing runs by itself: the state is read when the tablet asks, from what Android tells any app (is a VPN up). Whose VPN it is Android tells
 * only the shell, so the helper is asked once for every VPN that comes up (again only if it gave no answer).
 */
final class Warp {
    private Warp() {}

    private static final Object LOCK = new Object();
    /** Is the app there? Asked again after a minute: it can be installed or removed meanwhile. */
    private static final long INSTALLED_MS = 60_000L;
    private static int uid = -1;
    private static long uidAt = Long.MIN_VALUE / 2;
    /** Whose VPN the network with this number is, as the helper said. */
    private static long knownNetwork;
    private static int knownOwner = -1;
    private static long askedNetwork;
    private static long askedAt;
    /** The helper gave no answer about this VPN: it is asked again, but not at every question of the tablet. */
    private static final long ASK_AGAIN_MS = 60_000L;
    private static boolean asking;
    private static final long SETTLE_MS = 1_500L;
    /** A switch is on its way; what the last one came to ("" while one runs, and before the first). */
    private static volatile boolean busy;
    private static volatile String said = "";

    /** For the phone's status, or null when the 1.1.1.1 app is not on this phone. */
    static JSONObject status(Context c) throws JSONException {
        int warp = uidOf(c);
        if (warp < 0) {
            return null;
        }
        JSONObject o = new JSONObject();
        o.put("st", state(c, warp));
        if (busy) {
            o.put("busy", true);
        }
        String s = said;
        if (!s.isEmpty()) {
            o.put("said", s.length() > 240 ? s.substring(0, 240) : s);
        }
        return o;
    }

    private static int uidOf(Context c) {
        synchronized (LOCK) {
            long now = SystemClock.elapsedRealtime();
            if (now - uidAt > INSTALLED_MS) {
                uidAt = now;
                try {
                    uid = c.getPackageManager().getPackageUid(WarpRules.PACKAGE, 0);
                } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                    uid = -1;
                }
            }
            return uid;
        }
    }

    private static String state(Context c, int warp) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            Network n = WarpHelper.vpn(cm);
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) {
                return WarpRules.OFF;
            }
            int me = Process.myUid();
            boolean ours = Build.VERSION.SDK_INT >= 30 && nc.getOwnerUid() == me; // (of other apps' VPNs Android says nothing here)
            return WarpRules.state(true, ours ? me : owner(c, n.getNetworkHandle()), warp, me,
                    WarpRules.takesTraffic(WarpHelper.prefixes(cm.getLinkProperties(n))));
        } catch (RuntimeException e) {
            return WarpRules.NOT_KNOWN;
        }
    }

    /** Whose VPN this network is; -1 while not known (the helper is then asked, once, and the next look has the answer). */
    private static int owner(Context c, final long network) {
        synchronized (LOCK) {
            if (network == knownNetwork) {
                return knownOwner;
            }
            long now = SystemClock.elapsedRealtime();
            if (asking || network == askedNetwork && now - askedAt < ASK_AGAIN_MS || !Priv.ready()) {
                return -1;
            }
            asking = true;
            askedNetwork = network;
            askedAt = now;
        }
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                know(SwitchWords.resultLine(Cells.shellMain(app, "vpn-owner", 15).out), 1);
            } catch (IOException | RuntimeException e) {
                // not known, then: the tablet says so
            } finally {
                synchronized (LOCK) {
                    asking = false;
                }
            }
        }, "linkmeter-vpn-owner").start();
        return -1;
    }

    /** Keeps the owner and the network of a helper's answer: "OK [state] 10234 432902426637", the owner being word number at. */
    private static void know(String line, int at) {
        String[] w = line.split(" ");
        if (!SwitchWords.ok(line) || w.length < at + 2) {
            return;
        }
        try {
            int o = Integer.parseInt(w[at]);
            long n = Long.parseLong(w[at + 1]);
            if (o >= 0 && n != 0) {
                synchronized (LOCK) {
                    knownOwner = o;
                    knownNetwork = n;
                }
            }
        } catch (NumberFormatException ignored) {
            // an answer of another shape: nothing is learned
        }
    }

    /** Cleared before the tablet is told "Sent": what the status says from then on is about this press. */
    static void aboutToSwitch() {
        said = "";
        busy = true;
    }

    /**
     * "warp_on" and "warp_off". Returns what was read back, or throws the reason. Not on the screen's thread. viaBluetooth: asked over the Bluetooth
     * link, which no VPN touches.
     */
    static synchronized String set(Context c, boolean on, boolean viaBluetooth) throws IOException {
        aboutToSwitch();
        String words = "";
        KeyguardManager km = c.getSystemService(KeyguardManager.class);
        final int uses = Screen.uses();
        boolean[] sleepAgain = {false};
        try {
            int warp = uidOf(c);
            if (warp < 0) {
                throw new Actions.NotDone("The 1.1.1.1 app is not installed on the phone.");
            }
            if (on && Cfg.activityLogOn(c) && ActivityVpn.state != ActivityVpn.State.OFF) {
                // the phone has room for one VPN: 1.1.1.1 would end the log without a word
                throw new Actions.NotDone("The phone's Activity Log is on, and Android has room for one VPN. Switch the log off on the phone first, then WARP on.");
            }
            openLock(c, on, Boolean.TRUE.equals(WarpRules.reached(on, state(c, warp))), sleepAgain);
            String line = SwitchWords.resultLine(Cells.shellMain(c, "warp " + (on ? "on" : "off")).out);
            know(line, 2);
            boolean shut = line.endsWith(" " + WarpRules.SHUT);
            if (shut && !underVpn(c)) {
                shut = false; // LinkMeter is left out of that VPN: nothing changes for the tablet
                line = line.substring(0, line.length() - WarpRules.SHUT.length() - 1);
            }
            SwitchWords.Said s = WarpRules.said(on, line);
            if (!s.done) {
                throw new Actions.NotDone(s.text + (km.isDeviceLocked() ? " The phone is locked: unlock it and try again." : ""));
            }
            if (on && shut && !viaBluetooth) {
                // the tablet could not even ask for "off" any more: taken back at once, and said
                throw new Actions.NotDone(WarpRules.takenBack(takeBack(c, sleepAgain)));
            }
            words = s.text;
            return words;
        } catch (IOException e) {
            words = String.valueOf(e.getMessage());
            throw e;
        } finally {
            said = words;
            busy = false; // (what the switch came to is known: the tablet need not wait for the phone to go dark)
            if (sleepAgain[0] && Screen.uses() == uses) { // not when the phone's screen was asked for meanwhile (a Wake, an app)
                try {
                    Screen.powerNow(c, false, false);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    /** Does LinkMeter's own traffic go through the VPN that is up? (An app can be left out of a VPN; it then hears the hotspot as always.) */
    private static boolean underVpn(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Switches WARP off again right after "on". The phone may have locked itself meanwhile, so the lock is looked at once more. */
    private static boolean takeBack(Context c, boolean[] sleepAgain) throws IOException {
        try {
            openLock(c, false, false, sleepAgain);
        } catch (Actions.NotDone locked) {
            return false;
        }
        return WarpRules.said(false, SwitchWords.resultLine(Cells.shellMain(c, "warp off").out)).done;
    }

    /**
     * No press reaches a tile on a phone locked with a PIN (seen on Android 17), so such a phone is unlocked first with the PIN saved for LinkMeter; or the
     * reason why not is thrown. there: nothing has to be pressed. sleepAgain[0] is set when this has opened or lit the phone: it is to be put
     * back to sleep, which locks it, afterwards. Not when somebody else opened it meanwhile (a Wake that was still typing the PIN, a finger).
     */
    private static void openLock(Context c, boolean on, boolean there, boolean[] sleepAgain) throws Actions.NotDone {
        KeyguardManager km = c.getSystemService(KeyguardManager.class);
        WarpRules.Lock lock = WarpRules.lock(there, km.isKeyguardSecure() && km.isKeyguardLocked(), km.isDeviceLocked(),
                Cfg.screenControl(c) && PhonePin.mayType(c)); // (screen control off on the phone: nobody types on it from the tablet)
        if (lock == WarpRules.Lock.LEAVE) {
            return;
        }
        String no = "WARP could not be switched " + (on ? "on" : "off");
        String typed = "";
        if (lock == WarpRules.Lock.OPEN) {
            if (c.getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL) {
                throw new Actions.NotDone(no + ": the phone is locked and a call is on. Try again after the call."); // the PIN would be typed into the call's screen
            }
            boolean dark = !c.getSystemService(PowerManager.class).isInteractive();
            typed = Screen.unlockIfSaved(c);
            sleepAgain[0] |= typed.startsWith("Unlocked") || dark && km.isKeyguardLocked();
            // (the lock screen is gone a moment before Android calls the phone unlocked)
            long end = SystemClock.elapsedRealtime() + SETTLE_MS;
            while (!km.isKeyguardLocked() && km.isDeviceLocked() && SystemClock.elapsedRealtime() < end) {
                SystemClock.sleep(50);
            }
        }
        if (km.isKeyguardLocked() && km.isDeviceLocked()) {
            throw new Actions.NotDone(no + "." + Screen.lockedNote(c, typed));
        }
    }
}
