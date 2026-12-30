package com.tj.linkmeter;

import fk.Fake;
import java.util.*;

/** Every way a forward can end, on whichever version is on the classpath. */
public final class Forward {
    static void sam() { Go.tab.openThread("5552223333", "Sam Patel", Collections.singletonList("+15552223333")); Fake.settle(); Go.tab.forward("words of Sam"); Fake.settle(); }
    static void to(String who) { Fake.type(Fake.box(Go.view, "Type a name or a number"), who); Fake.advance(300); Fake.settle(); if (!who.startsWith("+")) { Fake.press(Go.view, "Alex Rivera"); Fake.settle(); } }
    static String out() { return Go.ph.outbox.size() + " out"; }
    public static void main(String[] a) throws Exception {
        for (int w : new int[] {565, 963}) {
            Go.start(w); Go.build(); for (int i = 0; i < 6; i++) Fake.settle(); System.out.println("== " + (w < 720 ? "upright" : "sideways"));
            Go.tab.openThread("5551234567", "Alex Rivera", Collections.singletonList("+15551234567")); Fake.settle(); Fake.type(Fake.box(Go.view, "Text message"), "Alex draft"); Go.call("closeDetail");
            sam(); System.out.println("New message box: \"" + Go.boxText() + "\""); to("alex"); Fake.press(Go.view, "Send"); Fake.settle(); Fake.settle(); System.out.println("Alex chosen, Send: " + out() + ", box \"" + Go.boxText() + "\"" + Fake.toasts); Fake.toasts.clear(); Go.call("closeDetail"); Fake.settle();
            sam(); Fake.type(Fake.box(Go.view, "Text message"), "other words"); to("+15559876543"); Go.call("sendNew"); Fake.settle(); Fake.settle(); System.out.println("other words typed, to Mom, Send: " + out() + ", box \"" + Go.boxText() + "\""); Go.call("closeDetail"); Fake.settle();
            sam(); Go.tab.openThread("5551234567", "Alex Rivera", Collections.singletonList("+15551234567")); Fake.settle(); System.out.println("Alex tapped in the list beside it: box \"" + Go.boxText() + "\""); Fake.press(Go.view, "Send"); Fake.settle(); Fake.settle(); System.out.println("   Send: " + out() + ", box \"" + Go.boxText() + "\""); Go.call("closeDetail"); Fake.settle();
            sam(); Fake.press(Go.view, "Back"); Fake.settle(); Go.tab.openThread("5559876543", "Mom", Collections.singletonList("+15559876543")); Fake.settle(); System.out.println("given up with Back, Mom opened: box \"" + Go.boxText() + "\""); Go.call("closeDetail"); Go.call("showNew"); Fake.settle(); System.out.println("a new message after it: box \"" + Go.boxText() + "\""); Go.tab.onHide(); System.out.println("crashes " + Fake.crashes);
        }
        System.exit(0);
    }
}
