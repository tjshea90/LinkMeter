package com.tj.linkmeter;

public class MirrorRatePlanTest {
    static int fails, checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL: " + what);
        }
    }

    // The probe's line (Galaxy A15, Android 17), with the 60 Hz mode written out the way Android prints the 90 Hz one.
    static final String A15 = "DisplayDeviceInfo{\"Built-in Screen\": uniqueId=\"local:4627039422300187648\", 1080 x 2340, modeId 1, "
            + "renderFrameRate 90.0, hasArrSupport false, frameRateCategoryRate FrameRateCategoryRate {normal=60.0, high=90.0}, "
            + "supportedRefreshRates [90.0, 60.0], defaultModeId 1, userPreferredModeId -1, supportedModes [{id=1, parentModeId=-1, "
            + "sfModeId=0, flags=, width=1080, height=2340, fps=90.0, vsync=90.0, alternativeRefreshRates=[60.0], supportedHdrTypes=[]}, "
            + "{id=2, parentModeId=-1, sfModeId=1, flags=, width=1080, height=2340, fps=60.0, vsync=60.0, alternativeRefreshRates=[90.0], "
            + "supportedHdrTypes=[]}], colorMode 0";

    public static void main(String[] a) {
        MirrorRatePlan.Panel p = MirrorRatePlan.parse(A15);
        check(p.known(), "the probe's line is read");
        check(p.renderFps == 90f, "90 Hz now");
        check(p.width == 1080 && p.height == 2340, "size 1080 x 2340");
        check(p.userPreferredModeId == -1, "no mode chosen");
        check(p.has60, "a 60 Hz mode at that size");
        check(MirrorRatePlan.aboveTarget(p), "90 Hz is above the tablet's 60");
        check(MirrorRatePlan.modeWrite(p).equals("cmd display set-user-preferred-display-mode 1080 2340 60.0 2>&1"), "mode command");
        check(!MirrorRatePlan.modeIsOurs(p), "no chosen mode is not ours");

        MirrorRatePlan.Panel after = MirrorRatePlan.parse(A15.replace("renderFrameRate 90.0", "renderFrameRate 60.0")
                .replace("userPreferredModeId -1", "userPreferredModeId 2"));
        check(!MirrorRatePlan.aboveTarget(after), "60 Hz: nothing more to do");
        check(after.preferredFps == 60f && MirrorRatePlan.modeIsOurs(after), "our 60 Hz mode is recognised");
        MirrorRatePlan.Panel mine = MirrorRatePlan.parse(A15.replace("userPreferredModeId -1", "userPreferredModeId 1"));
        check(!MirrorRatePlan.modeIsOurs(mine), "a 90 Hz mode the user chose is not ours");

        check(!MirrorRatePlan.parse("").known() && !MirrorRatePlan.parse(null).known(), "nothing read: unknown");
        check(!MirrorRatePlan.aboveTarget(MirrorRatePlan.parse("Error: permission")), "an error is not above 60");
        MirrorRatePlan.Panel tab = MirrorRatePlan.parse(A15.replace("renderFrameRate 90.0", "renderFrameRate 60.0"));
        check(!MirrorRatePlan.aboveTarget(tab), "a 60 Hz phone is left alone");

        check("null".equals(MirrorRatePlan.original("null\n")), "never set is written down as null");
        check("120.0".equals(MirrorRatePlan.original(" 120.0 ")), "a number is written down");
        check(MirrorRatePlan.original("Exception: no shell") == null && MirrorRatePlan.original(null) == null, "garbled: nothing changed");
        check(MirrorRatePlan.peakIsOurs("60.0\n") && !MirrorRatePlan.peakIsOurs("90.0") && !MirrorRatePlan.peakIsOurs("null"), "peak ours or not");
        check(MirrorRatePlan.peakRestore("null").contains("settings delete system peak_refresh_rate"), "never set: deleted again");
        check(MirrorRatePlan.peakRestore("120.0").contains("settings put system peak_refresh_rate 120.0"), "a value: put back");
        check(MirrorRatePlan.peakWrite().contains("peak_refresh_rate 60.0"), "peak write");

        check(MirrorRatePlan.modeRestore(-1, 1080, 2340, -1).contains("clear-user-preferred-display-mode"), "none chosen: cleared");
        check(MirrorRatePlan.modeRestore(1, 1080, 2340, 90f).contains("set-user-preferred-display-mode 1080 2340 90.0"), "a mode: chosen again");
        check(MirrorRatePlan.modeRestore(-2, 1080, 2340, 90f) == null && MirrorRatePlan.modeRestore(1, 1080, 2340, -1) == null, "unknown: no command");

        check(p.fps60 == 60f, "the 60 Hz mode's own rate");
        check(MirrorRatePlan.helpsAt(0) && MirrorRatePlan.helpsAt(60) && MirrorRatePlan.helpsAt(20), "helps with no cap, 60 and 20 fps");
        check(!MirrorRatePlan.helpsAt(45) && !MirrorRatePlan.helpsAt(30) && !MirrorRatePlan.helpsAt(15) && !MirrorRatePlan.helpsAt(10), "not at 45, 30, 15, 10 fps");
        check("1 null".equals(MirrorRatePlan.own("1\nnull\n")), "Samsung's own choices as one line");
        check(MirrorRatePlan.own("Exception: x") == null && MirrorRatePlan.own(" ") == null && MirrorRatePlan.own(null) == null, "unreadable own choices");
        System.out.println("MirrorRatePlan: " + checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
