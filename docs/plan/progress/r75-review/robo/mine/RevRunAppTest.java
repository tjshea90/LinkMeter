package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.*;

import android.app.Dialog;
import java.lang.reflect.Constructor;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Throwaway proofs of the round 75 review (Run app). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class RevRunAppTest {
    private static final Class<?>[] NONE = new Class<?>[0];

    static void say(String s) { System.out.println("REV " + s); }

    static Object window(MainActivity a, String pkg, String label) throws Exception {
        Cfg.setStr(a, "host", "127.0.0.1");
        Constructor<AppStream> c = AppStream.class.getDeclaredConstructor(MainActivity.class, String.class, String.class);
        c.setAccessible(true);
        Object app = c.newInstance(a, pkg, label);
        HoldAwakePreviewTest.run(app, "show", NONE);
        settle();
        setField(app, "surfaceReady", true);
        setField(app, "started", true);
        setField(app, "gotFrame", true);
        return app;
    }

    /** D6: the sound broke by itself; its next try is planned; then the picture gives up. */
    @Test
    public void d6_soundAfterGivingUp() throws Exception {
        MainActivity a = HoldAwakePreviewTest.screenTab();
        final AtomicInteger audio = new AtomicInteger();
        final ServerSocket ss = new ServerSocket(0);
        Thread t = new Thread(() -> {
            try {
                while (true) {
                    Socket s = ss.accept();
                    byte[] b = new byte[400];
                    int n = s.getInputStream().read(b);
                    String req = n > 0 ? new String(b, 0, n) : "";
                    if (req.contains("/screen/audio")) audio.incrementAndGet();
                    s.close();
                }
            } catch (Exception e) { /* over */ }
        });
        t.setDaemon(true);
        t.start();
        Client.portOverride = ss.getLocalPort();
        Object app = window(a, "com.example.shop", "Example shop");
        HoldAwakePreviewTest.run(app, "startSound", NONE);
        settle();
        say("d6 sound asked for " + audio.get() + " time(s); it ended by itself, soundFails = " + HoldAwakePreviewTest.get(app, "soundFails"));
        HoldAwakePreviewTest.run(app, "ended", new Class<?>[] {int.class, String.class, int.class}, HoldAwakePreviewTest.get(app, "gen"), "The phone said no.", 403);
        settle();
        int before = audio.get();
        say("d6 given up: " + HoldAwakePreviewTest.get(app, "gaveUp") + ", message: " + ((android.widget.TextView) HoldAwakePreviewTest.get(app, "msg")).getText().toString().replace('\n', '|'));
        for (int i = 0; i < 8; i++) later(1600);
        say("d6 sound asked for " + (audio.get() - before) + " more time(s) after giving up; last toast: " + org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        ((Dialog) HoldAwakePreviewTest.get(app, "dlg")).dismiss();
        Cfg.setStr(a, "host", "");
        Client.portOverride = 0;
        ss.close();
        settle();
    }
}
