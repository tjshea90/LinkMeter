package com.tj.linkmeter;

/**
 * Round 74 (Tj: "a way I can temporarily pause apps on screen exactly as they are ... with safeguards that it automatically closes after some
 * time"). No Android in here (tested in tools/test/HoldRulesTest.java). The rules of a Run app that waits while nobody looks at it: how
 * long, when a waiting app may simply be shown again, and what the tablet does when its user comes back. The phone's half that keeps the
 * app is {@link HeldApp}, the tablet's half is AppStream.
 */
final class HoldRules {
    /** How long an app waits before it closes by itself: about as long as a code sent by mail stays good. The tablet asks for it (&keep=). */
    static final int KEEP_S = 600;
    /** The phone never keeps an app longer than this, whatever a tablet asks. */
    static final int MAX_S = 1800;
    /** The phone's X-Caps words: it can keep an app waiting; it did, and this is that app as it was. */
    static final String CAP = "hold";
    static final String CAP_KEPT = "kept";
    /** A tablet silent for longer than this had left before its connection was seen to end (its sign of life comes every minute). */
    static final long SILENT_MS = 120_000L;

    private HoldRules() {
    }

    /** Seconds to keep the app from now on: what was asked, less the time a vanished tablet had been silent already. 0: do not keep it. */
    static int seconds(long asked, long tabletIdleMs) {
        if (asked <= 0) {
            return 0;
        }
        long s = Math.min(MAX_S, asked);
        if (tabletIdleMs > SILENT_MS) {
            s -= tabletIdleMs / 1000;
        }
        return s < 5 ? 0 : (int) s;
    }

    /**
     * Whether an app that waits on a display of hw x hh at hdpi can be shown for a request of w x h at dpi as it is. Its display is never
     * changed (the app would lay itself out again): the tablet held the other way round, or a few pixels more or less of room, is fine
     * (the picture is fitted in); another picture size or app size chosen in the options is not.
     */
    static boolean fits(int w, int h, int dpi, int hw, int hh, int hdpi) {
        if (w <= 0 || h <= 0 || hw <= 0 || hh <= 0 || hdpi <= 0 || !near(dpi, hdpi)) {
            return false;
        }
        return near(Math.min(w, h), Math.min(hw, hh)) && near(Math.max(w, h), Math.max(hw, hh));
    }

    private static boolean near(int a, int b) {
        return Math.abs(a - b) * 100L <= 12L * b;
    }

    // ---- the tablet

    /** The user is back at a paused app. */
    static final int STAY = 0;
    /** It goes on by itself, as it was. */
    static final int GO_ON = 1;
    /** It waited too long and was closed: said, and opened again only by a tap. */
    static final int OVER = 2;

    /**
     * What a paused window does when the tablet's user looks at it again. left: the window was out of sight (another app, the screen off)
     * since it paused, so this is a coming back; a pause pressed a moment ago stays a pause. pausedAt, now: elapsedRealtime.
     */
    static int back(boolean left, long pausedAt, long now) {
        if (expired(pausedAt, now)) {
            return OVER;
        }
        return left ? GO_ON : STAY;
    }

    /** The phone has closed the app by now (it counts from the same moment). A clock that went backwards (the tablet restarted) counts as over. */
    static boolean expired(long pausedAt, long now) {
        return now < pausedAt || now - pausedAt >= KEEP_S * 1000L;
    }
}
