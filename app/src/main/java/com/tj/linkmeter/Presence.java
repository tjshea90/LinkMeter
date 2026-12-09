package com.tj.linkmeter;

import android.os.SystemClock;

/**
 * Phone only: when the paired tablet last gave a sign of life (any request that passed the pairing check, over the hotspot or Bluetooth, and
 * every line on its touch connection). StreamGuard ends every video, sound and touch connection when this is too old
 * ({@link GuardRules#LEASE_MS}), AppDark keeps the panel off while it is recent.
 */
final class Presence {
    /** Counts from the start of the app: a phone that has just started has not lost its tablet yet. */
    private static volatile long lastSeen = SystemClock.elapsedRealtime();

    private Presence() {}

    static void touch() {
        lastSeen = SystemClock.elapsedRealtime();
    }

    static long idleMs() {
        return SystemClock.elapsedRealtime() - lastSeen;
    }
}
