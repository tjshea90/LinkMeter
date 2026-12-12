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
        // round 40 (Mica A3.2): 0 is what the other mode writes: after a cut-off mode change it is still ours and goes back
        check(("settings put global animator_duration_scale 1.0").equals(MotionPlan.restoreCommand("animator_duration_scale", "1.0", "0", "0.1")),
                "fast noted, 0 found (an all-off write that was cut off): back to 1.0");
        check(("settings put global animator_duration_scale 1.0").equals(MotionPlan.restoreCommand("animator_duration_scale", "1.0", "0.1", "0")),
                "all-off noted, 0.1 found (a fast write that was cut off): back to 1.0");
        check(MotionPlan.restoreCommand("animator_duration_scale", "1.0", "0.5", "0.1") == null, "fast: the user set 0.5 meanwhile: left");
        check(MotionPlan.restoreCommand("window_animation_scale", "1.0", "0.1", "0") == null, "0.1 is never ours for the window scale: left");
        check(MotionPlan.restoreCommand("animator_duration_scale", "0.1", "0.1", "0") == null,
                "the phone had 0.1 itself and has it now: nothing to write");
        // round 40: the one-call read, write and read-back
        String rc = MotionPlan.readCommand();
        for (String k : MotionPlan.KEYS) {
            check(rc.contains("echo \"" + k + "=$(settings get global " + k + ")\""), "read command reads " + k);
        }
        String wr = MotionPlan.writeAndReadCommand(true);
        check(wr.startsWith("settings put global window_animation_scale 0 2>&1; settings put global transition_animation_scale 0 2>&1; "
                + "settings put global animator_duration_scale 0.1 2>&1; echo"), "fast write then read: " + wr);
        check(MotionPlan.writeAndReadCommand(false).contains("animator_duration_scale 0 2>&1"), "all off writes 0");
        java.util.Map<String, String> now = new java.util.HashMap<>();
        now.put("window_animation_scale", "0");
        now.put("transition_animation_scale", "0.0");
        now.put("animator_duration_scale", "0.1");
        check(MotionPlan.allOurs(now, true), "fast already in place: nothing to write");
        check(!MotionPlan.allOurs(now, false), "all off wanted, 0.1 found: write");
        now.put("transition_animation_scale", "null");
        check(!MotionPlan.allOurs(now, true), "a scale not set: write");
        check(!MotionPlan.allOurs(null, true), "nothing read: write");
        check(MotionPlan.isRestored("null", "null") && MotionPlan.isRestored("", "null") && !MotionPlan.isRestored("0", "null"), "not set before: gone again");
        check(MotionPlan.isRestored("1.0\n", "1") && !MotionPlan.isRestored("0", "1.0"), "a number back");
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
