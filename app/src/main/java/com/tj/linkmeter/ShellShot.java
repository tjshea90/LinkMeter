package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.HardwareBuffer;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.IBinder;
import android.os.SystemClock;
import android.system.Os;
import android.view.Surface;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/**
 * NOT part of the normal app: takes a full-size picture of one of the phone's displays as the shell helper (ShellMain "inject", uid 2000),
 * for the tablet's Screenshot button. Round 62, docs/SCREENSHOT.md.
 *
 * Why here: an app of Run app is on a display of its own, which `screencap` cannot name; and the touch helper is running already while the
 * tablet shows the phone, so the picture is of the moment the button was pressed, not of a second later.
 *
 * The way: the window manager's captureDisplay(display, no arguments, listener), the very call Android's own test tool (UiAutomation) makes
 * from the shell user. Read in the compiled Android 14, 16 and 17: the same call in all three, only the class around the listener has another
 * name on 17 (ScreenCaptureInternal), so it is found from the method itself. It also says whether something on the display does not allow
 * screenshots; such an app is black in the picture (nothing here asks for its content), and a picture that is mostly that is not written.
 *
 * If that fails for an app's own display, the display is mirrored for a moment into a picture buffer. NEVER done for the phone's own screen:
 * an app that must stay there (RealScreenRules, Novig) must not have a LinkMeter display next to it. There the phone app has screencap.
 *
 * Runs on a thread of its own: touches go on meanwhile.
 */
final class ShellShot {
    private ShellShot() {}

    private static final long MIRROR_MS = 1500;
    /** A mirror's first picture can come before the app was drawn on it: the newest one after this long is taken. */
    private static final long MIRROR_SETTLE_MS = 120;
    private static final int JPEG_QUALITY = 95;

    /** One line "s ID DISPLAY jpg|png" from the phone app (ShotRules.askLine); the answer is one "SHOT ID ..." line. Never throws. */
    static void start(final Context ctx, String[] p) {
        int number = 0;
        try {
            number = Integer.parseInt(p[1]);
            final int id = number;
            final int display = Integer.parseInt(p[2]);
            final String ext = "png".equals(p[3]) ? "png" : "jpg";
            Thread t = new Thread(() -> {
                String said;
                try {
                    said = take(ctx, id, display, ext);
                } catch (Throwable e) { // an error too (out of memory): the helper must go on, it carries the touches
                    said = ShotRules.errLine(id, brief(e));
                }
                say(said);
            }, "linkmeter-shot");
            t.setDaemon(true);
            t.start();
        } catch (RuntimeException e) {
            say(ShotRules.errLine(number, brief(e)));
        }
    }

    private static void say(String line) {
        System.out.println(line);
        System.out.flush();
    }

    private static String take(Context ctx, int id, int display, String ext) throws Exception {
        clearOld();
        StringBuilder why = new StringBuilder();
        Bitmap bm = null;
        boolean secure = false;
        String how = "window";
        try {
            Object shot = windowShot(display);
            secure = Boolean.TRUE.equals(shot.getClass().getMethod("containsSecureLayers").invoke(shot));
            bm = readable(shot);
        } catch (Throwable e) {
            why.append("window picture: ").append(brief(e)).append("; ");
        }
        boolean knows = bm != null; // this way says whether something on the display does not allow screenshots; a mirror does not
        if (bm == null && display != 0) {
            try {
                bm = mirrorShot(ctx, display);
                how = "mirror";
            } catch (Throwable e) {
                why.append("mirror: ").append(brief(e)).append("; ");
            }
        }
        if (bm == null) {
            return ShotRules.errLine(id, why.toString());
        }
        int w = bm.getWidth();
        int h = bm.getHeight();
        int black = ShotRules.blackPercent(samples(bm));
        if (ShotRules.blocked(knows, secure, black)) {
            bm.recycle();
            return ShotRules.blockedLine(id);
        }
        File f = new File(ShotRules.path(id, ext));
        boolean done;
        try (FileOutputStream o = new FileOutputStream(f)) {
            Os.fchmod(o.getFD(), 0600); // Android makes files everybody may read (0666) and the shell has no umask: only the shell user reads this one
            done = bm.compress(ext.equals("png") ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, JPEG_QUALITY, o);
        }
        bm.recycle();
        long bytes = f.length();
        if (!done || bytes <= 0) {
            f.delete();
            return ShotRules.errLine(id, "the picture could not be written");
        }
        return ShotRules.okLine(id, w, h, bytes, black, secure, how);
    }

    /** Android's own picture of a display (a ScreenshotHardwareBuffer), or an exception with the reason. */
    private static Object windowShot(int display) throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "window");
        if (b == null) {
            throw new IllegalStateException("no window service");
        }
        Object wm = Class.forName("android.view.IWindowManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
        Method capture = null;
        for (Method m : Class.forName("android.view.IWindowManager").getMethods()) {
            Class<?>[] t = m.getParameterTypes();
            if (m.getName().equals("captureDisplay") && t.length == 3 && t[0] == int.class) {
                capture = m;
            }
        }
        if (capture == null) {
            throw new NoSuchMethodException("captureDisplay(display, args, listener)");
        }
        String listenerName = capture.getParameterTypes()[2].getName();
        int cut = listenerName.lastIndexOf('$');
        if (cut < 0) {
            throw new NoSuchMethodException("captureDisplay with a " + listenerName);
        }
        Class<?> around = Class.forName(listenerName.substring(0, cut)); // ScreenCapture up to Android 16, ScreenCaptureInternal on 17
        Object listener = around.getMethod("createSyncCaptureListener").invoke(null);
        capture.invoke(wm, display, null, listener); // answers later, through the listener
        Object shot = Class.forName(around.getName() + "$SynchronousScreenCaptureListener").getMethod("getBuffer").invoke(listener); // waits 4 s at most
        if (shot == null) {
            throw new IllegalStateException("Android gave no picture");
        }
        return shot;
    }

    /** The picture as an ordinary bitmap in memory (Android's own is in the graphics memory), without see-through parts. */
    private static Bitmap readable(Object shot) throws Exception {
        HardwareBuffer hb = (HardwareBuffer) shot.getClass().getMethod("getHardwareBuffer").invoke(shot);
        try {
            Bitmap hw = (Bitmap) shot.getClass().getMethod("asBitmap").invoke(shot);
            Bitmap sw = hw == null ? null : hw.copy(Bitmap.Config.ARGB_8888, true);
            if (hw != null) {
                hw.recycle();
            }
            if (sw == null) {
                throw new IllegalStateException("the picture could not be read");
            }
            sw.setHasAlpha(false);
            return sw;
        } finally {
            if (hb != null) {
                hb.close();
            }
        }
    }

    /** The second way, for an app's own display only: a mirror of it, for as long as one picture takes. */
    private static Bitmap mirrorShot(Context ctx, int display) throws Exception {
        int[] s = ScreenEncoder.displayShape(display);
        if (s == null || s[0] <= 0 || s[1] <= 0) {
            throw new IllegalStateException("display " + display + " is not there");
        }
        ScreenEncoder.fillApplication(ctx);
        Method make = DisplayManager.class.getMethod("createVirtualDisplay", String.class, int.class, int.class, int.class, Surface.class);
        ImageReader reader = ImageReader.newInstance(s[0], s[1], PixelFormat.RGBA_8888, 3);
        VirtualDisplay vd = null;
        Image got = null;
        try {
            vd = (VirtualDisplay) make.invoke(null, "LinkMeter picture", s[0], s[1], display, reader.getSurface());
            if (vd == null) {
                throw new IllegalStateException("no mirror could be made");
            }
            long end = SystemClock.elapsedRealtime() + MIRROR_MS;
            long firstAt = 0;
            while (SystemClock.elapsedRealtime() < end && (firstAt == 0 || SystemClock.elapsedRealtime() - firstAt < MIRROR_SETTLE_MS)) {
                Image newer = reader.acquireLatestImage();
                if (newer != null) {
                    if (got != null) {
                        got.close();
                    }
                    got = newer;
                    if (firstAt == 0) {
                        firstAt = SystemClock.elapsedRealtime();
                    }
                }
                Thread.sleep(15);
            }
            if (got == null) {
                throw new IllegalStateException("the mirror showed nothing");
            }
            Image.Plane pl = got.getPlanes()[0];
            int across = pl.getRowStride() / pl.getPixelStride(); // a row can be longer in memory than the picture is wide
            Bitmap wide = Bitmap.createBitmap(across, s[1], Bitmap.Config.ARGB_8888);
            ByteBuffer px = pl.getBuffer();
            if (px.remaining() < wide.getByteCount()) { // the last row can end where the picture does, not where the row does
                ByteBuffer full = ByteBuffer.allocate(wide.getByteCount());
                full.put(px);
                full.rewind();
                px = full;
            }
            wide.copyPixelsFromBuffer(px);
            Bitmap bm = across == s[0] ? wide : Bitmap.createBitmap(wide, 0, 0, s[0], s[1]);
            if (bm != wide) {
                wide.recycle();
            }
            bm.setHasAlpha(false);
            return bm;
        } finally {
            if (got != null) {
                got.close();
            }
            if (vd != null) {
                vd.release();
            }
            reader.close();
        }
    }

    /** A thousand pixels spread evenly over the picture. */
    static int[] samples(Bitmap bm) {
        int cols = 24;
        int rows = 42;
        int[] px = new int[cols * rows];
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                px[y * cols + x] = bm.getPixel((2 * x + 1) * bm.getWidth() / (2 * cols), (2 * y + 1) * bm.getHeight() / (2 * rows));
            }
        }
        return px;
    }

    /** Pictures the phone app never fetched (it was stopped in between): gone a minute later, at the next screenshot. */
    private static void clearOld() {
        File[] old = new File(ShotRules.DIR).listFiles((d, n) -> n.startsWith(ShotRules.PREFIX));
        if (old != null) {
            for (File f : old) {
                if (Math.abs(System.currentTimeMillis() - f.lastModified()) > 60_000) {
                    f.delete();
                }
            }
        }
    }

    private static String brief(Throwable t) {
        Throwable c = t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t;
        String s = c.getClass().getSimpleName() + ": " + c.getMessage();
        return s.length() > 140 ? s.substring(0, 140) : s;
    }
}
