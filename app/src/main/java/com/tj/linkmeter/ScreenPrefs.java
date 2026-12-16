package com.tj.linkmeter;

import android.content.Context;

/**
 * Tablet: the remote screen's settings, their defaults and the quality presets. Stored through Cfg.
 * A preset sets four numbers (video width and bitrate, picture width and quality); changing any of them by
 * hand makes the preset "Custom" unless the numbers happen to match another preset.
 */
final class ScreenPrefs {
    static final String[] PRESETS = QualityPresets.NAMES;
    private static final int[] P_VID_W = QualityPresets.VID_W;
    private static final int[] P_VID_K = QualityPresets.VID_K;
    private static final int[] P_PIC_W = QualityPresets.PIC_W;
    private static final int[] P_PIC_Q = QualityPresets.PIC_Q;

    /** Steps offered by the sliders. The phone never encodes below 500 kbit/s (Screen.java), so a lower step would only be a copy of the first. */
    static final int[] WIDTHS = {288, 360, 432, 540, 630, 720, 900, 1080};
    static final int[] KBPS = {500, 800, 1000, 1500, 2000, 3000, 4000, 5000, 6000, 8000, 10000, 12000};
    /** Pictures per second in Pictures mode; 0 = as fast as the phone can. */
    static final int[] PIC_FPS = {0, 1, 2, 4, 8};
    /** Minutes the phone's screen stays on while the remote screen is open; 0 = leave the phone's timeout alone. */
    static final int[] KEEP_MIN = {0, 1, 2, 5, 10, 30};
    static final String[] DIM_NAMES = {"Lowest", "Very low", "Low", "Don't change"};
    static final int[] DIM_LEVEL = {0, 13, 38, -1};
    static final String[] FIX_NAMES = {"Automatic", "Always", "Never"};

    private final Context c;

    ScreenPrefs(Context c) {
        this.c = c.getApplicationContext();
    }

    // ------------------------------------------------------------ picture

    /** 0 = live video, 1 = still pictures. */
    int mode() {
        return Cfg.getInt(c, "scrMode", 0);
    }

    void setMode(int m) {
        Cfg.setInt(c, "scrMode", m);
    }

    int preset() {
        return Math.max(0, Math.min(4, Cfg.getInt(c, "scrPreset", 2)));
    }

    /**
     * Chooses a preset. The user's own numbers (Custom) are kept apart, so choosing a preset does not lose them and Custom can be
     * chosen again; choosing Custom when there are no custom numbers does nothing.
     */
    void setPreset(int p) {
        if (p == QualityPresets.CUSTOM) {
            if (hasCustom()) {
                Cfg.setInt(c, "vidW", Cfg.getInt(c, "cVidW", 0));
                Cfg.setInt(c, "vidK", Cfg.getInt(c, "cVidK", 0));
                Cfg.setInt(c, "picW", Cfg.getInt(c, "cPicW", 0));
                Cfg.setInt(c, "picQ", Cfg.getInt(c, "cPicQ", 0));
                Cfg.setInt(c, "scrPreset", p);
            }
            return;
        }
        if (preset() == QualityPresets.CUSTOM) {
            saveCustom(); // leaving Custom: the numbers are about to be overwritten, so keep them (also those an older version left)
        }
        Cfg.setInt(c, "scrPreset", p);
        if (p >= 0 && p < P_VID_W.length) {
            Cfg.setInt(c, "vidW", P_VID_W[p]);
            Cfg.setInt(c, "vidK", P_VID_K[p]);
            Cfg.setInt(c, "picW", P_PIC_W[p]);
            Cfg.setInt(c, "picQ", P_PIC_Q[p]);
        }
    }

    private void matchPreset() {
        int found = QualityPresets.match(vidWidth(), vidKbps(), picWidth(), picQuality());
        Cfg.setInt(c, "scrPreset", found);
        if (found == QualityPresets.CUSTOM) {
            saveCustom();
        }
    }

    /** The four numbers as they are now, kept as the user's own (Custom) in keys no preset touches. */
    private void saveCustom() {
        Cfg.setInt(c, "cVidW", vidWidth());
        Cfg.setInt(c, "cVidK", vidKbps());
        Cfg.setInt(c, "cPicW", picWidth());
        Cfg.setInt(c, "cPicQ", picQuality());
    }

    /** True when the user has numbers of their own (Custom) that the quality chip can go back to. */
    boolean hasCustom() {
        return Cfg.getInt(c, "cVidW", 0) > 0;
    }

    int vidWidth() {
        return Cfg.getInt(c, "vidW", P_VID_W[2]);
    }

    void setVidWidth(int v) {
        Cfg.setInt(c, "vidW", v);
        matchPreset();
    }

    int vidKbps() {
        return Math.max(KBPS[0], Cfg.getInt(c, "vidK", P_VID_K[2])); // never below what the phone uses (an older version offered 300)
    }

    void setVidKbps(int v) {
        Cfg.setInt(c, "vidK", v);
        matchPreset();
    }

    int picWidth() {
        return Cfg.getInt(c, "picW", P_PIC_W[2]);
    }

    void setPicWidth(int v) {
        Cfg.setInt(c, "picW", v);
        matchPreset();
    }

    int picQuality() {
        return Cfg.getInt(c, "picQ", P_PIC_Q[2]);
    }

    void setPicQuality(int v) {
        Cfg.setInt(c, "picQ", v);
        matchPreset();
    }

    /** Index into PIC_FPS. */
    int picFpsIndex() {
        return Math.max(0, Math.min(PIC_FPS.length - 1, Cfg.getInt(c, "picF", 0)));
    }

    void setPicFpsIndex(int i) {
        Cfg.setInt(c, "picF", i);
    }

    /** Frames per second the phone's built-in encoder makes at most (0 = no cap). A lower number means less work for both devices. */
    static final int[] FPS = {10, 15, 20, 30, 45, 60, 0};

    int vidFps() {
        return Cfg.getInt(c, "vidFps", 60); // a still screen makes no pictures at all, so a high cap costs nothing there; it is what makes scrolling smooth
    }

    void setVidFps(int v) {
        Cfg.setInt(c, "vidFps", v);
    }

    /** The phone's own video engine (a cap on frames per second, exact pictures, a bitrate that follows the link). On unless the user turns it off. */
    boolean builtInEngine() {
        return Cfg.getBool(c, "builtIn", true);
    }

    void setBuiltInEngine(boolean v) {
        Cfg.setBool(c, "builtIn", v);
    }

    /** EXPERIMENTAL. 1 = ask the phone for H.265 video (fewer bits for the same picture; used only if this tablet has an H.265 decoder). */
    int codec() {
        return Cfg.getInt(c, "vidCodec", 0);
    }

    void setCodec(int v) {
        Cfg.setInt(c, "vidCodec", v);
    }

    /** EXPERIMENTAL. Variable bitrate in the phone's encoder instead of constant: sharper when the picture changes a lot, but can spike. */
    boolean vbr() {
        return Cfg.getBool(c, "vidVbr", false);
    }

    void setVbr(boolean v) {
        Cfg.setBool(c, "vidVbr", v);
    }

    /** The video query's codec part: H.265 only when asked for AND this tablet can decode it; variable bitrate when asked for. */
    String codecQuery() {
        return (codec() == 1 && VideoStream.hasDecoder("video/hevc") ? "&codec=hevc" : "") + (vbr() ? "&vbr=1" : "");
    }

    /** Play the phone's sound on the tablet while an app is shown (PhoneSound). On by default: an app without its sound is half an app. */
    boolean appSound() {
        return Cfg.getBool(c, "appSound", true);
    }

    void setAppSound(boolean v) {
        Cfg.setBool(c, "appSound", v);
    }

    /**
     * Round 50 (Tj: "share copy and paste between phone and tablet"): what is copied on the phone while Run app or the Screen tab shows
     * it goes on the tablet's clipboard at once, and what was copied on the tablet goes to the phone's when you come back to Run app or
     * the Screen tab. On by default; the Clipboard button of Run app does the same by hand either way.
     */
    boolean clipShare() {
        return Cfg.getBool(c, "clipShare", true);
    }

    void setClipShare(boolean v) {
        Cfg.setBool(c, "clipShare", v);
    }

    /** Round 50: the time (ClipDescription.getTimestamp) of the newest tablet copy already handled. Only a time, never the text. */
    long clipSeenTs() {
        try {
            return Long.parseLong(Cfg.getStr(c, "clipSeenTs", "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    void setClipSeenTs(long ts) {
        Cfg.setStr(c, "clipSeenTs", Long.toString(ts));
    }

    /** Round 47: the Run app's numbers (fps, rates, Wi-Fi, the phone's side) shown on the picture. Off by default; remembered. */
    boolean runStats() {
        return Cfg.getBool(c, "runStats", false);
    }

    void setRunStats(boolean v) {
        Cfg.setBool(c, "runStats", v);
    }

    /** Round 43 (Tj): the phone's screen at 60 Hz while it is shared here, put back after (the phone's MirrorRate). On by default. */
    boolean mirror60() {
        return Cfg.getBool(c, "mirror60", true);
    }

    void setMirror60(boolean v) {
        Cfg.setBool(c, "mirror60", v);
    }

    /** EXPERIMENTAL. While the phone's own screen is shared on the tablet: switch the phone's display panel off, the phone stays awake (scrcpy's "turn screen off"). */
    boolean mirrorPanelOff() {
        return Cfg.getBool(c, "mirrorPanelOff", false);
    }

    void setMirrorPanelOff(boolean v) {
        Cfg.setBool(c, "mirrorPanelOff", v);
    }

    /** How big an app shown on the tablet looks, in percent of a native tablet app (see {@link #appDensity}). */
    static final int[] APP_SIZES = {85, 100, 115, 135};
    static final String[] APP_SIZE_NAMES = {"Smaller", "Native", "Larger", "Largest"};

    int appSizePct() {
        return Cfg.getInt(c, "appSizePct", 100);
    }

    void setAppSizePct(int v) {
        Cfg.setInt(c, "appSizePct", v);
    }

    /** While an app is shown: set the phone's own screen density to the app display's, so the app's text is not about 2.4 times too big (see AppSession). */
    boolean appMatchDensity() {
        return Cfg.getBool(c, "appDens", false); // off: it did not fix the big text in the field and changes the whole phone while an app runs
    }

    void setAppMatchDensity(boolean v) {
        Cfg.setBool(c, "appDens", v);
    }

    /** The system text size while an app is shown: -1 = the same as this tablet's own, 0 = leave the phone's, else a percent (see AppSession). */
    static final int[] APP_TEXT = {-1, 0, 100, 80, 60, 40};
    static final String[] APP_TEXT_NAMES = {"As on this tablet", "Phone's own", "100%", "80%", "60%", "40%"};

    int appTextPct() {
        return Cfg.getInt(c, "appText", -1);
    }

    void setAppTextPct(int v) {
        Cfg.setInt(c, "appText", v);
    }

    /**
     * The words (see {@link RealScreenRules}) that name the apps Run app must NOT give a display of its own: they are opened on the phone's
     * own screen and shown the way the phone's screen is shared. Novig by default (it refused the phone's location on a display of its own).
     * An empty text is the user's choice too: every app gets its own display.
     */
    String realScreenWords() {
        return Cfg.getStr(c, "realScreenWords", RealScreenRules.DEFAULT_WORDS);
    }

    void setRealScreenWords(String v) {
        Cfg.setStr(c, "realScreenWords", RealScreenRules.normalize(v));
    }

    /** Switch the phone's location on by itself while Kalshi or Novig is shown, and off again when it is left. */
    boolean appLocationAuto() {
        return Cfg.getBool(c, "appLocAuto", true);
    }

    void setAppLocationAuto(boolean v) {
        Cfg.setBool(c, "appLocAuto", v);
    }

    /** The phone's lock-screen PIN, kept here so it can be shown and changed, and sent to the phone ({@link PinSync}); "" = none. */
    String phonePin() {
        return Cfg.getStr(c, "phonePin", "");
    }

    void setPhonePin(String v) {
        Cfg.setStr(c, "phonePin", v == null ? "" : v);
    }

    /** While an app is shown on the tablet: show pure black at the lowest brightness on the phone's own screen (the phone stays awake). */
    boolean appBlackScreen() {
        return Cfg.getBool(c, "appDark", false);
    }

    void setAppBlackScreen(boolean v) {
        Cfg.setBool(c, "appDark", v);
    }

    /** EXPERIMENTAL. While an app is shown on the tablet: switch the phone's display panel off, the phone itself stays awake (not tried on every phone). */
    boolean appPanelOff() {
        return Cfg.getBool(c, "appPanelOff", true); // on unless the user turned it off: the phone's screen is dark as much as possible
    }

    void setAppPanelOff(boolean v) {
        Cfg.setBool(c, "appPanelOff", v);
    }

    /** Let the phone lower the video bitrate by itself while the link is too slow, and raise it again (up to the limit chosen here). */
    boolean smartBitrate() {
        return Cfg.getBool(c, "smartRate", true);
    }

    void setSmartBitrate(boolean v) {
        Cfg.setBool(c, "smartRate", v);
    }

    /** Index into FIX_NAMES: whether the video header is rewritten so the decoder does not hold pictures back. */
    int lowDelay() {
        return Math.max(0, Math.min(2, Cfg.getInt(c, "lowDelay", 0)));
    }

    void setLowDelay(int v) {
        Cfg.setInt(c, "lowDelay", v);
    }

    /** Name of the video decoder to use; empty = the tablet's default. */
    String decoder() {
        return Cfg.getStr(c, "decoder", "");
    }

    void setDecoder(String name) {
        Cfg.setStr(c, "decoder", name);
    }

    /** Show a crisp still picture whenever the phone's screen stops changing. */
    boolean stillImage() {
        return Cfg.getBool(c, "still", true);
    }

    void setStillImage(boolean v) {
        Cfg.setBool(c, "still", v);
    }

    boolean showStats() {
        return Cfg.getBool(c, "stats", true);
    }

    /**
     * The Type button's keyboard works as in any text field: suggestions and glide (swipe) typing are available. Off = exactly the
     * letters that are tapped, one by one (for codes, addresses and passwords).
     */
    boolean keyboardSuggestions() {
        return Cfg.getBool(c, "kbSuggest", true);
    }

    void setKeyboardSuggestions(boolean v) {
        Cfg.setBool(c, "kbSuggest", v);
    }

    /**
     * Ask the keyboard not to learn what is typed with the Type button (keyboards show their incognito mode). Off by default: some
     * keyboards switch glide typing off while they are incognito.
     */
    boolean keyboardIncognito() {
        return Cfg.getBool(c, "kbIncognito", false);
    }

    void setKeyboardIncognito(boolean v) {
        Cfg.setBool(c, "kbIncognito", v);
    }

    /**
     * Round 39 (M4): an app kept on the phone's own screen (Novig, RealScreenRules) is a tall phone picture; the tablet turns upright
     * while it is shown so that picture is as big as the tablet can make it. Only the tablet turns: nothing on the phone changes.
     */
    boolean realUpright() {
        return Cfg.getBool(c, "realUpright", true);
    }

    void setRealUpright(boolean v) {
        Cfg.setBool(c, "realUpright", v);
    }

    /**
     * Round 39: the phone's animations while the Run app shows an app on a display of its own. 0 as they are, 1 all off, 2 (default) off
     * but the apps' own animations at a tenth of their time, so spinners still turn (Muse's Phase 1 follow-up). Never for Novig.
     */
    int appMotionMode() {
        return Math.max(0, Math.min(2, Cfg.getInt(c, "appMotionMode", 2)));
    }

    void setAppMotionMode(int v) {
        Cfg.setInt(c, "appMotionMode", Math.max(0, Math.min(2, v)));
    }

    /** What the video request says: "" (as they are), "&mo=1" or "&mo=2" (an older phone ignores it). */
    String motionQuery() {
        int m = appMotionMode();
        return m == 0 ? "" : "&mo=" + m;
    }

    /**
     * Run app: the tablet's keyboard opens by itself when a text field in the app wants one, and closes when it no longer does, as in an
     * app installed on the tablet. While an app is shown the phone's own keyboard is LinkMeter's (it only reports what the field wants and
     * types what the tablet sends); the phone's usual keyboard is put back when the app is closed. On by default; off = the Type button only.
     */
    boolean appAutoKeyboard() {
        return Cfg.getBool(c, "appAutoKb", true);
    }

    void setAppAutoKeyboard(boolean v) {
        Cfg.setBool(c, "appAutoKb", v);
    }

    void setShowStats(boolean v) {
        Cfg.setBool(c, "stats", v);
    }

    // ------------------------------------------------------------ this tablet while remote

    /**
     * Keep this tablet's own screen on and bright while the remote screen is open. Watching the phone does not
     * touch the tablet, so without this the tablet dims and turns off after its normal screen timeout.
     */
    boolean tabletAwake() {
        return Cfg.getBool(c, "tabAwake", true);
    }

    void setTabletAwake(boolean v) {
        Cfg.setBool(c, "tabAwake", v);
    }

    // ------------------------------------------------------------ the phone while remote

    /** Index into KEEP_MIN. */
    int keepIndex() {
        return Math.max(0, Math.min(KEEP_MIN.length - 1, Cfg.getInt(c, "keepIdx", 2)));
    }

    void setKeepIndex(int i) {
        Cfg.setInt(c, "keepIdx", i);
    }

    /** Index into DIM_NAMES. */
    int dimIndex() {
        return Math.max(0, Math.min(DIM_NAMES.length - 1, Cfg.getInt(c, "dimIdx", 0)));
    }

    void setDimIndex(int i) {
        Cfg.setInt(c, "dimIdx", i);
    }

    boolean sleepOnLeave() {
        return Cfg.getBool(c, "sleepLeave", true);
    }

    void setSleepOnLeave(boolean v) {
        Cfg.setBool(c, "sleepLeave", v);
    }

    boolean tapToWake() {
        return Cfg.getBool(c, "tapWake", true);
    }

    void setTapToWake(boolean v) {
        Cfg.setBool(c, "tapWake", v);
    }

    /** The query for the phone's profile call: how long to keep the screen on and how bright to leave it. */
    String profileQuery() {
        return "keep=" + (KEEP_MIN[keepIndex()] * 60000L) + "&dim=" + DIM_LEVEL[dimIndex()];
    }

    /** Puts every remote screen setting back to its default. */
    void reset() {
        setPreset(2);
        Cfg.setInt(c, "cVidW", 0); // a reset forgets the user's own numbers too
        Cfg.setInt(c, "cVidK", 0);
        Cfg.setInt(c, "cPicW", 0);
        Cfg.setInt(c, "cPicQ", 0);
        setMode(0);
        setPicFpsIndex(0);
        setLowDelay(0);
        setDecoder("");
        setStillImage(true);
        setShowStats(true);
        setKeyboardSuggestions(true);
        setKeyboardIncognito(false);
        setKeepIndex(2);
        setDimIndex(0);
        setSleepOnLeave(true);
        setTapToWake(true);
        setTabletAwake(true);
    }
}
