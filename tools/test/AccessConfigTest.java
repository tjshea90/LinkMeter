package com.tj.linkmeter;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * The floating phone's accessibility service asks for no events and declares no feedback type (LM3, docs/FLOATING_PHONE.md). Two facts, both read
 * from Android 10's own system server, decide what its configuration may say:
 * <ul>
 * <li>an enabled service is listed to other apps ({@code AccessibilityManager.getEnabledAccessibilityServiceList}) only when its feedback type is
 * not 0; Compose apps do their screen-reader work only while that list is not empty, so a service that is not listed costs them nothing;</li>
 * <li>a service receives events only when it asks for some AND declares a feedback type ({@code canReceiveEventsLocked}), so a service that asks
 * for no events loses nothing by declaring no feedback type, and a service that asks for events and declares none would never hear one.</li>
 * </ul>
 * Run from the repository's root; an optional argument names another file (the negative controls try broken copies of the configuration).
 */
public final class AccessConfigTest {
    private static int checks;
    private static int failed;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL  " + what);
        }
    }

    /** the file without its comments (they name the attributes they talk about) */
    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "");
    }

    public static void main(String[] args) throws Exception {
        String path = args.length > 0 ? args[0] : "app/src/main/res/xml/floating_phone_access.xml";
        String x = read(path);
        boolean events = x.contains("android:accessibilityEventTypes");
        boolean feedback = x.contains("android:accessibilityFeedbackType");
        boolean content = x.contains("android:canRetrieveWindowContent=\"true\"");
        check(x.contains("<accessibility-service"), "the file is an accessibility service configuration");
        check(!events, "it asks for no events (it only draws a window)");
        check(!content, "it does not ask to read the window's content");
        check(!feedback, "it declares no feedback type, so Compose apps do not see a service that is on");
        check(!events || feedback, "a service that asks for events must declare a feedback type, or the system delivers none");
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed != 0) {
            System.exit(1);
        }
    }
}
