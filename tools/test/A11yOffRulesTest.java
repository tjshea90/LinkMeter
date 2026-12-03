package com.tj.linkmeter;

/**
 * Tests "Accessibility is off by default" (docs/FLOATING_PHONE.md): A11yOffRules, the one-time switch-off of the floating phone's accessibility
 * service. The two rules are checked against a second way of working the answer out, and then EVERY sequence of up to six events (an update,
 * the app starting, the prompt, the user switching the service on or off in Android's settings, the on-demand switch coming on or off) is run
 * through a small model of Android and the app, from both starting points (a new install, and the user's tablet where the service was left on by
 * an older version). What must hold in all of them: the service switches itself off at most once, never undoes a switch-on that came after the app
 * had a chance to settle, and an old leftover is gone after the update. Not part of the app.
 */
public final class A11yOffRulesTest {
    private static int checks;
    private static int fails;

    private A11yOffRulesTest() {}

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

    public static void main(String[] args) {
        rules();
        sequences();
        words();
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static void rules() {
        boolean[] tf = {false, true};
        for (boolean done : tf) {
            for (boolean managed : tf) {
                // second way: it switches off only in the one case "not settled yet and the app does not manage the service"
                boolean want = !done && !managed;
                eq(want, A11yOffRules.switchOffAtConnect(done, managed), "switchOffAtConnect done=" + done + " managed=" + managed);
            }
            for (boolean listed : tf) {
                // second way: settled already, or nothing to switch off
                boolean want = done ? true : !listed;
                eq(want, A11yOffRules.doneAfterLook(done, listed), "doneAfterLook done=" + done + " listed=" + listed);
            }
        }
        yes(A11yOffRules.switchOffAtConnect(false, false), "an unsettled service that connects switches off");
        yes(!A11yOffRules.switchOffAtConnect(true, false), "a settled one never does");
        yes(!A11yOffRules.switchOffAtConnect(false, true), "one the app manages is never switched off by this rule");
        yes(!A11yOffRules.doneAfterLook(false, true), "a service that is on leaves the flag to its own connect");
        yes(A11yOffRules.doneAfterLook(false, false), "a service that is off settles it");
    }

    // ---------------------------------------------------------------------------------------------- the model

    private static final int UPDATE_LOOK_FIRST = 0;    // the app is updated: its receiver looks, then Android rebinds an enabled service
    private static final int UPDATE_CONNECT_FIRST = 1; // the same, the other way round (the order is not defined by Android)
    private static final int START = 2;                // the app starts (MainActivity) and looks
    private static final int PROMPT = 3;               // the user is taken to Android's Accessibility screen by the prompt
    private static final int ENABLE = 4;               // the user switches the service on in Android's settings
    private static final int DISABLE = 5;              // the user switches it off there
    private static final int MANAGE_ON = 6;            // the on-demand switch comes on (with its permission)
    private static final int MANAGE_OFF = 7;           // and goes off again
    private static final int EVENTS = 8;

    private static final class World {
        boolean done;
        boolean listed;
        boolean managed;
        int switchedOff;
        /** The glue's own rule, written from the English: the flag is settled after any of these. */
        boolean settled;
        int offAfterSettled; // a switch-off that happened although something had settled the flag before
        int offAfterEnable;  // a switch-off right after the user had switched the service on, with the flag settled before
        boolean sawManage;

        void look() {
            done = A11yOffRules.doneAfterLook(done, listed);
            if (!listed) {
                settled = true;
            }
        }

        void connect(boolean byUser) {
            if (A11yOffRules.switchOffAtConnect(done, managed)) {
                listed = false;
                switchedOff++;
                if (settled) {
                    offAfterSettled++;
                    if (byUser) {
                        offAfterEnable++;
                    }
                }
            }
            if (!done) {
                done = true; // the glue sets it once the connect has been dealt with, or the service is managed by the app
            }
            settled = true;
        }

        void event(int e) {
            switch (e) {
                case UPDATE_LOOK_FIRST:
                    look();
                    if (listed) {
                        connect(false);
                    }
                    break;
                case UPDATE_CONNECT_FIRST:
                    if (listed) {
                        connect(false);
                    }
                    look();
                    break;
                case START:
                    look();
                    break;
                case PROMPT:
                    done = true;
                    settled = true;
                    break;
                case ENABLE:
                    if (!listed) {
                        listed = true;
                        connect(true);
                    }
                    break;
                case DISABLE:
                    listed = false;
                    break;
                case MANAGE_ON:
                    managed = true;
                    sawManage = true;
                    break;
                default:
                    managed = false;
                    break;
            }
        }
    }

    private static void sequences() {
        int[] seq = new int[6];
        for (int start = 0; start < 2; start++) {
            for (int len = 1; len <= seq.length; len++) {
                walk(seq, 0, len, start == 1);
            }
        }
        // the old install: the update alone leaves the service off, once
        for (int first : new int[] {UPDATE_LOOK_FIRST, UPDATE_CONNECT_FIRST}) {
            World w = new World();
            w.listed = true;
            w.event(first);
            yes(!w.listed && w.switchedOff == 1, "an old install that is updated with the service on: the service is off afterwards, switched off once (order " + first + ")");
            w.event(ENABLE);
            yes(w.listed && w.switchedOff == 1, "the user switches it on afterwards: it stays on (order " + first + ")");
            w.event(START);
            w.event(UPDATE_LOOK_FIRST);
            yes(w.listed && w.switchedOff == 1, "later starts and updates leave it alone (order " + first + ")");
        }
        // the new install: nothing to switch off, the user's switch-on after the app started stays
        World n = new World();
        n.event(START);
        n.event(ENABLE);
        yes(n.listed && n.switchedOff == 0, "new install, app started, the user switches it on: it stays on");
        World p = new World();
        p.event(PROMPT);
        p.event(ENABLE);
        yes(p.listed && p.switchedOff == 0, "the user goes through the prompt and switches it on: it stays on");
        // the one case that is accepted and said in the docs: switched on by hand before the app was ever opened
        World e = new World();
        e.event(ENABLE);
        yes(!e.listed && e.switchedOff == 1, "documented edge: switched on in Android's settings before the app ever looked is switched off once");
        e.event(ENABLE);
        yes(e.listed && e.switchedOff == 1, "and the second switch-on stays");
        // the on-demand switch: the app's own switch-on is never undone by this rule
        World m = new World();
        m.event(MANAGE_ON);
        m.event(ENABLE);
        yes(m.listed && m.switchedOff == 0 && m.done, "on demand: the first connect is the app's own and stays, and settles the flag");
    }

    private static void walk(int[] seq, int at, int len, boolean oldInstall) {
        if (at == len) {
            run(seq, len, oldInstall);
            return;
        }
        for (int e = 0; e < EVENTS; e++) {
            seq[at] = e;
            walk(seq, at + 1, len, oldInstall);
        }
    }

    private static void run(int[] seq, int len, boolean oldInstall) {
        World w = new World();
        w.listed = oldInstall;
        StringBuilder log = new StringBuilder(oldInstall ? "old:" : "new:");
        for (int i = 0; i < len; i++) {
            w.event(seq[i]);
            log.append(' ').append(seq[i]);
        }
        String s = log.toString();
        if (!w.sawManage) {
            yes(w.switchedOff <= 1, "never more than one switch-off: " + s);
        }
        eq(0, w.offAfterSettled, "never a switch-off once the flag was settled (by a look at a service that was off, the prompt or an earlier connect): " + s);
        eq(0, w.offAfterEnable, "a switch-on by the user after the app settled stays: " + s);
        // the flag the rules produced is the one the English says: settled by a look at a service that was off, by the prompt, or by a connect
        eq(w.settled, w.done, "the flag is set exactly when something settled it: " + s);
        boolean updatedFirst = seq[0] == UPDATE_LOOK_FIRST || seq[0] == UPDATE_CONNECT_FIRST;
        if (oldInstall && updatedFirst) {
            yes(w.switchedOff == 1, "an old install whose first event is the update has been switched off, once: " + s);
        }
        if (!oldInstall && (updatedFirst || seq[0] == START || seq[0] == PROMPT)) {
            eq(0, w.switchedOff, "a new install is never switched off once the app has looked or the user was prompted: " + s);
        }
    }

    // ---------------------------------------------------------------------------------------------- the words

    private static void words() {
        for (boolean go : new boolean[] {false, true}) {
            String t = A11yOffRules.promptText(go);
            yes(t.contains("Accessibility off") && t.contains("until you switch it on yourself"), "the prompt says it is off and stays off until the user switches it on: " + t);
            yes(t.contains("\"" + A11yOffRules.PROMPT_OPEN + "\"") && t.contains("LinkMeter floating phone"), "the prompt names the button and the entry to switch on: " + t);
            yes(t.contains("never looks at your screen") && t.contains("asks for no window content"), "the prompt says what the service does not do: " + t);
            yes(t.contains("switch it off there again"), "the prompt says how to turn it off again: " + t);
            yes(t.chars().allMatch(c -> c == '\n' || (c >= 32 && c < 127)), "plain ASCII: " + t);
            yes(go == !t.contains("third button"), "the third button is named only where it exists (Go tablet=" + go + "): " + t);
            yes(go == t.contains("turns \"Display over other apps\" off"), "a Go tablet is told why Accessibility is needed there (Go tablet=" + go + "): " + t);
        }
        for (String b : new String[] {A11yOffRules.PROMPT_TITLE, A11yOffRules.PROMPT_OPEN, A11yOffRules.PROMPT_LATER, A11yOffRules.PROMPT_OVERLAY}) {
            yes(b.chars().allMatch(c -> c >= 32 && c < 127) && b.length() <= 40, "button and title words are short plain ASCII: " + b);
        }
    }
}
