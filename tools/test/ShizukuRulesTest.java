package com.tj.linkmeter;

/** Tests ShizukuRules: what to say about the Shizuku build on a phone with Android 17, and the Probe's block of Shizuku facts. Not part of the app. */
public final class ShizukuRulesTest {
    private static int checks;
    private static int fails;

    private ShizukuRulesTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            if (fails <= 12) {
                System.out.println("FAIL " + what);
            }
        }
    }

    public static void main(String[] a) {
        // the version numbers: the leading three numbers, whatever follows
        yes(java.util.Arrays.equals(ShizukuRules.numbers("13.7.0-thedjchi"), new int[] {13, 7, 0}), "the fork's stable name");
        yes(java.util.Arrays.equals(ShizukuRules.numbers("13.6.0.r1087.b8ef6e2"), new int[] {13, 6, 0}), "the official name");
        yes(java.util.Arrays.equals(ShizukuRules.numbers("13.6.0.r1349-thedjchi-beta"), new int[] {13, 6, 0}), "an older beta of the fork");
        yes(java.util.Arrays.equals(ShizukuRules.numbers("13.7"), new int[] {13, 7, 0}), "two numbers are enough");
        yes(java.util.Arrays.equals(ShizukuRules.numbers("  14.0.0.r2666 "), new int[] {14, 0, 0}), "blanks around it");
        yes(ShizukuRules.numbers(null) == null, "null has no numbers");
        yes(ShizukuRules.numbers("") == null, "empty has no numbers");
        yes(ShizukuRules.numbers("beta 13.7.0") == null, "a name that does not start with numbers has none");
        yes(ShizukuRules.numbers("13") == null, "one number is not a version");
        yes(ShizukuRules.numbers("99999999999.1.1") == null, "a number too big for an int is not believed");

        // above the official 13.6.0 or not: numbers compare as numbers, not as text
        String[][] cases = {
            {"13.6.0.r1087.b8ef6e2", "no"}, {"13.6.0", "no"}, {"13.5.4", "no"}, {"12.99.99", "no"}, {"13.6.9", "no"},
            {"13.6.0.r1349-thedjchi-beta", "no"}, {"13.6.0.r1318-thedjchi", "no"},
            {"13.7.0", "yes"}, {"13.7.0-thedjchi", "yes"}, {"13.7.0-beta-thedjchi", "yes"}, {"13.7.1", "yes"}, {"13.10.0", "yes"},
            {"14.0.0.r2666", "yes"}, {"20.0.0", "yes"}, {"2026.1.1", "yes"},
            {"", "no"}, {"abc", "no"}, {null, "no"},
        };
        for (String[] c : cases) {
            yes(ShizukuRules.newerThanTheTrouble(c[0]) == c[1].equals("yes"), "newerThanTheTrouble(" + c[0] + ") is " + c[1]);
        }

        // the hint: Android 17 or later, a Shizuku not known to be above the official one, and the words say what to do
        for (int sdk = 21; sdk <= 36; sdk++) {
            yes(ShizukuRules.hint(sdk, "13.6.0.r1087.b8ef6e2").isEmpty(), "no hint before Android 17 (sdk " + sdk + ")");
            yes(ShizukuRules.hint(sdk, null).isEmpty(), "nothing before Android 17 even when Shizuku is missing (sdk " + sdk + ")");
        }
        yes(ShizukuRules.hint(37, "13.7.0-thedjchi").isEmpty(), "no hint for the build with the fix");
        yes(ShizukuRules.hint(38, "13.7.0-thedjchi").isEmpty(), "no hint for the build with the fix on a later Android");
        yes(ShizukuRules.hint(37, "14.0.0.r2666").isEmpty(), "no hint for a later number");
        String off = ShizukuRules.hint(37, "13.6.0.r1087.b8ef6e2");
        yes(off.contains("13.6.0.r1087.b8ef6e2") && off.contains("Android 17") && off.contains("docs/SHIZUKU_ANDROID17.md"), "the official build gets the hint with its own name and the place of the steps: " + off);
        yes(off.contains("If starting it does not help"), "the hint does not claim more than it knows: " + off);
        yes(ShizukuRules.hint(40, "13.6.0").contains("Android 17"), "later Androids get it too");
        String none = ShizukuRules.hint(37, null);
        yes(none.contains("not installed") && none.contains("docs/SHIZUKU_ANDROID17.md"), "not installed says so: " + none);
        String blank = ShizukuRules.hint(37, "  ");
        yes(blank.contains("unknown version"), "an empty name is called unknown: " + blank);
        yes(!ShizukuRules.hint(37, "abc").isEmpty(), "a name nobody can read gets the hint (it says if starting does not help)");
        yes(!off.contains("\n"), "one paragraph (the card has one text)");

        // the Probe block
        String ok = ShizukuRules.describe(37, "37.0", "13.7.0-thedjchi", 1500, true, 13, 1, 2000, "u:r:shell:s0");
        yes(ok.contains("android sdk 37 (37.0)"), "the sdk with the full number: " + ok);
        yes(ok.contains("moe.shizuku.privileged.api: version 13.7.0-thedjchi, code 1500, above the official 13.6.0"), "the manager line: " + ok);
        yes(ok.contains("connected, api 13 patch 1, runs as shell (uid 2000), context u:r:shell:s0"), "the server line: " + ok);
        yes(!ok.contains("note:"), "a working Shizuku has no note: " + ok);
        String works = ShizukuRules.describe(37, "37.0", "13.6.0.r1087.b8ef6e2", 1087, true, 13, 1, 2000, null);
        yes(!works.contains("note:") && works.contains("the official 13.6.0 or a build numbered like it"), "an older-numbered Shizuku that is connected needs no advice: " + works);
        String root = ShizukuRules.describe(37, "", "13.7.0-thedjchi", 1, true, 13, 0, 0, null);
        yes(root.contains("runs as root (uid 0)") && !root.contains("context"), "root, no context: " + root);
        yes(root.contains("android sdk 37\n"), "no full number, no brackets: " + root);
        String other = ShizukuRules.describe(37, null, "13.7.0", 1, true, 13, 0, 4321, " ");
        yes(other.contains("runs as uid 4321") && !other.contains("context"), "another uid by number, a blank context is left out: " + other);
        String dead = ShizukuRules.describe(37, "37.0", "13.6.0.r1087.b8ef6e2", 1087, false, -1, -1, -1, null);
        yes(dead.contains("no connection") && dead.contains("the official 13.6.0 or a build numbered like it"), "an unconnected official build: " + dead);
        yes(dead.contains("note: This is Shizuku 13.6.0.r1087.b8ef6e2"), "and the hint, once: " + dead);
        yes(dead.indexOf("note:") == dead.lastIndexOf("note:"), "the note once: " + dead);
        String missing = ShizukuRules.describe(37, "37.0", null, 0, false, -1, -1, -1, null);
        yes(missing.contains("not installed\n") && missing.contains("note: Shizuku is not installed"), "not installed: " + missing);
        String old = ShizukuRules.describe(34, "", "13.6.0", 1087, false, -1, -1, -1, null);
        yes(!old.contains("note:"), "an older Android gets no note: " + old);
        yes(ShizukuRules.describe(37, "37.0", "", 5, false, -1, -1, -1, null).contains("version ?, code 5"), "an empty version name shows a question mark");
        // never throws, whatever it is given
        for (int sdk : new int[] {-1, 0, 29, 36, 37, 99}) {
            for (String v : new String[] {null, "", " ", "x", "13.6.0", "13.7.0", "99999999999.1.1"}) {
                for (boolean b : new boolean[] {false, true}) {
                    yes(ShizukuRules.describe(sdk, null, v, -1, b, -1, -1, -1, null) != null, "describe never gives null");
                    yes(ShizukuRules.hint(sdk, v) != null, "hint never gives null");
                }
            }
        }
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
