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
     */
    static boolean wantsWatch(boolean floatOn, boolean pinned, boolean textOpen, boolean padOpen) {
        return floatOn || pinned || textOpen || padOpen;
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
