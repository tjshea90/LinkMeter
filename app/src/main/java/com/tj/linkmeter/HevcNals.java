package com.tj.linkmeter;

/**
 * H.265 (HEVC) packets from the phone's built-in engine are whole pictures in Annex-B form, so the tablet needs no framer; it only has to
 * know whether a picture is a keyframe (the decoder wants that flag) and whether it carries the parameter sets. NAL type is bits 1..6 of
 * the first byte after the start code: 32 VPS, 33 SPS, 34 PPS; 16..21 are the random-access (key) pictures, 19 and 20 IDR, 21 CRA.
 */
final class HevcNals {
    private HevcNals() {}

    /** The type of every NAL unit in the first n bytes, in order. */
    static int[] types(byte[] b, int n) {
        int[] out = new int[16];
        int count = 0;
        for (int i = 0; i + 3 < n; i++) {
            if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 1) {
                if (count == out.length) {
                    out = java.util.Arrays.copyOf(out, count * 2);
                }
                out[count++] = (b[i + 3] >> 1) & 0x3f;
                i += 3;
            }
        }
        return java.util.Arrays.copyOf(out, count);
    }

    static final int KEY = 1;
    static final int PARAMS = 2;

    /**
     * Both answers for one whole picture in one look: {@link #KEY} and {@link #PARAMS}. It ends at the first picture unit (type below 32): the
     * parameter sets always stand before it, and all units of one picture are of the same kind (round 76, F36: every picture was searched
     * twice from start to end).
     */
    static int flags(byte[] b, int n) {
        int f = 0;
        for (int i = 0; i + 3 < n; i++) {
            if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 1) {
                int t = (b[i + 3] >> 1) & 0x3f;
                if (t < 32) {
                    return t >= 16 && t <= 21 ? f | KEY : f;
                }
                if (t <= 34) {
                    f |= PARAMS;
                }
                i += 3;
            }
        }
        return f;
    }

    /** True when the picture is a random-access one (a decoder can start there). */
    static boolean isKey(byte[] b, int n) {
        for (int t : types(b, n)) {
            if (t >= 16 && t <= 21) {
                return true;
            }
        }
        return false;
    }

    /** True when the packet carries a VPS, SPS or PPS. */
    static boolean hasParameterSets(byte[] b, int n) {
        for (int t : types(b, n)) {
            if (t >= 32 && t <= 34) {
                return true;
            }
        }
        return false;
    }

    /** True when the packet STARTS with a parameter set (the encoder already glued the header in front of the keyframe). */
    static boolean startsWithParameterSet(byte[] b, int n) {
        int[] t = types(b, Math.min(n, 12));
        return t.length > 0 && t[0] >= 32 && t[0] <= 34;
    }
}
