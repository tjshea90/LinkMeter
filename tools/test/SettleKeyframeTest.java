package com.tj.linkmeter;

/**
 * Tests SettleKeyframe, the phone's rule for one clean picture (a keyframe) when the shared screen settles after real change. Not part
 * of the app. The pictures are made up from what the owner's screenshots of 2026-12-12 showed: a scroll at Balanced (3 Mbit/s, 60 fps
 * cap: about 6 KB a picture), the encoder's repeats of a still screen (tens of bytes, 0.1 s apart, ten of them), a spinner after a page
 * change (9 pictures a second of a few hundred bytes).
 */
public final class SettleKeyframeTest {
    private static int checks;
    private static int fails;

    private SettleKeyframeTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** A scroll: n pictures of the given size, 16 ms apart. Returns the time of the last one; asks are counted into asks[0]. */
    private static long scroll(SettleKeyframe s, long t, int n, int bytes, int[] asks) {
        for (int i = 0; i < n; i++) {
            t += 16;
            if (s.onPicture(t, bytes, false)) {
                asks[0]++;
            }
        }
        return t;
    }

    public static void main(String[] a) {
        // the owner's first screenshot: Balanced, a scroll, then the screen stops and the encoder repeats it ten times
        SettleKeyframe s = new SettleKeyframe(3_000_000, 60);
        yes(s.dirtyLimit() == 6250, "Balanced at 60 fps: one picture's share is 6250 bytes (" + s.dirtyLimit() + ")");
        int[] asks = {0};
        long t = scroll(s, 10_000, 40, 6000, asks);
        yes(asks[0] == 0, "nothing is asked for while the screen moves");
        long askedAt = -1;
        int askedRepeat = -1;
        for (int r = 1; r <= 10; r++) {
            t += 100;
            if (s.onPicture(t, 30, false)) {
                asks[0]++;
                if (askedAt < 0) {
                    askedAt = t;
                    askedRepeat = r;
                }
            }
        }
        yes(asks[0] == 1, "one keyframe is asked for when the scroll stops (" + asks[0] + ")");
        yes(askedRepeat == 1, "at the encoder's first repeat, so the next repeat is the clean picture (repeat " + askedRepeat + ")");

        // the keyframe comes on the next repeat: nothing more is asked for, even after the gap
        s = new SettleKeyframe(3_000_000, 60);
        asks[0] = 0;
        t = scroll(s, 10_000, 40, 6000, asks);
        t += 100;
        yes(s.onPicture(t, 30, false), "first repeat asks");
        t += 100;
        yes(!s.onPicture(t, 45_000, true), "the keyframe itself asks for nothing");
        boolean again = false;
        for (int r = 0; r < 30; r++) {
            t += 100;
            again |= s.onPicture(t, 30, false);
        }
        yes(!again, "after the keyframe the repeats and a blinking cursor ask for nothing more");

        // the owner's second screenshot: a page change (one big picture), then a spinner at 9 pictures a second, never a still screen
        s = new SettleKeyframe(1_500_000, 60);
        t = 10_000;
        yes(!s.onPicture(t, 17_000, false), "the page change itself asks for nothing");
        t += 111;
        yes(s.onPicture(t, 300, false), "the first spinner picture after it asks for the clean picture");
        boolean more = false;
        for (int i = 0; i < 12; i++) {
            t += 111;
            more |= s.onPicture(t, 300, false);
        }
        yes(more, "if no keyframe came, it is asked for again after the gap (the encoder may have refused one)");

        // a spinner or cursor alone, a few typed letters: never worth a keyframe
        s = new SettleKeyframe(3_000_000, 60);
        t = 10_000;
        boolean any = false;
        for (int i = 0; i < 600; i++) {
            t += 111;
            any |= s.onPicture(t, i % 100 == 0 ? 900 : 300, false); // six letters typed in a minute (900 bytes each)
        }
        yes(!any, "a spinner, a cursor and a few typed letters never ask for a keyframe");
        // ...but enough typing adds up to real change: once per 6250 bytes of it, the keyframe coming on the next picture
        s = new SettleKeyframe(3_000_000, 60);
        t = 10_000;
        int typed = 0;
        int typedAt = -1;
        for (int i = 1; i <= 10; i++) {
            t += 300;
            typed += s.onPicture(t, 900, false) ? 1 : 0; // a letter
            t += 100;
            if (s.onPicture(t, 30, false)) { // the encoder's repeat after it
                typed++;
                typedAt = i;
                t += 100;
                s.onPicture(t, 40_000, true); // the keyframe, on the next repeat
            }
        }
        yes(typed == 1 && typedAt == 7, "ten letters: one keyframe, after the seventh (over 6250 bytes) (" + typed + ", " + typedAt + ")");

        // a film keeps moving: big pictures 33 ms apart never settle
        s = new SettleKeyframe(3_000_000, 60);
        t = 10_000;
        any = false;
        for (int i = 0; i < 3000; i++) {
            t += 33;
            any |= s.onPicture(t, 9000, i % 600 == 0);
        }
        yes(!any, "video that keeps moving never asks");

        // the gap: scroll, stop (ask), the keyframe comes; another short scroll right after, then stop: the second ask waits for the
        // gap but still comes while the encoder repeats the still screen (ten repeats over a second)
        s = new SettleKeyframe(3_000_000, 60);
        asks[0] = 0;
        t = scroll(s, 10_000, 40, 6000, asks);
        t += 100;
        long first = s.onPicture(t, 30, false) ? t : -1;
        t += 100;
        s.onPicture(t, 45_000, true);
        t = scroll(s, t, 10, 6000, asks); // 160 ms of scrolling
        long second = -1;
        for (int r = 1; r <= 10 && second < 0; r++) {
            t += 100;
            if (s.onPicture(t, 30, false)) {
                second = t;
            }
        }
        yes(first > 0 && second > 0, "two stops close together: two clean pictures (" + first + ", " + second + ")");
        yes(second - first >= SettleKeyframe.GAP_MS, "never closer than the gap: " + (second - first) + " ms apart");

        // a small picture that comes too soon after a big one is part of the movement, not a stop
        s = new SettleKeyframe(3_000_000, 60);
        asks[0] = 0;
        t = scroll(s, 10_000, 40, 6000, asks);
        yes(!s.onPicture(t + 40, 500, false), "a small picture 40 ms after a big one is not a stop");
        yes(s.onPicture(t + 100, 30, false), "the repeat 100 ms after the last big one is");

        // the boundary: QUIET_BYTES is quiet, one byte more is change
        s = new SettleKeyframe(3_000_000, 60);
        t = scroll(s, 10_000, 40, 6000, asks);
        yes(s.onPicture(t + 100, SettleKeyframe.QUIET_BYTES, false), "a picture of exactly QUIET_BYTES counts as quiet");
        s = new SettleKeyframe(3_000_000, 60);
        t = scroll(s, 10_000, 40, 6000, asks);
        yes(!s.onPicture(t + 100, SettleKeyframe.QUIET_BYTES + 1, false), "one byte more is change");

        // a keyframe of the encoder's own (every 20 s) during a scroll: only the change after it counts
        s = new SettleKeyframe(3_000_000, 60);
        t = scroll(s, 10_000, 40, 6000, asks);
        t += 16;
        s.onPicture(t, 45_000, true);
        t += 16;
        s.onPicture(t, 3000, false); // a little more movement after it: under the 6250 bytes worth asking for
        yes(!s.onPicture(t + 100, 30, false), "a keyframe in the scroll: the little change after it is not worth another");

        // a keyframe asked for by the bitrate governor counts against the gap
        s = new SettleKeyframe(3_000_000, 60);
        t = scroll(s, 10_000, 40, 6000, asks);
        t += 100;
        s.askedElsewhere(t);
        yes(!s.onPicture(t, 30, false), "the governor asked at this picture: no second ask on top");
        boolean later = false;
        for (int r = 0; r < 8; r++) {
            t += 100;
            later |= s.onPicture(t, 30, false);
        }
        yes(!later, "nor within the gap");
        t += 300;
        yes(s.onPicture(t, 30, false), "if its keyframe never came, the settle rule asks after the gap");
        yes(s.summary().contains("1 clean pictures asked for") && s.summary().contains("1 more for the bitrate"), "Probe line: " + s.summary());

        // one picture's share: never under 4000 bytes, a frame cap raises it, no cap counts as 60
        yes(new SettleKeyframe(800_000, 60).dirtyLimit() == 4000, "Saver: the 4000-byte minimum");
        yes(new SettleKeyframe(3_000_000, 15).dirtyLimit() == 25_000, "Balanced at 15 fps: 25000 bytes a picture");
        yes(new SettleKeyframe(3_000_000, 0).dirtyLimit() == 6250, "no cap counts as 60 fps");
        yes(new SettleKeyframe(6_000_000, 60).dirtyLimit() == 12_500, "Sharp: 12500");

        // telling a keyframe from the bytes passed on: the engine puts the stream header in front of each keyframe only
        byte[] avcKey = {0, 0, 0, 20, 0, 0, 0, 1, 0x67, 0x64, 0, 0x1f};
        byte[] avcPps = {0, 0, 0, 20, 0, 0, 1, 0x68, (byte) 0xee};
        byte[] avcP = {0, 0, 0, 20, 0, 0, 0, 1, 0x41, (byte) 0x9a};
        byte[] avcSei = {0, 0, 0, 20, 0, 0, 1, 0x06, 0x05};
        byte[] avcIdrAlone = {0, 0, 0, 20, 0, 0, 0, 1, 0x65, (byte) 0x88};
        yes(SettleKeyframe.startsWithHeader(avcKey, 4, avcKey.length - 4, false), "H.264: SPS first (4-byte start code) is a keyframe");
        yes(SettleKeyframe.startsWithHeader(avcPps, 4, avcPps.length - 4, false), "H.264: PPS first (3-byte start code) is a keyframe");
        yes(!SettleKeyframe.startsWithHeader(avcP, 4, avcP.length - 4, false), "H.264: a P slice is not");
        yes(!SettleKeyframe.startsWithHeader(avcSei, 4, avcSei.length - 4, false), "H.264: SEI first is not");
        yes(!SettleKeyframe.startsWithHeader(avcIdrAlone, 4, avcIdrAlone.length - 4, false),
                "H.264: an IDR slice without the header in front is not (the engine always glues the header to keyframes)");
        byte[] hevcVps = {0, 0, 0, 20, 0, 0, 0, 1, 0x40, 0x01};
        byte[] hevcSps = {0, 0, 0, 20, 0, 0, 1, 0x42, 0x01};
        byte[] hevcPps = {0, 0, 0, 20, 0, 0, 1, 0x44, 0x01};
        byte[] hevcIdr = {0, 0, 0, 20, 0, 0, 0, 1, 0x26, 0x01};
        byte[] hevcTrail = {0, 0, 0, 20, 0, 0, 0, 1, 0x02, 0x01};
        yes(SettleKeyframe.startsWithHeader(hevcVps, 4, hevcVps.length - 4, true), "H.265: VPS first is a keyframe");
        yes(SettleKeyframe.startsWithHeader(hevcSps, 4, hevcSps.length - 4, true), "H.265: SPS first is a keyframe");
        yes(SettleKeyframe.startsWithHeader(hevcPps, 4, hevcPps.length - 4, true), "H.265: PPS first is a keyframe");
        yes(!SettleKeyframe.startsWithHeader(hevcIdr, 4, hevcIdr.length - 4, true), "H.265: an IDR slice alone is not");
        yes(!SettleKeyframe.startsWithHeader(hevcTrail, 4, hevcTrail.length - 4, true), "H.265: an ordinary picture is not");
        byte[] hevcAud = {0, 0, 0, 20, 0, 0, 0, 1, 0x46, 0x01};
        yes(!SettleKeyframe.startsWithHeader(hevcAud, 4, hevcAud.length - 4, true), "H.265: an access unit delimiter (35) first is not");
        yes(!SettleKeyframe.startsWithHeader(hevcVps, 4, hevcVps.length - 4, false), "an H.265 header read as H.264 is not (type 0)");
        yes(!SettleKeyframe.startsWithHeader(new byte[] {0, 0, 0, 8, 5, 0, 0, 1, 0x67, 0, 0, 0}, 4, 8, false), "bytes before a start code: not a picture");
        yes(!SettleKeyframe.startsWithHeader(new byte[] {0, 0, 0, 2, 0, 0}, 4, 2, false), "too short: not a keyframe");

        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
