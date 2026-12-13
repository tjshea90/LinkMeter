package com.tj.linkmeter;

/**
 * Offline test of RemoteField (Run app's keyboard, round 38): what Enter does in the phone's field, the tablet field's kind and options,
 * the lines on the touch connection (every malformed line refused), and how far the picture moves up above the keyboard.
 * Also TypingFilter.hexText (the phone's keyboard types what the tablet sends, never * or #). Run by tools/test.sh.
 */
public final class RemoteFieldTest {
    static int checks;
    static int failed;

    static void check(boolean ok, String msg) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("  FAIL: " + msg);
        }
    }

    // android.text.InputType / EditorInfo values, written out here so the test checks RemoteField against Android's real numbers
    static final int TEXT = 1, NUMBER = 2, PHONE = 3, DATETIME = 4;
    static final int EMAIL = 0x20, URI = 0x10, PASSWORD = 0x80, VISIBLE_PASSWORD = 0x90, WEB_PASSWORD = 0xe0, NUM_PASSWORD = 0x10;
    static final int MULTI_LINE = 0x20000, NO_SUGGEST = 0x80000, CAP_SENTENCES = 0x4000, AUTO_CORRECT = 0x8000, SIGNED = 0x1000;
    static final int GO = 2, SEARCH = 3, SEND = 4, NEXT = 5, DONE = 6;
    static final int NO_ENTER = 0x40000000, NO_LEARN = 0x1000000, NO_FULLSCREEN = 0x2000000, NO_EXTRACT = 0x10000000;

    public static void main(String[] args) {
        // ---- Enter
        check(RemoteField.enter(0, SEARCH) == RemoteField.ENTER_KEY, "no-text field (a game) gets the Enter key");
        check(RemoteField.enter(TEXT, SEARCH) == SEARCH, "search box: Search");
        check(RemoteField.enter(TEXT | MULTI_LINE, SEND) == SEND, "chat box with Send: Send");
        check(RemoteField.enter(TEXT | MULTI_LINE, SEND | NO_ENTER) == RemoteField.ENTER_NEWLINE, "Send but asks for plain Enter: new line");
        check(RemoteField.enter(TEXT, DONE | NO_ENTER) == RemoteField.ENTER_KEY, "one line asking for plain Enter: key");
        // round 40 (M4): the tablet keyboard's Enter is a shifted Enter: a new line in a field of several lines, whatever it declares
        check(RemoteField.enterShifted(TEXT | MULTI_LINE, SEND) == RemoteField.ENTER_NEWLINE, "shifted Enter in a chat box with Send: new line");
        check(RemoteField.enterShifted(TEXT, SEARCH) == SEARCH, "shifted Enter in a search box: still Search");
        check(RemoteField.enterShifted(0, SEARCH) == RemoteField.ENTER_KEY, "shifted Enter with no text field: the Enter key");
        check(RemoteField.enterShifted(TEXT | MULTI_LINE, SEND | NO_ENTER) == RemoteField.ENTER_NEWLINE, "shifted Enter, plain Enter asked: new line");
        check(RemoteField.enter(TEXT | MULTI_LINE, 0) == RemoteField.ENTER_NEWLINE, "several lines, no action: new line");
        check(RemoteField.enter(TEXT, 0) == RemoteField.ENTER_KEY, "one line, unspecified: key");
        check(RemoteField.enter(TEXT, 1) == RemoteField.ENTER_KEY, "one line, action none: key");
        check(RemoteField.enter(NUMBER, NEXT) == NEXT, "number field: Next");
        check(RemoteField.enter(TEXT | MULTI_LINE, 1) == RemoteField.ENTER_NEWLINE, "several lines, action none: new line");

        // ---- password
        check(RemoteField.isPassword(TEXT | PASSWORD), "text password");
        check(RemoteField.isPassword(TEXT | WEB_PASSWORD), "web password");
        check(RemoteField.isPassword(TEXT | VISIBLE_PASSWORD), "visible password");
        check(RemoteField.isPassword(NUMBER | NUM_PASSWORD), "PIN");
        check(!RemoteField.isPassword(TEXT | URI), "web address is not a password (0x10 in text)");
        check(!RemoteField.isPassword(TEXT | EMAIL), "e-mail is not a password");
        check(!RemoteField.isPassword(PHONE | 0x10), "phone class never a password");

        // ---- tablet type
        int plainOn = RemoteField.plainType(true), plainOff = RemoteField.plainType(false);
        check(plainOn == TEXT, "plain with suggestions");
        check(plainOff == (TEXT | VISIBLE_PASSWORD | NO_SUGGEST), "plain exact letters");
        check(RemoteField.tabletType(0, true) == plainOn && RemoteField.tabletType(0, false) == plainOff, "unknown field: the plain field");
        check(RemoteField.tabletType(NUMBER | SIGNED, true) == (NUMBER | SIGNED), "number keeps its kind");
        check(RemoteField.tabletType(NUMBER | SIGNED, false) == (NUMBER | SIGNED), "number keeps its kind without suggestions too");
        check(RemoteField.tabletType(PHONE, true) == PHONE, "phone number keeps digits");
        check(RemoteField.tabletType(DATETIME | 0x10, true) == (DATETIME | 0x10), "date keeps its kind");
        check(RemoteField.tabletType(TEXT | EMAIL, true) == (TEXT | EMAIL), "e-mail keeps its kind");
        check(RemoteField.tabletType(TEXT | URI | NO_SUGGEST, true) == (TEXT | URI | NO_SUGGEST), "web address keeps its kind and flags");
        check(RemoteField.tabletType(TEXT | CAP_SENTENCES | AUTO_CORRECT | MULTI_LINE, true) == (TEXT | CAP_SENTENCES | AUTO_CORRECT | MULTI_LINE),
                "chat box keeps sentences, autocorrect, lines");
        check(RemoteField.tabletType(TEXT | PASSWORD, true) == plainOff, "password: exact letters, no suggestions");
        // round 43: corrections for prose, never the phone app's own completions
        check(RemoteField.tabletType(TEXT | 0x10000, true) == (TEXT | 0x8000), "auto-complete not passed on, corrections asked for");
        check(RemoteField.tabletType(TEXT | 0x50 | MULTI_LINE, true) == (TEXT | 0x50 | MULTI_LINE), "long message without corrections: the phone's choice kept (pre-release R6)");
        check(RemoteField.tabletType(TEXT | 0x50 | MULTI_LINE | 0x10000, true) == (TEXT | 0x50 | MULTI_LINE | 0x8000), "long message with its own completions: corrections in their place");
        check(RemoteField.tabletType(TEXT | 0x60, true) == (TEXT | 0x60), "a name: no corrections added");
        check(RemoteField.tabletType(TEXT | NO_SUGGEST, true) == (TEXT | NO_SUGGEST), "a field that refuses suggestions gets no corrections");
        check(RemoteField.tabletType(TEXT | EMAIL, false) == plainOff, "user chose exact letters");
        check(RemoteField.tabletType(TEXT | MULTI_LINE, false) == (plainOff | MULTI_LINE), "exact letters keep several lines");
        check(RemoteField.tabletType(0x7 /* unknown class */, true) == plainOn, "unknown class: plain");
        check(RemoteField.tabletType(TEXT | 0x7f000000, true) == TEXT, "bits outside class/variation/flags dropped");

        // ---- tablet options
        int o = RemoteField.tabletOptions(TEXT, SEARCH, false);
        check((o & 0xff) == SEARCH, "search action copied");
        check((o & NO_FULLSCREEN) != 0 && (o & NO_EXTRACT) != 0, "never full screen");
        check((o & NO_LEARN) == 0, "learning allowed by default");
        check((RemoteField.tabletOptions(0, SEARCH, false) & 0xff) == 1, "unknown field: no action");
        check((RemoteField.tabletOptions(TEXT, SEND | NO_ENTER, false) & NO_ENTER) != 0, "no-enter flag copied");
        check((RemoteField.tabletOptions(TEXT, 0, true) & NO_LEARN) != 0, "incognito: no learning");
        check((RemoteField.tabletOptions(TEXT, NO_LEARN, false) & NO_LEARN) != 0, "field asks for no learning");
        check((RemoteField.tabletOptions(TEXT | PASSWORD, DONE, false) & NO_LEARN) != 0, "password: no learning");
        check((RemoteField.tabletOptions(TEXT, 0x00ff0000, false) & 0x00ff0000) == 0, "other phone flags not copied");

        // ---- lines
        check(RemoteField.HELLO.equals("i 1"), "hello line");
        int[] all = {0, TEXT, TEXT | MULTI_LINE | CAP_SENTENCES, NUMBER | SIGNED, 0x7fffffff, 0xffffffff, NO_ENTER | DONE, NO_FULLSCREEN | NO_EXTRACT};
        for (int t : all) {
            for (int op : all) {
                int[] back = RemoteField.parseShow(RemoteField.showLine(t, op));
                check(back != null && back[0] == t && back[1] == op, "show round trip " + Integer.toHexString(t) + "/" + Integer.toHexString(op));
            }
        }
        String[] badShow = {null, "", "ime s", "ime s 1", "ime s 1 2 3", "ime s zz 1", "ime s 1 123456789", "ime h", "ime c 1 2 3",
            "ime s -1 1", "ime s A 1", "ime  s 1 1", "IME s 1 1", "ime s 1 1 ", "x ime s 1 1"};
        for (String b : badShow) {
            check(RemoteField.parseShow(b) == null, "bad show refused: " + b);
        }
        for (int[] c : new int[][] {{0, 0, 0}, {540, 1200, 1260}, {-5, -20, 10}, {10000, 9990, 10000}}) {
            int[] back = RemoteField.parseCaret(RemoteField.caretLine(c[0], c[1], c[2]));
            check(back != null && back[0] == c[0] && back[1] == c[1] && back[2] == c[2], "caret round trip " + c[1]);
        }
        String[] badCaret = {null, "", "ime c", "ime c 1 2", "ime c 1 2 3 4", "ime c a 2 3", "ime c 1 30 20", "ime c 1 2 10001",
            "ime c 1 -10001 3", "ime c 10001 1 2", "ime c 1 2 99999999999", "ime s 1 2 3", "ime c 1 2 3 ", "ime c +1 2 3"};
        for (String b : badCaret) {
            check(RemoteField.parseCaret(b) == null, "bad caret refused: " + b);
        }
        check(!RemoteField.HIDE.equals("ime s 1 1") && RemoteField.HIDE.equals("ime h"), "hide line");

        // ---- keyboard height
        check(RemoteField.keyboard(1200, 1200, 200) == 0, "nothing hidden: 0");
        check(RemoteField.keyboard(1200, 1152, 200) == 0, "a bar's height is not a keyboard");
        check(RemoteField.keyboard(1200, 700, 200) == 500, "keyboard 500");
        check(RemoteField.keyboard(1200, 1000, 200) == 200, "exactly the minimum counts");
        check(RemoteField.keyboard(1200, 1300, 200) == 0, "visible below full: 0");

        // ---- pan
        check(RemoteField.pan(500, 1200, 0, 40) == 0, "no keyboard: no move");
        check(RemoteField.pan(500, 1200, 500, 40) == 0, "field above the keyboard: no move");
        check(RemoteField.pan(700, 1200, 500, 40) == 40, "field at the keyboard's top: margin");
        check(RemoteField.pan(1000, 1200, 500, 40) == 340, "field under the keyboard: up just enough");
        check(RemoteField.pan(1190, 1200, 500, 40) == 530, "a field at the very bottom: its margin clears the keyboard");
        check(RemoteField.pan(1200, 1200, 500, 40) == 540, "a field flush with the bottom edge: keyboard plus margin");
        check(RemoteField.pan(5000, 1200, 500, 40) == 540, "a wild cursor: never more than the keyboard plus the margin");
        // the round-39 case: tablet held sideways (1024 x 600), keyboard 300 px, message box at the very bottom (tap at 580, +24)
        check(604 - RemoteField.pan(604, 600, 300, 16) <= 600 - 300, "sideways tablet: message box above the keyboard");
        check(604 - (600 * 2 / 5) > 600 - 300, "(the round-38 cap with the 2/5 guess left it under the keyboard)");
        check(RemoteField.pan(-300, 1200, 500, 40) == 0, "above the picture: no move");
        check(RemoteField.pan(500, 0, 500, 40) == 0, "no stage yet: no move");
        // round 43: a box at the bottom edge (a chat's prompt) goes up by the whole keyboard; one higher up only as far as needed
        check(RemoteField.panBottomAware(1100, 1200, 500, 40, RemoteField.bottomZone(1200)) == 500, "prompt at the bottom: the whole keyboard");
        check(RemoteField.panBottomAware(1200, 1200, 500, 40, 200) == 540, "flush with the edge: never less than pan()");
        check(RemoteField.panBottomAware(900, 1200, 500, 40, 200) == RemoteField.pan(900, 1200, 500, 40), "mid screen: as before");
        check(RemoteField.panBottomAware(500, 1200, 500, 40, 200) == 0, "above the keyboard: no move");
        check(RemoteField.panBottomAware(1100, 1200, 0, 40, 200) == 0, "no keyboard: no move");
        check(RemoteField.panBottomAware(5000, 1200, 500, 40, 200) == 540, "a wild cursor: as pan()");
        check(RemoteField.panBottomAware(560, 600, 330, 16, RemoteField.bottomZone(600)) == 330, "sideways prompt: the whole keyboard");
        // round 44 (Mica K6): from the picture's bottom, never past it, and no jump at the zone's edge
        check(RemoteField.panBottomAware(1060, 1200, 500, 10, 200, 1100) == 400, "letterboxed prompt: the picture's bottom on the keyboard, not 500");
        check(RemoteField.panBottomAware(1080, 1200, 500, 40, 200, 1100) == RemoteField.pan(1080, 1200, 500, 40), "letterboxed: never less than pan()");
        int edge = RemoteField.panBottomAware(1000, 1200, 500, 40, 200);
        check(edge == RemoteField.pan(1000, 1200, 500, 40), "zone's top edge: as pan()");
        check(Math.abs(RemoteField.panBottomAware(1001, 1200, 500, 40, 200) - edge) <= 10, "one pixel into the zone: no jump");
        int prev = -1;
        boolean grows = true;
        for (int f = 990; f <= 1200; f++) {
            int v = RemoteField.panBottomAware(f, 1200, 500, 40, 200);
            if (v < prev) {
                grows = false;
            }
            prev = v;
        }
        check(grows, "the lift only grows as the field goes down");
        check(RemoteField.panBottomAware(1070, 1200, 500, 40, 200) == 500, "two thirds into the zone: the whole keyboard");
        check(RemoteField.panBottomAware(1100, 1200, 500, 40, 200, 0) == 500, "unknown picture bottom: the stage's");
        // after the move the field's bottom + margin is at or above the keyboard's top (or the move is the whole keyboard)
        for (int stage = 400; stage <= 2400; stage += 200) {
            for (int kb = 100; kb < stage; kb += 150) {
                for (int f = 0; f <= stage; f += 37) {
                    int p = RemoteField.pan(f, stage, kb, 24);
                    check(p >= 0 && p <= kb + 24, "pan in range");
                    check(f - p + 24 <= stage - kb, "field clear of keyboard s=" + stage + " k=" + kb + " f=" + f);
                    check(f + 24 > stage - kb || p == 0, "no needless move s=" + stage + " k=" + kb + " f=" + f);
                }
            }
        }

        // ---- keyboard from insets (Android 10 window that resizes)
        check(RemoteField.fromInsets(0, 0, 80) == 0, "no inset: no keyboard");
        check(RemoteField.fromInsets(48, 48, 80) == 0, "the resting inset is not a keyboard");
        check(RemoteField.fromInsets(348, 48, 80) == 300, "keyboard 300 over a 48 bar");
        check(RemoteField.fromInsets(60, 0, 80) == 0, "a bar peeking in is not a keyboard");
        check(RemoteField.fromInsets(300, -5, 80) == 300, "a bad resting value counts as 0");

        // ---- the guess before any measure
        check(RemoteField.guessKeyboard(1024, 600, 0) == 330, "sideways: 11/20");
        check(RemoteField.guessKeyboard(600, 1024, 0) == 409, "upright: 2/5");
        check(RemoteField.guessKeyboard(1024, 600, 280) == 280, "measured before wins");
        check(RemoteField.guessKeyboard(1024, 600, 700) == 330, "a measure taller than the screen is ignored");
        check(RemoteField.guessKeyboard(1024, 0, 0) == 0, "no stage: 0");

        // ---- toView
        check(RemoteField.toView(0, 50, 1000, 2000) == 50, "top of the display");
        check(RemoteField.toView(2000, 50, 1000, 2000) == 1050, "bottom of the display");
        check(RemoteField.toView(1000, 0, 1000, 2000) == 500, "middle");
        check(RemoteField.toView(300, 10, 1000, 0) == 310, "no display size: as is");

        // ---- TypingFilter.hexText (the phone's keyboard path)
        check(TypingFilter.hexText("00480069").equals("Hi"), "hex text");
        check(TypingFilter.hexText("d83dde00").equals("😀"), "emoji kept whole");
        check(TypingFilter.hexText("00e9").equals("é"), "accent kept");
        check(TypingFilter.hexText("0031002a0032").indexOf('*') < 0, "star never typed");
        check(TypingFilter.hexText("00230031").indexOf('#') < 0, "hash never typed");
        check(TypingFilter.hexText("ff0aff03").indexOf('＊') < 0 && TypingFilter.hexText("ff0aff03").indexOf('＃') < 0, "full-width star/hash never typed");
        check(TypingFilter.hexText("004").isEmpty(), "short hex refused");
        check(TypingFilter.hexText("zz41").isEmpty(), "bad hex refused");
        check(TypingFilter.hexText("").isEmpty(), "empty");

        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
