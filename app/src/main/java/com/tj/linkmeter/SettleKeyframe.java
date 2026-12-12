package com.tj.linkmeter;

/**
 * Pure Java (no Android classes), so it is tested on a computer: tools/test/SettleKeyframeTest.java.
 *
 * Phone side, built-in video engine (Screen tab and Run app). Asks the encoder for ONE clean picture (a keyframe) when the screen settles
 * after real change.
 *
 * Why (round 37, the owner's two screenshots of the Screen tab, 2026-12-12): after a scroll or a page change the picture kept the blocks
 * and smears of the moving picture for as long as the screen stayed still. One showed "Balanced, 2 fps, 148 kbit/s (peak 1060)" with
 * ghost blocks of text; the other "9 fps, 2 kbit/s" with a smeared address bar while a spinner turned. Nine pictures a second in 2 kbit/s
 * is about 28 bytes a picture: the phone's encoder codes the parts of a picture that did not change as "same as before" (skipped
 * blocks) and never sharpens them, however much bitrate is free. The repeat of a still picture (ScreenEncoder,
 * "repeat-previous-frame-after") was meant to sharpen a screen that stops, and rounds 35-36 assumed it did; on this encoder it does
 * not. Only a keyframe draws the whole picture again, and the encoder makes one by itself only every 20 s (KEY_I_FRAME_INTERVAL), or
 * when the bitrate came back after a cut (BitrateGovernor).
 *
 * So: a picture bigger than {@link #QUIET_BYTES} is real change (a scroll step, a new page, a menu opening); a smaller one is one of the
 * encoder's repeats, a blinking cursor, a clock or a spinner. Once real change worth {@link #dirtyBytes} has gone out since the last
 * keyframe, the first small picture that comes {@link #SETTLE_MS} or more after the last big one means the screen has settled: one
 * keyframe is asked for. It lands on the next picture, normally one of the ten repeats the encoder makes in the second after the
 * screen stops, so a still screen is clean within about a third of a second. At most one is asked for in {@link #GAP_MS}; one held back
 * by that gap is asked for at the first small picture after it (the repeats go on for a second after the screen stops, longer than the
 * gap). A keyframe costs a few tens of KB once per settle; video that keeps moving (a film) never settles and asks for nothing.
 */
final class SettleKeyframe {
    /** A picture this small is not real change: the encoder's repeat of a still screen (tens of bytes), a cursor, a clock, a spinner. */
    static final int QUIET_BYTES = 800;
    /** Real change worth less than this since the last keyframe leaves too little damage to be worth a keyframe (a typed letter). */
    static final long MIN_DIRTY_BYTES = 4000;
    /** A small picture this long after the last big one: the screen has settled (the encoder's first repeat comes 100 ms after it). */
    static final long SETTLE_MS = 90;
    /** At most one keyframe asked for in this long (a keyframe is many times the size of an ordinary picture). */
    static final long GAP_MS = 1000;

    /** Real change since the last keyframe that makes one worth asking for: about one picture's share of the bitrate, at least {@link #MIN_DIRTY_BYTES}. */
    private final long dirtyBytes;
    /** Bytes of real change sent since the last keyframe went out. */
    private long dirty;
    private long lastBusyMs = Long.MIN_VALUE;
    private long lastAskMs = Long.MIN_VALUE;
    private int asked;
    private int seen;
    private int elsewhere;

    /**
     * @param bps the bitrate the user chose
     * @param fps the frame-rate cap (0: none, counted as 60): with the bitrate it gives one picture's share, the size of a picture made
     *            while the screen moves
     */
    SettleKeyframe(long bps, int fps) {
        long share = Math.max(0, bps) / 8 / (fps > 0 ? fps : 60);
        this.dirtyBytes = Math.max(MIN_DIRTY_BYTES, share);
    }

    /** Real change since the last keyframe that makes one worth asking for (for the tests and the Probe). */
    long dirtyLimit() {
        return dirtyBytes;
    }

    /**
     * One picture went out.
     * @param key it is a keyframe (whoever asked for it, or the encoder's own every 20 s)
     * @return true when a keyframe should be asked for now
     */
    boolean onPicture(long nowMs, int bytes, boolean key) {
        if (key) {
            dirty = 0; // the whole picture was drawn again: nothing left to clean
            seen++;
            return false;
        }
        if (bytes > QUIET_BYTES) {
            dirty += bytes;
            lastBusyMs = nowMs;
            return false;
        }
        if (dirty < dirtyBytes || nowMs - lastBusyMs < SETTLE_MS) {
            return false;
        }
        if (lastAskMs != Long.MIN_VALUE && nowMs - lastAskMs < GAP_MS) {
            return false; // asked a moment ago (it may be on its way): the next small picture after the gap asks again if none came
        }
        lastAskMs = nowMs;
        asked++;
        return true;
    }

    /** A keyframe was asked for for another reason (BitrateGovernor) at this moment: it counts against the gap, none is asked on top. */
    void askedElsewhere(long nowMs) {
        lastAskMs = nowMs;
        elsewhere++;
    }

    /** For the Probe: how often the screen settled and a clean picture was asked for, and how many keyframes really went out. */
    String summary() {
        return asked + " clean pictures asked for when the screen settled after change (" + elsewhere + " more for the bitrate), "
                + seen + " keyframes sent";
    }

    /**
     * True when the picture b[off, off + n) starts with a parameter set. The built-in engine puts the stream header in front of every
     * keyframe and of nothing else (ScreenEncoder), so this is how the phone app tells a keyframe from the bytes it passes on.
     * H.264: SPS (7) or PPS (8); H.265: VPS, SPS or PPS (32-34). Looks only at the first NAL unit, behind a start code in the first bytes.
     */
    static boolean startsWithHeader(byte[] b, int off, int n, boolean hevc) {
        int end = off + Math.min(n, 16);
        for (int i = off; i + 3 < end; i++) {
            if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 1) {
                int h = b[i + 3] & 0xFF;
                if (hevc) {
                    int t = (h >> 1) & 0x3F;
                    return t >= 32 && t <= 34;
                }
                int t = h & 0x1F;
                return t == 7 || t == 8;
            }
            if (b[i] != 0) {
                return false; // something before the first start code: not a picture the engine made
            }
        }
        return false;
    }
}
