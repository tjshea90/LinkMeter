package com.tj.linkmeter;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * Both devices: the browser-reading half of the titles/URLs round (docs/plan/progress/network-activity-log.md "THE
 * GAP"; {@link BrowserPageInfo} has the pure, tested logic this class only feeds). Restricted, in
 * res/xml/activity_title_access.xml, to a short list of known browser packages, so it receives an event from no other
 * app at all — not a privacy promise this class has to keep itself, one Android enforces before an event ever reaches
 * it.
 *
 * <p>OFF until the user BOTH switches it on in Android's Accessibility settings (nothing here ever does that for
 * them, the same rule {@link FloatingPhoneAccess} and {@link A11yOffRules} already follow) AND turns on {@link
 * Cfg#activityTitlesWanted} inside the Activity Log card itself ({@link ActivityLogCard}) — never silently, and never
 * from one of those alone. Even then, a row is only ever written while the Activity Log is actually running and holds
 * its own resident key ({@link ActivityVpn#runningLog}, the very same gate the network-level capture obeys): the
 * password and the key never cross into this class any more than they cross the sync routes.
 *
 * <p>Best-effort, Chrome-primary (the design note's own recommendation): {@link #onAccessibilityEvent} only looks at
 * {@code TYPE_WINDOW_STATE_CHANGED} (how a browser announces a page finished loading, for a screen reader; it does NOT
 * listen for {@code TYPE_WINDOW_CONTENT_CHANGED}, which fires constantly — on scrolling, on any DOM update — and would
 * cost far more than a once-per-navigation check on the low-RAM Go tablet this may run on, for no real gain: the url
 * bar's own text is what it reads either way). {@code NOT RUN ON A DEVICE}: what the url bar's accessibility text
 * actually contains (the full address, or an elided, domain-only form) is the browser's own choice and version-
 * dependent; this class's own doc, and docs/ACTIVITY_LOG.md, say so plainly rather than promising more than a real
 * device can show.
 */
public final class ActivityTitleAccess extends AccessibilityService {
    private static volatile boolean connected;
    /** Round 58 (audit T8): the connected service, so that switching the titles off in LinkMeter can switch this service off too. */
    private static volatile ActivityTitleAccess live;

    /**
     * Round 58 (audit T8): with the titles switched off in LinkMeter, the service leaves Android's list of active accessibility services
     * ({@code disableSelf}). While it is listed, every Compose app on the tablet does its screen-reader work (round LM3 measured about a
     * third of YT Lite's scrolling time), and it read nothing anyway. Switching it off is never a step towards reading more: switching it ON
     * stays the user's own act in Android's settings.
     */
    static void titlesOff() {
        ActivityTitleAccess s = live;
        if (s != null) {
            try {
                s.disableSelf();
            } catch (RuntimeException ignored) {
                // Android keeps it on: it stays idle, as before
            }
        }
    }

    /** The service is switched on in Android's Accessibility settings and connected (the OS-level half of "is this
     * on"; {@link Cfg#activityTitlesWanted} is the app's own half, and both are needed before anything is read). */
    static boolean connected() {
        return connected;
    }

    /** The last URL a row was written for, so the same page is not written again and again while it stays open; reset
     * once capture stops being wanted, so it starts fresh rather than skipping the first page seen when it resumes. */
    private String lastUrl = "";

    /** Apps' labels by package (main thread only): the service hears only a short list of browsers, so this stays small. */
    private final HashMap<String, String> labels = new HashMap<>();

    /** The row is sealed and written off the main thread (the log's file work, and now and then its trim of a 2 MB file, used to run
     * here, in the middle of the user's navigation); one at a time, in order. Its thread ends after 30 idle seconds (Pools.single). */
    private static final ExecutorService WRITER = Pools.single(r -> {
        Thread t = new Thread(r, "activity-titles");
        t.setDaemon(true);
        return t;
    });

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        live = this;
        if (!Cfg.activityTitlesWanted(this)) {
            titlesOff(); // round 58 (T8): switched on in Android's settings while LinkMeter's own switch is off: it does not stay listed
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        connected = false;
        if (live == this) {
            live = null;
        }
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        ActivityLog log = ActivityVpn.runningLog;
        if (log == null || !Cfg.activityLogOn(this) || !Cfg.activityTitlesWanted(this)) {
            lastUrl = "";
            return;
        }
        CharSequence pkg = event.getPackageName();
        if (pkg == null) {
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return;
        }
        String url = BrowserPageInfo.findUrl(new NodeAdapter(root));
        if (url.isEmpty() || url.equals(lastUrl)) {
            return;
        }
        String host = BrowserPageInfo.hostOf(url);
        if (host.isEmpty()) {
            return; // nothing trustworthy to file this row under; never a reason to guess
        }
        lastUrl = url;
        String title = BrowserPageInfo.titleFromEventText(textOf(event));
        final ActivityEntry row = new ActivityEntry(System.currentTimeMillis(), 0, labelFor(pkg.toString()), host, title, url);
        WRITER.execute(() -> {
            try {
                log.append(row);
                Runnable r = ActivityVpn.onRowAppended;
                if (r != null) {
                    r.run(); // the other device may be looking at this log right now, as for a row of the network itself
                }
            } catch (IOException | RuntimeException e) {
                // a write failure is a missed row, never a reason to do anything else (same rule ActivityVpn's own sink follows)
            }
        });
    }

    @Override
    public void onInterrupt() {
        // nothing is spoken
    }

    private static List<String> textOf(AccessibilityEvent event) {
        List<String> out = new ArrayList<>();
        for (CharSequence c : event.getText()) {
            out.add(c == null ? null : c.toString());
        }
        return out;
    }

    /** The installed app's own label for a package name ("Chrome" rather than "com.android.chrome"), or the package
     * name itself if Android cannot say (uninstalled between the event and this lookup, or similar). */
    private String labelFor(String pkg) {
        String known = labels.get(pkg);
        if (known != null) {
            return known;
        }
        String label;
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            label = pm.getApplicationLabel(info).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg; // not kept: it may be installed a moment later
        }
        if (labels.size() >= 32) {
            labels.clear();
        }
        labels.put(pkg, label);
        return label;
    }

    /** Wraps a real {@code AccessibilityNodeInfo} tree so {@link BrowserPageInfo}'s own logic — tested in
     * tools/test/BrowserPageInfoTest.java without any of this — can walk it unchanged. */
    private static final class NodeAdapter implements BrowserPageInfo.Node {
        private final AccessibilityNodeInfo n;

        NodeAdapter(AccessibilityNodeInfo n) {
            this.n = n;
        }

        @Override
        public String text() {
            CharSequence t = n.getText();
            return t == null ? "" : t.toString();
        }

        @Override
        public String contentDescription() {
            CharSequence t = n.getContentDescription();
            return t == null ? "" : t.toString();
        }

        @Override
        public String resourceId() {
            String id = n.getViewIdResourceName();
            return id == null ? "" : id;
        }

        @Override
        public int childCount() {
            return n.getChildCount();
        }

        @Override
        public BrowserPageInfo.Node child(int i) {
            AccessibilityNodeInfo c = n.getChild(i);
            return c == null ? null : new NodeAdapter(c);
        }
    }
}
