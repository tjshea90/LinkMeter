package com.tj.linkmeter;
import fk.Fake;
import java.util.*;
/** The steps of the project's test aForwardStillArrives. */
public final class Arrives { public static void main(String[] a) throws Exception { Go.start(565); Go.build(); for (int i = 0; i < 6; i++) Fake.settle(); Go.tab.openThread("5552223333", "Sam Patel", Collections.singletonList("+15552223333")); Fake.settle(); Go.tab.forward("words to pass on"); Fake.settle(); Go.tab.onHide(); Go.tab.onShow(); Fake.settle(); Fake.type(Fake.box(Go.view, "Type a name or a number"), "+15551234567"); Go.call("commitTyped", false); Go.call("startNew"); Fake.settle(); System.out.println("aForwardStillArrives' steps: box \"" + Go.boxText() + "\""); System.exit(0); } }
