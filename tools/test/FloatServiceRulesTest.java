package com.tj.linkmeter;

/**
 * Tests the pure parts of "Accessibility on demand" (docs/FLOATING_PHONE.md): AccessList (the two edits the app makes to Android's list of
 * enabled accessibility services, and nothing else) and FloatServiceRules (when the floating phone's service should be on, and when the floating phone
 * listens to the phone). Every combination of the inputs is checked against a second, independent way of working the answer out. Not part of the app.
 */
public final class FloatServiceRulesTest {
    private static int checks;
    private static int fails;

    private FloatServiceRulesTest() {}

    private static void eq(Object want, Object got, String what) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": wanted " + want + " but got " + got);
        }
    }

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    private static final String MINE_SHORT = "com.tj.linkmeter/.FloatingPhoneAccess";
    private static final String MINE_LONG = "com.tj.linkmeter/com.tj.linkmeter.FloatingPhoneAccess";
    private static final String OTHER = "com.tj.launcher/com.tj.launcher.TjAccessibilityService";
    private static final String THIRD = "com.example.reader/.Service";

    public static void main(String[] args) {
        forms();
        add();
        remove();
        wantOn();
        wantsWatch();
        words();
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static void forms() {
        eq("com.tj.linkmeter/com.tj.linkmeter.FloatingPhoneAccess", AccessList.longForm(MINE_SHORT), "short form becomes the long one");
        eq(MINE_LONG, AccessList.longForm(MINE_LONG), "the long form stays");
        eq("", AccessList.longForm(null), "null is empty");
        eq("nonsense", AccessList.longForm(" nonsense "), "an entry without a slash is only trimmed");
        yes(AccessList.contains(OTHER + ":" + MINE_SHORT, MINE_LONG), "found by the long form when the list has the short one");
        yes(AccessList.contains(OTHER + ":" + MINE_LONG, MINE_SHORT), "found by the short form when the list has the long one");
        yes(!AccessList.contains(OTHER, MINE_SHORT), "not found when it is not there");
        yes(!AccessList.contains("", MINE_SHORT) && !AccessList.contains(null, MINE_SHORT), "an empty list holds nothing");
        yes(!AccessList.contains("com.tj.linkmeter/.FloatingPhoneAccess2", MINE_SHORT), "a longer class name is another service");
        yes(!AccessList.contains("xcom.tj.linkmeter/.FloatingPhoneAccess", MINE_SHORT), "another package is another service");
    }

    private static void add() {
        eq(MINE_SHORT, AccessList.add("", MINE_SHORT), "into an empty list");
        eq(MINE_SHORT, AccessList.add(null, MINE_SHORT), "into a missing list");
        eq(OTHER + ":" + MINE_SHORT, AccessList.add(OTHER, MINE_SHORT), "after the one that is there");
        eq(OTHER + ":" + THIRD + ":" + MINE_SHORT, AccessList.add(OTHER + ":" + THIRD, MINE_SHORT), "after two");
        eq(OTHER + ":" + MINE_LONG, AccessList.add(OTHER + ":" + MINE_LONG, MINE_SHORT), "already there in the long form: the list is returned as it was");
        eq(OTHER + ":" + MINE_SHORT, AccessList.add(OTHER + ":", MINE_SHORT), "a trailing colon is not doubled");
        eq(OTHER, AccessList.add(OTHER, ""), "an empty entry adds nothing");
        eq("", AccessList.add(null, null), "nothing into nothing");
    }

    private static void remove() {
        eq(OTHER, AccessList.remove(OTHER + ":" + MINE_SHORT, MINE_SHORT), "mine last");
        eq(OTHER, AccessList.remove(MINE_LONG + ":" + OTHER, MINE_SHORT), "mine first, written the other way");
        eq(OTHER + ":" + THIRD, AccessList.remove(OTHER + ":" + MINE_SHORT + ":" + THIRD, MINE_LONG), "mine in the middle: the others keep their order");
        eq("", AccessList.remove(MINE_SHORT, MINE_LONG), "the only one");
        eq(OTHER, AccessList.remove(OTHER, MINE_SHORT), "not there: the list is returned as it was");
        eq("", AccessList.remove(null, MINE_SHORT), "no list");
        eq(OTHER, AccessList.remove(MINE_SHORT + ":" + MINE_LONG + ":" + OTHER, MINE_SHORT), "twice in the list: both go");
        // the other services are never touched, not even their spelling
        String keep = "a.b/.C:" + OTHER + ":d.e/f.G";
        eq(keep, AccessList.remove(keep + ":" + MINE_SHORT, MINE_SHORT), "the others keep their own spelling");
        // add then remove gives back the list it started with
        for (String start : new String[] {"", OTHER, OTHER + ":" + THIRD}) {
            eq(start, AccessList.remove(AccessList.add(start, MINE_SHORT), MINE_SHORT), "add then remove, start '" + start + "'");
        }
    }

    private static boolean wantOnSecondWay(boolean floatOn, boolean callsWatch, boolean callOn, boolean pinned, boolean textOpen, long since) {
        boolean asked = pinned || textOpen;
        boolean busy = callOn || (since >= 0 && since < 90_000);
        return asked || (floatOn && callsWatch && busy);
    }

    private static void wantOn() {
        long[] sinces = {0, 1, 89_999, 90_000, 90_001, 1_000_000, Long.MAX_VALUE / 4, -1};
        boolean[] tf = {false, true};
        for (boolean floatOn : tf) {
            for (boolean calls : tf) {
                for (boolean callOn : tf) {
                    for (boolean pinned : tf) {
                        for (boolean text : tf) {
                            for (long s : sinces) {
                                eq(wantOnSecondWay(floatOn, calls, callOn, pinned, text, s), FloatServiceRules.wantOn(floatOn, calls, callOn, pinned, text, s),
                                        "wantOn floatOn=" + floatOn + " calls=" + calls + " callOn=" + callOn + " pinned=" + pinned + " text=" + text + " since=" + s);
                            }
                        }
                    }
                }
            }
        }
        yes(!FloatServiceRules.wantOn(true, true, false, false, false, FloatServiceRules.LINGER_MS), "the moment the linger is over it goes off");
        yes(FloatServiceRules.wantOn(true, true, false, false, false, FloatServiceRules.LINGER_MS - 1), "one millisecond before, it is still on");
        yes(!FloatServiceRules.wantOn(true, true, false, false, false, Long.MAX_VALUE / 4), "no reason ever: off");
        yes(FloatServiceRules.wantOn(false, false, false, true, false, Long.MAX_VALUE / 4), "Show the phone now needs it whatever the pop-up switch says");
        yes(!FloatServiceRules.wantOn(false, true, true, false, false, 0), "with the pop-up switched off a call alone does not switch it on");
        yes(!FloatServiceRules.wantOn(true, false, true, false, false, 0), "before the user ever used calls nothing is wanted");
    }

    private static void wantsWatch() {
        boolean[] tf = {false, true};
        for (boolean floatOn : tf) {
            for (boolean pinned : tf) {
                for (boolean text : tf) {
                    for (boolean pad : tf) {
                        for (boolean lit : tf) {
                            // the independent working-out: listen when a card can be wanted, and never with the tablet's screen off
                            boolean cardWanted = floatOn || pinned || text || pad;
                            eq(lit && cardWanted, FloatServiceRules.wantsWatch(floatOn, pinned, text, pad, lit),
                                    "wantsWatch " + floatOn + pinned + text + pad + lit);
                        }
                    }
                }
            }
        }
        yes(!FloatServiceRules.wantsWatch(false, false, false, false, true), "with the switch off and nothing asked for, the floating phone does not listen to the phone at all");
        yes(FloatServiceRules.wantsWatch(false, false, false, true, true), "an open dial pad listens (its buttons start a request that must be heard)");
        // round 55 (T1): with the tablet's screen off nothing can be seen, so nothing listens, whatever is open or switched on
        yes(!FloatServiceRules.wantsWatch(true, true, true, true, false), "the tablet's screen off: the floating phone lets go of the phone, even with every reason on");
        yes(FloatServiceRules.wantsWatch(true, false, false, false, true), "the screen on again with the pop-up on: it listens again");
        for (boolean up : tf) {
            for (boolean lit : tf) {
                eq(up && lit, FloatServiceRules.textWatch(up, lit), "textWatch " + up + lit);
                eq(up && lit, FloatServiceRules.cardTick(up, lit), "cardTick " + up + lit);
            }
        }
        yes(!FloatServiceRules.textWatch(true, false), "the texting card up with the screen off: no waiting request for news");
        yes(!FloatServiceRules.cardTick(true, false), "the phone card up with the screen off: its clock does not tick");
    }

    private static void words() {
        String off = FloatServiceRules.stateLine(false, true, true);
        yes(off.startsWith("Off (the default)") && off.contains("only when you switch it on yourself"), "off line says it is the default and only the user switches it on: " + off);
        String need = FloatServiceRules.stateLine(true, false, false);
        yes(need.contains("one-time permission") && need.contains("adb command") && need.contains("nothing changes")
                && need.contains("only when you switch it on yourself"), "needs-permission line: " + need);
        String onNow = FloatServiceRules.stateLine(true, true, true);
        String offNow = FloatServiceRules.stateLine(true, true, false);
        yes(onNow.contains("on now") && offNow.contains("off now"), "the two on-demand lines say which state it is in");
        for (String t : new String[] {off, need, onNow, offNow}) {
            yes(t.chars().allMatch(c -> c >= 32 && c < 127), "plain ASCII: " + t);
        }
    }
}
