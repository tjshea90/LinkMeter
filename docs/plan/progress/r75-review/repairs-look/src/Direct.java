package com.tj.linkmeter;

import fk.Fake;
import java.lang.reflect.*;
import java.net.*;
import java.util.*;

/** Directed runs of R2 (what must stay, what must go), R4, R5 and R7 on the real classes. */
public final class Direct {
    static void set(Object o, String f, Object v) throws Exception { Field x = null; for (Class<?> c = o.getClass(); x == null; c = c.getSuperclass()) try { x = c.getDeclaredField(f); } catch (NoSuchFieldException e) { /* up */ } x.setAccessible(true); x.set(o, v); }
    static Object fld(Object o, String f) throws Exception { Field x = null; for (Class<?> c = o.getClass(); x == null; c = c.getSuperclass()) try { x = c.getDeclaredField(f); } catch (NoSuchFieldException e) { /* up */ } x.setAccessible(true); return x.get(o); }
    static Object run(Object o, String m, Object... a) throws Exception { for (Method x : o.getClass().getDeclaredMethods()) if (x.getName().equals(m) && x.getParameterCount() == a.length) { x.setAccessible(true); return x.invoke(o, a); } throw new NoSuchMethodException(m); }
    static void click(Object button) { Object l = Fake.get(button, "click"); try { Method m = l.getClass().getMethod("onClick", Class.forName("android.view.View")); m.setAccessible(true); m.invoke(l, button); } catch (Exception e) { throw new RuntimeException(e); } }
    static void slow() { for (int i = 0; i < 25; i++) Fake.settle(); }

    public static void main(String[] a) throws Exception {
        Go.start(565); Go.build(); for (int i = 0; i < 5; i++) Fake.settle(); TextsTab t = Go.tab; PretendSms ph = Go.ph;
        // R4
        t.openThread("5551234567", "Alex Rivera", Collections.singletonList("+15551234567")); Fake.settle(); Fake.type(Fake.box(Go.view, "Text message"), "my draft"); Go.call("closeDetail");
        t.openThread("5552223333", "Sam Patel", Collections.singletonList("+15552223333")); Fake.settle(); t.forward("the forwarded"); Fake.settle();
        Fake.type(Fake.box(Go.view, "Type a name or a number"), "+15551234567"); Fake.type(Fake.box(Go.view, "Text message"), "typed now"); Go.call("sendNew"); Fake.settle(); Fake.settle();
        System.out.println("R4: went out " + ph.outbox.size() + ", box after sending: \"" + Go.boxText() + "\", kept draft \"" + t.local().draft("5551234567") + "\"");
        // R2: New message and Contacts wait while the phone is away; what was typed in a conversation is kept; nothing is kept when texts are switched off
        Go.start(565); Go.ph.db.clear(); Go.build(); Fake.settle(); t = Go.tab; ph = Go.ph;
        Go.call("showNew"); Fake.type(Fake.box(Go.view, "Text message"), "half a message"); ph.offline = true; Go.call("loadState"); Fake.settle(); boolean said = Fake.find(Go.view, "Try again") != null; ph.offline = false; Fake.press(Go.view, "Try again"); Fake.settle();
        System.out.println("R2 New message, phone away and back: said=" + said + ", box \"" + Go.boxText() + "\"");
        Go.call("closeDetail"); Go.call("showContacts"); Fake.settle(); ph.offline = true; Go.call("loadState"); Fake.settle(); ph.offline = false; Fake.press(Go.view, "Try again"); Fake.settle(); System.out.println("R2 Contacts, phone away and back: still there=" + (Fake.find(Go.view, "Contacts") != null));
        Go.call("closeDetail"); t.openWith("+15551234567"); Fake.settle(); Fake.type(Fake.box(Go.view, "Text message"), "typed to Alex"); ph.offline = true; Go.call("loadState"); Fake.settle(); System.out.println("R2 conversation, phone away: open=" + (t.current() != null) + ", kept \"" + t.local().draft("5551234567") + "\""); ph.offline = false; Fake.press(Go.view, "Try again"); Fake.settle();
        System.out.println("   Try again: list=" + (Fake.find(Go.view, "Search") != null) + ", dead conversation=" + (Fake.find(Go.view, "Attach") != null)); t.openWith("+15551234567"); Fake.settle(); System.out.println("   opened again: box \"" + Go.boxText() + "\"");
        ph.on = false; Go.call("loadState"); Fake.settle(); System.out.println("R2 texts switched off: said=" + (Fake.find(Go.view, "Texts are switched off") != null) + ", kept \"" + t.local().draft("5551234567") + "\""); ph.on = true; Fake.press(Go.view, "Check again"); Fake.settle(); System.out.println("   on again, Check again: list=" + (Fake.find(Go.view, "Search") != null) + ", lone placeholder=" + (Fake.find(Go.view, "Pick a conversation") != null));
        t.onHide(); System.out.println("crashes " + Fake.crashes); Fake.crashes.clear();

        // R7
        ActivityLogCard card = new ActivityLogCard(Go.act);
        String[] how = {"Cancel", "Back"};
        for (String h : how) { run(card, "onToggle", true); Fake.settle(); Object d = Fake.lastDialog(); Fake.keyboard = true; if (h.equals("Cancel")) click(((android.app.AlertDialog) d).getButton(-2)); else ((android.app.AlertDialog) d).cancel(); Fake.settle(); System.out.println("R7 new password, " + h + ": closed=" + !((android.app.AlertDialog) d).isShowing() + ", keyboard up=" + Fake.keyboard + ", password made=" + Cfg.activityPasswordSet(Go.act)); }
        run(card, "onToggle", true); android.app.AlertDialog d = (android.app.AlertDialog) Fake.lastDialog(); Object v = Fake.get(d, "view"); Fake.type(Fake.box(v, "Password"), "abcd"); boolean half = d.getButton(-1).isEnabled(); Fake.type(Fake.box(v, "Type it again"), "abcd"); boolean full = d.getButton(-1).isEnabled(); click(d.getButton(-1)); slow();
        System.out.println("R7 Save: waits for the second box=" + !half + ", then on=" + full + ", made=" + Cfg.activityPasswordSet(Go.act) + ", closed=" + !d.isShowing());
        Field lk = ActivityLogCard.class.getDeclaredField("LOCK"); lk.setAccessible(true);
        for (String h : new String[] {"Cancel", "Back", "Cancel while checking", "wrong then right"}) {
            ((ActivityLock) lk.get(null)).relock(); int n = Fake.dialogs.size(); final int[] done = {0, 0};
            Class<?> cb = Class.forName("com.tj.linkmeter.ActivityLogCard$Checked"); Object pr = java.lang.reflect.Proxy.newProxyInstance(Direct.class.getClassLoader(), new Class<?>[] {cb}, (p, m, x) -> { done[x[0] == null ? 0 : 1]++; return null; });
            run(card, "unlock", "to test", pr); d = (android.app.AlertDialog) Fake.lastDialog(); v = Fake.get(d, "view"); Fake.keyboard = true;
            if (h.equals("Cancel")) click(d.getButton(-2)); else if (h.equals("Back")) d.cancel();
            else if (h.startsWith("Cancel w")) { Fake.type(Fake.box(v, "Password"), "abcd"); click(d.getButton(-1)); click(d.getButton(-2)); }
            else { Fake.type(Fake.box(v, "Password"), "nope"); click(d.getButton(-1)); slow(); System.out.println("   wrong: still open=" + d.isShowing() + ", says=" + (Fake.find(v, "Wrong password.") != null)); Fake.type(Fake.box(v, "Password"), "abcd"); click(d.getButton(-1)); }
            slow(); System.out.println("R7 password, " + h + ": closed=" + !d.isShowing() + ", keyboard up=" + Fake.keyboard + ", told no=" + done[0] + " yes=" + done[1]);
        }
        System.out.println("crashes " + Fake.crashes); Fake.crashes.clear();

        // R5: the sound breaks, the picture gives up, the planned new try comes; and the Sound button's way
        final int[] asked = {0}; ServerSocket ss = new ServerSocket(0);
        Thread th = new Thread(() -> { try { while (true) try (Socket s = ss.accept()) { byte[] b = new byte[500]; int n = s.getInputStream().read(b); if (n > 0 && new String(b, 0, n).contains("/screen/audio")) asked[0]++; } } catch (Exception e) { /* over */ } }); th.setDaemon(true); th.start();
        Client.portOverride = ss.getLocalPort(); Cfg.setStr(Go.act, "host", "127.0.0.1");
        Constructor<AppStream> c = AppStream.class.getDeclaredConstructor(MainActivity.class, String.class, String.class); c.setAccessible(true); AppStream app = c.newInstance(Go.act, "com.example.shop", "Shop");
        set(app, "msg", new android.widget.TextView(Go.act)); set(app, "open", true); set(app, "gotFrame", true);
        run(app, "startSound"); slow(); int first = asked[0]; run(app, "ended", fld(app, "gen"), "The phone said no.", 403); boolean gave = (Boolean) fld(app, "gaveUp"); for (int i = 0; i < 6; i++) { Fake.advance(1600); Fake.settle(); Fake.settle(); }
        int later = asked[0] - first; run(app, "startSound"); slow(); int button = asked[0] - first - later; set(app, "gaveUp", false); run(app, "startSound"); slow();
        System.out.println("R5: asked first " + first + ", gave up=" + gave + ", asked under the card " + later + ", by the Sound button there " + button + ", with a new picture " + (asked[0] - first - later - button) + "; toasts " + Fake.toasts); System.out.println("crashes " + Fake.crashes);
        System.exit(0);
    }
}
