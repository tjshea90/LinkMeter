package com.tj.linkmeter;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Round 50 (Tj: "make a way for me to share copy and paste between phone and tablet"): the decisions of the shared clipboard, with no
 * Android in them, so they are tested offline (tools/test/ClipRulesTest.java). docs/CLIPBOARD.md explains the whole feature.
 *
 * The wire: the phone's shell helper (ShellMain "inject", ShellClip) prints "CLIP k b64" for what is on the phone's clipboard, where k is
 * one of the KIND_ letters and b64 the text in Base64 of its UTF-8 bytes ("-" when there is no text), and "CLIPSET OK" or
 * "CLIPSET ERR why" after it was asked to put text there. Base64 keeps every line one plain ASCII line whatever the text holds (line
 * breaks, emoji). The text itself is never written to a log, the Activity Log or a file: it lives in memory on both sides only.
 */
final class ClipRules {
    private ClipRules() {}

    /** The longest text shared, in characters (a long article fits; a whole book does not travel as one line over the touch helper). */
    static final int MAX_CHARS = 100_000;
    /** The most bytes such a text can be in UTF-8 (4 per character at worst): the phone's cap on the request body. */
    static final int MAX_BYTES = 4 * MAX_CHARS;

    /** Text. */
    static final char KIND_TEXT = 't';
    /** Text the copying app marked as sensitive (a password manager; Android 13 and newer): shared, but never shown in a preview. */
    static final char KIND_SECRET = 's';
    /** Nothing to share: the clipboard is empty, holds no text (a picture), or the phone is locked (Android then reads nothing). */
    static final char KIND_NONE = 'n';
    /** Text longer than MAX_CHARS: not shared. */
    static final char KIND_BIG = 'b';

    /** What a CLIP line said. */
    static final class Clip {
        final char kind;
        final String text;

        Clip(char kind, String text) {
            this.kind = kind;
            this.text = text;
        }

        boolean hasText() {
            return (kind == KIND_TEXT || kind == KIND_SECRET) && text != null && !text.isEmpty();
        }
    }

    /** The helper's line for a clipboard read: text (or null) and whether the copying app marked it sensitive. */
    static String helperLine(CharSequence text, boolean sensitive) {
        if (text == null || text.length() == 0) {
            return "CLIP " + KIND_NONE + " -";
        }
        if (text.length() > MAX_CHARS) {
            return "CLIP " + KIND_BIG + " -";
        }
        return "CLIP " + (sensitive ? KIND_SECRET : KIND_TEXT) + " " + encode(text.toString());
    }

    /** A CLIP line read back, or null when the line is not one (or is damaged: a damaged line never becomes text). */
    static Clip parseHelper(String line) {
        if (line == null || !line.startsWith("CLIP ") || line.length() < 8 || line.charAt(6) != ' ') {
            return null;
        }
        char k = line.charAt(5);
        String rest = line.substring(7);
        if (k == KIND_NONE || k == KIND_BIG) {
            return new Clip(k, null);
        }
        if (k != KIND_TEXT && k != KIND_SECRET) {
            return null;
        }
        String t = decode(rest);
        if (t == null || t.isEmpty() || t.length() > MAX_CHARS) {
            return null;
        }
        return new Clip(k, t);
    }

    /** Base64 of the UTF-8 bytes. */
    static String encode(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    /** The text of a Base64 word, or null when it is not one. */
    static String decode(String b64) {
        if (b64 == null || b64.isEmpty() || b64.equals("-")) {
            return null;
        }
        try {
            return new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The helper's "c s" line, which asks it to put this text on the phone's clipboard; null when the text cannot be shared. */
    static String setLine(String text) {
        if (text == null || text.isEmpty() || text.length() > MAX_CHARS) {
            return null;
        }
        return "c s " + encode(text);
    }

    /**
     * The helper, after a change of the phone's clipboard: is this change the echo of the helper's own "c s" (the text the tablet just
     * sent)? Then it says nothing, since the tablet already has it. Only the one change right after the set is an echo: the same text
     * copied again later is news (the caller forgets lastSet after the first change).
     */
    static boolean isEcho(String now, String lastSet) {
        return lastSet != null && lastSet.equals(now);
    }

    /**
     * The tablet, when the phone said its clipboard changed and sent the text: put it on the tablet's clipboard? Not when the tablet has
     * that very text already (nothing to do, and no message to show).
     */
    static boolean shouldTake(Clip phone, String tabletText) {
        return phone != null && phone.hasText() && !phone.text.equals(tabletText);
    }

    /**
     * The tablet, when its Run app or Screen tab window gets the focus (Android 10 lets an app read its clipboard only then): send what is
     * on the tablet's clipboard to the phone?
     *
     * @param text      the tablet's clipboard text (null: none)
     * @param ts        when it was put there (ClipDescription.getTimestamp; 0 when Android does not say)
     * @param seenTs    the newest such time already handled (sent, or taken from the phone), kept across restarts
     * @param lastShared the text that last went from one device to the other, either way (null: none since the app started)
     */
    static boolean shouldSend(String text, long ts, long seenTs, String lastShared) {
        if (text == null || text.isEmpty() || text.length() > MAX_CHARS) {
            return false;
        }
        if (ts > 0) {
            // copied since LinkMeter last looked: news, even the same text as before (pre-release R1: the phone may have had another
            // copy since, unseen); older: left alone. What came from the phone is not sent back because its taking moved seenTs past it.
            return ts > seenTs;
        }
        // no time to go by (never on Android 10, but a clip without a description): the text itself decides
        return !text.equals(lastShared);
    }

    /** A short look at the text for the message on the tablet: one line, 40 characters at most; a sensitive text is never shown. */
    static String preview(String text, boolean sensitive) {
        if (sensitive) {
            return "hidden text";
        }
        if (text == null) {
            return "";
        }
        String one = text.replaceAll("\\s+", " ").trim();
        if (one.length() > 40) {
            int end = 39;
            if (Character.isHighSurrogate(one.charAt(end - 1))) {
                end--; // never half an emoji
            }
            one = one.substring(0, end) + "…";
        }
        return "“" + one + "”";
    }
}
