package com.tj.linkmeter;

public final class MotionPlanTest {
    private static int checks;
    private static int failed;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    public static void main(String[] a) {
        check("1.0".equals(MotionPlan.original("1.0\n")), "a number is kept as it is");
        check("0.5".equals(MotionPlan.original(" 0.5 ")), "trimmed");
        check("null".equals(MotionPlan.original("null")), "not set");
        check("null".equals(MotionPlan.original("")), "nothing read");
        check("null".equals(MotionPlan.original(null)), "null read");
        check("null".equals(MotionPlan.original("1; rm -rf /")), "never anything but a number");
        check(MotionPlan.isOff("0") && MotionPlan.isOff("0.0") && MotionPlan.isOff(" 0.00\n"), "zero in its forms");
        check(!MotionPlan.isOff("1.0") && !MotionPlan.isOff("null") && !MotionPlan.isOff("") && !MotionPlan.isOff(null), "not zero");
        for (String k : MotionPlan.KEYS) {
            check(("settings put global " + k + " 0").equals(MotionPlan.offCommand(k)), "off: " + k);
            check(("settings put global " + k + " 1.0").equals(MotionPlan.restoreCommand(k, "1.0", "0.0")), "back to 1.0: " + k);
            check(("settings put global " + k + " 0.5").equals(MotionPlan.restoreCommand(k, "0.5", "0")), "back to 0.5: " + k);
            check(("settings delete global " + k).equals(MotionPlan.restoreCommand(k, "null", "0")), "was not set: deleted: " + k);
            check(MotionPlan.restoreCommand(k, "1.0", "1.5") == null, "the user changed it meanwhile: left: " + k);
            check(MotionPlan.restoreCommand(k, "1.0", "null") == null, "deleted meanwhile: left: " + k);
            check(("settings put global " + k + " 0").equals(MotionPlan.restoreCommand(k, "0", "0")), "was already 0: stays 0: " + k);
        }
        check("settings put global animator_duration_scale 0.1".equals(MotionPlan.offCommand("animator_duration_scale", true)), "fast: apps at 0.1");
        check("settings put global window_animation_scale 0".equals(MotionPlan.offCommand("window_animation_scale", true)), "fast: windows still 0");
        check("settings put global transition_animation_scale 0".equals(MotionPlan.offCommand("transition_animation_scale", true)), "fast: pages still 0");
        check(MotionPlan.offCommand("adb_enabled", true) == null, "fast: no other key ever");
        check(("settings put global animator_duration_scale 1.0").equals(MotionPlan.restoreCommand("animator_duration_scale", "1.0", "0.1", "0.1")),
                "fast: what was written is put back");
        check(MotionPlan.restoreCommand("animator_duration_scale", "1.0", "0", "0.1") == null, "fast: the user set 0 meanwhile: left");
        check(MotionPlan.restoreCommand("animator_duration_scale", "1.0", "0.10", "0.1") != null, "0.10 reads as 0.1");
        check(("settings delete global animator_duration_scale").equals(MotionPlan.restoreCommand("animator_duration_scale", "null", "0.1", "0.1")),
                "fast, never set before: deleted again");
        check(("settings put global window_animation_scale 0").equals(MotionPlan.restoreCommand("window_animation_scale", "0", "0", "0")),
                "already off before: stays off");
        check(MotionPlan.isOurs("0.1\n", "0.1") && MotionPlan.isOurs("0", "0") && !MotionPlan.isOurs("null", "0") && !MotionPlan.isOurs("1", "0.1"),
                "read-back check");
        check(MotionPlan.restoreCommand("window_animation_scale", "1.0", "0", null) != null, "nothing noted as written: 0 assumed (round-39 step B sessions)");
        check(MotionPlan.offCommand("adb_enabled") == null, "no other key ever");
        check(MotionPlan.restoreCommand("adb_enabled", "1", "0") == null, "no other key ever (restore)");
        check(MotionPlan.restoreCommand("window_animation_scale", "1; reboot", "0").equals("settings delete global window_animation_scale"),
                "a bad original never reaches the shell");
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
