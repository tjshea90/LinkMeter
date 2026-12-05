package com.tj.linkmeter;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * The Activity Log's browser-reading accessibility service (ActivityTitleAccess) asks for exactly ONE event type and
 * reads window content, the opposite shape from the floating phone's own service (AccessConfigTest) and on purpose:
 * this one has to look at a browser's address bar to do its job. The same rule that test checks still applies the
 * other way around: a service that asks for events must declare a feedback type or the system delivers none. This
 * additionally guards the design decision in ActivityTitleAccess's own class doc (and
 * docs/plan/progress/network-activity-log.md): it must ask for typeWindowStateChanged only, never
 * typeWindowContentChanged, which fires on every scroll and DOM update and would cost far more on a low-RAM Go tablet
 * for no real gain. Run from the repository's root.
 */
public final class ActivityTitleAccessConfigTest {
    private static int checks;
    private static int failed;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL  " + what);
        }
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "");
    }

    public static void main(String[] args) throws Exception {
        String path = args.length > 0 ? args[0] : "app/src/main/res/xml/activity_title_access.xml";
        String x = read(path);
        boolean events = x.contains("android:accessibilityEventTypes");
        boolean feedback = x.contains("android:accessibilityFeedbackType");
        boolean content = x.contains("android:canRetrieveWindowContent=\"true\"");
        check(x.contains("<accessibility-service"), "the file is an accessibility service configuration");
        check(content, "it reads window content (needed to find the url bar node at all)");
        check(events, "it asks for events (it has to be told when a page changes)");
        check(feedback, "it declares a feedback type, or the system would deliver it no event at all");
        check(x.contains("typeWindowStateChanged"), "it asks for typeWindowStateChanged (how a browser announces a finished page load)");
        check(!x.contains("typeWindowContentChanged"), "it must NOT ask for typeWindowContentChanged: that fires on every scroll/DOM update");
        check(x.contains("android:packageNames="), "it is restricted to a package list: Android then delivers it no other app's events at all");
        check(x.contains("com.android.chrome"), "Chrome, the design's own primary target, is in that list");
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed != 0) {
            System.exit(1);
        }
    }
}
