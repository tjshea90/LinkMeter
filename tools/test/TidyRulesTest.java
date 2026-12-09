package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Tests TidyRules (close and tidy everything LinkMeter has open on the phone, FIRST when the phone is put to rest) against simulated phones. Not part of
 * the app. The rules: the steps run in one fixed order (connections, then the apps, then a system screen, then the settings an app session changed, then the
 * panel, then the screen timeout, then the read-back); one step that fails or throws never stops the next; every app is tried even if an earlier one would not
 * close; "done" only when every step was done AND nothing is held any more; a phone with nothing open says so; the streams' wait is asked for once, bounded.
 */
public final class TidyRulesTest {
    private static int checks;
    private static int fails;

    private TidyRulesTest() {}

    private static void eq(Object want, Object got, String what) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            if (fails <= 12) {
                System.out.println("FAIL " + what + ": wanted " + want + " but got " + got);
            }
        }
    }

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            if (fails <= 12) {
                System.out.println("FAIL " + what);
            }
        }
    }

    private static SwitchWords.Said said(boolean done, String text) {
        return new SwitchWords.Said(done, text);
    }

    /** A phone that does what it is told to do, and writes down what it was asked. */
    private static final class Sim implements TidyRules.Phone {
        final List<String> log = new ArrayList<>();
        int streams;
        boolean streamsEnd = true;
        long waitedFor = -1;
        List<String> apps = new ArrayList<>();
        final List<String> notClosing = new ArrayList<>();
        boolean screen;
        SwitchWords.Said home = said(true, "The screen LinkMeter opened on the phone was put away.");
        SwitchWords.Said session = said(true, "");
        SwitchWords.Said panel = said(true, "");
        SwitchWords.Said timeout = said(true, "");
        String held = "";
        /** The step that throws (its name as in the log), or "". */
        String throwsAt = "";

        private void step(String name) {
            log.add(name);
            if (name.equals(throwsAt)) {
                throw new IllegalStateException("boom in " + name);
            }
        }

        @Override
        public int closeStreams() {
            step("closeStreams");
            return streams;
        }

        @Override
        public boolean streamsGone(long ms) {
            step("streamsGone");
            waitedFor = ms;
            return streamsEnd;
        }

        @Override
        public List<String> openedApps() {
            step("openedApps");
            return apps;
        }

        @Override
        public String appName(String pkg) {
            return pkg.equals("com.kalshi") ? "Kalshi" : pkg.equals("com.novig") ? "Novig" : pkg;
        }

        @Override
        public SwitchWords.Said closeApp(String pkg) {
            step("closeApp:" + pkg);
            return notClosing.contains(pkg) ? said(false, "the phone could not close it: busy") : said(true, appName(pkg) + " was closed.");
        }

        @Override
        public boolean screenOpened() {
            step("screenOpened");
            return screen;
        }

        @Override
        public SwitchWords.Said homeScreen() {
            step("homeScreen");
            return home;
        }

        @Override
        public SwitchWords.Said sessionBack() {
            step("sessionBack");
            return session;
        }

        @Override
        public SwitchWords.Said panelBack() {
            step("panelBack");
            return panel;
        }

        @Override
        public SwitchWords.Said timeoutBack() {
            step("timeoutBack");
            return timeout;
        }

        @Override
        public String stillHeld() {
            step("stillHeld");
            return held;
        }
    }

    public static void main(String[] args) {
        stories();
        orderAndIndependence();
        everyCombination();
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    private static void stories() {
        // nothing open: it says so, and the steps are still looked at in order
        Sim s = new Sim();
        TidyRules.Result r = TidyRules.run(s);
        eq("[closeStreams, streamsGone, openedApps, screenOpened, sessionBack, panelBack, timeoutBack, stillHeld]", s.log, "nothing open: every step is looked at, in order");
        eq("Nothing of LinkMeter was open on the phone.", r.text, "nothing open: the words");
        yes(r.done && !r.hadWork, "nothing open: done, no work");
        eq(TidyRules.STREAM_WAIT_MS, s.waitedFor, "the streams' own clean-up is waited for, bounded");

        // the usual evening: an app on the tablet, its connections, a changed text size, a held-off panel
        s = new Sim();
        s.streams = 3;
        s.apps = new ArrayList<>(Arrays.asList("com.kalshi"));
        s.session = said(true, "The phone's settings are back as they were (density back; text size back)");
        s.panel = said(true, "The phone's own screen was put back (it is put to sleep next).");
        r = TidyRules.run(s);
        eq("The tablet's picture, sound and touch connections were closed. Kalshi was closed. The phone's settings are back as they were (density back; text size back). "
                + "The phone's own screen was put back (it is put to sleep next).", r.text, "the usual evening: the words, in the order it was done");
        yes(r.done && r.hadWork, "the usual evening: done, there was work");

        // one connection: the singular
        s = new Sim();
        s.streams = 1;
        r = TidyRules.run(s);
        eq("The tablet's picture, sound or touch connection was closed.", r.text, "one connection: the words");

        // two apps: both closed, in the order they are listed
        s = new Sim();
        s.apps = new ArrayList<>(Arrays.asList("com.kalshi", "com.novig"));
        r = TidyRules.run(s);
        eq("Kalshi was closed. Novig was closed.", r.text, "two apps: both closed");

        // an app that will not close: said by name, the next app and the settings are still done, and it is not 'done'
        s = new Sim();
        s.apps = new ArrayList<>(Arrays.asList("com.kalshi", "com.novig"));
        s.notClosing.add("com.kalshi");
        s.session = said(true, "The phone's settings are back as they were (density back)");
        r = TidyRules.run(s);
        yes(r.text.startsWith("Kalshi: the phone could not close it: busy. Novig was closed."), "one app will not close: named, the other is still closed: " + r.text);
        yes(r.text.contains("density back"), "one app will not close: the settings are still put back");
        yes(!r.done, "one app will not close: not done");

        // a system screen was opened: the home screen is shown after the apps, before the settings
        s = new Sim();
        s.screen = true;
        s.apps = new ArrayList<>(Arrays.asList("com.kalshi"));
        r = TidyRules.run(s);
        eq("[closeStreams, streamsGone, openedApps, closeApp:com.kalshi, screenOpened, homeScreen, sessionBack, panelBack, timeoutBack, stillHeld]", s.log,
                "a screen was opened: home after the apps, before the settings");
        yes(r.done && r.hadWork, "a screen was opened: done");
        s = new Sim();
        r = TidyRules.run(s);
        yes(!s.log.contains("homeScreen"), "no screen was opened: the home screen is not asked for");

        // the streams are slow to end: said, but only what is still held decides 'done'
        s = new Sim();
        s.streamsEnd = false;
        r = TidyRules.run(s);
        yes(r.text.contains("A connection of the tablet was slow to end."), "slow streams: said");
        yes(r.done, "slow streams that left nothing held: still done");
        s = new Sim();
        s.streamsEnd = false;
        s.held = "1 open video/sound/touch connection(s), 1 screen lock(s) kept awake";
        r = TidyRules.run(s);
        yes(!r.done && r.text.contains("LinkMeter still holds this on the phone: 1 open video/sound/touch connection(s)"), "slow streams that are still held: said and not done: " + r.text);

        // the read-back finds something: not done, and it is named
        s = new Sim();
        s.held = "the panel is held off";
        r = TidyRules.run(s);
        yes(!r.done && r.text.endsWith("LinkMeter still holds this on the phone: the panel is held off."), "held at the end: not done, named: " + r.text);
    }

    private static final String[] STEPS = {"closeStreams", "streamsGone", "openedApps", "closeApp:com.kalshi", "screenOpened", "homeScreen", "sessionBack",
        "panelBack", "timeoutBack", "stillHeld"};

    /** Each step throwing in turn: it is said, every later step still runs, and the result is not 'done'. */
    private static void orderAndIndependence() {
        for (String boom : STEPS) {
            Sim s = new Sim();
            s.streams = 1;
            s.apps = new ArrayList<>(Arrays.asList("com.kalshi"));
            s.screen = true;
            s.throwsAt = boom;
            TidyRules.Result r = TidyRules.run(s);
            int at = s.log.indexOf(boom);
            yes(at >= 0, "throw " + boom + ": the step was reached");
            // every step after the one that threw still ran
            int ran = 0;
            for (String st : STEPS) {
                if (s.log.contains(st)) {
                    ran++;
                }
            }
            if (boom.equals("stillHeld")) {
                yes(ran == STEPS.length, "throw " + boom + ": all steps ran (the read-back is last)");
                yes(!r.done, "throw " + boom + ": a read-back that failed claims nothing: not done");
            } else if (boom.equals("closeApp:com.kalshi")) {
                yes(s.log.contains("sessionBack") && s.log.contains("panelBack") && s.log.contains("timeoutBack") && s.log.contains("stillHeld"),
                        "throw " + boom + ": the settings are still put back and read back");
                yes(!r.done, "throw " + boom + ": not done");
            } else if (boom.equals("openedApps") || boom.equals("closeStreams") || boom.equals("streamsGone") || boom.equals("screenOpened")
                    || boom.equals("homeScreen")) {
                yes(s.log.contains("sessionBack") && s.log.contains("panelBack") && s.log.contains("timeoutBack") && s.log.contains("stillHeld"),
                        "throw " + boom + ": the settings are still put back and read back");
                yes(!r.done, "throw " + boom + ": not done");
            } else {
                yes(s.log.contains("stillHeld") && s.log.indexOf("stillHeld") > at, "throw " + boom + ": the later steps and the read-back still run");
                yes(!r.done, "throw " + boom + ": not done");
            }
            yes(r.text.contains("boom"), "throw " + boom + ": said, not swallowed: " + r.text);
        }

        // the fixed order, by the positions in a full run
        Sim s = new Sim();
        s.streams = 2;
        s.apps = new ArrayList<>(Arrays.asList("com.kalshi", "com.novig"));
        s.screen = true;
        TidyRules.run(s);
        List<String> want = Arrays.asList("closeStreams", "streamsGone", "openedApps", "closeApp:com.kalshi", "closeApp:com.novig", "screenOpened", "homeScreen",
                "sessionBack", "panelBack", "timeoutBack", "stillHeld");
        eq(want.toString(), s.log.toString(), "the fixed order of a full run: connections, apps, home screen, settings, panel, timeout, read-back");
    }

    /** All 2^9 combinations of what may be open and what may go wrong. */
    private static void everyCombination() {
        int worlds = 0;
        for (int bits = 0; bits < 512; bits++) {
            boolean streams = (bits & 1) != 0;
            boolean slow = (bits & 2) != 0;
            boolean apps = (bits & 4) != 0;
            boolean appFails = (bits & 8) != 0;
            boolean screen = (bits & 16) != 0;
            boolean sessionOk = (bits & 32) == 0;
            boolean panelOk = (bits & 64) == 0;
            boolean timeoutOk = (bits & 128) == 0;
            boolean held = (bits & 256) != 0;
            Sim s = new Sim();
            s.streams = streams ? 2 : 0;
            s.streamsEnd = !slow;
            if (apps) {
                s.apps = new ArrayList<>(Arrays.asList("com.kalshi", "com.novig"));
                if (appFails) {
                    s.notClosing.add("com.novig");
                }
            }
            s.screen = screen;
            s.session = said(sessionOk, sessionOk ? "" : "The phone's settings could not all be put back");
            s.panel = said(panelOk, panelOk ? "" : "The phone's own screen could not be put back");
            s.timeout = said(timeoutOk, timeoutOk ? "" : "The phone's screen timeout could not be put back");
            s.held = held ? "something" : "";
            TidyRules.Result r = TidyRules.run(s);
            worlds++;
            String id = "world " + bits;
            boolean allGood = (!apps || !appFails) && sessionOk && panelOk && timeoutOk && !held;
            eq(allGood, r.done, id + ": done only when every step was done and nothing is held");
            yes(s.log.indexOf("closeStreams") == 0, id + ": the connections are the first thing");
            yes(s.log.get(s.log.size() - 1).equals("stillHeld"), id + ": the read-back is the last thing");
            yes(s.log.indexOf("sessionBack") < s.log.indexOf("panelBack") && s.log.indexOf("panelBack") < s.log.indexOf("timeoutBack"), id + ": settings, then panel, then timeout");
            if (apps) {
                yes(s.log.contains("closeApp:com.kalshi") && s.log.contains("closeApp:com.novig"), id + ": every app is tried");
                yes(s.log.indexOf("closeApp:com.novig") < s.log.indexOf("sessionBack"), id + ": apps are closed before the settings are put back");
            }
            yes(r.text.endsWith(".") || r.text.isEmpty() == false, id + ": has words");
            yes(!r.text.contains("  "), id + ": no double spaces");
            boolean work = streams || apps || screen || !sessionOk || !panelOk || !timeoutOk || slow || held;
            if (!work) {
                eq("Nothing of LinkMeter was open on the phone.", r.text, id + ": nothing open says so");
            }
        }
        eq(512, worlds, "combinations counted");
    }
}
