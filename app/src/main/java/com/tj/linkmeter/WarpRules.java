package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/WarpRulesTest.java). Round 72 (docs/WARP.md): the WARP switch for Cloudflare's 1.1.1.1 app on the
 * phone. Android gives no app the right to connect ANOTHER app's VPN; the one door 1.1.1.1 has is its own tile in the phone's quick settings,
 * which the shell (Shizuku) may press ({@link WarpHelper}). A press is a toggle and says nothing about what came of it, so everything here goes by
 * the VPN Android really has up, and whose it is.
 */
final class WarpRules {
    private WarpRules() {}

    /** Cloudflare's app, as Google Play has it ("1.1.1.1 + WARP: Safer Internet"). */
    static final String PACKAGE = "com.cloudflare.onedotonedotonedotone";

    // What holds the phone's one VPN place, as the phone's status says it ("warp": {"st": ...}); nothing at all = the app is not installed.
    static final String OFF = "off";
    static final String ON = "on";
    /** 1.1.1.1 is connected, but only for names (its "1.1.1.1" mode): the traffic itself does not go through WARP. */
    static final String DNS = "dns";
    /** Another app's VPN. */
    static final String OTHER = "other";
    /** LinkMeter's own (the phone's Activity Log). */
    static final String OURS = "own";
    static final String NOT_KNOWN = "?";

    /**
     * vpn: a VPN is up. owner: the app (uid) it belongs to, negative while not known. warp: 1.1.1.1's uid. me: LinkMeter's. everything: the VPN
     * takes the traffic, not only a few addresses ({@link #takesTraffic}).
     */
    static String state(boolean vpn, int owner, int warp, int me, boolean everything) {
        if (!vpn) {
            return OFF;
        }
        if (owner < 0) {
            return NOT_KNOWN;
        }
        if (owner == warp) {
            return everything ? ON : DNS;
        }
        return owner == me ? OURS : OTHER;
    }

    /**
     * Does a VPN with these routes carry the traffic? WARP takes the whole internet (one route for everything, or a few big blocks around the
     * private addresses); the 1.1.1.1 mode takes single addresses, those of its DNS. No routes known: taken as everything, the usual case.
     */
    static boolean takesTraffic(int[] prefixLengths) {
        if (prefixLengths == null || prefixLengths.length == 0) {
            return true;
        }
        for (int p : prefixLengths) {
            if (p <= 8) {
                return true;
            }
        }
        return false;
    }

    /** Is what was asked for true now? null: not known. (Asked "on", the 1.1.1.1 mode counts as connected; {@link #said} tells the difference.) */
    static Boolean reached(boolean on, String state) {
        if (NOT_KNOWN.equals(state) || state.isEmpty()) {
            return null;
        }
        boolean connected = ON.equals(state) || DNS.equals(state);
        return connected == on;
    }

    /** The helper pressed the tile and the VPN did not follow. */
    static String didNot(boolean on) {
        return "the 1.1.1.1 app did not " + (on ? "connect" : "disconnect") + ". Open that app on the phone once and "
                + (on ? "connect there; after that this switch can do it" : "look what it says");
    }

    /** What to do about the phone's lock screen, which no press of a tile gets past. */
    enum Lock {
        /** Not locked, or nothing has to be pressed. */
        LEAVE,
        /** Unlock it with the PIN saved for that, and lock it again afterwards. */
        OPEN,
        /** Locked, and no PIN may be typed: said at once, instead of after a press that cannot arrive. */
        REFUSE
    }

    /**
     * there: what was asked for is true already. shown: a lock screen that wants a PIN is on show. locked: Android would ask for the PIN now
     * (not while something trusted keeps the phone open). mayType: LinkMeter has a PIN and may type it.
     */
    static Lock lock(boolean there, boolean shown, boolean locked, boolean mayType) {
        if (there || !shown) {
            return Lock.LEAVE;
        }
        return mayType ? Lock.OPEN : locked ? Lock.REFUSE : Lock.LEAVE;
    }

    /** Only a plain component name goes into the shell's command line. */
    static boolean plainComponent(String flat) {
        return flat != null && flat.matches("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+");
    }

    /**
     * Is the tile among the phone's quick settings? setting: Android's own list of them ("internet,bt,custom(com.a/.B),..."). A tile may be
     * written with the short or the full class name.
     */
    static boolean hasTile(String setting, String pkg, String cls) {
        if (setting == null) {
            return false;
        }
        String shortCls = cls.startsWith(pkg + ".") ? cls.substring(pkg.length()) : cls;
        for (String t : setting.split(",")) {
            String s = t.trim();
            if (s.equals("custom(" + pkg + "/" + shortCls + ")") || s.equals("custom(" + pkg + "/" + cls + ")")) {
                return true;
            }
        }
        return false;
    }

    /** What the helper's answer means, as the sentence for the user. on: what was asked for. */
    static SwitchWords.Said said(boolean on, String helperLine) {
        String line = helperLine == null ? "" : helperLine.trim();
        if (SwitchWords.ok(line)) {
            String rest = SwitchWords.afterWord(line);
            if (on && rest.startsWith(DNS)) {
                return new SwitchWords.Said(true, "The 1.1.1.1 app is connected, but only for DNS. For WARP choose \"1.1.1.1 with WARP\" in that app on the phone.");
            }
            return new SwitchWords.Said(true, on ? "WARP is on." : "WARP is off.");
        }
        return new SwitchWords.Said(false, SwitchWords.dot("WARP could not be switched " + (on ? "on" : "off") + ": " + SwitchWords.afterWord(line)));
    }

    // ------------------------------------------------------------------------------------------------ the tablet's line

    /** Is the switch shown as on? */
    static boolean shownOn(String state) {
        return ON.equals(state) || DNS.equals(state);
    }

    /** May the switch be used? Not while the phone's VPN place is LinkMeter's own, nor while nobody can say what is there. */
    static boolean usable(String state) {
        return !OURS.equals(state) && !NOT_KNOWN.equals(state);
    }

    /** The line under the switch. fastWifi: this tablet's internet goes through Fast Wi-Fi now. */
    static String words(String state, boolean fastWifi) {
        switch (state) {
            case ON:
                return fastWifi ? "On. The phone's internet and this tablet's Fast Wi-Fi go through Cloudflare."
                        : "On, for the phone's own internet. This tablet's hotspot internet does not go through it; Fast Wi-Fi does.";
            case DNS:
                return "Only 1.1.1.1's DNS is on. For WARP choose \"1.1.1.1 with WARP\" in that app on the phone.";
            case OTHER:
                return "Off. Another VPN is on at the phone, and Android has room for one.";
            case OURS:
                return "The phone's Activity Log is using the one VPN place Android has.";
            case NOT_KNOWN:
                return "A VPN is on at the phone; whose it is could not be read.";
            default:
                return "Off.";
        }
    }
}
