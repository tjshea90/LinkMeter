package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/ErrorBudgetTest.java). How many isolated failures a loop may shrug off before it
 * must stop: the Fast Wi-Fi relay closes the one connection whose event threw and goes on (one broken connection must not end
 * the internet of the tablet's other connections), but a loop that throws again and again, many times in a few seconds, is
 * broken, and carrying on would spin the phone's CPU: then it stops, as it always did.
 *
 * Failures are counted in windows: the first failure opens a window of windowMs; more than max failures inside one window
 * is "too many"; a failure after the window has ended opens the next one.
 */
final class ErrorBudget {
    private final int max;
    private final long windowMs;
    private long windowStart;
    private int count;
    private boolean started;

    ErrorBudget(int max, long windowMs) {
        this.max = max;
        this.windowMs = windowMs;
    }

    /** One more failure at nowMs (any steady clock): true if the loop may go on, false if it has failed too often. */
    boolean allow(long nowMs) {
        if (!started || nowMs - windowStart >= windowMs || nowMs < windowStart) {
            started = true;
            windowStart = nowMs;
            count = 0;
        }
        count++;
        return count <= max;
    }
}
