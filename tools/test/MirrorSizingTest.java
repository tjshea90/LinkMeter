package com.tj.linkmeter;

public class MirrorSizingTest {
    static int fails;
    static int checks;

    static void eq(String what, int got, int want) {
        checks++;
        if (got != want) {
            System.out.println("FAIL " + what + ": got " + got + ", want " + want);
            fails++;
        }
    }

    static void eq(String what, String got, String want) {
        checks++;
        if (!String.valueOf(got).equals(want)) {
            System.out.println("FAIL " + what + ": got " + got + ", want " + want);
            fails++;
        }
    }

    public static void main(String[] a) {
        // the user's tablet: 600 x 1024 real, 56 dp columns = 60 px at 170 dpi
        String st = MirrorSizing.stages(600, 1024, 60);
        eq("stages from a portrait tablet", st, "480x1024,904x600");
        eq("stages the same whichever way the tablet is held", MirrorSizing.stages(1024, 600, 60), st);
        int[] s = MirrorSizing.parseStages("480x1024,904x600");
        eq("parsed", s == null ? -1 : s.length, 4);
        // a portrait phone (1080 x 2340) shown in the portrait stage 480 x 1024: about 473 px wide -> x1.25 = 591 -> 592
        eq("portrait phone, Balanced 720 -> capped", MirrorSizing.width(720, 1080, 2340, s), 592);
        eq("portrait phone, Sharp 1080 -> capped", MirrorSizing.width(1080, 1080, 2340, s), 592);
        eq("portrait phone, Fast 540 -> kept (never wider than asked)", MirrorSizing.width(540, 1080, 2340, s), 540);
        eq("portrait phone, Saver 432 -> kept", MirrorSizing.width(432, 1080, 2340, s), 432);
        // a landscape phone (2340 x 1080): in the landscape stage 904 x 600 the picture is 904 wide -> no cap at 720
        eq("landscape phone keeps Balanced", MirrorSizing.width(720, 2340, 1080, s), 720);
        eq("landscape phone, Sharp 1080 kept (904 x 1.25 = 1136)", MirrorSizing.width(1080, 2340, 1080, s), 1080);
        // the cap is never smaller than what is shown, on either way of holding the tablet
        for (int pw = 720; pw <= 1440; pw += 40) {
            for (int ph = 1280; ph <= 3200; ph += 160) {
                int w = MirrorSizing.width(1088, pw, ph, s);
                double shown = 0;
                for (int i = 0; i < s.length; i += 2) {
                    shown = Math.max(shown, pw * Math.min((double) s[i] / pw, (double) s[i + 1] / ph));
                }
                checks++;
                if (w < Math.min(1088, shown) || w % 16 != 0 || w > 1088) {
                    System.out.println("FAIL cap " + pw + "x" + ph + ": " + w + " for " + shown);
                    fails++;
                }
            }
        }
        // anything not understood: the old behaviour (the asked width)
        eq("no stages", MirrorSizing.width(720, 1080, 2340, null), 720);
        eq("empty stages", MirrorSizing.width(720, 1080, 2340, new int[0]), 720);
        eq("unknown phone size", MirrorSizing.width(720, 0, 0, s), 720);
        eq("bad st: letters", MirrorSizing.parseStages("abcx100") == null ? 1 : 0, 1);
        eq("bad st: too many", MirrorSizing.parseStages("100x100,100x100,100x100,100x100,100x100") == null ? 1 : 0, 1);
        eq("bad st: tiny", MirrorSizing.parseStages("4x4") == null ? 1 : 0, 1);
        eq("bad st: huge", MirrorSizing.parseStages("99999x100") == null ? 1 : 0, 1);
        eq("bad st: missing h", MirrorSizing.parseStages("100") == null ? 1 : 0, 1);
        eq("absent st", MirrorSizing.parseStages(null) == null ? 1 : 0, 1);
        // a tiny stage never pushes the picture under the floor
        eq("floor", MirrorSizing.width(720, 1080, 2340, new int[] {100, 100}), MirrorSizing.MIN_W);
        System.out.println(fails == 0 ? "MirrorSizingTest ok (" + checks + " checks)" : fails + " FAILED of " + checks);
        if (fails > 0) {
            System.exit(1);
        }
    }
}
