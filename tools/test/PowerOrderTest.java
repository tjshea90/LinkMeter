package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Checks of PowerOrder (the phone drops Run app's Wake that a later Sleep of the same tablet overtook on the way) and of the words the tablet
 * sends (PhonePower.wake / sleep). Includes a small simulation: the tablet's pick numbers as AppStream moves them, the requests delivered to
 * the phone in every order, the phone carrying them out one at a time in arrival order.
 */
public final class PowerOrderTest {
    private static int checks;
    private static int failed;

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) {
        words();
        rule();
        simulation();
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void words() {
        yes(PowerOrder.origin("k3j9az").equals("k3j9az"), "origin: a plain token is kept");
        yes(PowerOrder.origin("").isEmpty() && PowerOrder.origin(null).isEmpty(), "origin: missing is empty (nothing compared)");
        yes(PowerOrder.origin("ABC").isEmpty(), "origin: capitals are not the tablet's form");
        yes(PowerOrder.origin("a b").isEmpty() && PowerOrder.origin("a&g=1").isEmpty() && PowerOrder.origin("-5").isEmpty(), "origin: no spaces or symbols");
        yes(PowerOrder.origin("12345678901234567").isEmpty(), "origin: 17 characters is too long");
        yes(PowerOrder.origin("1234567890123456").length() == 16, "origin: 16 is allowed");
        yes(PowerOrder.gen("0") == 0 && PowerOrder.gen("42") == 42, "gen: plain numbers");
        yes(PowerOrder.gen("") == -1 && PowerOrder.gen(null) == -1, "gen: missing is -1");
        yes(PowerOrder.gen("-1") == -1 && PowerOrder.gen("1.5") == -1 && PowerOrder.gen("x") == -1 && PowerOrder.gen(" 1") == -1, "gen: anything else is -1");
        yes(PowerOrder.gen("999999999999999999") == 999999999999999999L, "gen: 18 digits fit");
        yes(PowerOrder.gen("9999999999999999999") == -1, "gen: 19 digits are refused (no overflow, no exception)");
        // the tablet's run token (AppStream.RUN) is always accepted by the phone
        Random r = new Random(7);
        boolean all = PowerOrder.origin(Long.toString(Long.MAX_VALUE, 36)).length() > 0 && PowerOrder.origin(Long.toString(0L, 36)).length() > 0;
        for (int i = 0; i < 10000; i++) {
            String run = Long.toString(r.nextLong() >>> 1, 36);
            all &= PowerOrder.origin(run).equals(run);
        }
        yes(all, "the tablet's run token always passes the phone's check");
        // the request targets, and that the phone's query reading gets the words back
        yes(PhonePower.wake("k3j", 7).equals("/screen/on?o=k3j&g=7"), "wake target: " + PhonePower.wake("k3j", 7));
        yes(PhonePower.sleep("k3j", 8).equals("/screen/off?nodoze=1&o=k3j&g=8"), "sleep target keeps the fully-off word: " + PhonePower.sleep("k3j", 8));
        Map<String, String> q = query(PhonePower.sleep("k3j", 8));
        yes("1".equals(q.get("nodoze")) && PowerOrder.origin(q.get("o")).equals("k3j") && PowerOrder.gen(q.get("g")) == 8, "the phone reads all three words back");
        Map<String, String> plain = query(PhonePower.SLEEP);
        yes(PowerOrder.origin(plain.get("o")).isEmpty() && PowerOrder.gen(plain.get("g")) == -1, "the plain Sleep (Screen tab, Home) carries no words");
    }

    /** Http.parseQuery's split, enough for these targets. */
    private static Map<String, String> query(String target) {
        Map<String, String> m = new HashMap<>();
        int qm = target.indexOf('?');
        if (qm < 0) {
            return m;
        }
        for (String kv : target.substring(qm + 1).split("&")) {
            int e = kv.indexOf('=');
            if (e > 0) {
                m.put(kv.substring(0, e), kv.substring(e + 1));
            }
        }
        return m;
    }

    private static void rule() {
        PowerOrder o = new PowerOrder();
        yes(!o.overtaken("a", 0) && !o.overtaken("a", 5), "fresh: no Wake is dropped");
        o.sleeping("a", 2);
        yes(o.overtaken("a", 1), "a Wake of an older pick than a Sleep already carried out is dropped");
        yes(!o.overtaken("a", 2), "the same pick number is not (sleepPhoneWhileAway does not move the number)");
        yes(!o.overtaken("a", 3), "a newer pick's Wake runs");
        yes(!o.overtaken("b", 1), "another tablet run's Wake is not compared");
        yes(!o.overtaken("", 1) && !o.overtaken("a", -1), "a Wake without both words is never dropped");
        o.sleeping("a", 1);
        yes(o.overtaken("a", 1), "an older Sleep arriving late does not lower the mark");
        o.sleeping("", 9);
        o.sleeping("a", -1);
        yes(!o.overtaken("a", 3), "a Sleep without both words is not remembered");
        o.sleeping("b", 0);
        yes(!o.overtaken("a", 1), "a new tablet run (restart) forgets the old run's numbers");
        yes(!o.overtaken("b", 0) && o.overtaken("b", -1) == false, "and starts its own from its first Sleep");
        o.sleeping("b", 3);
        yes(o.overtaken("b", 2) && !o.overtaken("b", 4), "the new run's numbers work as before");
    }

    /** One request on its way to the phone. */
    private static final class Req {
        final boolean wake;
        final long g;

        Req(boolean wake, long g) {
            this.wake = wake;
            this.g = g;
        }
    }

    /** The phone: carries the requests out one at a time in the order given; what the screen is at the end. */
    private static boolean phone(List<Req> arrival, boolean startAwake) {
        PowerOrder o = new PowerOrder();
        boolean awake = startAwake;
        for (Req q : arrival) {
            if (q.wake) {
                if (!o.overtaken("t", q.g)) {
                    awake = true;
                }
            } else {
                o.sleeping("t", q.g);
                awake = false;
            }
        }
        return awake;
    }

    private static List<List<Req>> orders(Req a, Req b) {
        List<List<Req>> l = new ArrayList<>();
        List<Req> ab = new ArrayList<>();
        ab.add(a);
        ab.add(b);
        List<Req> ba = new ArrayList<>();
        ba.add(b);
        ba.add(a);
        l.add(ab);
        l.add(ba);
        return l;
    }

    private static void simulation() {
        // AppStream: pick() takes gen = ++PICK_GEN and sends Wake(gen); Cancel (sleepIfWoken) does ++PICK_GEN and sends Sleep(PICK_GEN)
        int gen = 0;
        int pick = ++gen;
        Req wake = new Req(true, pick);
        ++gen;
        Req cancel = new Req(false, gen);
        for (List<Req> order : orders(wake, cancel)) {
            yes(!phone(order, false), "Cancel: the phone ends asleep whichever arrives first (" + (order.get(0).wake ? "Wake first" : "Sleep overtook") + ")");
        }
        // the next pick after the Cancel wakes it again, even right after
        int pick2 = ++gen;
        List<Req> seq = new ArrayList<>();
        seq.add(cancel);
        seq.add(wake);
        seq.add(new Req(true, pick2));
        yes(phone(seq, false), "a new pick after an overtaking Cancel still wakes the phone");
        // an app opened and ended (end(): ++PICK_GEN, Sleep); the next pick's Wake runs
        gen = 10;
        int p = ++gen;
        Req w = new Req(true, p);
        ++gen;
        Req endSleep = new Req(false, gen);
        int next = ++gen;
        List<Req> s2 = new ArrayList<>();
        s2.add(w);
        s2.add(endSleep);
        s2.add(new Req(true, next));
        yes(phone(s2, false), "after an app ends with Sleep, the next pick's Wake runs");
        // the "Apps" button (keepAwake): end() moves nothing and sends no Sleep; the keepAsking pick takes a new number and wakes
        gen = 20;
        int first = ++gen;
        int again = ++gen;
        List<Req> s3 = new ArrayList<>();
        s3.add(new Req(true, first));
        s3.add(new Req(true, again));
        yes(phone(s3, false), "Apps button: the next pick's Wake runs (no Sleep between)");
        // away for 30 s (sleepPhoneWhileAway: Sleep with the current number, not moved); the next pick wakes
        gen = 30;
        int cur = ++gen;
        List<Req> s4 = new ArrayList<>();
        s4.add(new Req(true, cur));
        s4.add(new Req(false, gen));
        s4.add(new Req(true, ++gen));
        yes(phone(s4, false), "after the away-Sleep, the next pick's Wake runs");
        List<Req> s5 = new ArrayList<>();
        s5.add(new Req(false, 31));
        s5.add(new Req(true, 31));
        yes(phone(s5, false), "the away-Sleep does not drop a Wake of the same pick (it is not a Cancel)");
    }
}
