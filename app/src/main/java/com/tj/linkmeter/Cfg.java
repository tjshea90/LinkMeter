package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Everything the app remembers lives here. Tiny on purpose. */
final class Cfg {
    static final int PORT = Http.PORT;
    static final String PHONE = "phone";
    static final String TABLET = "tablet";

    private Cfg() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    static String mode(Context c) {
        return sp(c).getString("mode", "");
    }

    static void setMode(Context c, String mode) {
        sp(c).edit().putString("mode", mode).apply();
    }

    // ------------------------------------------------------------ plain values (see ScreenPrefs)

    static int getInt(Context c, String key, int def) {
        return sp(c).getInt(key, def);
    }

    static void setInt(Context c, String key, int v) {
        sp(c).edit().putInt(key, v).apply();
    }

    /** Tablet: keep the Bluetooth headset in its call mode so every app records from its mic (HeadsetMicService). */
    static boolean headsetMic(Context c) {
        return getBool(c, "headsetMic", false);
    }

    static void setHeadsetMic(Context c, boolean v) {
        setBool(c, "headsetMic", v);
    }

    static boolean getBool(Context c, String key, boolean def) {
        return sp(c).getBoolean(key, def);
    }

    static void setBool(Context c, String key, boolean v) {
        sp(c).edit().putBoolean(key, v).apply();
    }

    static String getStr(Context c, String key, String def) {
        return sp(c).getString(key, def);
    }

    static void setStr(Context c, String key, String v) {
        sp(c).edit().putString(key, v).apply();
    }

    // ------------------------------------------------------------ trust

    /**
     * This device's own secret. The tablet sends it with every request. The phone
     * keeps the secrets of the tablets it trusts. No numbers are ever typed.
     */
    static String token(Context c) {
        SharedPreferences p = sp(c);
        String t = p.getString("token", "");
        if (t.length() == 32) {
            return t;
        }
        synchronized (TOKEN_LOCK) {
            t = p.getString("token", "");
            if (t.length() == 32) {
                return t; // another thread made it while this one waited
            }
            byte[] b = new byte[16];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) {
                sb.append(String.format(Locale.US, "%02x", x));
            }
            t = sb.toString();
            p.edit().putString("token", t).apply();
            return t;
        }
    }

    /** Two threads asking for the first token must get the same one. Never held during any other work. */
    private static final Object TOKEN_LOCK = new Object();

    /**
     * Tablet: make a fresh secret. The phone must pair with it again. What a Bluetooth call proved with the old secret says
     * nothing about the new one, so that goes too ({@link #forgetBtProof}).
     */
    static void resetToken(Context c) {
        synchronized (TOKEN_LOCK) {
            sp(c).edit().remove("token").apply();
        }
        forgetBtProof(c);
    }

    /** Phone: secrets of paired tablets. */
    static Set<String> trusted(Context c) {
        return new HashSet<>(sp(c).getStringSet("trusted", new HashSet<String>()));
    }

    /** Counts every change of the set of paired tablets, so that what is worked out from it (the relay's keys) is redone only then. */
    private static final java.util.concurrent.atomic.AtomicInteger TRUSTED_GEN = new java.util.concurrent.atomic.AtomicInteger();

    static int trustedGen() {
        return TRUSTED_GEN.get();
    }

    static void addTrusted(Context c, String token) {
        Set<String> s = trusted(c);
        s.add(token);
        sp(c).edit().putStringSet("trusted", s).apply(); // apply() makes the new set readable at once
        TRUSTED_GEN.incrementAndGet();
    }

    static void clearTrusted(Context c) {
        sp(c).edit().remove("trusted").remove("tabIp").remove("tabTok").apply();
        TRUSTED_GEN.incrementAndGet();
    }

    /** Phone: the tablet that last talked to us, so the phone can browse the tablet's files. */
    static void setTablet(Context c, String ip, String token) {
        SharedPreferences p = sp(c);
        if (ip.equals(p.getString("tabIp", "")) && token.equals(p.getString("tabTok", ""))) {
            return;
        }
        p.edit().putString("tabIp", ip).putString("tabTok", token).apply();
    }

    static String tabletIp(Context c) {
        return sp(c).getString("tabIp", "");
    }

    static String tabletToken(Context c) {
        return sp(c).getString("tabTok", "");
    }

    // ------------------------------------------------------------ tablet options

    /** Tablet: phone address typed by hand. Empty means "use the hotspot gateway". */
    static String host(Context c) {
        return sp(c).getString("host", "");
    }

    static void setHost(Context c, String host) {
        sp(c).edit().putString("host", host).apply();
    }

    /** Tablet: how often to ask the phone while the screen is open. 5 s by default. */
    static long intervalMs(Context c) {
        return sp(c).getLong("interval", 5000L);
    }

    static void setIntervalMs(Context c, long ms) {
        sp(c).edit().putLong("interval", ms).apply();
    }

    static boolean keepOn(Context c) {
        return sp(c).getBoolean("keepOn", false);
    }

    static void setKeepOn(Context c, boolean on) {
        sp(c).edit().putBoolean("keepOn", on).apply();
    }

    /** Tablet: also run the file server so the phone can browse this tablet. */
    static boolean shareFiles(Context c) {
        return sp(c).getBoolean("share", false);
    }

    static void setShareFiles(Context c, boolean on) {
        sp(c).edit().putBoolean("share", on).apply();
    }

    /**
     * Tablet: the tablet's own Wi-Fi follows the phone's hotspot (TabletWifiRules): switched on after "Hotspot on", off after
     * "Hotspot off" and Standby. ON by default; it only ever asks Android for what the user pressed a button for.
     */
    // ------------------------------------------------------------ Fast Wi-Fi (docs/FAST_WIFI.md)

    /** Phone: may the paired tablet use the relay? On by default (only a paired tablet's key opens it). */
    static boolean fastAllowed(Context c) {
        return sp(c).getBoolean("fastAllowed", true);
    }

    static void setFastAllowed(Context c, boolean on) {
        sp(c).edit().putBoolean("fastAllowed", on).apply();
    }

    /** Phone: Fast Wi-Fi without the hotspot is on (its Wi-Fi Direct network is made again after a restart of the service). */
    static boolean fastDirect(Context c) {
        return sp(c).getBoolean("fastDirect", false);
    }

    static void setFastDirect(Context c, boolean on) {
        sp(c).edit().putBoolean("fastDirect", on).apply();
    }

    /** Tablet: Fast Wi-Fi's Wi-Fi: "hotspot" (the phone's hotspot stays on) or "direct" (the phone's own Wi-Fi Direct network). */
    static String fastLink(Context c) {
        String s = sp(c).getString("fastLink", "hotspot");
        return "direct".equals(s) ? "direct" : "hotspot";
    }

    static void setFastLink(Context c, String link) {
        sp(c).edit().putString("fastLink", link).apply();
    }

    /** Tablet: the Wi-Fi Direct network's name and password, as the phone last said them (the tablet joins it with these). */
    static String fastSsid(Context c) {
        return sp(c).getString("fastSsid", "");
    }

    static String fastPass(Context c) {
        return sp(c).getString("fastPass", "");
    }

    static void setFastNetwork(Context c, String ssid, String pass) {
        if (ssid.equals(fastSsid(c)) && pass.equals(fastPass(c))) {
            return;
        }
        sp(c).edit().putString("fastSsid", ssid).putString("fastPass", pass).apply();
    }

    /** Tablet: the user switched Fast Wi-Fi on (it comes back after a restart of the tablet or of the app). */
    static boolean fastWanted(Context c) {
        return sp(c).getBoolean("fastWanted", false);
    }

    static void setFastWanted(Context c, boolean on) {
        sp(c).edit().putBoolean("fastWanted", on).apply();
    }

    /** Tablet: what changed Fast Wi-Fi lately, newest first (FastRules.remember): who switched it off, what Android did to its VPN. */
    static String fastLog(Context c) {
        return sp(c).getString("fastLog", "");
    }

    static void setFastLog(Context c, String log) {
        sp(c).edit().putString("fastLog", log).apply();
    }

    /** Tablet: QUIC (UDP 443) refused so apps use TCP, which the relay carries for much less battery. On by default. */
    static boolean fastBlockQuic(Context c) {
        return sp(c).getBoolean("fastBlockQuic", true);
    }

    static void setFastBlockQuic(Context c, boolean on) {
        sp(c).edit().putBoolean("fastBlockQuic", on).apply();
    }

    /**
     * Tablet: a server the phone reached a moment ago is answered to the app at once, without waiting for the phone to reach it again (one round
     * trip less for most connections of a page). On by default (docs/FAST_WIFI.md, "Audit of 2026-11-26").
     */
    static boolean fastEarly(Context c) {
        return sp(c).getBoolean("fastEarly", true);
    }

    static void setFastEarly(Context c, boolean on) {
        sp(c).edit().putBoolean("fastEarly", on).apply();
    }

    static boolean wifiFollow(Context c) {
        return sp(c).getBoolean("wifiFollow", true);
    }

    static void setWifiFollow(Context c, boolean on) {
        sp(c).edit().putBoolean("wifiFollow", on).apply();
    }

    /**
     * Tablet: "Hotspot off" also switches the phone's location off, airplane mode on and its screen off (the deep form), and only
     * while the Bluetooth link just answered and the phone's app knows it. ON by default; off = the plain hotspot off as before.
     */
    static boolean deepSleep(Context c) {
        return sp(c).getBoolean("deepSleep", true);
    }

    static void setDeepSleep(Context c, boolean on) {
        sp(c).edit().putBoolean("deepSleep", on).apply();
    }

    // ------------------------------------------------------------ phone options

    /** Phone: start the sender when the phone boots. */
    static boolean autoStart(Context c) {
        return sp(c).getBoolean("autostart", true);
    }

    static void setAutoStart(Context c, boolean on) {
        sp(c).edit().putBoolean("autostart", on).apply();
    }

    /** Phone: may the paired tablet see and control the screen? On by default. */
    static boolean screenControl(Context c) {
        return sp(c).getBoolean("screenCtl", true);
    }

    static void setScreenControl(Context c, boolean on) {
        sp(c).edit().putBoolean("screenCtl", on).apply();
    }

    /** Phone: may the paired tablet read and send texts through this phone? OFF until the user switches it on. */
    static boolean textsOn(Context c) {
        return sp(c).getBoolean("textsOn", false);
    }

    static void setTextsOn(Context c, boolean on) {
        sp(c).edit().putBoolean("textsOn", on).apply();
    }

    /** Phone: the headset the user chose for calls: its Bluetooth address and name ("" when none). */
    static String headsetAddr(Context c) {
        return sp(c).getString("headsetAddr", "");
    }

    static String headsetName(Context c) {
        return sp(c).getString("headsetName", "");
    }

    static void setHeadset(Context c, String addr, String name) {
        sp(c).edit().putString("headsetAddr", addr == null ? "" : addr).putString("headsetName", name == null ? "" : name).apply();
    }

    /** Phone: when the user last looked at the missed calls (milliseconds); calls after that are the new ones. */
    static long callsSeenAt(Context c) {
        return sp(c).getLong("callsSeenAt", 0);
    }

    static void setCallsSeenAt(Context c, long t) {
        sp(c).edit().putLong("callsSeenAt", t).apply();
    }

    /**
     * Tablet: does the app listen for calls while it is in front? Off until the Calls tab has found the phone allowing calls, so a
     * tablet that never uses calls never asks the phone anything about them.
     */
    static boolean callsWatch(Context c) {
        return sp(c).getBoolean("callsWatch", false);
    }

    static void setCallsWatch(Context c, boolean on) {
        sp(c).edit().putBoolean("callsWatch", on).apply();
    }

    /** Tablet: ask before a call is placed while the chosen headset is not connected to the phone? On by default. */
    static boolean callsHeadsetAsk(Context c) {
        return sp(c).getBoolean("callsHeadsetAsk", true);
    }

    static void setCallsHeadsetAsk(Context c, boolean on) {
        sp(c).edit().putBoolean("callsHeadsetAsk", on).apply();
    }

    /** Tablet: show the strip with Answer and End at the top of every tab while a call rings or is on? On by default. */
    static boolean callsBanner(Context c) {
        return sp(c).getBoolean("callsBanner", true);
    }

    static void setCallsBanner(Context c, boolean on) {
        sp(c).edit().putBoolean("callsBanner", on).apply();
    }

    /** Tablet: which paired audio device is the headset to use with THIS tablet ("" = the same one the phone uses, or the only one paired). */
    static String tabletHeadsetAddr(Context c) {
        return sp(c).getString("tabletHeadsetAddr", "");
    }

    static void setTabletHeadsetAddr(Context c, String addr) {
        sp(c).edit().putString("tabletHeadsetAddr", addr == null ? "" : addr).apply();
    }

    /**
     * Tablet: can the user's headset stay connected to the phone AND this tablet at the same time ("multipoint")? OFF by default: the headset
     * then moves between them, one connection at a time (connecting it to one first disconnects it from the other, HandOverRules).
     */
    static boolean headsetBoth(Context c) {
        return sp(c).getBoolean("headsetBoth", false);
    }

    static void setHeadsetBoth(Context c, boolean on) {
        sp(c).edit().putBoolean("headsetBoth", on).apply();
    }

    /**
     * Tablet: does the floating phone pop up by itself when the phone rings or a call is on (docs/FLOATING_PHONE.md)? On by default, but it
     * only runs once calls work (the Calls tab found the phone allowing them) and Android has allowed drawing over other apps.
     */
    static boolean floatOn(Context c) {
        return sp(c).getBoolean("floatOn", true);
    }

    static void setFloatOn(Context c, boolean on) {
        sp(c).edit().putBoolean("floatOn", on).apply();
    }

    /**
     * Tablet: "switch Accessibility on only while I use the floating phone" (docs/FLOATING_PHONE.md, "Accessibility on demand"). Off by default
     * (today's way: the user switches the service on once in Android's settings and it stays on). On, and only where this app was given the
     * secure-settings permission once, the app switches its own service on while a call shows and off a moment after.
     */
    static boolean floatOnDemand(Context c) {
        return sp(c).getBoolean("floatOnDemand", false);
    }

    static void setFloatOnDemand(Context c, boolean on) {
        sp(c).edit().putBoolean("floatOnDemand", on).apply();
    }

    /** Tablet: the accessibility service was switched on in Android's settings when the user chose "only while I use the floating phone" (put back when they choose the old way again). */
    static boolean floatAccessKept(Context c) {
        return sp(c).getBoolean("floatAccessKept", false);
    }

    static void setFloatAccessKept(Context c, boolean on) {
        sp(c).edit().putBoolean("floatAccessKept", on).apply();
    }

    /**
     * "Accessibility is off by default" (docs/FLOATING_PHONE.md, {@link A11yOffRules}): the floating phone's accessibility service has been settled,
     * either switched off once by itself after the update that made off the default, or found off, or the user went through the app's prompt to
     * Android's Accessibility screen. Once set, a switch-on by the user is never undone. Written at once (commit), not later (apply): a service
     * that switched itself off and lost this flag in a killed process would switch the user's next switch-on off again.
     */
    static boolean a11yOffDone(Context c) {
        return sp(c).getBoolean("a11yOffDone", false);
    }

    static void setA11yOffDone(Context c, boolean done) {
        sp(c).edit().putBoolean("a11yOffDone", done).commit();
    }

    /** Tablet: where the user left the floating phone (the top-left corner in pixels; -1 = never moved: it starts at the right edge, a bit down). */
    static int floatX(Context c) {
        return sp(c).getInt("floatX", -1);
    }

    static int floatY(Context c) {
        return sp(c).getInt("floatY", -1);
    }

    static void setFloatPos(Context c, int x, int y) {
        sp(c).edit().putInt("floatX", x).putInt("floatY", y).apply();
    }

    static void clearFloatPos(Context c) {
        sp(c).edit().remove("floatX").remove("floatY").remove("floatTextX").remove("floatTextY").apply();
    }

    /** Tablet: where the user left the small texting card of the floating phone (-1 = never moved: it opens beside the phone card). */
    static int floatTextX(Context c) {
        return sp(c).getInt("floatTextX", -1);
    }

    static int floatTextY(Context c) {
        return sp(c).getInt("floatTextY", -1);
    }

    static void setFloatTextPos(Context c, int x, int y) {
        sp(c).edit().putInt("floatTextX", x).putInt("floatTextY", y).apply();
    }

    /** Phone: may the paired tablet place, answer and end calls through this phone (docs/PHONE_CALLS.md)? OFF until the user switches it on. */
    static boolean callsOn(Context c) {
        return sp(c).getBoolean("callsOn", false);
    }

    static void setCallsOn(Context c, boolean on) {
        sp(c).edit().putBoolean("callsOn", on).apply();
    }

    /** Phone: may the paired tablet reach this phone over Bluetooth (docs/REMOTE_LINK.md)? On by default. */
    static boolean btLink(Context c) {
        return sp(c).getBoolean("btLink", true);
    }

    static void setBtLink(Context c, boolean on) {
        sp(c).edit().putBoolean("btLink", on).apply();
    }

    /**
     * The PHONE's Bluetooth address, "" while unknown. On the phone: read once through Shizuku (an app may not read its own). On
     * the tablet: learned from the phone's status over the hotspot, or found among the paired Bluetooth devices.
     */
    static String btMac(Context c) {
        return sp(c).getString("btMac", "");
    }

    static void setBtMac(Context c, String mac) {
        SharedPreferences p = sp(c);
        if (mac.equals(p.getString("btMac", ""))) {
            return;
        }
        // what the tablet learned by calling the old address says nothing about the new one
        p.edit().putString("btMac", mac).remove("btOkAt").remove("btFailed").apply();
    }

    /**
     * Tablet: when the phone last answered a request over Bluetooth at the stored address (wall clock), 0 if it never has.
     * Forgotten when the address changes ({@link #setBtMac}).
     */
    static long btOkAt(Context c) {
        return sp(c).getLong("btOkAt", 0L);
    }

    /**
     * Tablet: what was learned by calling the phone over Bluetooth no longer holds (the phone answered that it does not know
     * this tablet, or the tablet has a new secret). The link is "not tested" again until a call works.
     */
    static void forgetBtProof(Context c) {
        SharedPreferences p = sp(c);
        if (p.contains("btOkAt") || p.contains("btFailed")) { // (asked again and again by a status poll: written once)
            p.edit().remove("btOkAt").remove("btFailed").apply();
        }
    }

    /** Tablet: did the latest call over Bluetooth fail to get through? */
    static boolean btFailed(Context c) {
        return sp(c).getBoolean("btFailed", false);
    }

    /** Tablet: the latest call over Bluetooth was answered (at this wall-clock time), or did not get through. */
    static void setBtCall(Context c, boolean worked, long at) {
        SharedPreferences.Editor e = sp(c).edit().putBoolean("btFailed", !worked);
        if (worked) {
            e.putLong("btOkAt", at);
        }
        e.apply();
    }

    /** Phone: switch on the battery-saving profile by itself when the tablet connects. */
    static boolean ecoAuto(Context c) {
        return sp(c).getBoolean("ecoAuto", true);
    }

    static void setEcoAuto(Context c, boolean on) {
        sp(c).edit().putBoolean("ecoAuto", on).apply();
    }

    /**
     * Phone: the saver also switches on Android's OWN Battery saver (Samsung: Power saving) and puts it back with the saver. Off
     * until the user asks: what it does to the hotspot and to the wake from Standby on this phone is not known (SystemSaver).
     */
    static boolean ecoSystem(Context c) {
        return sp(c).getBoolean("ecoSystem", false);
    }

    static void setEcoSystem(Context c, boolean on) {
        sp(c).edit().putBoolean("ecoSystem", on).apply();
    }

    // ------------------------------------------------------------ Activity Log (docs/ACTIVITY_LOG.md)

    /**
     * This device's own master switch for the Activity Log. Off by default: off means nothing starts, nothing polls, nothing
     * wakes, on this device (the other device's switch is its own, independent choice). Can only be turned on once a password
     * has been made ({@link #activityPasswordSet}); the Settings card enforces that, this flag does not.
     */
    static boolean activityLogOn(Context c) {
        return sp(c).getBoolean("activityLogOn", false);
    }

    static void setActivityLogOn(Context c, boolean on) {
        sp(c).edit().putBoolean("activityLogOn", on).apply();
    }

    /**
     * Whether this device should also capture page titles and full URLs, on top of the plain domain/app/time rows (see
     * {@link ActivityTitleAccess}, {@link BrowserPageInfo}). Off by default, and separate from Android's own "is the
     * accessibility service enabled" question: both must be true before anything is actually read from a browser window
     * (never silently, same rule as the master switch itself) — this flag is the user's own "yes, do this" inside
     * LinkMeter; Android's Accessibility settings is where they actually switch the service on.
     */
    static boolean activityTitlesWanted(Context c) {
        return sp(c).getBoolean("activityTitlesWanted", false);
    }

    static void setActivityTitlesWanted(Context c, boolean want) {
        sp(c).edit().putBoolean("activityTitlesWanted", want).apply();
    }

    /**
     * Phone only: leave LinkMeter's own traffic (which is where the tablet's Fast Wi-Fi goes out) out of the phone's Activity Log, so it is
     * not handled a second time. Off by default, because it changes what is recorded.
     */
    static boolean activityLogSkipSelf(Context c) {
        return sp(c).getBoolean("activityLogSkipSelf", false);
    }

    static void setActivityLogSkipSelf(Context c, boolean skip) {
        sp(c).edit().putBoolean("activityLogSkipSelf", skip).apply();
    }

    /** Has this device's Activity Log password been made yet? */
    static boolean activityPasswordSet(Context c) {
        return sp(c).contains("activityWrappedKey");
    }

    /** The PBKDF2 salt for this device's Activity Log password, Base64, "" if no password has been made yet. */
    static String activitySalt(Context c) {
        return sp(c).getString("activitySalt", "");
    }

    /** How many PBKDF2 rounds the stored key was derived with (so a later version can raise it without breaking old installs). */
    static int activityIterations(Context c) {
        return sp(c).getInt("activityIterations", ActivityCrypto.ITERATIONS);
    }

    /** The log's own key, sealed under the password-derived key (Base64), "" if no password has been made yet. */
    static String activityWrappedKey(Context c) {
        return sp(c).getString("activityWrappedKey", "");
    }

    /**
     * Creates or replaces this device's Activity Log password: a fresh salt and iteration count, and the log's key wrapped
     * under the new password-derived key (made by {@link ActivityCrypto}). Does not touch the master switch.
     */
    static void setActivityPassword(Context c, byte[] salt, int iterations, String wrappedKey) {
        sp(c).edit()
                .putString("activitySalt", ActivityCrypto.toBase64(salt))
                .putInt("activityIterations", iterations)
                .putString("activityWrappedKey", wrappedKey)
                .apply();
    }

    /**
     * Erases this device's Activity Log password and switches the feature off. The sealed log already on disk becomes
     * unreadable from this point on: losing the password loses the log, by design, the same as Texts' own vault.
     */
    static void clearActivityPassword(Context c) {
        sp(c).edit()
                .remove("activitySalt")
                .remove("activityIterations")
                .remove("activityWrappedKey")
                .putBoolean("activityLogOn", false)
                .putBoolean("activityTitlesWanted", false)
                .remove("activityLogSkipSelf")
                .apply();
    }
}
