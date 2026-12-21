package com.tj.linkmeter;

import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Build;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/**
 * Phone, as the shell user (ShellMain "audio KBPS"): captures what the phone is playing and sends it, encoded as AAC, to standard
 * output, for the tablet to play (an app shown on the tablet has its sound there). This is how scrcpy does it (audio/AudioDirectCapture,
 * AudioEncoder; it works from Android 11 on, on the PHONE: the tablet only decodes and plays, which any Android can):
 * - AudioRecord with the REMOTE_SUBMIX source (the mix of everything the phone plays; the phone's own speaker is silent meanwhile, the
 *   sound is on the tablet), made by AudioRecord.Builder with a context that says "com.android.shell, uid 2000" (Android 12 and later);
 * - 48 kHz stereo 16-bit, read in blocks of 1024 samples (the system delivers them in blocks of that size; smaller reads only wait);
 * - the AAC-LC encoder of the phone, one packet per 1024 samples.
 * Added here: while the phone plays nothing (digital silence) nothing is sent, so a quiet app keeps the radio asleep.
 *
 * Output: one text line "LMAUDIO aac 48000 2", or "ERR why" and the process ends; then packets [int32 big-endian length][bytes]: the
 * first is the codec configuration (AudioSpecificConfig, the decoder's csd-0), every other one is one AAC frame. The end of the input
 * ends the stream. NOT TRIED ON A PHONE when written.
 */
final class AudioHelper {
    private static final int RATE = 48000;
    private static final int CHANNELS = 2;
    private static final int BLOCK = 1024 * CHANNELS * 2; // bytes: 1024 samples of 16-bit stereo
    private static final int REMOTE_SUBMIX = 8; // MediaRecorder.AudioSource.REMOTE_SUBMIX (hidden)

    private AudioHelper() {}

    /** Never returns: the process ends when the stream does. */
    static void run(String[] a) {
        String err = null;
        try {
            err = start(a);
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            err = c.getClass().getSimpleName() + ": " + c.getMessage();
        }
        if (err != null) {
            System.out.println("ERR " + err.replace('\n', ' '));
            System.out.flush();
        }
        System.exit(0);
    }

    /** The shell's identity for the audio service: package com.android.shell, uid 2000 (the shell context alone would say "android"). */
    private static final class AudioContext extends ContextWrapper {
        AudioContext(Context base) {
            super(base);
        }

        @Override
        public AttributionSource getAttributionSource() {
            AttributionSource.Builder b = new AttributionSource.Builder(2000);
            b.setPackageName("com.android.shell");
            return b.build();
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }
    }

    private static AudioRecord record(Context ctx) throws Exception {
        AudioFormat fmt = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build();
        AudioRecord.Builder b = new AudioRecord.Builder();
        if (Build.VERSION.SDK_INT >= 31) {
            Method setContext = AudioRecord.Builder.class.getMethod("setContext", Context.class); // hidden before it was added to the SDK
            setContext.invoke(b, new AudioContext(ctx));
        }
        b.setAudioSource(REMOTE_SUBMIX);
        b.setAudioFormat(fmt);
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        if (min > 0) {
            b.setBufferSizeInBytes(8 * min); // does not add delay
        }
        return b.build();
    }

    private static String start(String[] a) throws Exception {
        final int kbps = a.length > 1 ? Math.max(32, Math.min(320, Integer.parseInt(a[1]))) : 128;
        Context ctx = ShellMain.shellContext();
        ScreenEncoder.fillApplication(ctx);

        final AudioRecord rec;
        try {
            rec = record(ctx);
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            return "could not open the phone's audio output: " + c.getClass().getSimpleName() + " " + c.getMessage();
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            return "the phone would not give its audio output to LinkMeter (AudioRecord not initialized)";
        }

        MediaFormat f = MediaFormat.createAudioFormat("audio/mp4a-latm", RATE, CHANNELS);
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        f.setInteger(MediaFormat.KEY_BIT_RATE, kbps * 1000);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, BLOCK * 2);
        MediaCodec enc = MediaCodec.createEncoderByType("audio/mp4a-latm");
        enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();
        try {
            rec.startRecording();
        } catch (RuntimeException e) {
            enc.release();
            rec.release();
            return "the phone's audio output could not be started: " + e.getMessage();
        }

        final DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 16 * 1024));
        System.out.println("LMAUDIO aac " + RATE + " " + CHANNELS);
        System.out.flush();

        // the end of the input ends the stream
        Thread watch = new Thread(() -> {
            try {
                while (System.in.read() >= 0) {
                    // nothing is expected
                }
            } catch (IOException ignored) {
                // gone
            }
            System.exit(0);
        }, "linkmeter-audio-watch");
        watch.setDaemon(true);
        watch.start();

        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        byte[] pcm = new byte[BLOCK];
        byte[] pk = new byte[2048];
        long samples = 0;
        int silent = 0;
        try {
            while (true) {
                int got = 0;
                while (got < BLOCK) {
                    int r = rec.read(pcm, got, BLOCK - got);
                    if (r < 0) {
                        return "the phone's audio output stopped (" + r + ")";
                    }
                    got += r;
                }
                boolean quiet = SoundRules.isSilent(pcm, got);
                silent = quiet ? silent + 1 : 0;
                if (SoundRules.send(silent)) { // about a quarter of a second of silence goes through (a clean end of a sound), then nothing
                    int i = enc.dequeueInputBuffer(20000);
                    if (i >= 0) {
                        ByteBuffer ib = enc.getInputBuffer(i);
                        ib.clear();
                        ib.put(pcm, 0, got);
                        enc.queueInputBuffer(i, 0, got, samples * 1000000L / RATE, 0);
                    }
                }
                samples += got / (2 * CHANNELS);
                if (!SoundRules.drain(silent)) {
                    continue; // a long silence: nothing went in, so nothing is waiting in the encoder (SoundRules.drain)
                }
                for (int o = enc.dequeueOutputBuffer(info, 0); o != MediaCodec.INFO_TRY_AGAIN_LATER; o = enc.dequeueOutputBuffer(info, 0)) {
                    if (o >= 0) {
                        if (info.size > 0) {
                            ByteBuffer ob = enc.getOutputBuffer(o);
                            if (pk.length < info.size) {
                                pk = new byte[Math.max(info.size, 2048)]; // one buffer for every packet (about 50 a second), grown when needed
                            }
                            ob.position(info.offset);
                            ob.get(pk, 0, info.size);
                            out.writeInt(info.size);
                            out.write(pk, 0, info.size);
                            out.flush();
                        }
                        enc.releaseOutputBuffer(o, false);
                    }
                }
            }
        } catch (IOException gone) {
            return null; // the app closed the pipe
        } finally {
            try {
                rec.stop();
                rec.release();
                enc.stop();
                enc.release();
            } catch (RuntimeException ignored) {
                // already gone
            }
        }
    }
}
