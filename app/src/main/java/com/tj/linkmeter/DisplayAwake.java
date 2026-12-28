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
 * with the video ({@link #stop}), or with the helper (Android lets go of a dead process's locks), so it can never outlive the display.
 * SCREEN_DIM, not BRIGHT: on a phone that refused the display a group of its own the same lock is about the phone's own screen, and there it
 * must not hold more than StreamGuard's does. Every call is hidden or shell-only, so each is looked up by name and a missing one is
 * survived: the picture never depends on this class.
 */
final class DisplayAwake {
    /**
     * The lock (null: refused). A lock that nothing refers to is garbage collected, and lets go then. So it must be READ after the video
     * loop ({@link #stop}): v0.2.333 only wrote it to a field, and R8 removes a field nobody reads, so the released app held it by nothing.
     */
    private final PowerManager.WakeLock lock;
    private final int displayId;
    private final DisplayAwakeRules rules;
    /** The lock was taken; else only the signals keep the display awake (said in the Information box). */
    final boolean held;
    private Object power;

    private DisplayAwake(int displayId, PowerManager.WakeLock lock, long now) {
        this.displayId = displayId;
        this.lock = lock;
        this.held = lock != null;
        this.rules = new DisplayAwakeRules(held, now);
    }

    /** Null before Android 12: displays have no sleep of their own there, the phone app's lock is enough. */
    static DisplayAwake start(Context ctx, int displayId) {
        if (Build.VERSION.SDK_INT < 31) {
            return null;
        }
        PowerManager.WakeLock lock = null;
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
        } catch (Throwable t) {
            System.err.println("no lock for display " + displayId + ": " + t); // the signals then (DisplayAwakeRules)
        }
        return new DisplayAwake(displayId, lock, SystemClock.elapsedRealtime());
    }

    /** The video is over. */
    void stop() {
        try {
            if (lock != null && lock.isHeld()) {
                lock.release();
            }
        } catch (RuntimeException ignored) {
            // it goes with the process
        }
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

    /** Round 74: an app that was kept waiting (HeldApp) is shown again: its display is woken now, not at the first look 4 s later. */
    void wake() {
        try {
            if (!Boolean.TRUE.equals(interactive(displayId))) {
                call("wakeUpWithDisplayId", new Class<?>[] {long.class, int.class, String.class, String.class, int.class},
                        SystemClock.uptimeMillis(), 2, "LinkMeter:app-display", "com.android.shell", displayId);
            }
        } catch (Throwable ignored) {
            // this Android has no such call: its display has no sleep of its own, or the looks (tick) find it asleep
        }
    }

    /**
     * Round 74: the app on this display waits and nobody looks at it ({@link #stop} was called before). By itself the display would fall
     * asleep one screen timeout after its last use, and until then Android counts the phone as in use and does not let it sleep; so it is
     * put to sleep now. Only a display with a sleep of its own: in the phone's own group the same call would switch the phone's screen off.
     */
    void sleep() {
        try {
            Object all = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null);
            Object info = all.getClass().getMethod("getDisplayInfo", int.class).invoke(all, displayId);
            if (info != null && info.getClass().getField("displayGroupId").getInt(info) > 0) { // 0 = the phone's own screen, -1 = none
                // reason 2 = GO_TO_SLEEP_REASON_TIMEOUT, flag 1 = GO_TO_SLEEP_FLAG_NO_DOZE (an always-on clock has no place there)
                call("goToSleepWithDisplayId", new Class<?>[] {int.class, long.class, int.class, int.class}, displayId, SystemClock.uptimeMillis(), 2, 1);
            }
        } catch (Throwable ignored) {
            // this Android has no such call: it falls asleep by itself, one screen timeout later
        }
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
