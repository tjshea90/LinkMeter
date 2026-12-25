package com.tj.linkmeter;

/**
 * Round 56. No Android in here (tested in tools/test/ChatsTest.java). Is the tablet using Texts right now? The phone watches its messages
 * and contacts databases ONLY while it is (the chats' listener stays bound while the Texts switch is on, round 71: see ChatHub): from the first /sms/* request until
 * {@link #IDLE_MS} after the last one ended (the Texts tab holds a waiting request of at most 60 s at a time and a request in flight counts as use, so a tab on
 * screen is never idle). Then everything of Texts on the phone sleeps until the next request (Tj, 2026-12-20: "when I'm not using the texts tab,
 * it shouldn't be using the phone or tablet battery in the background").
 */
final class TextsIdle {
    static final long IDLE_MS = 90_000;

    private int active;
    private long lastEnd;
    private boolean awake;

    /** A request starts. True if Texts was asleep until now (the caller wakes what sleeps). */
    synchronized boolean begin(long now) {
        active++;
        boolean woke = !awake;
        awake = true;
        lastEnd = now;
        return woke;
    }

    /** A request ended (also when it failed). */
    synchronized void end(long now) {
        active = Math.max(0, active - 1);
        lastEnd = Math.max(lastEnd, now);
    }

    synchronized boolean awake() {
        return awake;
    }

    /**
     * The idle look: how many ms until the next look (> 0); 0 = asleep already, nothing to look at; -1 = it is idle now: the caller puts
     * Texts to sleep, while it holds this object's lock (so that no request can start in between and find it asleep but believe it awake).
     */
    synchronized long look(long now) {
        if (!awake) {
            return 0;
        }
        if (active > 0) {
            return IDLE_MS;
        }
        long left = lastEnd + IDLE_MS - now;
        if (left > 0) {
            return left;
        }
        awake = false;
        return -1;
    }
}
