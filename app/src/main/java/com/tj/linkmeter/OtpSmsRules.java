package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/OtpSmsRulesTest.java). Round 68: code texts on Android 17.
 *
 * Android 17 keeps some texts with a one-time code from every app that is not the messaging app for THREE HOURS (the ones whose last line
 * is like "@example.com #123456", and the ones that end with an app's 11-character code): the messages database leaves them out of its
 * answers, so they were missing on the tablet for that long. Android has a switch for it per app ("read_otp_sms"), and Shizuku can set it
 * for LinkMeter. {@link SmsAccess#grant} and "Prepare phone" set it for a phone that is being set up; a phone that was set up before never
 * runs those again, so it is looked at when the tablet starts using Texts ({@link OtpSms#visit}).
 *
 * At most ONE look for each time Texts wakes up, and none any more in this process once the answer is known: allowed (also by somebody else),
 * no such switch on this phone, or refused. Only a look that could not find out (Shizuku not ready, the command did not finish) leaves it
 * open for the next time Texts wakes up. No timer, no loop, no waiting: the request that brought the tablet goes on at once.
 */
final class OtpSmsRules {
    /** The first Android version this is done on (Android 17). */
    static final int FIRST_SDK = 37;
    /** Android's name of the switch. */
    static final String OP = "android:read_otp_sms";
    /** A command that never finishes is tried in this many visits, then left alone until the app starts again. */
    static final int MAX_FAILED = 3;

    /** What the phone says about the switch. */
    enum Switch { ALLOWED, NOT_ALLOWED, NONE }

    /** The phone, as far as this needs it. */
    interface Phone {
        /** The switch now; NONE when this phone has no such switch. */
        Switch now();

        boolean shizukuReady();

        /** Sets it. False when the command could not be run to its end (what it did then says {@link #now}). */
        boolean allow();
    }

    private boolean settled;
    private boolean looking;
    private int failed;

    OtpSmsRules(int sdk) {
        settled = !applies(sdk);
    }

    static boolean applies(int sdk) {
        return sdk >= FIRST_SDK;
    }

    /** The shell command; it changes this one switch of this one app. */
    static String command(String pkg) {
        return "appops set " + pkg + " READ_OTP_SMS allow";
    }

    /** Is there nothing left to find out in this process? (Always so before Android 17.) */
    synchronized boolean settled() {
        return settled;
    }

    /** May a look start now? One at a time. The caller must call {@link #look} or {@link #notLooked} after a true. */
    synchronized boolean begin() {
        if (settled || looking) {
            return false;
        }
        looking = true;
        return true;
    }

    /** The look that {@link #begin} allowed could not be started. */
    synchronized void notLooked() {
        looking = false;
    }

    /** The look. True when the switch went on in it: texts that were hidden a moment ago can be read now. */
    boolean look(Phone p) {
        boolean known = false;
        boolean broke = false;
        try {
            if (p.now() != Switch.NOT_ALLOWED) {
                known = true;
                return false;
            }
            if (!p.shizukuReady()) {
                return false; // the next time Texts wakes up
            }
            boolean ran = p.allow();
            boolean on = p.now() == Switch.ALLOWED;
            known = on || ran; // it ran and the switch is still off: this phone refuses it, and asking again would change nothing
            broke = !known;
            return on;
        } finally {
            synchronized (this) {
                looking = false;
                failed += broke ? 1 : 0;
                settled |= known || failed >= MAX_FAILED;
            }
        }
    }
}
