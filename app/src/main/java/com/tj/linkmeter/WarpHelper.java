package com.tj.linkmeter;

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
 * it was dark, and everything is put back afterwards. On a phone locked with a PIN no press reaches a tile at all (seen on Android 17), so
 * {@link Warp} opens the lock before it asks for this.
 */
final class WarpHelper {
    private WarpHelper() {}

    /** How long the VPN may take to come up, or to go. */
    private static final long ON_MS = 14_000L;
    private static final long OFF_MS = 8_000L;
    /** The quick settings need a moment to open and to reach the tile's app. */
    private static final long OPEN_MS = 1_200L;

    /** What is up now, as "WarpRules' state" plus the network it is on (0: none), and whether it shuts the tablet out ({@link WarpRules#shutsOut}). */
    private static final class Now {
        String state = WarpRules.OFF;
        int owner = -1;
        long network;
        boolean shut;
    }

    /** The VPN network whose owner was read last, and that owner: it is asked for once per VPN, not at every look. */
    private static long ownedNetwork;
    private static int ownedBy = -1;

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
            Now n = look(ctx, cm, -1);
            return "OK " + n.owner + " " + n.network;
        }
        boolean on = a.length > 1 && a[1].equals("on");
        if (!on && !(a.length > 1 && a[1].equals("off"))) {
            return "ERR on or off?";
        }
        return press(ctx, cm, on, a.length > 2 ? a[2] : WarpRules.PACKAGE);
    }

    private static Now look(Context ctx, ConnectivityManager cm, int warp) throws IOException, InterruptedException {
        Now n = new Now();
        Network net = vpn(cm);
        NetworkCapabilities nc = net == null ? null : cm.getNetworkCapabilities(net);
        if (nc != null) {
            LinkProperties lp = cm.getLinkProperties(net);
            n.network = net.getNetworkHandle();
            n.owner = owner(ctx, n.network, warp < 0 ? 0 : warp / 100_000);
            n.state = WarpRules.state(true, n.owner, warp, -2, WarpRules.takesTraffic(prefixes(lp)));
            n.shut = lp != null && !bypassable(nc) && WarpRules.shutsOut(types(lp));
        }
        return n;
    }

    /**
     * The VPN network that is up, or null. The one this process itself is on comes first: Android names the networks of every user here, and a work
     * profile can have a VPN of its own. Also used by the app ({@link Warp}).
     */
    static Network vpn(ConnectivityManager cm) {
        Network mine = cm.getActiveNetwork();
        if (isVpn(cm, mine)) {
            return mine;
        }
        for (Network n : cm.getAllNetworks()) {
            if (isVpn(cm, n)) {
                return n;
            }
        }
        return null;
    }

    private static boolean isVpn(ConnectivityManager cm, Network n) {
        NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
        return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
    }

    /**
     * Whose VPN this network is, as Android's own list of VPN apps has it (only the app named there can have one up); -1 when that cannot be read.
     * (NetworkCapabilities has an owner too, but Android blanks it out for everybody else, the shell included: seen on Android 17.)
     */
    private static int owner(Context ctx, long network, int user) throws IOException, InterruptedException {
        if (network == ownedNetwork && ownedBy >= 0) {
            return ownedBy;
        }
        String pkg = WarpRules.vpnPackage(exec("dumpsys", "vpn_management"), user);
        int uid = -1;
        if (!pkg.isEmpty()) {
            try {
                uid = ctx.getPackageManager().getPackageUid(pkg, 0);
            } catch (PackageManager.NameNotFoundException e) {
                uid = android.os.Process.SYSTEM_UID; // a VPN of Android's own ("[Legacy VPN]"): not the 1.1.1.1 app's in any case
            }
        }
        ownedNetwork = network;
        ownedBy = uid;
        return uid;
    }

    /** May the phone's apps go round this VPN by themselves? (VpnTransportInfo.isBypassable, which Android does not offer to apps.) */
    private static boolean bypassable(NetworkCapabilities nc) {
        try {
            Object info = nc.getTransportInfo();
            return info != null && Boolean.TRUE.equals(info.getClass().getMethod("isBypassable").invoke(info));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** The VPN's routes for {@link WarpRules#shutsOut}: one letter each. */
    private static String types(LinkProperties lp) {
        StringBuilder sb = new StringBuilder();
        for (RouteInfo r : lp.getRoutes()) {
            boolean v4 = r.getDestination() != null && r.getDestination().getAddress() instanceof java.net.Inet4Address;
            int type = android.os.Build.VERSION.SDK_INT >= 33 ? r.getType() : RouteInfo.RTN_UNICAST;
            sb.append(type == RouteInfo.RTN_THROW ? 'x' : r.getDestination() == null || r.getDestination().getPrefixLength() != 0 ? '-' : v4 ? '4' : '6');
        }
        return sb.toString();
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
        Now now = look(ctx, cm, uid);
        final long before = now.network;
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
                now = look(ctx, cm, uid);
                if (on && now.owner < 0 && now.network != 0 && now.network != before) {
                    now.owner = uid; // Android did not name the owner: a VPN that came up right after this press is the one that was pressed for
                    now.state = WarpRules.ON;
                }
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
        return "ERR " + WarpRules.didNot(on); // (whether the phone is locked the app says: this process cannot ask, seen on Android 17)
    }

    private static String done(Now n) {
        return "OK " + n.state + " " + n.owner + " " + n.network + (n.shut ? " " + WarpRules.SHUT : "");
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
            if (l != null) {
                p.destroy(); // more than anybody wants to know: not waited for
            }
        }
        if (!p.waitFor(5, TimeUnit.SECONDS)) {
            p.destroy();
        }
        return sb.toString().trim();
    }
}
