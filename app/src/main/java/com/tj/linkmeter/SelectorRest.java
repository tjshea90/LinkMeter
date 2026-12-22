package com.tj.linkmeter;

import java.nio.channels.ClosedChannelException;
import java.nio.channels.SelectableChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;

/**
 * No Android in here (tested by tools/test/FastQuietTest.java with Android's own way of waiting). Lets the one thread of a relay or an
 * engine really sleep in its {@link Selector} on Android while it wants nothing from a socket whose far end is gone.
 *
 * Android's Selector waits with poll(2), and a key with {@code interestOps(0)} STAYS in the list it hands to the kernel. The kernel always
 * reports a dead socket (reset by the far end, or closed both ways), asked for or not. So one such connection made select() return at once
 * with nothing to do, again and again, for as long as the connection stayed: a whole processor core (round 65: the phone's Fast Wi-Fi
 * relay used 29 of LinkMeter's 30 minutes of processor time). It is an everyday state: a web server closes a kept-open connection and
 * later resets it while the tablet's app still holds its own side; an app gives up while the phone is still connecting; a reset reaches a
 * connection whose buffers are full because the app does not read (a paused video). Java on a computer takes such a socket out of the
 * list, so nothing there ever showed it.
 *
 * The remedy costs nothing while things are normal: only when select() has come back {@link #TURNS} times in a row with nothing at all to
 * do are the keys nobody wants anything from taken out of the selector. {@link #want} puts a socket back the moment something is wanted from
 * it again; a dead one then says so at once, and the connection ends as it always did.
 */
final class SelectorRest {
    /** This many turns in a row with nothing to do: not a stray wake-up any more. */
    static final int TURNS = 3;

    private int empty;

    /** For "LinkMeter's power use" (only the loop's thread writes them): turns of the loop, those with nothing to do, sockets taken out. */
    volatile long turns;
    volatile long idleTurns;
    volatile long takenOut;

    /**
     * After every turn of the loop, just before it waits again. The next select() must come before any {@link #want} (a cancelled key leaves
     * the selector only there; until then register() throws), so a loop that ends here must not ask for anything again while it closes up.
     * did: something was ready, came in from another thread, or was due.
     */
    void turn(Selector s, boolean did) {
        turns++;
        if (did) {
            empty = 0;
            return;
        }
        idleTurns++;
        if (++empty < TURNS) {
            return;
        }
        empty = 0;
        for (SelectionKey k : s.keys()) {
            if (k.isValid() && k.interestOps() == 0) {
                k.cancel();
                takenOut++;
            }
        }
    }

    /** What the loop waits for on this socket from now on; the socket's key, a new one if it had been taken out. */
    static SelectionKey want(SelectableChannel c, SelectionKey k, Selector s, int ops, Object who) {
        if (k.isValid()) {
            if (k.interestOps() != ops) {
                k.interestOps(ops);
            }
            return k;
        }
        if (ops == 0) {
            return k;
        }
        try {
            return c.register(s, ops, who);
        } catch (ClosedChannelException e) {
            return k; // closed: nothing to wait for
        }
    }
}
