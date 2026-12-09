package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/GuardRulesTest.java). When the phone may stop holding on for the tablet.
 *
 * The story behind it (field report 2026-12-09, the phone died overnight): a video, a sound or a touch connection from the tablet was
 * believed to last "while the tablet is there", but nothing ever noticed that the tablet was NOT there any more (Wi-Fi switched off, airplane
 * mode, the hotspot turned off, a crash): the phone's threads read with no time limit, so the connection stayed "open" for ever, and with it
 * everything that belongs to it: the dimmed screen wake lock, the panel held off, the app on its display, the location and text size that were
 * changed, the long screen timeout. Now (1) every such connection is checked by TCP itself (keep-alive, see StreamGuard) and (2) the phone ends
 * ALL of them when it has heard nothing at all from the tablet for {@link #LEASE_MS}, and (3) every wake lock of a stream is a short LEASE
 * that the watcher renews only while a stream is open and the tablet has been heard: whatever else goes wrong, it lapses by itself.
 */
final class GuardRules {
    /** No request, no touch line, no "still here" line from the tablet for this long: it is gone, every stream is closed. */
    static final long LEASE_MS = 4 * 60 * 1000L;
    /** How often the watcher looks (and renews the leases). It exists only while a stream is open. */
    static final long TICK_MS = 20 * 1000L;
    /** One lease of a wake lock: it is acquired for this long and renewed every tick, so it can outlive its stream by this much at most. */
    static final long LOCK_MS = 90 * 1000L;

    private GuardRules() {}

    enum Do {
        /** No stream is open: the watcher ends (nothing runs on the phone for this while the tablet is not streaming). */
        END,
        /** A stream is open and the tablet is still there: renew the leases. */
        RENEW,
        /** A stream is open and the tablet has been silent too long: close them all, renew nothing. */
        CLOSE_ALL
    }

    /** What one look of the watcher does. {@code streams}: connections open now; {@code idleMs}: time since the tablet's last sign of life. */
    static Do tick(int streams, long idleMs) {
        if (streams <= 0) {
            return Do.END;
        }
        return idleMs > LEASE_MS ? Do.CLOSE_ALL : Do.RENEW;
    }

    /**
     * Android's display states (Display.STATE_*): 1 off, 2 on, 3 doze (the always-on display), 4 doze suspended, 5 VR, 6 on suspended, 0 unknown.
     * The panel may be switched back ON only while Android itself has the display on. A phone that fell asleep while the panel was held off
     * has its display off already, and switching the panel on then would light a sleeping phone for nothing (nothing would ever switch it off
     * again: Android believes it is off). Unknown means the old behaviour: switch it on.
     */
    static boolean panelMayBeSwitchedOn(int displayState) {
        return displayState != 1 && displayState != 3 && displayState != 4;
    }
}
