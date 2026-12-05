package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Tests BrowserPageInfo (docs/plan/progress/network-activity-log.md "THE GAP"): finding the url bar node by resource id
 * suffix at any depth, text-over-contentDescription preference, a tree with no url bar at all, titleFromEventText's
 * joining and null/empty handling, and hostOf's scheme/no-scheme/port/placeholder/bad-input cases. Not part of the app.
 */
public final class BrowserPageInfoTest {
    private static int checks;
    private static int fails;

    private BrowserPageInfoTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) {
        // --- findUrl ---
        yes("".equals(BrowserPageInfo.findUrl(null)), "a null root: no url, not a crash");
        yes("".equals(BrowserPageInfo.findUrl(leaf("", "", ""))), "a tree with no url bar at all: \"\"");

        Fake bar = leaf("com.android.chrome:id/url_bar", "https://example.com/path", "");
        yes("https://example.com/path".equals(BrowserPageInfo.findUrl(bar)), "the url bar's own text, when it is the root");

        Fake nested = node("android.widget.FrameLayout", "", "", node("android.widget.LinearLayout", "", "",
                leaf("com.android.chrome:id/toolbar", "", ""), bar, leaf("com.android.chrome:id/menu_button", "", "")));
        yes("https://example.com/path".equals(BrowserPageInfo.findUrl(nested)), "found at any depth, siblings do not confuse it");

        Fake descOnly = leaf("com.android.chrome:id/url_bar", "", "example.com, secure");
        yes("example.com, secure".equals(BrowserPageInfo.findUrl(descOnly)), "falls back to contentDescription when text is empty");

        Fake textWins = leaf("com.android.chrome:id/url_bar", "https://example.com", "ignored description");
        yes("https://example.com".equals(BrowserPageInfo.findUrl(textWins)), "text is preferred over contentDescription when both are present");

        Fake otherBrowserPkg = leaf("org.mozilla.firefox:id/url_bar", "https://example.org", "");
        yes("https://example.org".equals(BrowserPageInfo.findUrl(otherBrowserPkg)), "matched by suffix: not tied to one browser's package name");

        Fake deep = leaf("com.android.chrome:id/url_bar", "https://deep.example.com", "");
        for (int i = 0; i < 50; i++) { // deeper than MAX_DEPTH: must not find it, and must not crash doing the looking
            deep = node("android.view.View", "", "", deep);
        }
        yes("".equals(BrowserPageInfo.findUrl(deep)), "a url bar past the depth guard is not found, but nothing throws");

        // a WIDE tree (a real web page's own accessibility tree, not a deep one) costs just as much per node fetched;
        // 1000 non-matching siblings and no match anywhere must stop well short of visiting all of them, and not crash.
        Fake[] manySiblings = new Fake[1000];
        for (int i = 0; i < manySiblings.length; i++) {
            manySiblings[i] = leaf("android.widget.TextView:id/not_it_" + i, "filler text", "");
        }
        Fake wideNoMatch = node("android.widget.LinearLayout", "", "", manySiblings);
        yes("".equals(BrowserPageInfo.findUrl(wideNoMatch)), "a wide tree with no match anywhere: \"\", not a crash, and it must not have fetched all 1000");
        // a match placed well within the node budget (400) is still found even in a wide tree
        Fake[] fewSiblings = new Fake[50];
        for (int i = 0; i < fewSiblings.length; i++) {
            fewSiblings[i] = i == 10 ? leaf("com.android.chrome:id/url_bar", "https://found.example.com", "") : leaf("x:id/not_it", "", "");
        }
        Fake wideWithMatch = node("android.widget.LinearLayout", "", "", fewSiblings);
        yes("https://found.example.com".equals(BrowserPageInfo.findUrl(wideWithMatch)), "a match among many siblings, well within the node budget, is still found");

        // --- titleFromEventText ---
        yes("".equals(BrowserPageInfo.titleFromEventText(null)), "null event text: \"\"");
        yes("".equals(BrowserPageInfo.titleFromEventText(new ArrayList<>())), "empty event text: \"\"");
        yes("Example Domain".equals(BrowserPageInfo.titleFromEventText(Arrays.asList("Example Domain"))), "a single piece, unchanged");
        yes("Example Domain".equals(BrowserPageInfo.titleFromEventText(Arrays.asList("", "Example Domain", ""))),
                "empty/null pieces around the real one are skipped, not turned into stray spaces");
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        withNull.add("Example Domain");
        yes("Example Domain".equals(BrowserPageInfo.titleFromEventText(withNull)), "a null piece in the list is skipped, not an NPE");
        yes("Example Domain Loaded".equals(BrowserPageInfo.titleFromEventText(Arrays.asList("Example Domain", "Loaded"))),
                "more than one piece is joined with a single space");

        // --- hostOf ---
        yes("".equals(BrowserPageInfo.hostOf(null)), "null url text: \"\"");
        yes("".equals(BrowserPageInfo.hostOf("")), "empty url text: \"\"");
        yes("example.com".equals(BrowserPageInfo.hostOf("https://example.com/path?q=1#frag")), "scheme + path + query + fragment: just the host");
        yes("example.com".equals(BrowserPageInfo.hostOf("example.com/path")), "no scheme at all (Chrome elides it) still finds the host");
        yes("example.com".equals(BrowserPageInfo.hostOf("example.com")), "a bare domain, nothing else");
        yes("example.com".equals(BrowserPageInfo.hostOf("HTTPS://example.com")), "scheme matching is literal on \"://” regardless of case of what came before it, and still finds the host");
        yes("example.com".equals(BrowserPageInfo.hostOf("example.com:8443/path")), "a trailing :port is stripped");
        yes("a.b.example.co.uk".equals(BrowserPageInfo.hostOf("https://a.b.example.co.uk")), "a multi-label subdomain is kept whole");
        yes("".equals(BrowserPageInfo.hostOf("Search or type web address")), "Chrome's empty-omnibox placeholder has no dot: refused, not misread as a host");
        yes("".equals(BrowserPageInfo.hostOf("localhost")), "a single-label host with no dot is refused (this feature only trusts a real domain)");
        yes("".equals(BrowserPageInfo.hostOf("   ")), "whitespace-only text: \"\"");
        yes("example.com".equals(BrowserPageInfo.hostOf("  https://example.com/path  ")), "surrounding whitespace is trimmed first");

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static Fake leaf(String resourceId, String text, String contentDescription) {
        return new Fake(resourceId, text, contentDescription);
    }

    private static Fake node(String resourceId, String text, String contentDescription, Fake... children) {
        Fake n = new Fake(resourceId, text, contentDescription);
        n.children.addAll(Arrays.asList(children));
        return n;
    }

    private static final class Fake implements BrowserPageInfo.Node {
        final String resourceId;
        final String text;
        final String contentDescription;
        final List<Fake> children = new ArrayList<>();

        Fake(String resourceId, String text, String contentDescription) {
            this.resourceId = resourceId;
            this.text = text;
            this.contentDescription = contentDescription;
        }

        @Override
        public String text() {
            return text;
        }

        @Override
        public String contentDescription() {
            return contentDescription;
        }

        @Override
        public String resourceId() {
            return resourceId;
        }

        @Override
        public int childCount() {
            return children.size();
        }

        @Override
        public BrowserPageInfo.Node child(int i) {
            return children.get(i);
        }
    }
}
