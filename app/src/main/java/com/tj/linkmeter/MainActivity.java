package com.tj.linkmeter;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import javax.crypto.SecretKey;

/**
 * One activity, built in code (no layout files). Both roles use a row of tabs at the
 * bottom. Only the tab on screen does any work, and only while the app is in front.
 */
public class MainActivity extends Activity {
    private static final int REQ_PERMS = 1;
    private static final int REQ_STORAGE = 3;
    private static final int REQ_PICK = 4;
    private static final int REQ_LOC = 5;
    /*
     * The phone's own screen asks for these with buttons of its own. None of them starts the service (REQ_PERMS does, as the
     * answer to Start), and the answer repaints the screen.
     */
    private static final int REQ_PHONE = 6;
    private static final int REQ_TEXTS = 7;
    private static final int REQ_NOTIFICATIONS = 8;
    /** Also asked by the tablet's Settings tab. */
    static final int REQ_BLUETOOTH = 9;
    private static final int REQ_UNLOCK = 10;
    private static final int REQ_CALLS = 11;
    /** Android's Wi-Fi settings, opened by {@link HotspotJoin} so that it can close them again. Nothing is done with their answer. */
    static final int REQ_JOIN = 13;

    /** Shared with the tabs. */
    final Handler ui = new Handler(Looper.getMainLooper());

    private boolean resumed;
    private FrameLayout content;
    private Tab[] tabs;
    private BarButton[] bar;
    /** Tablet only: the listener for the phone's calls and the strip at the top that shows a ringing or current call (docs/PHONE_CALLS.md). */
    private CallWatch callWatch;
    private CallBanner callBanner;
    private CallWatch.Listener watchListener;
    private boolean watchHeld;
    private Tab cur;
    private int index;
    private View tabBar;
    private boolean immersive;
    /** If set, Back runs this instead of leaving the app (used to leave full screen). */
    Runnable backHandler;

    // ---------------------------------------------------------------- lifecycle

    /** Is the app in front right now (resumed, not paused)? Android 10 lets an app open a screen only then. */
    boolean inFront() {
        return resumed;
    }

    /** The press look of every button of this screen (PressFeedback). */
    private final PressFeedback press = new PressFeedback();

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        press.onTouch(getWindow().getDecorView(), ev); // before the event is dispatched: the tint is on the very frame the finger lands
        return super.dispatchTouchEvent(ev);
    }

    /** How often the app has been paused since it started: another screen came in front (Android's Wi-Fi switch is one, see TabletWifi). */
    private int pauses;

    int pauseCount() {
        return pauses;
    }

    /**
     * Round 72: the tablet's half of "Hotspot on", shown by Home (docs/WIFI_FOLLOWS_HOTSPOT.md). Set by Home; null on the phone. Asked here
     * because LinkMeter is out of sight, but still at work, while Android's Wi-Fi settings that it opened are in front.
     */
    HotspotJoin join;
    /** The last pause was left without its usual end of work (Home stopped, Bluetooth closed), because of {@link #join}. */
    private boolean heldOverPause;
    /** Android needs a moment to bring LinkMeter back once the Wi-Fi settings were closed. */
    private static final long BACK_MS = 2_500L;

    /** The looking for the hotspot is over: if LinkMeter does not come back in front now, the pause gets its usual end. */
    void joinOver() {
        if (heldOverPause) {
            ui.postDelayed(() -> {
                if (heldOverPause && !resumed && (join == null || !join.covers())) {
                    outOfSight();
                }
            }, BACK_MS);
        }
    }

    /** What a pause ends: the tab on show, and the Bluetooth connection. */
    private void outOfSight() {
        boolean late = heldOverPause;
        heldOverPause = false;
        if (cur != null) {
            cur.onHide();
        }
        if (Cfg.TABLET.equals(Cfg.mode(this))) {
            // no Bluetooth connection is kept while the app is out of sight (a run that goes on in the background opens a new one)
            if (late) {
                new Thread(BtLink::closeWhenFree, "linkmeter-bt-close").start(); // long after the pause: a job of another app may be on it by now
            } else {
                BtLink.closeSoon();
            }
        }
    }

    /** Set by the Fast Wi-Fi tile when Android's VPN question still has to be asked (it needs a screen). */
    static final String EXTRA_FAST = "fast";
    /**
     * Until when (elapsedRealtime) that extra counts: set by the tile right before it opens this screen. The screen is exported, as every app's
     * first screen is, so any app can send the extra; only the tile's own press may switch Fast Wi-Fi on. A minute, for a lock screen in between.
     */
    static long fastAllowedUntil;
    static final long FAST_ALLOWED_MS = 60_000;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FloatingPhone.lookAtAccess(this); // Accessibility is off by default: a service that is not on leaves nothing to switch off (A11yOffRules)
        render();
        AppStream.restore(this, b); // round 74: Android had ended the app behind another one, with a Run app window open: it comes back
        fastFromTile(getIntent());
        SpeedUp.later(this, SpeedUp.WAIT_MS); // round 67: the first install (no update message then); does nothing once this install is compiled
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        fastFromTile(i);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        AppStream.save(this, out);
    }

    private void fastFromTile(Intent i) {
        if (i != null && i.getBooleanExtra(EXTRA_FAST, false) && Cfg.TABLET.equals(Cfg.mode(this))) {
            i.removeExtra(EXTRA_FAST); // once: not again when the screen is turned
            boolean pressed = android.os.SystemClock.elapsedRealtime() < fastAllowedUntil;
            fastAllowedUntil = 0;
            if (pressed) {
                ui.post(this::startFastWifi);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        heldOverPause = false;
        if (join != null) {
            join.resumed(); // back from Android's Wi-Fi settings, if they were open
        }
        afterShow();
        ActivityLogView.resumeOpen(); // an Activity Log left open asks again at once
        updateWatches();
        holdWatch(); // hears the phone ring while the app is in front (only for a tablet that uses calls)
        if (callWatch != null) {
            callWatch.refresh(); // back from another app (a call, the lock screen): what was heard before may be old, look now
            if (callBanner != null) {
                callBanner.resume(); // the strip was left as it was; it follows the watch again at once (and its call time counts again)
            }
        }
        FloatingPhone.sync(this); // the floating phone follows its setting and Android's permission (tablet only)
        FloatingPhone.setAppInFront(true); // and keeps out of the way of these screens, which show the call themselves
        FastVpn.resumeIfWanted(this); // Fast Wi-Fi was on, and nothing runs (the app was stopped): it comes back (tablet only)
    }

    @Override
    protected void onPause() {
        resumed = false;
        pauses++;
        press.unlightNow();
        FloatingPhone.setAppInFront(false);
        releaseWatch();
        if (callBanner != null) {
            callBanner.pause(); // battery audit 2026-12-21 (LM-T3): no 1 s repaint of a strip nobody sees; onResume's refresh() starts it again
        }
        ActivityLogCard.screenLeft();
        ActivityLogView.pauseOpen(); // battery audit 2026-12-21 (LM-T1): an open Activity Log stops asking while the app is out of sight
        if (join != null && join.covers()) {
            heldOverPause = true; // Android's Wi-Fi settings, opened by "Hotspot on": Home and the call to the phone go on behind them (joinOver)
        } else {
            outOfSight();
        }
        updateWatches();
        super.onPause();
    }

    private void afterShow() {
        applyKeepOn();
        if (cur != null) {
            cur.onShow();
        }
    }

    /**
     * Full screen: hides the tab bar and the system bars so a tab can use the whole display.
     * The "layout" flags are left out on purpose: with them the window no longer shrinks when the
     * on-screen keyboard opens, and the keyboard would cover the bottom of the screen.
     */
    void setFullscreen(boolean on) {
        immersive = on;
        setTabBarVisible(!on);
        applyImmersive();
    }

    private void applyImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(immersive
                ? (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN)
                : View.SYSTEM_UI_FLAG_VISIBLE);
    }

    /** Shows or hides the row of tabs (hidden in full screen whatever is asked, and while typing). */
    void setTabBarVisible(boolean visible) {
        if (tabBar != null) {
            tabBar.setVisibility(visible && !immersive ? View.VISIBLE : View.GONE);
        }
    }

    /** Android shows the system bars again after the keyboard or a dialog; hide them again in full screen. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && immersive) {
            applyImmersive();
        }
        Tab t = cur;
        if (t != null) {
            t.onFocus(hasFocus); // round 50: the Screen tab sends a new tablet copy to the phone's clipboard then
        }
    }

    @Override
    public void onBackPressed() {
        Runnable h = backHandler;
        if (h != null) {
            h.run();
        } else {
            super.onBackPressed();
        }
    }

    /** The Screen tab asks for the tablet to stay awake while it is shown, on top of the Settings choice. */
    private boolean screenHold;
    /** A test run of the Signal tab asks for the same until it ends, whichever tab is shown: one of the two letting go must not end the other. */
    private boolean leverHold;
    /** For the Screen tab only: a second, independent way of keeping the screen bright. Renewed while it is wanted. */
    private PowerManager.WakeLock awakeLock;
    private static final long WAKE_LOCK_MS = 10 * 60 * 1000L;
    private final Runnable renewLock = new Runnable() {
        @Override
        public void run() {
            if (heldAwake() && resumed) {
                holdLock(true);
            }
        }
    };

    private boolean heldAwake() {
        return screenHold || leverHold;
    }

    /** For the Screen tab. */
    void setHoldAwake(boolean on) {
        screenHold = on;
        applyKeepOn();
    }

    /** For a test run ({@link LeverLink}). */
    void setLeverAwake(boolean on) {
        leverHold = on;
        applyKeepOn();
    }

    void applyKeepOn() {
        boolean tablet = Cfg.TABLET.equals(Cfg.mode(this));
        boolean keep = tablet && (Cfg.keepOn(this) || heldAwake());
        if (keep) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        getWindow().getDecorView().setKeepScreenOn(keep); // the same wish through the view, in case the flag gets lost
        holdLock(tablet && heldAwake());
    }

    /**
     * A bright-screen wake lock for as long as the Screen tab is open. It is only a backup for the window flag
     * above. It runs out by itself after ten minutes unless renewed, so it can never be left on by mistake.
     */
    @SuppressWarnings("deprecation")
    private void holdLock(boolean on) {
        try {
            ui.removeCallbacks(renewLock);
            if (on) {
                if (awakeLock == null) {
                    PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                    awakeLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "linkmeter:remote-screen");
                    awakeLock.setReferenceCounted(false);
                }
                awakeLock.acquire(WAKE_LOCK_MS);
                ui.postDelayed(renewLock, WAKE_LOCK_MS / 2);
            } else if (awakeLock != null && awakeLock.isHeld()) {
                awakeLock.release();
            }
        } catch (RuntimeException ignored) {
            // no wake lock on this tablet: the window flag still does the job
        }
    }

    @Override
    protected void onDestroy() {
        AppStream.activityGone(this); // round 57 review R3: a Run app window left open ends with the activity
        ActivityLogView.closeOpen(); // an Activity Log viewer left open ends with the activity (its polling with it)
        if (heldOverPause) {
            outOfSight(); // destroyed behind Android's Wi-Fi settings: nothing of Home (nor the looking for the hotspot) may go on
        }
        holdLock(false);
        releaseWatch();
        dropWatchListener(); // the watch lives on in the process (the floating phone uses it): it must not keep this screen
        AppStream.hooksGone(this); // round 57 (audit N1): the Run app hooks (the Screen tab's methods) must not keep this screen either
        super.onDestroy();
    }

    /** For the Information box: what this tablet is doing about its own screen timeout, and what Android has set. */
    String awakeReport() {
        StringBuilder sb = new StringBuilder("Tablet screen: ");
        sb.append(screenHold ? "held on by the Screen tab" : "not held on by the Screen tab");
        if (leverHold) {
            sb.append(", held on by a test run");
        }
        sb.append(" (window flag ")
                .append((getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0 ? "set" : "not set")
                .append(", wake lock ").append(awakeLock != null && awakeLock.isHeld() ? "held" : "not held").append(')');
        try {
            int timeout = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, -1);
            int level = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1);
            int auto = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
            sb.append("; Android's own screen timeout ").append(timeout < 0 ? "unknown" : (timeout / 1000) + " s");
            sb.append(", brightness ").append(level < 0 ? "unknown" : level + " of 255").append(auto == 1 ? " (automatic)" : "");
        } catch (RuntimeException ignored) {
            // the settings could not be read
        }
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            sb.append(", battery saver ").append(pm.isPowerSaveMode() ? "ON" : "off");
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- screens

    /** Every tab that is not on show keeps its small watch while the app is in front ({@link Tab#watchWhileHidden}); no other time. */
    private void updateWatches() {
        if (tabs == null) {
            return;
        }
        for (Tab t : tabs) {
            t.watchWhileHidden(resumed && t != cur);
        }
    }

    /** This screen wants to hear the phone's calls (it is in front). Once per resume. */
    private void holdWatch() {
        if (callWatch != null && !watchHeld) {
            watchHeld = true;
            callWatch.start();
        }
    }

    private void releaseWatch() {
        if (callWatch != null && watchHeld) {
            watchHeld = false;
            callWatch.stop();
        }
    }

    private void dropWatchListener() {
        if (callWatch != null && watchListener != null) {
            callWatch.removeListener(watchListener);
        }
        watchListener = null;
    }

    /** The listener for the phone's calls (tablet only; null on the phone). */
    CallWatch callWatch() {
        return callWatch;
    }

    /** The tab of this class, or null: one tab asks another for what only it knows (the Calls tab asks Texts for contact names). */
    @SuppressWarnings("unchecked")
    <T extends Tab> T tabOf(Class<T> type) {
        if (tabs != null) {
            for (Tab t : tabs) {
                if (type.isInstance(t)) {
                    return (T) t;
                }
            }
        }
        return null;
    }

    /** The number of new things on a tab's button in the bottom bar (the Texts tab's new texts); 0 for none. */
    void setBadge(String title, int n) {
        if (tabs == null || bar == null) {
            return;
        }
        for (int i = 0; i < tabs.length && i < bar.length; i++) {
            if (tabs[i].title().equals(title)) {
                bar[i].setBadge(n);
            }
        }
    }

    /** The number on a tab's button (for the pictures made by tools/uipreview). */
    int badge(String title) {
        if (tabs == null || bar == null) {
            return 0;
        }
        for (int i = 0; i < tabs.length && i < bar.length; i++) {
            if (tabs[i].title().equals(title)) {
                return bar[i].badge();
            }
        }
        return 0;
    }

    private void render() {
        if (cur != null) {
            cur.onHide();
        }
        join = null; // Home's (stopped with it); a new Home brings its own
        if (tabs != null) {
            for (Tab t : tabs) {
                t.watchWhileHidden(false); // these tabs are going: so is their watch
            }
        }
        cur = null;
        tabs = null;
        bar = null;
        content = null;
        releaseWatch();
        dropWatchListener();
        callWatch = null;
        callBanner = null;

        String mode = Cfg.mode(this);
        View root;
        if (Cfg.TABLET.equals(mode)) {
            callWatch = CallWatch.shared(this); // one watch in the process: the floating phone listens to the same picture
            callWatch.reset();
            root = buildTabs(new Tab[] {new HomeTab(this), new SpeedTab(this), new SignalTab(this),
                    new ControlTab(this), new ScreenTab(this), new FilesTab(this), new CallsTab(this), new TextsTab(this),
                    new SettingsTab(this)});
        } else if (Cfg.PHONE.equals(mode)) {
            root = buildTabs(new Tab[] {new PhoneTab(this), new FilesTab(this)});
        } else {
            root = buildChooser();
        }
        setContentView(root);
        applySecure();
        if (cur != null && resumed) {
            cur.onShow();
        }
        if (resumed) {
            applyKeepOn();
            holdWatch(); // a screen drawn again while the app is in front goes on listening to the phone
            FloatingPhone.sync(this);
        }
    }

    /**
     * Changes this device's role ("" = ask again). The phone service, with the Bluetooth listener and Boot assist that live in it, belongs
     * to the phone role: it ends with the role, and only what the new role wants is started again (the tablet's file sharing). The
     * safety net, {@link Guard}, is left alone on purpose: it watches only while something LinkMeter changed is still in place, and
     * it ends by itself.
     */
    void chooseRole(String role) {
        String before = Cfg.mode(this);
        Cfg.setMode(this, role);
        if (!before.equals(role)) {
            if (SenderService.active) {
                stopService();
            }
            if (Cfg.TABLET.equals(role) && Cfg.shareFiles(this)) {
                startService();
            }
        }
        index = 0;
        render();
    }

    private View buildChooser() {
        LinearLayout col = Ui.column(this);
        col.addView(Ui.title(this, "LinkMeter"));
        col.addView(Ui.hint(this, "See and control the phone from the tablet while the phone is your hotspot. Install this app on "
                + "both, then pick this device's role. You can change it later."), Ui.lp(this, 4));
        LinearLayout phone = Ui.card(this, "The phone", "Shares its hotspot and does what the tablet asks. You pair the tablet with it "
                + "once.");
        phone.addView(Ui.primary(this, "This is the phone", v -> chooseRole(Cfg.PHONE)), Ui.lp(this, 10));
        col.addView(phone, Ui.lp(this, 16));
        LinearLayout tablet = Ui.card(this, "The tablet", "Shows the phone's signal, speed and screen, and switches the phone's hotspot, "
                + "Wi-Fi and power from where you sit.");
        tablet.addView(Ui.button(this, "This is the tablet", v -> chooseRole(Cfg.TABLET)), Ui.lp(this, 10));
        col.addView(tablet, Ui.lp(this, 10));
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(Ui.BG);
        f.addView(Ui.scroll(this, col), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return f;
    }

    private View buildTabs(Tab[] t) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // The bottom bar: one icon with its name per screen; the one on show is lit.
        LinearLayout barRow = new LinearLayout(this);
        barRow.setOrientation(LinearLayout.HORIZONTAL);
        barRow.setBackgroundColor(Ui.BG);

        tabs = t;
        bar = new BarButton[tabs.length];
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            BarButton b = new BarButton(this, tabs[i].icon(), tabs[i].title(), v -> {
                if (cur == tabs[idx]) {
                    return; // audit 2026-12-13 (2): a tap on the tab already shown rebuilt it (and the Screen tab could put the phone to sleep)
                }
                showTab(idx, true);
            });
            b.setLabelSize(11f);
            b.asTab();
            barRow.addView(b, new LinearLayout.LayoutParams(0, Ui.dp(this, 58), 1f));
            bar[i] = b;
        }
        LinearLayout barBox = new LinearLayout(this);
        barBox.setOrientation(LinearLayout.VERTICAL);
        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        barBox.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1))));
        barBox.addView(barRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tabBar = barBox;
        root.addView(barBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (callWatch != null) { // the strip for a ringing or current call, above everything, and the number of missed calls on the button
            callBanner = new CallBanner(this, callWatch);
            root.addView(callBanner, 0, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            watchListener = w -> {
                setBadge(Tab.CALLS, w.status() == CallWatch.OK ? CallRules.badge(w.latest()) : 0);
                if (callBanner != null) {
                    callBanner.refresh();
                }
                Calls.Call lead = w.lead();
                // a call rings or is on while the app is open: with "Accessibility only while I use the floating phone" this switches the service on
                FloatingPhone.demand(this, w.status() == CallWatch.OK && lead != null && lead.state != null && !lead.state.isEmpty());
            };
            callWatch.addListener(watchListener);
        }

        if (index >= tabs.length) {
            index = 0;
        }
        showTab(index, false);
        return root;
    }

    /** The title of the tab on show, or "". */
    /** The tab that is in front. For the pictures made by tools/uipreview. */
    Tab currentTab() {
        return cur;
    }

    String shownTitle() {
        return cur == null ? "" : cur.title();
    }

    /** Switches to the tab with this title (one of the names in {@link Tab}), for a button on another tab. Does nothing if this role has no such tab. */
    void openTab(String title) {
        if (tabs == null) {
            return;
        }
        for (int i = 0; i < tabs.length; i++) {
            if (tabs[i].title().equals(title)) {
                showTab(i, true);
                return;
            }
        }
    }

    /** Any touch in the app: the current tab may be resting (the Screen tab) and wants to know that somebody is here. */
    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        if (cur != null && resumed) {
            cur.onUserInteraction();
        }
    }

    private void showTab(int i, boolean start) {
        if (cur != null) {
            cur.onHide();
        }
        index = i;
        cur = tabs[i];
        content.removeAllViews();
        content.addView(cur.build());
        for (int j = 0; j < bar.length; j++) {
            bar[j].setActive(j == i);
        }
        applySecure();
        if (start && resumed) {
            cur.onShow();
        }
        updateWatches();
        if (callBanner != null) {
            callBanner.refresh(); // hidden while the Calls tab itself shows the call
        }
    }

    // ---------------------------------------------------------------- phone actions

    void pairTablet() {
        SenderService.pairUntil = SystemClock.elapsedRealtime() + 120000L;
        if (!SenderService.active) {
            toggleSender();
        }
        Toast.makeText(this, "Open LinkMeter on the tablet now.", Toast.LENGTH_LONG).show();
    }

    void toggleSender() {
        if (SenderService.active) {
            stopService();
            ui.postDelayed(this::refreshPhone, 400);
            return;
        }
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.READ_PHONE_STATE);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERMS);
            return;
        }
        startService();
        ui.postDelayed(this::refreshPhone, 400);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_PERMS && Cfg.PHONE.equals(Cfg.mode(this))) {
            // Start either way. Without the phone permission the tablet simply
            // shows "no permission" for the cell meter.
            startService();
            ui.postDelayed(this::refreshPhone, 400);
        } else if (req == REQ_STORAGE && tabs != null) {
            showTab(index, true);
        } else if (req == REQ_PHONE || req == REQ_TEXTS || req == REQ_CALLS || req == REQ_NOTIFICATIONS || req == REQ_BLUETOOTH) {
            if (req == REQ_BLUETOOTH) {
                if (Cfg.PHONE.equals(Cfg.mode(this))) {
                    BtServer.recheck(); // the listener looks again, now that it may be allowed
                }
                sendToAppPage(Manifest.permission.BLUETOOTH_CONNECT, results, "Nearby devices");
            } else if (req == REQ_PHONE) {
                sendToAppPage(Manifest.permission.READ_PHONE_STATE, results, "Phone");
            } else if (req == REQ_NOTIFICATIONS && Build.VERSION.SDK_INT >= 33) {
                sendToAppPage(Manifest.permission.POST_NOTIFICATIONS, results, "Notifications");
            }
            refreshPhone();
        } else if (req == REQ_LOC && locationDone != null) {
            Runnable r = locationDone;
            locationDone = null;
            r.run(); // granted or not: the hotspot says plainly if it cannot start
        }
    }

    private Runnable locationDone;

    /**
     * Asks for the location permission and runs then once the user has answered (at once if it is already given). Android 10 wants it
     * before an app may make a hotspot; LinkMeter does not read the location.
     */
    void requestLocation(Runnable then) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            then.run();
            return;
        }
        locationDone = then;
        requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOC);
    }

    /** Told when the system file picker (started by {@link #pickFiles}) is done. */
    interface PickResult {
        void onResult(int resultCode, Intent data);
    }

    private PickResult pickResult;

    /** Opens the system file picker for one or several files of any kind, and reports what was chosen to the callback. */
    void pickFiles(PickResult callback) {
        pickResult = callback;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, REQ_PICK);
        } catch (RuntimeException e) {
            pickResult = null;
            Toast.makeText(this, "This tablet has no file picker.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_PICK && pickResult != null) {
            PickResult cb = pickResult;
            pickResult = null;
            cb.onResult(result, data);
        } else if (req == REQ_UNLOCK && unlockResult != null) {
            UnlockResult cb = unlockResult;
            unlockResult = null;
            cb.onResult(result == RESULT_OK);
        } else if (req == REQ_VPN) {
            // Android's own answer is the one that counts: a second question that replaced this one reports "cancelled" for the first
            if (result == RESULT_OK || FastVpn.consent(this)) {
                FastVpn.start(this);
            } else {
                Cfg.setFastWanted(this, false);
                FastVpn.record(this, "You answered No to Android's VPN question: Fast Wi-Fi stays off.");
                FastVpn.detail = "Fast Wi-Fi needs Android's OK for LinkMeter's VPN; it stays off until then.";
            }
        } else if (req == REQ_ACTIVITY_VPN) {
            SecretKey key = pendingActivityKey;
            pendingActivityKey = null;
            if (result == RESULT_OK || ActivityVpn.consent(this)) {
                if (key != null) {
                    ActivityVpn.start(this, key);
                }
            } else {
                Cfg.setActivityLogOn(this, false);
                ActivityVpn.detail = "The Activity Log needs Android's OK for LinkMeter's VPN; it stays off until then.";
            }
        }
    }

    private static final int REQ_VPN = 11; // (the same number as REQ_CALLS, but that one answers in onRequestPermissionsResult, this in onActivityResult: no clash; 12 is REQ_ACTIVITY_VPN)
    private static final int REQ_ACTIVITY_VPN = 12;
    /** Held only across the brief gap between asking Android's VPN question and {@link #onActivityResult} answering it; never
     * written to {@code Cfg} or any file (see {@link ActivityVpn}'s own class comment for why the key itself never is). */
    private SecretKey pendingActivityKey;

    /**
     * Switches the Activity Log on for this device (docs/ACTIVITY_LOG.md): Android asks once whether LinkMeter may set up this
     * VPN (a different question from Fast Wi-Fi's own, since they are separate VpnService implementations); after that it starts
     * at once with {@code logKey}, the log key {@link ActivityLogCard} just unwrapped with the user's password. Both devices.
     */
    void startActivityLog(SecretKey logKey) {
        Intent ask;
        try {
            ask = android.net.VpnService.prepare(this);
        } catch (RuntimeException e) {
            ActivityVpn.detail = "Android refused LinkMeter's VPN: " + e.getMessage();
            return;
        }
        if (ask == null) {
            ActivityVpn.start(this, logKey);
            return;
        }
        pendingActivityKey = logKey;
        try {
            startActivityForResult(ask, REQ_ACTIVITY_VPN);
        } catch (RuntimeException e) {
            pendingActivityKey = null;
            Cfg.setActivityLogOn(this, false);
            ActivityVpn.detail = "Android's VPN question could not be shown: " + e.getMessage();
        }
    }

    /**
     * Switches Fast Wi-Fi on (docs/FAST_WIFI.md): Android asks the user once whether LinkMeter may set up a VPN; after that it starts
     * at once. Tablet only.
     */
    void startFastWifi() {
        Intent ask;
        try {
            ask = android.net.VpnService.prepare(this);
        } catch (RuntimeException e) {
            FastVpn.detail = "Android refused LinkMeter's VPN: " + e.getMessage();
            return;
        }
        if (!Cfg.fastWanted(this)) {
            FastVpn.record(this, "Switched on by you.");
        }
        Cfg.setFastWanted(this, true);
        if (ask == null) {
            FastVpn.start(this);
            return;
        }
        try {
            startActivityForResult(ask, REQ_VPN);
        } catch (RuntimeException e) {
            Cfg.setFastWanted(this, false);
            FastVpn.detail = "Android's VPN question could not be shown: " + e.getMessage();
        }
    }

    /** Told when the tablet's screen-lock question (started by {@link #confirmDeviceCredential}) is answered. */
    interface UnlockResult {
        void onResult(boolean passed);
    }

    private UnlockResult unlockResult;

    /**
     * Asks for the tablet's own screen lock (PIN, pattern, password or fingerprint, whichever the tablet offers) and tells the callback
     * whether it was passed. Returns false, and never calls the callback, when the tablet has no screen lock or cannot show the question.
     */
    boolean confirmDeviceCredential(String title, String text, UnlockResult callback) {
        android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        Intent i = km == null ? null : km.createConfirmDeviceCredentialIntent(title, text);
        if (i == null) {
            return false;
        }
        unlockResult = callback;
        try {
            startActivityForResult(i, REQ_UNLOCK);
            return true;
        } catch (RuntimeException e) {
            unlockResult = null;
            return false;
        }
    }

    /**
     * The window of a tab can be kept out of screenshots, screen recordings and the recent apps list ({@link Tab#secure}). The flag is
     * only changed when the tab in front changes, never when the app is paused: the recent apps picture is taken after the pause.
     */
    void applySecure() {
        boolean on = cur != null && cur.secure();
        if (on) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    /** Asks for the phone permission that lets the app read the cell signal. Only the screen is repainted afterwards: the service is not started. */
    void requestPhonePermission() {
        requestPermissions(new String[] {Manifest.permission.READ_PHONE_STATE}, REQ_PHONE);
    }

    /** Asks for the notification permission (Android 13 and later: LinkMeter's notification is what keeps it running). */
    void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
    }

    /** Asks for the texts permissions through Android's own question. */
    void requestTextsPermissions() {
        requestPermissions(SmsAccess.ASK, REQ_TEXTS);
    }

    /** Asks for the calls permissions through Android's own question. */
    void requestCallsPermissions() {
        requestPermissions(CallAccess.ask(), REQ_CALLS);
    }

    /** Asks for the Bluetooth permission ("Nearby devices", Android 12 and later); the answer makes the phone's listener look again. */
    void requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= 31) {
            requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT}, REQ_BLUETOOTH);
        }
    }

    /**
     * After a refusal Android stops asking, and the button would do nothing. So when a permission was refused and Android will not
     * ask again, the app's own page opens, with a word on what to allow there.
     */
    private void sendToAppPage(String permission, int[] results, String name) {
        boolean answered = results.length > 0;
        boolean granted = answered && results[0] == PackageManager.PERMISSION_GRANTED;
        if (answered && !granted && !shouldShowRequestPermissionRationale(permission)) {
            Toast.makeText(this, "Android will not ask again. Open Permissions here and allow " + name + ".", Toast.LENGTH_LONG).show();
            openAppInfo();
        }
    }

    /** Android's own question that switches Bluetooth on; the Bluetooth settings if this phone will not show it. */
    void askBluetoothOn() {
        try {
            startActivity(new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE));
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            } catch (RuntimeException ignored) {
                // nothing to open
            }
        }
    }

    /** Opens the Shizuku app (Android's developer options if it is not installed). */
    void openShizuku() {
        try {
            startActivity(Boot.shizukuIntent(this));
        } catch (RuntimeException e) {
            Toast.makeText(this, "Could not open Shizuku. Open it from the app list.", Toast.LENGTH_LONG).show();
        }
    }

    void startService() {
        try {
            startForegroundService(new Intent(this, SenderService.class));
        } catch (RuntimeException e) {
            Toast.makeText(this, "LinkMeter could not be started: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        // A start that does not stay up is said, with the reason (it used to end without a word)
        ui.postDelayed(() -> {
            if (!SenderService.active && !isFinishing() && Cfg.PHONE.equals(Cfg.mode(this)) && !SenderService.lastFailure.isEmpty()) {
                Toast.makeText(this, "LinkMeter did not start. " + SenderService.lastFailure, Toast.LENGTH_LONG).show();
                refreshPhone();
            }
        }, 4500);
    }

    void stopService() {
        stopService(new Intent(this, SenderService.class));
    }

    void refreshPhone() {
        if (cur instanceof PhoneTab) {
            ((PhoneTab) cur).refresh();
        }
    }

    void openBatterySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (RuntimeException e) {
            openAppInfo();
        }
    }

    /** The phone's own Network mode page: the manual way to undo a network change, no Shizuku needed. */
    void openNetworkSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS));
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            } catch (RuntimeException ignored) {
                // nothing to open
            }
        }
    }

    void openAppInfo() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException ignored) {
            // No settings screen to open; nothing more to try.
        }
    }

    /** Android 11+: the "All files access" page. Android 10 and older: the storage permission prompt. */
    void fixStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException e) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (RuntimeException ignored) {
                    openAppInfo();
                }
            }
        } else {
            requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
        }
    }
}
