package com.tj.linkmeter;

import java.util.Arrays;
import java.util.HashSet;

/** Tests KeeperRules (the request line, who may ask, when the tablet restarts the phone's app by itself). Not part of the app. */
public final class KeeperRulesTest {
    private static int checks;
    private static int fails;

    private KeeperRulesTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        String tok = "0123456789abcdef0123456789abcdef";
        KeeperRules.Req r = KeeperRules.parse(KeeperRules.line(tok, "restart"));
        yes(r != null && r.token.equals(tok) && r.cmd.equals("restart") && !r.local(), "a request is read back");
        r = KeeperRules.parse("LMK local quit");
        yes(r != null && r.local() && r.cmd.equals("quit"), "the app's own request");
        yes(KeeperRules.parse(null) == null, "null is no request");
        yes(KeeperRules.parse("GET / HTTP/1.1") == null, "an HTTP request is none");
        yes(KeeperRules.parse("LMK short ping") == null, "a short token is refused");
        yes(KeeperRules.parse("LMK " + tok + " ping; reboot") == null, "extra words are refused");
        yes(KeeperRules.parse("LMK " + tok + " Rm-rf") == null, "a command with capitals is refused");
        yes(KeeperRules.parse("LMK " + tok + " " + "x".repeat(40)) == null, "a long command is refused");
        yes(KeeperRules.parse("LMK " + tok.substring(0, 31) + "$ ping") == null, "odd characters in the token are refused");

        HashSet<String> set = new HashSet<>(Arrays.asList(tok, "ffffffffffffffffffffffffffffffff"));
        yes(KeeperRules.paired(tok, set), "a paired token is allowed");
        yes(!KeeperRules.paired("0123456789abcdef0123456789abcdee", set), "an unknown token is not");
        yes(!KeeperRules.paired(tok, new HashSet<String>()), "nobody is paired");

        String s1 = KeeperRules.signature(Arrays.asList("b", "a"));
        yes(s1.equals(KeeperRules.signature(Arrays.asList("a", "b"))), "the signature does not depend on the order");
        yes(!s1.equals(KeeperRules.signature(Arrays.asList("a", "c"))), "another token set is another signature");
        yes(s1.matches("[0-9a-f]{12}"), "the signature is twelve hex digits");

        long min = 60_000L;
        yes(KeeperRules.autoRestart(true, true, 10 * min, 8 * min, 0), "refused, seen 2 minutes ago, never tried: restart");
        yes(!KeeperRules.autoRestart(false, true, 10 * min, 8 * min, 0), "setting off: no");
        yes(!KeeperRules.autoRestart(true, false, 10 * min, 8 * min, 0), "not refused: no");
        yes(!KeeperRules.autoRestart(true, true, 20 * min, 8 * min, 0), "seen 12 minutes ago: left alone");
        yes(!KeeperRules.autoRestart(true, true, 10 * min, 0, 0), "never seen: left alone");
        yes(!KeeperRules.autoRestart(true, true, 10 * min, 9 * min, 10 * min - 30_000), "tried 30 seconds ago: wait");
        yes(KeeperRules.autoRestart(true, true, 10 * min, 9 * min, 8 * min), "tried 2 minutes ago: again");

        yes(KeeperRules.words("OK LinkMeter was started.").equals("LinkMeter was started."), "OK is cut off");
        yes(KeeperRules.words("ERR not paired").equals("not paired"), "ERR is cut off");
        yes(KeeperRules.words(null).contains("no answer"), "no reply is said");
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
