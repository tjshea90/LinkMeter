package com.tj.linkmeter;

/**
 * Pure (docs/FLOATING_PHONE.md, "Accessibility on demand"): when the floating phone's accessibility service should be switched on, for the
 * user who chose "switch Accessibility on only while I use the floating phone". The service costs nothing per event (it asks for none), but
 * while any accessibility service is on Android tells EVERY app so, and some apps then do extra work; so the service is on only while there
 * is a reason: a call is on or ringing (seen while LinkMeter is open), the user asked to see the phone, the small texting card is open, or a
 * call was on a moment ago (the card shows how long it lasted). A phone that rings while LinkMeter is closed is not heard: nothing listens
 * then, which is the price of having nothing running.
 */
final class FloatServiceRules {
    private FloatServiceRules() {}

    /** How long the service stays on after the last reason went away (the card's "call ended" line, a quick second call). */
    static final long LINGER_MS = 90_000;

    /**
     * @param floatOn      "pop up when the phone rings or a call is on" is switched on
     * @param callsWatch   the user has used calls (the phone's picture is wanted at all)
     * @param callOn       the phone says a call is ringing or on
     * @param pinned       the user pressed "Show the phone now" and has not closed the card
     * @param textOpen     the small texting card is open
     * @param sinceBusyMs  milliseconds since the last of those was true (a large number when none ever was)
     */
    static boolean wantOn(boolean floatOn, boolean callsWatch, boolean callOn, boolean pinned, boolean textOpen, long sinceBusyMs) {
        if (pinned || textOpen) {
            return true; // the user asked for the card: it needs its host whatever the pop-up switch says
        }
        if (!floatOn || !callsWatch) {
            return false;
        }
        return callOn || (sinceBusyMs >= 0 && sinceBusyMs < LINGER_MS);
    }

    /**
     * Whether the floating phone listens to the phone (holds the shared CallWatch) while its service runs: only where it can do something with
     * what it hears, which is whenever a card can be on the screen (the pop-up is switched on, the user asked to see the phone, the dial pad is
     * open, or the texting card is open). Before this rule it listened from the moment the service connected, with the pop-up switch off too.
     *
     * <p>Round 55 (docs/POWER_REVIEW_R55_TABLET.md, T1): and only while the tablet's screen is on. With the screen off no card can be seen (nothing
     * here turns the screen on), yet the one long request (a new one every {@code RemoteCalls.WAIT_S} seconds) went on all night and woke the
     * tablet and the phone for each answer. The screen coming on asks the phone at once (the controller's screen receiver), so a ringing call
     * still shows within a moment of the user looking.
     */
    static boolean wantsWatch(boolean floatOn, boolean pinned, boolean textOpen, boolean padOpen, boolean screenOn) {
        return screenOn && (floatOn || pinned || textOpen || padOpen);
    }

    /**
     * Round 55 (T1): whether the small texting card listens for news at the phone (its own waiting request). Only while the card is up AND the
     * tablet's screen is on; the screen coming on starts it again, and that first look asks for the list at once.
     */
    static boolean textWatch(boolean cardUp, boolean screenOn) {
        return cardUp && screenOn;
    }

    /** Round 55 (T1): the phone card's once-a-second clock (the call's length) runs only while the card is up and the tablet's screen is on. */
    static boolean cardTick(boolean cardUp, boolean screenOn) {
        return cardUp && screenOn;
    }

    /** The line under the switch: what is true now, in plain words. */
    static String stateLine(boolean onDemand, boolean canToggle, boolean serviceOn) {
        if (!onDemand) {
            return "Off (the default): Accessibility is on only when you switch it on yourself in Android's settings.";
        }
        if (!canToggle) {
            return "Needs a one-time permission first (the adb command is below). Until then nothing changes: Accessibility is on only when you "
                    + "switch it on yourself.";
        }
        return serviceOn ? "On: Accessibility is switched on now, it goes off by itself about a minute and a half after the last call."
                : "On: Accessibility is off now, it comes on by itself when a call shows while LinkMeter is open.";
    }
}
