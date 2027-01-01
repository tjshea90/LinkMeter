package com.tj.linkmeter;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * See and control the phone's screen from the tablet.
 *
 * Layout (see RemoteLayout): the picture in the middle and a column of buttons on each side, never over
 * the picture. Typing opens the tablet's keyboard without shrinking the picture. The options (picture quality,
 * bitrate, decoder, what the phone does while you use this) are in the Options panel.
 *
 * Video mode: the phone's hardware encoder streams H.264 and this tablet's hardware decoder shows it. When
 * the phone's screen stops changing, a sharp still picture is shown, so a still screen never depends on
 * the decoder letting go of its last pictures. Pictures mode: a small JPEG of the screen, one after
 * another. Touches travel over one long connection as they happen; if that cannot start, taps and swipes
 * are sent one at a time instead. Nothing runs unless this tab is open.
 */
final class ScreenTab extends Tab {
    private static final int BAR_BG = Ui.BG;
    private static final int STILL_IDLE_MS = 450;

    private ScreenPrefs prefs;

    // views
    private LinearLayout root;
    private LinearLayout header;
    private TextView status;
    private Button modeChip;
    private Button qualChip;
    private RemoteLayout remote;
    private FrameLayout stage;
    private PhoneScreenView pics;
    private AspectSurfaceView vid;
    private PhoneScreenView still;
    private TextView note;
    private TypingView typingView;
    private FrameLayout overlay;
    private FrameLayout rightBar;
    private BarColumn rightNormal;
    private BarColumn rightTyping;
    private BarButton keysBtn;
    private BarButton powerBtn;
    private BarButton unlockBtn;
    private BarButton fullBtn;
    private TextView hud;
    private AdvancedPanel advanced;

    // state
    private boolean shown;
    private boolean surfaceReady;
    private boolean fullscreen;
    private boolean typing;
    private boolean fellBack;
    private boolean tuneOff;
    private boolean woke;
    private boolean waitingForScreen;
    private int mode;
    private boolean phoneOn = true;
    /**
     * When this tab is at rest (ScreenPace) it lets the tablet sleep and asks the phone only every 15 s. offSince is when the
     * phone's screen was first seen off (0 while it is on), lastActivity the later of the last touch and the moment the phone's
     * screen last came on (or the tab was shown). resting is the last decision.
     */
    private long offSince;
    private long lastActivity;
    /** When the phone was first not heard from (a state question failed); 0 while it answers. At rest after two minutes of that too. */
    private long silentSince;
    /** Volatile since round 55 (T3): the pictures loop reads it on its own thread to pace a phone whose screen is off. */
    private volatile boolean resting;
    /** What the activity was last told about holding the tablet awake. */
    private boolean heldAwake;
    /** Counts the times the tab was shown or hidden, so a question still on its way from before cannot start a second chain of questions. */
    private int pollGen;
    /** The rules for the Sleep / Wake button and for believing answers about the phone's screen (tested offline). */
    private final PhonePower power = new PhonePower();
    /** When Sleep was last confirmed: a touch just after it must not wake the phone again. */
    private long sleptAt;
    /** The phone's display state from its last answer: 1 off, 2 on, 3 doze (Always-On Display), 0 unknown. */
    private int phoneDisplay;
    /** What the phone said it did the last time it was told to sleep or wake (for the Information box). */
    private String lastPowerText = "";
    /** The phone's own "awake" answer to the last state check (null: none yet), apart from what the buttons show. */
    private Boolean lastPollAwake;
    /** Solid black over the picture while the phone's screen is off, so the last frame cannot look like a live screen. */
    private View cover;
    private boolean phoneLocked;
    /** The phone's app version from its last answer: null = it has not answered yet, "" = an older phone that does not say. */
    private String phoneVersion;
    private int failures;
    /** Round 44 (Mica F12): this visit's reconnects and returns from pictures, for the Information box. */
    private int retryCount;
    private int returnCount;
    /** Round 43: when to try a video again, and when to show pictures for a while (VideoRetry). */
    private final VideoRetry retry = new VideoRetry();
    /** Round 43: the fall to pictures was for a reason that can pass (a weak link, a busy phone): video is tried again by itself. */
    private boolean softFall;
    private String statusMsg = "Connecting…";
    private String profileText = "";
    private String diagText = "";
    private String lastError = "";
    /** Which video engine the phone said it used (the X-Engine header), for the Information box. */
    private String engineText = "";
    /** What the phone said about switching its panel off for this video ("" = not asked / not used). */
    private String panelText = "";
    private boolean panelAsked;
    private String ctlText = "not connected yet";
    private int fps;
    private int kbps;
    private int peak;
    /** Times this visit that the video arrived damaged (a picture was cut) and was restarted from a keyframe. */
    private int resyncs;
    private int damageStreak;
    private long lastDamageAt;
    private boolean quickResync;

    // video
    private VideoStream video;
    private volatile int videoGen;
    private boolean gotFrame;
    private volatile int fed;
    private volatile long lastPacketAt;
    private volatile int packetSeq;
    private volatile boolean stillVisible;
    private volatile long stillHideAt;
    private volatile int stillShownSeq;
    private int stillSeq = -1;
    private boolean stillBusy;
    /** Battery audit 2026-12-21 (B-01): sharp stills fetched this visit (Information box), for the "is it worth it" A/B. */
    private int stillsFetched;
    /**
     * Battery audit 2026-12-21 (B-06): true while the still tick is not rearmed because nothing it looks at can change before the next
     * video picture; {@link #onPacket} (a new picture) wakes it. Was a 400 ms repost for as long as the tab was shown.
     */
    private volatile boolean stillParked;

    // pictures
    private HandlerThread worker;
    private volatile Handler bg;
    private volatile boolean polling;

    // touch and keys
    private CtlChannel ctl;
    private boolean ctlTrying;
    /** Round 74: when the touch line is tried again, and when it is worth a word that it is not there. */
    private final TouchLineRules touchLine = new TouchLineRules();
    private final Runnable ctlAgain = this::openCtlAgain;
    private boolean gestureOnCtl;
    private boolean swallow;
    private int fbX;
    private int fbY;
    private long fbT;
    private final StringBuilder pendingText = new StringBuilder();

    ScreenTab(MainActivity a) {
        super(a);
    }

    @Override
    String title() {
        return SCREEN;
    }

    @Override
    Icons.Kind icon() {
        return Icons.Kind.SCREEN;
    }

    // ------------------------------------------------------------ layout

    @Override
    View build() {
        prefs = new ScreenPrefs(act);
        mode = prefs.mode();
        fellBack = false;
        tuneOff = false;
        resyncs = 0;
        stillsFetched = 0;
        damageStreak = 0;
        quickResync = false;
        surfaceReady = false;
        fullscreen = false;
        typing = false;
        waitingForScreen = false;
        failures = 0;
        retry.reset();
        softFall = false;
        act.ui.removeCallbacks(tryVideoAgain);
        advanced = null;

        // ---- the picture
        stage = new FrameLayout(act);
        stage.setBackgroundColor(0xFF000000);
        pics = new PhoneScreenView(act);
        pics.setListener(this::touch);
        vid = new AspectSurfaceView(act);
        vid.setListener(this::touch);
        vid.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder h) {
                surfaceReady = true;
                if (shown && mode == 0 && video == null) {
                    startVideo();
                }
            }

            @Override
            public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {}

            @Override
            public void surfaceDestroyed(SurfaceHolder h) {
                surfaceReady = false;
                stopVideo();
            }
        });
        still = new PhoneScreenView(act);
        still.setListener(this::touch);
        still.setVisibility(View.GONE);
        cover = new View(act);
        cover.setBackgroundColor(0xFF000000);
        cover.setVisibility(View.GONE); // not clickable, so a tap on it still reaches the picture below (tap to wake)
        note = Ui.text(act, "", 15, Ui.FG, false);
        note.setGravity(Gravity.CENTER);
        note.setBackgroundColor(0xB0000000);
        note.setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 10));
        note.setVisibility(View.GONE);
        typingView = new TypingView(act);
        typingView.setListener(new TypingView.Listener() {
            @Override
            public void text(String s) {
                sendText(s);
            }

            @Override
            public void key(int keyCode) {
                sendKey(keyCode);
            }

            @Override
            public void blocked() {
                blockedNote();
            }
        });
        overlay = new FrameLayout(act);
        overlay.setBackgroundColor(0xB0000000);
        overlay.setClickable(true);
        overlay.setVisibility(View.GONE);

        stage.addView(pics, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stage.addView(vid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        stage.addView(still, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stage.addView(cover, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stage.addView(note, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        stage.addView(typingView, new FrameLayout.LayoutParams(1, 1));
        stage.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- the side bars
        int item = Ui.dp(act, 56);
        BarColumn leftCol = new BarColumn(act, item);
        leftCol.addView(new BarButton(act, Icons.Kind.RECENTS, "Apps", v -> sendKey(187)));
        leftCol.addView(new BarButton(act, Icons.Kind.HOME, "Home", v -> sendKey(3)));
        leftCol.addView(new BarButton(act, Icons.Kind.BACK, "Back", v -> sendKey(4)));
        leftCol.addView(new BarButton(act, Icons.Kind.VOL_UP, "", v -> sendKey(24)).describe("Volume up"));
        leftCol.addView(new BarButton(act, Icons.Kind.VOL_DOWN, "", v -> sendKey(25)).describe("Volume down"));
        // round 62: a screenshot of the phone, saved on the phone (on the side of the phone's own keys, as on a phone)
        leftCol.addView(new BarButton(act, Icons.Kind.SCREENSHOT, "Screenshot", v -> ShotButton.press(act, (BarButton) v, false)));
        hud = Ui.text(act, "", 9, Ui.DIM, false);
        hud.setGravity(Gravity.CENTER);
        FrameLayout leftBar = new FrameLayout(act);
        leftBar.setBackgroundColor(BAR_BG);
        leftBar.addView(leftCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        leftBar.addView(hud, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        rightNormal = new BarColumn(act, item);
        keysBtn = new BarButton(act, Icons.Kind.KEYBOARD, "Type", v -> toggleTyping());
        powerBtn = new BarButton(act, Icons.Kind.POWER, "Sleep", v -> togglePower());
        unlockBtn = new BarButton(act, Icons.Kind.LOCK, "Unlock", v -> showPin());
        fullBtn = new BarButton(act, Icons.Kind.FULL, "Full", v -> toggleFullscreen());
        rightNormal.addView(keysBtn);
        rightNormal.addView(new BarButton(act, Icons.Kind.PHONE, "Run app", v -> AppStream.pick(act, this::pauseForApp, this::resumeAfterApp)));
        rightNormal.addView(new BarButton(act, Icons.Kind.PAPERCLIP, "Attach", v -> AttachDialog.show(act)));
        rightNormal.addView(powerBtn);
        rightNormal.addView(unlockBtn);
        rightNormal.addView(new BarButton(act, Icons.Kind.SLIDERS, "Options", v -> showAdvanced()));
        rightNormal.addView(fullBtn);

        rightTyping = new BarColumn(act, item);
        rightTyping.addView(new BarButton(act, Icons.Kind.CLOSE, "Done", v -> endTyping()));
        rightTyping.addView(new BarButton(act, Icons.Kind.ENTER, "", v -> sendKey(66)).describe("Enter"));
        rightTyping.addView(new BarButton(act, Icons.Kind.BACKSPACE, "", v -> sendKey(67)).describe("Backspace"));
        rightTyping.addView(new BarButton(act, Icons.Kind.TAB, "", v -> sendKey(61)).describe("Tab"));
        rightTyping.addView(new BarButton(act, Icons.Kind.LEFT, "", v -> sendKey(21)).describe("Left"));
        rightTyping.addView(new BarButton(act, Icons.Kind.UP, "", v -> sendKey(19)).describe("Up"));
        rightTyping.addView(new BarButton(act, Icons.Kind.DOWN, "", v -> sendKey(20)).describe("Down"));
        rightTyping.addView(new BarButton(act, Icons.Kind.RIGHT, "", v -> sendKey(22)).describe("Right"));
        rightBar = new FrameLayout(act);
        rightBar.setBackgroundColor(BAR_BG);
        rightBar.addView(rightNormal, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        remote = new RemoteLayout(act, stage, leftBar, rightBar);
        remote.setKeyboardListener(this::endTyping);

        // ---- the header (hidden in full screen and while typing)
        header = new LinearLayout(act);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(act, 8), Ui.dp(act, 4), Ui.dp(act, 8), Ui.dp(act, 4));
        modeChip = chip(v -> cycleMode());
        qualChip = chip(v -> cycleQuality());
        status = Ui.text(act, statusMsg, 11, Ui.DIM, false);
        status.setMaxLines(2);
        header.addView(modeChip);
        header.addView(qualChip);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sp.leftMargin = Ui.dp(act, 8);
        header.addView(status, sp);

        root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.addView(header);
        root.addView(remote, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        paintChips();
        return root;
    }

    private Button chip(View.OnClickListener l) {
        Button b = Ui.button(act, "", l);
        b.setTextSize(11);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(Ui.dp(act, 10), Ui.dp(act, 6), Ui.dp(act, 10), Ui.dp(act, 6));
        return b;
    }

    private void paintChips() {
        if (modeChip != null) {
            modeChip.setText(mode == 0 ? "Live video" : "Still pictures");
            qualChip.setText(ScreenPrefs.PRESETS[prefs.preset()]);
        }
    }

    private void cycleMode() {
        mode = 1 - mode;
        prefs.setMode(mode);
        fellBack = false;
        softFall = false;
        act.ui.removeCallbacks(tryVideoAgain);
        retry.reset();
        tuneOff = false;
        paintChips();
        if (shown) {
            applyMode();
        }
    }

    private void cycleQuality() {
        prefs.setPreset(QualityPresets.next(prefs.preset(), prefs.hasCustom()));
        paintChips();
        if (shown) {
            applyMode();
        }
    }

    private void paintBars() {
        if (powerBtn != null) {
            powerBtn.set(Icons.Kind.POWER, phoneOn ? "Sleep" : "Wake");
            unlockBtn.setActive(phoneLocked && phoneOn);
        }
    }

    private void setStatus(String s) {
        statusMsg = s;
        if (status != null) {
            status.setText(s);
        }
    }

    private void showNote(String s) {
        if (note != null) {
            note.setText(s);
            note.setVisibility(View.VISIBLE);
        }
    }

    private void paintLive() {
        if (mode == 0 && gotFrame) {
            // the built-in engine was asked for but the phone fell back to screenrecord (round 35): said where it is seen, not only in
            // Information, since the old recorder's picture is softer and slower to recover (the reason is in Information)
            boolean own = engineText.startsWith(OwnScreen.ENGINE); // round 77: nothing failed
            boolean fellBack = prefs.builtInEngine() && engineText.startsWith("screenrecord") && !own;
            setStatus("Live video · " + ScreenPrefs.PRESETS[prefs.preset()] + (own ? " · an app that stays on the phone's own screen" : fellBack ? " · old recorder (built-in engine failed, see Information)" : "")
                    + (prefs.showStats() ? " · " + fps + " fps · " + kbps + " kbit/s (peak " + peak + ")" : ""));
            if (hud != null) {
                hud.setText(prefs.showStats() && !typing ? fps + " fps\n" + kbps + " k" : "");
            }
        }
    }

    // ------------------------------------------------------------ overlays, full screen, back

    private void showOverlay(View v, boolean centered) {
        overlay.removeAllViews();
        overlay.addView(v, centered
                ? new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                : new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setVisibility(View.VISIBLE);
        updateBack();
    }

    private void hideOverlay() {
        if (overlay != null) {
            overlay.setVisibility(View.GONE);
            overlay.removeAllViews();
        }
        advanced = null;
        updateBack();
    }

    private void updateBack() {
        boolean any = typing || fullscreen || (overlay != null && overlay.getVisibility() == View.VISIBLE);
        act.backHandler = any ? this::onBack : null;
    }

    private void onBack() {
        if (overlay != null && overlay.getVisibility() == View.VISIBLE) {
            if (advanced != null) {
                advanced.close();
            } else {
                hideOverlay();
            }
        } else if (typing) {
            endTyping();
        } else if (fullscreen) {
            exitFullscreen();
        }
    }

    private void toggleFullscreen() {
        if (fullscreen) {
            exitFullscreen();
        } else {
            fullscreen = true;
            act.setFullscreen(true);
            header.setVisibility(View.GONE);
            fullBtn.set(Icons.Kind.EXIT_FULL, "Exit");
            updateBack();
        }
    }

    private void exitFullscreen() {
        if (!fullscreen) {
            return;
        }
        fullscreen = false;
        act.setFullscreen(false);
        if (header != null && !typing) {
            header.setVisibility(View.VISIBLE);
        }
        if (fullBtn != null) {
            fullBtn.set(Icons.Kind.FULL, "Full");
        }
        updateBack();
    }

    // ------------------------------------------------------------ typing

    private void toggleTyping() {
        if (typing) {
            endTyping();
        } else {
            startTyping();
        }
    }

    private void startTyping() {
        if (typing) {
            return;
        }
        typing = true;
        remote.setTyping(true);
        act.setTabBarVisible(false);
        header.setVisibility(View.GONE);
        rightBar.removeAllViews();
        rightBar.addView(rightTyping, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        keysBtn.setActive(true);
        if (hud != null) {
            hud.setText("");
        }
        typingView.setSuggestions(prefs.keyboardSuggestions());
        typingView.setIncognito(prefs.keyboardIncognito());
        typingView.requestFocus();
        final InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.restartInput(typingView); // the keyboard reads again what kind of field this is: a changed option takes effect now
            typingView.post(() -> imm.showSoftInput(typingView, 0));
        }
        updateBack();
    }

    private void endTyping() {
        if (!typing) {
            return;
        }
        typing = false;
        InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(typingView.getWindowToken(), 0);
        }
        typingView.clearFocus();
        remote.setTyping(false);
        act.setTabBarVisible(true);
        if (!fullscreen) {
            header.setVisibility(View.VISIBLE);
        }
        rightBar.removeAllViews();
        rightBar.addView(rightNormal, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        keysBtn.setActive(false);
        paintLive();
        updateBack();
    }

    // ------------------------------------------------------------ lifecycle

    /**
     * The tablet's own screen stays on and bright while this tab is shown and the phone's screen is being watched (nobody touches
     * the tablet while they watch the phone). Once the tab is at rest (ScreenPace) the tablet may dim and sleep by its own settings.
     */
    private void applyAwake() {
        pace(true);
    }

    private boolean pace() {
        return pace(false);
    }

    /**
     * Looks at the phone's screen and the clock again: sets the tablet's hold-awake (only when it changes, unless forced: every
     * set renews the wake lock), and returns whether this tab is at rest.
     */
    private boolean pace(boolean force) {
        long now = SystemClock.elapsedRealtime();
        if (phoneOn) {
            if (offSince != 0) {
                lastActivity = now; // the phone's screen came on: the rest is over
                offSince = 0;
            }
        } else if (offSince == 0) {
            offSince = now;
        }
        // video that still arrives is a sign of life as good as an answer
        resting = ScreenPace.resting(phoneOn, now, offSince, lastActivity, silentSince == 0 ? 0 : Math.max(silentSince, lastPacketAt));
        // round 64: nothing while a Run app window covers the tab. That window keeps the screen on by itself while it plays and lets
        // go when it pauses; this tab's own hold, taken again on the way back from Home or a screen off, kept a paused one lit for good
        boolean want = ScreenPace.holdAwake(shown && !appShown, prefs != null && prefs.tabletAwake(), resting || sharingOff);
        if (force || want != heldAwake) {
            heldAwake = want;
            act.setHoldAwake(want);
        }
        return resting;
    }

    /** A touch: if the tab was at rest, the tablet is held awake again and the phone is asked at once, then every 3 s. */
    @Override
    void onUserInteraction() {
        if (!shown) {
            return;
        }
        lastActivity = SystemClock.elapsedRealtime();
        if (resting) {
            pace();
            pollGen++; // a slow question on its way belongs to a chain that ends here
            act.ui.removeCallbacks(statePoll);
            act.ui.post(statePoll);
        }
    }

    @Override
    void onShow() {
        shown = true;
        sharingOff = false; // round 61: the tab was opened again, so the phone's screen is wanted again (this never wakes the phone)
        lastActivity = SystemClock.elapsedRealtime(); // being shown counts: somebody has just opened it
        offSince = 0;
        silentSince = 0;
        pollGen++;
        applyAwake();
        if (!appShown) {
            connectCtl(); // under a Run app window (back from Home, the screen on again) that window has its own touch line
        }
        act.ui.removeCallbacks(statePoll);
        act.ui.post(statePoll);
        act.ui.removeCallbacks(stillTick);
        stillParked = false;
        act.ui.postDelayed(stillTick, 250);
        beginProfile();
        applyMode();
        act.ui.removeCallbacks(tryVideoAgain);
        if (fellBack && softFall && mode == 1 && prefs.mode() == 0 && retry.mayReturn()) {
            act.ui.postDelayed(tryVideoAgain, 20000); // pre-release R10: the try back to video waits while the tab is away, not posted for ever
        }
    }

    @Override
    void onFocus(boolean has) {
        CtlChannel c = ctl;
        if (has && shown && c != null && !c.isDead()) {
            ClipShare.tabletFocus(act, c.can("clip")); // round 50: a copy made in a tablet app meanwhile goes to the phone now
        }
    }

    @Override
    void onHide() {
        shown = false;
        pollGen++;
        applyAwake();
        act.ui.removeCallbacks(statePoll);
        act.ui.removeCallbacks(stillTick);
        act.ui.removeCallbacks(tryVideoAgain);
        act.ui.removeCallbacks(ctlAgain);
        touchLine.reset(); // the next visit starts from nothing
        stopStreams();
        CtlChannel c = ctl;
        ctl = null;
        gestureOnCtl = false;
        if (c != null) {
            c.close();
        }
        endTyping();
        if (overlay != null) {
            hideOverlay();
        }
        exitFullscreen();
        updateBack();
        hideStill();
        if (still != null) {
            still.setFrame(null, 0, 0); // round 75 (F39): 2 to 4 MB for a picture nobody sees; the next quiet moment of the video fetches a new one
        }
        if (pics != null) {
            pics.setFrame(null, 0, 0); // round 76 (F38): the pictures mode's last one too
        }
        stillSeq = -1;
        if (prefs != null) {
            endProfile(false);
            if (woke && prefs.sleepOnLeave()) {
                post(PhonePower.SLEEP); // the same Sleep as the button: leaving must not leave the phone in the Always-On Display
            }
        }
        woke = false;
    }

    private void applyMode() {
        stopStreams();
        if (note == null) {
            return;
        }
        note.setVisibility(View.GONE);
        cover.setVisibility(View.GONE);
        hideStill();
        boolean v = mode == 0;
        vid.setVisibility(v ? View.VISIBLE : View.GONE);
        pics.setVisibility(v ? View.GONE : View.VISIBLE);
        if (hud != null) {
            hud.setText("");
        }
        if (!shown) {
            return;
        }
        if (sharingOff) {
            showSharingOff(); // another mode or quality was chosen meanwhile: it counts from the next Wake
            return;
        }
        if (v) {
            setStatus("Starting video…");
            if (surfaceReady) {
                startVideo();
            }
        } else {
            setStatus("Starting pictures…");
            startPictures();
        }
    }

    /**
     * An app is shown full screen over this tab (AppStream). Nothing here may start a video or pictures of the phone's screen meanwhile:
     * the tab's own video would be a second stream, and with the built-in engine it makes a display on the phone (a "LinkMeter" mirror
     * display), which an app that stays on the phone's own screen (RealScreenRules, Novig) must never have next to it. The tab polls the
     * phone and restarts its video when the phone wakes or the picture surface is made, so every start checks this.
     */
    private boolean appShown;

    /** An app shown full screen on the tablet takes over: no video of the phone's own screen meanwhile. */
    private void pauseForApp() {
        appShown = true;
        if (sharingOff) {
            sharingOff = false; // another app: the phone's screen is in use again
            beginProfile();
        }
        act.ui.removeCallbacks(statePoll); // round 58 (round 57 review R9): no state questions while the Run app covers this tab (it has its own)
        stopStreams();
        CtlChannel c = ctl;
        ctl = null;
        gestureOnCtl = false;
        if (c != null) {
            c.close();
        }
        applyAwake(); // round 64: the hold-awake is the Run app window's business now
        hideStill();
        if (still != null) {
            still.setFrame(null, 0, 0); // round 76 (F38): as when the tab is left: the Run app window covers it
        }
        stillSeq = -1;
        if (pics != null) {
            pics.setFrame(null, 0, 0);
        }
    }

    private void resumeAfterApp(boolean done) {
        appShown = false;
        if (shown && done) {
            closeSharing();
        } else if (shown) {
            silentSince = 0; // nothing was asked while the app was shown
            pollGen++; // R9: an answer still on its way from before the app belongs to the old chain
            act.ui.removeCallbacks(statePoll);
            act.ui.post(statePoll); // R9: the questions go on (the Run app may have put the phone to sleep meanwhile)
            applyAwake();
            connectCtl(); // round 75 (F33): pauseForApp closed the touch line; without this every touch went the slow way until the tab was left
            applyMode();
        }
    }

    /**
     * Round 61 (Tj: "when I close an app in the run app feature, It closes the app and also turns off the screen of both the phone and the
     * screen sharing inside linkmeter"): Close app was pressed. Until the user wants the phone's screen again (Wake, a tap on the black
     * picture, another app, or this tab opened again) nothing of it is asked for: no video, no pictures, no questions, and the tablet is no
     * longer held awake. AppStream sends the phone its Sleep; here only what this tab shows of it.
     */
    private boolean sharingOff;

    private void closeSharing() {
        sharingOff = true;
        pollGen++; // an answer still on its way from before the app would say the phone is on
        act.ui.removeCallbacks(statePoll);
        stopStreams();
        hideStill();
        endProfile(false); // the phone's own screen timeout and brightness again
        woke = false; // Close app's Sleep is the last one: leaving this tab later must not switch off a phone somebody has picked up
        power.forceOff();
        phoneOn = false;
        sleptAt = SystemClock.elapsedRealtime(); // a stray second tap where Close app was must not wake the phone
        waitingForScreen = true;
        paintBars();
        showSharingOff();
        pace();
    }

    private void showSharingOff() {
        cover.setVisibility(View.VISIBLE);
        if (hud != null) {
            hud.setText("");
        }
        showNote("Screen sharing is off.\nTap Wake to see the phone again.");
        setStatus("Screen sharing is off.");
    }

    /** Wake was asked for after Close app: this tab goes on as after its own Sleep button (the picture starts when the phone says it is awake). */
    private void openSharing() {
        sharingOff = false;
        beginProfile();
        pollGen++;
        act.ui.removeCallbacks(statePoll);
        act.ui.postDelayed(statePoll, ScreenPace.ACTIVE_POLL_MS);
        if (mode == 1) {
            startPictures();
        }
        pace();
    }

    private void stopStreams() {
        stopVideo();
        stopPictures();
    }

    // ------------------------------------------------------------ the phone's state and its power options

    /**
     * Every 3 s while this tab is in use, every 15 s while it is at rest (ScreenPace), and never while it is hidden: is the
     * phone's screen on, is it locked. Asked over the hotspot ONLY. This tab shows the
     * phone's screen, which needs the hotspot anyway, and it keeps the tablet awake by itself: left open, a question that could
     * go over Bluetooth would wake a phone on Standby twenty times a minute for hours. (Sleep and Wake are presses, and may
     * still travel over Bluetooth.)
     */
    private final Runnable statePoll = new Runnable() {
        @Override
        public void run() {
            if (!shown || appShown || sharingOff) {
                return; // R9: while the Run app covers the tab, nothing is asked (resumeAfterApp starts again)
            }
            final int gen = pollGen;
            Call.runOverHotspot(act, "GET", "/screen/state", 4000, (ok, text, json) -> {
                if (!shown || gen != pollGen) {
                    return; // the tab was left, or shown again, since: the question of the chain that began then goes on instead
                }
                if (ok && json != null) {
                    silentSince = 0;
                    phoneLocked = json.optBoolean("locked", false);
                    phoneVersion = json.optString("vn", "");
                    phoneDisplay = json.optInt("ds", 0);
                    lastPollAwake = json.optBoolean("on", true);
                    applyPoll(json.optBoolean("on", true));
                    paintBars(); // the lock state may have changed too
                    if (!phoneOn && waitingForScreen) {
                        showOff(); // the wording depends on the display state, which may have just become known
                    }
                    if (phoneOn && waitingForScreen && mode == 0 && video == null && surfaceReady) {
                        phoneWokeUp();
                    }
                } else if (silentSince == 0) {
                    silentSince = SystemClock.elapsedRealtime();
                }
                act.ui.postDelayed(this, ScreenPace.pollMs(pace())); // time has passed: the rest may have begun
            });
        }
    };

    /**
     * The calls that start and end the phone's power options go through one queue, in order: leaving the
     * tab and coming straight back must not let "end" overtake "begin" and switch the dimming off again.
     */
    private static final ThreadPoolExecutor PROFILE_QUEUE =
            new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>());

    private interface ProfileDone {
        void done(boolean ok, String text);
    }

    private void profileCall(final String method, final String target, final ProfileDone d) {
        final String host = Net.phoneHost(act);
        final String token = Cfg.token(act);
        PROFILE_QUEUE.execute(() -> {
            boolean ok = false;
            String text;
            if (host.isEmpty()) {
                text = "The tablet is not on the phone's hotspot.";
            } else {
                try {
                    Client.Resp r = Client.call(host, method, target, token, 2500, 30000);
                    text = r.body;
                    try {
                        JSONObject j = new JSONObject(r.body);
                        text = j.has("err") ? j.optString("err") : j.optString("out", r.body);
                        ok = r.code == 200 && !j.has("err");
                    } catch (JSONException plain) {
                        // not JSON: show it as it came
                    }
                } catch (IOException e) {
                    text = "Couldn't reach the phone: " + Client.say(e);
                }
            }
            final boolean fOk = ok;
            final String fText = text;
            act.ui.post(() -> d.done(fOk, fText));
        });
    }

    /** Asks the phone to keep its screen on a while and dim it, as set in Options. */
    private void beginProfile() {
        if (prefs.keepIndex() == 0 && prefs.dimIndex() == ScreenPrefs.DIM_NAMES.length - 1) {
            profileText = "Not changing the phone's screen settings (turned off in Options).";
            return;
        }
        profileCall("POST", "/screen/profile?" + prefs.profileQuery(), (ok, text) -> {
            profileText = ok ? text : "Couldn't change the phone's screen settings: " + text;
            if (advanced != null) {
                advanced.setPhoneText(profileText);
            }
        });
    }

    /** Asks the phone to put its screen settings back. */
    private void endProfile(final boolean show) {
        profileCall("POST", "/screen/profile?end=1", (ok, text) -> {
            profileText = ok ? text : "Couldn't put the phone's screen settings back: " + text;
            if (show) {
                Toast.makeText(act, profileText, Toast.LENGTH_LONG).show();
            }
            if (advanced != null) {
                advanced.setPhoneText(profileText);
            }
        });
    }

    // ------------------------------------------------------------ video mode

    /**
     * Where the picture can be shown on this tablet, held either way (round 35): the phone then never encodes many more pixels than that
     * (MirrorSizing). The full screen less the two button columns; the real stage is that or smaller, so the phone's cap is never too low.
     */
    private String stagesQuery() {
        android.graphics.Point p = new android.graphics.Point();
        act.getWindowManager().getDefaultDisplay().getRealSize(p);
        return p.x > 0 && p.y > 0 ? "&st=" + MirrorSizing.stages(p.x, p.y, Ui.dp(act, 56)) : "";
    }

    private void startVideo() {
        if (appShown || sharingOff) {
            return; // an app is shown over this tab, or it was closed: see appShown and sharingOff
        }
        stopVideo();
        String host = Net.phoneHost(act);
        if (host.isEmpty()) {
            showNote("The tablet is not on the phone's hotspot. Waiting for it…");
            // round 44 (Mica F2a): asked again every 3 s while the tab shows video, so it starts by itself once the hotspot is back
            final int hg = videoGen;
            act.ui.postDelayed(() -> {
                if (shown && mode == 0 && surfaceReady && video == null && hg == videoGen && !appShown) {
                    startVideo();
                }
            }, 3000);
            return;
        }
        gotFrame = false;
        fed = 0;
        stillSeq = -1;
        final int gen = ++videoGen;
        String q = "w=" + prefs.vidWidth() + "&br=" + (prefs.vidKbps() * 1000L) + "&fps=" + prefs.vidFps()
                + "&eng=" + (prefs.builtInEngine() ? 1 : 0) + "&smart=" + (prefs.smartBitrate() ? 1 : 0)
                + (prefs.mirrorPanelOff() ? "&panel=1" : "") // the phone's own panel off while its screen is shared (experimental)
                + (prefs.mirror60() && MirrorRatePlan.helpsAt(prefs.vidFps()) ? "&hz=60" : "") // round 43: the phone's screen at 60 Hz while shared (MirrorRate); an older phone ignores it
                // round 43 (Gemini C3): while the tab keeps the phone's screen on, the phone holds it on (dimmed) for as long as this video
                // is watched; its own screen timeout used to end a video that was only being watched
                + (prefs.keepIndex() > 0 ? "&hold=1" : "")
                + prefs.codecQuery() + stagesQuery()
                // round 77: the apps the phone shows with the plain recorder while they are in front (OwnScreen); an older phone ignores it
                + (prefs.builtInEngine() ? "&rw=" + Http.enc(prefs.realScreenWords()) : "");
        panelAsked = false;
        boolean tune = prefs.lowDelay() == 1 || (prefs.lowDelay() == 0 && !tuneOff);
        setStatus("Starting video…");
        VideoWifi.use(act);
        video = new VideoStream(host, Cfg.token(act), q, vid.getHolder().getSurface(), prefs.decoder(), tune,
                new VideoStream.Events() {
                    @Override
                    public void onInfo(final int pw, final int ph, final int vw, final int vh) {
                        act.ui.post(() -> {
                            if (gen == videoGen) {
                                // both views fit the phone's own shape, so touches map exactly
                                vid.setPhoneSize(pw, ph);
                                vid.setAspect(pw, ph);
                            }
                        });
                    }

                    @Override
                    public void onEngine(final String text) {
                        act.ui.post(() -> {
                            if (gen == videoGen) {
                                engineText = text;
                            }
                        });
                    }

                    @Override
                    public void onFrame() {
                        act.ui.post(() -> {
                            if (gen == videoGen) {
                                gotFrame = true;
                                failures = 0;
                                retry.picture(android.os.SystemClock.elapsedRealtime());
                                if (fellBack) {
                                    fellBack = false; // round 43: back to video by itself
                                    softFall = false;
                                    paintChips();
                                }
                                note.setVisibility(View.GONE);
                                paintLive();
                                if (prefs.mirrorPanelOff() && !panelAsked) {
                                    panelAsked = true; // once per video: say whether the phone's panel really went off
                                    act.ui.postDelayed(() -> askPanel(gen), 6000);
                                }
                            }
                        });
                    }

                    @Override
                    public void onPacket() {
                        if (gen != videoGen) {
                            return; // a stream that has already been replaced
                        }
                        fed++;
                        long now = SystemClock.elapsedRealtime();
                        lastPacketAt = now;
                        packetSeq++;
                        if (stillParked) {
                            stillParked = false; // a picture came: the still tick looks again (once; not once per picture)
                            act.ui.post(() -> {
                                act.ui.removeCallbacks(stillTick);
                                if (shown) {
                                    act.ui.post(stillTick);
                                }
                            });
                        }
                        if (stillVisible) {
                            // The screen is moving again. Keep the sharp picture up for a moment so the video has
                            // caught up before it takes over, instead of flashing back to its older, blurrier frame.
                            if (stillHideAt == 0) {
                                stillHideAt = now + 120;
                            }
                            if (now >= stillHideAt || packetSeq - stillShownSeq >= 4) {
                                stillVisible = false;
                                act.ui.post(() -> hideStill());
                            }
                        }
                    }

                    @Override
                    public void onStats(int f, int k) {
                        onStats(f, k, k);
                    }

                    @Override
                    public void onStats(final int f, final int k, final int p) {
                        act.ui.post(() -> {
                            if (gen == videoGen) {
                                fps = f;
                                kbps = k;
                                peak = p;
                                paintLive();
                            }
                        });
                    }

                    @Override
                    public void onDiag(final String text) {
                        act.ui.post(() -> {
                            if (gen == videoGen) {
                                diagText = text;
                            }
                        });
                    }

                    @Override
                    public void onDamaged(final String why) {
                        act.ui.post(() -> {
                            if (gen != videoGen) {
                                return;
                            }
                            resyncs++;
                            long now = SystemClock.elapsedRealtime();
                            damageStreak = now - lastDamageAt < 8000 ? damageStreak + 1 : 1;
                            lastDamageAt = now;
                            quickResync = true;
                            showStillNow(); // covers the damaged picture with a sharp one while the video restarts
                        });
                    }

                    @Override
                    public void onEnd(final String why, final boolean screenOff) {
                        act.ui.post(() -> videoEnded(gen, why, screenOff));
                    }
                });
        video.start();
        act.ui.postDelayed(() -> noPictureCheck(gen, false), 8000);
    }

    /** Round 77: when the phone last ended a video for an app that stays on its own screen ({@link #videoEnded}). */
    private long ownChangeAt = -2001;

    /** Asks the phone what it did with "panel off" for this video, for the Information box and a short message. */
    private void askPanel(final int gen) {
        if (gen != videoGen || !shown) {
            return;
        }
        Call.runOverHotspot(act, "GET", "/screen/appdark", 15000, (ok, text, json) -> {
            String s = json == null ? "" : json.optString("s");
            panelText = ok ? (s.isEmpty() ? "no answer yet" : s) : "the phone did not answer: " + text;
            if (ok && !s.isEmpty()) {
                Toast.makeText(act, "Phone: " + s, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void videoEnded(int gen, String why, boolean screenOff) {
        if (gen != videoGen) {
            return;
        }
        video = null;
        lastError = why;
        if (screenOff) {
            power.forceOff();
            phoneOn = power.on();
            waitingForScreen = true;
            paintBars();
            showOff();
            return;
        }
        final boolean damaged = quickResync;
        quickResync = false;
        long sinceOwn = SystemClock.elapsedRealtime() - ownChangeAt;
        if ((why.equals(OwnScreen.OPENED) || why.equals(OwnScreen.LEFT)) && shown && mode == 0 && surfaceReady && sinceOwn > 2000) {
            // Round 77: nothing broke. The phone changes how it shows its screen, because an app that stays there was opened or left: the next
            // video is asked for at once (more often than every 2 s only through the waits below). The last picture stays meanwhile.
            ownChangeAt = SystemClock.elapsedRealtime();
            startVideo();
            return;
        }
        if (damaged) {
            // A picture was cut on the way: what the decoder shows is wrong until the next keyframe, so start the
            // video again (the phone sends a keyframe first). Four times in a row means this will not get better.
            if (damageStreak >= 4) {
                damageStreak = 0;
                fallBack("the video keeps arriving damaged", true);
                return;
            }
            setStatus("Picture damaged: restarting the video for a clean one…");
            final int gd = gen;
            act.ui.postDelayed(() -> {
                if (shown && mode == 0 && surfaceReady && video == null && gd == videoGen) {
                    startVideo();
                }
            }, 100);
            return;
        }
        retryOrFall(gen, why, gotFrame);
    }

    /**
     * Round 43 (Mica D2, Gemini C1/C5): a video that ends is tried again with a growing wait, also when the try ended before its first
     * picture (a busy phone, a weak hotspot); only starts that keep showing nothing go to pictures, and pictures go back to video by
     * itself (VideoRetry). The last picture stays on the screen meanwhile. Round 44 (Gemini B3, Mica F2c): also the start that showed
     * nothing in 30 s (it used to go to pictures at once, past these waits).
     */
    private void retryOrFall(int gen, String why, boolean hadPicture) {
        long wait = retry.ended(hadPicture, android.os.SystemClock.elapsedRealtime(), (int) (Math.random() * 1000));
        if (wait < 0) {
            fallBack(why, true);
            return;
        }
        retryCount++; // pre-release R10: only starts again, not falls to pictures
        failures = retry.tries();
        setStatus("Video interrupted (" + why + "). Reconnecting…");
        if (failures >= 3) {
            showNote(why + "\nReconnecting…");
        }
        final int g = gen;
        act.ui.postDelayed(() -> {
            if (shown && mode == 0 && surfaceReady && video == null && g == videoGen) {
                startVideo();
            }
        }, wait);
    }

    /** Checks that a picture really came out of the decoder; if not, finds out why and tries the next thing. */
    private void noPictureCheck(int gen, boolean second) {
        noPictureCheck(gen, second, false);
    }

    private void noPictureCheck(int gen, boolean second, boolean late) {
        if (gen != videoGen || gotFrame || video == null || !shown) {
            return;
        }
        if (fed >= 6) {
            // pictures arrive but the decoder shows none
            if (prefs.lowDelay() == 0 && !tuneOff) {
                tuneOff = true;
                lastError = "The decoder showed nothing with the low-delay tuning on: trying again without it.";
                startVideo();
                return;
            }
            stopVideo();
            fallBack("the decoder shows no picture", false); // this tablet cannot show it: no try back by itself
            return;
        }
        if (!second) {
            // Few pictures came: the phone's screen is probably still. The still picture covers that; give it longer.
            act.ui.postDelayed(() -> noPictureCheck(gen, true), 12000);
            return;
        }
        if (fed == 0 && !late) {
            // pre-release R7: nothing at all yet at 20 s, while the phone may still be starting its encoder (its answer may take 25 s).
            // A start that does not come ends by itself and goes through the waits of VideoRetry; look once more at 30 s
            act.ui.postDelayed(() -> noPictureCheck(gen, true, true), 10000);
            return;
        }
        if (fed == 0) {
            stopVideo();
            retryOrFall(videoGen, "no video from the phone in 30 s", false);
        } else if (!prefs.stillImage()) {
            stopVideo();
            fallBack("no picture on screen", false);
        }
    }

    private void stopVideo() {
        videoGen++;
        if (video != null) {
            video.stop();
            video = null;
        }
        stillBusy = false;
    }

    /**
     * Video would not start here: use pictures for now (the saved choice is left alone). Round 43: when the reason can pass ({@code soft})
     * and video is the saved choice, video is tried again by itself after 20 s, 40 s, 80 s, then every 2 minutes five times and every 5 minutes after (VideoRetry).
     */
    private void fallBack(String why, boolean soft) {
        fellBack = true;
        softFall = soft;
        lastError = why;
        mode = 1;
        paintChips();
        applyMode();
        act.ui.removeCallbacks(tryVideoAgain);
        if (soft && prefs.mode() == 0 && retry.mayReturn()) {
            act.ui.postDelayed(tryVideoAgain, retry.nextReturn());
            setStatus("Video interrupted (" + why + "). Pictures for now; trying video again shortly.");
        } else {
            setStatus("Video didn't start (" + why + "). Using pictures for now.");
        }
    }

    /** Round 43: back to video from a fall to pictures that can pass, when nothing has changed meanwhile. */
    private final Runnable tryVideoAgain = new Runnable() {
        @Override
        public void run() {
            if (!fellBack || !softFall || mode != 1 || prefs.mode() != 0) {
                return;
            }
            if (!shown || !phoneOn || appShown) { // round 44 (Mica F5): also while Run app is over the tab (it was lost then)
                act.ui.postDelayed(this, 20000); // later: not now, and not while the tab is away or the phone is off (pre-release R10: no try used up)
                return;
            }
            retry.returning();
            returnCount++;
            mode = 0;
            paintChips();
            applyMode();
        }
    };

    // ------------------------------------------------------------ the sharp still picture

    private final Runnable stillTick = new Runnable() {
        @Override
        public void run() {
            if (!shown) {
                return;
            }
            maybeStill();
            // the sharp still only exists for the video mode; in pictures mode the tick had nothing to look at, five times a second.
            // Round 44 (Gemini E5): in video mode the next look comes when the quiet time can have passed (was every 200 ms)
            long next = 1000;
            if (mode == 0) {
                if (!stillBusy && (packetSeq == stillSeq || !prefs.stillImage())) {
                    // Battery audit 2026-12-21 (B-06): this quiet period already has its still (or stills are off): nothing to look at
                    // until the next picture arrives, so the tick parks (onPacket wakes it). Park first, then look again, so a
                    // picture that arrives in between is not missed.
                    stillParked = true;
                    if (packetSeq == stillSeq || !prefs.stillImage()) {
                        return;
                    }
                    stillParked = false;
                }
                long idle = SystemClock.elapsedRealtime() - lastPacketAt;
                next = packetSeq == stillSeq || stillBusy || idle >= STILL_IDLE_MS ? 400 : Math.max(60, Math.min(400, STILL_IDLE_MS - idle + 10));
            }
            act.ui.postDelayed(this, next);
        }
    };

    private void hideStill() {
        stillVisible = false;
        stillHideAt = 0;
        if (still != null) {
            still.setVisibility(View.GONE);
        }
    }

    /** Covers the video with a sharp picture of the phone's screen right now (while a damaged video restarts). */
    private void showStillNow() {
        if (mode != 0 || !prefs.stillImage() || stillBusy || !phoneOn || !shown) {
            return;
        }
        stillBusy = true;
        final String host = Net.phoneHost(act);
        final int w = Math.max(720, Math.min(1080, prefs.vidWidth()));
        new Thread(() -> {
            final Frame f = fetchFrame(host, w, 75);
            act.ui.post(() -> {
                stillBusy = false;
                if (!shown || mode != 0 || f.bmp == null) {
                    recycle(f); // not shown: its memory goes now, not at the next collection (round 36, audit R3-B2)
                    return;
                }
                still.setFrame(f.bmp, f.w, f.h);
                still.setVisibility(View.VISIBLE);
                stillHideAt = 0;
                stillShownSeq = packetSeq;
                stillVisible = true; // the live video takes over again when its pictures arrive (see onPacket)
            });
        }, "linkmeter-still").start();
    }

    /** When the phone's screen has stopped changing, shows one sharp picture of it over the video. */
    private void maybeStill() {
        if (mode != 0 || !prefs.stillImage() || stillBusy || !phoneOn || fed == 0 || video == null) {
            return;
        }
        long idle = SystemClock.elapsedRealtime() - lastPacketAt;
        if (idle < STILL_IDLE_MS || packetSeq == stillSeq) {
            return;
        }
        final int seq = packetSeq;
        stillSeq = seq; // one picture per quiet period
        stillBusy = true;
        stillsFetched++;
        final String host = Net.phoneHost(act);
        // Battery audit 2026-12-21 (B-01): the still follows the preset the user chose (Fast 540, Balanced 720, Sharp 1080); it used to be raised
        // to 720 whatever they chose. Never narrower than 540 (round 59 review R5: Saver's 432 would make the "sharp" still no wider than the video).
        // (A still that covers a damaged picture, showStillNow, keeps its 720 floor.)
        final int w = Math.max(540, Math.min(1080, prefs.vidWidth()));
        new Thread(() -> {
            final Frame f = fetchFrame(host, w, 75);
            act.ui.post(() -> {
                stillBusy = false;
                if (!shown || mode != 0 || f.bmp == null || seq != packetSeq) {
                    recycle(f); // (round 36, audit R3-B2: a 2-4 MB picture left for the collector on a 2 GB tablet)
                    return; // the screen moved on while it was being fetched
                }
                still.setFrame(f.bmp, f.w, f.h);
                still.setVisibility(View.VISIBLE);
                if (!gotFrame) {
                    setStatus("Live video · showing a sharp picture until the phone's screen changes");
                }
                stillHideAt = 0;
                stillShownSeq = packetSeq;
                stillVisible = true;
            });
        }, "linkmeter-still").start();
    }

    // ------------------------------------------------------------ pictures mode

    private static void recycle(Frame f) {
        if (f.bmp != null && !f.bmp.isRecycled()) {
            f.bmp.recycle();
        }
        f.bmp = null;
    }

    private static final class Frame {
        Bitmap bmp;
        int w;
        int h;
        boolean off;
        String note = "";
    }

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            Handler h = bg;
            if (h == null || !polling) {
                return;
            }
            long t0 = SystemClock.elapsedRealtime();
            final Frame f = fetchFrame(Net.phoneHost(act), prefs.picWidth(), prefs.picQuality());
            act.ui.post(() -> show(f));
            if (polling && bg == h) {
                int fi = prefs.picFpsIndex();
                long gap = fi == 0 ? 0 : 1000L / ScreenPrefs.PIC_FPS[fi];
                long took = SystemClock.elapsedRealtime() - t0;
                // round 55 (T3): a phone whose screen is off is asked at the screen question's pace (3 s, 15 s at rest), not every 1.2 s;
                // kickPictures() asks at once when it is seen waking. One chain only: a kick that came while this picture was on its way is
                // already queued and carries the chain on.
                long wait = ScreenPace.pictureWaitMs(f.bmp != null, f.off, resting, gap, took);
                synchronized (picChain) {
                    if (polling && bg == h && !h.hasCallbacks(this)) {
                        h.postDelayed(this, wait);
                    }
                }
            }
        }
    };

    private void startPictures() {
        if (appShown || sharingOff) {
            return; // an app is shown over this tab, or it was closed: see appShown and sharingOff
        }
        stopPictures();
        polling = true;
        worker = new HandlerThread("linkmeter-screen");
        worker.start();
        bg = new Handler(worker.getLooper());
        bg.post(loop);
    }

    /** Round 55 (T3): the phone's screen came on while pictures mode waits at the slow pace for it: the next picture is asked for now. */
    private void kickPictures() {
        Handler h = bg;
        if (polling && h != null) {
            synchronized (picChain) {
                h.removeCallbacks(loop);
                h.post(loop);
            }
        }
    }

    /** Round 55 (T3): the pictures loop's queueing and {@link #kickPictures} go one at a time, so there is never more than one chain. */
    private final Object picChain = new Object();

    private void stopPictures() {
        polling = false;
        Handler h = bg;
        bg = null;
        if (h != null) {
            h.removeCallbacksAndMessages(null);
        }
        if (worker != null) {
            worker.quitSafely();
            worker = null;
        }
    }

    /** One picture of the phone's screen as a bitmap, or why there is none. Blocking: not for the UI thread. */
    private Frame fetchFrame(String host, int width, int quality) {
        Frame f = new Frame();
        if (host.isEmpty()) {
            f.note = "The tablet is not on the phone's hotspot.";
            return f;
        }
        String target = "/screen/frame?w=" + width + "&q=" + quality;
        try (Client.Stream st = Client.get(host, target, Cfg.token(act), 3000, 10000)) {
            byte[] data = readAll(st);
            if (st.code != 200) {
                f.note = errText(data);
                return f;
            }
            if (data.length > 0 && data[0] == '{') {
                f.off = true;
                f.note = "The phone's screen is off.\nTap Wake.";
                return f;
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            f.bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            String[] wh = st.size.split("x");
            if (f.bmp == null || wh.length != 2) {
                recycle(f);
                f.note = "The phone sent a picture this tablet couldn't read.";
                return f;
            }
            f.w = Integer.parseInt(wh[0].trim());
            f.h = Integer.parseInt(wh[1].trim());
        } catch (IOException | NumberFormatException e) {
            recycle(f);
            f.note = "Couldn't reach the phone: " + (e instanceof IOException ? Client.say((IOException) e) : e.getMessage());
        }
        return f;
    }

    private static byte[] readAll(Client.Stream st) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(st.length > 0 ? (int) Math.min(st.length, 1 << 20) : 4096);
        byte[] buf = new byte[8192];
        int r;
        while ((r = st.in.read(buf)) > 0) {
            bo.write(buf, 0, r);
            if (bo.size() > (1 << 20)) {
                throw new IOException("picture too big");
            }
        }
        return bo.toByteArray();
    }

    private static String errText(byte[] data) {
        String s = new String(data, StandardCharsets.UTF_8);
        try {
            return new JSONObject(s).optString("err", s);
        } catch (JSONException e) {
            return s;
        }
    }

    private void show(Frame f) {
        if (pics == null || !polling) {
            recycle(f); // round 75 (F39): it came after the tab was left; its memory goes now
            return;
        }
        if (f.bmp != null) {
            silentSince = 0;
            applyPoll(true);
            pics.setFrame(f.bmp, f.w, f.h);
            note.setVisibility(View.GONE);
            if (cover != null && cover.getVisibility() == View.VISIBLE) {
                // round 55 review R2: a real picture means the phone's screen is on; an "off" answer that came just after Wake (the display follows
                // the wake a little late) must not leave the black cover over the pictures that follow
                cover.setVisibility(View.GONE);
            }
            setStatus((fellBack ? "Pictures (video was not available) · " : "Pictures · ")
                    + ScreenPrefs.PRESETS[prefs.preset()] + ". Drag on the picture to control the phone.");
        } else {
            if (f.off) {
                applyPoll(false);
                // round 55 (T3b): the black cover goes up below, so this tab now waits for the phone's screen. applyPoll sees no change when
                // the phone was already thought off (a visit after one that ended with it off: waitingForScreen starts false at each build),
                // and phoneWokeUp() then returned early: the cover stayed over the pictures, and the waking phone was not asked at once.
                if (!phoneOn) {
                    waitingForScreen = true; // review R6: not when PhonePower ignored this "off" (just after Wake): the phone is on
                }
                showOff();
            } else {
                pics.setNote(""); // its own "Connecting…" would show through the message
                showNote(f.note);
                setStatus(f.note);
            }
        }
    }

    // ------------------------------------------------------------ touch, keys and text

    private void connectCtl() {
        if (touchLine.touchWait(SystemClock.elapsedRealtime()) > 0) {
            return; // it just failed: don't hammer a phone whose touch helper will not start
        }
        openCtl();
    }

    private void openCtlAgain() {
        if (shown && !appShown) {
            openCtl();
        }
    }

    private void openCtl() {
        act.ui.removeCallbacks(ctlAgain);
        if ((ctl != null && !ctl.isDead()) || ctlTrying) {
            return;
        }
        final String host = Net.phoneHost(act);
        if (host.isEmpty()) {
            return;
        }
        ctlTrying = true;
        new Thread(() -> {
            CtlChannel c = null;
            String err = "";
            try {
                c = CtlChannel.open(host, Cfg.token(act));
            } catch (IOException e) {
                err = Client.say(e);
            }
            final CtlChannel fc = c;
            final String fe = err;
            act.ui.post(() -> {
                ctlTrying = false;
                if (!shown || appShown) { // round 64: also a line that was still connecting when a Run app window came over the tab
                    if (fc != null) {
                        fc.close();
                    }
                    return;
                }
                CtlChannel old = ctl;
                ctl = fc;
                if (old != null && old != fc) {
                    old.close(); // the dead one this replaces
                }
                if (fc == null) {
                    // Round 74: the first try often meets a phone that is still waking up, and the next one works: it is tried again quietly
                    // (touches go the slower way meanwhile), and said only when the line stays away
                    long now = SystemClock.elapsedRealtime();
                    long wait = touchLine.failed(now);
                    ctlText = "slower mode (" + fe + ")";
                    if (touchLine.tell(now, true)) {
                        setStatus("Touch is in slower mode (" + fe + ")");
                    }
                    if (wait >= 0) {
                        act.ui.postDelayed(ctlAgain, wait);
                    }
                } else {
                    touchLine.up(SystemClock.elapsedRealtime());
                    ctlText = "live";
                    flushText(fc);
                    if (fc.can("clip") && prefs.clipShare()) {
                        // round 50 (docs/CLIPBOARD.md): the phone tells this line when its clipboard changes
                        fc.listen(line -> act.ui.post(() -> {
                            if (ctl == fc && shown && PhoneClip.NOTICE.equals(line)) {
                                ClipShare.phoneChanged(act);
                            }
                        }));
                        fc.send("c 1");
                        if (act.hasWindowFocus()) {
                            ClipShare.tabletFocus(act, true);
                        }
                    }
                }
            });
        }, "linkmeter-ctl").start();
    }

    /** One touch event, in the phone's pixels. action: 0 down, 1 move, 2 up. */
    private void touch(int action, int x, int y) {
        if (action == 0) {
            swallow = false;
            if (!phoneOn && prefs.tapToWake()) {
                swallow = true; // this touch only wakes the phone
                if (SystemClock.elapsedRealtime() - sleptAt > 1500) { // a stray touch right after Sleep must not undo it
                    wake();
                }
                return;
            }
            fbX = x;
            fbY = y;
            fbT = SystemClock.elapsedRealtime();
            CtlChannel c = ctl;
            gestureOnCtl = c != null && !c.isDead();
            if (!gestureOnCtl && shown) {
                connectCtl(); // the live channel is gone or never started: try again for the next gesture
            }
        } else if (swallow) {
            if (action == 2) {
                swallow = false;
            }
            return;
        }
        if (gestureOnCtl) {
            // A gesture stays on the channel it started on. If the channel dies half way, the phone
            // lifts the finger itself; nothing is replayed here (a replay would tap at old positions).
            CtlChannel c = ctl;
            if (c != null && !c.isDead()) {
                c.send((action == 0 ? "d " : (action == 1 ? "m " : "u ")) + x + " " + y);
            }
            if (action == 2) {
                gestureOnCtl = false;
            }
            return;
        }
        if (action != 2) {
            return;
        }
        // No live channel: send one finished tap, long press or swipe when the finger lifts.
        long dt = SystemClock.elapsedRealtime() - fbT;
        if (Math.hypot(x - fbX, y - fbY) < 24) {
            if (dt > 500) {
                post("/screen/swipe?x1=" + x + "&y1=" + y + "&x2=" + x + "&y2=" + y + "&ms=" + Math.min(dt, 2500));
            } else {
                post("/screen/tap?x=" + x + "&y=" + y);
            }
        } else {
            post("/screen/swipe?x1=" + fbX + "&y1=" + fbY + "&x2=" + x + "&y2=" + y + "&ms="
                    + Math.max(80, Math.min(dt, 1200)));
        }
    }

    private void post(String target) {
        Call.run(act, "POST", target, 15000, (ok, text, json) -> {
            if (!ok && status != null) {
                setStatus(text);
            }
        });
    }

    private void sendKey(int code) {
        CtlChannel c = ctl;
        if (c != null && !c.isDead()) {
            c.send(TypingMirror.keyLine(code)); // a line break typed on the keyboard is "k 66 s": Shift+Enter, a new line (round 39)
        } else {
            post("/screen/key?code=" + TypingMirror.plainKey(code));
            connectCtl();
        }
    }

    /** Sends typed text over the live channel (a phone key press per character); held back until it is up. */
    /** The phone never types * or # (every dangerous dialer code needs one, see TypingFilter): say so. */
    private void blockedNote() {
        Toast.makeText(act, "* and # are not typed on the phone from here: they can start phone service codes. "
                + "Type them on the phone itself.", Toast.LENGTH_LONG).show();
    }

    private void sendText(String text) {
        // The phone never types * or # (every dangerous dialer code needs one, see TypingFilter): say so, and send the rest.
        if (TypingFilter.hasBlockedSymbol(text)) {
            blockedNote();
        }
        String s = TypingFilter.keep(text);
        if (s.isEmpty()) {
            return;
        }
        CtlChannel c = ctl;
        if (c != null && !c.isDead()) {
            sendChunks(c, s);
            return;
        }
        pendingText.append(s);
        if (pendingText.length() > 400) {
            pendingText.delete(0, pendingText.length() - 400);
        }
        connectCtl();
    }

    private void flushText(CtlChannel c) {
        if (pendingText.length() > 0) {
            String s = pendingText.toString();
            pendingText.setLength(0);
            sendChunks(c, s);
        }
    }

    /** "t" and the text as 4 hex digits per character, at most 60 characters per line. */
    private static void sendChunks(CtlChannel c, String s) {
        for (int i = 0; i < s.length(); i += 60) {
            String part = s.substring(i, Math.min(s.length(), i + 60));
            StringBuilder sb = new StringBuilder("t ");
            for (int j = 0; j < part.length(); j++) {
                sb.append(String.format(Locale.US, "%04x", (int) part.charAt(j)));
            }
            c.send(sb.toString());
        }
    }

    /** The Sleep / Wake button. */
    private void togglePower() {
        pressPower(power.press(SystemClock.elapsedRealtime()));
    }

    /** Wakes a sleeping phone (the PIN pad and a tap on its picture use this); nothing happens if it is on. */
    private void wake() {
        pressPower(power.wake(SystemClock.elapsedRealtime()));
    }

    /**
     * Puts the phone to sleep or wakes it, as PhonePower decided. The button shows the new state at once; the phone
     * checks that its screen really followed (and tries the power key if it did not) and says so.
     */
    private void pressPower(boolean accepted) {
        phoneOn = power.on();
        paintBars();
        if (!accepted) {
            return; // the last press is still being carried out, or there was nothing to do
        }
        final boolean wantOn = power.wanted();
        if (sharingOff && wantOn) {
            openSharing();
        }
        woke = wantOn;
        setStatus(wantOn ? "Waking the phone…" : "Putting the phone to sleep…");
        if (wantOn) {
            PinSync.ensure(act, null); // the phone types the saved PIN after waking; make sure it has it (once per run of the app)
        }
        sendPower(wantOn, 0);
    }

    private void sendPower(final boolean wantOn, final int attempt) {
        final String target = wantOn ? PhonePower.WAKE : PhonePower.SLEEP;
        Call.run(act, "POST", target, 30000, (ok, text, json) -> {
            long now = SystemClock.elapsedRealtime();
            String what = wantOn ? "Wake" : "Sleep";
            if (json != null && json.has("ds")) {
                phoneDisplay = json.optInt("ds", phoneDisplay);
            }
            lastPowerText = json != null && json.has("how") ? what + ": " + json.optString("how")
                    : (ok ? what + ": done" : what + " failed: " + text);
            // round 61 (R2): not a Wake that Close app overtook; round 76 (F30): nor one whose tab was left meanwhile
            if (!ok && attempt == 0 && json == null && !(wantOn && (sharingOff || !shown))) {
                // no answer at all (a network hiccup): once more. An answer from the phone that says no is NOT repeated:
                // pressing the power key again could undo a Sleep that was only slow.
                act.ui.postDelayed(() -> {
                    if (wantOn && (sharingOff || !shown)) {
                        power.failed(SystemClock.elapsedRealtime());
                        if (sharingOff) {
                            power.forceOff();
                        }
                        phoneOn = power.on();
                        return;
                    }
                    sendPower(wantOn, 1);
                }, 500);
                return;
            }
            PhonePower.Change change = null;
            if (ok) {
                change = power.confirmed(json != null && json.has("on") ? json.optBoolean("on") : wantOn, now);
            } else {
                power.failed(now);
            }
            if (sharingOff) {
                power.forceOff(); // the answer to a press from before the app: its Close app came after it and has the last word
            }
            phoneOn = power.on();
            if (!shown) {
                return;
            }
            paintBars();
            if (sharingOff) {
                return;
            }
            if (change == PhonePower.Change.WENT_OFF) {
                sleptAt = now;
                phoneWentOff();
            } else if (change == PhonePower.Change.WOKE) {
                phoneWokeUp();
            } else {
                setStatus(text);
                Toast.makeText(act, text, Toast.LENGTH_LONG).show();
            }
        });
    }

    /** An answer about the phone's screen (the state timer, or a picture): see PhonePower for why some are not believed. */
    private void applyPoll(boolean on) {
        boolean was = phoneOn;
        PhonePower.Change change = power.poll(on, SystemClock.elapsedRealtime());
        phoneOn = power.on();
        if (phoneOn != was) {
            paintBars(); // (pictures arrive many times a second: only repaint when something changed)
        }
        if (change == PhonePower.Change.WENT_OFF) {
            phoneWentOff();
        } else if (change == PhonePower.Change.WOKE) {
            phoneWokeUp();
        }
    }

    /**
     * The phone's screen is off (it was put to sleep, or fell asleep by itself). Say so and stop the video, instead of
     * leaving the last picture up as if the phone were awake: screenrecord sends nothing while the display is off, so
     * nothing else would ever tell this tab, and Sleep looked as if it had done nothing.
     */
    private void phoneWentOff() {
        waitingForScreen = true;
        if (mode == 0) {
            stopVideo();
            hideStill();
        }
        showOff();
    }

    /** The phone's display state as words (see Screen.displayState on the phone). */
    private static String displayName(int ds) {
        switch (ds) {
            case 1:
                return "off";
            case 2:
                return "on";
            case 3:
                return "dozing (Always-On Display)";
            case 4:
                return "dozing, suspended";
            case 5:
                return "VR";
            case 6:
                return "on, suspended";
            default:
                return "unknown";
        }
    }

    /**
     * The phone's screen is off: black out the picture (the last frame would be a bright lock screen that looks like a
     * phone that is still on) and say so, in words that fit the display state the phone reported.
     */
    private void showOff() {
        if (cover != null) {
            cover.setVisibility(View.VISIBLE);
        }
        if (hud != null) {
            hud.setText(""); // the speed numbers of a stream that has stopped
        }
        if (phoneDisplay == 3 || phoneDisplay == 4) {
            showNote("The phone is asleep, but its Always-On Display is showing.\nTap Wake.");
            setStatus("The phone is asleep (Always-On Display).");
        } else if (phoneDisplay == 2 || phoneDisplay == 6) {
            showNote("Android says the phone is asleep, but its display is on.\nTap Wake.");
            setStatus("The phone says it is asleep, but its display is on.");
        } else {
            showNote("The phone's screen is off.\nTap Wake.");
            setStatus("The phone's screen is off.");
        }
    }

    private void hideOff() {
        if (cover != null) {
            cover.setVisibility(View.GONE);
        }
        if (note != null) {
            note.setVisibility(View.GONE);
        }
    }

    /** The phone's screen is on again: bring the picture back. */
    private void phoneWokeUp() {
        if (!waitingForScreen) {
            return;
        }
        waitingForScreen = false;
        hideOff();
        if (shown && mode == 0 && video == null && surfaceReady) {
            setStatus("Starting video…");
            startVideo();
        } else if (shown && mode == 1) {
            kickPictures(); // round 55 (T3): pictures mode waited at the slow pace for the phone's screen
        }
    }

    // ------------------------------------------------------------ PIN and settings panels

    private void showPin() {
        if (!phoneOn) {
            wake();
        }
        View pad = PinPad.build(act, new PinPad.Done() {
            @Override
            public void unlock(String pin) {
                hideOverlay();
                woke = true;
                sendPin(pin);
            }

            @Override
            public void cancel() {
                hideOverlay();
            }
        });
        showOverlay(pad, true);
    }

    private void sendPin(final String pin) {
        setStatus("Entering the PIN…");
        new Thread(() -> {
            byte[] bytes = pin.getBytes(StandardCharsets.UTF_8);
            String msg;
            try {
                String host = Net.phoneHost(act);
                if (host.isEmpty()) {
                    throw new IOException("The tablet is not on the phone's hotspot.");
                }
                try (ByteArrayInputStream in = new ByteArrayInputStream(bytes)) {
                    Client.Resp r = Client.put(host, "/screen/pin", Cfg.token(act), in, bytes.length, null);
                    msg = r.body;
                    try {
                        JSONObject j = new JSONObject(r.body);
                        msg = j.has("err") ? j.optString("err") : j.optString("out", r.body);
                    } catch (JSONException plain) {
                        // not JSON: show it as it came
                    }
                }
            } catch (IOException e) {
                msg = "Couldn't reach the phone: " + Client.say(e);
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
            final String fMsg = msg;
            act.ui.post(() -> {
                setStatus(fMsg);
                phoneLocked = !fMsg.startsWith("Unlocked") && !fMsg.contains("already unlocked");
                paintBars();
            });
        }, "linkmeter-pin").start();
    }

    private void showAdvanced() {
        if (advanced != null) {
            return;
        }
        advanced = new AdvancedPanel(act, prefs, new AdvancedPanel.Host() {
            @Override
            public void tabletAwakeChanged() {
                applyAwake();
            }

            @Override
            public String versionsText() {
                String mine = Updater.versionName(act);
                String theirs = phoneVersion == null ? "has not answered yet"
                        : phoneVersion.isEmpty() ? "has an older build" : "has " + phoneVersion;
                String t = "LinkMeter " + mine + " on this tablet, the phone " + theirs + ".";
                if (phoneVersion != null && !phoneVersion.equals(mine)) {
                    t += " The builds differ: put the newest on the tablet, then " + PHONE + " tab > Update the phone.";
                }
                return t;
            }

            @Override
            public String awakeText() {
                return act.awakeReport();
            }

            @Override
            public void closed(boolean video, boolean power) {
                hideOverlay();
                applyAwake(); // "Reset all" may have changed the tablet's keep-awake choice
                if (power && !sharingOff) {
                    beginProfile();
                }
                if (video) {
                    mode = prefs.mode();
                    fellBack = false;
                    tuneOff = false;
                    paintChips();
                    if (shown) {
                        applyMode();
                    }
                } else {
                    paintChips();
                }
            }

            @Override
            public void restorePhone() {
                endProfile(true);
            }

            @Override
            public String diagnostics() {
                return diagnosticsText();
            }

            @Override
            public void testKeyboard() {
                KeyboardTest.show(act, prefs);
            }

            @Override
            public String phoneText() {
                return profileText.isEmpty() ? "Asking the phone…" : profileText;
            }

            @Override
            public void copy(String text) {
                ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("LinkMeter", text));
                    Toast.makeText(act, "Copied.", Toast.LENGTH_SHORT).show();
                }
            }
        });
        showOverlay(advanced.view(), false);
        Call.run(act, "GET", "/screen/profile", 8000, (ok, text, json) -> {
            profileText = text;
            if (advanced != null) {
                advanced.setPhoneText(text);
            }
        });
    }

    /** Everything useful for a bug report, in one block. */
    private String diagnosticsText() {
        String version = "?";
        try {
            version = act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            // keep the question mark
        }
        List<String> decs = VideoStream.decoders();
        StringBuilder sb = new StringBuilder();
        sb.append("LinkMeter ").append(version).append(" on ").append(Build.MODEL).append(", Android ")
                .append(Build.VERSION.RELEASE).append('\n');
        sb.append("Phone app: ").append(phoneVersion == null ? "the phone has not answered yet"
                : phoneVersion.isEmpty() ? "version not reported (the phone has an older build than this tablet)"
                : phoneVersion.equals(version) ? phoneVersion + " (same as this tablet)"
                : phoneVersion + " (this tablet has " + version + ")").append('\n');
        sb.append("Mode: ").append(mode == 0 ? "live video" : "still pictures").append(fellBack ? " (fell back)" : "")
                .append(", preset ").append(ScreenPrefs.PRESETS[prefs.preset()])
                .append(": video ").append(prefs.vidWidth()).append(" px at ").append(prefs.vidKbps()).append(" kbit/s, pictures ")
                .append(prefs.picWidth()).append(" px quality ").append(prefs.picQuality()).append('\n');
        sb.append("Video engine: ").append(engineText.isEmpty() ? "not reported (an older phone build uses screenrecord)" : engineText)
                .append(" (asked for: ").append(prefs.builtInEngine() ? "built-in" : "screenrecord").append(", ")
                .append(prefs.vidFps() == 0 ? "no frame-rate cap (at most 60 fps with the built-in engine)" : "at most " + prefs.vidFps() + " fps").append(", smart bitrate ")
                .append(prefs.smartBitrate() ? "on" : "off").append(")\n");
        sb.append("Phone screen at 60 Hz while sharing: ").append(!prefs.mirror60() ? "off (Options)" : MirrorRatePlan.helpsAt(prefs.vidFps()) ? "on (the phone reports it in its probe, \"Screen tab 60 Hz\")" : "on, not used at " + prefs.vidFps() + " fps (it helps with no cap, 60 or 20 fps)").append("\n");
        sb.append("Phone panel off while sharing: ").append(!prefs.mirrorPanelOff() ? "off (Options)" : panelText.isEmpty() ? "asked for, no answer yet" : panelText).append("\n");
        sb.append("Low-delay tuning: ").append(ScreenPrefs.FIX_NAMES[prefs.lowDelay()])
                .append(tuneOff ? " (switched off for this visit because the decoder showed nothing)" : "").append('\n');
        sb.append(diagText.isEmpty() ? "Stream: not started yet" : diagText).append('\n');
        sb.append("Now: ").append(fps).append(" fps, ").append(kbps).append(" kbit/s, peak ").append(peak).append(" kbit/s\n");
        sb.append(act.awakeReport()).append('\n');
        sb.append("Last \"Hotspot on\" from this tablet: ").append(HotspotJoin.last.isEmpty() ? "none yet" : HotspotJoin.last).append('\n');
        sb.append("Touch channel: ").append(ctlText).append('\n');
        sb.append("Phone screen: ").append(phoneOn ? "on" : "off").append(phoneLocked ? ", locked" : "").append('\n');
        sb.append("Phone says: ").append(lastPollAwake == null ? "nothing yet" : (lastPollAwake ? "awake" : "asleep"))
                .append(", display ").append(displayName(phoneDisplay)).append('\n');
        sb.append("Last Sleep/Wake: ").append(lastPowerText.isEmpty() ? "none yet" : lastPowerText).append('\n');
        sb.append("Last video problem: ").append(lastError.isEmpty() ? "none" : lastError).append('\n');
        sb.append("Video restarts because a picture arrived damaged: ").append(resyncs).append('\n');
        sb.append("Sharp still pictures fetched from the phone this visit: ").append(stillsFetched).append('\n');
        // round 44 (Mica F12): how often the video started again after it ended, and how often it came back after pictures
        sb.append("Video starts again after it ended: ").append(retryCount).append(", back to video after still pictures: ")
                .append(returnCount).append('\n');
        sb.append("Phone settings: ").append(profileText).append('\n');
        String ime = Settings.Secure.getString(act.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        sb.append("Keyboard: ").append(ime == null || ime.isEmpty() ? "app unknown" : ime).append(", Type field ")
                .append(typingView.report()).append('\n');
        sb.append("Decoders on this tablet: ").append(decs.isEmpty() ? "none found" : decs.toString());
        return sb.toString();
    }
}
