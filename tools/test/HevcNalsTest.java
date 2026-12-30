package com.tj.linkmeter;

/** Tests HevcNals (key picture and parameter-set detection in whole H.265 pictures). Not part of the app. */
public final class HevcNalsTest {
    private static int checks;
    private static int fails;

    private HevcNalsTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** One NAL: 00 00 00 01, the header (type in bits 1..6 of the first byte, second byte 01) and a few payload bytes. */
    private static byte[] nal(int type) {
        return new byte[] {0, 0, 0, 1, (byte) (type << 1), 1, 0x55, 0x66};
    }

    private static byte[] cat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    public static void main(String[] a) {
        byte[] key = cat(nal(32), nal(33), nal(34), nal(19));
        yes(HevcNals.isKey(key, key.length), "VPS SPS PPS IDR is a key picture");
        yes(HevcNals.hasParameterSets(key, key.length), "the parameter sets are seen");
        yes(HevcNals.startsWithParameterSet(key, key.length), "it starts with a parameter set");
        int[] t = HevcNals.types(key, key.length);
        yes(t.length == 4 && t[0] == 32 && t[1] == 33 && t[2] == 34 && t[3] == 19, "the NAL types come out in order");

        byte[] p = cat(nal(1));
        yes(!HevcNals.isKey(p, p.length), "a TRAIL picture is not a key picture");
        yes(!HevcNals.hasParameterSets(p, p.length), "it has no parameter sets");
        yes(!HevcNals.startsWithParameterSet(p, p.length), "it does not start with one");

        byte[] cra = cat(nal(21));
        yes(HevcNals.isKey(cra, cra.length), "CRA (21) is a random-access picture");
        byte[] idrn = cat(nal(20));
        yes(HevcNals.isKey(idrn, idrn.length), "IDR_N_LP (20) is a key picture");
        byte[] bla = cat(nal(16));
        yes(HevcNals.isKey(bla, bla.length), "BLA (16) is a random-access picture");
        byte[] reserved = cat(nal(22));
        yes(!HevcNals.isKey(reserved, reserved.length), "22 is reserved, not a key picture");

        // three-byte start codes too
        byte[] short3 = new byte[] {0, 0, 1, (byte) (19 << 1), 1, 9};
        yes(HevcNals.isKey(short3, short3.length), "a three-byte start code works");
        yes(HevcNals.types(new byte[] {1, 2, 3}, 3).length == 0, "no start code, no NAL");

        // the encoder put an AUD (35) first: parameter sets are not first, but are there
        byte[] aud = cat(nal(35), nal(32), nal(19));
        yes(!HevcNals.startsWithParameterSet(aud, aud.length) && HevcNals.hasParameterSets(aud, aud.length), "AUD first: has, but does not start with");

        // round 76 (F36): one look gives what the two searches gave, for every picture an encoder makes: parameter sets, AUD or SEI in any
        // number, then the slices of one picture (all of one kind)
        java.util.Random rnd = new java.util.Random(76);
        int[] front = {32, 33, 34, 35, 39};
        for (int round = 0; round < 3000; round++) {
            byte[] pic = new byte[0];
            for (int i = rnd.nextInt(5); i > 0; i--) {
                pic = cat(pic, nal(front[rnd.nextInt(front.length)]));
            }
            int type = rnd.nextInt(32);
            for (int i = 1 + rnd.nextInt(3); i > 0; i--) {
                pic = cat(pic, nal(type), new byte[rnd.nextInt(40)]);
            }
            boolean key2 = false;
            boolean params = false;
            for (int u : HevcNals.types(pic, pic.length)) {
                key2 |= u >= 16 && u <= 21;
                params |= u >= 32 && u <= 34;
            }
            int f = HevcNals.flags(pic, pic.length);
            if (((f & HevcNals.KEY) != 0) != key2 || ((f & HevcNals.PARAMS) != 0) != params) {
                yes(false, "flags differ in round " + round);
                break;
            }
        }
        yes(HevcNals.flags(new byte[] {1, 2, 3}, 3) == 0 && HevcNals.flags(new byte[0], 0) == 0, "nothing in it, no flags");
        yes(HevcNals.flags(cat(nal(32), nal(33), nal(34)), 24) == HevcNals.PARAMS, "a header without a picture");

        System.out.println("HevcNals: " + checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
