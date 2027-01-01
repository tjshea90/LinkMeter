package com.tj.linkmeter;

import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Bundle;
import android.view.Surface;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/**
 * Phone, as the shell user (started through ShellMain "stream", the way the touch helper is): the built-in video engine. Our own
 * encoder instead of the stock `screenrecord` tool, the way scrcpy does it, for what screenrecord cannot do:
 *   - EXACT pictures: every packet is one whole encoded picture (plus the stream header in front of a keyframe), so nobody has to
 *     guess where a picture ends from the timing of a pipe (the guess that cut pictures in two on a busy or throttled phone);
 *   - a frame-rate cap (max-fps-to-encoder), a constant bitrate that can be changed while it runs, a keyframe on request;
 *   - a display of its own for one app: the app runs on the phone but not on the phone's screen (mode "new").
 *
 * Arguments: stream mirror|new WIDTH HEIGHT KBPS FPS [DPI [avc|hevc [0|1 = variable bitrate [WORDS]]]]. WIDTH and HEIGHT are multiples of 16.
 * WORDS (round 77, mirror only): the apps that stay on the phone's own screen; while one is in front there is no mirror display ({@link #OWN_SCREEN}).
 * Standard output: one text line, "LMSTREAM <displayId> <width> <height> <formatAttempt> <displayTry> <1 = the display is kept awake by a lock,
 * 0 = the lock was refused, -1 = no display of its own>", then packets [int32 big-endian length][bytes of
 * Annex-B H.264], the same as the phone sends the tablet (a length of 0 is a sign of life, {@link #WOKEN} a note; neither has bytes). Or one
 * line "ERR <why>" and the process ends.
 * Standard input: lines "k" (a keyframe now), "b <bits per second>" (a new bitrate), and the end of the input ends the stream. Round 74, mode
 * "new" only: "h <seconds>" (no picture for now, keep the app's display that long: {@link #HELD}) and "r <kbps> <fps> avc|hevc 0|1" (the
 * picture again, at the display's own size: {@link #RESUMED_AVC}), "p 0" (an app is being opened there, no picture is due) and "p 1" (it is).
 * This runs in a process where the hidden-API checks do not apply, so reflection works; every hidden call is tried in more than
 * one way and the last failure is reported. NOT TRIED ON A PHONE when written (the sandbox has none): the caller falls back to
 * screenrecord when this does not give a first picture.
 */
final class ScreenEncoder {
    /** Round 44: a still screen's sign of life to the phone app (a packet length of 0) after this long with nothing sent. */
    static final long ALIVE_MS = 2000;
    /** Round 61: a packet length that says "the app's display was asleep and has been woken" (DisplayAwake); no bytes follow it. */
    static final int WOKEN = -2;
    /** Round 74 (HeldApp): notes about an app that is kept waiting; no bytes follow them. The picture is off, the app's display stays. */
    static final int HELD = -3;
    /** The kept app is shown again, with a new encoder: H.264, or H.265. */
    static final int RESUMED_AVC = -4;
    static final int RESUMED_HEVC = -5;
    /** Round 77: an app that stays on the phone's own screen came to the front: the mirror display is gone already, and this ends. */
    static final int OWN_SCREEN = -6;
    /** A kept app that is shown again and gives no picture for this long: its display is switched off and on once more, twice at most. */
    private static final long NO_PICTURE_MS = 1200;
    /** How long the display is left off then: Android needs a moment to switch it off, longer when the phone is busy. */
    private static final long[] OFF_MS = {500, 1500};
    private ScreenEncoder() {}

    // DisplayManager.VIRTUAL_DISPLAY_FLAG_*
    private static final int F_PUBLIC = 1;
    private static final int F_OWN_CONTENT_ONLY = 1 << 3;
    private static final int F_AUTO_MIRROR = 1 << 4;
    private static final int F_SUPPORTS_TOUCH = 1 << 6;
    private static final int F_ROTATES_WITH_CONTENT = 1 << 7;
    private static final int F_DESTROY_CONTENT_ON_REMOVAL = 1 << 8;
    private static final int F_TRUSTED = 1 << 10;
    private static final int F_OWN_DISPLAY_GROUP = 1 << 11;
    private static final int F_ALWAYS_UNLOCKED = 1 << 12;
    private static final int F_OWN_FOCUS = 1 << 14;
    private static final int F_DEVICE_DISPLAY_GROUP = 1 << 15;

    private static final Object OUT_LOCK = new Object();

    /** Guards the four below; the picture loop waits on it while the app is kept waiting. */
    private static final Object HOLD_LOCK = new Object();
    /** Seconds the app is to be kept waiting without a picture (0: not asked). */
    private static int holdAsked;
    /** Since when a kept app that is shown again ought to give a picture; 0: not now, an app is being opened on its display ("p 0"). */
    private static volatile long pictureDue;
    /** The words of a "show it again" line (null: none came). */
    private static String[] resumeAsked;
    /** The encoder that runs now (null while the app is kept waiting): what the bitrate and keyframe lines are for. */
    private static MediaCodec liveCodec;
    /** Round 77: such an app is in front on the phone's own screen; and the display to let go then (null: not made yet). Mirror only. */
    private static volatile boolean ownInFront;
    private static volatile VirtualDisplay mirrorShown;

    /** Never returns: the process ends when the stream does. */
    static void run(String[] a) {
        String err = null;
        try {
            err = start(a);
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            err = String.valueOf(c);
        }
        if (err != null) {
            synchronized (OUT_LOCK) {
                System.out.println("ERR " + err.replace('\n', ' '));
                System.out.flush();
            }
        }
        System.exit(0);
    }

    private static String start(String[] a) throws Exception {
        if (a.length < 6) {
            return "stream needs: mirror|new width height kbps fps [dpi]";
        }
        final boolean mirror = a[1].equals("mirror");
        int w = Integer.parseInt(a[2]);
        int h = Integer.parseInt(a[3]);
        final int kbps = Integer.parseInt(a[4]);
        final int fps = Integer.parseInt(a[5]);
        final int dpi = a.length > 6 ? Integer.parseInt(a[6]) : 320;
        final boolean hevc = a.length > 7 && a[7].equals("hevc");
        final boolean vbr = a.length > 8 && a[8].equals("1");
        final String mime = hevc ? "video/hevc" : "video/avc";
        if (w < 64 || h < 64 || w > 4096 || h > 4096 || w % 16 != 0 || h % 16 != 0 || kbps < 100 || kbps > 50000 || fps < 0 || fps > 240) {
            return "bad numbers";
        }

        Context ctx = ShellMain.shellContext();
        fillApplication(ctx);
        // looks while the encoder below is made, so the start takes no longer
        final FrontWatch front = mirror && a.length > 9 ? FrontWatch.until(ctx, a[9], ScreenEncoder::ownCame) : null;

        final StringBuilder how = new StringBuilder();
        MediaCodec codec = null;
        Surface surface = null;
        // Like scrcpy (SurfaceEncoder.prepareRetry, downsize on error): an encoder that refuses this picture size is given a smaller one
        // (three quarters, multiples of 16, the same shape) instead of giving up; the size that worked is in the first line.
        int tried = -1; // which format attempt the encoder took (0 = all the keys; see format)
        for (int shrink = 0; shrink < 3 && codec == null; shrink++) {
            Opened o = openEncoder(mime, w, h, kbps, fps, vbr, how);
            if (o != null) {
                codec = o.codec;
                surface = o.surface;
                tried = o.attempt;
            }
            if (codec == null && shrink < 2) {
                int nw = Math.max(64, Math.round(w * 0.75f / 16f) * 16);
                int nh = Math.max(64, Math.round(h * 0.75f / 16f) * 16);
                if (nw == w && nh == h) {
                    break;
                }
                w = nw;
                h = nh;
            }
        }
        if (codec == null) {
            return "no " + (hevc ? "H.265" : "H.264") + " encoder would start (" + how + ")";
        }

        if (front != null && front.found(1000)) {
            let(codec, surface);
            return OwnScreen.WHY; // in front already: no display is made at all
        }
        VirtualDisplay vd = null;
        lastDisplayTry = -1;
        if (mirror) {
            vd = mirrorDisplay(ctx, w, h, dpi, surface, how);
            mirrorShown = vd;
            if (ownInFront && vd != null) {
                letMirror(); // it came while the display was being made
                let(codec, surface);
                return OwnScreen.WHY;
            }
        } else {
            vd = newDisplay(ctx, w, h, dpi, surface, how);
        }
        if (vd == null) {
            codec.stop();
            codec.release();
            return "no display could be made (" + how + ")";
        }
        final int displayId = vd.getDisplay().getDisplayId();
        // Round 61: a display of its own falls asleep by itself, apart from the phone's screen (an app left idle in Run app went black)
        DisplayAwake awake = mirror ? null : DisplayAwake.start(ctx, displayId);

        final DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 64 * 1024));
        synchronized (OUT_LOCK) {
            // the size the encoder really took (it may have made it smaller, above), which format attempt and which display try worked: the
            // phone app tells the tablet (the picture's real size for touches; the rest in the Information box, so a weaker set-up is seen)
            System.out.println("LMSTREAM " + displayId + " " + w + " " + h + " " + tried + " " + lastDisplayTry + " "
                    + (awake == null ? -1 : awake.held ? 1 : 0));
            System.out.flush();
        }

        if (mirror) {
            watchRotation(); // the phone turned (or its size changed): end here so the tablet starts again with the new shape
        }

        // commands from the phone app; the end of the input ends the stream
        synchronized (HOLD_LOCK) {
            liveCodec = codec;
        }
        Thread cmd = new Thread(() -> {
            try {
                BufferedReader r = new BufferedReader(new InputStreamReader(System.in));
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    try {
                        if (line.equals("k")) {
                            Bundle b = new Bundle();
                            b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
                            tell(b);
                        } else if (line.startsWith("b ")) {
                            Bundle b = new Bundle();
                            b.putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, Math.max(100000, Integer.parseInt(line.substring(2).trim())));
                            tell(b);
                        } else if (line.startsWith("h ") && !mirror) {
                            synchronized (HOLD_LOCK) {
                                holdAsked = Math.max(1, Math.min(HoldRules.MAX_S, Integer.parseInt(line.substring(2).trim())));
                                resumeAsked = null;
                                if (liveCodec != null) {
                                    liveCodec.signalEndOfInputStream(); // the picture loop comes round now, not at its next sign of life
                                }
                                HOLD_LOCK.notifyAll();
                            }
                        } else if (line.startsWith("p ") && !mirror) {
                            pictureDue = line.equals("p 1") ? android.os.SystemClock.elapsedRealtime() : 0;
                        } else if (line.startsWith("r ") && !mirror) {
                            synchronized (HOLD_LOCK) {
                                resumeAsked = line.split(" ");
                                HOLD_LOCK.notifyAll();
                            }
                        }
                    } catch (RuntimeException ignored) {
                        // a refused change is not worth ending the stream for
                    }
                }
            } catch (IOException ignored) {
                // the input is gone
            }
            System.exit(0);
        }, "linkmeter-stream-cmd");
        cmd.setDaemon(true);
        cmd.start();

        // output: one packet per encoded picture, the stream header (SPS/PPS) glued in front of each keyframe
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        byte[] config = new byte[0];
        byte[] tmp = new byte[256 * 1024];
        long lastOut = 0; // round 44: when the last packet went out (0: no picture yet)
        boolean h265 = hevc;
        int offAndOn = 0;
        try {
            while (true) {
                if (ownInFront) {
                    out.writeInt(OWN_SCREEN);
                    out.flush();
                    break;
                }
                int holdS;
                synchronized (HOLD_LOCK) {
                    holdS = holdAsked;
                }
                if (holdS > 0) {
                    // Round 74: nobody watches the app now, but it is to stay exactly as it is (HeldApp). The picture, the encoder and the lock
                    // that keeps the app's display awake go; the display stays, without a surface, so Android switches it off and stops
                    // the app on it, as when a phone's screen goes off. After holdS seconds with no "show it again" this ends as always.
                    vd.setSurface(null); // before the encoder goes: nothing may draw into a surface that is gone
                    if (awake != null) {
                        awake.stop();
                    }
                    synchronized (HOLD_LOCK) {
                        liveCodec = null;
                    }
                    out.writeInt(HELD); // at once: the phone app waits for it, and what follows can take a moment on a busy phone
                    out.flush();
                    let(codec, surface);
                    codec = null;
                    surface = null;
                    focusOn(android.view.Display.DEFAULT_DISPLAY);
                    if (awake != null) {
                        awake.sleep(); // else the phone counts as in use for one more screen timeout
                        awake = null;
                    }
                    String[] back = awaitResume(holdS);
                    if (back == null) {
                        break; // the time is over: the display goes, and the app's screens with it
                    }
                    int kb = Math.max(100, Math.min(50000, Integer.parseInt(back[1])));
                    int fp = Math.max(0, Math.min(240, Integer.parseInt(back[2])));
                    boolean vb = back[4].equals("1");
                    Opened o = null;
                    h265 = back[3].equals("hevc");
                    if (h265) {
                        o = openEncoder("video/hevc", w, h, kb, fp, vb, how);
                    }
                    if (o == null) {
                        h265 = false;
                        o = openEncoder("video/avc", w, h, kb, fp, vb, how);
                    }
                    if (o == null) {
                        System.err.println("no encoder for the kept app: " + how);
                        break;
                    }
                    codec = o.codec;
                    surface = o.surface;
                    config = new byte[0];
                    lastOut = 0;
                    synchronized (HOLD_LOCK) {
                        liveCodec = codec;
                    }
                    vd.setSurface(surface);
                    awake = DisplayAwake.start(ctx, displayId);
                    if (awake != null) {
                        awake.wake(); // its own sleep ran on while nothing held it awake
                    }
                    focusOn(displayId);
                    pictureDue = android.os.SystemClock.elapsedRealtime(); // before the note: a "p 0" may be the answer to it
                    offAndOn = 0;
                    out.writeInt(h265 ? RESUMED_HEVC : RESUMED_AVC);
                    out.flush();
                }
                long due = pictureDue;
                if (lastOut == 0 && due > 0 && vd.getDisplay().getState() != android.view.Display.STATE_ON) {
                    pictureDue = due = android.os.SystemClock.elapsedRealtime(); // a phone that slept: Android is still switching the display on
                }
                if (lastOut == 0 && due > 0 && awake != null && offAndOn < OFF_MS.length
                        && android.os.SystemClock.elapsedRealtime() - due > NO_PICTURE_MS) {
                    // Found on the simulated phone, about once in 150 very quick returns: the app was back before Android had switched its display
                    // off. Android 17 then takes the display for one that was on all the time and does not switch it on, but its picture maker
                    // (SurfaceFlinger) has it off, with the new surface: no picture ever came, and the app was opened anew for nothing.
                    // Asleep for a moment and woken again, both agree; the app notices what it does when a screen goes off and on.
                    awake.stop();
                    awake.sleep();
                    synchronized (HOLD_LOCK) {
                        if (holdAsked == 0) {
                            HOLD_LOCK.wait(OFF_MS[offAndOn]); // an "h" ends the wait: the app is left again
                        }
                    }
                    offAndOn++;
                    awake = DisplayAwake.start(ctx, displayId);
                    if (awake != null) {
                        awake.wake();
                    }
                    focusOn(displayId);
                    if (pictureDue > 0) {
                        pictureDue = android.os.SystemClock.elapsedRealtime();
                    }
                    System.err.println("no picture of the kept app: its display was switched off and on");
                }
                // Battery audit 2026-12-21 (LM-P1): a picture wakes this at once, whatever the timeout; the timeout only has to bring the loop
                // round for the next sign of life, so it is the time left to it (was a flat 0.2 s: five wake-ups a second on a still screen)
                long waitUs = 200_000;
                if (lastOut > 0) {
                    waitUs = Math.max(50_000L, Math.min(ALIVE_MS * 1000L, (lastOut + ALIVE_MS - android.os.SystemClock.elapsedRealtime()) * 1000L));
                }
                int i = codec.dequeueOutputBuffer(info, waitUs);
                if (awake != null && awake.tick(android.os.SystemClock.elapsedRealtime(), i < 0)) {
                    out.writeInt(WOKEN);
                    out.flush();
                }
                if (i < 0) {
                    // timeout, or the output format or buffers changed: nothing to send. Round 44 (Mica F1): after the first picture, a
                    // still screen sends a length of 0 every 2 s, so the phone app can tell a still screen from a helper or encoder that
                    // stopped (this loop no longer coming round) and end the video, which the tablet then starts again
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (lastOut > 0 && now - lastOut >= ALIVE_MS) {
                        out.writeInt(0);
                        out.flush();
                        lastOut = now;
                    }
                    continue;
                }
                try {
                    if (info.size > 0) {
                        ByteBuffer ob = codec.getOutputBuffer(i);
                        if (tmp.length < info.size) {
                            tmp = new byte[info.size];
                        }
                        ob.position(info.offset);
                        ob.get(tmp, 0, info.size);
                        boolean isConfig = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                        if (isConfig) {
                            config = java.util.Arrays.copyOf(tmp, info.size);
                        } else {
                            boolean key = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                            boolean headed = h265 ? HevcNals.startsWithParameterSet(tmp, info.size) : startsWithParameterSet(tmp, info.size);
                            int pre = key && config.length > 0 && !headed ? config.length : 0;
                            out.writeInt(pre + info.size);
                            if (pre > 0) {
                                out.write(config, 0, pre);
                            }
                            out.write(tmp, 0, info.size);
                            out.flush();
                            lastOut = android.os.SystemClock.elapsedRealtime();
                        }
                    }
                } finally {
                    codec.releaseOutputBuffer(i, false);
                }
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    if (ownInFront) {
                        continue; // the end was asked for by ownCame (the top of this loop)
                    }
                    synchronized (HOLD_LOCK) {
                        if (holdAsked > 0) {
                            continue; // the end was asked for by "h": the app is kept waiting (the top of this loop)
                        }
                    }
                    break;
                }
            }
        } catch (IOException gone) {
            // the app closed the pipe: the stream is over
        } finally {
            if (awake != null) {
                awake.stop();
            }
            try {
                vd.release();
            } catch (RuntimeException ignored) {
                // already gone
            }
            let(codec, null);
        }
        return null;
    }

    private static void letMirror() {
        VirtualDisplay vd = mirrorShown;
        if (vd != null) {
            try {
                vd.release();
            } catch (RuntimeException ignored) {
                // already gone
            }
        }
    }

    /** Round 77 (FrontWatch's thread): the display goes this moment, whatever the picture loop is waiting for; then the loop ends the video. */
    private static void ownCame() {
        ownInFront = true;
        letMirror();
        synchronized (HOLD_LOCK) {
            if (liveCodec != null) {
                try {
                    liveCodec.signalEndOfInputStream(); // the picture loop comes round now, not at its next sign of life
                } catch (RuntimeException ignored) {
                    // it comes round by itself
                }
            }
        }
    }

    /** A line of the phone app for the encoder that runs now; dropped while the app is kept waiting. */
    private static void tell(Bundle b) {
        synchronized (HOLD_LOCK) {
            if (liveCodec != null) {
                liveCodec.setParameters(b);
            }
        }
    }

    /** Waits until the phone app wants the picture again; null when nobody did within that many seconds. Nothing runs meanwhile. */
    private static String[] awaitResume(int seconds) throws InterruptedException {
        long until = android.os.SystemClock.elapsedRealtime() + seconds * 1000L;
        synchronized (HOLD_LOCK) {
            holdAsked = 0;
            while (resumeAsked == null) {
                long left = until - android.os.SystemClock.elapsedRealtime();
                if (left <= 0) {
                    return null;
                }
                HOLD_LOCK.wait(left);
            }
            String[] r = resumeAsked;
            resumeAsked = null;
            return r;
        }
    }

    /**
     * Round 74: which display Android takes for the one in use. The app opened last has it, and an app that waits on a dark display would keep
     * it: a key pressed on the phone (or LinkMeter's own wake key) then waits for a window that cannot come, for up to half a minute, and
     * Android may take the waiting app for one that hangs. So the phone's own screen gets it when an app is to wait, and the app's display
     * when the app is shown again. Nothing is opened or moved on either.
     */
    private static void focusOn(int display) {
        try {
            Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "activity_task");
            Object tasks = Class.forName("android.app.IActivityTaskManager$Stub").getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
            tasks.getClass().getMethod("focusTopTask", int.class).invoke(tasks, display);
        } catch (Throwable t) {
            System.err.println("no focus for display " + display + ": " + t); // before Android 12, or refused: a touch on the phone moves it
        }
    }

    /** Lets an encoder and its surface go (either may be null). */
    private static void let(MediaCodec codec, Surface surface) {
        if (codec != null) {
            try {
                codec.stop();
            } catch (RuntimeException ignored) {
                // it had ended
            }
            try {
                codec.release();
            } catch (RuntimeException ignored) {
                // already gone
            }
        }
        if (surface != null) {
            surface.release();
        }
    }

    /** An encoder that runs, the surface it takes its pictures from, and which format attempt it accepted. */
    private static final class Opened {
        MediaCodec codec;
        Surface surface;
        int attempt;
    }

    /** Starts an encoder for exactly this picture size, with fewer and fewer keys until it accepts one (FORMAT_TRIES); null when it takes none. */
    private static Opened openEncoder(String mime, int w, int h, int kbps, int fps, boolean vbr, StringBuilder how) {
        int level = -1; // the encoder's own highest level for the High profile, looked up once it exists (see FORMAT_TRIES)
        for (int attempt = 0; attempt < FORMAT_TRIES; attempt++) {
            if ((attempt == 1 && level <= 0) || (attempt == 2 && !mime.equals("video/avc"))) {
                continue; // the same format as a try before it (no level known; H.265 is sent no profile at all)
            }
            MediaCodec c = null;
            try {
                c = MediaCodec.createEncoderByType(mime);
                if (attempt == 0 && mime.equals("video/avc")) {
                    level = highLevel(c, mime);
                }
                c.configure(format(mime, w, h, kbps, fps, attempt, level, vbr), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                Opened o = new Opened();
                o.surface = c.createInputSurface();
                c.start();
                o.codec = c;
                o.attempt = attempt;
                return o;
            } catch (Throwable t) {
                how.append("encoder ").append(w).append("x").append(h).append(" try ").append(attempt).append(": ").append(brief(t)).append("; ");
                if (c != null) {
                    try {
                        c.release();
                    } catch (RuntimeException ignored) {
                        // already gone
                    }
                }
            }
        }
        return null;
    }

    /**
     * scrcpy resets its capture when the display's size or rotation changes (DisplayMonitor), otherwise the picture is stretched. Here the
     * picture size was chosen by the phone app from the shape the phone had when the video was asked for, so a change ends the stream and
     * the tablet reconnects (it does that by itself after a stream that was working), which picks the new shape. Polled every two seconds
     * (a display listener is unreliable on Android 14 and 15, scrcpy found); a phone that cannot be asked is simply not watched.
     */
    private static void watchRotation() {
        final int[] first = displayShape();
        if (first == null) {
            return;
        }
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
                int[] now = displayShape();
                if (now == null) {
                    continue;
                }
                if (now[0] != first[0] || now[1] != first[1] || now[2] != first[2]) {
                    System.exit(0);
                }
            }
        }, "linkmeter-rotation");
        t.setDaemon(true);
        t.start();
    }

    /** {width, height, rotation} of the phone's own display, or null when this phone does not say. */
    private static int[] displayShape() {
        return displayShape(0);
    }

    /** The same for any display by its number (round 62: ShellShot asks for an app's own display). */
    static int[] displayShape(int display) {
        try {
            Class<?> g = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object inst = g.getMethod("getInstance").invoke(null);
            Object info = g.getMethod("getDisplayInfo", int.class).invoke(inst, display);
            if (info == null) {
                return null;
            }
            Class<?> c = info.getClass();
            return new int[] {c.getDeclaredField("logicalWidth").getInt(info), c.getDeclaredField("logicalHeight").getInt(info),
                c.getDeclaredField("rotation").getInt(info)};
        } catch (Throwable t) {
            return null;
        }
    }

    /** True when the picture already starts with an SPS or PPS (some encoders glue the header to each keyframe themselves). */
    static boolean startsWithParameterSet(byte[] b, int n) {
        int i = 0;
        while (i + 3 < n && !(b[i] == 0 && b[i + 1] == 0 && (b[i + 2] == 1 || (b[i + 2] == 0 && b[i + 3] == 1)))) {
            i++;
            if (i > 8) {
                return false;
            }
        }
        int p = b[i + 2] == 1 ? i + 3 : i + 4;
        if (p >= n) {
            return false;
        }
        int type = b[p] & 0x1f;
        return type == 7 || type == 8;
    }

    /**
     * How many formats are tried, richest first (round 36, audits R3-V1 / Mica R3). Before, ONE refused key (the High profile, the B-frame
     * key, a vendor key) dropped everything at once: the repeat of a still picture (which sharpens a screen that stops), the frame-rate cap
     * (a 90 Hz phone then sends 90 pictures a second on the same bitrate) and the rest, and the screen stayed softer with no sign but
     * "try 1" in Information. Now the keys go in steps:
     * 0: everything, the High profile WITH the encoder's own highest level for it (Android's documentation asks for a level whenever a
     *    profile is set on an encoder; some encoders refuse a profile alone); 1: everything, the High profile without a level (what
     *    rounds 33-35 sent first; skipped when no level was known); 2: everything but the profile; 3: only the bitrate mode, the repeat
     *    and the frame-rate cap (no vendor or newer keys); 4: the bare minimum.
     */
    static final int FORMAT_TRIES = 5;

    /** What each try kept, for the Information box (see FORMAT_TRIES). */
    static final String[] FORMAT_WORDS = {"all settings", "all settings, no level", "all settings but the High profile",
            "only repeat, frame cap and bitrate mode", "bare minimum (no repeat of a still screen)"};

    /** The highest level this encoder says it can do with the High profile, or -1 (then no level is sent). Never throws. */
    private static int highLevel(MediaCodec c, String mime) {
        try {
            int best = -1;
            for (MediaCodecInfo.CodecProfileLevel pl : c.getCodecInfo().getCapabilitiesForType(mime).profileLevels) {
                if (pl.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh && pl.level > best) {
                    best = pl.level;
                }
            }
            return best;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private static MediaFormat format(String mime, int w, int h, int kbps, int fps, int attempt, int level, boolean vbr) {
        MediaFormat f = MediaFormat.createVideoFormat(mime, w, h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, kbps * 1000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, fps > 0 ? fps : 60);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 20); // seconds. A keyframe is several times the size of the average picture: at 1.5 Mbit/s it came out as a 4 Mbit burst every 4 s, a hitch on a weak 2.4 GHz link. The link is reliable and a restart starts with a keyframe, so one every 20 s is plenty (and one on request, "k")
        if (attempt <= 3) {
            // CBR keeps every burst inside what a weak link can carry; VBR (an option) spends more on a picture that changes a lot and
            // less on one that hardly does, which is sharper for the same average, but can spike
            f.setInteger(MediaFormat.KEY_BITRATE_MODE, vbr ? MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                    : MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
            // round 43 (Gemini V1): "as fast as the phone draws" used to set no cap at all, so the phone's 90 Hz panel was encoded at up to
            // 90 pictures a second for a tablet that shows 60: a third of the encoder's work and of each picture's share of the bitrate
            // went into pictures that were never seen. 60 at most now (the operating rate stays at its maximum, for the lowest delay).
            f.setFloat("max-fps-to-encoder", fps > 0 ? fps : 60);
            // Like scrcpy: a still screen produces no pictures at all, and the last picture of a scroll stays as blurry as the
            // constant bitrate made it. Have the encoder repeat the last picture (a few hundred bytes, better quality each time), so a
            // screen that stops moving sharpens. Android repeats it at most 10 times after the screen stops (GraphicBufferSource,
            // kRepeatLastFrameCount), so the gap decides only HOW SOON the screen is sharp, not how much is sent: 0.1 s (scrcpy's value)
            // sharpens within about a second; the old 0.5 s took five, and its repeats also kept the Screen tab's sharp still from
            // showing until they ended (each one counted as "the screen moved"). Round 35. Kept down to try 3 (round 36).
            f.setLong("repeat-previous-frame-after", 100_000L);
        }
        if (attempt <= 2) {
            if (attempt <= 1 && mime.equals("video/avc")) {
                // Without a profile most encoders make Baseline (CAVLC, no 8x8 transform): 10 to 15% more bits for the same picture.
                // High (CABAC) is decoded by every tablet that has an H.264 decoder; an encoder that refuses is tried again without.
                f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
                if (attempt == 0 && level > 0) {
                    f.setInteger(MediaFormat.KEY_LEVEL, level); // the encoder's own highest: never one it says it cannot do
                }
            }
            // vendor and newer keys: an encoder that does not know a key ignores it, one that refuses the format is tried again below
            f.setInteger(MediaFormat.KEY_PRIORITY, 0); // real time
            f.setInteger("latency", 1);
            f.setInteger(MediaFormat.KEY_OPERATING_RATE, fps > 0 ? fps : Short.MAX_VALUE);
            if (Build.VERSION.SDK_INT >= 29) {
                // No B-frames (pictures that wait for a later one): they would add a frame or more of delay, and the tablet rewrites the header
                // to say "no reordering" (SpsFix). Most real-time encoders make none already; this makes sure.
                f.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
            }
            if (Build.VERSION.SDK_INT >= 24) {
                f.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); // what scrcpy asks for: the decoder never has to guess
            }
        }
        return f;
    }

    private static String brief(Throwable t) {
        Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
        String s = c.getClass().getSimpleName() + ": " + c.getMessage();
        return s.length() > 160 ? s.substring(0, 160) : s;
    }

    /**
     * Some display calls ask ActivityThread for "the current application" (to learn the package name). A process started with
     * app_process has none, so one is made and given the shell's identity.
     */
    static void fillApplication(Context ctx) {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) {
                return;
            }
            Field f = at.getDeclaredField("mInitialApplication");
            f.setAccessible(true);
            if (f.get(thread) == null) {
                Application app = Instrumentation.newApplication(Application.class, ctx);
                f.set(thread, app);
            }
        } catch (Throwable ignored) {
            // the display calls below say what they miss
        }
    }

    /** A DisplayManager that makes its requests as the shell package (the system's own one would say package "android"). */
    private static DisplayManager displayManager(Context ctx) throws Exception {
        Constructor<DisplayManager> k = DisplayManager.class.getDeclaredConstructor(Context.class);
        k.setAccessible(true);
        return k.newInstance(ctx);
    }

    /** A display that shows what the phone's own screen shows. */
    private static VirtualDisplay mirrorDisplay(Context ctx, int w, int h, int dpi, Surface s, StringBuilder how) {
        // 1) the way scrcpy does it on current Android: a hidden static method that mirrors a display by its number
        try {
            Method m = DisplayManager.class.getMethod("createVirtualDisplay", String.class, int.class, int.class, int.class, Surface.class);
            VirtualDisplay v = (VirtualDisplay) m.invoke(null, "LinkMeter", w, h, 0, s);
            if (v != null) {
                return v;
            }
            how.append("mirror 1: null; ");
        } catch (Throwable t) {
            how.append("mirror 1: ").append(brief(t)).append("; ");
        }
        // 2) an ordinary virtual display flagged to mirror the main one (the shell may hold the permission for it)
        try {
            VirtualDisplay v = displayManager(ctx).createVirtualDisplay("LinkMeter", w, h, dpi, s, F_PUBLIC | F_AUTO_MIRROR);
            if (v != null) {
                return v;
            }
            how.append("mirror 2: null; ");
        } catch (Throwable t) {
            how.append("mirror 2: ").append(brief(t)).append("; ");
        }
        return null;
    }

    /** Which of newDisplay's flag sets the phone accepted (-1: a mirror, or none). One stream per helper process. */
    private static int lastDisplayTry = -1;

    /** A display of its own, not on the phone's screen: what runs on it is seen only through this stream. */
    private static VirtualDisplay newDisplay(Context ctx, int w, int h, int dpi, Surface s, StringBuilder how) {
        int flags = F_PUBLIC | F_OWN_CONTENT_ONLY | F_SUPPORTS_TOUCH | F_ROTATES_WITH_CONTENT | F_DESTROY_CONTENT_ON_REMOVAL;
        if (Build.VERSION.SDK_INT >= 33) {
            flags |= F_TRUSTED | F_OWN_DISPLAY_GROUP | F_ALWAYS_UNLOCKED;
        }
        if (Build.VERSION.SDK_INT >= 34) {
            flags |= F_OWN_FOCUS | F_DEVICE_DISPLAY_GROUP;
        }
        // fewer and fewer flags: a flag the phone does not accept for the shell is dropped rather than giving up
        int[] tries = {flags, flags & ~(F_OWN_FOCUS | F_DEVICE_DISPLAY_GROUP), flags & ~(F_OWN_FOCUS | F_DEVICE_DISPLAY_GROUP | F_OWN_DISPLAY_GROUP | F_ALWAYS_UNLOCKED),
            F_PUBLIC | F_OWN_CONTENT_ONLY | F_SUPPORTS_TOUCH};
        for (int i = 0; i < tries.length; i++) {
            try {
                VirtualDisplay v = displayManager(ctx).createVirtualDisplay("LinkMeter", w, h, dpi, s, tries[i]);
                if (v != null) {
                    lastDisplayTry = i; // 0 = every flag (trusted, own focus on Android 14+); 3 = the plain public display
                    return v;
                }
                how.append("display ").append(i).append(": null; ");
            } catch (Throwable t) {
                how.append("display ").append(i).append(": ").append(brief(t)).append("; ");
            }
        }
        return null;
    }
}
