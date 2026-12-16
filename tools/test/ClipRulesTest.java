package com.tj.linkmeter;

/**
 * Tests the shared clipboard's rules (round 50, docs/CLIPBOARD.md): ClipRules, the lines between the phone app and its shell helper, the
 * kinds (text, sensitive, nothing, too long), the echo after a set, and the tablet's two decisions (take the phone's copy; send its own),
 * with every awkward text: empty, one character, emoji, line breaks, Unicode, the size limit and one over it. Not part of the app.
 */
public final class ClipRulesTest {
    private static int checks;
    private static int fails;

    private ClipRulesTest() {}

    private static void eq(Object want, Object got, String what) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": wanted " + want + " but got " + got);
        }
    }

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) {
        lines();
        tablet();
        preview();
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    private static void lines() {
        String[] texts = {"x", "https://example.com/a?b=c&d=e#f", "two\nlines\r\nand tabs\t", "émoji 😀 中文 ✓", " lead and trail ",
                repeat('a', ClipRules.MAX_CHARS)};
        for (String t : texts) {
            for (boolean sens : new boolean[] {false, true}) {
                String line = ClipRules.helperLine(t, sens);
                yes(line.indexOf('\n') < 0 && line.indexOf('\r') < 0, "one line for " + t.length() + " chars");
                ClipRules.Clip c = ClipRules.parseHelper(line);
                yes(c != null, "parses back");
                if (c != null) {
                    eq(sens ? ClipRules.KIND_SECRET : ClipRules.KIND_TEXT, c.kind, "kind back");
                    eq(t, c.text, "text back");
                    yes(c.hasText(), "has text");
                }
            }
            // the set line: "c s <b64>", decoded by the helper
            String set = ClipRules.setLine(t);
            yes(set.startsWith("c s "), "set line prefix");
            eq(t, ClipRules.decode(set.substring(4)), "set line decodes");
        }
        ClipRules.Clip none = ClipRules.parseHelper(ClipRules.helperLine(null, false));
        yes(none != null && none.kind == ClipRules.KIND_NONE && !none.hasText(), "no text");
        ClipRules.Clip empty = ClipRules.parseHelper(ClipRules.helperLine("", false));
        yes(empty != null && !empty.hasText(), "empty text is no text");
        ClipRules.Clip big = ClipRules.parseHelper(ClipRules.helperLine(repeat('a', ClipRules.MAX_CHARS + 1), false));
        yes(big != null && big.kind == ClipRules.KIND_BIG && !big.hasText(), "one over the limit is too long, sent without its text");
        // damaged lines are refused, never half read
        for (String bad : new String[] {null, "", "CLIP", "CLIP ", "CLIP t", "CLIP tX", "CLIPt abc", "CLIP x abc", "CLIP t !!!", "OTHER t YQ==",
                "CLIPSET OK"}) {
            eq(null, ClipRules.parseHelper(bad) == null ? null : "parsed", "damaged: " + bad);
        }
        // the echo: only the change right after a set, of the very text set
        yes(ClipRules.isEcho("a", "a"), "echo");
        yes(!ClipRules.isEcho("a", "b"), "another text is news");
        yes(!ClipRules.isEcho("a", null), "nothing set: news");
    }

    private static void tablet() {
        ClipRules.Clip t = new ClipRules.Clip(ClipRules.KIND_TEXT, "link");
        yes(ClipRules.shouldTake(t, null), "take into an empty tablet clipboard");
        yes(ClipRules.shouldTake(t, "other"), "take over another text");
        yes(!ClipRules.shouldTake(t, "link"), "the tablet has it already");
        yes(!ClipRules.shouldTake(new ClipRules.Clip(ClipRules.KIND_NONE, null), null), "nothing to take");
        yes(!ClipRules.shouldTake(new ClipRules.Clip(ClipRules.KIND_BIG, null), null), "too long to take");
        yes(!ClipRules.shouldTake(null, null), "no answer");

        // send: new since last looked, not what just came from the phone, within the limit
        yes(ClipRules.shouldSend("new", 2000, 1000, null), "a copy made since");
        yes(!ClipRules.shouldSend("old", 1000, 1000, null), "the copy already looked at");
        yes(!ClipRules.shouldSend("old", 500, 1000, null), "an older copy");
        yes(!ClipRules.shouldSend("from phone", 1000, 1000, "from phone"), "never back to where it came from (its time was handled)");
        yes(ClipRules.shouldSend("L", 3000, 1000, "L"), "the same text copied again later goes again (pre-release R1)");
        yes(!ClipRules.shouldSend(null, 3000, 1000, null), "nothing copied");
        yes(!ClipRules.shouldSend("", 3000, 1000, null), "empty");
        yes(ClipRules.shouldSend(repeat('a', ClipRules.MAX_CHARS), 3000, 1000, null), "at the limit");
        yes(!ClipRules.shouldSend(repeat('a', ClipRules.MAX_CHARS + 1), 3000, 1000, null), "over the limit");
        yes(ClipRules.shouldSend("no time", 0, 1000, null), "no time: the text decides");
        yes(!ClipRules.shouldSend("no time", 0, 1000, "no time"), "no time, shared already");

        // a round trip: phone copies, tablet takes it, the focus that follows must not send it back
        String last = null;
        long seen = 1000;
        ClipRules.Clip p = new ClipRules.Clip(ClipRules.KIND_TEXT, "https://a.example/x");
        if (ClipRules.shouldTake(p, "older")) {
            last = p.text;
            seen = 5000; // the tablet's own clip time of the set
        }
        yes(!ClipRules.shouldSend("https://a.example/x", 5000, seen, last), "the taken copy is not sent back");
        yes(ClipRules.shouldSend("typed on the tablet", 6000, seen, last), "then a tablet copy goes");
    }

    private static void preview() {
        eq("hidden text", ClipRules.preview("hunter2", true), "a sensitive text is never shown");
        eq("“short”", ClipRules.preview("short", false), "short text");
        eq("“a b c”", ClipRules.preview(" a\n b\t\tc ", false), "one line");
        String p = ClipRules.preview(repeat('x', 100), false);
        yes(p.length() <= 42, "40 characters and the quotes at most: " + p.length());
        yes(p.endsWith("…”"), "cut with an ellipsis");
        // an emoji across the cut is never halved
        String e = repeat('x', 38) + "😀😀😀";
        String pe = ClipRules.preview(e, false);
        for (int i = 0; i < pe.length(); i++) {
            char c = pe.charAt(i);
            if (Character.isHighSurrogate(c)) {
                yes(i + 1 < pe.length() && Character.isLowSurrogate(pe.charAt(i + 1)), "no half emoji at " + i);
            }
        }
        eq("", ClipRules.preview(null, false), "null");
    }
}
