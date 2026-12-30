package com.tj.linkmeter;

import fk.Fake;
import java.lang.reflect.*;
import java.util.*;

/** Random stories on the real Texts screens: open, type, back, forward, new message, contacts, the phone away / texts off and on, app away, another tab, lock. */
public final class Stories {
    static TextsTab tab; static MainActivity act; static Object view; static PretendSms ph; static StringBuilder log;
    static final String[][] P = {{"5551234567", "Alex Rivera", "+15551234567"}, {"5552223333", "Sam Patel", "+15552223333"}, {"5559876543", "Mom", "+15559876543"}, {"5557770000", "+15557770000", "+15557770000"}};

    static Object call(String m, Object... a) throws Exception { for (Method x : TextsTab.class.getDeclaredMethods()) if (x.getName().equals(m) && x.getParameterCount() == a.length) { x.setAccessible(true); try { return x.invoke(tab, a); } catch (InvocationTargetException e) { throw new RuntimeException(m, e.getCause()); } } throw new NoSuchMethodException(m); }
    static Object get(String f) throws Exception { Field x = TextsTab.class.getDeclaredField(f); x.setAccessible(true); return x.get(tab); }
    static String boxText() { Object b = Fake.box(view, "Text message"); return b == null ? null : ((android.widget.EditText) b).getText().toString(); }
    static boolean shown, locked;
    static void build() { if (view != null && shown) tab.onHide(); view = tab.build(); shown = true; tab.onShow(); }

    public static void main(String[] a) throws Exception {
        int from = Integer.parseInt(a[0]), to = Integer.parseInt(a[1]); int crashed = 0, dead = 0, draftLost = 0, wrongBox = 0, stuck = 0, sentWrong = 0, steps = 0; Map<String, Integer> kinds = new TreeMap<>();
        Fake.main = Thread.currentThread(); Fake.dir = java.nio.file.Files.createTempDirectory("fake").toFile(); TextsVault.testKey = new javax.crypto.spec.SecretKeySpec(new byte[32], "AES");
        for (int seed = from; seed < to; seed++) {
            Random r = new Random(seed); log = new StringBuilder(); Fake.crashes.clear(); Fake.dialogs.clear(); Fake.toasts.clear(); Fake.forget(); TextsTab.relock(); TextsVault.wipe(null1());
            ph = new PretendSms(new byte[0]); TextsTab.testLink = ph.link(); if (r.nextInt(4) == 0) { ph.db.clear(); log.append("nothing on the phone; "); }
            Fake.screenW = r.nextBoolean() ? 565 : 963; act = new MainActivity(); tab = new TextsTab(act); view = null; shown = false;
            if (r.nextInt(3) == 0) ph.offline = true; if (r.nextInt(4) == 0) ph.on = false; log.append(Fake.screenW).append(ph.offline ? " away" : "").append(ph.on ? "" : " off").append(": ");
            Map<String, String> typed = new HashMap<>(); // what stands unsent in each conversation's box or draft, as the user knows it
            String fwd = null; String at = null; String pend = null; Set<String> given = new HashSet<>(); Map<String, Set<String>> want = new HashMap<>(); // tokens typed by the user and neither sent nor typed over
            boolean bad = false;
            try {
                build(); Fake.settle();
                for (int k = 0; k < 14 && !bad; k++) {
                    steps++; String was = at; int what = r.nextInt(15); String[] p = P[r.nextInt(P.length)];
                    switch (what) {
                        case 0: case 1: if (get("listPane") == null) { log.append("(no list) "); break; } log.append("open " + p[1] + ", "); tab.openThread(p[0], p[1], Collections.singletonList(p[2])); break;
                        case 2: log.append("calls>message " + p[1] + ", "); if (pend != null) { given.add(pend); pend = null; } build(); if (tab.canOpenWithoutLock()) tab.openWith(p[2]); break;
                        case 3: { Object b = Fake.box(view, "Text message"); if (b == null) { log.append("(no box) "); break; } String t = "t" + seed + "." + k; log.append("type " + t + ", "); if (tab.current() != null) { Set<String> w = want.computeIfAbsent((String) get("openKey"), q -> new HashSet<>()); w.removeAll(Arrays.asList(boxText().split("\\s+"))); w.add(t); } Fake.type(b, t); break; }
                        case 4: log.append("back, "); if (pend != null) { given.add(pend); pend = null; } if (act.backHandler != null) act.backHandler.run(); break;
                        case 5: if (tab.current() == null) break; fwd = "f" + seed + "." + k; log.append("forward " + fwd + ", "); pend = fwd; tab.forward(fwd); break;
                        case 6: if (Fake.find(view, "New message") == null || get("listPane") == null) break; log.append("+, "); if (pend != null) { given.add(pend); pend = null; } call("showNew"); break;
                        case 7: { if (Fake.box(view, "Type a name or a number") == null) break; log.append("to " + p[2] + " send, "); Fake.type(Fake.box(view, "Type a name or a number"), p[2]); call("sendNew"); break; }
                        case 8: if (get("listPane") == null || Fake.find(view, "More") == null) break; log.append("contacts, "); call("showContacts"); break;
                        case 9: ph.offline = !ph.offline; log.append(ph.offline ? "phone away, " : "phone back, "); break;
                        case 10: ph.on = !ph.on; log.append(ph.on ? "texts on, " : "texts off, "); call("loadState"); break;
                        case 11: log.append("app away and back, "); tab.onHide(); shown = false; Fake.advance(1000); shown = true; tab.onShow(); break;
                        case 12: log.append("another tab and back, "); if (pend != null) { given.add(pend); pend = null; } build(); break;
                        case 13: { String[] bs = {"Try again", "Check again"}; for (String s : bs) if (Fake.press(view, s)) { log.append("press " + s + ", "); break; } break; }
                        default: if (tab.current() == null || boxText() == null || boxText().trim().isEmpty()) break; log.append("send '" + boxText() + "', "); { Set<String> w = want.get((String) get("openKey")); if (w != null) w.removeAll(Arrays.asList(boxText().split("\\s+"))); } Fake.press(view, "Send"); break;
                    }
                    Fake.settle(); if (r.nextInt(3) == 0) { Fake.advance(4000); Fake.settle(); }
                    if (!Fake.crashes.isEmpty()) { bad = true; break; }
                    // a conversation's header with a call button on the screen while no conversation is open = a dead one
                    boolean convo = Fake.find(view, "Attach") != null;
                    if (convo && tab.current() == null) { dead++; bad = true; log.append(" => DEAD conversation on the screen"); }
                    // the pane says "pick" while there is no list to pick from
                    if (!bad && Fake.find(view, "Pick a conversation") != null && Fake.find(view, "Search") == null && get("messageMode") == Boolean.FALSE) { stuck++; bad = true; log.append(" => only 'Pick a conversation'"); }
                    if (tab.current() != null) pend = null; // it is in that box now
                    if (get("state") != null && !((Sms.State) get("state")).on) want.clear(); // switched off: nothing may stay
                    if (!bad && tab.local() != null) for (Map.Entry<String, Set<String>> e : want.entrySet()) for (String t : e.getValue()) if (!tab.local().draft(e.getKey()).contains(t)) { draftLost++; bad = true; log.append(" => LOST what was typed: " + t + " for " + e.getKey() + ", kept: '" + tab.local().draft(e.getKey()) + "'"); break; }
                    if (!bad && tab.current() != null && boxText() != null) for (String g : given) if (boxText().contains(g)) { wrongBox++; bad = true; log.append(" => a forward that was given up is in the box: " + g); break; }
                    // words that were to be forwarded in a box long after
                    if (!bad && tab.current() != null && fwd != null && boxText() != null && boxText().contains(fwd)) log.append("[box: " + boxText() + "] ");
                }
            } catch (Throwable t) { Fake.crashes.add(t); }
            if (!Fake.crashes.isEmpty()) { crashed++; Throwable t = Fake.crashes.get(0); while (t.getCause() != null) t = t.getCause(); String where = ""; for (StackTraceElement e : t.getStackTrace()) if (e.getClassName().startsWith("com.tj")) { where = e.toString(); break; } kinds.merge(t.getClass().getSimpleName() + " " + where, 1, Integer::sum); if (kinds.get(t.getClass().getSimpleName() + " " + where) == 1) System.out.println("CRASH seed " + seed + " " + t + " " + where + "\n    " + log); }
            else if (bad && (dead + stuck + draftLost + wrongBox) <= 8) System.out.println("BAD seed " + seed + " " + log);
            if (shown) tab.onHide(); Fake.settle();
        }
        System.out.println("stories " + (to - from) + ", steps " + steps + ": crashes " + crashed + " " + kinds + ", dead conversation " + dead + ", only 'Pick a conversation' " + stuck + ", typed words lost " + draftLost + ", given-up forward in a box " + wrongBox);
        System.exit(0);
    }
    static android.content.Context null1() { return act != null ? act : (act = new MainActivity()); }
}
