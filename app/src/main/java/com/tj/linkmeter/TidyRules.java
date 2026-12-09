package com.tj.linkmeter;

import java.util.List;

/**
 * No Android in here (tested in tools/test/TidyRulesTest.java). "Close and tidy everything LinkMeter has open on the phone", the first thing that
 * happens when the tablet asks the phone to rest (the Launcher's pocket return, Hotspot off (deep), Standby), BEFORE any radio or the screen is touched:
 *
 * <pre>
 *   1. the tablet's picture / sound / touch connections closed, and their own clean-up waited for (a bounded wait)
 *   2. the apps LinkMeter opened for the tablet closed (force-stop: the display's end would leave the app's process and connections behind)
 *   3. the phone's home screen, if LinkMeter opened a system screen on the phone's own display
 *   4. the text size, screen density and location that an app session changed put back, NOW (they used to come back 5 s after the last video)
 *   5. the black screen / held-off panel put back (the screen is then put to sleep by the sleep itself)
 *   6. the screen timeout and brightness that a remote session changed put back
 *   7. read back: nothing LinkMeter did for the tablet may still be held
 * </pre>
 *
 * Why this order and why first: every one of these used to end only when a stream's own thread noticed that the tablet was gone, some seconds
 * (or, with a tablet that vanished without closing anything, for ever) after the sleep had begun, so the restores raced the sleep: a panel restored
 * after the screen went off, a location setting put back after location was switched off, an app left running for the night. Here each step is
 * finished (or has said why not) before the next thing is touched. A step that fails never stops the next one; the answer says which one did.
 *
 * The phone's steps are behind {@link Phone}; none throws, and every step is also wrapped here, so a bug in one cannot end the sleep.
 */
final class TidyRules {
    private TidyRules() {}

    /** How long the streams' own clean-up is waited for after their connections were closed. */
    static final long STREAM_WAIT_MS = 6_000L;

    interface Phone {
        /** Closes every connection of the tablet and lets go of the wake locks they held. How many connections were open. */
        int closeStreams();

        /** Waits at most ms until the streams' threads have finished their clean-up. True when none is left (at once when none ever was). */
        boolean streamsGone(long ms);

        /** The packages LinkMeter opened for the tablet and has not closed. */
        List<String> openedApps();

        /** The app's name for the user (the package when it has none). */
        String appName(String pkg);

        /** Closes one app. {@code done} also when it is not there any more or is not an app LinkMeter will close (then it is forgotten). */
        SwitchWords.Said closeApp(String pkg);

        /** LinkMeter opened a system screen on the phone's own display and has not put it away. */
        boolean screenOpened();

        /** The phone's home screen, shown by name (see Menus.goHome). A home screen that cannot be shown is not a failure. */
        SwitchWords.Said homeScreen();

        /** Text size, screen density and location of an app session, put back now. */
        SwitchWords.Said sessionBack();

        /** The black screen and the held-off panel, put back. */
        SwitchWords.Said panelBack();

        /** The screen timeout and brightness of a remote session, put back. */
        SwitchWords.Said timeoutBack();

        /** What LinkMeter still holds for the tablet, in words; "" = nothing. */
        String stillHeld();
    }

    static final class Result {
        /** Every step did its job and nothing is held any more. */
        final boolean done;
        /** True when there was something to tidy (a connection, an app, a changed setting). */
        final boolean hadWork;
        final String text;

        Result(boolean done, boolean hadWork, String text) {
            this.done = done;
            this.hadWork = hadWork;
            this.text = text;
        }
    }

    private static void add(StringBuilder sb, String sentence) {
        String t = sentence == null ? "" : sentence.trim();
        if (t.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append(' ');
        }
        sb.append(SwitchWords.dot(t));
    }

    static Result run(Phone p) {
        StringBuilder text = new StringBuilder();
        boolean done = true;
        boolean work = false;

        // 1. the connections, and what their threads put back by themselves
        try {
            int n = p.closeStreams();
            if (n > 0) {
                work = true;
                add(text, "The tablet's " + (n == 1 ? "picture, sound or touch connection was" : "picture, sound and touch connections were") + " closed");
            }
            if (!p.streamsGone(STREAM_WAIT_MS)) {
                add(text, "A connection of the tablet was slow to end");
            }
        } catch (RuntimeException e) {
            done = false;
            add(text, "The tablet's connections could not be closed (" + e + ")");
        }

        // 2. the apps opened for the tablet
        try {
            List<String> apps = p.openedApps();
            for (String pkg : apps) {
                work = true;
                SwitchWords.Said s;
                try {
                    s = p.closeApp(pkg);
                } catch (RuntimeException e) {
                    s = new SwitchWords.Said(false, "could not be closed (" + e + ")");
                }
                String name = safeName(p, pkg);
                if (s.done) {
                    add(text, s.text.isEmpty() ? name + " was closed" : s.text);
                } else {
                    done = false;
                    add(text, name + ": " + (s.text.isEmpty() ? "it could not be closed" : s.text));
                }
            }
        } catch (RuntimeException e) {
            done = false;
            add(text, "The apps opened for the tablet could not be looked up (" + e + ")");
        }

        // 3. a system screen on the phone's own display
        try {
            if (p.screenOpened()) {
                work = true;
                SwitchWords.Said s = p.homeScreen();
                add(text, s.done ? (s.text.isEmpty() ? "The screen LinkMeter opened on the phone was put away" : s.text)
                        : "The screen LinkMeter opened on the phone could not be put away: " + s.text);
                done &= s.done;
            }
        } catch (RuntimeException e) {
            done = false;
            add(text, "The screen LinkMeter opened on the phone could not be put away (" + e + ")");
        }

        // 4-6. what the sessions changed
        done &= restore(p, text, 4);
        done &= restore(p, text, 5);
        done &= restore(p, text, 6);

        // 7. read back
        String held;
        try {
            held = p.stillHeld();
        } catch (RuntimeException e) {
            held = null;
            done = false; // what is still held could not be read: nothing is claimed
            add(text, "What LinkMeter still holds on the phone could not be read (" + e + ")");
        }
        if (held != null && !held.isEmpty()) {
            done = false;
            add(text, "LinkMeter still holds this on the phone: " + held);
        }
        boolean hadWork = work || text.length() > 0;
        if (text.length() == 0) {
            add(text, "Nothing of LinkMeter was open on the phone");
        }
        return new Result(done, hadWork, text.toString());
    }

    private static boolean restore(Phone p, StringBuilder text, int step) {
        try {
            SwitchWords.Said s = step == 4 ? p.sessionBack() : step == 5 ? p.panelBack() : p.timeoutBack();
            add(text, s.text);
            return s.done;
        } catch (RuntimeException e) {
            add(text, "A phone setting could not be put back (" + e + ")");
            return false;
        }
    }

    private static String safeName(Phone p, String pkg) {
        try {
            String n = p.appName(pkg);
            return n == null || n.isEmpty() ? pkg : n;
        } catch (RuntimeException e) {
            return pkg;
        }
    }
}
