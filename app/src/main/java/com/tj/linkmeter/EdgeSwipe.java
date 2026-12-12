package com.tj.linkmeter;

/**
 * Round 39 (M6 of docs/RUN_APP_HUB_PLAN.md). The Run app's control panel comes out with a swipe in from the right edge. Until round 38 a
 * 22dp strip on that edge caught the swipe and ate every other touch there too, so a button at the very right of a phone app could not
 * be tapped. Now a touch that starts at the edge is held back for a moment while this rule decides what it is:
 * SWIPE (left, mostly sideways, far enough): the panel comes out and the app never sees the touch;
 * PASS (anything else: a tap, a long press, a drag up or down or to the right): the held events go to the app as they happened;
 * WAIT: not clear yet, keep holding.
 * Pure Java so tools/test.sh checks it; all distances are pixels.
 */
public final class EdgeSwipe {
    public static final int WAIT = 0;
    public static final int SWIPE = 1;
    public static final int PASS = 2;

    /**
     * How long a touch at the edge is held at most before it goes to the app (a long press must still be a long press). Round 42 kept
     * 220 ms after its pre-release review (R16): 160 ms would have let a slow swipe for the panel go to the app instead. What round 42
     * changed for Mica A5/B10 is WHERE touches are held (only the middle band of the edge, see atEdge with y), not how long.
     */
    public static final long HOLD_MS = 220;

    /**
     * Round 42 (Gemini B5 of v0.2.279, Mica B10): only the middle of the edge opens the panel, from BAND_TOP to BAND_BOTTOM of the height,
     * around the handle. A touch nearer a corner (an app's menu button at the top right, a Send button at the bottom right) goes to the app
     * at once, with no hold at all.
     */
    public static final float BAND_TOP = 0.15f;
    public static final float BAND_BOTTOM = 0.85f;

    private EdgeSwipe() {
    }

    /** Does a touch that goes down at x start at the edge (the last edgePx of a width w)? */
    public static boolean atEdge(float x, int w, int edgePx) {
        return w > 0 && edgePx > 0 && x >= w - edgePx;
    }

    /** Round 42: at the edge AND in the middle band of the height h (see BAND_TOP): only such a touch is held. */
    public static boolean atEdge(float x, float y, int w, int h, int edgePx) {
        return atEdge(x, w, edgePx) && h > 0 && y >= h * BAND_TOP && y <= h * BAND_BOTTOM;
    }

    /**
     * While the finger moves. dx = how far it went left (positive) since it went down, dy = how far up or down. openPx is how far left
     * opens the panel, slopPx how far a finger may wander and still be undecided.
     */
    public static int moved(float dx, float dy, int openPx, int slopPx) {
        float ady = Math.abs(dy);
        if (dx >= openPx && dx > 2 * ady) {
            return SWIPE;
        }
        if (ady > slopPx && ady >= dx / 2) {
            return PASS; // up or down: the app's own scroll
        }
        if (-dx > slopPx) {
            return PASS; // to the right: not toward the panel
        }
        return WAIT;
    }

    /** The finger came up (or the hold ran out) before a swipe was seen: the app gets the touch. */
    public static int ended() {
        return PASS;
    }
}
