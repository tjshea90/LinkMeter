package com.tj.linkmeter;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.os.SystemClock;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Tablet side: plays the phone's sound for an app shown here (AppStream). The phone captures what it plays and sends it as AAC
 * ({@link AudioHelper}, GET /screen/audio); this decodes it with the tablet's AAC decoder and plays it with an AudioTrack. Only the
 * PHONE needs Android 11 or later for this (scrcpy's limit is about the device that is captured); any tablet that plays AAC will do.
 *
 * Delay: the track is started after a little sound is queued, and a sound that arrives while more than 250 ms is already waiting to
 * play (the Wi-Fi stalled and then delivered everything at once) is dropped instead of being played late, which is what keeps the sound
 * in step with the picture. One thread: network, decoder and track in turn, nothing is queued anywhere else.
 */
final class PhoneSound {
    interface Events {
        /** The sound started playing (the first packet was decoded). */
        void onPlaying();

        /** The sound stream ended (why), or could not start. */
        void onEnd(String why);
    }

    private static final int RATE = 48000;
    private static final int PREBUFFER_MS = 60;
    private static final int MAX_QUEUED_MS = 250;

    private final String host;
    private final String token;
    private final int kbps;
    private final Events ev;
    private volatile boolean run;
    private volatile Client.Stream st;
    private Thread thread;

    PhoneSound(String host, String token, int kbps, Events ev) {
        this.host = host;
        this.token = token;
        this.kbps = kbps;
        this.ev = ev;
    }

    void start() {
        run = true;
        thread = new Thread(this::loop, "linkmeter-sound");
        thread.start();
    }

    void stop() {
        run = false;
        Client.Stream s = st;
        if (s != null) {
            s.close();
        }
    }

    private void loop() {
        try {
            // sound must not wait behind the video threads (display priority since round 35) or a busy core: a gap is a crackle (round 36, R3-B3)
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        } catch (RuntimeException ignored) {
            // the default priority then
        }
        String why = "The phone ended the sound.";
        MediaCodec dec = null;
        AudioTrack track = null;
        try {
            st = Client.get(host, "/screen/audio?kbps=" + kbps, token, 3000, 15000);
            Client.Stream s = st;
            if (!run) {
                return; // stop() came while the request was on its way (round 35, LM-05): no decoder, no track; the finally closes the stream
            }
            if (s.code != 200 || s.length >= 0) {
                byte[] b = new byte[(int) Math.max(0, Math.min(s.length, 2048))];
                new DataInputStream(s.in).readFully(b);
                String text = new String(b, StandardCharsets.UTF_8);
                try {
                    text = new org.json.JSONObject(text).optString("err", text);
                } catch (org.json.JSONException ignored) {
                    // plain text
                }
                run = false; // reported here, not again below
                ev.onEnd(text);
                return;
            }
            s.sock.setSoTimeout(0);
            DataInputStream din = new DataInputStream(s.in);

            // the first packet is the codec configuration
            int len = din.readInt();
            if (len <= 0 || len > 256) {
                throw new IOException("the phone sent no sound configuration");
            }
            byte[] csd = new byte[len];
            din.readFully(csd);
            MediaFormat f = MediaFormat.createAudioFormat("audio/mp4a-latm", RATE, 2);
            f.setByteBuffer("csd-0", ByteBuffer.wrap(csd));
            dec = MediaCodec.createDecoderByType("audio/mp4a-latm");
            dec.configure(f, null, null, 0);
            dec.start();
            track = makeTrack();
            boolean playing = false;
            long written = 0; // frames given to the track
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] data = new byte[4096];
            byte[] pcm = new byte[16384];
            boolean told = false;
            while (run) {
                len = din.readInt();
                if (len < 0) {
                    byte[] m = new byte[Math.min(-len, 2048)];
                    din.readFully(m);
                    why = new String(m, StandardCharsets.UTF_8);
                    break;
                }
                if (len == 0) {
                    continue;
                }
                if (len > 65536) {
                    throw new IOException("bad sound packet");
                }
                if (data.length < len) {
                    data = new byte[len];
                }
                din.readFully(data, 0, len);
                int i = dec.dequeueInputBuffer(20000);
                if (i < 0) {
                    continue; // the decoder is busy: this packet is dropped, the next one follows
                }
                ByteBuffer ib = dec.getInputBuffer(i);
                ib.clear();
                ib.put(data, 0, len);
                dec.queueInputBuffer(i, 0, len, SystemClock.elapsedRealtime() * 1000, 0);
                for (int o = dec.dequeueOutputBuffer(info, 0); o != MediaCodec.INFO_TRY_AGAIN_LATER; o = dec.dequeueOutputBuffer(info, 0)) {
                    if (o < 0) {
                        continue; // the output format changed: nothing to play
                    }
                    if (info.size > 0) {
                        ByteBuffer ob = dec.getOutputBuffer(o);
                        if (pcm.length < info.size) {
                            pcm = new byte[info.size];
                        }
                        ob.position(info.offset);
                        ob.get(pcm, 0, info.size);
                        if (!playing || !SoundRules.drop(written, track.getPlaybackHeadPosition() & 0xffffffffL, RATE, MAX_QUEUED_MS)) {
                            int w = track.write(pcm, 0, info.size);
                            if (w < 0) {
                                throw new IOException("the sound output stopped (" + w + ")"); // round 76 (F13): it counted as played, in silence
                            }
                            written += w / 4;
                        } // else: late, dropped
                        if (!playing && written * 1000 / RATE >= PREBUFFER_MS) {
                            track.play();
                            playing = true;
                        }
                        if (!told) {
                            told = true;
                            ev.onPlaying();
                        }
                    }
                    dec.releaseOutputBuffer(o, false);
                }
            }
        } catch (IOException | RuntimeException e) {
            if (run) {
                why = "The sound stopped: " + (e instanceof IOException ? Client.say((IOException) e) : e.getMessage());
            }
        } finally {
            boolean was = run;
            run = false;
            if (track != null) {
                try {
                    track.stop();
                } catch (RuntimeException ignored) {
                    // never started
                }
                track.release();
            }
            if (dec != null) {
                try {
                    dec.stop();
                } catch (RuntimeException ignored) {
                    // already stopped
                }
                dec.release();
            }
            Client.Stream s = st;
            if (s != null) {
                s.close();
            }
            if (was) {
                ev.onEnd(why);
            }
        }
    }

    private static AudioTrack makeTrack() {
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        int size = Math.max(min * 2, RATE * 4 / 2); // half a second: room for the drop rule above, never reached when the link is steady
        AudioTrack.Builder b = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(size)
                .setTransferMode(AudioTrack.MODE_STREAM);
        if (Build.VERSION.SDK_INT >= 26) {
            b.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
        }
        return b.build();
    }
}
