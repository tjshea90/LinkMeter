package com.tj.linkmeter;

/**
 * Pure (docs/FLOATING_PHONE.md, "Accessibility is off by default"): LinkMeter's one accessibility service, the floating phone's host
 * ({@link FloatingPhoneAccess}), is OFF by default and stays off until the user switches it on in Android's Accessibility settings. A new
 * install is already off (Android never switches a service on by itself); the one thing left to decide is an install that was updated while
 * the service was ON, as on the user's tablet before this rule existed: that service switches ITSELF off, once ({@code
 * AccessibilityService.disableSelf}, no permission needed), and from then on a switch-on by the user is never undone. The flag that says "this
 * is settled" is {@link Cfg#a11yOffDone}; this class decides when it may be set and when the switch-off happens.
 *
 * <p>The life of the flag: it starts unset. It is set (1) when the app starts, or is updated, and the service is NOT on (nothing is left to switch
 * off, and a switch-on that comes later is the user's own), (2) when the user is taken to Android's Accessibility screen by the app's prompt (they
 * are switching it on on purpose), (3) at the service's first connect, whether that connect switched the service off, or the app manages the
 * service itself (the on-demand switch with its permission: its "on" is the app's own doing and must not be undone the moment it happens).
 */
final class A11yOffRules {
    private A11yOffRules() {}

    /**
     * The service has just connected: should it switch itself off now? Only while the flag is unset, and never where the app manages the
     * service itself ({@link FloatingPhone#onDemandActive}).
     */
    static boolean switchOffAtConnect(boolean done, boolean onDemandActive) {
        return !done && !onDemandActive;
    }

    /**
     * The app starts, or was just updated, and looks at Android's list of enabled accessibility services: what is the flag afterwards? A service
     * that is not in the list leaves nothing to switch off, so the flag is set; one that is in the list leaves it as it was (the service's own
     * connect settles it).
     */
    static boolean doneAfterLook(boolean done, boolean serviceListed) {
        return done || !serviceListed;
    }

    /** The prompt's title. */
    static final String PROMPT_TITLE = "The floating phone needs Accessibility";

    /**
     * What the prompt says to the user, who asked to see the floating phone while the service is off: why it is off, what it is for, where to
     * switch it on. Where Android allows "Display over other apps" (not on a Go tablet) the prompt says there is a way without Accessibility.
     */
    static String promptText(boolean overlayUnavailable) {
        String why = overlayUnavailable
                ? "The floating phone needs it here, because Android turns \"Display over other apps\" off on this tablet. "
                : "";
        String other = overlayUnavailable
                ? ""
                : "\n\nOr use Android's \"Display over other apps\" instead (the third button): that way needs no Accessibility at all.";
        return "LinkMeter keeps Accessibility off until you switch it on yourself. " + why
                + "It is used only to draw the small phone window over other apps: it asks for no window content, receives no events and never "
                + "looks at your screen.\n\nPress \"" + PROMPT_OPEN + "\", open \"LinkMeter floating phone\", switch it on and allow it, then come "
                + "back. You can switch it off there again at any time." + other;
    }

    /** The prompt's button that opens Android's Accessibility settings. */
    static final String PROMPT_OPEN = "Open Accessibility settings";
    /** The prompt's button that does nothing. */
    static final String PROMPT_LATER = "Not now";
    /** The prompt's third button, only where Android allows the other way. */
    static final String PROMPT_OVERLAY = "Display over other apps";
}
