package com.tj.linkmeter;

import java.util.Map;

public final class PhoneReadingsTest {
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
        String out = "font_scale=1.1\nime=com.samsung.android.honeyboard/.service.HoneyBoardService\nwindow_animation_scale=0\n"
                + "transition_animation_scale=null\nanimator_duration_scale=0.1\nPhysical density: 450 Override density: 320 \n"
                + "Physical size: 1080x2340 \n";
        Map<String, String> m = PhoneReadings.parse(out);
        check("1.1".equals(m.get("font_scale")), "text size");
        check("com.samsung.android.honeyboard/.service.HoneyBoardService".equals(m.get("ime")), "keyboard id with its slash");
        check("0".equals(m.get("window_animation_scale")) && "null".equals(m.get("transition_animation_scale"))
                && "0.1".equals(m.get("animator_duration_scale")), "the three scales");
        check(m.size() == 5, "only the known keys: " + m);
        String sum = PhoneReadings.summary(out);
        check(sum.equals("font_scale=1.1 Physical density: 450 Override density: 320 Physical size: 1080x2340"), "summary as before: " + sum);
        check(PhoneReadings.parse(null).isEmpty() && PhoneReadings.parse("").isEmpty(), "nothing read");
        check(PhoneReadings.parse("=1\nfoo=bar\nime=\n").size() == 1 && "".equals(PhoneReadings.parse("ime=\n").get("ime")),
                "unknown keys skipped, an empty value kept");
        check(PhoneReadings.parse("font_scale=1.0\r\n").get("font_scale").equals("1.0"), "CR trimmed");
        check(PhoneReadings.READ_ALL.contains("settings get secure default_input_method")
                && PhoneReadings.READ_ALL.contains("settings get system font_scale") && PhoneReadings.READ_ALL.contains("wm density"),
                "the one call reads everything");
        for (String k : MotionPlan.KEYS) {
            check(PhoneReadings.READ_ALL.contains("echo \"" + k + "=$(settings get global " + k + ")\""), "the one call reads " + k);
        }
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
