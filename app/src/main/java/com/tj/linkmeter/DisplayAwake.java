package com.tj.linkmeter;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Phone, as the shell user, inside the video helper (ScreenEncoder, mode "new"): keeps the display an app runs on from falling asleep while
 * its video is sent. Why and when: {@link DisplayAwakeRules}.
 *
 * The lock is the kind Android's own window manager takes for an app that asks for its display to stay on, and it names the display. It ends
 * with the helper (Android lets go of a dead process's locks), and the helper ends with the video, so it can never outlive the display.
 * SCREEN_DIM, not BRIGHT: on a phone that refused the display a group of its own the same lock is about the phone's own screen, and there it
 * must not hold more than StreamGuard's does. Every call is hidden or shell-only, so each is looked up by name and a missing one is
 * survived: the picture never depends on this class.
 */
final class DisplayAwake {
    /** Kept here for the life of the process: a lock that is garbage collected lets go. */
    private static PowerManager.WakeLock lock;

    private final int displayId;
    private final DisplayAwakeRules rules;
    /** The lock was taken; else only the signals keep the display awake (said in the Information box). */
    final boolean held;
    private Object power;

    private DisplayAwake(int displayId, boolean held, long now) {
        this.displayId = displayId;
        this.held = held;
        this.rules = new DisplayAwakeRules(held, now);
    }

    /** Null before Android 12: displays have no sleep of their own there, the phone app's lock is enough. */
    static DisplayAwake start(Context ctx, int displayId) {
        if (Build.VERSION.SDK_INT < 31) {
            return null;
        }
        boolean held = false;
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            try {
                // the helper's PowerManager says package "android"; the lock is the shell's, so it is made in the shell's name
                Field f = PowerManager.class.getDeclaredField("mContext");
                f.setAccessible(true);
                f.set(pm, ctx);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // only the name in Android's battery statistics
            }
            Method m = PowerManager.class.getMethod("newWakeLock", int.class, String.class, int.class);
            PowerManager.WakeLock w = (PowerManager.WakeLock) m.invoke(pm, PowerManager.SCREEN_DIM_WAKE_LOCK, "LinkMeter:app-display", displayId);
            w.setReferenceCounted(false);
            w.acquire();
            lock = w;
            held = true;
        } catch (Throwable t) {
            System.err.println("no lock for display " + displayId + ": " + t); // the signals then (DisplayAwakeRules)
        }
        return new DisplayAwake(displayId, held, SystemClock.elapsedRealtime());
    }

    /** Called by the video loop every time round (cheap until a look is due). True when the display was asleep and has been woken. */
    boolean tick(long now, boolean still) {
        if (!rules.due(now, still)) {
            return false;
        }
        try {
            Boolean mine = interactive(displayId);
            Boolean phone = Boolean.FALSE.equals(mine) ? interactive(Display.DEFAULT_DISPLAY) : null;
            int todo = rules.step(mine, phone);
            if (todo == DisplayAwakeRules.SIGNAL) {
                // userActivity(display, time, event 0 = other, flags 0), as scrcpy
                call("userActivity", new Class<?>[] {int.class, long.class, int.class, int.class}, displayId, SystemClock.uptimeMillis(), 0, 0);
            } else if (todo == DisplayAwakeRules.WAKE) {
                // reason 2 = WAKE_REASON_APPLICATION
                call("wakeUpWithDisplayId", new Class<?>[] {long.class, int.class, String.class, String.class, int.class},
                        SystemClock.uptimeMillis(), 2, "LinkMeter:app-display", "com.android.shell", displayId);
                return true;
            }
        } catch (Throwable ignored) {
            // this Android has no such call, or refused it: the lock alone then
        }
        return false;
    }

    /** Whether that display is awake; null when this Android cannot say. */
    private Boolean interactive(int display) {
        try {
            return (Boolean) call("isDisplayInteractive", new Class<?>[] {int.class}, display);
        } catch (Exception e) {
            return null; // before Android 14, or refused
        }
    }

    private Object call(String name, Class<?>[] types, Object... args) throws Exception {
        if (power == null) {
            Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "power");
            power = Class.forName("android.os.IPowerManager$Stub").getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
        }
        return power.getClass().getMethod(name, types).invoke(power, args);
    }
}
