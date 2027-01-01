package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * The remote screen's advanced settings, drawn inside the app over the picture (a dialog would pull the
 * system bars back in full screen). Changes are saved at once; the picture is restarted, or the phone
 * told, only when the panel is closed, so moving a slider does not restart anything.
 */
final class AdvancedPanel {
    interface Host {
        /** The panel was closed: video settings and/or the phone options changed. */
        void closed(boolean video, boolean power);

        /** Put the phone's screen settings back right now. */
        void restorePhone();

        /** The "keep this tablet's screen on" choice changed: apply it now. */
        void tabletAwakeChanged();

        /** Which LinkMeter builds the tablet and the phone run (a phone left on an older build explains a lot). */
        String versionsText();

        /** What this tablet is doing about its own screen timeout right now. */
        String awakeText();

        String diagnostics();

        /** Opens the keyboard test (a plain text box next to the Type button's field). */
        void testKeyboard();

        String phoneText();

        void copy(String text);
    }

    private static final int[] PIC_QUALITY = {20, 30, 40, 50, 60, 70, 80, 90};

    private final Context c;
    private final ScreenPrefs prefs;
    private final Host host;
    private final ScrollView view;
    private boolean dirtyVideo;
    private boolean dirtyPower;
    private TextView phoneInfo;

    AdvancedPanel(Context c, ScreenPrefs prefs, Host host) {
        this.c = c;
        this.prefs = prefs;
        this.host = host;
        view = new ScrollView(c);
        view.setBackgroundColor(0xF2101214);
        view.setClickable(true);
        build();
    }

    View view() {
        return view;
    }

    /** Shows the phone's answer about its screen settings (called when it arrives). */
    void setPhoneText(String t) {
        if (phoneInfo != null) {
            phoneInfo.setText(t);
        }
    }

    /** Rebuilds after the current touch has finished (a control must not remove itself while handling its own touch). */
    private void rebuildLater() {
        view.post(this::rebuild);
    }

    private void rebuild() {
        final int y = view.getScrollY();
        build();
        view.post(() -> view.scrollTo(0, y));
    }

    private TextView heading(String s) {
        TextView t = Ui.text(c, s, 15, Ui.FG, true);
        t.setPadding(0, Ui.dp(c, 16), 0, Ui.dp(c, 2));
        return t;
    }

    private TextView note(String s) {
        return Ui.text(c, s, 11, Ui.DIM, false);
    }

    private static int nearest(int[] arr, int v) {
        int best = 0;
        for (int i = 1; i < arr.length; i++) {
            if (Math.abs(arr[i] - v) < Math.abs(arr[best] - v)) {
                best = i;
            }
        }
        return best;
    }

    private static String kbps(int k) {
        return k < 1000 ? k + " kbit/s" : String.format(Locale.US, "%.1f Mbit/s", k / 1000f).replace(".0 ", " ");
    }

    /** A row of buttons of which one is selected. */
    private LinearLayout choice(String[] names, int selected, final IntConsumer pick) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final Button[] bs = new Button[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Button b = Ui.button(c, names[i], v -> {
                pick.accept(idx);
                for (int j = 0; j < bs.length; j++) {
                    Ui.paintChoice(bs[j], j == idx);
                }
            });
            b.setTextSize(12);
            b.setPadding(0, 0, 0, 0);
            Ui.paintChoice(b, i == selected);
            bs[i] = b;
            row.addView(b, Ui.weightTall());
        }
        return row;
    }

    /** A slider over a list of values; the value is saved when the finger lifts. */
    private View slider(final String title, final int[] values, int current, final java.util.function.Function<Integer, String> fmt,
            final IntConsumer set) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        final TextView label = Ui.text(c, title + ": " + fmt.apply(values[nearest(values, current)]), 13, Ui.FG, false);
        box.addView(label, Ui.lp(c, 8));
        SeekBar sb = new SeekBar(c);
        sb.setMax(values.length - 1);
        sb.setProgress(nearest(values, current));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                label.setText(title + ": " + fmt.apply(values[p]));
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                set.accept(values[s.getProgress()]);
                rebuildLater(); // a preset may now read "Custom"
            }
        });
        box.addView(sb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private CheckBox check(String text, boolean on, final java.util.function.Consumer<Boolean> set) {
        CheckBox cb = new CheckBox(c);
        cb.setText(text);
        cb.setTextColor(Ui.FG);
        cb.setTextSize(13);
        cb.setChecked(on);
        cb.setOnCheckedChangeListener((v, checked) -> set.accept(checked));
        return cb;
    }

    private void build() {
        view.removeAllViews();
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(c, 14);
        col.setPadding(pad, pad, pad, pad * 2);

        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.addView(Ui.text(c, "Remote screen options", 18, Ui.FG, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(Ui.button(c, "Done", v -> finish()));
        col.addView(top);
        col.addView(note(host.versionsText()), Ui.lp(c, 2));

        // ---------------------------------------------------------------- picture
        col.addView(heading("Picture"));
        col.addView(choice(new String[] {"Live video", "Still pictures"}, prefs.mode(), i -> {
            prefs.setMode(i);
            dirtyVideo = true;
        }));
        col.addView(note("Live video is smooth. Still pictures is the fallback: one picture after another, "
                + "slower but it works everywhere."), Ui.lp(c, 2));

        col.addView(Ui.text(c, "Quality preset", 13, Ui.FG, false), Ui.lp(c, 10));
        // Custom is offered once the user has numbers of their own: choosing a preset must not be a way to lose them
        col.addView(choice(java.util.Arrays.copyOf(ScreenPrefs.PRESETS, prefs.hasCustom() ? 5 : 4), prefs.preset(), i -> {
            prefs.setPreset(i);
            dirtyVideo = true;
            rebuildLater();
        }));
        col.addView(note(prefs.preset() == 4 ? "Custom: the numbers below are your own. A preset replaces them, but Custom brings them back."
                : prefs.hasCustom() ? "A preset sets the four numbers below at once. Custom brings back your own numbers."
                : "A preset sets the four numbers below at once."), Ui.lp(c, 2));

        col.addView(slider("Video width", ScreenPrefs.WIDTHS, prefs.vidWidth(), v -> v + " px", v -> {
            prefs.setVidWidth(v);
            dirtyVideo = true;
        }));
        col.addView(slider("Video bitrate limit", ScreenPrefs.KBPS, prefs.vidKbps(), AdvancedPanel::kbps, v -> {
            prefs.setVidKbps(v);
            dirtyVideo = true;
        }));
        col.addView(note("The most the phone's video encoder will use. A lower number uses less data and the phone "
                + "works less. With the built-in engine and smart bitrate the phone goes below this by itself while "
                + "the Wi-Fi is too slow for it, and back up when it is not."), Ui.lp(c, 2));
        final int[] fpsIdx = new int[ScreenPrefs.FPS.length];
        int fpsAt = 5;
        for (int i = 0; i < fpsIdx.length; i++) {
            fpsIdx[i] = i;
            if (ScreenPrefs.FPS[i] == prefs.vidFps()) {
                fpsAt = i;
            }
        }
        col.addView(slider("Frames per second (at most)", fpsIdx, fpsAt, v -> ScreenPrefs.FPS[v] == 0 ? "no limit" : String.valueOf(ScreenPrefs.FPS[v]), v -> {
            prefs.setVidFps(ScreenPrefs.FPS[v]);
            dirtyVideo = true;
        }));
        col.addView(note("The phone makes pictures only while its screen changes, so 60 costs nothing on a still screen and makes "
                + "scrolling smoother; 30 saves a little battery while you scroll. Only the built-in engine can limit this."), Ui.lp(c, 2));
        col.addView(check("Built-in video engine (recommended)", prefs.builtInEngine(), v -> {
            prefs.setBuiltInEngine(v);
            dirtyVideo = true;
        }), Ui.lp(c, 8));
        col.addView(check("H.265 video (experimental)", prefs.codec() == 1, v -> {
            prefs.setCodec(v ? 1 : 0);
            dirtyVideo = true;
        }), Ui.lp(c, 8));
        col.addView(note(VideoStream.hasDecoder("video/hevc")
                ? "About a third fewer bits for the same picture than H.264, so it is sharper on a weak link, if the phone's encoder and this "
                + "tablet's decoder both do it well: the Information box says what was used, and if the phone cannot, H.264 is used and "
                + "says why. Some decoders hold H.265 pictures back a little longer: if the picture feels slower, switch it off. Built-in engine only."
                : "This tablet has no hardware H.265 decoder (only a slow software one), so H.264 is used."), Ui.lp(c, 2));
        col.addView(check("Variable bitrate (experimental)", prefs.vbr(), v -> {
            prefs.setVbr(v);
            dirtyVideo = true;
        }), Ui.lp(c, 8));
        col.addView(note("The phone's encoder spends more on a picture that changes a lot and less on one that hardly does: sharper for the "
                + "same average, but a scroll can briefly send more than a weak link carries. The default, constant bitrate, keeps every burst small. "
                + "Built-in engine only."), Ui.lp(c, 2));
        col.addView(check("Smart bitrate: follow the speed of the Wi-Fi", prefs.smartBitrate(), v -> {
            prefs.setSmartBitrate(v);
            dirtyVideo = true;
        }));
        col.addView(Ui.text(c, "Apps that stay on the phone's own screen", 13, Ui.FG, false), Ui.lp(c, 8));
        final EditText realBox = new EditText(c);
        realBox.setHint("words from the app's name or package, separated by commas");
        realBox.setText(prefs.realScreenWords());
        realBox.setTextColor(Ui.FG);
        realBox.setHintTextColor(Ui.DIM);
        realBox.setSingleLine(true);
        realBox.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int n) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int n) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                String before = prefs.realScreenWords();
                prefs.setRealScreenWords(s.toString());
                dirtyVideo |= !before.equals(prefs.realScreenWords()); // round 77: the phone gets the list with the Screen tab's video
            }
        });
        col.addView(realBox, Ui.lp(c, 4));
        col.addView(Ui.button(c, "Only these four (the default)", v -> realBox.setText(RealScreenRules.DEFAULT_WORDS)), Ui.lp(c, 4));
        col.addView(note("Novig, Polymarket, ProphetX and Kalshi are always on this list; add others behind them. "
                + "Run app normally gives an app a display of its own on the phone. A betting app that checks the phone's location can "
                + "take that for screen sharing or spoofing and refuse the location (Novig did). An app named here is NOT given a display: the phone "
                + "opens it on its own screen, the screen stays on (dimmed) and unlocked, and you see and touch that screen from here, the same "
                + "way as in the Screen tab. Nothing else of the phone is changed for it: no text size, density, black screen, panel off or sound "
                + "(the Sound button in the app's side panel turns the sound on). The picture is the phone's own shape, so on a wide tablet it "
                + "is narrower than an app on a display of its own. A word is part of the app's name or package, 3 letters or more "
                + "(for example: novig, kalshi). Applies the next time an app is opened. When you open one of them by hand in the Screen tab, the "
                + "picture changes to the plain screen recorder while it is in front (a short stop), and back half a minute after you leave it."), Ui.lp(c, 2));
        col.addView(Ui.text(c, "App size on this tablet", 13, Ui.FG, false), Ui.lp(c, 8));
        int sizeAt = 1;
        for (int i = 0; i < ScreenPrefs.APP_SIZES.length; i++) {
            if (ScreenPrefs.APP_SIZES[i] == prefs.appSizePct()) {
                sizeAt = i;
            }
        }
        col.addView(choice(ScreenPrefs.APP_SIZE_NAMES, sizeAt, i -> {
            prefs.setAppSizePct(ScreenPrefs.APP_SIZES[i]);
            dirtyVideo = true;
        }));
        col.addView(note("Native: an app lays itself out like one of this tablet's own apps (same text and button size). Smaller fits more on the "
                + "screen, Larger makes everything bigger. It applies the next time an app is started."), Ui.lp(c, 2));
        col.addView(Ui.text(c, "Text size in apps (the phone's system text size while an app is shown)", 13, Ui.FG, false), Ui.lp(c, 8));
        int textAt = 0;
        for (int i = 0; i < ScreenPrefs.APP_TEXT.length; i++) {
            if (ScreenPrefs.APP_TEXT[i] == prefs.appTextPct()) {
                textAt = i;
            }
        }
        col.addView(choice(ScreenPrefs.APP_TEXT_NAMES, textAt, i -> {
            prefs.setAppTextPct(ScreenPrefs.APP_TEXT[i]);
            dirtyVideo = true;
        }));
        col.addView(note("Some apps (Novig, Kalshi) draw text far bigger than its boxes, so it is cut off. This sets the phone's text size while "
                + "the app is shown and puts it back after. If the text is still too big, try a smaller number. It applies the next time an app starts "
                + "(the phone must have the same LinkMeter version: Phone tab > Update the phone)."), Ui.lp(c, 2));
        col.addView(check("Match the phone's screen density to the app (fixes text far too big)", prefs.appMatchDensity(), prefs::setAppMatchDensity), Ui.lp(c, 8));
        col.addView(note("Some apps size their text by the phone's own screen density, not the density of the display they run on, so on the tablet "
                + "the text came out about 2.4 times too big and clipped. While an app is shown the phone's screen density is set to the app's, "
                + "and put back a few seconds after you leave. If something looks wrong, turn this off."), Ui.lp(c, 2));
        col.addView(check("Turn the phone's location on by itself for Kalshi and Novig", prefs.appLocationAuto(), prefs::setAppLocationAuto), Ui.lp(c, 8));
        col.addView(note("On when the app opens, back to what it was when you leave the app or this feature. The Location button in the app's side bar "
                + "switches it by hand for any app."), Ui.lp(c, 2));
        col.addView(check("Sound from the phone while an app is shown", prefs.appSound(), prefs::setAppSound), Ui.lp(c, 8));
        col.addView(note("The phone sends what it plays (AAC, 128 kbit/s) and the tablet plays it; the phone's own speaker is silent meanwhile "
                + "(its notification sounds come to the tablet too). Silence sends nothing. If the sound does not start, a message says why. "
                + "Applies the next time an app is opened; the app's side panel has a Sound button to switch it off and on at once."), Ui.lp(c, 2));
        col.addView(check("Phone's screen at 60 Hz while it is shared", prefs.mirror60(), v -> {
            prefs.setMirror60(v);
            dirtyVideo = true;
        }), Ui.lp(c, 8));
        col.addView(note("The phone's screen draws 90 pictures a second and this tablet shows 60, so moving pictures step unevenly. "
                + "With this on, the phone runs its screen at 60 Hz while it is shared here and goes back to its own setting when you stop "
                + "(also after a drop or a restart). It is used with no frame-rate cap or at 60 or 20 fps, and not with the panel switched off. If you change "
                + "Motion smoothness on the phone while sharing, your choice is kept. Applies at the next start of the video."), Ui.lp(c, 2));
        col.addView(check("Switch the phone's screen panel off while its screen is shared (experimental)", prefs.mirrorPanelOff(), v -> {
            prefs.setMirrorPanelOff(v);
            dirtyVideo = true;
        }), Ui.lp(c, 8));
        col.addView(note("Shares the phone's own screen with the phone's display switched off (what scrcpy's \"turn screen off\" does): "
                + "the phone stays awake and unlocked, you see and use it here, and its screen is dark and uses less power. Applies at "
                + "the next start of the video. The panel is switched back on when you leave this tab, when LinkMeter starts, on any "
                + "Wake, and if the phone loses LinkMeter. Not every phone allows it: the Information box says what happened."), Ui.lp(c, 2));
        col.addView(check("Black screen on the phone while an app is shown", prefs.appBlackScreen(), prefs::setAppBlackScreen), Ui.lp(c, 8));
        col.addView(note("The app runs on a display of its own, so the phone's own screen is free. This shows pure black at the lowest "
                + "brightness there (nearly no power on an OLED screen) and keeps the phone awake, which the app needs. Double-tap the "
                + "phone's screen to leave it by hand; it also closes by itself when the app stops being shown."), Ui.lp(c, 2));
        col.addView(check("Switch the phone's screen panel off while an app is shown (experimental)", prefs.appPanelOff(), prefs::setAppPanelOff), Ui.lp(c, 8));
        col.addView(note("Switches only the panel off, the phone stays awake and the app keeps running (what scrcpy's \"turn screen "
                + "off\" does). The most saving, but not every phone allows it; if it does not work, the toast says why and the "
                + "black screen above is the fallback (use both). The panel is switched back on when the app stops being shown, when "
                + "LinkMeter starts, on any Wake, and by \"Phone screen on\" in the app's side panel."), Ui.lp(c, 2));
        col.addView(note("The built-in engine makes the video itself instead of using the phone's recorder: whole pictures "
                + "with no guessing (fewer broken pictures and fewer drops to still pictures), a frame-rate limit, and a "
                + "bitrate that adapts. If it cannot start on this phone, the phone uses its recorder and the Information "
                + "box says why."), Ui.lp(c, 2));

        col.addView(slider("Pictures width", ScreenPrefs.WIDTHS, prefs.picWidth(), v -> v + " px", v -> {
            prefs.setPicWidth(v);
            dirtyVideo = true;
        }));
        col.addView(slider("Pictures quality", PIC_QUALITY, prefs.picQuality(), v -> String.valueOf(v), v -> {
            prefs.setPicQuality(v);
            dirtyVideo = true;
        }));
        final int[] idx = {0, 1, 2, 3, 4};
        col.addView(slider("Pictures per second (at most)", idx, prefs.picFpsIndex(), v -> {
            int f = ScreenPrefs.PIC_FPS[v];
            return f == 0 ? "as fast as possible" : String.valueOf(f);
        }, v -> {
            prefs.setPicFpsIndex(v);
            dirtyVideo = true;
        }));

        col.addView(check("Show a sharp still picture when the phone's screen stops changing", prefs.stillImage(), v -> {
            prefs.setStillImage(v);
            dirtyVideo = true;
        }), Ui.lp(c, 8));
        col.addView(check("Show speed numbers (pictures per second, kbit/s)", prefs.showStats(), prefs::setShowStats));

        // ---------------------------------------------------------------- decoder
        col.addView(heading("Video decoder on this tablet"));
        col.addView(Ui.text(c, "Low-delay tuning", 13, Ui.FG, false));
        col.addView(choice(ScreenPrefs.FIX_NAMES, prefs.lowDelay(), i -> {
            prefs.setLowDelay(i);
            dirtyVideo = true;
        }));
        col.addView(note("Asks the tablet's decoder to show each picture at once instead of holding some back, "
                + "which is what made the picture stick until you touched the screen. Automatic turns it off "
                + "by itself if the decoder shows nothing."), Ui.lp(c, 2));
        final List<String> names = VideoStream.decoders();
        String cur = prefs.decoder();
        col.addView(Ui.button(c, "Decoder: " + (cur.isEmpty() ? "automatic" : cur), v -> {
            int at = names.indexOf(prefs.decoder());
            int next = at + 1; // -1 (automatic) goes to 0, the last one wraps to automatic
            prefs.setDecoder(next >= names.size() ? "" : names.get(next));
            dirtyVideo = true;
            rebuildLater();
        }), Ui.lp(c, 6));

        // ---------------------------------------------------------------- this tablet
        col.addView(heading("This tablet while you use this"));
        col.addView(check("Keep this tablet's screen on and bright", prefs.tabletAwake(), v -> {
            prefs.setTabletAwake(v);
            host.tabletAwakeChanged();
        }));
        col.addView(note("You only watch the phone here, so the tablet gets no touches. Without this it dims and "
                + "switches off after its normal screen timeout. It is only kept on while this tab is open and the phone's screen "
                + "is being watched: it lets go when the phone's screen has been off for two minutes, or nobody has touched the tablet "
                + "for half an hour, and holds on again at the next touch."),
                Ui.lp(c, 2));
        col.addView(note(host.awakeText()), Ui.lp(c, 4));

        // ---------------------------------------------------------------- phone
        col.addView(heading("The phone while you use this"));
        col.addView(Ui.text(c, "Keep the phone's screen on for at least", 13, Ui.FG, false));
        String[] keepNames = new String[ScreenPrefs.KEEP_MIN.length];
        for (int i = 0; i < keepNames.length; i++) {
            keepNames[i] = ScreenPrefs.KEEP_MIN[i] == 0 ? "Off" : ScreenPrefs.KEEP_MIN[i] + " min";
        }
        col.addView(choice(keepNames, prefs.keepIndex(), i -> {
            prefs.setKeepIndex(i);
            dirtyPower = true;
        }));
        // round 44 (Mica F7): what the choice does since round 43, said where it is chosen
        col.addView(note("With any choice but Off, the phone's screen also stays on (dimmed) for as long as this tab shows its "
                + "video, so the video never ends because the phone went to sleep. It goes back to normal when you leave the tab."),
                Ui.lp(c, 2));
        col.addView(Ui.text(c, "Phone screen brightness", 13, Ui.FG, false), Ui.lp(c, 8));
        col.addView(choice(ScreenPrefs.DIM_NAMES, prefs.dimIndex(), i -> {
            prefs.setDimIndex(i);
            dirtyPower = true;
        }));
        col.addView(note("The picture on this tablet is not dimmed: it comes from the screen's contents, not "
                + "its brightness. Everything is put back when you leave this tab, or by itself a minute "
                + "after the tablet disappears. Settings you change by hand on the phone meanwhile are kept."),
                Ui.lp(c, 2));
        col.addView(check("Turn the phone's screen off when I leave (if I woke it from here)", prefs.sleepOnLeave(),
                prefs::setSleepOnLeave), Ui.lp(c, 6));
        col.addView(note("Close app in Run app always turns the phone's screen off, whatever is chosen here."), Ui.lp(c, 2));
        col.addView(check("Wake a sleeping phone when I tap the picture", prefs.tapToWake(), prefs::setTapToWake));
        phoneInfo = Ui.text(c, host.phoneText(), 12, Ui.DIM, false);
        col.addView(phoneInfo, Ui.lp(c, 6));
        col.addView(Ui.button(c, "Put the phone's screen settings back now", v -> host.restorePhone()), Ui.lp(c, 4));

        // ---------------------------------------------------------------- phone PIN
        col.addView(heading("Phone PIN (so Wake and Run app unlock the phone)"));
        final EditText pinBox = new EditText(c);
        pinBox.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinBox.setHint("4 to 16 digits");
        pinBox.setText(prefs.phonePin());
        pinBox.setTextColor(Ui.FG);
        pinBox.setHintTextColor(Ui.DIM);
        pinBox.setSingleLine(true);
        col.addView(pinBox, Ui.lp(c, 4));
        final TextView pinState = Ui.text(c, prefs.phonePin().isEmpty() ? "No PIN saved: the phone is not unlocked for you." : "PIN saved.",
                12, Ui.DIM, false);
        LinearLayout pinRow = new LinearLayout(c);
        pinRow.addView(Ui.button(c, "Save the PIN", v -> {
            String p = pinBox.getText().toString().trim();
            if (!PhonePin.valid(p)) {
                pinState.setText("A PIN is 4 to 16 digits.");
                return;
            }
            prefs.setPhonePin(p);
            pinState.setText("Saving…");
            PinSync.push(c, p, (ok, text) -> pinState.post(() -> pinState.setText(ok ? "PIN saved on the tablet and the phone." : "Saved here. " + text
                    + " It is sent again the next time.")));
        }), Ui.weight());
        pinRow.addView(Ui.button(c, "Forget the PIN", v -> {
            prefs.setPhonePin("");
            pinBox.setText("");
            pinState.setText("Forgetting…");
            PinSync.push(c, "", (ok, text) -> pinState.post(() -> pinState.setText(ok ? "The PIN is gone from the tablet and the phone." : "Gone here. " + text)));
        }), Ui.weight());
        col.addView(pinRow, Ui.lp(c, 4));
        col.addView(pinState, Ui.lp(c, 2));
        col.addView(note("Kept on the tablet and on the phone (not sent anywhere else). The phone types it when it is locked after a Wake, a tap on its "
                + "picture, or Run app, so you never type it. After two wrong tries in a row it stops typing it (Android locks out after a few): save it again."),
                Ui.lp(c, 2));

        // ---------------------------------------------------------------- keyboard
        col.addView(heading("Keyboard (the Type button)"));
        col.addView(check("Suggestions and glide typing", prefs.keyboardSuggestions(), prefs::setKeyboardSuggestions), Ui.lp(c, 6));
        col.addView(note("On: the tablet's keyboard works as in any text field, so suggestions and glide (swipe) typing are there. "
                + "What you type still goes to the phone as you type it. A keyboard may correct a word when you finish it. Off: the "
                + "keyboard sends exactly the letters you tap, one by one, which is better for codes, web addresses and passwords. "
                + "It takes effect the next time you press Type."), Ui.lp(c, 2));
        col.addView(check("Incognito: ask the keyboard not to learn what I type", prefs.keyboardIncognito(), prefs::setKeyboardIncognito),
                Ui.lp(c, 6));
        col.addView(note("Keyboards then show their incognito mode, and some switch glide typing off while it is on. If glide "
                + "typing does not work, leave this off."), Ui.lp(c, 2));
        col.addView(check("Run app: open the tablet's keyboard by itself", prefs.appAutoKeyboard(), prefs::setAppAutoKeyboard), Ui.lp(c, 6));
        col.addView(note("Run app: the phone's animations while an app is shown (put back as they were when you close it)"), Ui.lp(c, 6));
        col.addView(choice(new String[] {"As they are", "All off", "Off, apps fast"}, prefs.appMotionMode(), prefs::setAppMotionMode));
        col.addView(note("Off makes a page change arrive as one sharp picture instead of a blur. \"Apps fast\" keeps the apps' own "
                + "spinners moving at ten times the speed. Never changed for apps on the phone's own screen (Novig)."), Ui.lp(c, 2));
        col.addView(check("Run app: turn the tablet upright for apps on the phone's own screen (Novig fills the tablet's height; nothing on the phone changes)",
                prefs.realUpright(), prefs::setRealUpright), Ui.lp(c, 6));
        col.addView(note("On: when you tap a text field in an app you run, the tablet's keyboard opens by itself, the picture moves up so the "
                + "field stays above it, and it closes when the app is done with it. While the app is shown, the phone's keyboard is "
                + "switched to LinkMeter's, which types what the tablet sends (emoji and accents too). Your usual phone keyboard is put back "
                + "when you close the app. Off: only the Type button opens it. It takes effect the next time you run an app."), Ui.lp(c, 2));
        col.addView(Ui.button(c, "Test the keyboard", v -> host.testKeyboard()), Ui.lp(c, 6));

        // ---------------------------------------------------------------- info
        col.addView(heading("Information"));
        final TextView info = Ui.text(c, host.diagnostics(), 11, Ui.FG, false);
        info.setTypeface(Typeface.MONOSPACE);
        info.setTextIsSelectable(true);
        info.setPadding(Ui.dp(c, 10), Ui.dp(c, 10), Ui.dp(c, 10), Ui.dp(c, 10));
        info.setBackground(Look.outlined(c, 0, Ui.LINE, Ui.dp(c, 8)));
        col.addView(info);
        LinearLayout last = new LinearLayout(c);
        last.setOrientation(LinearLayout.HORIZONTAL);
        last.addView(Ui.button(c, "Copy this information", v -> host.copy(host.diagnostics())), Ui.weight());
        last.addView(Ui.button(c, "Reset all", v -> {
            prefs.reset();
            dirtyVideo = true;
            dirtyPower = true;
            rebuildLater();
        }), Ui.weight());
        col.addView(last, Ui.lp(c, 6));
        col.addView(Ui.button(c, "Done", v -> finish()), Ui.lp(c, 10));

        view.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Closes the panel as the Done button does (the Back key uses this). */
    void close() {
        finish();
    }

    private void finish() {
        host.closed(dirtyVideo, dirtyPower);
        dirtyVideo = false;
        dirtyPower = false;
    }
}
