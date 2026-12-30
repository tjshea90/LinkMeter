package com.tj.linkmeter;

import fk.Fake;
import java.lang.reflect.*;
import java.util.*;

/** The real TextsTab and TextThread on the stand-in: the forward story with the tablet upright, on whichever version is on the classpath. */
public final class Go {
    static TextsTab tab; static MainActivity act; static Object view; static PretendSms ph;

    static Object call(String m, Object... a) throws Exception { for (Method x : TextsTab.class.getDeclaredMethods()) if (x.getName().equals(m) && x.getParameterCount() == a.length) { x.setAccessible(true); return x.invoke(tab, a); } throw new NoSuchMethodException(m); }
    static Object get(String f) throws Exception { Field x = TextsTab.class.getDeclaredField(f); x.setAccessible(true); return x.get(tab); }
    static void build() { if (view != null) { tab.onHide(); } view = tab.build(); tab.onShow(); Fake.settle(); }

    static void start(int w) throws Exception {
        Fake.screenW = w; Fake.main = Thread.currentThread(); if (Fake.dir == null) Fake.dir = java.nio.file.Files.createTempDirectory("fake").toFile();
        TextsVault.testKey = new javax.crypto.spec.SecretKeySpec(new byte[32], "AES");
        ph = new PretendSms(new byte[0]); TextsTab.testLink = ph.link();
        act = new MainActivity(); tab = new TextsTab(act); view = null;
    }

    static List<String> screen() { return Fake.words(view); }
    static String box() { Object b = Fake.box(view, "Text message"); return b == null ? "(no box)" : b.toString(); }
    static String boxText() { Object b = Fake.box(view, "Text message"); return b == null ? null : ((android.widget.EditText) b).getText().toString(); }

    public static void main(String[] a) throws Exception {
        for (int w : new int[] {565, 963}) {
            start(w); build();
            System.out.println("== " + (w < 720 ? "upright" : "sideways") + ", list has " + ((List<?>) get("threads")).size() + " conversations; wide=" + tab.isWide());
            for (int k = 0; k < 40 && ((List<?>) get("threads")).isEmpty(); k++) Fake.settle();
            System.out.println("   list now " + ((List<?>) get("threads")).size() + ", screen " + screen() + " crashes " + Fake.crashes);
            tab.openThread("5552223333", "Sam Patel", Collections.singletonList("+15552223333")); Fake.settle();
            tab.forward("words of Sam to pass on"); Fake.settle();
            System.out.println("after Forward: New message open=" + (Fake.find(view, "New message") != null) + ", message box holds: \"" + boxText() + "\"");
            Fake.type(Fake.box(view, "Type a name or a number"), "alex"); Fake.advance(300); Fake.settle();
            boolean chose = Fake.press(view, "Alex Rivera"); Fake.settle();
            Fake.toasts.clear(); boolean pressed = Fake.press(view, "Send"); Fake.settle();
            System.out.println("Alex chosen=" + chose + ", Send pressed=" + pressed + ": toast " + Fake.toasts + ", texts that went out: " + ph.outbox.size() + ", conversation open=" + (tab.current() != null) + ", box: \"" + boxText() + "\"");
            Fake.press(view, "Back"); Fake.settle();
            tab.openThread("5551234567", "Alex Rivera", Collections.singletonList("+15551234567")); Fake.settle();
            System.out.println("Back, then Alex's conversation tapped: his box holds \"" + boxText() + "\"");
            tab.onHide(); System.out.println("crashes " + Fake.crashes);
        }
        System.exit(0);
    }
}
