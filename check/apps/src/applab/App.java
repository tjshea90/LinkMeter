package applab;

import android.hardware.display.DisplayManager;
import android.util.Log;
import android.view.Display;

public class App extends android.app.Application {
    @Override
    public void onCreate() {
        super.onCreate();
        if (getPackageName().endsWith(".slow")) {
            android.os.SystemClock.sleep(6000); // a heavy app's cold start on a slow phone
        }
        displays("starts, displays:");
        DisplayManager m = getSystemService(DisplayManager.class);
        m.registerDisplayListener(new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) {
                displays("display " + id + " came:");
            }

            @Override public void onDisplayRemoved(int id) {
                displays("display " + id + " went:");
            }

            @Override public void onDisplayChanged(int id) {
            }
        }, new android.os.Handler(getMainLooper()));
    }

    void displays(String what) {
        StringBuilder s = new StringBuilder();
        for (Display d : getSystemService(DisplayManager.class).getDisplays()) {
            s.append(' ').append(d.getDisplayId()).append('=').append(d.getName().replace(' ', '_'));
        }
        Log.i("applab", getPackageName() + " App " + what + s);
    }
}
