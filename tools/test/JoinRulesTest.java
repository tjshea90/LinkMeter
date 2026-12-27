package com.tj.linkmeter;

import com.tj.linkmeter.JoinRules.End;
import com.tj.linkmeter.JoinRules.How;

/**
 * Tests JoinRules (round 72): the tablet's half of "Hotspot on". Every combination of the press against the rule written another way round;
 * then whole presses simulated second by second against a pretend Android 10 (its own looks 20, 40, 80, 160 s apart, four looks in two minutes
 * for an app): never more looks than Android grants, how long until the tablet has joined, and that nothing goes on after the end. Not part of
 * the app.
 */
public final class JoinRulesTest {
    private static int checks;
    private static int fails;

    private JoinRulesTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    private static void eq(Object want, Object got, String what) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": wanted " + want + " but got " + got);
        }
    }

    public static void main(String[] args) {
        press();
        ends();
        looks();
        offers();
        presses();
        words();
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    private static void press() {
        eq(How.PAGE, JoinRules.how(true, false, false, false), "Tj's morning: Wi-Fi off, no location permission: Android's settings at the press");
        eq(How.PAGE, JoinRules.how(true, false, false, true), "Wi-Fi off: only Android's settings have the switch");
        eq(How.QUIET, JoinRules.how(true, true, false, true), "Wi-Fi on, looks allowed: no screen");
        eq(How.PAGE, JoinRules.how(true, true, false, false), "Wi-Fi on, looks not allowed: Android's settings look");
        eq(How.NONE, JoinRules.how(false, false, false, true), "the setting off: the Wi-Fi is left alone");
        eq(How.QUIET, JoinRules.how(false, true, false, true), "the setting off: looking switches nothing");
        Boolean[] states = {Boolean.TRUE, Boolean.FALSE, null};
        boolean[] tf = {true, false};
        for (boolean follow : tf) {
            for (Boolean on : states) {
                for (boolean network : tf) {
                    for (boolean can : tf) {
                        How h = JoinRules.how(follow, on, network, can);
                        String where = "follow=" + follow + " on=" + on + " network=" + network + " can=" + can + " = " + h;
                        yes(!(network || on == null) || h == How.NONE, "on a network or not known: nothing. " + where);
                        yes(h != How.PAGE || follow, "a screen only when the user lets the Wi-Fi follow. " + where);
                        yes(h != How.QUIET || (Boolean.TRUE.equals(on) && can), "quiet looks need the Wi-Fi on and the permission. " + where);
                        yes(h != How.NONE || network || on == null || !follow, "with the setting on, a tablet without a network always gets help. " + where);
                    }
                }
            }
        }
    }

    private static void ends() {
        eq(End.JOINED, JoinRules.over(true, true, 0), "joined at once");
        eq(End.JOINED, JoinRules.over(true, true, JoinRules.LIMIT_MS + 5000), "joined in the last moment still counts");
        eq(End.JOINED, JoinRules.over(true, false, 1000), "joined behind a dark screen counts");
        eq(End.SCREEN_OFF, JoinRules.over(false, false, 1000), "a dark screen ends it");
        eq(End.TIME, JoinRules.over(false, true, JoinRules.LIMIT_MS), "the time ends it");
        eq(null, JoinRules.over(false, true, JoinRules.LIMIT_MS - 1), "until then it goes on");
        for (End e : End.values()) {
            boolean closes = e == End.JOINED || e == End.REFUSED || e == End.STOPPED || e == End.SCREEN_OFF;
            eq(closes, JoinRules.closesPage(e), "closes Android's settings at " + e);
        }
    }

    private static void looks() {
        yes(!JoinRules.lookNow(0, 4_999, -1, true), "no look before the hotspot can be up");
        yes(JoinRules.lookNow(0, 5_000, -1, true), "the first look 5 s after the press");
        yes(JoinRules.lookNow(0, 100, 0, true), "the phone says on: a look at once, however soon");
        yes(!JoinRules.lookNow(1, 1_000, 0, true), "but not on top of one that is still running");
        yes(JoinRules.lookNow(1, JoinRules.LOOK_TAKES_MS, 2_000, true), "right after that one");
        yes(!JoinRules.lookNow(1, JoinRules.LOOK_TAKES_MS, 9_000, false), "one look for the news, then the usual distances");
        for (int n = JoinRules.LOOKS; n < 9; n++) {
            yes(!JoinRules.lookNow(n, 9_000_000L, 0, true), "never more than Android grants: " + n);
        }
        yes(!JoinRules.pageAfterAll(true, 4, false, -1) && !JoinRules.pageAfterAll(false, 0, false, -1), "no settings before the phone's hotspot is on: there is nothing to find");
        yes(!JoinRules.pageAfterAll(true, 1, true, -1) && !JoinRules.pageAfterAll(true, 4, true, JoinRules.FOUND_MS - 1), "LinkMeter's own looks come first and have their time");
        yes(JoinRules.pageAfterAll(true, 2, true, JoinRules.FOUND_MS), "then the settings, which look every 10 s");
        yes(JoinRules.pageAfterAll(false, 0, true, -1), "at once when Android refuses LinkMeter's looks");
        yes(JoinRules.pageAfterAll(true, JoinRules.LOOKS, true, -1), "and when all of them were spent before the hotspot was up");
        yes(JoinRules.lookNow(1, JoinRules.FOUND_MS - 4_000, JoinRules.FOUND_MS - 4_000, false), "two looks of LinkMeter's own fit into that time");
        int last = JoinRules.LOOKS - 1;
        yes(!JoinRules.lookNow(last, JoinRules.KEEP_LAST_MS - 1, -1, true), "the last look is kept for the phone's news");
        yes(JoinRules.lookNow(last, JoinRules.LOOK_TAKES_MS, 0, true), "and spent on it");
        yes(JoinRules.lookNow(last, JoinRules.KEEP_LAST_MS, -1, true), "but not kept for ever");
        long before = 0;
        for (int n = 0; n < JoinRules.LOOKS; n++) {
            long gap = 0;
            while (!JoinRules.lookNow(n, gap, 9_000, false)) {
                gap += 100;
            }
            yes(gap >= before, "the looks get further apart: " + gap);
            yes(gap >= JoinRules.LOOK_TAKES_MS, "a look has time to end: " + gap);
            before = gap;
        }
    }

    private static void offers() {
        yes(!JoinRules.offersPage(true, false, 60_000), "not while they are open");
        yes(!JoinRules.offersPage(false, true, JoinRules.OFFER_PAGE_MS - 1), "LinkMeter's own looks have their chance first");
        yes(JoinRules.offersPage(false, true, JoinRules.OFFER_PAGE_MS), "then they are offered");
        yes(JoinRules.offersPage(false, false, 0), "nobody else looks: offered at once");
        yes(JoinRules.OFFER_PAGE_MS < JoinRules.LIMIT_MS, "offered before the end");
    }

    /** One press against a pretend Android 10. Returns the second the tablet joined, or -1. */
    private static long run(How how, long hotspotUpAt, long statusSeesItAt, boolean withLinkMeter) {
        long androidNext = 0; // Android looks as the Wi-Fi comes on (or has just looked: the worst case), then 20, 40, 80, 160 s apart
        long androidGap = 20_000;
        int asked = 0;
        long lastAsk = 0;
        long[] granted = new long[64];
        long phoneOnAt = -1;
        for (long t = 0; t <= 600_000; t += JoinRules.TICK_MS) {
            if (withLinkMeter && JoinRules.over(false, true, t) != null) {
                withLinkMeter = false; // over: from here on only Android itself
            }
            if (phoneOnAt < 0 && t >= statusSeesItAt) {
                phoneOnAt = t;
            }
            boolean look = false;
            if (t >= androidNext) {
                look = true;
                androidNext = t + androidGap;
                androidGap = Math.min(androidGap * 2, 160_000);
            }
            if (withLinkMeter && how == How.PAGE && t % 10_000 == 2_000) {
                look = true; // Android's Wi-Fi settings on screen
            }
            if (withLinkMeter && how == How.QUIET && JoinRules.lookNow(asked, t - lastAsk, phoneOnAt < 0 ? -1 : t - phoneOnAt, lastAsk <= phoneOnAt)) {
                granted[asked++] = t;
                lastAsk = t;
                look = true;
                yes(asked <= 4, "Android grants four in two minutes");
            }
            if (look && t >= hotspotUpAt) {
                return t + 3_000; // the look itself, then joining
            }
        }
        return -1;
    }

    private static void presses() {
        long worstOld = 0;
        long worstPage = 0;
        long worstQuiet = 0;
        for (long up = 2_000; up <= 65_000; up += 500) {
            long old = run(How.NONE, up, up + 3_000, false) - up;
            long page = run(How.PAGE, up, up + 3_000, true) - up;
            long quiet = run(How.QUIET, up, up + 3_000, true) - up;
            worstOld = Math.max(worstOld, old);
            worstPage = Math.max(worstPage, page);
            worstQuiet = Math.max(worstQuiet, quiet);
            yes(page <= old && quiet <= old, "never later than without LinkMeter: hotspot up after " + up + " ms: " + old + " / " + page + " / " + quiet);
            yes(page <= 14_000, "Android's settings open: joined within 14 s of the hotspot being up (after " + up + " ms): " + page);
            // the status brings the news within 3 s, and a look follows it at once unless one is running
            yes(quiet <= 14_000, "quiet: joined within 14 s of the hotspot being up (after " + up + " ms): " + quiet);
        }
        yes(worstOld > 60_000, "Android alone takes more than a minute at its worst: " + worstOld);
        System.out.println("worst wait for a hotspot that is up: Android alone " + worstOld / 1000 + " s, its settings open " + worstPage / 1000
                + " s, LinkMeter's own looks " + worstQuiet / 1000 + " s");
    }

    private static void words() {
        eq("Tablet: turn its Wi-Fi on in the settings that opened.", JoinRules.tabletLine(false, true), "the one tap that is needed");
        eq("Tablet: its Wi-Fi is off.", JoinRules.tabletLine(false, false), "no claim of a screen that is not there");
        for (Boolean on : new Boolean[] {Boolean.TRUE, null}) {
            yes(JoinRules.tabletLine(on, true).contains("looking"), "looking");
        }
        yes(JoinRules.phoneLine(true, true, true).contains("is on"), "on only once the phone says so");
        for (boolean sent : new boolean[] {true, false}) {
            for (boolean air : new boolean[] {true, false}) {
                yes(!JoinRules.phoneLine(sent, false, air).contains("is on"), "never on before that");
            }
        }
        yes(JoinRules.pageHint(false).startsWith("Turn Wi-Fi on"), "the hint leads with the tap");
        yes(!JoinRules.pageHint(true).contains("Turn Wi-Fi on"), "and does not ask for a tap that is not needed");
        for (End e : End.values()) {
            boolean said = e == End.TIME || e == End.WIFI_STILL_OFF || e == End.STOPPED;
            eq(said, !JoinRules.endWords(e).isEmpty(), "words at " + e);
        }
    }
}
