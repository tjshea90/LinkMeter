package com.tj.linkmeter;

/**
 * Tests WifiBackRules (round 55, T4): what the tablet does when it joins a Wi-Fi network while a screen waits for the phone. Every combination
 * of the inputs against a second way of working the answer out, then Home's chain of looks (PollPace, as HomeTab runs it) simulated second by
 * second through a hotspot that goes away and comes back, with and without the news: how long until Home shows the phone again, and that the
 * news never adds a Bluetooth call (every one of those wakes a phone on Standby). Not part of the app.
 */
public final class WifiBackRulesTest {
    private static int checks;
    private static int fails;

    private WifiBackRulesTest() {}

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
        table();
        homeNights();
        kicks();
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    private static void table() {
        long[] start = {101L, 205L};
        yes(!WifiBackRules.news(101L, start) && !WifiBackRules.news(205L, start), "a network that was there when the listening began is not news");
        yes(WifiBackRules.news(306L, start), "a network that joined afterwards is news");
        yes(WifiBackRules.news(101L, new long[0]) && WifiBackRules.news(101L, null), "nothing there at the start: every network is news");
        boolean[] tf = {false, true};
        for (boolean polling : tf) {
            for (int misses = 0; misses <= 12; misses++) {
                for (boolean stopped : tf) {
                    for (boolean overHotspot : tf) {
                        boolean healthy = misses == 0 && !stopped && overHotspot;
                        eq(polling && !healthy, WifiBackRules.homeLooks(polling, misses, stopped, overHotspot),
                                "homeLooks polling=" + polling + " misses=" + misses + " stopped=" + stopped + " overHotspot=" + overHotspot);
                    }
                }
            }
        }
        yes(!WifiBackRules.homeLooks(false, 10, true, false), "Home not on screen: nothing");
        yes(!WifiBackRules.homeLooks(true, 0, false, true), "Home already hears the phone over its hotspot: nothing more");
        yes(WifiBackRules.homeLooks(true, 0, true, false), "Home stopped asking (five minutes over Bluetooth): one look over the hotspot");
        yes(WifiBackRules.homeLooks(true, 0, false, false), "the phone answered over Bluetooth: a look over the hotspot may find it back there");
        for (int f = -1; f <= 10; f++) {
            eq(f > 0, WifiBackRules.endsBackoff(f), "endsBackoff " + f);
        }
        yes(WifiBackRules.SETTLE_MS >= 300 && WifiBackRules.SETTLE_MS <= 2000, "the settle wait is short: " + WifiBackRules.SETTLE_MS);
    }

    // ------------------------------------------------------------------------------------------------ Home, simulated

    private static final long SEC = 1000L;
    private static final long MIN = 60 * SEC;
    private static final long BASE = 5000L; // Settings' default interval

    /** What the world looks like at a moment. */
    private interface World {
        /** The tablet is on the phone's hotspot and the phone answers there. */
        boolean hotspot(long now);

        /** The tablet is on SOME Wi-Fi network (the hotspot or another). */
        boolean onWifi(long now);
    }

    /** One run of Home's chain as HomeTab runs it (pollTask, PollPace, the 5-minute Bluetooth stop) plus, if asked, the round-55 news. */
    private static final class Home {
        final boolean news;
        final boolean btLink;
        int misses;
        long btSince = -1;
        long lastAction;
        boolean stopped;
        boolean lastOverHotspot;
        long next;
        int btCalls;
        int hotspotLooks;
        long firstBackAt = -1; // when the phone was shown again over the hotspot after it went away
        boolean wentAway;

        Home(boolean news, boolean btLink, long openedAt) {
            this.news = news;
            this.btLink = btLink;
            lastAction = openedAt;
            next = openedAt;
        }

        /** One look (Reach: the hotspot first, Bluetooth when the hotspot cannot connect and the link is set up). */
        void poll(long now, World w) {
            boolean ok;
            boolean bt = false;
            if (w.hotspot(now)) {
                ok = true;
                hotspotLooks++;
            } else if (btLink) {
                bt = true;
                btCalls++;
                ok = true; // a phone on Standby answers over Bluetooth
            } else {
                ok = false;
            }
            if (ok) {
                misses = 0;
            } else {
                misses++;
            }
            if (!bt) {
                btSince = -1;
            } else if (btSince < 0) {
                btSince = now;
            }
            lastOverHotspot = ok && !bt;
            if (!lastOverHotspot) {
                wentAway = true;
            } else if (wentAway && firstBackAt < 0) {
                firstBackAt = now;
            }
            long wait = PollPace.next(BASE, bt, now - lastAction, bt ? now - btSince : 0, misses, false);
            stopped = wait == PollPace.STOP;
            next = stopped ? Long.MAX_VALUE : now + wait;
        }

        /** The tablet joined a Wi-Fi network: WifiBack tells Home SETTLE_MS later (HomeTab.wifiBackLook). */
        void wifiBack(long now, World w) {
            if (!news || !WifiBackRules.homeLooks(true, misses, stopped, lastOverHotspot)) {
                return;
            }
            if (w.hotspot(now)) { // the look goes over the hotspot ONLY
                hotspotLooks++;
                poll(now, w); // answered there: the usual look, now, and the chain goes on from it
            }
            // not answered there: nothing changes (no Bluetooth call, a stopped chain stays stopped)
        }
    }

    /** Runs one Home through the day, second by second; joins are the moments the tablet joins a Wi-Fi network. */
    private static Home run(boolean news, boolean btLink, World w, long[] joins, long until) {
        return run(news, btLink, w, joins, until, 0);
    }

    /** @param touchEvery round 58 (T6): somebody touches the screen this often (0: never), which keeps the hotspot pace at the chosen one */
    private static Home run(boolean news, boolean btLink, World w, long[] joins, long until, long touchEvery) {
        Home h = new Home(news, btLink, 0);
        int j = 0;
        for (long t = 0; t <= until; t += SEC) {
            if (touchEvery > 0 && t % touchEvery == 0) {
                h.lastAction = t;
            }
            while (j < joins.length && t >= joins[j] + WifiBackRules.SETTLE_MS) {
                h.wifiBack(t, w);
                j++;
            }
            if (t >= h.next) {
                h.poll(t, w);
            }
        }
        return h;
    }

    private static void homeNights() {
        // A. Bluetooth link set up, the phone on Standby for ten minutes (hotspot off), Home open and untouched, the hotspot back at 10:00
        //    and joined three seconds later.
        final long back = 10 * MIN;
        final long join = back + 3 * SEC;
        World standby = new World() {
            @Override
            public boolean hotspot(long now) {
                return now < 30 * SEC || now >= join;
            }

            @Override
            public boolean onWifi(long now) {
                return now < 30 * SEC || now >= join;
            }
        };
        Home old = run(false, true, standby, new long[] {join}, 20 * MIN);
        Home neu = run(true, true, standby, new long[] {join}, 20 * MIN);
        yes(old.firstBackAt < 0, "before round 55: Home had stopped (five minutes over Bluetooth) and never saw the hotspot come back");
        yes(neu.firstBackAt >= join && neu.firstBackAt - join <= 2 * SEC,
                "with the news: the phone shown again over the hotspot within two seconds of joining (" + (neu.firstBackAt - join) + " ms)");
        yes(neu.btCalls <= old.btCalls, "the news adds no Bluetooth call (each one wakes a phone on Standby): " + neu.btCalls + " vs " + old.btCalls);
        yes(neu.lastOverHotspot && !neu.stopped, "after the hotspot came back the chain goes on over the hotspot, not stopped");

        // B. No Bluetooth link: the hotspot is off for ten minutes, so Home asks every minute by then; back at 10:00.
        Home oldB = run(false, false, standby, new long[] {join}, 20 * MIN);
        Home newB = run(true, false, standby, new long[] {join}, 20 * MIN);
        yes(oldB.firstBackAt - join > 10 * SEC, "before round 55: the phone shown again only at the next look, " + (oldB.firstBackAt - join) / 1000 + " s after joining");
        yes(newB.firstBackAt - join <= 2 * SEC, "with the news: within two seconds (" + (newB.firstBackAt - join) + " ms)");
        eq(0, oldB.btCalls + newB.btCalls, "no Bluetooth link, no Bluetooth call either way");

        // C. The tablet joins ANOTHER Wi-Fi network (home Wi-Fi) while the phone is on Standby: the news looks over it once, finds no phone,
        //    and changes nothing: a stopped Home stays stopped, no Bluetooth call is made for it.
        World other = new World() {
            @Override
            public boolean hotspot(long now) {
                return now < 30 * SEC;
            }

            @Override
            public boolean onWifi(long now) {
                return now < 30 * SEC || now >= join;
            }
        };
        Home oldC = run(false, true, other, new long[] {join}, 20 * MIN);
        Home newC = run(true, true, other, new long[] {join}, 20 * MIN);
        yes(newC.btCalls <= oldC.btCalls, "joining another network adds no Bluetooth call: " + newC.btCalls + " vs " + oldC.btCalls);
        yes(oldC.stopped && newC.stopped, "and a stopped Home stays stopped");
        yes(newC.firstBackAt < 0, "nothing is claimed: the phone is not shown as back");

        // D. Many networks in a day (the hotspot restarted every half hour, each time joined): each costs at most one extra look, never a Bluetooth call.
        final long[] joins = new long[16];
        for (int i = 0; i < joins.length; i++) {
            joins[i] = (i + 1) * 30 * MIN + 20 * SEC;
        }
        World flaky = new World() {
            @Override
            public boolean hotspot(long now) {
                long inHalf = now % (30 * MIN);
                return now < 30 * MIN || inHalf >= 20 * SEC; // off for the first 20 s of every half hour after the first
            }

            @Override
            public boolean onWifi(long now) {
                return hotspot(now);
            }
        };
        // round 58 (T6): somebody at the screen (a touch a minute), so both runs ask at the chosen 5 s pace and every outage is seen by both;
        // untouched, the 20 s idle pace makes it a matter of phase whether a look falls inside a 20 s outage (checked below, bounded).
        Home oldD = run(false, true, flaky, joins, 8 * 60 * MIN + 30 * MIN, MIN);
        Home newD = run(true, true, flaky, joins, 8 * 60 * MIN + 30 * MIN, MIN);
        Home idleD = run(true, true, flaky, joins, 8 * 60 * MIN + 30 * MIN);
        Home idleOldD = run(false, true, flaky, joins, 8 * 60 * MIN + 30 * MIN);
        yes(idleD.btCalls <= 2 * joins.length, "round 58 (T6): untouched, at most two Bluetooth looks per hotspot outage: " + idleD.btCalls);
        // review R8: untouched, the news may add at most one Bluetooth look per outage over no news (the phase of a 20 s pace against a 20 s
        // outage decides whether a look lands inside it); more would be a real regression
        yes(idleD.btCalls <= idleOldD.btCalls + joins.length, "round 58 (T6): untouched, the news adds at most one Bluetooth look per outage: "
                + idleD.btCalls + " vs " + idleOldD.btCalls);
        yes(newD.btCalls <= oldD.btCalls, "a day of hotspot restarts: the news adds no Bluetooth call (it can save some: back on the hotspot "
                + "sooner); " + newD.btCalls + " vs " + oldD.btCalls);
        // per join: the look over the hotspot, the usual look it starts, and the usual looks of the seconds that the old chain still spent
        // waiting at the Bluetooth pace (the phone being back, Home asks at its usual pace again): cheap, the hotspot is up
        yes(newD.hotspotLooks <= oldD.hotspotLooks + 3 * joins.length, "and at most three more looks over the hotspot per join ("
                + newD.hotspotLooks + " vs " + oldD.hotspotLooks + ")");
    }
    /** Review R4: a nudge is never lost, and gives the next two failures a short wait. */
    private static void kicks() {
        WifiBackRules.Kick k = new WifiBackRules.Kick();
        eq(120000L, k.waitAfterFailure(0, 120000L), "no nudge: the loop's own back-off");
        yes(k.mayWait(0), "no nudge since: the loop may wait");
        // a nudge comes while a request is on its way (the listener raises the counter, nobody is waiting to be woken)
        eq(2000L, k.waitAfterFailure(1, 120000L), "the failure after a nudge waits two seconds, not two minutes");
        eq(2000L, k.waitAfterFailure(1, 120000L), "...and the next one too (the link may still be settling)");
        eq(120000L, k.waitAfterFailure(1, 120000L), "then the back-off comes back: a network that is not the phone's costs two quick looks");
        yes(!k.mayWait(2), "a nudge between the look and the wait: the loop does not wait at all");
        eq(500L, k.waitAfterFailure(2, 500L), "a back-off shorter than the quick wait stays as it is");
        k.heard(3);
        eq(30000L, k.waitAfterFailure(3, 30000L), "the phone answered: nudges until then are spent");
        yes(k.mayWait(3), "...and the loop may wait again");
        // a day of hotspot restarts: every restart gives quick looks, and the waits never exceed the loop's own
        WifiBackRules.Kick d = new WifiBackRules.Kick();
        int kick = 0;
        boolean ok = true;
        for (int i = 0; i < 1000; i++) {
            if (i % 37 == 0) {
                kick++;
                long w1 = d.waitAfterFailure(kick, 120000L);
                long w2 = d.waitAfterFailure(kick, 120000L);
                ok &= w1 == 2000L && w2 == 2000L;
            }
            ok &= d.waitAfterFailure(kick, 120000L) == 120000L;
        }
        yes(ok, "1000 failures with a nudge every 37: two quick waits after each nudge, the full back-off otherwise");
    }
}
