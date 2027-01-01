package com.tj.linkmeter;

import java.util.Arrays;
import java.util.List;

/** RealScreenRules: which apps stay on the phone's own screen (Novig, Polymarket, ProphetX and Kalshi always), and how the user's list is read. */
public class RealScreenRulesTest {
    static int fails;
    static int checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            System.out.println("FAIL " + what);
            fails++;
        }
    }

    static void eq(String what, Object got, Object want) {
        checks++;
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            System.out.println("FAIL " + what + ": got <" + got + ">, want <" + want + ">");
            fails++;
        }
    }

    /** Anything a request could carry. */
    static String huge(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append((char) (32 + i % 95)).append(i % 7 == 0 ? "," : "");
        }
        return sb.toString();
    }

    public static void main(String[] args) {
        final String d = RealScreenRules.DEFAULT_WORDS;
        eq("the four that are always on the list (round 77)", d, "novig, polymarket, prophetx, kalshi");

        // ---- the apps of the default list
        check(RealScreenRules.stays("com.novig.app", "Novig", d), "Novig by package and label");
        check(RealScreenRules.stays("com.novig.app", "Something else", d), "by package alone");
        check(RealScreenRules.stays("com.example.x", "NOVIG Exchange", d), "by label alone, any case");
        check(RealScreenRules.stays("COM.NOVIG.APP", null, d), "package in capitals, no label");
        check(RealScreenRules.stays("com.example.x", "No Vig", d), "a label that has spaces inside the word still counts (No Vig = novig): the safe side is the real screen");
        // everything else keeps its display of its own
        // round 77: the four as they are in the store (package, name), by package alone, by name alone, and on a phone that has only the package
        String[][] four = {{"us.novig.app", "Novig"}, {"com.polymarket.android", "Polymarket"}, {"com.prophetxsweepstake", "ProphetX"}, {"com.kalshi.mobile", "Kalshi"}};
        String[] saved = {null, "", "novig", "Novig only, draft kings", "fanduel", RealScreenRules.normalize("novig, polymarket, prophetx, kalshi, bet365")};
        for (String[] a : four) {
            check(RealScreenRules.stays(a[0], a[1], d), a[1] + " stays on the phone's own screen");
            check(RealScreenRules.stays(a[0], "", d) && RealScreenRules.stays(a[0], null, d), a[1] + " by package alone");
            check(RealScreenRules.stays("x.y", a[1], d) && RealScreenRules.stays(null, a[1].toUpperCase(java.util.Locale.ROOT), d), a[1] + " by name alone");
            for (String old : saved) {
                check(RealScreenRules.stays(a[0], a[1], RealScreenRules.withDefault(old)), a[1] + " whatever was saved before: <" + old + ">");
                check(RealScreenRules.stays(a[0], null, RealScreenRules.arg(RealScreenRules.withDefault(old))), a[1] + " in the phone's helper too: <" + old + ">");
            }
        }
        check(RealScreenRules.stays("com.polymarket.us", "Polymarket US", d), "another Polymarket package");
        for (String[] a : new String[][] {{"com.prophet.app", "Prophet"}, {"org.prophets.stories", "Stories of the Prophets"}, {"com.polymer.app", "Polymer Clay"},
                {"com.polywork", "Polywork"}, {"com.marketplace.poly", "Poly"}, {"com.kashi.food", "Kashi"}, {"com.sec.android.app.launcher", "One UI Home"},
                {"com.android.systemui", "System UI"}, {"com.tj.linkmeter", "LinkMeter"}, {"com.android.chrome", "Chrome"}, {"com.draftkings.sportsbook", "DraftKings"},
                {"moe.shizuku.privileged.api", "Shizuku"}, {"com.google.android.youtube", "YouTube"}}) {
            check(!RealScreenRules.stays(a[0], a[1], d), a[1] + " keeps its own display and the usual picture");
        }
        check(!RealScreenRules.stays("com.zhiliaoapp.musically", "TikTok", d), "TikTok is not");
        check(!RealScreenRules.stays("com.android.chrome", "Chrome", d), "Chrome is not");
        check(!RealScreenRules.stays("", "", d), "an empty app is not");
        check(!RealScreenRules.stays(null, null, d), "no app at all is not");

        // ---- the user's own list
        String mine = "Novig, kalshi ; Draft Kings\nfan duel";
        eq("words are lower case, trimmed, in order", RealScreenRules.words(mine), "[novig, kalshi, draft kings, fan duel]");
        check(RealScreenRules.stays("com.kalshi.app", "Kalshi", mine), "Kalshi once added");
        check(RealScreenRules.stays("com.draftkings.sportsbook", "Sportsbook", mine), "'draft kings' matches the package com.draftkings by its letters");
        check(RealScreenRules.stays("x.y", "DraftKings Sportsbook", mine), "...and the label DraftKings");
        check(RealScreenRules.stays("x.y", "FanDuel", mine), "'fan duel' matches the label FanDuel");
        check(!RealScreenRules.stays("com.zhiliaoapp.musically", "TikTok", mine), "TikTok still not");
        check(!RealScreenRules.stays("com.example.draft", "Drafts", mine), "'drafts' is not 'draft kings'");

        // round 77: the user's words stay, behind the four, each word once, and every one of a long list still counts
        eq("an old list of Novig alone", RealScreenRules.withDefault("novig"), "novig, polymarket, prophetx, kalshi");
        eq("nothing saved", RealScreenRules.withDefault(null), "novig, polymarket, prophetx, kalshi");
        eq("the user's own words stay", RealScreenRules.withDefault("Draft Kings, kalshi, bet365"), "novig, polymarket, prophetx, kalshi, draft kings, bet365");
        eq("twice is the same as once", RealScreenRules.withDefault(RealScreenRules.withDefault(mine)), RealScreenRules.withDefault(mine));
        check(RealScreenRules.stays("com.draftkings.sportsbook", "Sportsbook", RealScreenRules.withDefault(mine)), "'draft kings' still counts");
        StringBuilder full = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            full.append(i == 0 ? "" : ", ").append("longword").append(100 + i); // 30 words, 388 characters: what version 0.2.373 kept at most
        }
        String all = RealScreenRules.withDefault(full.toString());
        for (int i = 0; i < 30; i++) {
            check(RealScreenRules.stays("x.longword" + (100 + i), "", all) && RealScreenRules.stays("x.longword" + (100 + i), "", RealScreenRules.arg(all)), "word " + i + " of a full list still counts");
        }
        check(RealScreenRules.stays("com.kalshi.mobile", "", all), "and the four with it");
        eq("for the phone's helper", RealScreenRules.arg("Novig, Draft Kings; o'dd$(x) `y`\nbet365"), "novig,draftkings,oddxy,bet365");
        check(RealScreenRules.arg(huge(600)).matches("[a-z0-9,]*"), "only letters, digits and commas can reach the shell");
        eq("nothing for the helper", RealScreenRules.arg(null), "");

        // ---- digits are part of a name
        check(RealScreenRules.stays("uk.co.bet365.app", "bet365", "bet365"), "bet365 matches bet365");
        check(!RealScreenRules.stays("uk.co.bet.app", "Bet", "bet365"), "bet365 is not 'bet' (the digits count)");
        check(!RealScreenRules.stays("uk.co.bet.app", "Bet", "365"), "the digits alone are a word of 3 and match only names that have them");
        check(RealScreenRules.stays("uk.co.bet365.app", "x", "365"), "...and they do match a name that has them");

        // ---- a word that would match half the phone is ignored
        eq("two-letter words are dropped", RealScreenRules.words("ab, no, x, novig"), "[novig]");
        eq("punctuation does not count toward the length", RealScreenRules.words("a.b, -_-, ..."), "[]");
        check(!RealScreenRules.stays("com.google.android.apps.maps", "Maps", "ab, go, ma"), "short words never match");
        check(RealScreenRules.stays("com.google.android.apps.maps", "Maps", "map"), "three letters are enough");
        check(!RealScreenRules.stays("com.example.x", "X", ""), "an empty list keeps every app on its own display");
        check(!RealScreenRules.stays("com.example.x", "X", null), "no list keeps every app on its own display");
        check(!RealScreenRules.stays("com.example.x", "X", " , ;; \n"), "a list of only separators is empty");

        // ---- duplicates, limits, normal form
        eq("a word once", RealScreenRules.words("novig, Novig, NOVIG"), "[novig]");
        eq("white space inside a word is one space", RealScreenRules.words("draft    kings"), "[draft kings]");
        eq("normalize joins", RealScreenRules.normalize("  Novig ;kalshi,, \n abc"), "novig, kalshi, abc");
        eq("normalize is stable", RealScreenRules.normalize(RealScreenRules.normalize("Novig, Kalshi ,x")), RealScreenRules.normalize("Novig, Kalshi ,x"));
        eq("normalize of nothing", RealScreenRules.normalize(null), "");
        eq("normalize of junk", RealScreenRules.normalize(",,,"), "");
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            many.append("word").append(i).append(',');
        }
        List<String> kept = RealScreenRules.words(many.toString());
        check(kept.size() <= RealScreenRules.MAX_WORDS, "at most MAX_WORDS words are kept (" + kept.size() + ")");
        check(!kept.isEmpty() && kept.get(0).equals("word0"), "the first words are the ones kept");
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            huge.append("zq");
        }
        check(RealScreenRules.words(huge.toString()).size() <= 1, "one enormous word is one word (and cut), never a flood");
        check(RealScreenRules.normalize(huge.toString()).length() <= RealScreenRules.MAX_TEXT, "stored text is bounded");

        // ---- every word of the list, set against a pile of other apps: only the intended ones match
        List<String> others = Arrays.asList("com.whatsapp", "com.instagram.android", "com.google.android.youtube", "com.zhiliaoapp.musically",
                "com.facebook.katana", "com.spotify.music", "org.thoughtcrime.securesms", "com.android.settings", "com.tj.linkmeter");
        int wrong = 0;
        for (String p : others) {
            if (RealScreenRules.stays(p, p.substring(p.lastIndexOf('.') + 1), d)) {
                wrong++;
            }
        }
        eq("no other app of a typical phone matches the default list", wrong, 0);

        System.out.println(fails == 0 ? "RealScreenRulesTest ok (" + checks + " checks)" : fails + " FAILED of " + checks);
        if (fails > 0) {
            System.exit(1);
        }
    }
}
