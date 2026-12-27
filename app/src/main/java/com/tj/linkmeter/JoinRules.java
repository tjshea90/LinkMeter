package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/JoinRulesTest.java). Round 72 (docs/WIFI_FOLLOWS_HOTSPOT.md, last section): what the TABLET does
 * from the moment "Hotspot on" is pressed until it is on the phone's hotspot ({@link HotspotJoin} carries it out).
 *
 * <p>Why there is anything to do: Android 10 looks for saved networks by itself only 20, 40, 80 and then 160 seconds apart while the tablet is
 * on none, so a hotspot that came up just after such a look was found minutes later, unless somebody had Android's Wi-Fi settings open (they
 * look every 10 seconds). So from the press on, somebody looks all the time, and the looking ends the moment the tablet has joined:
 * <ul>
 *   <li>{@link How#PAGE}: Android's own Wi-Fi settings are opened at the press. They hold the Wi-Fi switch (an app may not switch it on Android
 *       10) and look every 10 seconds, with no permission needed; LinkMeter closes them itself once the tablet has joined.</li>
 *   <li>{@link How#QUIET}: the Wi-Fi is on already and Android lets LinkMeter ask for looks: no screen at all, unless they do not find a hotspot that
 *       the phone says is on ({@link #pageAfterAll}).</li>
 * </ul>
 * Battery: nothing here outlives {@link #LIMIT_MS}, a dark tablet screen, the join, or a phone that refused.
 */
final class JoinRules {
    private JoinRules() {}

    /** How the tablet gets onto the hotspot after the press. */
    enum How { NONE, PAGE, QUIET }

    /** Why the tablet stopped looking. */
    enum End {
        /** The tablet is on a Wi-Fi network. */
        JOINED,
        /** The user pressed Stop. */
        STOPPED,
        /** The screen that shows it was left (another tab, another app), or was not in front to begin with. */
        LEFT,
        /** The phone did not switch its hotspot on (or was not reached): there is nothing to join. */
        REFUSED,
        /** {@link JoinRules#LIMIT_MS} is over. */
        TIME,
        /** The tablet's screen went dark. */
        SCREEN_OFF,
        /** The user came back from Android's Wi-Fi settings with the Wi-Fi still off. */
        WIFI_STILL_OFF,
        /** There was nothing to do (on a network already, the setting is off, or the state is not known). */
        NOTHING
    }

    /** The tablet stops looking this long after the press, whatever else (a phone in airplane mode needs up to half a minute). */
    static final long LIMIT_MS = 120_000L;
    /** How often the tablet looks at itself (is it on a network, is the screen on). No radio is used for this. */
    static final long TICK_MS = 1_000L;
    /** A screen that LinkMeter opened and that did not come in front within this time counts as not opened. */
    static final long PAGE_MS = 2_500L;

    /**
     * Looks that LinkMeter asks for itself (QUIET): Android 10 grants an app in front four in two minutes, so they are spent where they can
     * find something: none before the hotspot can be up, one as soon as the phone says it is on, then further and further apart.
     */
    static final int LOOKS = 4;
    private static final long[] GAPS_MS = {5_000L, 6_000L, 10_000L, 20_000L};
    /** The last look is kept for the phone's "on", unless that has not come this long after the look before. */
    static final long KEEP_LAST_MS = 60_000L;
    /** The phone has just said "on": no second look this soon after one (it is still running). */
    static final long LOOK_TAKES_MS = 3_000L;
    /** LinkMeter's looks since the phone said "on" (one or two of them in this time) and the joining after them take less than this, if the hotspot was found. */
    static final long FOUND_MS = 10_000L;
    /** After this long without a join, with every look spent or refused, Wi-Fi settings are offered on the card (a button, not opened by itself). */
    static final long OFFER_PAGE_MS = 25_000L;

    /**
     * At the press. follow: the user lets LinkMeter switch the tablet's Wi-Fi with the hotspot (Settings). wifiOn: the tablet's Wi-Fi now (after
     * the quiet ways of switching it on were tried), null when Android does not say. onNetwork: the tablet is on a Wi-Fi network. canLook:
     * Android would take a look asked by LinkMeter (location permission given and location on).
     */
    static How how(boolean follow, Boolean wifiOn, boolean onNetwork, boolean canLook) {
        if (wifiOn == null || onNetwork) {
            return How.NONE; // on a network already (the hotspot itself, or a router that is not LinkMeter's to leave)
        }
        if (!wifiOn) {
            return follow ? How.PAGE : How.NONE;
        }
        if (canLook) {
            return How.QUIET;
        }
        return follow ? How.PAGE : How.NONE;
    }

    /**
     * Is it time for a look of LinkMeter's own? done: looks asked so far. sinceLast: time since the last one (since the press when there was
     * none). sincePhoneOn: time since the phone said its hotspot is on, negative while it has not. lastBeforePhoneOn: no look was asked since then.
     */
    static boolean lookNow(int done, long sinceLast, long sincePhoneOn, boolean lastBeforePhoneOn) {
        if (done >= LOOKS) {
            return false;
        }
        if (sincePhoneOn >= 0 && lastBeforePhoneOn && (done == 0 || sinceLast >= LOOK_TAKES_MS)) {
            return true;
        }
        return sinceLast >= (done == LOOKS - 1 && sincePhoneOn < 0 ? KEEP_LAST_MS : GAPS_MS[done]);
    }

    /**
     * QUIET did not do it: are Android's Wi-Fi settings to be opened after all? They look every 10 seconds, LinkMeter only four times in two minutes. Only
     * once the phone has said that its hotspot is on, and when LinkMeter's own looks since then have had their time, or it has none left to ask for (done:
     * looks asked so far). sinceFirst: time since the first look asked after the phone's word, negative when there was none.
     */
    static boolean pageAfterAll(boolean canLook, int done, boolean phoneOn, long sinceFirst) {
        return phoneOn && (sinceFirst >= FOUND_MS || !canLook || sinceFirst < 0 && done >= LOOKS);
    }

    /** Is the looking over? null: go on. Joining is asked first: it counts even in the last second. */
    static End over(boolean joined, boolean screenOn, long sincePress) {
        if (joined) {
            return End.JOINED;
        }
        if (!screenOn) {
            return End.SCREEN_OFF;
        }
        return sincePress >= LIMIT_MS ? End.TIME : null;
    }

    /**
     * Are Android's Wi-Fi settings offered on the card (a button)? canLook as in {@link #how}: without it nobody looks at all once those settings
     * were left, so they are offered at once; with it, once LinkMeter's own looks had their chance.
     */
    static boolean offersPage(boolean pageOpen, boolean canLook, long sincePress) {
        return !pageOpen && (!canLook || sincePress >= OFFER_PAGE_MS);
    }

    /**
     * Does LinkMeter close Android's Wi-Fi settings it had opened? Yes when their job is done (joined), when there is nothing to join (refused),
     * when the user said so (stopped) and when nobody looks at them any more (a dark screen: the next look at the tablet shows LinkMeter). Not
     * when only the time is over: the user may be in the middle of something there.
     */
    static boolean closesPage(End e) {
        return e == End.JOINED || e == End.REFUSED || e == End.STOPPED || e == End.SCREEN_OFF;
    }

    // ------------------------------------------------------------------------------------------------ words

    /** What is said on top of Android's Wi-Fi settings as they open. */
    static String pageHint(boolean wifiOn) {
        return wifiOn ? "Looking for the phone's hotspot. LinkMeter comes back by itself once the tablet has joined."
                : "Turn Wi-Fi on here. LinkMeter comes back by itself once the tablet has joined the hotspot.";
    }

    /** The tablet's half of the card while the hotspot is being turned on. wifiOn: null when Android does not say. */
    static String tabletLine(Boolean wifiOn, boolean pageOpen) {
        if (Boolean.FALSE.equals(wifiOn)) {
            return pageOpen ? "Tablet: turn its Wi-Fi on in the settings that opened." : "Tablet: its Wi-Fi is off.";
        }
        return "Tablet: looking for the hotspot…";
    }

    /** The tablet has joined a network. Which one is known only when the phone has answered over it: another saved network may have been first. */
    static final String JOINED_LINE = "Tablet: on Wi-Fi, asking the phone over it.";

    /** The phone's half. sent: the phone took the request; on: its status shows the hotspot on. */
    static String phoneLine(boolean sent, boolean on, boolean fromAirplane) {
        if (on) {
            return "Phone: its hotspot is on.";
        }
        if (!sent) {
            return "Phone: being asked…";
        }
        return fromAirplane ? "Phone: ending airplane mode and starting its hotspot…" : "Phone: starting its hotspot…";
    }

    /** The line under the switches when the tablet stopped looking; "" when there is nothing to say (joined, or another line says it). */
    static String endWords(End e) {
        switch (e) {
            case TIME:
                return "The tablet has not found the phone's hotspot in two minutes and stopped looking.";
            case WIFI_STILL_OFF:
                return "The tablet's Wi-Fi is still off, so it cannot join the phone's hotspot.";
            case STOPPED:
                return "The tablet stopped looking for the hotspot. The phone's switch is not changed by that.";
            default:
                return "";
        }
    }
}
