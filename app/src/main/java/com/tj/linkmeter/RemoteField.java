package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/RemoteFieldTest.java). Run app's keyboard rules, shared by the phone (RemoteKeyboard) and the
 * tablet (AppStream, TypingView, KeyboardWatch):
 * - what the phone's field is: the numbers of android.text.InputType and EditorInfo.imeOptions, copied here so they can be tested;
 * - the lines the phone sends the tablet on the touch connection when the app wants the keyboard ("ime s"), lets it go ("ime h") and
 *   where its cursor is ("ime c");
 * - the field the tablet's keyboard is given, so it shows the same keys as on the phone (digits for a number, @ for an e-mail, the
 *   field's own Search / Send / Next button);
 * - what Enter does in the phone's field (the field's action, a new line, or a key press);
 * - how far the tablet's picture moves up so the place being typed in stays above the keyboard.
 */
final class RemoteField {
    private RemoteField() {}

    // android.text.InputType
    static final int CLASS_MASK = 0x0000000f;
    static final int VARIATION_MASK = 0x00000ff0;
    static final int FLAGS_MASK = 0x00fff000;
    static final int CLASS_TEXT = 1;
    static final int CLASS_NUMBER = 2;
    static final int CLASS_PHONE = 3;
    static final int CLASS_DATETIME = 4;
    static final int TEXT_PASSWORD = 0x80;
    static final int TEXT_VISIBLE_PASSWORD = 0x90;
    static final int TEXT_WEB_PASSWORD = 0xe0;
    static final int NUMBER_PASSWORD = 0x10;
    static final int FLAG_MULTI_LINE = 0x20000;
    static final int FLAG_NO_SUGGESTIONS = 0x80000;
    /** Round 43: InputType.TYPE_TEXT_FLAG_AUTO_CORRECT and TYPE_TEXT_FLAG_AUTO_COMPLETE. */
    static final int FLAG_AUTO_CORRECT = 0x8000;
    static final int FLAG_AUTO_COMPLETE = 0x10000;

    // android.view.inputmethod.EditorInfo
    static final int ACTION_MASK = 0xff;
    static final int ACTION_UNSPECIFIED = 0;
    static final int ACTION_NONE = 1;
    static final int FLAG_NO_PERSONALIZED_LEARNING = 0x1000000;
    static final int FLAG_NO_FULLSCREEN = 0x2000000;
    static final int FLAG_NO_EXTRACT_UI = 0x10000000;
    static final int FLAG_NO_ENTER_ACTION = 0x40000000;

    /** What Enter does in the phone's field: a new line, a key press, or else the field's own action (a number above 0). */
    static final int ENTER_NEWLINE = -1;
    static final int ENTER_KEY = 0;

    static boolean isPassword(int type) {
        int cls = type & CLASS_MASK;
        int v = type & VARIATION_MASK;
        if (cls == CLASS_TEXT) {
            return v == TEXT_PASSWORD || v == TEXT_VISIBLE_PASSWORD || v == TEXT_WEB_PASSWORD;
        }
        return cls == CLASS_NUMBER && v == NUMBER_PASSWORD;
    }

    static boolean isMultiLine(int type) {
        return (type & CLASS_MASK) == CLASS_TEXT && (type & FLAG_MULTI_LINE) != 0;
    }

    /**
     * Enter in the phone's field does what the phone's own keyboard's Enter / action button would do there: the field's action (Search,
     * Send, Go, Next, Done) when it has one and does not ask for a plain Enter, else a new line in a field of several lines, else the
     * Enter key itself (a field that wants keys, a game, a field with no action).
     */
    static int enter(int type, int options) {
        if (type == 0) {
            return ENTER_KEY; // "no text": the app reads key presses
        }
        int a = options & ACTION_MASK;
        if ((options & FLAG_NO_ENTER_ACTION) == 0 && a != ACTION_UNSPECIFIED && a != ACTION_NONE) {
            return a;
        }
        return isMultiLine(type) ? ENTER_NEWLINE : ENTER_KEY;
    }

    /**
     * Round 40 (M4): what a SHIFTED Enter (the tablet keyboard's Enter, "k 66 s") does in the field: a field of several lines always gets a
     * new line, whatever action it declares (a chat box's Send stays on its button); any other field does what a plain Enter does.
     */
    static int enterShifted(int type, int options) {
        return type != 0 && isMultiLine(type) ? ENTER_NEWLINE : enter(type, options);
    }

    /** The plain text field of the Type button: suggestions and glide typing, or exactly the letters that are tapped. */
    static int plainType(boolean suggestions) {
        return suggestions ? CLASS_TEXT : CLASS_TEXT | TEXT_VISIBLE_PASSWORD | FLAG_NO_SUGGESTIONS;
    }

    /**
     * The tablet field's input type for a phone field of this type (0: not known, the plain field). Numbers, phone numbers and dates keep
     * their kind (the keyboard shows digits); text keeps its kind (e-mail, web address, name, a field of several lines) unless the user
     * chose exact letters; a password is always typed as exact letters, without suggestions.
     */
    static int tabletType(int remote, boolean suggestions) {
        int cls = remote & CLASS_MASK;
        if (remote == 0 || cls == 0) {
            return plainType(suggestions);
        }
        if (cls == CLASS_NUMBER || cls == CLASS_PHONE || cls == CLASS_DATETIME) {
            return remote & (CLASS_MASK | VARIATION_MASK | FLAGS_MASK);
        }
        if (cls != CLASS_TEXT) {
            return plainType(suggestions);
        }
        if (isPassword(remote) || !suggestions) {
            return plainType(false) | (remote & FLAG_MULTI_LINE);
        }
        int t = remote & (CLASS_MASK | VARIATION_MASK | FLAGS_MASK);
        // Round 43 (Tj: "the keyboard autocorrect doesn't work correctly"). AUTO_COMPLETE says "this field shows its own completions", and
        // keyboards then hold back their own suggestions and corrections; the phone app's completions are never shown on the tablet, so
        // the flag is not passed on; such a field wanted suggestions, so the tablet's keyboard is asked for its corrections in their place.
        // Any other field keeps the phone's own choice (pre-release R6: a field that left corrections off, such as a site's user name
        // marked autocorrect=off, stays without them).
        boolean ownCompletions = (t & FLAG_AUTO_COMPLETE) != 0;
        t &= ~FLAG_AUTO_COMPLETE;
        int v = t & VARIATION_MASK;
        boolean prose = v == 0 || v == 0x30 || v == 0x40 || v == 0x50 || v == 0xa0; // plain, subject, short / long message, web text
        if (ownCompletions && (t & FLAG_NO_SUGGESTIONS) == 0 && prose) {
            t |= FLAG_AUTO_CORRECT; // never for an e-mail, a web address, a name or a search filter
        }
        return t;
    }

    /**
     * The tablet field's options: never full screen, the phone field's action button (none when it is not known), and no learning for a
     * password, a field that asks for none, or the user's incognito choice.
     */
    static int tabletOptions(int remoteType, int remoteOptions, boolean incognito) {
        int o = FLAG_NO_FULLSCREEN | FLAG_NO_EXTRACT_UI;
        if (remoteType == 0) {
            o |= ACTION_NONE;
        } else {
            o |= remoteOptions & ACTION_MASK;
            o |= remoteOptions & FLAG_NO_ENTER_ACTION;
        }
        if (incognito || (remoteOptions & FLAG_NO_PERSONALIZED_LEARNING) != 0 || isPassword(remoteType)) {
            o |= FLAG_NO_PERSONALIZED_LEARNING;
        }
        return o;
    }

    // ------------------------------------------------------------ the lines on the touch connection

    /** The tablet asks for keyboard lines with this (an older phone ignores it). */
    static final String HELLO = "i 1";

    static String showLine(int type, int options) {
        return "ime s " + Integer.toHexString(type) + " " + Integer.toHexString(options);
    }

    static final String HIDE = "ime h";

    private static final java.util.regex.Pattern SHOW = java.util.regex.Pattern.compile("ime s [0-9a-f]{1,8} [0-9a-f]{1,8}");
    private static final java.util.regex.Pattern CARET = java.util.regex.Pattern.compile("ime c -?[0-9]{1,6} -?[0-9]{1,6} -?[0-9]{1,6}");

    static String caretLine(int x, int top, int bottom) {
        return "ime c " + x + " " + top + " " + bottom;
    }

    /** {type, options} of an "ime s" line, or null. */
    static int[] parseShow(String line) {
        if (line == null || !SHOW.matcher(line).matches()) {
            return null; // exactly what showLine writes: lower-case hex, no sign, nothing before or after
        }
        String[] p = line.split(" ");
        try {
            return new int[] {(int) Long.parseLong(p[2], 16), (int) Long.parseLong(p[3], 16)};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** {x, top, bottom} in the phone display's pixels of an "ime c" line, or null. */
    static int[] parseCaret(String line) {
        if (line == null || !CARET.matcher(line).matches()) {
            return null;
        }
        String[] p = line.split(" ");
        try {
            int x = Integer.parseInt(p[2]);
            int top = Integer.parseInt(p[3]);
            int bottom = Integer.parseInt(p[4]);
            if (x < -10000 || x > 10000 || top < -10000 || bottom > 10000 || bottom < top) {
                return null;
            }
            return new int[] {x, top, bottom};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------ the tablet's picture above the keyboard

    /**
     * The keyboard's height from the visible part of a window that is as tall as the screen: what is hidden at the bottom, when it is
     * more than a system bar could be (minPx), else 0.
     */
    static int keyboard(int fullBottom, int visibleBottom, int minPx) {
        int h = fullBottom - visibleBottom;
        return h >= minPx ? h : 0;
    }

    /**
     * How far the picture moves up (pixels, 0 or more) so that the bottom of the place being typed in, plus a margin, is just above the
     * keyboard: nothing when it is above the keyboard already or there is no keyboard. Round 39: at most the keyboard plus the margin
     * (it was the keyboard alone), so a field at the very bottom of the phone's screen (a chat app's message box) ends with its margin
     * clear of the keyboard instead of flush against it.
     */
    static int pan(int focusBottom, int stageHeight, int keyboardHeight, int margin) {
        if (keyboardHeight <= 0 || stageHeight <= 0) {
            return 0;
        }
        int need = focusBottom + margin - (stageHeight - keyboardHeight);
        return Math.max(0, Math.min(keyboardHeight + Math.max(0, margin), need));
    }

    /**
     * Round 43 (Tj: "the pop up tablet keyboard still hides the input ... in certain apps, like claude duet ... the prompt is at the very
     * bottom of the screen"). pan() lifts only the cursor line above the keyboard; an app whose message box sits on the bottom edge of its
     * screen (a chat's prompt) has the rest of the box, its buttons and the row under it below that line, and those stayed covered. A
     * phone does not do that: its keyboard pushes the whole bottom bar up. So a place being typed in inside the bottom zone of the picture
     * lifts the picture by the whole keyboard (its bottom edge then rests on the keyboard's top, as on the phone); anywhere else, pan().
     */
    static int panBottomAware(int focusBottom, int stageHeight, int keyboardHeight, int margin, int bottomZone) {
        return panBottomAware(focusBottom, stageHeight, keyboardHeight, margin, bottomZone, stageHeight);
    }

    /**
     * Round 44 (Mica K6): the same, measured from the bottom of the PICTURE (pictureBottom, in the stage's pixels), which is not the
     * stage's bottom when the picture is letterboxed or the stage has a bar under it. The whole lift puts the picture's bottom on the
     * keyboard's top (no more: a letterboxed picture was lifted past it). It is whole in the lower two thirds of the zone and grows
     * smoothly over its top third from what pan() gives, so a field moving across the zone's edge no longer makes the picture jump.
     */
    static int panBottomAware(int focusBottom, int stageHeight, int keyboardHeight, int margin, int bottomZone, int pictureBottom) {
        int p = pan(focusBottom, stageHeight, keyboardHeight, margin);
        int zone = Math.max(0, bottomZone);
        if (keyboardHeight <= 0 || stageHeight <= 0 || zone <= 0) {
            return p;
        }
        int bottom = pictureBottom > 0 ? Math.min(pictureBottom, stageHeight) : stageHeight;
        if (focusBottom < bottom - zone || focusBottom > stageHeight + keyboardHeight) {
            return p;
        }
        int full = Math.max(0, Math.min(keyboardHeight, bottom - (stageHeight - keyboardHeight)));
        if (full <= p) {
            return p;
        }
        int ramp = Math.max(1, zone / 3); // the zone's top third
        int into = focusBottom - (bottom - zone); // 0 at the zone's top edge
        if (into >= ramp) {
            return full;
        }
        return p + (int) ((long) (full - p) * into / ramp);
    }

    /** The bottom zone of panBottomAware: the last sixth of the picture's height (about a chat's prompt and its buttons). */
    static int bottomZone(int stageHeight) {
        return Math.max(0, stageHeight / 6);
    }

    /**
     * Round 39: the keyboard's height from the bottom inset Android gives a window that resizes for the keyboard (Android 10): the inset
     * now less the inset with no keyboard (a hidden bar can still leave a few pixels), when that is more than a bar could be.
     */
    static int fromInsets(int bottomInset, int restingInset, int minPx) {
        return keyboard(bottomInset, Math.max(0, restingInset), minPx);
    }

    /**
     * Round 39: the keyboard height to use before the tablet has measured one. The old guess (two fifths of the screen) was too small on a
     * tablet held sideways, where the keyboard takes about half of a 600-pixel-high screen: a field at the bottom stayed under it. Held
     * sideways: 11/20 of the height; upright: 2/5; a height measured earlier on this tablet in the same way up wins.
     */
    static int guessKeyboard(int stageWidth, int stageHeight, int measuredBefore) {
        if (stageHeight <= 0) {
            return 0;
        }
        if (measuredBefore > 0 && measuredBefore < stageHeight) {
            return measuredBefore;
        }
        return stageWidth > stageHeight ? stageHeight * 11 / 20 : stageHeight * 2 / 5;
    }

    /** A place in the phone display's pixels as a place in the picture on the tablet (top of the picture, its height, the display's height). */
    static int toView(int phoneY, int viewTop, int viewHeight, int phoneHeight) {
        if (phoneHeight <= 0) {
            return viewTop + phoneY;
        }
        return viewTop + Math.round(phoneY * (float) viewHeight / phoneHeight);
    }
}
