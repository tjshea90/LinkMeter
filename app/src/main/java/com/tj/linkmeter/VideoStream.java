package com.tj.linkmeter;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.SystemClock;
import android.view.Surface;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Tablet side: receives the phone's H.264 screen video and shows it with the tablet's hardware
 * decoder. The video arrives as packets, [length][bytes], and a negative length is a message from the phone
 * (why it could not start the video) instead of video. The phone cuts its stream into packets by guessing
 * where a picture ends, and on a busy phone it guesses wrong (a picture in two pieces, or two in one), which
 * leaves the decoder with a wrong reference picture and the screen full of mixed-up blocks until the next
 * keyframe. So the packets are only treated as a byte stream: AnnexBFramer finds the real picture
 * boundaries, each picture goes to the decoder as one piece and is shown the moment it is decoded, with
 * nothing queued up, which is what keeps the delay small. If a picture still turns out to have been cut,
 * the stream ends as "damaged" and the tab restarts it from a keyframe.
 *
 * "Tuning" (on by default) is about decoders that hold finished pictures back: the stream header is
 * rewritten to say pictures come out in order (see SpsFix) and the decoder is asked for its low-latency
 * mode. If the decoder refuses those requests it is started without them.
 */
final class VideoStream {
    /**
     * Round 47: the receive queue of a Run app video socket (only those: the Screen tab and an app on the phone's own screen keep the
     * system's own). The system's grows to megabytes, so seconds of video could wait there while this tablet fell behind and the phone saw
     * nothing wrong. Pre-release R2: a fixed size also stops the system from growing it, and TCP then carries at most this much per round
     * trip, so it must not be small: 256 KB carries 12 Mbit/s at a round trip of about 170 ms (a weak hotspot), 3 Mbit/s at almost 0.7 s,
     * and holds at most well under a second of video at the Run app's usual rates. The phone's queue (VideoQueue) skips what is late.
     */
    static final int RCV_BUF = 256 * 1024;
    /** Round 43: with a phone that sends signs of life (VideoBeat), this long with nothing at all ends the video (it then reconnects). */
    static final int BEAT_TIMEOUT_MS = 8000; // pre-release R9: past TCP's own resend after a 3 s blip (about 6.2 s), so a link that is coming back is not cut

    /** Whether the phone's video head says it sends signs of life ("X-Caps: beat", lower case, any other words beside it). */
    static boolean beats(String caps) {
        if (caps == null) {
            return false;
        }
        for (String w : caps.split("[ ,;]+")) {
            if ("beat".equals(w)) {
                return true;
            }
        }
        return false;
    }

    interface Events {
        void onInfo(int phoneW, int phoneH, int videoW, int videoH);

        /** The first picture came out of the decoder. */
        void onFrame();

        void onStats(int fps, int kbps);

        void onEnd(String why, boolean screenOff);

        /** Round 44 (pre-release R1): the phone answered with this code instead of a video (a refusal: 4xx; busy: 503). Before onEnd. */
        default void onRefused(int code) {
        }

        /** A picture arrived from the phone (every one, from the video thread: keep it cheap). */
        default void onPacket() {}

        /** Like onStats, with the highest rate of the last 10 seconds as well. */
        default void onStats(int fps, int kbps, int peakKbps) {
            onStats(fps, kbps);
        }

        /** The decoder and the stream's own description, once per start. */
        default void onDiag(String text) {}

        /** Round 74: what the phone's answer says it can do (X-Caps), before the first picture. */
        default void onCaps(String caps) {}

        /** Which engine the phone made the video with ("built-in", "screenrecord", or screenrecord and why the built-in one failed). */
        default void onEngine(String text) {}

        /** The stream arrived damaged (a picture was cut): it ends now, and should be restarted from a keyframe. */
        default void onDamaged(String why) {}
    }

    private final String host;
    private final String token;
    private final String query;
    private final Surface surface;
    private final String decoderName;
    private final boolean tune;
    private final Events ev;
    private volatile boolean run;
    private volatile Client.Stream st;
    private Thread thread;
    private final AtomicInteger frames = new AtomicInteger();
    private final AtomicLong bytes = new AtomicLong();
    /** Round 47: pictures handed to the decoder and pictures that came out of it (shown or skipped), for the Run app numbers. */
    private final AtomicLong fed = new AtomicLong();
    private final AtomicLong decoded = new AtomicLong();
    private final AtomicInteger skippedShown = new AtomicInteger();
    private final int[] recent = new int[10]; // kbit/s of the last ten seconds
    private int recentAt;
    /** Set by the output thread when the decoder fails, so the input side stops at once instead of after a stall. */
    private volatile String drainError;

    /** The stream does not fit together any more. */
    private static final class Damaged extends IOException {
        Damaged(String why) {
            super(why);
        }
    }

    VideoStream(String host, String token, String query, Surface surface, Events ev) {
        this(host, token, query, surface, "", false, ev);
    }

    VideoStream(String host, String token, String query, Surface surface, String decoderName, boolean tune,
            Events ev) {
        this.host = host;
        this.token = token;
        this.query = query;
        this.surface = surface;
        this.decoderName = decoderName == null ? "" : decoderName;
        this.tune = tune;
        this.ev = ev;
    }

    private static List<String> decoderNames;

    /** Names of this tablet's H.264 decoders, for the choice in the advanced settings. Looked up once. */
    static synchronized List<String> decoders() {
        if (decoderNames != null) {
            return decoderNames;
        }
        List<String> out = new ArrayList<>();
        try {
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (info.isEncoder()) {
                    continue;
                }
                for (String t : info.getSupportedTypes()) {
                    if (t.equalsIgnoreCase("video/avc")) {
                        out.add(info.getName());
                        break;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // no list: the default decoder is still used
        }
        decoderNames = out;
        return out;
    }

    void start() {
        run = true;
        thread = new Thread(this::loop, "linkmeter-video");
        thread.start();
    }

    void stop() {
        run = false;
        Client.Stream s = st;
        if (s != null) {
            s.close();
        }
    }

    /** Round 47: pictures given to the decoder that have not come out yet (a decoder that cannot keep up holds more than two or three). */
    int decoderBehind() {
        return (int) Math.max(0, Math.min(1000, fed.get() - decoded.get()));
    }

    /**
     * Round 47: video bytes already here that this tablet had not read yet, as seen after the last picture (a tablet that falls behind
     * lets them pile up). Pre-release R1: the stream's own available() waits for the video thread's read (both hold the buffered
     * stream's lock), so the screen's thread only reads this number.
     */
    int bytesWaiting() {
        return waitingBytes;
    }

    private volatile int waitingBytes;

    /** Called by the video thread only: what the buffered stream and the socket hold now. */
    private static int waiting(Client.Stream s, java.io.InputStream in) {
        try {
            return in.available();
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    /** Round 47: decoded pictures not shown since the last call because a newer one was ready (the tablet caught up by skipping). */
    int takeSkippedShown() {
        return skippedShown.getAndSet(0);
    }

    private static int num(String s) {
        return Integer.parseInt(s.trim());
    }

    private static String errText(String s) {
        try {
            return new JSONObject(s).optString("err", s);
        } catch (JSONException e) {
            return s;
        }
    }

    private static Boolean hevcDecoder;
    /** The hardware H.265 decoder hasDecoder found: the one used (round 36, audit Mica R6: by type alone Android could pick its software one). */
    private static volatile String hevcName = "";

    /** True when this tablet has a decoder for the MIME type (for H.265: whether it can take the phone's H.265 video at all). */
    static synchronized boolean hasDecoder(String mime) {
        if (mime.equals("video/hevc") && hevcDecoder != null) {
            return hevcDecoder;
        }
        boolean found = false;
        try {
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (info.isEncoder()) {
                    continue;
                }
                if (mime.equals("video/hevc") && software(info)) {
                    // every Android 10 has Google's own H.265 decoder, done by the CPU: on this 2 GB tablet that is slow and stutters, so
                    // H.265 counts as there only with a hardware decoder (round 35); H.264 is used otherwise
                    continue;
                }
                for (String t : info.getSupportedTypes()) {
                    if (t.equalsIgnoreCase(mime)) {
                        if (!found && mime.equals("video/hevc")) {
                            hevcName = info.getName(); // the first hardware one, in Android's own order of preference
                        }
                        found = true;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // no list: not found
        }
        if (mime.equals("video/hevc")) {
            hevcDecoder = found;
        }
        return found;
    }

    /** A decoder done by the CPU (Google's own ones, or what Android 10+ says is software only). */
    static boolean software(MediaCodecInfo info) {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            return info.isSoftwareOnly() || !info.isHardwareAccelerated();
        }
        String n = info.getName().toLowerCase(java.util.Locale.ROOT);
        return n.startsWith("omx.google.") || n.startsWith("c2.android.");
    }

    private MediaCodec makeDecoder(String mime) throws IOException {
        if (!decoderName.isEmpty() && mime.equals("video/avc")) { // the chosen decoder is an H.264 one
            try {
                return MediaCodec.createByCodecName(decoderName);
            } catch (IOException | RuntimeException e) {
                // that decoder is not there any more: use the default one
            }
        }
        String hw = hevcName;
        if (mime.equals("video/hevc") && !hw.isEmpty()) {
            try {
                return MediaCodec.createByCodecName(hw);
            } catch (IOException | RuntimeException e) {
                // gone: the default one
            }
        }
        return MediaCodec.createDecoderByType(mime);
    }

    /** Asks decoders that know these options to show each picture at once. Unknown keys are ignored. */
    private static void addHints(MediaFormat f) {
        f.setInteger("low-latency", 1); // MediaFormat.KEY_LOW_LATENCY on Android 11 and newer
        f.setInteger("vendor.qti-ext-dec-low-latency.enable", 1);
        f.setInteger("vendor.rtc-ext-dec-low-latency.enable", 1);
        f.setInteger("vendor.low-latency.enable", 1);
        f.setInteger("vdec-lowlatency", 1); // MediaTek decoders (this tablet's family), the key Moonlight-style streaming clients use
        f.setInteger(MediaFormat.KEY_PRIORITY, 0); // real-time
        f.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE);
    }

    /** Starts a decoder on the surface. With tuning, the low-latency hints go first; a decoder that refuses is started plain. */
    private MediaCodec startDecoder(int vw, int vh, String mime) throws IOException {
        for (int attempt = 0; attempt < 2; attempt++) {
            MediaCodec d = null;
            try {
                d = makeDecoder(mime);
                MediaFormat f = MediaFormat.createVideoFormat(mime, vw, vh);
                f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 << 20);
                if (tune && attempt == 0) {
                    addHints(f);
                }
                d.configure(f, surface, null, 0);
                d.start();
                return d;
            } catch (RuntimeException | IOException e) {
                if (d != null) {
                    try {
                        d.release();
                    } catch (RuntimeException ignored) {
                        // already gone
                    }
                }
                if (attempt == 1 || !tune) {
                    throw e;
                }
            }
        }
        throw new IOException("no video decoder could be started");
    }

    /** Pre-release R8: the video head came and the reading started (a time-out before that is the phone not answering). */
    private volatile boolean streaming;

    private void loop() {
        // the reading and feeding thread, and the drain below, at display priority (round 35): on this small tablet an ordinary-priority
        // thread waits behind the UI and the Wi-Fi stack, and a picture fed late is shown late or dropped
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
        String why = "The phone ended the video.";
        boolean off = false;
        boolean damaged = false;
        MediaCodec codec = null;
        Thread drain = null;
        VideoWifi.hold(); // round 43: the radio stays awake while this stream is open; let go in the finally
        try {
            body:
            {
                st = Client.get(host, "/screen/video?" + query, token, 3000, query.startsWith("app=") || query.startsWith("launch=") ? 45000 : 25000, -1, query.startsWith("app=") || query.startsWith("launch=") ? RCV_BUF : 0); // battery audit 2026-12-21 (B-02): a launch (screenrecord) stream is capped like an app one; an app: the phone may first wake, unlock, and start the app; round 43 (Gemini C2): the phone's own screen 25 s, not 15 (an H.265 try that fails, then H.264, on a phone in Battery Saver)
                Client.Stream s = st;
                if (!run) {
                    // stop() came while the request was on its way (it had no stream to close then): no decoder is made for a view that
                    // may be gone already (round 35, LM-05); the finally below closes the stream, which ends the phone's side too
                    break body;
                }
                if (s.code != 200 || s.length >= 0) {
                    // not a video: the phone's screen is off, or it refused
                    byte[] b = new byte[(int) Math.max(0, Math.min(s.length, 2048))];
                    new DataInputStream(s.in).readFully(b);
                    String text = new String(b, StandardCharsets.UTF_8);
                    if (s.code == 200 && text.contains("\"off\"")) {
                        off = true;
                        why = "The phone's screen is off.";
                    } else {
                        why = errText(text);
                        ev.onRefused(s.code);
                    }
                    break body;
                }
                String[] vs = s.video.split("x");
                String[] ps = s.size.split("x");
                final int vw = num(vs[0]);
                final int vh = num(vs[1]);
                ev.onCaps(s.caps);
                ev.onEngine(s.engine);
                ev.onInfo(num(ps[0]), num(ps[1]), vw, vh);
                // round 43 (Mica D1/C4): a phone of this round sends a sign of life while the picture is still (each second until round 44, every 2 s since) (VideoBeat):
                // 8 s (BEAT_TIMEOUT_MS) with nothing at all means the link is gone, so the video reconnects instead of waiting on a frozen picture.
                // An older phone sends nothing while the screen is still: no time limit then, as before.
                s.sock.setSoTimeout(beats(s.caps) ? BEAT_TIMEOUT_MS : 0);
                streaming = true;

                final boolean hevc = "hevc".equals(s.codec);
                final MediaCodec dec = startDecoder(vw, vh, hevc ? "video/hevc" : "video/avc");
                codec = dec;
                frames.set(0);
                bytes.set(0);
                drain = new Thread(() -> drain(dec), "linkmeter-video-out");
                drain.start();

                // H.264 from the phone's recorder arrives in guessed pieces and is cut into pictures here (AnnexBFramer); the built-in engine
                // sends whole pictures, and for H.265 (only the built-in engine makes it) they go to the decoder as they are
                final Feeder feeder = new Feeder(dec, hevc);
                final AnnexBFramer framer = hevc ? null : new AnnexBFramer(feeder);
                DataInputStream din = new DataInputStream(s.in);
                byte[] data = new byte[256 * 1024];
                while (run) {
                    int len = din.readInt();
                    if (len < 0) {
                        // the phone's own message instead of video
                        byte[] m = new byte[Math.min(-len, 2048)];
                        din.readFully(m);
                        why = new String(m, StandardCharsets.UTF_8);
                        break body;
                    }
                    if (len == 0) {
                        continue;
                    }
                    if (len > (4 << 20)) {
                        throw new IOException("bad video frame");
                    }
                    if (data.length < len) {
                        data = new byte[len];
                    }
                    din.readFully(data, 0, len);
                    bytes.addAndGet(len + 4);
                    waitingBytes = waiting(s, din); // pre-release R1: read here, on the thread that owns the stream, never from the screen's thread
                    // Where the stream went quiet is the phone's word; where the pictures really end is in the bytes.
                    if (hevc) {
                        int kind = HevcNals.flags(data, len);
                        feeder.unit(data, len, (kind & HevcNals.KEY) != 0, (kind & HevcNals.PARAMS) != 0, SystemClock.elapsedRealtime());
                    } else {
                        framer.push(data, 0, len);
                        framer.endOfPacket();
                    }
                }
            }
        } catch (Damaged d) {
            why = "The picture got damaged (" + d.getMessage() + ")";
            damaged = true;
        } catch (java.net.SocketTimeoutException e) {
            why = streaming ? "Nothing came from the phone for " + (BEAT_TIMEOUT_MS / 1000) + " s" // pre-release R8: the right words for each wait
                    : "The phone did not answer in time";
        } catch (IOException | RuntimeException e) {
            String broken = drainError;
            why = broken != null ? "The video stopped: " + broken : "The video stopped: " + (e instanceof IOException ? Client.say((IOException) e) : e.getMessage());
        } finally {
            run = false;
            VideoWifi.letGo();
            Client.Stream s = st;
            if (s != null) {
                s.close();
            }
            // The drain thread first (it ends within one 20 ms wait once run is false), then the decoder: stopped and released under a
            // dequeue still running, the decoder failed that call, and every ended stream went through an exception on the way out.
            if (drain != null) {
                try {
                    drain.join(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (codec != null) {
                try {
                    codec.stop();
                } catch (RuntimeException ignored) {
                    // already stopped
                }
                try {
                    codec.release();
                } catch (RuntimeException ignored) {
                    // released
                }
            }
        }
        if (damaged) {
            ev.onDamaged(why);
        }
        ev.onEnd(why, off);
    }

    /** Gives the decoder one picture per input buffer (AnnexBFramer has already cut the stream into pictures). */
    private final class Feeder implements AnnexBFramer.Sink {
        private final MediaCodec dec;
        private long pts;
        private boolean diagSent;
        private final boolean hevc;

        Feeder(MediaCodec dec, boolean hevc) {
            this.dec = dec;
            this.hevc = hevc;
        }

        @Override
        public void unit(byte[] d, int n, boolean key, boolean sps, long at) throws IOException {
            String broken = drainError;
            if (broken != null) {
                throw new IOException(broken);
            }
            byte[] fixed = sps && tune && !hevc ? SpsFix.fix(d, n) : null; // the header rewrite knows H.264 only
            ev.onPacket();
            // Ten tries of 0.1 s is a long time for a decoder; three seconds covers a busy tablet.
            int idx = dec.dequeueInputBuffer(100000);
            for (int tries = 0; idx < 0 && run && tries < 30; tries++) {
                idx = dec.dequeueInputBuffer(100000);
            }
            if (idx < 0) {
                // Skipping a picture would leave a smeared one until the next keyframe;
                // ending here makes the tab reconnect and start again from a clean one.
                throw new IOException("the decoder stopped taking video");
            }
            ByteBuffer ib = dec.getInputBuffer(idx);
            ib.clear();
            if (sps && !diagSent) {
                diagSent = true;
                String kind = "";
                try {
                    kind = software(dec.getCodecInfo()) ? ", software" : ", hardware";
                } catch (RuntimeException ignored) {
                    // not known
                }
                ev.onDiag("Decoder: " + dec.getName() + " (input buffers " + (ib.capacity() / 1024) + " KB" + kind + ")\nStream: "
                        + (hevc ? "H.265, " + n + " bytes in the first picture" : SpsFix.describe(d, n))
                        + (hevc ? "\nHeader fix: not used for H.265" : !tune ? "\nHeader fix: off"
                                : (fixed != null ? "\nSent to the decoder as: " + SpsFix.describe(fixed, fixed.length)
                                        : "\nHeader fix: not needed or not understood")));
            }
            byte[] out = fixed != null ? fixed : d;
            int olen = fixed != null ? fixed.length : n;
            if (olen > ib.capacity()) {
                dec.queueInputBuffer(idx, 0, 0, pts, 0); // hand the buffer back
                throw new IOException("a picture of " + (olen / 1024) + " KB does not fit this decoder's input buffers ("
                        + (ib.capacity() / 1024) + " KB)");
            }
            ib.put(out, 0, olen);
            dec.queueInputBuffer(idx, 0, olen, pts, key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
            pts += 16666;
            fed.incrementAndGet();
        }

        @Override
        public void damaged(String why, long at) throws IOException {
            throw new Damaged(why); // ends this stream; the tab restarts it from a keyframe
        }
    }

    private void drain(MediaCodec dec) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean first = false;
        long statAt = SystemClock.elapsedRealtime();
        while (true) {
            try {
                int i = dec.dequeueOutputBuffer(info, 20000);
                if (i >= 0) {
                    // Like scrcpy's frame buffer: when the decoder is behind and several pictures are ready, only the newest is
                    // shown; the older ones are dropped instead of being shown one after the other late.
                    decoded.incrementAndGet();
                    for (int j = dec.dequeueOutputBuffer(info, 0); j >= 0; j = dec.dequeueOutputBuffer(info, 0)) {
                        dec.releaseOutputBuffer(i, false);
                        decoded.incrementAndGet();
                        skippedShown.incrementAndGet();
                        i = j;
                    }
                    dec.releaseOutputBuffer(i, true);
                    frames.incrementAndGet();
                    if (!first) {
                        first = true;
                        ev.onFrame();
                    }
                } else if (!run && i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    return;
                }
                long now = SystemClock.elapsedRealtime();
                if (first && now - statAt >= 1000) {
                    long ms = now - statAt;
                    statAt = now;
                    int kbps = (int) (bytes.getAndSet(0) * 8 / ms);
                    recent[recentAt++ % recent.length] = kbps;
                    int peak = 0;
                    for (int v : recent) {
                        peak = Math.max(peak, v);
                    }
                    ev.onStats(Math.round(frames.getAndSet(0) * 1000f / ms), kbps, peak);
                }
            } catch (RuntimeException e) {
                if (run) {
                    drainError = "the decoder failed: " + e;
                    // audit 2026-12-13 (12): the error used to be seen only when the next picture was fed; on a still screen none comes,
                    // so the stream sat on "Starting" for good. Closing the line ends the read now, and the loop ends with this reason.
                    Client.Stream s = st;
                    if (s != null) {
                        s.close();
                    }
                }
                return;
            }
        }
    }
}
