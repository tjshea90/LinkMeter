package com.tj.linkmeter;

import com.tj.linkmeter.OtpSmsRules.Switch;

/** Round 68: code texts on Android 17. One look for each time Texts wakes up, none any more once the answer is known, never more than a few commands. */
public class OtpSmsRulesTest {
    static int checks;
    static int bad;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            bad++;
            System.out.println("FAILED: " + what);
        }
    }

    /** A phone whose switch, Shizuku and command behave as told, and that counts what is asked of it. */
    static final class Fake implements OtpSmsRules.Phone {
        Switch now = Switch.NOT_ALLOWED;
        boolean shizuku = true;
        /** The command reaches its end. */
        boolean runs = true;
        /** The command changes the switch. */
        boolean obeys = true;
        boolean throwsOnRun;
        int asked;
        int commands;

        @Override
        public Switch now() {
            asked++;
            return now;
        }

        @Override
        public boolean shizukuReady() {
            return shizuku;
        }

        @Override
        public boolean allow() {
            commands++;
            if (throwsOnRun) {
                throw new IllegalStateException("odd");
            }
            if (obeys) {
                now = Switch.ALLOWED;
            }
            return runs;
        }
    }

    /** One time Texts wakes up, as OtpSms.visit does it. True = the tablet is told to read its list again. */
    static boolean visit(OtpSmsRules r, Fake p) {
        return !r.settled() && r.begin() && r.look(p);
    }

    static void versions() {
        for (int sdk = 29; sdk <= 40; sdk++) {
            check("sdk " + sdk, OtpSmsRules.applies(sdk) == (sdk >= 37));
            OtpSmsRules r = new OtpSmsRules(sdk);
            check("settled from the start before Android 17, " + sdk, r.settled() == (sdk < 37));
            check("no look before Android 17, " + sdk, r.begin() == (sdk >= 37));
        }
        Fake old = new Fake();
        OtpSmsRules r = new OtpSmsRules(36);
        for (int i = 0; i < 50; i++) {
            check("Android 16: nothing to read again", !visit(r, old));
        }
        check("Android 16: the phone is asked nothing and no command runs", old.asked == 0 && old.commands == 0);
    }

    static void ordinary() {
        Fake p = new Fake();
        OtpSmsRules r = new OtpSmsRules(37);
        check("the first visit sets it, and the tablet reads again", visit(r, p));
        check("with one command", p.commands == 1 && p.now == Switch.ALLOWED);
        int asked = p.asked;
        for (int i = 0; i < 1000; i++) {
            check("afterwards nothing", !visit(r, p));
        }
        check("not one more question or command in 1000 visits", p.asked == asked && p.commands == 1);

        OtpSmsRules next = new OtpSmsRules(37); // the app starts again: Android kept the switch
        check("the next start finds it allowed", !visit(next, p) && next.settled());
        check("without a command", p.commands == 1 && p.asked == asked + 1);
    }

    static void nothingToSet() {
        Fake p = new Fake();
        p.now = Switch.NONE;
        OtpSmsRules r = new OtpSmsRules(37);
        for (int i = 0; i < 20; i++) {
            check("a phone without the switch: nothing", !visit(r, p));
        }
        check("asked once, no command", p.asked == 1 && p.commands == 0 && r.settled());
    }

    static void refused() {
        Fake p = new Fake();
        p.obeys = false;
        OtpSmsRules r = new OtpSmsRules(38);
        for (int i = 0; i < 100; i++) {
            check("a phone that refuses it: as before", !visit(r, p));
        }
        check("asked for once, not at every visit", p.commands == 1 && r.settled());
    }

    static void shizukuLater() {
        Fake p = new Fake();
        p.shizuku = false;
        OtpSmsRules r = new OtpSmsRules(37);
        for (int i = 0; i < 500; i++) {
            check("Shizuku not running: nothing, and it stays open", !visit(r, p) && !r.settled());
        }
        check("no command without Shizuku", p.commands == 0);
        check("one look for each visit", p.asked == 500);
        p.shizuku = true;
        check("Shizuku is there: set at the next visit", visit(r, p) && p.commands == 1 && r.settled());

        Fake q = new Fake();
        q.shizuku = false;
        OtpSmsRules s = new OtpSmsRules(37);
        visit(s, q);
        q.now = Switch.ALLOWED; // "Allow texts access" set it meanwhile
        check("set by somebody else: found, nothing to do", !visit(s, q) && s.settled() && q.commands == 0);
    }

    static void hangs() {
        Fake p = new Fake();
        p.runs = false;
        p.obeys = false;
        OtpSmsRules r = new OtpSmsRules(37);
        for (int i = 0; i < 50; i++) {
            check("a command that never ends changes nothing", !visit(r, p));
        }
        check("tried in three visits, then left alone", p.commands == 3 && r.settled());

        Fake late = new Fake();
        late.runs = false; // cut off, but the switch did change
        OtpSmsRules s = new OtpSmsRules(37);
        check("the switch counts, not the command's end", visit(s, late) && s.settled());

        Fake once = new Fake();
        once.runs = false;
        once.obeys = false;
        OtpSmsRules t = new OtpSmsRules(37);
        check("cut off once", !visit(t, once) && !t.settled());
        once.runs = true;
        once.obeys = true;
        check("works the next time", visit(t, once) && t.settled() && once.commands == 2);
    }

    static void oneAtATime() {
        OtpSmsRules r = new OtpSmsRules(37);
        check("a look starts", r.begin());
        check("a second one does not while the first is on its way", !r.begin() && !r.settled());
        r.notLooked();
        check("a look that could not start leaves it open", !r.settled() && r.begin());
        Fake odd = new Fake();
        odd.throwsOnRun = true;
        boolean threw = false;
        try {
            r.look(odd);
        } catch (IllegalStateException e) {
            threw = true;
        }
        check("an odd error leaves no look behind", threw && r.begin());
    }

    static void command() {
        String c = OtpSmsRules.command("com.tj.linkmeter");
        check("the command", c.equals("appops set com.tj.linkmeter READ_OTP_SMS allow"));
        check("Android's name for it", OtpSmsRules.OP.equals("android:read_otp_sms"));
    }

    public static void main(String[] a) {
        versions();
        ordinary();
        nothingToSet();
        refused();
        shizukuLater();
        hangs();
        oneAtATime();
        command();
        System.out.println(checks + " checks, " + bad + " failed");
        if (bad > 0) {
            System.exit(1);
        }
    }
}
