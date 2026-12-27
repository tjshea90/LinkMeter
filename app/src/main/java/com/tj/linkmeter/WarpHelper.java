package com.tj.linkmeter;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.os.PowerManager;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * NOT part of the normal app: runs in the shell helper ({@link ShellMain}, commands "warp on|off" and "vpn-owner"), which may press a quick
 * settings tile and see whose VPN is up; an app may do neither. The rules are {@link WarpRules}'.
 *
 * <p>How a tile is pressed: a tile that keeps its own state ("active tile") can be pressed at any time. Any other one only hears a press while
 * the quick settings are open (Android's TileLifecycleManager drops the others), so they are opened for it, with the screen woken for that if
 * it was dark, and everything is put back afterwards.
 */
final class WarpHelper {
    private WarpHelper() {}

    /** How long the VPN may take to come up, or to go. */
    private static final long ON_MS = 14_000L;
    private static final long OFF_MS = 8_000L;
    /** The quick settings need a moment to open and to reach the tile's app. */
    private static final long OPEN_MS = 1_200L;

    /** What is up now, as "WarpRules' state" plus the network it is on (0: none). */
    private static final class Now {
        String state = WarpRules.OFF;
        int owner = -1;
        long network;
    }

    static String run(String[] a) throws Exception {
        Context ctx = ShellMain.shellContext();
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return "ERR this phone has no connectivity service";
        }
        // The manager keeps the system's own context, which calls itself "android"; Android checks that name against the shell's uid and refuses
        // ("Package android does not belong to 2000", seen on Android 17). It has to ask as the shell.
        Field asks = ConnectivityManager.class.getDeclaredField("mContext");
        asks.setAccessible(true);
        asks.set(cm, ctx);
        if (a[0].equals("vpn-owner")) {
            Now n = look(cm, -1);
            return "OK " + n.owner + " " + n.network;
        }
        boolean on = a.length > 1 && a[1].equals("on");
        if (!on && !(a.length > 1 && a[1].equals("off"))) {
            return "ERR on or off?";
        }
        return press(ctx, cm, on, a.length > 2 ? a[2] : WarpRules.PACKAGE);
    }

    private static Now look(ConnectivityManager cm, int warp) {
        Now n = new Now();
        for (Network net : cm.getAllNetworks()) {
            NetworkCapabilities nc = cm.getNetworkCapabilities(net);
            if (nc == null || !nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                continue;
            }
            n.owner = nc.getOwnerUid();
            n.network = net.getNetworkHandle();
            n.state = WarpRules.state(true, n.owner, warp, -2, WarpRules.takesTraffic(prefixes(cm.getLinkProperties(net))));
            if (n.owner == warp) {
                break; // (a phone can have a second VPN in a work profile: ours is the one that counts)
            }
        }
        return n;
    }

    /** The sizes of the blocks a VPN takes; empty when Android does not say. Also used by the app ({@link Warp}). */
    static int[] prefixes(LinkProperties lp) {
        if (lp == null) {
            return new int[0];
        }
        List<RouteInfo> routes = lp.getRoutes();
        int[] p = new int[routes.size()];
        int k = 0;
        for (RouteInfo r : routes) {
            if (r.getDestination() != null && r.getDestination().getAddress() instanceof java.net.Inet4Address) {
                p[k++] = r.getDestination().getPrefixLength();
            }
        }
        return java.util.Arrays.copyOf(p, k);
    }

    private static String press(Context ctx, ConnectivityManager cm, boolean on, String pkg) throws Exception {
        PackageManager pm = ctx.getPackageManager();
        int uid;
        try {
            uid = pm.getPackageUid(pkg, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return "ERR the 1.1.1.1 app is not installed on the phone";
        }
        Now now = look(cm, uid);
        if (Boolean.TRUE.equals(WarpRules.reached(on, now.state))) {
            return done(now); // a press would switch it the wrong way
        }
        List<ResolveInfo> tiles = pm.queryIntentServices(new Intent("android.service.quicksettings.action.QS_TILE").setPackage(pkg),
                PackageManager.GET_META_DATA);
        ServiceInfo tile = tiles.isEmpty() ? null : tiles.get(0).serviceInfo;
        String flat = tile == null ? "" : pkg + "/" + tile.name;
        if (!WarpRules.plainComponent(flat)) {
            return "ERR this version of the 1.1.1.1 app has no quick settings tile, the only way to switch it from outside";
        }
        boolean active = tile.metaData != null && tile.metaData.getBoolean("android.service.quicksettings.ACTIVE_TILE", false);
        if (!WarpRules.hasTile(tilesNow(), pkg, tile.name)) {
            exec("cmd", "statusbar", "add-tile", flat); // once: it stays among the phone's quick settings
            long end = SystemClock.elapsedRealtime() + 3000;
            while (!WarpRules.hasTile(tilesNow(), pkg, tile.name) && SystemClock.elapsedRealtime() < end) {
                Thread.sleep(200);
            }
            Thread.sleep(500);
        }
        PowerManager power = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        boolean dark = !active && power != null && !power.isInteractive();
        try {
            if (dark) {
                exec("input", "keyevent", "KEYCODE_WAKEUP");
            }
            if (!active) {
                exec("cmd", "statusbar", "expand-settings");
                Thread.sleep(OPEN_MS);
            }
            exec("cmd", "statusbar", "click-tile", flat);
            long end = SystemClock.elapsedRealtime() + (on ? ON_MS : OFF_MS);
            do {
                Thread.sleep(200);
                now = look(cm, uid);
            } while (!Boolean.TRUE.equals(WarpRules.reached(on, now.state)) && SystemClock.elapsedRealtime() < end);
        } finally {
            if (!active) {
                exec("cmd", "statusbar", "collapse");
            }
            if (dark) {
                exec("input", "keyevent", "KEYCODE_SLEEP");
            }
        }
        if (Boolean.TRUE.equals(WarpRules.reached(on, now.state))) {
            return done(now);
        }
        KeyguardManager lock = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
        return "ERR the 1.1.1.1 app did not " + (on ? "connect" : "disconnect") + (lock != null && lock.isKeyguardLocked()
                ? ". The phone is locked: unlock it and try again" : ". Open that app on the phone once and connect there; after that this switch can do it");
    }

    private static String done(Now n) {
        return "OK " + n.state + " " + n.owner + " " + n.network;
    }

    private static String tilesNow() throws IOException, InterruptedException {
        return exec("settings", "get", "secure", "sysui_qs_tiles");
    }

    private static String exec(String... cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        p.getOutputStream().close();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String l;
            while ((l = r.readLine()) != null && sb.length() < 20_000) {
                sb.append(l).append('\n');
            }
        }
        if (!p.waitFor(5, TimeUnit.SECONDS)) {
            p.destroy();
        }
        return sb.toString().trim();
    }
}
