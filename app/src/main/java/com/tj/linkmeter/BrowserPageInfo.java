package com.tj.linkmeter;

import java.util.List;

/**
 * No Android in here (tested in tools/test/BrowserPageInfoTest.java). The browser-reading half of the titles/URLs round
 * (docs/plan/progress/network-activity-log.md "THE GAP"): given an abstraction of a browser's own accessibility tree
 * ({@link Node}, which {@link ActivityTitleAccess} builds from a real {@code AccessibilityNodeInfo} tree), finds the
 * best-effort current URL and page title. Two real, honestly-stated limits, not smoothed over: (1) what the url bar
 * node's own accessibility text contains — the full address, or an elided/simplified form such as just the domain — is
 * decided by the browser itself and can differ by browser and version; this reads whatever is there, nothing more.
 * (2) {@link #titleFromEventText} relies on a browser announcing its page title through a window-state-changed
 * accessibility event, which is standard practice (how a screen reader is told a new page finished loading) but not a
 * guarantee for every browser. Chrome-primary, per the design note's own recommendation.
 */
final class BrowserPageInfo {
    /** The url bar's own stable identifier across Chrome versions (also used by outside UI-automation tooling, so it is
     * not a guess): the view's resource id, package-qualified, is {@code <package>:id/url_bar}. Matched by suffix so this
     * does not need to know which exact Chrome package (stable/beta/dev) is running. */
    private static final String URL_BAR_ID_SUFFIX = ":id/url_bar";
    /** A real browser window's own tree is a handful of levels deep; this only guards against a pathological one, never
     * a reason to walk the (possibly enormous) web page content below the toolbar looking for a node that is not there. */
    private static final int MAX_DEPTH = 40;
    /** Each node visited, once this is reading a real AccessibilityNodeInfo tree, costs its own Binder round-trip into
     * the browser's process ({@code getChild} is not a local read): a wide tree (a web page's own content can expose
     * thousands of accessibility nodes) is exactly as real a cost as a deep one, and the tablet this may run on is a
     * low-RAM Go device. This caps the total nodes looked at, on top of the depth cap, regardless of the tree's shape. */
    private static final int MAX_NODES = 400;

    private BrowserPageInfo() {}

    /** One node of a browser window's accessibility tree, as much of it as this class needs — never the real Android
     * type directly, so this logic is testable with a fake tree and without a device. */
    interface Node {
        String text();

        String contentDescription();

        /** The view's resource id, package-qualified (e.g. "com.android.chrome:id/url_bar"), "" if it has none. */
        String resourceId();

        int childCount();

        Node child(int i);
    }

    /** The best candidate for the page's current address in this window: the first node (depth-first) whose resource id
     * ends with {@link #URL_BAR_ID_SUFFIX}, preferring its own text over its content description, "" if no such node is
     * found or it carries neither. This is exactly what the browser's address bar exposes to accessibility — see this
     * class's own doc comment for what that may or may not be. */
    static String findUrl(Node root) {
        Node bar = findByResourceIdSuffix(root, URL_BAR_ID_SUFFIX, 0, new int[1]);
        if (bar == null) {
            return "";
        }
        String t = nonEmpty(bar.text());
        return !t.isEmpty() ? t : nonEmpty(bar.contentDescription());
    }

    /** {@code visited[0]} is a running count shared across the whole call (a one-element array stands in for a mutable
     * int by reference): checked BEFORE fetching a child, so a budget already spent never pays for one more fetch. */
    private static Node findByResourceIdSuffix(Node n, String suffix, int depth, int[] visited) {
        if (n == null || depth > MAX_DEPTH || visited[0] >= MAX_NODES) {
            return null;
        }
        visited[0]++;
        if (nonEmpty(n.resourceId()).endsWith(suffix)) {
            return n;
        }
        int count = n.childCount();
        for (int i = 0; i < count; i++) {
            if (visited[0] >= MAX_NODES) {
                break;
            }
            Node found = findByResourceIdSuffix(n.child(i), suffix, depth + 1, visited);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The page title a window-state-changed event announced (the standard way a browser tells a screen reader a new
     * page finished loading: the event's own text is the loaded document's title) — every non-empty piece joined with a
     * single space, "" if the event carried none. */
    static String titleFromEventText(List<String> eventText) {
        if (eventText == null || eventText.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String s : eventText) {
            if (s == null || s.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    /** The domain out of whatever {@link #findUrl} returned, best-effort: works whether or not that text carried a
     * scheme, strips a trailing port, and refuses to guess on placeholder/non-address text such as Chrome's empty-omnibox
     * hint ("Search or type web address") by requiring at least one '.' — a real domain always has one, that hint never
     * does. "" when nothing trustworthy is found, never a wrong guess. */
    static String hostOf(String urlText) {
        String s = nonEmpty(urlText).trim();
        if (s.isEmpty()) {
            return "";
        }
        int schemeEnd = s.indexOf("://");
        String rest = schemeEnd >= 0 ? s.substring(schemeEnd + 3) : s;
        int cut = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == '?' || c == '#' || c == ' ' || c == '\t') {
                cut = i;
                break;
            }
        }
        String host = rest.substring(0, cut);
        int colon = host.lastIndexOf(':');
        if (colon > 0 && isAllDigits(host.substring(colon + 1))) {
            host = host.substring(0, colon);
        }
        return host.indexOf('.') < 0 ? "" : host;
    }

    private static boolean isAllDigits(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static String nonEmpty(String s) {
        return s == null ? "" : s;
    }
}
