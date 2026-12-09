package com.tj.linkmeter;

/**
 * Pure Java (no Android classes), so it is tested on a computer: tools/test/BandRulesTest.java.
 *
 * The rules for moving the phone's hotspot to 5 GHz while the tablet's Screen tab is open, and back to 2.4 GHz afterwards.
 * 5 GHz carries a picture much more smoothly but reaches less far, so the tablet only asks for it when its signal on 2.4 GHz is
 * strong, looks again once it is on 5 GHz, and goes back (and does not try again for half an hour) when 5 GHz is too weak here.
 * The phone puts 2.4 GHz back by itself once the tablet has left (BandSwap), so a tablet that crashed or lost the link cannot
 * leave the hotspot on a band it cannot reach.
 */
final class BandRules {
    private BandRules() {}

    /** The tablet's signal on 2.4 GHz (dBm) at or above which 5 GHz is tried. */
    static final int STRONG_DBM = -62;
    /** On 5 GHz, a signal below this (dBm) is too weak to keep it. */
    static final int WEAK_5_DBM = -74;
    /** After a failed or too-weak 5 GHz, no new try for this long. */
    static final long BLOCK_MS = 30 * 60 * 1000L;
    /** How long the tablet waits for the link to come back after the hotspot restarted. */
    static final long WAIT_MS = 60 * 1000L;
    /** The phone puts the band back when the tablet has not used the Screen tab or Run app for this long, and not sooner than MIN_HOLD_MS after the change. */
    static final long IDLE_MS = 3 * 60 * 1000L;
    static final long MIN_HOLD_MS = 60 * 1000L;

    static boolean is24(int freqMhz) {
        return freqMhz >= 2400 && freqMhz < 2500;
    }

    static boolean is5(int freqMhz) {
        return freqMhz >= 4900 && freqMhz < 5900;
    }

    /** Tablet: ask the phone for 5 GHz now? rssi is 0 or positive when Android gave no reading. */
    static boolean shouldSwitch(boolean enabled, int freqMhz, int rssi, long now, long blockedUntil) {
        return enabled && is24(freqMhz) && rssi < 0 && rssi >= STRONG_DBM && now >= blockedUntil;
    }

    /** Tablet: on 5 GHz now; is the signal too weak to stay? A missing reading is not "weak". */
    static boolean tooWeakOn5(int freqMhz, int rssi) {
        return is5(freqMhz) && rssi < 0 && rssi < WEAK_5_DBM;
    }

    /** Phone: has the swap outlived its use? */
    static boolean restoreDue(boolean swapped, int openStreams, long idleMs, long sinceSwapMs) {
        return swapped && openStreams == 0 && idleMs >= IDLE_MS && sinceSwapMs >= MIN_HOLD_MS;
    }
}
