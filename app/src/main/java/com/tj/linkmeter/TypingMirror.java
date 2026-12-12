package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/TypingMirrorTest.java). Keeps the phone's text equal to the text of the tablet's typing
 * field, using the only two things the remote screen can do on the phone: type text, and press a key.
 *
 * The typing field (TypingView) is a real, honest text field for the tablet's keyboard (SwiftKey, Gboard, ...): it holds the text typed
 * so far, the keyboard reads it back, and the keyboard may change it anywhere (a letter tapped, a word glided, a typo corrected, a
 * suggestion tapped, a word re-opened, a selection replaced, a pasted text). After each such edit this class is given the field's whole
 * text. It remembers what the phone has been sent, and brings the phone up to date with the least that works: Backspace for the end of
 * the old text that is no longer there, then type the new end. A word that only grows sends the new letter; a glided word is typed once.
 * The phone's cursor is always taken to be at the end of what this field typed, wherever the keyboard's cursor is, so the phone's text
 * is right whatever the keyboard does inside its text.
 *
 * The phone's own text from BEFORE the field was opened is not known here. Backspace and Delete that reach beyond the field's text are
 * passed on as they are ({@link #deleteBefore}, {@link #deleteAfter}), so the keyboard can still erase what was on the phone.
 */
final class TypingMirror {
    /** The same numbers as android.view.KeyEvent.KEYCODE_DEL, KEYCODE_FORWARD_DEL and KEYCODE_ENTER. */
    static final int DEL = 67;
    static final int FORWARD_DEL = 112;
    static final int ENTER = 66;
    /**
     * Round 39: a line break typed on the tablet's keyboard. Not a key code of Android's: it goes to the phone as "k 66 s" (Enter with Shift
     * held), which chat apps and web pages take as a new line, where a plain Enter sends the message. Tj: "the enter key on the tablet is
     * supposed to skip to the next line but instead it enters the text when I'm using screen share". The Enter button of the Screen tab's
     * bar stays a plain Enter, so a message can still be sent from the tablet.
     */
    static final int NEW_LINE = -66;

    /** The control line for a key from {@link Sink#key}: "k 66 s" for {@link #NEW_LINE}, else "k " and the code. */
    static String keyLine(int keyCode) {
        return keyCode == NEW_LINE ? "k 66 s" : "k " + keyCode;
    }

    /** The plain key code (Enter for {@link #NEW_LINE}), for the older one-key-per-request path. */
    static int plainKey(int keyCode) {
        return keyCode == NEW_LINE ? ENTER : keyCode;
    }

    /** The key code of a control line "k N" or "k N s", or -1 when it is not one. */
    static int keyOf(String line) {
        if (line == null || !line.startsWith("k ")) {
            return -1;
        }
        String rest = line.endsWith(" s") ? line.substring(2, line.length() - 2) : line.substring(2);
        try {
            return Integer.parseInt(rest);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Whether a control line "k N s" asks for the key with Shift held (only Enter does: a new line). */
    static boolean shifted(String line) {
        return line != null && line.startsWith("k ") && line.endsWith(" s");
    }

    /** Where the changes go: typed text (never holding a line break), and key presses (key codes as above). */
    interface Sink {
        void text(String s);

        void key(int keyCode);
    }

    private final Sink sink;
    /** What the phone has been sent from this field, in order. The phone's cursor is at its end. */
    private String sent = "";

    TypingMirror(Sink sink) {
        this.sink = sink;
    }

    /** How many characters the phone has been sent from this field and still holds. */
    int length() {
        return sent.length();
    }

    /** The field's text is now {@code now}: Backspace the end of the old text that is gone, then type the new end. */
    void sync(String now) {
        if (now == null) {
            now = "";
        }
        int common = 0;
        int max = Math.min(sent.length(), now.length());
        while (common < max && sent.charAt(common) == now.charAt(common)) {
            common++;
        }
        if (common > 0 && (common < sent.length() || common < now.length())
                && Character.isHighSurrogate(sent.charAt(common - 1))) {
            common--; // never split a pair: one Backspace on the phone removes the whole character
        }
        for (int i = common; i < sent.length(); ) {
            sink.key(DEL);
            i += Character.charCount(sent.codePointAt(i));
        }
        typeRest(now, common);
        sent = now;
    }

    /** Types {@code now} from {@code from} on: text, with each line break as a new line ({@link #NEW_LINE}, round 39; was Enter). */
    private void typeRest(String now, int from) {
        int start = from;
        for (int i = from; i < now.length(); i++) {
            if (now.charAt(i) == '\n') {
                if (i > start) {
                    sink.text(now.substring(start, i));
                }
                sink.key(NEW_LINE);
                start = i + 1;
            }
        }
        if (start < now.length()) {
            sink.text(now.substring(start));
        }
    }

    /** {@code n} Backspace presses for the phone's own text before the cursor (more than this field ever typed). */
    void deleteBefore(int n) {
        for (int i = 0; i < n; i++) {
            sink.key(DEL);
        }
    }

    /** {@code n} Delete presses for the phone's own text after the cursor. */
    void deleteAfter(int n) {
        for (int i = 0; i < n; i++) {
            sink.key(FORWARD_DEL);
        }
    }

    /** The field gave up the first {@code n} characters of its text (it keeps itself short): the phone keeps them, nothing is sent. */
    void forget(int n) {
        sent = n >= sent.length() ? "" : sent.substring(Math.max(0, n));
    }

    /** Starts over: nothing of what this field typed is followed any more (a key moved the phone's cursor, or the field was cleared). */
    void reset() {
        sent = "";
    }

    /** Round 39: is cap in the phone's X-Caps list ("se,launch")? */
    static boolean hasCap(String caps, String cap) {
        if (caps == null || caps.isEmpty() || cap == null || cap.isEmpty()) {
            return false;
        }
        for (String c : caps.split(",")) {
            if (c.trim().equals(cap)) {
                return true;
            }
        }
        return false;
    }

    /** The line as this phone understands it: "k 66 s" becomes "k 66" for a phone that has no "se" (older than round 39). */
    static String forPhone(String line, String caps) {
        if (line != null && line.equals(keyLine(NEW_LINE)) && !hasCap(caps, "se")) {
            return "k 66";
        }
        return line;
    }
}
