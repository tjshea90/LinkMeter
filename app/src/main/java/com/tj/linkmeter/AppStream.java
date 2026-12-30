package com.tj.linkmeter;

import android.app.AlertDialog;
import android.text.TextUtils;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/**
 * Tablet: one of the phone's apps shown full screen on the tablet. The app RUNS on the phone, on a display of its own that the
 * phone's screen never shows (so the phone can stay locked, dark or in a pocket), and the tablet shows that display's video and
 * sends touches and typing back. So an app the tablet cannot run (TikTok, a betting app) works on the tablet as if it were there.
 *
 * Built on the same parts as the Screen tab: the phone's built-in video engine (ScreenEncoder, "new display" mode), VideoStream to
 * show it, CtlChannel for touches (the phone's touch helper sends them to that display), TypingView for the keyboard. Needs the
 * hotspot link and Shizuku on the phone, like the Screen tab. NOT TRIED ON A DEVICE when written.
 *
 * EXCEPTION, {@link RealScreenRules} (Novig by default): an app on that list is NOT given a display of its own. Novig refused the phone's
 * location (spoofing / remote control) when it ran on one, and accepted it when the phone's screen was shared the ordinary way. So for
 * such an app ({@link #real}) the phone opens it on its OWN screen (it stays lit and unlocked), the tablet shows the phone's screen with the
 * same old recorder the Screen tab can use (no display is made for it either), and touches go to the phone's own display: the very path
 * of the Screen tab, full screen, with this side panel.
 */
final class AppStream {
    private final MainActivity act;
    private final ScreenPrefs prefs;
    /** The app shown now. Round 39: no longer fixed, the in-stream picker switches it on the same display (a reconnect asks for this one). */
    private String pkg;
    private String label;
    /** Round 39 (M7): touches and keys held while the touch line comes back. */
    private final HeldLines held = new HeldLines();
    /** Round 39: the apps shown lately, newest first (Recents, the top of the in-stream picker). */
    private static final RecentApps RECENT = new RecentApps();
    /** This app stays on the phone's own screen (RealScreenRules): no display of its own, no phone setting changed for it. */
    private final boolean real;
    /** Round 39 (M4): how the tablet was allowed to turn before an app on the phone's own screen held it upright (MIN_VALUE: not held). */
    private int orientBefore = Integer.MIN_VALUE;
    /** The phone's location is wanted on for this app (Kalshi or Novig by themselves, or the side bar's button): sent with every video request. */
    private boolean locOn;
    private BarButton locBtn;
    /** The Sound button, drawn as on or off (round 40). */
    private BarButton soundBtn;
    /** Round 47: the Numbers button and the numbers shown on the picture (RunStatsText), asked for every two seconds while shown. */
    private BarButton statsBtn;
    private TextView statsView;
    private boolean statsOn;
    private boolean statsAsking;
    private volatile int statFps = -1, statKbps = -1;
    private volatile boolean ownNet;
    private long ownNetAt;

    private Dialog dlg;
    private AspectSurfaceView vid;
    private FrameLayout stage;
    private TypingView typing;
    private TextView msg;
    private boolean typingOn;
    /** Round 38: how tall the tablet's keyboard is now (KeyboardWatch), and whether it was up at the last look. */
    private KeyboardWatch kbWatch;
    /** Round 39: the keyboard height from each source (KeyboardWatch; the window's own insets on Android 10), and whether the insets work. */
    private int watchKb, insetKb;
    private boolean insetsWork;
    /** The window's bottom inset with no keyboard (-1 until seen) and the tallest the picture area has been (to see a window that shrank). */
    private int restingInset = -1, stageFullH;
    /** The tablet's way round when restingInset was taken (round 40). */
    private int insetOrient = -1;
    /** A keyboard height this tablet measured before, upright [0] and sideways [1]: the first pan of the next app need not guess. */
    private static final int[] measuredKb = new int[2];
    private int kbHeight;
    /** The phone's app asked for the keyboard and has not let it go (RemoteKeyboard's "ime s" / "ime h"). */
    private boolean fieldWanted;
    /** The app display's size in pixels (onInfo), to turn its cursor's place into a place on the tablet. */
    private int appW;
    private int appH;
    /** Where the last touch went down, in the stage's pixels (-1: none yet): the place being typed in when the phone gives no cursor. */
    private int lastTapY = -1;
    /** Round 43: the room of the tablet's own navigation bar at the bottom (kept shown), in pixels. */
    private int navBottom;
    /** Round 43: where the last tap was when the phone's field asked for the keyboard (-1: not known). */
    private int fieldTapY = -1;
    /** Pre-release R3: where (phone pixels) and when the last finger went down, to tell a tap from a scroll. */
    private int downPx;
    private int downPy;
    private long downAt;
    /** The phone field's cursor, in the app display's pixels (null: none since the keyboard was last asked for). */
    private int[] caret;
    /**
     * Round 44 (Gemini B1, Mica K4): the cursor line as it was when the tablet's keyboard was closed here (Back, its hide key). Closing the
     * keyboard forgets {@link #caret} (the picture goes back down), and the tap on the same field that should open it again then had only
     * the loose band around the first tap. Kept until the phone's field changes (a new "show", "let go") or the app does.
     */
    private int[] closedCaret;
    private int showTries;
    private FrameLayout panel;
    /** Round 42: the side panel's buttons (one column, two when the tablet is held sideways) and the drawer of the phone's apps. */
    private BarColumn bar;
    private AppDrawer drawer;
    /** The phone's last app list (round 42): the drawer opens at once with it and then takes the fresh one. UI thread only. */
    private static JSONObject lastApps;
    /** Close and Apps end the app on the phone too; a pause or a lost link only ends the picture. */
    private boolean closeOnPhone;
    /** The "Apps" button: this app ends but the next one is being picked, so the phone this app woke is NOT put to sleep between the two. */
    private boolean keepAwake;
    private boolean darkReported;
    private PhoneSound sound;
    private boolean soundMuted;
    private int soundFails;

    private volatile boolean surfaceReady;
    private volatile boolean open;
    /** The phone was asleep when the app was asked for, so this app woke it: it is put to sleep again when the app ends. */
    private static volatile boolean wokeIt;
    /**
     * Counts the app lists asked for. The phone is woken in steps that finish at different times (look at its screen, type its PIN, wake it) while
     * the list is also on its way: a Cancel or a failed list in between ends the pick, and a step that finishes later must not wake the phone
     * after that. Every step looks at whether its pick is still the current one; a pick that ends (sleepIfWoken, end) makes the number move on.
     */
    private static final java.util.concurrent.atomic.AtomicInteger PICK_GEN = new java.util.concurrent.atomic.AtomicInteger();
    /**
     * This run of the tablet app, for the phone (PowerOrder): Wake and Sleep carry it with the pick number, so the phone can drop a Wake that a
     * later Sleep overtook on the way. A new run (the app restarted, the pick numbers start again) has a new one.
     */
    private static final String RUN = Long.toString(new java.util.Random().nextLong() >>> 1, 36);
    /** The "Apps" button ended an app without telling the Screen tab (the next app is being chosen): if none is chosen, the tab is told then. */
    private static volatile boolean closeOwed;
    /** The hooks came with the list (the Screen tab's pick), not with one app opened at once (the Texts tab's open). UI thread only. */
    private static boolean hooksOfPick;
    private boolean started;
    private boolean gotFrame;
    private boolean paused;
    /**
     * Round 74, the pause (HoldRules; the phone's half is HeldApp). phoneHolds: this phone keeps the app as it is when the picture stops.
     * stoppedAt: when the picture last stopped (elapsedRealtime, 0: it never ran): the phone counts its minutes from there. leftSince: the
     * window was out of sight since it paused. expectKept: the picture asked for now is of an app that waits. UI thread only.
     */
    private boolean phoneHolds;
    private long stoppedAt;
    private boolean leftSince;
    private boolean expectKept;
    private BarButton pauseBtn;
    /** What a paused window shows (instead of the one line of words, msg): its name, until when it waits, Continue and Close app. */
    private View pausedCard;
    private TextView pausedTitle, pausedText;
    private android.widget.Button pausedGo;
    private int failures;
    /** Round 43: the waits between reconnects (VideoRetry), one per app shown. */
    private final VideoRetry retry = new VideoRetry();
    private long damagedSince;
    private int damagedCount;
    /** Round 64: a "Tap here to try again" screen came up and nothing has been started since. */
    private boolean gaveUp;
    private int gen;
    private VideoStream video;
    /** The touch line (UI thread only, like ctlTrying): set only on the UI thread, so a replaced one is always closed. */
    private CtlChannel ctl;
    private boolean ctlTrying;
    /** Round 74: when the touch line is tried again, and when its being down is worth a word (UI thread only). */
    private final TouchLineRules touchLine = new TouchLineRules();
    /** Since when a touch has been waiting for the line (0: none is), and whether that was said. */
    private long touchWaits;
    private boolean touchWaitSaid;
    private String engine = "";

    /** The Screen tab stops its own video while an app is shown (two streams would only cost both batteries) and starts it again after. */
    private static Runnable onOpenHook;
    private static OnClose onCloseHook;

    /** The tab that opened Run app is told that the app is gone. done: Close app was pressed, the user has finished with the phone's screen (round 61). */
    interface OnClose {
        void closed(boolean done);
    }

    /** Close app's Sleep is on its way (round 61, UI thread only): the phone may still say "on", but an app opened now is one it was woken for. */
    private static boolean turningOff;

    private AppStream(MainActivity act, String pkg, String label) {
        this.act = act;
        this.prefs = new ScreenPrefs(act);
        this.pkg = pkg;
        this.label = label;
        String both = (pkg + " " + label).toLowerCase(java.util.Locale.ROOT);
        this.locOn = prefs.appLocationAuto() && (both.contains("kalshi") || both.contains("novig"));
        this.real = RealScreenRules.stays(pkg, label, prefs.realScreenWords());
        this.soundMuted = real; // the phone's sound is captured through a system audio mix: only when asked for (the Sound button) for these apps
    }

    // ------------------------------------------------------------ choosing the app

    /** Asks the phone which apps it has, lets the user pick one, and shows it. */
    static void pick(final MainActivity act, Runnable onOpen, OnClose onClose) {
        if (!hooksOfPick || hookOwner != act) { // (or the Screen tab of another copy of the main screen, opened from a notification)
            payOwed(); // the Texts tab waits for word of its app: it is told now, before its hooks are replaced
        }
        // a debt to the Screen tab itself stays: this list pays it when it ends without an app (pickEnded), a chosen app clears it (show)
        onOpenHook = onOpen;
        onCloseHook = onClose;
        hookOwner = act;
        hooksOfPick = true;
        pick(act);
    }

    static void pick(final MainActivity act) {
        pick(act, false);
    }

    /**
     * Round 57 (audit N1, merged with round 57's activityGone, which ends an open Run app window): the tablet's main screen was destroyed (Back from Home finishes it on Android 10 while the Fast Wi-Fi, the floating phone or
     * the headset keep the process). The two hooks are the Screen tab's own methods, so they held that whole screen, every tab and its last
     * pictures until the next Run app pick: a second copy of the app's screen on a 128 MB heap once it is opened again. They go with it.
     */
    static void hooksGone(MainActivity gone) {
        if (hookOwner != gone) {
            return; // review R1: another copy of the screen (opened from a notification) owns the hooks: they stay
        }
        hookOwner = null;
        onOpenHook = null;
        onCloseHook = null;
        closeOwed = false;
        sleepIfWoken(gone); // round 76 (F3): a list still on its way (or on the screen that goes) shows no app any more: its steps end, a phone it woke sleeps
    }

    /** The screen whose Screen tab the hooks belong to (main thread only). */
    private static MainActivity hookOwner;

    /**
     * Round 56 (Tj: "share the google messages app itself when I go to the texts tab"): shows ONE app of the phone at once, with no list:
     * the Texts tab's "Messages app" button, for what the light Texts view cannot do (pictures in chats, a chat whose notification is gone,
     * the messaging app's settings). The same wake, unlock and sleep afterwards as an app picked from the list; nothing of the Screen tab
     * is paused or restarted (the hooks are those of the Screen tab only).
     */
    static void open(final MainActivity act, final String pkg, final String label) {
        open(act, pkg, label, null, null);
    }

    /** Round 58 (audit T5): the same, with the caller's own hooks (the Texts tab rests its questions while the app covers it). */
    static void open(final MainActivity act, final String pkg, final String label, Runnable onOpen, OnClose onClose) {
        open(act, new AppStream(act, pkg, label), false, onOpen, onClose);
    }

    /** wokeBefore: this tablet woke the phone for the window that this one comes back from. */
    private static void open(final MainActivity act, final AppStream window, final boolean wokeBefore, Runnable onOpen, OnClose onClose) {
        payOwed(); // a list that was still loading is dropped below: the tab that waits for it is told while its hooks are still here
        hooksOfPick = false;
        onOpenHook = onOpen;
        onCloseHook = onClose;
        hookOwner = onOpen != null || onClose != null ? act : null; // round 57 (this branch, N1/R1): whose tab the hooks belong to
        final int gen = PICK_GEN.incrementAndGet();
        final boolean goingOff = turningOff;
        Call.runOverHotspot(act, "GET", "/screen/state", 4000, (okState, textState, jsonState) -> {
            if (gen != PICK_GEN.get()) {
                return; // the app ended (or another was opened) before the phone answered: nothing is woken, nothing is owed
            }
            wokeIt = wokeBefore || goingOff || (okState && jsonState != null && !jsonState.optBoolean("on", true));
            PinSync.ensure(act, () -> act.ui.post(() -> {
                if (gen != PICK_GEN.get()) {
                    return;
                }
                Call.runOverHotspot(act, "POST", PhonePower.wake(RUN, gen), 30000, (ok, text, json) -> {
                    // nothing to show: starting the app wakes and unlocks the phone again if this failed
                });
            }));
        });
        window.show();
    }

    private static final String KEPT = "runapp.";

    /**
     * Round 74: MainActivity writes down what it needs to come back as it was. On the 2 GB tablet Android often ends LinkMeter while another
     * app is in front (the mail app with the code); the phone still has the Run app's app waiting, but this window was gone with the tablet's
     * LinkMeter. Nothing is written when no window is open or its app is not on the phone any more.
     */
    static void save(MainActivity act, android.os.Bundle out) {
        AppStream s = OPEN_NOW;
        if (s == null || s.act != act || !s.open || s.closeOnPhone || !(s.phoneHolds || s.real)) {
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        out.putString(KEPT + "pkg", s.pkg);
        out.putString(KEPT + "label", s.label);
        out.putLong(KEPT + "at", s.video != null || s.stoppedAt == 0 ? now : s.stoppedAt);
        out.putBoolean(KEPT + "holds", s.phoneHolds);
        out.putBoolean(KEPT + "woke", wokeIt);
    }

    /** The other half: a new main screen in the old one's place opens the window again, while the phone still has the app as it was. */
    static void restore(final MainActivity act, android.os.Bundle in) {
        if (in == null || in.getString(KEPT + "pkg", "").isEmpty() || !Cfg.TABLET.equals(Cfg.mode(act))) {
            return;
        }
        final long at = in.getLong(KEPT + "at");
        final boolean woke = in.getBoolean(KEPT + "woke");
        final AppStream s = new AppStream(act, in.getString(KEPT + "pkg", ""), in.getString(KEPT + "label", ""));
        s.phoneHolds = in.getBoolean(KEPT + "holds");
        s.stoppedAt = at;
        act.ui.post(() -> {
            if (!act.isFinishing() && !act.isDestroyed() && OPEN_NOW == null
                    && !HoldRules.expired(at, android.os.SystemClock.elapsedRealtime())) {
                open(act, s, woke, null, null);
            }
        });
    }

    /**
     * keepAsking: the "Apps" button of an app that is shown now. That app's end did not put the phone to sleep (keepAwake), so whether the
     * phone was asleep BEFORE any of this is still what wokeIt says: it is not looked at again (the phone is awake because of this tablet now).
     */
    private static void pick(final MainActivity act, boolean keepAsking) {
        Toast.makeText(act, "Asking the phone for its apps…", Toast.LENGTH_SHORT).show();
        // Wake the phone and unlock it (the phone types the saved PIN) while the user is still choosing the app. First one look at whether it
        // was asleep: only a phone that this app woke is put back to sleep when the app ends (see end()); a phone somebody is holding is not.
        final int gen = PICK_GEN.incrementAndGet();
        final Runnable wake = () -> PinSync.ensure(act, () -> act.ui.post(() -> {
            if (gen != PICK_GEN.get()) {
                return; // the pick ended (Cancel, a failed list) while the PIN was being typed: the phone is not woken now
            }
            Call.runOverHotspot(act, "POST", PhonePower.wake(RUN, gen), 30000, (ok, text, json) -> {
                // nothing to show: if it fails, starting the app wakes and unlocks the phone again
            });
        }));
        if (keepAsking) {
            wake.run();
        } else {
            final boolean goingOff = turningOff;
            Call.runOverHotspot(act, "GET", "/screen/state", 4000, (okState, textState, jsonState) -> {
                if (gen != PICK_GEN.get()) {
                    return; // the pick ended before the phone answered: nothing was woken, nothing is owed
                }
                wokeIt = goingOff || (okState && jsonState != null && !jsonState.optBoolean("on", true));
                wake.run();
            });
        }
        Call.runOverHotspot(act, "GET", "/screen/apps", 10000, (ok, text, json) -> {
            if (gen != PICK_GEN.get()) {
                return; // a newer pick (the button pressed twice) replaced this one: its own list is the one to show, or to complain about
            }
            if (act.isFinishing() || act.isDestroyed()) {
                sleepIfWoken(act); // round 76 (F3): the screen went away meanwhile: a list opened on it would end the app
                return;
            }
            if (!ok || json == null || !json.has("apps")) {
                pickEnded(act); // nothing will be shown: the phone this call woke goes back to sleep, the Screen tab goes on
                new AlertDialog.Builder(act).setTitle("The phone's apps")
                        .setMessage("The phone did not send its list of apps: " + text
                                + "\n\nThis needs the hotspot link, and an up-to-date LinkMeter on the phone.")
                        .setPositiveButton("OK", null).show();
                return;
            }
            lastApps = json;
            showPicker(act, json);
        });
    }

    /**
     * Round 42 (the icon grid, G2): the first pick is the app drawer, full screen: icons, search, and the apps opened from the tablet before
     * (back to one with a tap, closed on the phone with its x). It replaced round 41's searchable text list (AppList), which is gone.
     */
    private static void showPicker(final MainActivity act, final JSONObject json) {
        final Dialog d = new Dialog(act, android.R.style.Theme_Black_NoTitleBar);
        final boolean[] chosen = new boolean[1];
        final String words = new ScreenPrefs(act).realScreenWords();
        final AppDrawer[] dr = new AppDrawer[1];
        dr[0] = new AppDrawer(act, new AppDrawer.Host() {
            @Override
            public void open(DrawerModel.App a) {
                chosen[0] = true;
                d.dismiss();
                new AppStream(act, a.pkg, a.label).show();
            }

            @Override
            public void closeOnPhone(List<DrawerModel.App> apps) {
                closeApps(act, apps, () -> {
                    if (d.isShowing() && lastApps != null) {
                        dr[0].update(AppDrawer.model(lastApps, null, RECENT.others(""), words), lastApps.optInt("ic") == 1);
                    }
                });
            }

            @Override
            public void dismissed() {
                d.dismiss();
            }
        });
        d.setContentView(dr[0]);
        Window w = d.getWindow();
        if (w != null) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        }
        dr[0].set("Open on the phone, show here", AppDrawer.model(json, null, RECENT.others(""), words), json.optInt("ic") == 1, true);
        dr[0].reveal();
        // Close, the back key: no app will be shown, so a phone that was woken for the choice goes back to sleep now
        d.setOnDismissListener(x -> {
            if (!chosen[0]) {
                pickEnded(act);
            }
        });
        d.show();
    }

    /**
     * Round 42 (L7 of docs/REVIEW_v0.2.279.md, Mica A9/B5): closes apps opened from the tablet on the phone (the drawer's x and Close all),
     * one request each; after the last answer, then runs. A refusal or a failure is said, never dropped silently.
     */
    private static void closeApps(final MainActivity act, final List<DrawerModel.App> apps, final Runnable then) {
        if (apps.isEmpty()) {
            then.run();
            return;
        }
        final int[] left = {apps.size()};
        final int[] done = {0};
        final List<String> failed = new ArrayList<>();
        // round 42 pre-release R12: a sign at once (the phone can take a few seconds), and one message for all that failed
        Toast.makeText(act, apps.size() == 1 ? "Closing " + apps.get(0).label + " on the phone…" : "Closing " + apps.size() + " apps on the phone…",
                Toast.LENGTH_SHORT).show();
        for (final DrawerModel.App a : apps) {
            Call.runOverHotspot(act, "POST", "/screen/appclose?app=" + Http.enc(a.pkg), 15000, (ok, text, json) -> {
                if (ok && json != null && json.optBoolean("ok")) {
                    RECENT.closed(a.pkg);
                    done[0]++;
                } else {
                    String why = json != null ? json.optString("err", text) : text;
                    failed.add(a.label + " (" + why + ")");
                }
                if (--left[0] == 0) {
                    if (!failed.isEmpty()) {
                        Toast.makeText(act, "Could not close " + TextUtils.join(", ", failed), Toast.LENGTH_LONG).show();
                    } else if (done[0] > 0) {
                        Toast.makeText(act, done[0] == 1 ? "Closed on the phone." : done[0] + " apps closed on the phone.", Toast.LENGTH_SHORT).show();
                    }
                    then.run();
                }
            });
        }
    }

    // ------------------------------------------------------------ the full-screen view

    private void show() {
        final Context c = act;
        // Round 39: no longer the _Fullscreen theme. Its window flag FLAG_FULLSCREEN makes Android 10 ignore "resize for the keyboard",
        // so the window never learned how tall the tablet's keyboard is (the status bar is still hidden, by immersive()).
        dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar) {
            @Override
            public void onWindowFocusChanged(boolean hasFocus) {
                super.onWindowFocusChanged(hasFocus);
                focus(hasFocus);
            }
        };
        stage = new FrameLayout(c);
        stage.setBackgroundColor(Color.BLACK);
        vid = new AspectSurfaceView(c);
        stage.addView(vid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        msg = Ui.text(c, "Starting " + label + (real ? " on the phone's own screen…" : " on the phone…"), 15, Ui.FG, false);
        msg.setGravity(Gravity.CENTER);
        msg.setBackgroundColor(0xB0000000);
        msg.setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10));
        stage.addView(msg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        android.widget.LinearLayout card = Ui.card(c, "", null);
        pausedTitle = (TextView) card.getChildAt(0);
        pausedText = Ui.hint(c, "");
        card.addView(pausedText, Ui.lp(c, 4));
        pausedGo = Ui.primary(c, "Continue", v -> {
            somebodyIsHere();
            goOn();
        });
        card.addView(pausedGo, Ui.lp(c, 14));
        card.addView(Ui.button(c, "Close app", v -> {
            closeOnPhone = true;
            dlg.dismiss();
        }), Ui.lp(c, 6));
        FrameLayout shade = new FrameLayout(c); // over the app's last picture, which may still be there
        shade.setBackgroundColor(0xE6000000);
        shade.setClickable(true); // a touch beside the card goes nowhere
        FrameLayout.LayoutParams cardAt = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        cardAt.leftMargin = Ui.dp(c, 72); // clear of the side panel when it is out
        cardAt.rightMargin = Ui.dp(c, 72);
        shade.addView(card, cardAt);
        shade.setVisibility(View.GONE);
        pausedCard = shade;
        stage.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        statsView = Ui.text(c, "", 11, Ui.FG, false);
        statsView.setTypeface(android.graphics.Typeface.MONOSPACE);
        statsView.setBackgroundColor(0x99000000);
        statsView.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 4));
        statsView.setClickable(false); // touches go on to the app below
        statsView.setFocusable(false);
        statsOn = prefs.runStats();
        statsView.setVisibility(statsOn ? View.VISIBLE : View.GONE);
        stage.addView(statsView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        typing = new TypingView(c);
        typing.setListener(new TypingView.Listener() {
            @Override
            public void text(String s) {
                sendText(s);
            }

            @Override
            public void key(int keyCode) {
                send(TypingMirror.keyLine(keyCode)); // a line break is "k 66 s" (round 39): the phone's keyboard still decides by the field
            }

            @Override
            public void blocked() {
                Toast.makeText(act, "The phone never types * or #.", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void keyboardBack() {
                keyboardClosed(); // Back closed the keyboard (it never reaches the window's own Back)
            }
        });
        stage.addView(typing, new FrameLayout.LayoutParams(1, 1));

        // 100% of the tablet's screen is the app. The control panel is out of sight: swipe in from the right edge to bring it out; it
        // slides away again by itself after a few seconds.
        final int item = Ui.dp(c, 56);
        final int panelW = Ui.dp(c, 64);
        bar = new BarColumn(c, item);
        bar.addView(new BarButton(c, Icons.Kind.CLOSE, "Close app", v -> {
            closeOnPhone = true;
            dlg.dismiss();
        }));
        bar.addView(new BarButton(c, Icons.Kind.BACK, "Back", v -> {
            if (goOnFirst()) {
                return;
            }
            send("k 4");
            pokePanel();
        }));
        // Round 39 (M5 and Muse's Phase 1 panel): Home opens the phone's apps without leaving this screen, Recents lists the apps shown
        // lately; for an app on the phone's own screen they are the phone's own Home and Recents keys, as in the Screen tab.
        // round 42 (A10 of the v0.2.279 Mica audit): on the phone's own screen these are the phone's own keys, and say so
        bar.addView(new BarButton(c, Icons.Kind.HOME, real ? "Phone home" : "Home", v -> {
            if (goOnFirst()) {
                return;
            }
            if (real) {
                send("k 3");
                pokePanel();
            } else {
                hidePanel();
                switchPicker(false);
            }
        }));
        bar.addView(new BarButton(c, Icons.Kind.RECENTS, real ? "Phone recents" : "Recents", v -> {
            if (goOnFirst()) {
                return;
            }
            if (real) {
                send("k 187");
                pokePanel();
            } else {
                hidePanel();
                switchPicker(true);
            }
        }));
        if (!real) {
            // round 42 (G3 of the v0.2.279 Gemini review, Mica A9/B5): back to the app shown before, in one tap (as a phone's "flip")
            bar.addView(new BarButton(c, Icons.Kind.FLIP, "Last app", v -> {
                if (!goOnFirst()) {
                    lastApp();
                }
            }));
        }
        // round 74 (Tj: "a way I can temporarily pause apps on screen exactly as they are"): leaving Run app pauses by itself; this does it by hand
        pauseBtn = new BarButton(c, Icons.Kind.PAUSE, "Pause", v -> {
            hidePanel();
            pauseByHand();
        });
        bar.addView(pauseBtn);
        bar.addView(new BarButton(c, Icons.Kind.KEYBOARD, "Type", v -> {
            if (goOnFirst()) {
                return;
            }
            hidePanel();
            toggleTyping();
        }));
        // round 50 (docs/CLIPBOARD.md): copy and paste between the phone and the tablet, by hand (it also goes by itself)
        bar.addView(new BarButton(c, Icons.Kind.CLIPBOARD, "Copy paste", v -> {
            hidePanel();
            ownMenu = ClipShare.menu(act, c);
        }));
        // round 62 (docs/SCREENSHOT.md): a screenshot of this app, saved on the phone; an app on the phone's own screen: of that screen
        bar.addView(new BarButton(c, Icons.Kind.SCREENSHOT, "Screenshot", v -> {
            ShotButton.press(act, (BarButton) v, !real);
            pokePanel();
        }));
        // round 40 (Gemini G1): the button shows whether the app's sound plays (a speaker with waves, lit) or not (crossed out)
        soundBtn = new BarButton(c, soundMuted ? Icons.Kind.SOUND_OFF : Icons.Kind.SOUND_ON, soundMuted ? "Sound off" : "Sound on", v -> {
            soundMuted = !soundMuted;
            if (soundMuted) {
                stopSound();
            } else {
                soundFails = 0;
                startSound();
            }
            soundBtn.set(soundMuted ? Icons.Kind.SOUND_OFF : Icons.Kind.SOUND_ON, soundMuted ? "Sound off" : "Sound on");
            soundBtn.setActive(!soundMuted);
            Toast.makeText(act, soundMuted ? "Sound off." : "Sound on.", Toast.LENGTH_SHORT).show();
            pokePanel();
        });
        soundBtn.setActive(!soundMuted);
        bar.addView(soundBtn);
        statsBtn = new BarButton(c, Icons.Kind.GAUGE, "Numbers", v -> {
            statsOn = !statsOn;
            prefs.setRunStats(statsOn);
            statsBtn.setActive(statsOn);
            statsView.setText(statsOn ? "Reading the numbers…" : "");
            statsView.setVisibility(statsOn ? View.VISIBLE : View.GONE);
            act.ui.removeCallbacks(statsTick);
            if (statsOn) {
                act.ui.post(statsTick);
            }
            pokePanel();
        });
        statsBtn.setActive(statsOn);
        bar.addView(statsBtn);
        bar.addView(new BarButton(c, Icons.Kind.VOL_UP, "Vol +", v -> {
            send("k 24");
            pokePanel();
        }));
        bar.addView(new BarButton(c, Icons.Kind.VOL_DOWN, "Vol \u2212", v -> {
            send("k 25");
            pokePanel();
        }));
        if (!real) { // an app on the phone's own screen has the phone's screen on already
            bar.addView(new BarButton(c, Icons.Kind.POWER, "Phone on", v -> {
                phoneScreenOn();
                pokePanel();
            }));
        }
        locBtn = new BarButton(c, Icons.Kind.LOCATION, "Location", v -> {
            toggleLocation();
            pokePanel();
        });
        locBtn.setActive(locOn);
        bar.addView(locBtn);
        panel = new FrameLayout(c);
        panel.setBackgroundColor(0xEE0A0B0C);
        panel.setClickable(true); // a tap on the panel must not reach the app behind it
        panel.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        panel.setVisibility(View.GONE);

        // a faint handle on the right edge says where to swipe (the root, EdgeRoot, catches the swipe itself)
        View handle = new View(c);
        android.graphics.drawable.GradientDrawable hg = new android.graphics.drawable.GradientDrawable();
        hg.setCornerRadius(Ui.dp(c, 2));
        hg.setColor(0x77FFFFFF); // round 42 (Mica A5/B10): easier to see
        handle.setBackground(hg);
        // Round 39 (M6): no strip on the edge any more. The root holds a touch that starts at the right edge for a moment: a swipe left
        // brings the panel out, anything else (a tap on a button at the very right, a long press, a scroll) goes on to the app.
        FrameLayout root = new EdgeRoot(c);
        root.setBackgroundColor(Color.BLACK);
        root.addView(stage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(handle, new FrameLayout.LayoutParams(Ui.dp(c, 5), Ui.dp(c, 72), Gravity.END | Gravity.CENTER_VERTICAL));
        root.addView(panel, new FrameLayout.LayoutParams(panelW, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
        // round 42 (G2): Home and Recents open the drawer of the phone's apps INSIDE this window (a dialog took the window's focus, and
        // after 30 s without it the Run app paused itself). It covers the app and the panel while it is open.
        // round 42 pre-release R4: not built for an app on the phone's own screen (its Home and Recents are the phone's keys, it never opens)
        drawer = real ? null : new AppDrawer(c, new AppDrawer.Host() {
            @Override
            public void open(DrawerModel.App a) {
                switchTo(a.pkg, a.label);
            }

            @Override
            public void closeOnPhone(List<DrawerModel.App> apps) {
                closeApps(act, apps, () -> {
                    if (open && drawer != null && drawer.showing() && lastApps != null) {
                        drawer.update(AppDrawer.model(lastApps, pkg, RECENT.others(""), prefs.realScreenWords()), lastApps.optInt("ic") == 1);
                    }
                });
            }

            @Override
            public void dismissed() {
                drawerClosed(); // back to the app as it was
            }

            @Override
            public void current(DrawerModel.App a) {
                if (topSeen || !phoneKnowsTop) {
                    drawerClosed(); // it is the one in front; or an older phone, which cannot say and would answer with its false error (review 8)
                } else {
                    // round 74: the phone can say which app is in front, and has not said this one: it is brought there. This used to only
                    // close the drawer, so with another app in front there was no way back to this one.
                    switchTo(a.pkg, a.label);
                }
            }
        });
        if (drawer != null) {
            drawer.setVisibility(View.GONE);
            root.addView(drawer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        dlg.setContentView(root);

        Window w = dlg.getWindow();
        if (w != null) {
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            // Round 39, the bottom-field fix. The round-38 KeyboardWatch is a small window riding on this one; on Android 10 (the
            // tablet) such a window is given this window's own visible area, which with ADJUST_NOTHING never loses the keyboard, so the
            // watch saw nothing, the picture moved by a guess of 2/5 of the screen and a field at the very bottom stayed under a taller
            // keyboard. Now, below Android 11, this window says "resize" and reads the keyboard from its own insets; the layout flags of
            // immersive() keep its frame full size, and the insets are used up at the top so nothing inside is padded or squeezed: the
            // picture never jumps, it only moves up by repan(). From Android 11 the keyboard comes as its own inset type with no resize.
            w.setSoftInputMode(Build.VERSION.SDK_INT < 30 ? WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    : WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
            w.getDecorView().setOnApplyWindowInsetsListener((v, ins) -> {
                // round 43 (Tj: "i still want my tablet Android notification bar to show on the bottom always"): the tablet's own bar
                // stays out, and the app's picture stops at its edge (the bar's room is the stable inset, the same with the keyboard up
                // or down, so the picture never jumps)
                navBottom = ins.getStableInsetBottom();
                if (root.getPaddingLeft() != ins.getStableInsetLeft() || root.getPaddingRight() != ins.getStableInsetRight()
                        || root.getPaddingBottom() != navBottom) {
                    root.setPadding(ins.getStableInsetLeft(), 0, ins.getStableInsetRight(), navBottom);
                }
                insetsChanged(ins);
                return ins.consumeSystemWindowInsets().consumeStableInsets();
            });
            immersive();
        }
        dlg.setOnKeyListener((d, code, e) -> {
            somebodyIsHere();
            if (code == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    if (drawerShowing()) {
                        drawer.hide(); // round 42: Back closes the drawer of apps first, back to the app as it was
                        drawerClosed();
                    } else if (keyboardUp()) {
                        closeKeyboard();
                    } else {
                        send("k 4"); // the tablet's Back is the app's Back; the Close button leaves
                    }
                }
                return true;
            }
            return false;
        });
        dlg.setOnDismissListener(d -> end());

        vid.setListener((action, x, y) -> {
            if (action == 0) {
                somebodyIsHere();
                downPx = x;
                downPy = y;
                downAt = android.os.SystemClock.uptimeMillis();
                lastTapY = RemoteField.toView(y, vid.getTop(), vid.getHeight(), appH > 0 ? appH : vid.getHeight());
                if (typingOn) {
                    // the tap may move the phone's cursor: the keyboard's copy of the text typed so far no longer matches what is around it,
                    // so it starts again from here (as when the cursor keys are used)
                    restartTyping();
                }
            }
            send((action == 0 ? "d " : (action == 1 ? "m " : "u ")) + x + " " + y);
            if (action == 2) {
                act.ui.removeCallbacks(reopenOnField);
                // pre-release R3: a tap only (no scroll or drag, not a long press), so scrolling near the field does not pop the keyboard
                int slop = appH > 0 && vid.getHeight() > 0 ? Math.max(1, Ui.dp(act, 10) * appH / vid.getHeight()) : 20;
                boolean tap = Math.abs(x - downPx) <= slop && Math.abs(y - downPy) <= slop
                        && android.os.SystemClock.uptimeMillis() - downAt <= 400 && !vid.lastCancelled; // round 44 (K4): a cancelled touch is no tap
                if (tap && fieldWanted && prefs.appAutoKeyboard() && !keyboardUp()) {
                    act.ui.postDelayed(reopenOnField, 350);
                }
            }
        });
        vid.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                surfaceReady = true;
                maybeStart();
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                surfaceReady = false;
                started = false; // audit 2026-12-13 (1): the next surfaceCreated must be able to start the picture again
                stopVideo();
            }
        });
        stage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            maybeStart();
            if (b - t != ob - ot || r - l != or - ol) {
                if (r - l != or - ol) {
                    stageFullH = 0; // turned: the tallest height starts again
                }
                if (panel != null && panel.getVisibility() == View.VISIBLE) {
                    act.ui.post(this::fitPanel); // round 42 pre-release R9: turned with the panel out: one or two columns again
                }
                act.ui.post(this::repan);
            }
        });
        open = true;
        OPEN_NOW = this; // review R3: MainActivity.onDestroy ends it if the activity goes while it is open
        watchScreen(true); // round 55 (T6)
        if (statsOn) {
            act.ui.removeCallbacks(statsTick);
            act.ui.postDelayed(statsTick, 2000);
        }
        closeOwed = false; // an app is shown again: the Screen tab stays paused, and this app's own end tells it
        if (onOpenHook != null) {
            onOpenHook.run();
        }
        if (real && prefs.realUpright()) {
            // Round 39 (M4): the phone's own screen is tall (about 1080 x 2340), so on the tablet held sideways it was a narrow strip
            // in the middle. Upright, it fills the tablet's height. Only the tablet turns; Novig still runs exactly as before on the phone.
            if (orientBefore == Integer.MIN_VALUE) {
                orientBefore = act.getRequestedOrientation();
            }
            act.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        }
        RECENT.shown(pkg, label);
        dlg.show();
        immersive();
        if (kbWatch != null) {
            kbWatch.stop(); // shown again without an end(): one watch at a time
        }
        kbWatch = new KeyboardWatch(act, root, this::keyboardHeight);
        kbWatch.start();
    }

    private void immersive() {
        Window w = dlg == null ? null : dlg.getWindow();
        if (w != null) {
            // round 43 (Tj): the tablet's navigation bar is always shown (no HIDE_NAVIGATION); the status bar at the top stays hidden. The
            // layout flags stay, and the root keeps the bar's room as padding (see the insets listener), so nothing resizes when it shows
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION); // layout flags: the picture never resizes when a bar peeks in
        }
    }

    // ------------------------------------------------------------ video and touch

    private void maybeStart() {
        if (!open || started || paused || sleepOnWay || !surfaceReady || stage.getWidth() <= 0 || stage.getHeight() <= 0) {
            return;
        }
        started = true;
        startVideo(); // (posts the sign of life, see BEAT_MS)
        connectCtl();
    }

    /**
     * While the picture runs, a small question to the phone once a minute. The phone ends a video (and puts its screen, text size and
     * location back, and lets go of its wake lock) when it has heard nothing from the tablet for a few minutes, so a tablet that
     * vanished never leaves it holding on; this is the sign of life for a picture whose touch connection is not up.
     */
    private static final long BEAT_MS = 60 * 1000L;
    private final Runnable beat = new Runnable() {
        @Override
        public void run() {
            if (!open || video == null) {
                return;
            }
            Call.runOverHotspot(act, "GET", "/screen/state", 4000, (ok, text, json) -> { });
            act.ui.postDelayed(this, BEAT_MS);
        }
    };

    /** "&fs=N": the phone's text size (percent) while the app is shown, "" to leave it. -1 in the options means the tablet's own font scale. */
    private String textQuery() {
        int p = prefs.appTextPct();
        if (p < 0) {
            p = Math.round(act.getResources().getConfiguration().fontScale * 100f);
        }
        return p > 0 ? "&fs=" + Math.max(30, Math.min(300, p)) : "";
    }

    /** The side bar's Location button: the phone's location on or off (back to what it was when the app is left). */
    private void toggleLocation() {
        final boolean want = !locOn;
        Call.runOverHotspot(act, "POST", "/screen/location?on=" + (want ? 1 : 0), 30000, (ok, text, json) -> {
            if (ok && json != null) {
                locOn = json.optBoolean("on", want);
                Toast.makeText(act, locOn ? "The phone's location is on." : "The phone's location is off.", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(act, "Location did not change: " + text, Toast.LENGTH_LONG).show();
            }
            if (locBtn != null) {
                locBtn.setActive(locOn);
            }
        });
    }

    private void startVideo() {
        stopVideo();
        if (gaveUp) {
            // round 64 (review R1): a start after a "try again" screen (the tap, or "continue" after the pause that now follows it)
            // counts from nothing: with the old count one busy answer gave up again at once
            gaveUp = false;
            failures = 0;
            damagedCount = 0;
            retry.reset();
        }
        final String host = Net.phoneHost(act);
        if (host.isEmpty()) {
            keepScreenOn(false); // nobody knows when the hotspot comes back: the tablet may time out as usual while this waits
            say("The tablet is not on the phone's hotspot. Waiting for it…");
            // round 44 (Mica F2a): asked again every 3 s while this window is open, so the video starts by itself once the hotspot is back
            final int hg = gen;
            act.ui.postDelayed(() -> {
                if (open && !paused && video == null && hg == gen) {
                    startVideo();
                }
            }, 3000);
            return;
        }
        keepScreenOn(true); // round 64: held while a picture plays or is being tried for; a pause or giving up lets go
        int sw = stage.getWidth();
        int sh = stage.getHeight();
        final int stageShort = Math.min(sw, sh);
        final int stageLong = Math.max(sw, sh);
        final String q;
        if (real) {
            // The phone's OWN screen, asked for the way the Screen tab asks, with the app to open: the phone wakes, unlocks, opens the app on its
            // own display and sends its screen with the old recorder (eng=0: the built-in engine would make a display too), nothing else changed.
            // No display of its own, no density, text size, panel, black screen or sound capture: what the app can see is what it sees when
            // a person holds the phone. The picture is as wide as the Screen tab's, but never more than the tablet's own pixels.
            q = "launch=" + pkg + "&w=" + AppSizing.shortSide(prefs.vidWidth(), stageShort) + "&br=" + (Math.max(prefs.vidKbps(), 2000) * 1000L)
                    + "&eng=0&smart=0" + (locOn ? "&loc=1" : "")
                    + (sw > 0 && sh > 0 ? "&st=" + MirrorSizing.stages(sw, sh, 0) : ""); // the whole tablet is the stage here (round 35)
        } else {
            // Size the app's own display from the tablet it is shown on. The picture is never wider than the tablet's own pixels (more
            // would only cost battery and Wi-Fi), and the display's density is chosen so the app lays itself out in the SAME number of dp as
            // the tablet's own apps (the tablet is 600 px at 170 dpi = 565 dp wide) instead of as a 360 dp phone stretched over it: text and
            // buttons come out the size of a native tablet app and nothing is cut off. "App size" in the options scales that (default 100 %).
            int shortSide = AppSizing.shortSide(prefs.vidWidth(), stageShort);
            int longSide = Math.min(1920, Math.round(shortSide * (float) stageLong / stageShort / 16f) * 16);
            int w = sw <= sh ? shortSide : longSide;
            int h = sw <= sh ? longSide : shortSide;
            int tabletDpi = Math.max(100, act.getResources().getDisplayMetrics().densityDpi);
            int dpi = AppSizing.density(shortSide, stageShort, tabletDpi, prefs.appSizePct());
            q = "app=" + pkg + "&w=" + w + "&h=" + h + "&dpi=" + dpi + "&br=" + (Math.max(prefs.vidKbps(), 3000) * 1000L)
                    + "&fps=" + Math.max(30, prefs.vidFps() == 0 ? 60 : prefs.vidFps()) + "&smart=" + (prefs.smartBitrate() ? 1 : 0)
                    + (prefs.appMatchDensity() ? "&dens=1" : "") + textQuery() + (locOn ? "&loc=1" : "") + prefs.codecQuery() + (prefs.appBlackScreen() ? "&dark=1" : "") + (prefs.appPanelOff() ? "&panel=1" : "") // what the phone's own screen does meanwhile
                    + prefs.motionQuery() // round 39: phone animations off while shown (MotionPlan); an older phone ignores it
                    + "&keep=" + HoldRules.KEEP_S // round 74: the app waits that long on the phone when the picture stops; an older phone ignores it
                    + (prefs.appAutoKeyboard() ? "&kb=1" : ""); // round 38: the phone tells the tablet when the app wants a keyboard (RemoteKeyboard)
        }
        gotFrame = false;
        final boolean resync = again;
        again = false;
        final int g = ++gen;
        expectKept = phoneHolds && !real && stoppedAt > 0 && !HoldRules.expired(stoppedAt, android.os.SystemClock.elapsedRealtime());
        say(failures > 0 || resync ? (retry.worked() ? "Reconnecting…" : "Trying again…") : expectKept ? "Going back to " + label + "…"
                : "Starting " + label + (real ? " on the phone's own screen…" : " on the phone…"));
        VideoWifi.use(act);
        final int[] refusal = new int[1]; // audit 2026-12-13 (3): this start's own refusal; one shared field let an old stream's late 4xx stop a newer start
        video = new VideoStream(host, Cfg.token(act), q, vid.getHolder().getSurface(), prefs.decoder(), prefs.lowDelay() != 2,
                new VideoStream.Events() {
                    @Override
                    public void onInfo(final int pw, final int ph, final int vw, final int vh) {
                        act.ui.post(() -> {
                            if (g == gen) {
                                vid.setPhoneSize(pw, ph); // in app mode the "phone size" is the app's own display
                                vid.setAspect(pw, ph);
                                appW = pw;
                                appH = ph;
                            }
                        });
                    }

                    @Override
                    public void onEngine(String text) {
                        engine = text;
                    }

                    /** The phone's words with this picture; written on the video thread before its first frame is posted. */
                    private volatile String caps = "";

                    @Override
                    public void onCaps(String c) {
                        caps = c == null ? "" : c;
                    }

                    @Override
                    public void onFrame() {
                        act.ui.post(() -> {
                            if (g == gen) {
                                gotFrame = true;
                                phoneHolds = TypingMirror.hasCap(caps, HoldRules.CAP);
                                if (expectKept && phoneHolds && !TypingMirror.hasCap(caps, HoldRules.CAP_KEPT)) {
                                    Toast.makeText(act, label + " was no longer waiting on the phone, so it was opened again.", Toast.LENGTH_LONG).show();
                                }
                                expectKept = false;
                                CtlChannel hc = ctl;
                                if (hc != null && !hc.isDead()) {
                                    for (String l : held.drain(android.os.SystemClock.elapsedRealtime())) {
                                        hc.send(l); // round 44 (K5): what was touched or typed while the display was coming up
                                    }
                                }
                                failures = 0;
                                retry.picture(android.os.SystemClock.elapsedRealtime());
                                msg.setVisibility(View.GONE);
                                if (touchLine.touchWait(android.os.SystemClock.elapsedRealtime()) == 0) {
                                    connectCtl(); // a line that was lost with the hotspot comes back with the picture (nothing to do when it is up)
                                }
                                sayTouch();
                                startSound(); // once; a restart of the picture leaves the sound alone
                                if (!real && !darkReported && (prefs.appBlackScreen() || prefs.appPanelOff() || prefs.appTextPct() != 0 || locOn || prefs.appMatchDensity())) {
                                    darkReported = true; // once per app: say what the phone's black screen / panel off did
                                    act.ui.postDelayed(AppStream.this::reportDark, 6000);
                                }
                            }
                        });
                    }

                    @Override
                    public void onStats(int fps, int kbps) {
                        statFps = fps;
                        statKbps = kbps;
                    }

                    @Override
                    public void onDamaged(String why) {
                        act.ui.post(() -> {
                            if (g == gen && open && !paused) {
                                // the phone's recorder (an app on the phone's own screen) cuts pictures where it guesses: a link that
                                // damages them again and again must not restart the phone's app and recorder in a loop
                                long now = android.os.SystemClock.elapsedRealtime();
                                if (now - damagedSince > 30000) {
                                    damagedSince = now;
                                    damagedCount = 0;
                                }
                                if (++damagedCount > 6) {
                                    stopVideo();
                                    stopSound(); // no sound of an app whose picture is given up; a try again starts it with the picture
                                    say("The picture keeps arriving damaged (" + why + ").\n\nTap here to try again.");
                                    gaveUp = true;
                                    keepScreenOn(false); // round 64: nothing retries by itself, so the tablet may time out
                                    msg.setOnClickListener(v -> {
                                        msg.setOnClickListener(null);
                                        somebodyIsHere();
                                        damagedCount = 0;
                                        startVideo();
                                    });
                                    return;
                                }
                                resyncGen = g; // round 76 (F12): the end of this video that follows is no drop: the start below is planned
                                act.ui.postDelayed(() -> {
                                    if (g == gen && open && !paused) {
                                        again = true;
                                        startVideo();
                                    }
                                }, 100);
                            }
                        });
                    }

                    @Override
                    public void onRefused(int code) {
                        refusal[0] = code;
                    }

                    @Override
                    public void onEnd(final String why, boolean screenOff) {
                        final int code = refusal[0];
                        act.ui.post(() -> ended(g, why, code));
                    }
                });
        video.start();
        // the sign of life goes with every picture started, a reconnect's too: stopVideo() above takes it away, and it used to be put
        // back only by the first start, so after one reconnect the phone heard nothing and ended the picture a few minutes later
        act.ui.removeCallbacks(beat);
        act.ui.postDelayed(beat, BEAT_MS);
    }

    /** The start whose picture arrived damaged and for which a new start is planned (round 76, F12); -1: none. */
    private int resyncGen = -1;
    /** The start that follows is that one: it says "Reconnecting…", as after a drop. */
    private boolean again;

    private void ended(int g, String why, int code) {
        if (g != gen || !open || paused) {
            return;
        }
        video = null;
        if (gotFrame) {
            stoppedAt = android.os.SystemClock.elapsedRealtime(); // round 74: the phone keeps the app from about now
        }
        if (g == resyncGen) {
            return; // a damaged picture (onDamaged): the sound goes on, no wait grows, and the new start comes in a moment
        }
        // Round 43 (Mica D2, Gemini C1): an app that has shown pictures is reconnected with a growing wait (0.6 s up to 5 s), also when a
        // reconnect ended before its first picture, and it no longer stops at "Tap here" after three drops; one whose reconnects keep
        // showing nothing stops (VideoRetry). Round 44 (Mica F2b): a first start that met a busy phone or a weak hotspot is tried again too
        // (three starts with no picture, as the Screen tab). A start that never showed a picture and that the phone refused (an answer of
        // 400 to 499: not an app it opens, settings it could not put back, an app that showed nothing) still stops at once with the phone's
        // reason: a second try would only repeat it, and change the phone's settings again (pre-release R1)
        long wait = !retry.worked() && code >= 400 && code < 500 ? -1
                : retry.ended(gotFrame, android.os.SystemClock.elapsedRealtime(), (int) (Math.random() * 1000));
        if (wait < 0) {
            say(why + (engine.isEmpty() ? "" : "\n(video engine: " + engine + ")") + "\n\nTap here to try again.");
            // round 64: given up, so nothing retries by itself: the tablet may time out as usual. Its screen going off then pauses
            // this window half a minute later (screenWatch), which also stops the sound and the touch line and lets the phone sleep
            gaveUp = true;
            stopSound(); // as above: "Tap here to try again" is silent
            soundFails = 0;
            keepScreenOn(false);
            msg.setOnClickListener(v -> {
                msg.setOnClickListener(null);
                somebodyIsHere();
                failures = 0;
                retry.reset();
                startVideo();
            });
            return;
        }
        failures = Math.max(1, retry.tries());
        // audit 2026-12-13 (10): the picture dropped for a link reason, so the sound stream (no read timeout: a quiet app sends nothing for
        // minutes) may be a dead socket; the first picture of the reconnect starts a fresh one (startSound is a no-op while one is alive)
        stopSound();
        soundFails = 0;
        say(retry.worked() ? "Reconnecting…" : "Trying again…"); // pre-release R10: a start that never connected is not a reconnect
        act.ui.postDelayed(() -> {
            if (g == gen && open && !paused) {
                startVideo();
            }
        }, wait);
    }

    /**
     * The phone's sound (PhoneSound): started with the first picture, stopped with the app or a pause. A stream that breaks is tried again a few times,
     * but not under the "Tap here to try again" card: there the next picture starts it.
     */
    private void startSound() {
        if (sound != null || soundMuted || !prefs.appSound() || !open || paused || gaveUp) {
            return;
        }
        final String host = Net.phoneHost(act);
        if (host.isEmpty()) {
            return;
        }
        final PhoneSound[] me = new PhoneSound[1];
        me[0] = new PhoneSound(host, Cfg.token(act), 128, new PhoneSound.Events() {
            @Override
            public void onPlaying() {
                act.ui.post(() -> soundFails = 0);
            }

            @Override
            public void onEnd(final String why) {
                act.ui.post(() -> {
                    if (sound != me[0]) {
                        return; // a sound that was stopped on purpose
                    }
                    sound = null;
                    if (!open || paused || soundMuted) {
                        return;
                    }
                    if (++soundFails <= 3) {
                        act.ui.postDelayed(AppStream.this::startSound, 1500);
                    } else {
                        Toast.makeText(act, "No sound from the phone: " + why, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
        sound = me[0];
        me[0].start();
    }

    private void stopSound() {
        PhoneSound s = sound;
        sound = null;
        if (s != null) {
            s.stop();
        }
    }

    /**
     * Round 47: every two seconds while the numbers are shown and the app is open, the phone's side (/screen/vstat, over the hotspot only:
     * the numbers are about that link) and the tablet's own are put together (RunStatsText). The next look is only planned when the last
     * answer is in, so a slow phone never gets a pile of asks.
     */
    private final Runnable statsTick = new Runnable() {
        @Override
        public void run() {
            if (!statsOn || !open) {
                return;
            }
            if (paused || statsAsking) {
                act.ui.postDelayed(this, 2000);
                return;
            }
            statsAsking = true;
            final Runnable self = this;
            Call.runOverHotspot(act, "GET", "/screen/vstat", 3000, (ok, text, json) -> {
                statsAsking = false;
                if (!statsOn || !open) {
                    return;
                }
                RunStatsText.Phone p = null;
                if (ok && json != null && json.has("run")) {
                    p = new RunStatsText.Phone();
                    p.run = json.optBoolean("run", false);
                    p.kbps = json.optInt("kbps", -1);
                    p.cap = json.optInt("cap", -1);
                    p.smart = json.optBoolean("smart", true);
                    p.busy = json.optInt("busy", -1);
                    p.skips = json.optInt("skips", -1);
                    p.drop = json.optInt("drop", -1);
                    p.waitMs = json.optInt("wait", -1);
                    p.saver = json.optBoolean("saver", false);
                    p.heat = json.optInt("heat", -1);
                    p.direct = json.optBoolean("direct", false);
                }
                statsView.setText(RunStatsText.text(tabletStats(), p));
                act.ui.removeCallbacks(self); // pre-release R6: one chain only, even after the button or a reopen posted another
                act.ui.postDelayed(self, 2000);
            });
        }
    };

    /** What the tablet sees right now: the video's own numbers and its Wi-Fi (as Android reports them). */
    @SuppressWarnings("deprecation")
    private RunStatsText.Tablet tabletStats() {
        RunStatsText.Tablet t = new RunStatsText.Tablet();
        t.fps = statFps;
        t.kbps = statKbps;
        VideoStream v = video;
        if (v != null) {
            t.behind = v.decoderBehind();
            t.waiting = v.bytesWaiting();
            t.skipped = v.takeSkippedShown();
        }
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) act.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            android.net.wifi.WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
            if (wi != null && wi.getFrequency() > 0) {
                t.freq = wi.getFrequency();
                t.rssi = wi.getRssi();
                t.link = wi.getLinkSpeed();
            }
        } catch (RuntimeException ignored) {
            // not known
        }
        t.ownNet = ownNet;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - ownNetAt >= 10_000L) {
            ownNetAt = now; // pre-release R10: the list of network interfaces is read off the screen's thread, every 10 s at most
            Thread th = new Thread(() -> ownNet = !TabletHotspot.addressOfApInterface().isEmpty(), "linkmeter-run-numbers");
            th.setDaemon(true);
            th.start();
        }
        return t;
    }

    private void stopVideo() {
        act.ui.removeCallbacks(beat);
        gen++;
        VideoStream v = video;
        video = null;
        if (v != null) {
            v.stop();
            if (gotFrame) {
                stoppedAt = android.os.SystemClock.elapsedRealtime(); // round 74: from here on the phone keeps the app waiting
            }
        }
    }

    private void unsay() {
        if (msg != null) {
            msg.setVisibility(View.GONE);
        }
    }

    private void say(String text) {
        if (msg != null) {
            msg.setText(text);
            msg.setVisibility(View.VISIBLE);
        }
    }

    /**
     * One try at a time, as the Screen tab does it: each tap used to start its own try while none had answered yet, and every channel
     * but the last was left open (each with its own thread, kept alive by its once-a-minute line, and a touch line on the phone).
     * Round 39 (M7): what is touched or typed meanwhile waits in held (HeldLines) and goes as soon as the line is up.
     */
    /** Round 40 (Mica A4), round 74: the next try by itself (TouchLineRules says when). */
    private final Runnable ctlRetry = this::connectCtl;

    /** Round 40 (Mica A11): what the touch line said the last time it was up: null before it ever was, then whether the phone switches in place. */
    private Boolean launchCap;

    /** A touch or key wants the line: now, or as soon as a line that just failed may be tried again (never a pile of tries). */
    private void touchWantsLine() {
        long now = android.os.SystemClock.elapsedRealtime();
        long wait = touchLine.touchWait(now);
        if (wait <= 0) {
            connectCtl();
        } else if (held.hasFresh(now)) {
            act.ui.removeCallbacks(ctlRetry);
            act.ui.postDelayed(ctlRetry, wait + 20); // what is held now gets its try, not only the next touch (round 40, Mica A4)
        }
    }

    /** The line is down: the next try by itself, and one word about it when it stays down although the picture is there (TouchLineRules). */
    private void touchDown(long wait, String why) {
        touchWhy = why;
        act.ui.removeCallbacks(ctlRetry);
        if (wait >= 0 && open && !paused) {
            act.ui.postDelayed(ctlRetry, wait);
        }
        sayTouch();
    }

    /** Why the last try failed. */
    private String touchWhy = "";

    private void sayTouch() {
        if (open && !paused && touchLine.tell(android.os.SystemClock.elapsedRealtime(), gotFrame)) {
            Toast.makeText(act, "Touch is not available: " + touchWhy, Toast.LENGTH_LONG).show();
        }
    }

    private void connectCtl() {
        act.ui.removeCallbacks(ctlRetry);
        if ((ctl != null && !ctl.isDead()) || ctlTrying || !open || paused) {
            return;
        }
        final String host = Net.phoneHost(act);
        if (host.isEmpty()) {
            return;
        }
        ctlTrying = true;
        final boolean forApp = !real; // ?app=1 sends touches to the app's own display; an app on the phone's screen is touched as in the Screen tab
        new Thread(() -> {
            CtlChannel n = null;
            String err = "";
            try {
                n = CtlChannel.open(host, Cfg.token(act), forApp);
            } catch (IOException e) {
                err = Client.say(e);
            }
            final CtlChannel fc = n;
            final String fe = err;
            act.ui.post(() -> {
                ctlTrying = false;
                if (!open || paused) {
                    if (fc != null) {
                        fc.close(); // closed or paused meanwhile: the next start connects again
                    }
                    return;
                }
                if (fc == null) {
                    // round 40 (Mica A4): what was held stays for the next try; HeldLines itself drops what is too old to send
                    // round 74: tried again quietly; the first failure used to be shown at once, although the next try worked
                    touchDown(touchLine.failed(android.os.SystemClock.elapsedRealtime()), fe);
                    return;
                }
                touchLine.up(android.os.SystemClock.elapsedRealtime());
                touchWaits = 0;
                touchWaitSaid = false;
                CtlChannel old = ctl;
                ctl = fc;
                launchCap = fc.can("launch"); // round 40 (Mica A11): a phone that switches apps in place, known from now on
                if (old != null && old != fc) {
                    old.close(); // the dead one this replaces
                }
                if (gotFrame || real) { // round 44 (K5): before the first picture it waits for the picture (onFrame sends it)
                    for (String l : held.drain(android.os.SystemClock.elapsedRealtime())) {
                        fc.send(l); // what was touched or typed while it came back
                    }
                }
                boolean clipCap = fc.can("clip") && prefs.clipShare(); // round 50: the phone tells this line when its clipboard changes
                if (forApp || clipCap) {
                    fc.listen(line -> act.ui.post(() -> {
                        if (ctl == fc && open) {
                            phoneLine(line);
                        }
                    }));
                }
                fc.whenLost(() -> act.ui.post(() -> {
                    if (ctl == fc && open && !paused) {
                        // round 74: brought back now, not at the next touch (which had to wait for it)
                        touchDown(touchLine.ended(android.os.SystemClock.elapsedRealtime()), "the connection to the phone was lost");
                    }
                }));
                if (clipCap) {
                    fc.send("c 1");
                    if (winFocus) {
                        ClipShare.tabletFocus(act, true); // a tablet copy made before the line was up goes now, not at the next focus
                    }
                }
            });
        }, "linkmeter-app-ctl").start();
    }

    private void send(String line) {
        if (paused) {
            return; // round 74: the app is not shown: nothing goes to it (a touch beside the "tap here" words)
        }
        CtlChannel cc = ctl;
        if (cc != null && !cc.isDead() && !gotFrame && !real) {
            // Round 44 (Mica K5): before the first picture of a start (the first one, or a reconnect) the phone has no display for the app
            // yet and drops every touch and key: held (2.5 s at most, whole touches) and sent when the picture comes. Not for an app on the
            // phone's own screen (Novig), whose screen is always there (pre-release R4)
            held.add(line, android.os.SystemClock.elapsedRealtime());
        } else if (cc != null && !cc.isDead()) {
            cc.send(line);
        } else {
            // Round 39 (M7): held, not lost, while the connection comes back; sent in order once it is up (HeldLines keeps only fresh
            // lines and whole touches)
            long now = android.os.SystemClock.elapsedRealtime();
            held.add(line, now);
            touchWantsLine();
            if (touchWaits == 0) {
                touchWaits = now;
            } else if (gotFrame && !touchWaitSaid && !touchLine.told() && now - touchWaits >= HeldLines.MAX_AGE_MS) {
                touchWaitSaid = true; // round 74: touched for a while and nothing went: said as what it is
                Toast.makeText(act, "Touch is still connecting…", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void sendText(String text) {
        String s = TypingFilter.keep(text);
        for (int i = 0; i < s.length(); ) {
            int e = Math.min(s.length(), i + 60);
            if (e < s.length() && Character.isHighSurrogate(s.charAt(e - 1))) {
                e--; // an emoji's two halves stay in one line: the phone's keyboard types each line as a whole
            }
            String part = s.substring(i, e);
            i = e;
            StringBuilder sb = new StringBuilder("t ");
            for (int j = 0; j < part.length(); j++) {
                sb.append(String.format(Locale.US, "%04x", (int) part.charAt(j)));
            }
            send(sb.toString());
        }
    }

    // ------------------------------------------------------------ the keyboard (round 38)

    /**
     * The Type button. It used to flip a flag, so after the keyboard closed itself (Back, or its own "hide" key) the flag still said
     * "open" and the next press closed a keyboard that was not there: it took two or three presses. Now it goes by whether the keyboard
     * is really up (KeyboardWatch; the flag only where the watch has never seen one).
     */
    private void toggleTyping() {
        if (keyboardUp()) {
            closeKeyboard();
        } else {
            boolean changed = fieldWanted ? false : typing.setField(0, 0); // no field asked for: the plain field of the Type button
            openKeyboard(changed);
        }
    }

    /** Whether this tablet's keyboard height is really measured (KeyboardWatch or, round 39, the window's insets). */
    private boolean measured() {
        return insetsWork || (kbWatch != null && kbWatch.works());
    }

    private boolean keyboardUp() {
        if (measured()) {
            return kbHeight > 0;
        }
        return typingOn;
    }

    /** Opens the tablet's keyboard on the typing field, trying again for a moment: one try right after a tap or a panel can come too early. */
    private void openKeyboard(boolean restart) {
        InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        typingOn = true;
        typing.setSuggestions(prefs.keyboardSuggestions());
        typing.setIncognito(prefs.keyboardIncognito());
        if (!typing.hasFocus()) {
            typing.requestFocus();
        } else if (restart) {
            imm.restartInput(typing);
        }
        showTries = 0;
        act.ui.removeCallbacks(showTry);
        act.ui.post(showTry);
        repan();
    }

    private final Runnable showTry = new Runnable() {
        @Override
        public void run() {
            if (!open || !typingOn || typing == null || drawerShowing()) {
                return;
            }
            if (measured() && kbHeight > 0) {
                return; // it is up
            }
            InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (!typing.hasFocus()) {
                typing.requestFocus();
            }
            boolean ok = imm.showSoftInput(typing, 0);
            if (++showTries < 8) {
                act.ui.postDelayed(this, ok ? 200 : 60);
            }
        }
    };

    private void closeKeyboard() {
        act.ui.removeCallbacks(showTry);
        act.ui.removeCallbacks(reopenOnField); // round 44 (Gemini B1)
        InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(typing.getWindowToken(), 0);
        keyboardClosed();
        typing.clearFocus();
    }

    /** The keyboard is down (closed here, by Back, or by itself): the flag follows and the picture goes back down. */
    private void keyboardClosed() {
        typingOn = false;
        act.ui.removeCallbacks(showTry);
        if (caret != null) {
            closedCaret = caret; // round 44 (K4): the field's line, for a tap on it that opens the keyboard again
        }
        caret = null;
        repan();
    }

    /** The keyboard starts again on an empty field (the phone keeps what was typed): after a tap that may have moved the phone's cursor. */
    private void restartTyping() {
        if (typing != null && typing.hasFocus()) {
            InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.restartInput(typing);
        }
    }

    /** KeyboardWatch: the keyboard's height changed. */
    private void keyboardHeight(int px) {
        // pre-release R11: from Android 11 the watch reads the keyboard's inset, which includes the tablet's bar now that it stays shown
        watchKb = Build.VERSION.SDK_INT >= 30 && px > 0 ? Math.max(0, px - navBottom) : px;
        keyboardNow();
    }

    /**
     * Round 39: the window's insets changed. Below Android 11 the bottom inset of this resizing window holds the keyboard; from 11 the
     * keyboard is its own inset type. Called on the main thread.
     */
    private void insetsChanged(WindowInsets ins) {
        int h;
        int minPx = Ui.dp(act, 80);
        if (Build.VERSION.SDK_INT >= 30) {
            h = Math.max(0, ins.getInsets(WindowInsets.Type.ime()).bottom - navBottom); // round 43: the part above the tablet's bar
            if (h < minPx) {
                h = 0;
            }
        } else {
            int bottom = ins.getSystemWindowInsetBottom();
            int orient = act.getResources().getConfiguration().orientation;
            if (orient != insetOrient) {
                insetOrient = orient; // round 40 (Gemini B1): the tablet turned; the bars' inset of the old way round no longer holds
                restingInset = -1;
                insetsWork = false; // pre-release R7: the new baseline may hold an open keyboard: its 0 is not believed until one is seen
            }
            if (restingInset < 0 || bottom < restingInset) {
                restingInset = bottom; // the smallest seen is the inset with no keyboard
            }
            h = RemoteField.fromInsets(bottom, restingInset, minPx);
        }
        if (h > 0) {
            insetsWork = true;
        }
        if (h != insetKb) {
            insetKb = h;
            keyboardNow();
        }
    }

    /** Either source changed: the taller one is the keyboard (a source that cannot see it says 0). */
    private void keyboardNow() {
        int px = Math.max(watchKb, insetKb);
        boolean wasUp = kbHeight > 0;
        kbHeight = px;
        if (drawer != null) {
            drawer.keyboard(px); // round 42: the drawer's last row stays above the keyboard
        }
        if (px > 0 && stage != null && stage.getHeight() > 0) {
            measuredKb[stage.getWidth() > stage.getHeight() ? 1 : 0] = px;
        }
        if (wasUp && px == 0 && measured()) {
            // round 41 (Gemini B4): only when a source that can see the keyboard says it is gone; a source that was just reset (a turn of the
            // tablet) says 0 for a moment too, and that must not end typing while the keyboard is still up
            keyboardClosed();
        } else {
            repan();
        }
    }

    /** A line from the phone's keyboard (RemoteKeyboard) on the touch connection. */
    private final Runnable hideLater = () -> {
        if (!fieldWanted && typingOn) {
            closeKeyboard();
        }
    };

    /**
     * Round 43 (Tj: "sometimes when i press a text field the keyboard pops up, sometimes it doesn't"). Once the tablet's keyboard was
     * closed here (Back, its own hide key) while the phone's field kept its focus, the phone's keyboard stays "shown" on the phone, and a
     * tap on the same field again asks the phone for nothing new: no "show" came, so no keyboard. A tap on that field (near its cursor,
     * or where the tap that opened it was) with the field still wanting a keyboard now opens the tablet's keyboard after a moment, when
     * the phone has not asked by then.
     */
    private final Runnable reopenOnField = this::reopenIfOnField; // a method, not a lambda body: the finals it reads are set by then

    private void reopenIfOnField() {
        if (!open || !fieldWanted || keyboardUp() || drawerShowing() || !prefs.appAutoKeyboard() || vid == null || lastTapY < 0) {
            return;
        }
        int near = Ui.dp(act, 40); // round 44 (K4): was 64 dp, which took in a chat's Send and attach buttons beside a bottom prompt
        int[] line = caret != null ? caret : closedCaret;
        boolean onField;
        if (line != null && appH > 0) {
            int top = RemoteField.toView(line[1], vid.getTop(), vid.getHeight(), appH);
            int bottom = RemoteField.toView(line[2], vid.getTop(), vid.getHeight(), appH);
            int band = Ui.dp(act, 32); // pre-release R3: the caret's own line and a little around it (a field's height), not a whole row of controls
            onField = lastTapY >= top - band && lastTapY <= bottom + band;
        } else {
            onField = fieldTapY >= 0 && Math.abs(lastTapY - fieldTapY) <= near;
        }
        if (onField) {
            openKeyboard(false);
        }
    }

    private void phoneLine(String line) {
        if (PhoneClip.NOTICE.equals(line)) {
            ClipShare.phoneChanged(act); // round 50: the phone's clipboard changed
            return;
        }
        int[] show = RemoteField.parseShow(line);
        if (show != null) {
            fieldWanted = true;
            fieldTapY = lastTapY;
            act.ui.removeCallbacks(reopenOnField);
            act.ui.removeCallbacks(hideLater);
            caret = null;
            closedCaret = null;
            boolean changed = typing.setField(show[0], show[1]);
            if (prefs.appAutoKeyboard() && !drawerShowing()) { // round 42: never over the drawer of apps (its search box has the keyboard)
                if (!typingOn || changed || !keyboardUp()) {
                    openKeyboard(changed);
                }
            }
            repan();
            return;
        }
        if (RemoteField.HIDE.equals(line)) {
            fieldWanted = false;
            closedCaret = null;
            act.ui.removeCallbacks(reopenOnField);
            // a field that hands over to the next one says "let go" and "show" a moment apart: only a "let go" that stays closes the keyboard
            act.ui.removeCallbacks(hideLater);
            act.ui.postDelayed(hideLater, 300);
            return;
        }
        int[] c = RemoteField.parseCaret(line);
        if (c != null) {
            caret = c;
            repan();
        }
    }

    /**
     * Moves the picture up just enough that the place being typed in stays above the keyboard, as a phone app moves its own window: the
     * phone field's cursor when the phone says where it is, else the place last tapped; back down when the keyboard closes. Touches still
     * land where the finger is (the picture moves with its touch area).
     */
    private void repan() {
        if (stage == null || vid == null) {
            return;
        }
        int pan = 0;
        int kb = kbHeight;
        int sw = stage.getWidth(), sh = stage.getHeight();
        stageFullH = Math.max(stageFullH, sh);
        boolean shrunk = stageFullH - sh >= Ui.dp(act, 80);
        if (kb == 0 && typingOn && !measured()) {
            // nothing has measured the keyboard on this tablet yet: a height it measured before in the same way up, else a guess
            // that is taller when held sideways (round 39: 2/5 everywhere left a bottom field under a sideways keyboard)
            kb = RemoteField.guessKeyboard(sw, sh, measuredKb[sw > sh ? 1 : 0]);
        }
        if (shrunk) {
            kb = 0; // the window itself shrank above the keyboard (a tablet that ignores the layout flags): the picture is already clear
        }
        if (kb > 0 && (typingOn || fieldWanted)) {
            int focusBottom = -1;
            if (caret != null && appH > 0) {
                // round 43: the cursor line and the rest of its box under it (a box's padding, a second line), not the line alone
                focusBottom = RemoteField.toView(caret[2], vid.getTop(), vid.getHeight(), appH) + Ui.dp(act, 12);
            } else if (lastTapY >= 0) {
                focusBottom = lastTapY + Ui.dp(act, 24); // the rest of a field that was tapped in its middle
            }
            if (focusBottom >= 0) {
                // round 43 (Tj, Claude Duet): a box at the bottom edge of the app goes up with the whole keyboard, as on the phone
                // round 44 (Mica K6): measured from the picture's own bottom (a letterboxed picture or a bar under it is not the stage's)
                int picBottom = vid.getBottom() > 0 ? vid.getBottom() : sh;
                pan = RemoteField.panBottomAware(focusBottom, sh, kb, Ui.dp(act, 16), RemoteField.bottomZone(picBottom - vid.getTop()), picBottom);
            }
        }
        if (Math.round(-stage.getTranslationY()) != pan) {
            stage.animate().translationY(-pan).setDuration(160).start();
        }
    }

    /**
     * Round 39: the old way to another app (this one closed on the phone, the display and video torn down, the list, a new start). Still
     * used for an app that stays on the phone's own screen, and with a phone older than round 39 (no "launch" in its X-Caps).
     */
    private void restartWithPicker() {
        closeOnPhone = true;
        keepAwake = true; // the next app is being chosen: the phone stays awake between the two (Sleep and Wake would race on the phone)
        dlg.dismiss();
        pick(act, true);
    }

    /**
     * Round 39 (in-stream switching): Home and Recents. The chosen app opens on the display already shown (POST /screen/launch): no new
     * display, no new video, nothing force-stopped, the app shown before stays open behind it so going back finds it as it was.
     */
    private void switchPicker(final boolean recentsOnly) {
        final CtlChannel cc = ctl;
        // round 41 (Gemini B6): also while the first connect is still under way (launchCap not known yet): the old way would force-stop an
        // app that a moment later could have been switched in place
        if (!real && (cc == null || cc.isDead()) && (Boolean.TRUE.equals(launchCap) || (launchCap == null && ctlTrying))) {
            // round 40 (Mica A11, L4 of docs/REVIEW_v0.2.279.md): the touch line is only coming back. This phone switches apps in place, so
            // the old way (close this app and start again) would stop a healthy app: wait for the line instead
            Toast.makeText(act, "The touch line is coming back. Try again in a moment.", Toast.LENGTH_SHORT).show();
            connectCtl();
            return;
        }
        if (real || cc == null || cc.isDead() || !cc.can("launch")) {
            if (recentsOnly && RECENT.others(pkg).isEmpty()) {
                Toast.makeText(act, "No other app was shown yet.", Toast.LENGTH_SHORT).show();
                return;
            }
            restartWithPicker();
            return;
        }
        if (recentsOnly && RECENT.others(pkg).isEmpty()) {
            askTop(() -> { // round 74: the one app of the list may have another in front of it that it opened itself
                if (!open || paused) {
                    return;
                }
                if (RECENT.others(pkg).isEmpty()) {
                    Toast.makeText(act, "No other app was shown yet. Home lists them all.", Toast.LENGTH_SHORT).show(); // round 42 pre-release R5: said as before
                } else {
                    openDrawer(true);
                }
            });
            return;
        }
        openDrawer(recentsOnly);
    }

    /**
     * round 42 Pre-release R8: the drawer closed without a switch (Back, Close, the app shown now). A field of the phone's app that asked for the
     * keyboard while the drawer was open gets it now, as it would have.
     */
    private void drawerClosed() {
        if (open && fieldWanted && prefs.appAutoKeyboard() && !keyboardUp()) {
            openKeyboard(false);
        }
    }

    /** Round 42: whether the drawer of apps is open in this window. */
    private boolean drawerShowing() {
        return drawer != null && drawer.showing();
    }

    /**
     * Round 42 (G2, the icon grid): Home and Recents open the drawer of the phone's apps inside this window, at once with the last list the
     * phone sent, then with the fresh one. The apps opened from the tablet are its top row.
     */
    private void openDrawer(boolean recentsOnly) {
        if (drawer == null || !open) {
            return;
        }
        // round 42 pre-release R2: also a keyboard still on its way up (Type, or the phone asking, a moment ago): its retries would take the focus
        // from the drawer's search box and send the letters to the phone's app
        act.ui.removeCallbacks(showTry);
        act.ui.removeCallbacks(hideLater);
        act.ui.removeCallbacks(reopenOnField); // round 44 (Gemini B1): a tap just before cannot pop the keyboard over the drawer
        if (typingOn || keyboardUp()) {
            closeKeyboard();
        }
        hidePanel();
        final String took = pkg;
        askTop(() -> {
            if (!took.equals(pkg) && drawer != null && drawer.showing() && lastApps != null) {
                drawer.update(AppDrawer.model(lastApps, pkg, RECENT.others(""), prefs.realScreenWords()), lastApps.optInt("ic") == 1);
            }
        });
        String words = prefs.realScreenWords();
        String heading = recentsOnly ? "Recent apps" : "Open on the tablet";
        if (lastApps != null) {
            drawer.set(heading, AppDrawer.model(lastApps, pkg, RECENT.others(""), words), lastApps.optInt("ic") == 1, true);
        } else {
            drawer.set(heading, null, false, true);
        }
        drawer.reveal();
        if (homeAsking) {
            return; // round 41 (Gemini B7): one request for the list at a time
        }
        homeAsking = true;
        Call.runOverHotspot(act, "GET", "/screen/apps", 10000, (ok, text, json) -> {
            homeAsking = false;
            if (!open || drawer == null) {
                return;
            }
            if (!ok || json == null || !json.has("apps")) {
                if (drawer.showing()) {
                    Toast.makeText(act, "The phone did not send its list of apps: " + text, Toast.LENGTH_LONG).show();
                    if (drawer.model() == null) {
                        drawer.hide(); // nothing to show: back to the app (said, never left blank)
                        drawerClosed(); // round 43 (Gemini B1): as every other way the drawer closes (the keyboard, the panel, held keys)
                    }
                }
                return;
            }
            lastApps = json;
            if (drawer.showing()) {
                drawer.update(AppDrawer.model(json, pkg, RECENT.others(""), prefs.realScreenWords()), json.optInt("ic") == 1);
            }
        });
    }

    /** Round 74: the phone has said, since the drawer was opened, that the app this window takes as shown is the one really in front. */
    private boolean topSeen;
    /** The phone's LinkMeter can say which app is in front (X-Caps "top" on the touch line). */
    private boolean phoneKnowsTop;

    /**
     * Round 74 (Tj: "linkmeter thinks a different app is open on screen than the app which is actually open, which makes me not able to
     * actually switch apps"): asks the phone which app is really in front, and this window follows it. An app can open another one, or close
     * itself and leave the one behind it, and nothing tells the tablet. Asked when it matters (the drawer of apps, Last app), one small
     * question, never on a clock. then runs in any case, at the latest after a second and a half; with an older phone at once.
     */
    private void askTop(final Runnable then) {
        topSeen = false;
        CtlChannel cc = ctl;
        phoneKnowsTop |= cc != null && cc.can("top");
        if (real || paused || cc == null || cc.isDead() || !cc.can("top")) {
            then.run();
            return;
        }
        final int sw = switchGen;
        final boolean[] ran = new boolean[1];
        final Runnable once = () -> {
            if (!ran[0]) {
                ran[0] = true;
                then.run();
            }
        };
        act.ui.postDelayed(once, 1500);
        Call.runOverHotspot(act, "GET", "/screen/top", 4000, (ok, text, json) -> {
            String top = ok && json != null ? json.optString("top").replaceAll("[^0-9A-Za-z._]", "") : "";
            if (open && !paused && sw == switchGen && !top.isEmpty() && !ran[0]) { // a switch asked for meanwhile knows better
                topSeen = true;
                if (!top.equals(pkg)) {
                    held.clear();
                    pkg = top;
                    label = json.optString("n").isEmpty() ? labelOf(top) : json.optString("n");
                    RECENT.shown(top, label);
                }
            }
            act.ui.removeCallbacks(once);
            if (open) {
                once.run();
            }
        });
    }

    /** The panel's Last app button: back to the app before the one that is really in front (round 74: asked first). */
    private void lastApp() {
        if (lastAsked) {
            return; // pressed twice: one switch
        }
        lastAsked = true;
        askTop(() -> {
            lastAsked = false;
            toLastApp();
        });
    }

    private boolean lastAsked;

    /**
     * Round 42 (G3 of the v0.2.279 Gemini review, Mica A9/B5): back to the app shown before this one, in place
     * (the same switch as Home's). RecentApps.previous had been written for it in round 39 and never used.
     */
    private void toLastApp() {
        if (!open) {
            return;
        }
        final String[] prev = RECENT.previous(pkg);
        if (prev == null) {
            Toast.makeText(act, "No other app was shown yet. Home lists them all.", Toast.LENGTH_SHORT).show();
            pokePanel();
            return;
        }
        if (RealScreenRules.stays(prev[0], prev[1], prefs.realScreenWords())) {
            hidePanel();
            switchTo(prev[0], prev[1]); // round 42 pre-release R7: an app on the phone's own screen needs neither the touch line nor a new phone
            return;
        }
        final CtlChannel cc = ctl;
        if ((cc == null || cc.isDead()) && (Boolean.TRUE.equals(launchCap) || (launchCap == null && ctlTrying))) {
            Toast.makeText(act, "The touch line is coming back. Try again in a moment.", Toast.LENGTH_SHORT).show();
            connectCtl();
            pokePanel();
            return;
        }
        if (cc == null || cc.isDead() || !cc.can("launch")) {
            // an older phone cannot open an app on the display shown now: Home still gets there (by closing this app and starting again)
            Toast.makeText(act, "Last app needs an up-to-date LinkMeter on the phone. Home still works.", Toast.LENGTH_LONG).show();
            pokePanel();
            return;
        }
        hidePanel();
        switchTo(prev[0], prev[1]);
    }

    /** Round 41 (Gemini B7): the phone's list is being fetched for the drawer. UI thread only. */
    private boolean homeAsking;

    /** Counts the switches asked for (Home, Recents), so an older answer arriving after a newer request is dropped. UI thread only. */
    private int switchGen;
    /** The newest switch the phone said it opened (round 40, R6). UI thread only. */
    private int okGen;

    /** Opens that app on the display shown now; an app that must stay on the phone's own screen gets its own full-screen view instead. */
    private void switchTo(final String newPkg, final String newLabel) {
        if (newPkg == null || newPkg.isEmpty()) {
            return;
        }
        // round 43 (Tj): the app this window takes as shown is opened again too (was: nothing happened). What it takes as shown can be out
        // of date (the app opened another app's screen, or a switch the phone did not see come up in time), and a second "am start" of the
        // app that is really in front only brings it forward as it was (round 44, Mica K1: the phone opens it as the launcher does, so its
        // screen, scroll and draft stay).
        if (RealScreenRules.stays(newPkg, newLabel, prefs.realScreenWords())) {
            // Novig and the like never go on a display of their own: this view ends (the app shown now stays open on the phone, as with a
            // pause) and the chosen app opens on the phone's own screen, exactly as from the list
            keepAwake = true;
            dlg.dismiss();
            // round 40 (L1): the old view's end() runs from its dismiss message; the new view starts after it, so the old end() never
            // undoes what the new show() set (the close owed, the turn of the tablet)
            act.ui.post(() -> new AppStream(act, newPkg, newLabel).show());
            return;
        }
        say("Opening " + newLabel + "…");
        // round 44 (Mica K4): the field of the app before is not this app's: no keyboard from a tap at the same height in the next one
        fieldWanted = false;
        fieldTapY = -1;
        closedCaret = null;
        act.ui.removeCallbacks(reopenOnField);
        final int gen = ++switchGen; // round 40 (Mica A1): two quick switches: only the newest one's answer counts
        Call.runOverHotspot(act, "POST", "/screen/launch?app=" + Http.enc(newPkg) + "&rw=" + Http.enc(prefs.realScreenWords()), 20000, (ok, text, json) -> {
            if (!open) {
                return;
            }
            boolean opened = ok && json != null && json.optBoolean("ok");
            // round 43 (Tj: "it says couldn't load that app even though it is the app actually open"): a failed switch says what the
            // display really shows. When that is the app asked for, it did open (it came up after the phone's last look); when it is
            // another app, this window follows it, so what it takes as shown, Close and Last app match the tablet's screen again.
            String really = json == null ? "" : json.optString("shown").replaceAll("[^0-9A-Za-z._]", "");
            if (!opened && really.equals(newPkg)) {
                opened = true;
            } else if (!opened && !really.isEmpty() && gen > okGen && !really.equals(pkg)) {
                okGen = gen;
                held.clear();
                pkg = really;
                label = labelOf(really);
                RECENT.shown(really, label);
            }
            if (opened && gen > okGen) {
                // pre-release R6: the phone runs switches in the order they came, so the newest one that opened is what the display
                // shows, even when a newer one then failed: that is the app a reconnect asks for and Close closes
                okGen = gen;
                held.clear(); // round 40 (Mica A4): a touch or key held for the app before must not land in this one
                pkg = newPkg;
                label = newLabel;
                RECENT.shown(newPkg, newLabel);
            }
            if (gen != switchGen) {
                return; // an older switch: its words are not shown over the newer one's
            }
            if (opened) {
                unsay();
            } else {
                unsay();
                String why = json != null ? json.optString("err", text) : text;
                Toast.makeText(act, "Could not open " + newLabel + ": " + why, Toast.LENGTH_LONG).show(); // said, never dropped silently
            }
        });
    }

    /** Round 43: an app's name from the phone's list or the recent apps, else its package name. */
    private String labelOf(String p) {
        org.json.JSONArray arr = lastApps == null ? null : lastApps.optJSONArray("apps");
        for (int i = 0; arr != null && i < arr.length(); i++) {
            org.json.JSONObject o = arr.optJSONObject(i);
            if (o != null && p.equals(o.optString("p")) && !o.optString("n").isEmpty()) {
                return o.optString("n");
            }
        }
        for (String[] r : RECENT.others("")) {
            if (r[0].equals(p)) {
                return r[1];
            }
        }
        return p;
    }

    /** The Run app's root: a touch that starts at the right edge is held until EdgeSwipe says what it is. */
    private final class EdgeRoot extends FrameLayout {
        private final java.util.ArrayList<android.view.MotionEvent> held = new java.util.ArrayList<>();
        private final int edgePx;
        private final int openPx;
        private final int slopPx;
        private int mode; // 0 not holding, 1 holding, 2 swiped (eat the rest), 3 passing on
        private float downX;
        private float downY;
        private final Runnable holdOver = () -> {
            if (mode == 1) {
                release();
            }
        };

        EdgeRoot(Context c) {
            super(c);
            edgePx = Ui.dp(c, 22);
            openPx = Ui.dp(c, 28);
            slopPx = Math.max(Ui.dp(c, 8), android.view.ViewConfiguration.get(c).getScaledTouchSlop());
        }

        @Override
        public boolean dispatchTouchEvent(android.view.MotionEvent e) {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) {
                drop();
                mode = 0;
                boolean panelOut = panel != null && panel.getVisibility() == View.VISIBLE;
                // round 42 (Mica A5/B10): only the middle of the edge is held (a tap on an app's top or bottom corner goes straight on),
                // and never while the drawer of apps is open
                if (!panelOut && !drawerShowing() && EdgeSwipe.atEdge(e.getX(), e.getY(), getWidth() - getPaddingRight(), getHeight() - getPaddingBottom(), edgePx) /* pre-release R2: measured from the tablet bar's edge, which sits on the right when the tablet is sideways */) {
                    mode = 1;
                    downX = e.getX();
                    downY = e.getY();
                    held.add(android.view.MotionEvent.obtain(e));
                    postDelayed(holdOver, EdgeSwipe.HOLD_MS);
                    return true;
                }
                return super.dispatchTouchEvent(e);
            }
            if (mode == 2) {
                if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                    mode = 0;
                }
                return true;
            }
            if (mode == 1) {
                if (a == android.view.MotionEvent.ACTION_CANCEL) {
                    removeCallbacks(holdOver);
                    drop();
                    mode = 0;
                    return true;
                }
                if (a == android.view.MotionEvent.ACTION_MOVE) {
                    int r = EdgeSwipe.moved(downX - e.getX(), e.getY() - downY, openPx, slopPx);
                    if (r == EdgeSwipe.SWIPE) {
                        removeCallbacks(holdOver);
                        drop();
                        mode = 2;
                        showPanel();
                        return true;
                    }
                    if (r == EdgeSwipe.WAIT) {
                        held.add(android.view.MotionEvent.obtain(e));
                        return true;
                    }
                }
                // a tap's up, a second finger, a scroll: everything so far goes to the app as it happened, then this one
                release();
                return super.dispatchTouchEvent(e);
            }
            return super.dispatchTouchEvent(e);
        }

        private void release() {
            removeCallbacks(holdOver);
            mode = 3;
            // round 40 (Gemini B5): the press and only the newest held move go on. Every held move sent at once reached the phone in the
            // same millisecond, and the phone read that as a very fast flick (an unwanted fling at the right edge). The held moves are
            // all within the slop, so nothing the app needs is lost.
            for (int i = 0; i < held.size(); i++) {
                android.view.MotionEvent h = held.get(i);
                if (i == 0 || i == held.size() - 1) {
                    super.dispatchTouchEvent(h);
                }
                h.recycle();
            }
            held.clear();
        }

        @Override
        protected void onDetachedFromWindow() {
            // round 40 (Gemini B5): the view closed mid-hold: no late release into a closed view, and the held copies are let go
            removeCallbacks(holdOver);
            drop();
            mode = 0;
            super.onDetachedFromWindow();
        }

        private void drop() {
            for (android.view.MotionEvent h : held) {
                h.recycle();
            }
            held.clear();
        }
    }

    // ------------------------------------------------------------ the control panel that slides in from the edge

    private final Runnable hidePanelLater = this::hidePanel;

    private void showPanel() {
        if (panel == null) {
            return;
        }
        somebodyIsHere();
        fitPanel();
        panel.setVisibility(View.VISIBLE);
        panel.setTranslationX(panel.getLayoutParams().width > 0 ? panel.getLayoutParams().width : Ui.dp(act, 64));
        panel.animate().translationX(0).setDuration(140).start();
        pokePanel();
    }

    /**
     * Round 42 (L9 of docs/REVIEW_v0.2.279.md, Mica B10): the panel's buttons in one column when they fit the height at full size, in two
     * when the tablet is held sideways (they were squeezed to about 60 px each, with labels running over), the panel as wide as its columns.
     */
    private void fitPanel() {
        if (panel == null || bar == null) {
            return;
        }
        View root = (View) panel.getParent();
        int h = root == null ? 0 : root.getHeight();
        int n = 0;
        for (int i = 0; i < bar.getChildCount(); i++) {
            if (bar.getChildAt(i).getVisibility() != View.GONE) {
                n++;
            }
        }
        int cols = PanelFit.columns(n, Ui.dp(act, 56), h, 2);
        bar.setColumns(cols);
        int want = cols * Ui.dp(act, 64);
        ViewGroup.LayoutParams lp = panel.getLayoutParams();
        if (lp != null && lp.width != want) {
            lp.width = want;
            panel.setLayoutParams(lp);
        }
    }

    /** Keeps the panel out for a few more seconds after a press. */
    private void pokePanel() {
        act.ui.removeCallbacks(hidePanelLater);
        act.ui.postDelayed(hidePanelLater, 5000);
    }

    private void hidePanel() {
        act.ui.removeCallbacks(hidePanelLater);
        if (panel == null || panel.getVisibility() != View.VISIBLE) {
            return;
        }
        panel.animate().translationX(Math.max(panel.getWidth(), panel.getLayoutParams().width)).setDuration(140)
                .withEndAction(() -> panel.setVisibility(View.GONE)).start();
    }

    /** Tells what the phone did with "black screen" and "panel off" (they work only on some phones, so say it when one does not). */
    private void reportDark() {
        if (!open) {
            return;
        }
        Call.runOverHotspot(act, "GET", "/screen/appdark", 15000, (ok, text, json) -> {
            String s = json == null ? "" : json.optString("s");
            if (!s.isEmpty()) {
                Toast.makeText(act, "Phone: " + s, Toast.LENGTH_LONG).show();
            } else if (!ok) {
                Toast.makeText(act, "The phone did not answer about its screen: " + text, Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Puts the phone's own screen back now (closes the black screen, switches the panel on); the app keeps running. */
    private void phoneScreenOn() {
        Call.runOverHotspot(act, "GET", "/screen/appdark?restore=1", 30000, (ok, text, json) -> {
            Toast.makeText(act, ok ? "The phone's screen is back on." : "The phone's screen did not come back: " + text, Toast.LENGTH_LONG).show();
        });
    }

    // ------------------------------------------------------------ leaving, and saving the batteries

    /** The tablet's screen went elsewhere (Home, another app, the screen turning off): the video would only waste both batteries. */
    private final Runnable autoPause = this::pauseDue;

    /** This window's own "Copy and paste" list: it takes the focus as another app would, but nobody has left (main thread only). */
    private android.app.AlertDialog ownMenu;

    private boolean ownMenuShows() {
        return ownMenu != null && ownMenu.isShowing();
    }

    /**
     * Half a minute without the focus. While this window's own list is open and LinkMeter is in front, the user is still here: looked at again
     * half a minute later, because this window hears nothing when Home is pressed over the list.
     */
    private void pauseDue() {
        if (ownMenuShows()) {
            if (act.inFront()) {
                schedulePause();
                return;
            }
            leftSince = true;
        }
        pauseNow();
    }

    /**
     * The picture, the sound and the touch line end. Round 74: the app stays on the phone exactly as it is (HeldApp there) for
     * HoldRules.KEEP_S, counted from when the picture stopped, and then closes by itself; the words say until when.
     */
    private void pauseNow() {
        if (!open || paused) {
            return;
        }
        paused = true;
        if (drawerShowing()) {
            drawer.hide(); // it lies over the card that says "paused". Not drawerClosed(): that may open the keyboard again
        }
        act.ui.removeCallbacks(reopenOnField);
        act.ui.removeCallbacks(ctlRetry);
        stopVideo();
        stopSound();
        CtlChannel cc = ctl;
        ctl = null;
        if (cc != null) {
            cc.close();
        }
        held.clear();
        sleepPhoneWhileAway();
        keepScreenOn(false); // round 57 review R1: a paused window must not hold the tablet's screen on for ever
        if (pauseBtn != null) {
            pauseBtn.set(Icons.Kind.PLAY, "Continue");
            pauseBtn.setActive(true);
        }
        msg.setOnClickListener(null);
        sayPaused();
    }

    /** What the paused window says; when the phone's time is over it says that (looked at again then, if this window is still here). */
    private void sayPaused() {
        act.ui.removeCallbacks(pausedWords);
        if (!real && (!phoneHolds || stoppedAt == 0)) {
            say("Paused to save the batteries.\nTap here to continue " + label + "."); // an older phone, which keeps nothing
            msg.setOnClickListener(v -> {
                somebodyIsHere();
                goOn();
            });
            return;
        }
        unsay();
        pausedCard.setVisibility(View.VISIBLE);
        pausedGo.setText("Continue");
        pausedTitle.setText(label + " is paused");
        if (real) {
            pausedText.setText("It stays open on the phone's own screen.");
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (HoldRules.expired(stoppedAt, now)) {
            pausedTitle.setText(label + " was closed");
            pausedText.setText("Nobody came back to it for " + HoldRules.KEEP_S / 60 + " minutes, so it was closed on the phone to save its battery.");
            pausedGo.setText("Open it again");
            return;
        }
        long left = stoppedAt + HoldRules.KEEP_S * 1000L - now;
        String until = android.text.format.DateFormat.getTimeFormat(act).format(new java.util.Date(System.currentTimeMillis() + left));
        pausedText.setText("It waits on the phone exactly as it is until " + until + ", then it closes by itself.");
        act.ui.postDelayed(pausedWords, left + 200);
    }

    private final Runnable pausedWords = () -> {
        if (open && paused) {
            sayPaused();
        }
    };

    /** The Pause button of the side panel; while the app is paused the same button goes on. */
    private void pauseByHand() {
        if (goOnFirst()) {
            return;
        }
        if (!real && !phoneHolds) {
            // never a pause that would lose the app: before the first picture nothing is known yet; after it, the phone's LinkMeter is too old
            Toast.makeText(act, gotFrame ? "The phone needs the newest LinkMeter before it can keep an app waiting. Update it on the phone first."
                    : "Wait until " + label + " is shown.", Toast.LENGTH_LONG).show();
            return;
        }
        if (typingOn || keyboardUp()) {
            closeKeyboard();
        }
        cancelPause();
        leftSince = false; // pressed by somebody who is here: it stays paused until they tap, or leave and come back
        pauseNow();
    }

    /** A button that needs the app: a paused one goes on first (true: it does now, and the button does nothing else). */
    private boolean goOnFirst() {
        if (!paused) {
            return false;
        }
        hidePanel();
        goOn();
        return true;
    }

    /** The pause ends: the picture is asked for again. The phone shows the app that waited, or opens it anew when its time was over. */
    private void goOn() {
        if (!open || !paused) {
            return;
        }
        act.ui.removeCallbacks(pausedWords);
        msg.setOnClickListener(null);
        pausedCard.setVisibility(View.GONE);
        paused = false;
        started = false;
        failures = 0;
        retry.reset(); // a start of its own: a phone that refuses says why at once
        touchLine.reset();
        touchWaits = 0;
        touchWaitSaid = false;
        if (pauseBtn != null) {
            pauseBtn.set(Icons.Kind.PAUSE, "Pause");
            pauseBtn.setActive(false);
        }
        keepScreenOn(true);
        say("Going back to " + label + "…"); // at once, also when the picture's place on the screen is only being made again
        maybeStart();
    }

    /**
     * Round 74: the user is back at this window. A paused app goes on by itself, with no tap, while the phone still has it as it was (or it
     * is on the phone's own screen); one that was closed meanwhile says so and waits for a tap.
     */
    private void cameBack() {
        if (!open || !paused || !winFocus || !screenIsOn() || !(phoneHolds || real)) {
            return;
        }
        // an app on the phone's own screen waits for nobody's clock: it is simply still there
        int d = real ? (leftSince ? HoldRules.GO_ON : HoldRules.STAY)
                : HoldRules.back(leftSince, stoppedAt, android.os.SystemClock.elapsedRealtime());
        if (d == HoldRules.GO_ON) {
            goOn();
        } else if (d == HoldRules.OVER) {
            sayPaused();
        }
    }

    /** Round 50: this window has the focus now (the tablet may read its own clipboard only then). */
    private boolean winFocus;

    /**
     * Round 74 review 2: the tablet's screen went off, and since it came on again nobody has touched it. On a tablet without a lock screen a
     * charger plugged in lights it with this window still in front, and the app goes on by itself then: the tablet may time out as usual until
     * somebody is really there. A lock screen that was opened is somebody.
     */
    private boolean nobodyYet;
    private boolean cameOnLocked;

    private void somebodyIsHere() {
        if (!nobodyYet) {
            return;
        }
        nobodyYet = false;
        if (open && !paused && video != null) {
            keepScreenOn(true);
        }
    }

    private boolean tabletLocked() {
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) act.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Round 57 review R1: the window keeps the tablet's screen on while the app plays, not while it is paused or has given up. */
    private void keepScreenOn(boolean on) {
        if (on && nobodyYet) {
            return; // it stays as it is until the first touch (somebodyIsHere)
        }
        Dialog d = dlg;
        Window w = d == null ? null : d.getWindow();
        if (w == null) {
            return;
        }
        if (on) {
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    /**
     * Round 57 review R4/R5 (audit C1, T4): the pause half a minute after the tablet's screen went elsewhere is an alarm that wakes the tablet,
     * not a Handler delay: a Handler does not count the time the tablet sleeps, so with the screen off and a still app (no sound) the pause and
     * the phone's sleep order could come hours late. A pause already on its way keeps its time (the screen going off after a focus loss does not
     * push it back). Main thread only.
     */
    private boolean pauseSet;
    private final android.app.AlarmManager.OnAlarmListener pauseAlarm = () -> {
        pauseSet = false;
        autoPause.run();
    };

    private void schedulePause() {
        if (pauseSet || paused) {
            return;
        }
        try {
            android.app.AlarmManager am = (android.app.AlarmManager) act.getSystemService(Context.ALARM_SERVICE);
            am.set(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + ScreenPace.RUN_AWAY_MS,
                    "linkmeter:run-app-pause", pauseAlarm, act.ui);
            pauseSet = true;
        } catch (RuntimeException e) {
            act.ui.removeCallbacks(autoPause);
            act.ui.postDelayed(autoPause, ScreenPace.RUN_AWAY_MS); // no alarm: the old way (awake time only)
        }
    }

    private void cancelPause() {
        act.ui.removeCallbacks(autoPause);
        if (!pauseSet) {
            return;
        }
        pauseSet = false;
        try {
            ((android.app.AlarmManager) act.getSystemService(Context.ALARM_SERVICE)).cancel(pauseAlarm);
        } catch (RuntimeException ignored) {
            // it had gone off
        }
    }

    /**
     * Round 55 (T6, {@link ScreenPace#runScreenStep}): the tablet's screen going off is a reason of its own to pause, half a minute later, as the
     * focus going elsewhere is; with no lock screen Android may leave the focus where it was, and the sound and the touch line went on all night.
     * Registered while the window is open.
     */
    private final android.content.BroadcastReceiver screenWatch = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context c, android.content.Intent i) {
            if (!open) {
                return;
            }
            int step = ScreenPace.runScreenStep(android.content.Intent.ACTION_SCREEN_ON.equals(i.getAction()), winFocus, paused);
            if (step == ScreenPace.RUN_PAUSE_LATER) {
                schedulePause(); // review R4: a pause already due (focus lost first) keeps its time
            } else if (step == ScreenPace.RUN_STAY) {
                cancelPause(); // back within the half minute, and the window still has the focus: it goes on
            }
            if (android.content.Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                leftSince = true;
                nobodyYet = true;
                cameOnLocked = false;
            } else {
                cameOnLocked = tabletLocked();
                cameBack(); // a tablet with no lock screen may leave the focus here: nothing else tells of the return
            }
        }
    };
    private boolean screenWatchOn;

    private void watchScreen(boolean on) {
        if (on == screenWatchOn) {
            return;
        }
        try {
            if (on) {
                android.content.IntentFilter f = new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF);
                f.addAction(android.content.Intent.ACTION_SCREEN_ON);
                act.registerReceiver(screenWatch, f);
            } else {
                act.unregisterReceiver(screenWatch);
            }
            screenWatchOn = on;
        } catch (RuntimeException e) {
            screenWatchOn = false; // the focus still pauses it, as before round 55
        }
    }

    private void focus(boolean has) {
        winFocus = has;
        if (!open) {
            return;
        }
        if (has) {
            if (screenIsOn()) {
                cancelPause(); // back in front with the screen on: it goes on (a pause due because the screen is off stays: review R4)
            }
            immersive();
            CtlChannel cc = ctl;
            // round 50: a copy made in a tablet app while this was in the background goes to the phone's clipboard now
            ClipShare.tabletFocus(act, cc != null && !cc.isDead() && cc.can("clip"));
            if (cameOnLocked && !tabletLocked()) {
                somebodyIsHere(); // the lock screen was opened
            }
            cameBack();
        } else {
            if (!ownMenuShows() || !act.inFront()) {
                leftSince = true;
            }
            if (!paused) {
                schedulePause();
            }
        }
    }

    private boolean screenIsOn() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) act.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Round 57 review R3: the Run app window that is open now (main thread), so a MainActivity that is destroyed can end it. */
    private static AppStream OPEN_NOW;

    /**
     * Round 57 review R3: MainActivity is going (a configuration change it does not handle, e.g. another text size, or the system ending
     * it): end a Run app window of that activity, as closing it would (sound, touch line, the phone it woke), instead of leaving them running.
     */
    static void activityGone(MainActivity a) {
        AppStream s = OPEN_NOW;
        if (s == null || s.act != a) {
            return;
        }
        Dialog d = s.dlg;
        try {
            if (d != null && d.isShowing()) {
                d.dismiss(); // its dismiss listener runs end()
            }
        } catch (RuntimeException ignored) {
            // the window is already gone
        }
        if (s.open) {
            s.end();
        }
    }

    private void end() {
        boolean wasOpen = open;
        open = false;
        if (OPEN_NOW == this) {
            OPEN_NOW = null;
        }
        watchScreen(false);
        act.ui.removeCallbacks(statsTick);
        if (orientBefore != Integer.MIN_VALUE) {
            act.setRequestedOrientation(orientBefore); // the tablet turns freely again, as it did before the app
            orientBefore = Integer.MIN_VALUE;
        }
        final boolean done = closeOnPhone && !keepAwake; // Close app was pressed (round 61), not "another app"
        if (wasOpen && onCloseHook != null) {
            if (keepAwake) {
                closeOwed = true; // the next app is being chosen: the Screen tab must not start its own video of the phone behind the list
            } else {
                onCloseHook.closed(done);
            }
        }
        cancelPause();
        if (ownMenuShows()) {
            ownMenu.dismiss();
        }
        ownMenu = null;
        act.ui.removeCallbacks(reopenOnField); // round 44 (Gemini B1)
        stopVideo();
        stopSound();
        CtlChannel cc = ctl;
        ctl = null;
        if (cc != null) {
            cc.close();
        }
        InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (typing != null) {
            imm.hideSoftInputFromWindow(typing.getWindowToken(), 0);
        }
        act.ui.removeCallbacks(showTry);
        act.ui.removeCallbacks(hideLater);
        if (kbWatch != null) {
            kbWatch.stop();
            kbWatch = null;
        }
        act.ui.removeCallbacks(hidePanelLater);
        act.ui.removeCallbacks(ctlRetry);
        act.ui.removeCallbacks(pausedWords);
        act.ui.removeCallbacks(sleepOver);
        if (closeOnPhone) {
            // "Close app" closes it on the phone too (its process is stopped; a paused or dropped picture leaves it alone). end=1 (round 74):
            // nor does its display wait for this window
            RECENT.closed(pkg); // round 40 (Gemini B4, Mica A9): a closed app leaves Recents
            Call.runOverHotspot(act, "POST", "/screen/appclose?app=" + Http.enc(pkg) + "&end=1", 10000, (ok, text, json) -> {
                if (!ok) {
                    Toast.makeText(act, "The app could not be closed on the phone: " + text, Toast.LENGTH_LONG).show();
                }
            });
        }
        boolean sleepIt = PhonePower.sleepAfterApp(done, keepAwake, wokeIt, prefs.sleepOnLeave());
        if (!keepAwake) {
            wokeIt = false;
            PICK_GEN.incrementAndGet(); // a wake still on its way from the list that opened this app must not undo the sleep
        }
        if (wasOpen && sleepIt && done) {
            // Round 61 (Tj): Close app also switches the phone's screen off, whoever woke it, and whether or not the app could be closed. It is
            // the Sleep button's own order (over Bluetooth when the hotspot is lost); a phone that does not follow is said, not hidden.
            turningOff = true;
            Call.run(act, "POST", PhonePower.sleep(RUN, PICK_GEN.get()), 30000, (ok, text, json) -> {
                turningOff = false;
                if (!ok) {
                    Toast.makeText(act, "The phone's screen did not turn off: " + text, Toast.LENGTH_LONG).show();
                }
            });
        } else if (wasOpen && sleepIt) {
            // The phone was asleep, was woken (and unlocked with its saved PIN) for this app, and nothing needs its screen now, so it goes back to
            // sleep at once: the same Sleep as the Screen tab sends when it is left (its option "Turn the phone's screen off when I leave").
            // Without this the phone waited for its own screen timeout, lit or held, after every app.
            Call.runOverHotspot(act, "POST", PhonePower.sleep(RUN, PICK_GEN.get()), 15000, (ok, text, json) -> {
                // nothing to show: a phone that cannot sleep now still times out by itself
            });
        }
    }

    /** The phone was woken for an app that will not be shown (the list was cancelled or never came): it goes back to sleep, if this tablet woke it. */
    private static void sleepIfWoken(MainActivity act) {
        PICK_GEN.incrementAndGet(); // steps of this pick that have not finished (the look at the screen, the PIN, the wake) now do nothing
        boolean sleepIt = wokeIt;
        wokeIt = false;
        if (sleepIt && new ScreenPrefs(act).sleepOnLeave()) {
            Call.runOverHotspot(act, "POST", PhonePower.sleep(RUN, PICK_GEN.get()), 15000, (ok, text, json) -> {
                // nothing to show: a phone that cannot sleep now still times out by itself
            });
        }
    }

    /** The list ended without an app (Cancel, back, a list that did not come): the phone goes back to sleep and the Screen tab, if it was paused for the app before, goes on. */
    private static void pickEnded(MainActivity act) {
        sleepIfWoken(act);
        payOwed();
    }

    /** Tells the tab that was paused for an app that the app is gone, if it has not been told yet ({@link #closeOwed}). UI thread only. */
    private static void payOwed() {
        if (closeOwed) {
            closeOwed = false;
            OnClose r = onCloseHook;
            if (r != null) {
                r.closed(false);
            }
        }
    }

    /**
     * The tablet has been away from the app for half a minute: the picture, the sound and the touch line are stopped, and nobody is looking at
     * the phone's screen either, so a phone this tablet woke goes to sleep now. "Tap here to continue" starts the app again, which wakes and
     * unlocks the phone as the first time. wokeIt stays set: the end of the app is what clears it.
     */
    private void sleepPhoneWhileAway() {
        if (wokeIt && prefs.sleepOnLeave()) {
            // a number of its own, like every other Sleep (end, sleepIfWoken): with the number of the Wake before it, the phone could
            // not tell that this Sleep came after that Wake (PowerOrder compares "lower than")
            int g = PICK_GEN.incrementAndGet();
            // round 74: a user who comes back right now waits for this order's answer (4 s at most): a Sleep that arrived after the new start
            // would switch the phone off under it
            sleepOnWay = true;
            act.ui.removeCallbacks(sleepOver);
            act.ui.postDelayed(sleepOver, 4000);
            Call.runOverHotspot(act, "POST", PhonePower.sleep(RUN, g), 15000, (ok, text, json) -> sleepOver.run());
        }
    }

    /** The phone was told to sleep because this window paused, and has not answered yet. */
    private boolean sleepOnWay;
    private final Runnable sleepOver = this::sleepAnswered;

    private void sleepAnswered() {
        if (sleepOnWay) {
            sleepOnWay = false;
            act.ui.removeCallbacks(sleepOver);
            maybeStart(); // only if the pause has ended meanwhile
        }
    }
}
