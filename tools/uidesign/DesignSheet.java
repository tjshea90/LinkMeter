package com.tj.linkmeter;

import android.app.Activity;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Round 72: draws the directions for a new look at the tablet's real size and text size. Not part of the app and not built by CI (tools/uidesign/README.md). */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi")
public class DesignSheet {
    interface Make {
        View of(Activity a);
    }

    private static void draw(String name, Make m) throws Exception {
        RuntimeEnvironment.setFontScale(1.2f);
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        View v = m.of(a);
        v.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(973, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, 600, 973);
        PreviewTest.save(v, name);
    }

    @Test
    public void line() throws Exception {
        for (int i = 0; i < 3; i++) {
            final int s = i;
            draw("line-home-" + i, a -> new DesignLine(a).home(s));
        }
        draw("line-phone", a -> new DesignLine(a).phone());
        draw("line-texts", a -> new DesignLine(a).texts());
        draw("line-speed", a -> new DesignLine(a).speed());
    }

    @Test
    public void paper() throws Exception {
        for (int i = 0; i < 3; i++) {
            final int s = i;
            draw("paper-home-" + i, a -> new DesignPaper(a).home(s));
        }
        draw("paper-phone", a -> new DesignPaper(a).phone());
        draw("paper-texts", a -> new DesignPaper(a).texts());
        draw("paper-speed", a -> new DesignPaper(a).speed());
    }

    @Test
    public void console() throws Exception {
        for (int i = 0; i < 3; i++) {
            final int s = i;
            draw("console-home-" + i, a -> new DesignConsole(a).home(s));
        }
        draw("console-phone", a -> new DesignConsole(a).phone());
        draw("console-texts", a -> new DesignConsole(a).texts());
        draw("console-speed", a -> new DesignConsole(a).speed());
    }
}
