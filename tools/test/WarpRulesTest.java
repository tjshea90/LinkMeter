package com.tj.linkmeter;

/**
 * Tests WarpRules (round 72, docs/WARP.md): whose VPN is up and what it carries, when a press is right, what may reach the shell, and the words.
 * Not part of the app.
 */
public final class WarpRulesTest {
    private static int checks;
    private static int fails;

    private WarpRulesTest() {}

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

    private static final String[] STATES = {WarpRules.OFF, WarpRules.ON, WarpRules.DNS, WarpRules.OTHER, WarpRules.OURS, WarpRules.NOT_KNOWN};

    public static void main(String[] args) {
        int warp = 10234;
        int me = 10300;
        for (int owner : new int[] {-1, 0, warp, me, 10111}) {
            for (boolean all : new boolean[] {true, false}) {
                eq(WarpRules.OFF, WarpRules.state(false, owner, warp, me, all), "no VPN up is off, whoever it was: " + owner);
            }
        }
        eq(WarpRules.ON, WarpRules.state(true, warp, warp, me, true), "1.1.1.1 carrying everything");
        eq(WarpRules.DNS, WarpRules.state(true, warp, warp, me, false), "1.1.1.1 carrying only names");
        eq(WarpRules.OTHER, WarpRules.state(true, 10111, warp, me, true), "somebody else's VPN is never called WARP");
        eq(WarpRules.OURS, WarpRules.state(true, me, warp, me, true), "LinkMeter's own");
        eq(WarpRules.NOT_KNOWN, WarpRules.state(true, -1, warp, me, true), "a VPN nobody has named yet is not known, not off");

        yes(WarpRules.takesTraffic(new int[] {0}), "one route for everything");
        yes(WarpRules.takesTraffic(new int[] {32, 24, 5, 6, 8}), "everything but the private addresses");
        yes(!WarpRules.takesTraffic(new int[] {32, 32, 30}), "only its DNS servers");
        yes(!WarpRules.takesTraffic(new int[] {9, 24}), "a company's few networks");
        yes(WarpRules.takesTraffic(new int[0]) && WarpRules.takesTraffic(null), "no routes known: the usual case");

        for (String s : STATES) {
            Boolean on = WarpRules.reached(true, s);
            Boolean off = WarpRules.reached(false, s);
            if (s.equals(WarpRules.NOT_KNOWN)) {
                yes(on == null && off == null, "not known is neither");
                continue;
            }
            yes(on != null && off != null && !on.equals(off), "either on or off: " + s);
            eq(s.equals(WarpRules.ON) || s.equals(WarpRules.DNS), on, "connected: " + s);
            eq(on, WarpRules.shownOn(s), "the switch shows what is: " + s);
        }
        yes(WarpRules.reached(true, "") == null, "a phone that says nothing");

        yes(WarpRules.plainComponent("com.cloudflare.onedotonedotonedotone/com.cloudflare.app.presentation.tile.QuickTile$X"), "a real component");
        for (String bad : new String[] {null, "", "a", "a/b;rm -rf /", "a/b c", "a/$(x)", "a/b`x`", "a/b\n", "a/b/c", "../a/b"}) {
            yes(!WarpRules.plainComponent(bad), "never reaches the shell: " + bad);
        }

        // the phone's lock screen, which swallows every press of a tile: opened with the saved PIN, or said at once; never touched without need
        eq(WarpRules.Lock.LEAVE, WarpRules.lock(false, false, false, true), "not locked: nothing is typed anywhere");
        eq(WarpRules.Lock.LEAVE, WarpRules.lock(true, true, true, true), "it is that way already: the phone is not opened for nothing");
        eq(WarpRules.Lock.OPEN, WarpRules.lock(false, true, true, true), "locked, and there is a PIN for it");
        eq(WarpRules.Lock.OPEN, WarpRules.lock(false, true, false, true), "the lock screen is on show, but would open by itself: swiped away");
        eq(WarpRules.Lock.REFUSE, WarpRules.lock(false, true, true, false), "locked for good: no press that cannot arrive");
        eq(WarpRules.Lock.LEAVE, WarpRules.lock(false, true, false, false), "not locked for good, no PIN: tried");
        yes(WarpRules.didNot(true).contains("connect there") && !WarpRules.didNot(false).contains("connect there"), "the hint fits what was asked");

        String list = "internet,bt,custom(com.a/.T), custom(com.b/com.b.x.T),flashlight";
        yes(WarpRules.hasTile(list, "com.a", "com.a.T"), "written short");
        yes(WarpRules.hasTile(list, "com.b", "com.b.x.T"), "written in full");
        yes(!WarpRules.hasTile(list, "com.a", "com.a.T2") && !WarpRules.hasTile(list, "com", "com.a.T"), "only the very tile");
        yes(!WarpRules.hasTile(null, "com.a", "com.a.T") && !WarpRules.hasTile("null", "com.a", "com.a.T"), "no list");

        eq("WARP is on.", WarpRules.said(true, "OK on 10234 99").text, "on");
        eq("WARP is off.", WarpRules.said(false, "OK off -1 0").text, "off");
        yes(WarpRules.said(true, "OK dns 10234 99").done && WarpRules.said(true, "OK dns 10234 99").text.contains("only for DNS"), "connected, but not WARP: said");
        SwitchWords.Said no = WarpRules.said(true, "ERR the 1.1.1.1 app did not connect. The phone is locked: unlock it and try again");
        yes(!no.done && no.text.startsWith("WARP could not be switched on: ") && no.text.endsWith("."), "a failure is one, with its reason: " + no.text);
        yes(!WarpRules.said(true, "").done && !WarpRules.said(true, null).done && !WarpRules.said(true, "Killed").done, "no answer is never a success");

        for (String s : STATES) {
            for (boolean fast : new boolean[] {true, false}) {
                String w = WarpRules.words(s, fast);
                yes(!w.isEmpty() && w.endsWith("."), "words: " + s);
                yes(w.startsWith("On") == s.equals(WarpRules.ON) || s.equals(WarpRules.DNS), "on is said only when it is: " + s);
            }
            eq(!s.equals(WarpRules.OURS) && !s.equals(WarpRules.NOT_KNOWN), WarpRules.usable(s), "usable: " + s);
        }
        follow();
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    private static FollowUp.Seen seen(String st, String said, boolean busy) {
        return new FollowUp.Seen(true, true, false, false, null, "", st, said, busy);
    }

    /** The follow-up of a press that was answered "Sent" (over the hotspot, where the VPN's start cuts the connection the answer would need). */
    private static void follow() {
        FollowUp f = FollowUp.of("warp_on");
        eq(null, f.look(seen(WarpRules.OFF, "", true)), "still at it");
        eq(null, f.look(seen(WarpRules.ON, "", true)), "up, but the phone is not through yet (it may still go down again)");
        eq(null, f.look(null), "one lost answer: the VPN's start cut it");
        eq(null, f.look(null), "two");
        eq(null, f.look(null), "silence is never a yes or a no");
        FollowUp.Outcome lost = f.giveUp();
        yes(!lost.ok && lost.text.contains("does not answer"), "not at the end either: " + lost.text);
        FollowUp.Outcome o = f.look(seen(WarpRules.ON, "WARP is on.", false));
        yes(o != null && o.ok && o.text.equals("WARP is on."), "done, in the phone's words");
        o = FollowUp.of("warp_on").look(seen(WarpRules.OFF, "WARP could not be switched on: x.", false));
        yes(o != null && !o.ok && o.text.contains("could not"), "a failure ends it at once, as one");
        o = FollowUp.of("warp_off").look(seen(WarpRules.OFF, "", false));
        yes(o != null && o.ok && o.text.equals("WARP is off."), "the state alone settles it");
        f = FollowUp.of("warp_off");
        eq(null, f.look(seen(WarpRules.ON, "", false)), "not yet");
        o = f.giveUp();
        yes(!o.ok && o.text.contains("its VPN is on"), "never confirmed: said so: " + o.text);
        eq(null, FollowUp.of("warp_on").look(new FollowUp.Seen(true, true, false, false)), "an older phone app says nothing about it");
    }
}
